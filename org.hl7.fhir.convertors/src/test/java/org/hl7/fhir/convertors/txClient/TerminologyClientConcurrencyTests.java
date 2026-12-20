package org.hl7.fhir.convertors.txClient;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.r5.terminologies.client.ITerminologyClient5;
import org.hl7.fhir.r5.terminologies.client.TerminologyClient5R5;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.client.TerminologyClientR6;
import org.hl7.fhir.utilities.FHIRBaseToolingClient;
import org.hl7.fhir.utilities.http.HTTPHeader;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.settings.FhirSettingsPOJO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The terminology clients for every server version, as the R5 and R6 worker contexts use them: frozen, and then
 * shared by several threads, which make requests through the whole client stack (version conversion, the tooling
 * client, the request builder and the HTTP client) to a local server, while the server's cache id is replaced over
 * and over. Every request arrives complete, and the caller's parameters - which the worker context shares between
 * threads - are not changed
 */
class TerminologyClientConcurrencyTests {

  private static final int THREADS = 8;
  private static final int REQUESTS = 10;
  private static final String USER_AGENT = "fhir/test";
  private static final HTTPHeader HEADER = new HTTPHeader("X-Test", "one");
  private static final IModelContext CONTEXT = ModelContext.fullCoreContext();
  private static final String ANSWER = "{\"resourceType\":\"Parameters\",\"parameter\":[{\"name\":\"result\",\"valueBoolean\":true}]}";

  /** What the server received */
  private static class Received {
    final String method;
    final String path;
    final List<String> cacheIds;
    final List<String> userAgents;
    final List<String> tests;
    final String contentType;
    final String body;

    Received(HttpExchange exchange, String body) {
      this.method = exchange.getRequestMethod();
      this.path = exchange.getRequestURI().getPath();
      this.cacheIds = values(exchange, FHIRBaseToolingClient.CACHE_ID_HEADER);
      this.userAgents = values(exchange, "User-Agent");
      this.tests = values(exchange, HEADER.getName());
      this.contentType = exchange.getRequestHeaders().getFirst("Content-Type");
      this.body = body;
    }

    private static List<String> values(HttpExchange exchange, String name) {
      List<String> list = exchange.getRequestHeaders().get(name);
      return list == null ? List.of() : List.copyOf(list);
    }
  }

  private static HttpServer server;
  private static ExecutorService serverThreads;
  private static String address;
  private static final List<Received> received = Collections.synchronizedList(new ArrayList<>());

