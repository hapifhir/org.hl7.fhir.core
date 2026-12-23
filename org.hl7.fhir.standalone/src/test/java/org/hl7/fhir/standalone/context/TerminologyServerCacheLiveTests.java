package org.hl7.fhir.standalone.context;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;
import org.hl7.fhir.convertors.txClient.TerminologyClientFactory;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The terminology client layer (worker context, client manager, cache coordinator, clients) against a real server,
 * https://tx-dev.fhir.org, used by many threads at once: what the client believes is in its server side cache is what
 * the server says is there ($cache-control mode=list), whatever goes wrong on the way.
 * <p>
 * Requests go through a proxy in this class, which records them, and can lose or change an answer after the server has
 * done the work. The mock server tests (WorkerContextConcurrencyTests, ServerCacheCoordinatorTests) cover the orders of
 * events that need a server that waits when it's told to.
 */
class TerminologyServerCacheLiveTests {

  private static final String SERVER = "https://tx-dev.fhir.org";
  private static final String CS_URL = "http://example.org/fhir/CodeSystem/tx-client-test";
  private static final String VS_URL = "http://example.org/fhir/ValueSet/tx-client-test";
  private static final Set<String> BOTH = Set.of("CodeSystem " + CS_URL + "|1", "ValueSet " + VS_URL + "|1");
  private static final int THREADS = 12;
  private static final long WAIT = 120;
  /** the server refuses a resource it holds with more concepts than this if it's sent again (cacheResendMaxConcepts) */
  private static final int RESEND_LIMIT = 20000;

  enum Version {
    R3("3.0.2", "/r3"),
    R4("4.0.1", "/r4"),
    R5("5.0.0", "/r5");

    private final TerminologyClientFactory factory;
    private final String path;

    Version(String version, String path) {
      this.factory = new TerminologyClientFactory(version);
      this.path = path;
    }
  }

  /** A request the client made, and the server's answer */
  private static class Exchange {
    private final String path;
    private final String body;
    private final String cacheId;
    private final int status;
    private final String added;

    private Exchange(RecordedRequest request, String body, HttpResponse<byte[]> response) {
      this.path = request.getPath();
      this.body = body;
      this.cacheId = request.getHeader("X-Cache-Id");
      this.status = response.statusCode();
      this.added = response.headers().firstValue("X-Cache-Added").orElse(null);
    }

    private boolean isOperation() {
      return path.contains("$validate-code") || path.contains("$expand") || path.contains("$batch-validate-code");
    }

    /** whether the resource itself is in the request, not just its url */
    private boolean sends(String url) {
      return body.contains("\"url\":\"" + url + "\"");
    }

    @Override
    public String toString() {
      return path + " (cache " + cacheId + ", " + body.length() + " chars" + (sends(CS_URL) ? ", sends CodeSystem" : "")
        + (sends(VS_URL) ? ", sends ValueSet" : "") + ") -> " + status + ", added = " + added;
    }
  }

  /** Changes what the client gets for a request, after the server has answered it. null: nothing is changed */
  private interface Interference {
    MockResponse change(Exchange exchange, MockResponse response);
  }

  @TempDir
  Path folder;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
  private final List<Exchange> exchanges = Collections.synchronizedList(new ArrayList<>());
  private volatile Interference interference;
  private MockWebServer proxy;
  private ExecutorService threads;
  private boolean couldUseCacheId;
  private SimpleWorkerContext context;