  @BeforeAll
  static void startServer() throws IOException {
    // the server is on this machine
    ManagedWebAccess.loadFromFHIRSettings(FhirSettingsPOJO.builder().ssrfProtectionEnabled(false).build());
    // bound to 127.0.0.1 itself, not getLoopbackAddress(), which is ::1 when IPv6 addresses are preferred
    server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
    serverThreads = Executors.newFixedThreadPool(THREADS);
    server.setExecutor(serverThreads);
    server.createContext("/", TerminologyClientConcurrencyTests::answer);
    server.start();
    address = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @AfterAll
  static void stopServer() {
    server.stop(0);
    serverThreads.shutdownNow();
    ManagedWebAccess.loadFromFHIRSettings();
  }

  private static void answer(HttpExchange exchange) throws IOException {
    String body;
    try (InputStream in = exchange.getRequestBody()) {
      body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    received.add(new Received(exchange, body));
    byte[] answer = ANSWER.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/fhir+json");
    exchange.sendResponseHeaders(200, answer.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(answer);
    }
  }

  // -- the clients -------------------------------------------------------------------------------

  static Stream<ITerminologyClient5> clients5() throws Exception {
    return Stream.of(new TerminologyClient5R5("r5", address + "/r5-5", USER_AGENT),
        new TerminologyClient5R4("r4", address + "/r4-5", USER_AGENT),
        new TerminologyClient5R3("r3", address + "/r3-5", USER_AGENT));
  }

  static Stream<ITerminologyClientN> clientsN() throws Exception {
    return Stream.of(new TerminologyClientR6(CONTEXT, "r6", address + "/r6-N", USER_AGENT),
        new TerminologyClientNR5("r5", address + "/r5-N", USER_AGENT, CONTEXT),
        new TerminologyClientNR4(CONTEXT, "r4", address + "/r4-N", USER_AGENT),
        new TerminologyClientNR3(CONTEXT, "r3", address + "/r3-N", USER_AGENT));
  }

  /** has a Coding, so it is sent as a POST */
  private static org.hl7.fhir.r5.model.Parameters parameters5() {
    org.hl7.fhir.r5.model.Parameters p = new org.hl7.fhir.r5.model.Parameters();
    p.addParameter().setName("url").setValue(new org.hl7.fhir.r5.model.UriType("http://example.org/vs"));
    p.addParameter().setName("coding").setValue(new org.hl7.fhir.r5.model.Coding("http://example.org/cs", "a", "A"));
    return p;
  }

  private static org.hl7.fhir.model.core.Parameters parametersN() {
    org.hl7.fhir.model.core.Parameters p = new org.hl7.fhir.model.core.Parameters(CONTEXT);
    p.addParameter().setName("url").setValue(new org.hl7.fhir.model.core.UriType(CONTEXT, "http://example.org/vs"));
    p.addParameter().setName("coding").setValue(new org.hl7.fhir.model.core.Coding(CONTEXT, "http://example.org/cs", "a", "A"));
    return p;
  }

  @ParameterizedTest
  @MethodSource("clients5")
  void anR5ContextClientCanBeSharedByThreads(ITerminologyClient5 client) throws Exception {
    client.addClientHeader(HEADER);
    client.freeze();
    org.hl7.fhir.r5.model.Parameters shared = parameters5();
    org.hl7.fhir.r5.model.Parameters original = shared.copy();

    String path = client.getAddress().substring(address.length());
    runConcurrently(path, client::setCacheId, () -> {
      org.hl7.fhir.r5.model.Parameters result = client.validateVS(shared);
      assertNotNull(result);
      assertTrue(result.hasParameter(), "the server's answer is returned");
      return null;
    });
    assertTrue(shared.equalsDeep(original), "the caller's parameters are not changed");
  }

  @ParameterizedTest
  @MethodSource("clientsN")
  void anR6ContextClientCanBeSharedByThreads(ITerminologyClientN client) throws Exception {
    client.addClientHeader(HEADER);
    client.freeze();
    org.hl7.fhir.model.core.Parameters shared = parametersN();
    org.hl7.fhir.model.core.Parameters original = shared.copy(Base.COPY_NOTHING);

    String path = client.getAddress().substring(address.length());
    runConcurrently(path, client::setCacheId, () -> {
      org.hl7.fhir.model.core.Parameters result = client.validateVS(shared);
      assertNotNull(result);
      assertTrue(result.hasParameter(), "the server's answer is returned");
      return null;
    });
    assertTrue(shared.equalsDeep(original), "the caller's parameters are not changed");
  }

  /**
   * Run THREADS threads making REQUESTS requests each while another thread replaces the cache id, then check what
   * the server received at the client's address
   */
  private void runConcurrently(String path, Consumer<String> setCacheId, Callable<Void> request) throws Exception {
    AtomicBoolean done = new AtomicBoolean();
    ExecutorService pool = Executors.newFixedThreadPool(THREADS + 1);
    try {
      CyclicBarrier start = new CyclicBarrier(THREADS + 1);
      List<Future<?>> work = new ArrayList<>();
      for (int t = 0; t < THREADS; t++) {
        work.add(pool.submit(() -> {
          start.await();
          for (int i = 0; i < REQUESTS; i++) {
            request.call();
          }
          return null;
        }));
      }
      Future<?> cacheIds = pool.submit(() -> {
        start.await();
        int i = 0;
        while (!done.get()) {
          setCacheId.accept(i % 3 == 0 ? null : "cache-" + (i % 3));
          i++;
          Thread.yield();
        }
        return null;
      });
      for (Future<?> f : work) {
        f.get(120, TimeUnit.SECONDS);
      }
      done.set(true);
      cacheIds.get(10, TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }

    List<Received> mine;
    synchronized (received) {
      mine = received.stream().filter(r -> r.path.startsWith(path + "/")).toList();
    }
    assertEquals(THREADS * REQUESTS, mine.size(), "every request reached the server");
    for (Received r : mine) {
      assertEquals("POST", r.method);
      assertTrue(r.path.endsWith("/ValueSet/$validate-code"), r.path);
      assertEquals(List.of(USER_AGENT), r.userAgents);
      assertEquals(List.of(HEADER.getValue()), r.tests);
      assertTrue(r.cacheIds.isEmpty() || (r.cacheIds.size() == 1 && Set.of("cache-1", "cache-2").contains(r.cacheIds.get(0))),
          "cache id: " + r.cacheIds);
      assertNotNull(r.contentType);
      assertEquals(r.contentType.contains("json"), r.body.trim().startsWith("{"), "the body is in the format the request says");
      assertTrue(r.body.contains("http://example.org/cs"), "the request has its parameters");
    }
  }
}