  @BeforeEach
  void setup() throws IOException {
    couldUseCacheId = TerminologyClientContext.isCanUseCacheId();
    TerminologyClientContext.setCanUseCacheId(true);
    ManagedWebAccess.setSsrfProtectionEnabled(false); // the proxy is http, on localhost
    proxy = new MockWebServer();
    proxy.setDispatcher(new Dispatcher() {
      @Override
      public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
        return forward(request);
      }
    });
    proxy.start();
    threads = Executors.newFixedThreadPool(THREADS);
  }

  @AfterEach
  void teardown() throws IOException {
    threads.shutdownNow();
    interference = null;
    if (context != null) {
      context.getTxClientManager().shutdown(); // ends the cache on the server
    }
    proxy.shutdown();
    ManagedWebAccess.setSsrfProtectionEnabled(true);
    TerminologyClientContext.setCanUseCacheId(couldUseCacheId);
  }

  private MockResponse forward(RecordedRequest request) throws InterruptedException {
    byte[] body = request.getBody().readByteArray();
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(SERVER + request.getPath())).timeout(Duration.ofSeconds(60))
      .method(request.getMethod(), body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
    for (String name : List.of("Accept", "Content-Type", "Accept-Language", "X-Cache-Id", "User-Agent")) {
      if (request.getHeader(name) != null) {
        b.header(name, request.getHeader(name));
      }
    }
    HttpResponse<byte[]> answer;
    try {
      answer = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    } catch (IOException e) {
      return new MockResponse().setResponseCode(504).setBody("No answer from " + SERVER + ": " + e.getMessage());
    }
    Exchange exchange = new Exchange(request, new String(body, StandardCharsets.UTF_8), answer);
    exchanges.add(exchange);
    MockResponse response = new MockResponse().setResponseCode(answer.statusCode()).setBody(new Buffer().write(answer.body()));
    for (String name : List.of("Content-Type", "X-Cache-Added")) {
      answer.headers().firstValue(name).ifPresent(v -> response.setHeader(name, v));
    }
    Interference i = interference;
    return i == null ? response : i.change(exchange, response);
  }

  // -- set up

  private void connect(Version version) throws Exception {
    connect(version, null);
  }

  /** cacheId: a cache that the client is told to use, instead of starting its own */
  private void connect(Version version, String cacheId) throws Exception {
    context = new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
    context.initTxCache(folder.toString());
    ITerminologyClientN client = version.factory.makeClientN(context.getModelContext(), "live-test",
      "http://localhost:" + proxy.getPort() + version.path, "fhir/core-tests", null);
    if (cacheId != null) {
      client.setCacheId(cacheId);
    }
    context.connectToTSServer(version.factory, client, null);
    assertNotNull(cacheId(), "the client has a cache on the server");
  }

  private ValueSet load(int concepts) {
    CodeSystem cs = new CodeSystem();
    cs.setId("tx-client-test");
    cs.setUrl(CS_URL);
    cs.setVersion("1");
    cs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    cs.setContent(Enumerations.CodeSystemContentMode.COMPLETE);
    for (int i = 0; i < concepts; i++) {
      cs.addConcept().setCode("c" + i).setDisplay("Concept " + i);
    }
    context.cacheResource(cs);
    ValueSet vs = valueSet("tx-client-test", VS_URL);
    vs.getCompose().addInclude().setSystem(CS_URL);
    context.cacheResource(vs);
    return vs;
  }

  private static ValueSet valueSet(String id, String url) {
    ValueSet vs = new ValueSet();
    vs.setId(id);
    vs.setUrl(url);
    vs.setVersion("1");
    vs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    return vs;
  }

  // -- using the context

  private String cacheId() {
    return context.getTxClientManager().getMasterClient().getCacheId();
  }

  /** on the server: the context has the code system, and would answer by itself */
  private ValidationResult validate(ValueSet vs, String code) {
    return context.validateCode(new ValidationOptions(FhirPublication.R5).withNoClient(), CS_URL, null, code, null, vs);
  }

  /** each of the codes c[from] to c[to-1], and as many that don't exist, all at once: every answer has to be right */
  private void validateOnManyThreads(ValueSet vs, int from, int to) throws Exception {
    List<Future<?>> results = new ArrayList<>();
    for (int i = from; i < to; i++) {
      int n = i;
      results.add(threads.submit(() -> checkValid(validate(vs, "c" + n), n)));
      results.add(threads.submit(() -> checkInvalid(validate(vs, "x" + n), n)));
    }
    for (Future<?> f : results) {
      f.get(WAIT, TimeUnit.SECONDS);
    }
  }

  private void checkValid(ValidationResult res, int n) {
    assertTrue(res.isOk(), () -> "c" + n + ": " + res.getMessage() + "\r\n" + log());
    assertEquals("Concept " + n, res.getDisplay());
  }

  private void checkInvalid(ValidationResult res, int n) {
    assertFalse(res.isOk(), "x" + n + " is not a code");
    assertTrue(res.getMessage().contains("x" + n), () -> "about another code, or not about the code: " + res.getMessage() + "\r\n" + log());
  }

  // -- what happened

  private String log() {
    synchronized (exchanges) {
      return exchanges.stream().map(Exchange::toString).collect(Collectors.joining("\r\n"));
    }
  }

  private long count(Predicate<Exchange> test) {
    synchronized (exchanges) {
      return exchanges.stream().filter(Exchange::isOperation).filter(test).count();
    }
  }

  private void checkSentOnce(String cacheId) {
    assertEquals(1, count(e -> cacheId.equals(e.cacheId) && e.sends(CS_URL)), () -> "the code system is sent once\r\n" + log());
    assertEquals(1, count(e -> cacheId.equals(e.cacheId) && e.sends(VS_URL)), () -> "the value set is sent once\r\n" + log());
  }

  /** straight to the server, not through the proxy: something the client doesn't know about */
  private JsonObject cacheControl(Version version, String mode, String cacheId, String body) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(SERVER + version.path + "/$cache-control?mode=" + mode))
      .timeout(Duration.ofSeconds(60)).header("Accept", "application/fhir+json").header("Content-Type", "application/fhir+json")
      .POST(HttpRequest.BodyPublishers.ofString(body));
    if (cacheId != null) {
      b.header("X-Cache-Id", cacheId);
    }
    HttpResponse<String> res = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(200, res.statusCode(), res.body());
    return JsonParser.parseObject(res.body());
  }

  private static final String NO_PARAMETERS = "{\"resourceType\":\"Parameters\"}";

  private static JsonObject parameter(JsonObject parameters, String name) {
    for (JsonObject p : parameters.getJsonObjects("parameter")) {
      if (name.equals(p.asString("name"))) {
        return p;
      }
    }
    throw new AssertionError("No parameter " + name);
  }

  private boolean isAlive(Version version, String cacheId) throws Exception {
    return parameter(cacheControl(version, "check", cacheId, NO_PARAMETERS), "valid").asBoolean("valueBoolean");
  }

  /** what the server says the cache holds, as "type url|version" */
  private Set<String> held(Version version, String cacheId) throws Exception {
    Set<String> res = new TreeSet<>();
    for (JsonObject p : cacheControl(version, "list", cacheId, NO_PARAMETERS).getJsonObjects("parameter")) {
      if ("resource".equals(p.asString("name"))) {
        String type = null;
        String url = null;
        for (JsonObject part : p.getJsonObjects("part")) {
          if ("type".equals(part.asString("name"))) {
            type = part.asString("valueCode");
          } else {
            url = part.has("valueCanonical") ? part.asString("valueCanonical") : part.asString("valueUri");
          }
        }
        res.add(type + " " + url);
      }
    }
    return res;
  }

  // -- the tests

  @ParameterizedTest
  @EnumSource(Version.class)
  void resourcesAreSentOnceHoweverManyThreadsNeedThem(Version version) throws Exception {
    connect(version);
    ValueSet vs = load(50);

    validateOnManyThreads(vs, 0, 20);

    checkSentOnce(cacheId());
    assertEquals(BOTH, held(version, cacheId()));
  }

  @ParameterizedTest
  @EnumSource(Version.class)
  void batchesSendResourcesOnce(Version version) throws Exception {
    connect(version);
    ValueSet vs = load(50);
    List<Future<?>> results = new ArrayList<>();
    for (int t = 0; t < 5; t++) {
      int first = t * 10;
      results.add(threads.submit(() -> {
        List<CodingValidationRequest> batch = new ArrayList<>();
        for (int i = first; i < first + 10; i++) {
          batch.add(new CodingValidationRequest(new Coding(CS_URL, i % 2 == 0 ? "c" + i : "x" + i, null)));
        }
        context.validateCodeBatch(new ValidationOptions(FhirPublication.R5).withNoClient(), batch, vs, true);
        for (int i = 0; i < 10; i++) {
          int n = first + i;
          if (n % 2 == 0) {
            checkValid(batch.get(i).getResult(), n);
          } else {
            checkInvalid(batch.get(i).getResult(), n);
          }
        }
      }));
    }
    for (Future<?> f : results) {
      f.get(WAIT, TimeUnit.SECONDS);
    }

    checkSentOnce(cacheId());
    assertEquals(BOTH, held(version, cacheId()));
  }

  /** the server loses the cache while the threads are using it: they all go on with one new one, and what it needs is sent again */
  /** a failure is remembered, so that it isn't repeated for every code, but only until the server loses the cache */
  @Test
  void serverFailuresAreForgottenWhenTheServerLosesTheCache() throws Exception {
    connect(Version.R4);
    ValueSet vs = load(50);
    validateOnManyThreads(vs, 1, 2);
    interference = (exchange, response) -> exchange.isOperation() ? new MockResponse().setResponseCode(502).setBody("Bad Gateway") : response;
    assertFalse(validate(vs, "c0").isOk());
    interference = null;
    assertFalse(validate(vs, "c0").isOk(), "remembered");

    cacheControl(Version.R4, "end", cacheId(), NO_PARAMETERS);
    validateOnManyThreads(vs, 2, 3); // finds the cache gone
    ValidationResult result = validate(vs, "c0");
    assertTrue(result.isOk(), () -> result.getMessage() + "\r\n" + log());
  }

  @ParameterizedTest
  @EnumSource(Version.class)
  void aCacheTheServerLosesIsReplaced(Version version) throws Exception {
    connect(version);
    ValueSet vs = load(50);
    validateOnManyThreads(vs, 0, 5);
    String first = cacheId();
    cacheControl(version, "end", first, NO_PARAMETERS);

    validateOnManyThreads(vs, 5, 25);

    assertNotEquals(first, cacheId());
    checkSentOnce(cacheId());
    assertEquals(BOTH, held(version, cacheId()));
    synchronized (exchanges) {
      assertEquals(2, exchanges.stream().filter(e -> e.path.contains("mode=start")).count(), "one new cache for all the threads");
    }
  }

  /** the server adds what a request sends to the cache even if the operation then fails, and the client knows that */
  @Test
  void resourcesSentByARequestThatFailsAreNotSentAgain() throws Exception {
    connect(Version.R4);
    load(50);
    ValueSet vs = valueSet("tx-client-broken", "http://example.org/fhir/ValueSet/tx-client-broken");
    vs.getCompose().addInclude().addValueSet(VS_URL);
    vs.getCompose().addInclude().setSystem("http://loinc.org").addConcept().setCode("8867-4");
    // the server has LOINC, so it does the whole value set, but there's no such property
    vs.getCompose().addExclude().setSystem("http://loinc.org").addFilter().setProperty("no-such-property").setOp(Enumerations.FilterOperator.EQUAL).setValue("x");
    context.cacheResource(vs);

    for (int count = 10; count < 13; count++) {
      ValueSetExpansionOutcome res = context.expandVS(vs, false, false, count);
      assertFalse(res.isOk(), "the filter can't be used");
    }

    assertTrue(count(e -> e.status >= 400 && "true".equals(e.added)) > 0, () -> "a request that failed, and added what it sent\r\n" + log());
    checkSentOnce(cacheId());
  }

  /** a cache that takes nothing more: every request has to send everything */
  @Test
  void nothingIsLeftOutForASealedCache() throws Exception {
    JsonObject started = cacheControl(Version.R4, "start", null, "{\"resourceType\":\"Parameters\",\"parameter\":[{\"name\":\"sealed\",\"valueBoolean\":true}]}");
    String sealed = parameter(started, "cache-id").asString("valueId");
    connect(Version.R4, sealed);
    ValueSet vs = load(50);

    validateOnManyThreads(vs, 0, 5);

    assertEquals(sealed, cacheId());
    assertEquals(0, count(e -> !e.sends(CS_URL) || !e.sends(VS_URL)), () -> "everything is always sent\r\n" + log());
    assertEquals(Set.of(), held(Version.R4, sealed));
    cacheControl(Version.R4, "end", sealed, NO_PARAMETERS);
  }

  /** servers from before X-Cache-Added: the client goes by whether the request worked */
  @Test
  void aServerThatDoesNotSayWhatItAddedIsStillSentThingsOnce() throws Exception {
    interference = (exchange, response) -> response.removeHeader("X-Cache-Added");
    connect(Version.R4);
    ValueSet vs = load(50);

    validateOnManyThreads(vs, 0, 10);

    checkSentOnce(cacheId());
    assertEquals(BOTH, held(Version.R4, cacheId()));
  }

  /** the server took the resources in, but its answer got lost: the client can't know, sends them again, and all is well after that */
  @Test
  void resourcesAreSentAgainWhenTheAnswerIsLost() throws Exception {
    loseTheFirstAnswerThenValidate(Version.R4, 50);
    assertEquals(2, count(e -> e.sends(CS_URL)), () -> "sent again, once\r\n" + log());
    assertEquals(BOTH, held(Version.R4, cacheId()));
  }

  /** as above, with a code system so big that the server refuses to have it sent again: it says what it has instead */
  @ParameterizedTest
  @EnumSource(Version.class)
  void aBigCodeSystemStillWorksWhenTheAnswerIsLost(Version version) throws Exception {
    loseTheFirstAnswerThenValidate(version, RESEND_LIMIT + 1);
    assertEquals(1, count(e -> e.status == 422), () -> "the server refused it, once\r\n" + log());
    synchronized (exchanges) {
      assertEquals(1, exchanges.stream().filter(e -> e.path.contains("mode=list")).count(), () -> "and was asked what it has\r\n" + log());
    }
    assertEquals(2, count(e -> e.sends(CS_URL)), () -> "it isn't sent after that\r\n" + log());
  }

  private void loseTheFirstAnswerThenValidate(Version version, int concepts) throws Exception {
    connect(version);
    ValueSet vs = load(concepts);
    interference = (exchange, response) -> exchange.isOperation() ? new MockResponse().setResponseCode(502).setBody("Bad Gateway") : response;
    assertFalse(validate(vs, "c0").isOk(), "the answer was lost");
    assertTrue(count(e -> "true".equals(e.added)) > 0, "the server took the resources in");
    interference = null;

    // (not c0 again: the context remembers for the rest of the run that it couldn't be checked)
    validateOnManyThreads(vs, 1, 6);
  }

  @ParameterizedTest
  @EnumSource(Version.class)
  void expansionsUseWhatTheServerHolds(Version version) throws Exception {
    connect(version);
    load(50);
    // the LOINC content is only on the server, so the whole value set is expanded there
    ValueSet vs = valueSet("tx-client-expand", "http://example.org/fhir/ValueSet/tx-client-expand");
    vs.getCompose().addInclude().addValueSet(VS_URL);
    vs.getCompose().addInclude().setSystem("http://loinc.org").addConcept().setCode("8867-4");
    vs.getCompose().addExclude().setSystem("http://loinc.org").addConcept().setCode("718-7");
    context.cacheResource(vs);
    List<Future<ValueSetExpansionOutcome>> results = new ArrayList<>();
    for (int i = 1; i <= 10; i++) {
      int count = i;
      results.add(threads.submit(() -> context.expandVS(vs, false, false, count)));
    }
    for (int i = 1; i <= 10; i++) {
      ValueSetExpansionOutcome res = results.get(i - 1).get(WAIT, TimeUnit.SECONDS);
      assertTrue(res.isOk(), () -> res.getError() + "\r\n" + log());
      assertEquals(i, res.getValueset().getExpansion().getContainsList().size());
    }
    assertEquals(10, count(e -> e.path.contains("$expand")), "each is a different question");
    checkSentOnce(cacheId());
  }

  @Test
  void theCacheIsEndedWhenTheLastContextThatUsesItIsDone() throws Exception {
    connect(Version.R4);
    String id = cacheId();
    SimpleWorkerContext copy = new SimpleWorkerContext(context);

    context.getTxClientManager().shutdown();
    assertTrue(isAlive(Version.R4, id), "the copy still uses it");
    copy.getTxClientManager().shutdown();
    assertFalse(isAlive(Version.R4, id));
  }
}
