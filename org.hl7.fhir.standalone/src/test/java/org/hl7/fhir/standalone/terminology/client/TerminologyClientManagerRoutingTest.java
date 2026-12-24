package org.hl7.fhir.standalone.terminology.client;

import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientFactoryN;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.json.JsonException;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for how chooseServer combines the registry resolutions for several code systems,
 * and when it checks that candidate servers actually have the code systems (a round trip
 * per server, so it should only happen when the check can change the outcome).
 *
 * No network access: the coordination server is faked by overriding fetchRegistryJson(),
 * and the terminology clients are dynamic proxies that record CodeSystem searches.
 */
class TerminologyClientManagerRoutingTest {

  private static final String MAIN = "https://main.example.org/r4";
  private static final String X = "https://x.example.org/r4";
  private static final String Y = "https://y.example.org/r4";

  private static final String CS_A = "http://example.org/cs/a";
  private static final String CS_B = "http://example.org/cs/b";
  private static final String CS_C = "http://example.org/cs/c";
  private static final String CS_UNKNOWN = "http://example.org/cs/nobody-has-this";
  // a supplement to A that only X knows (the Infoway fr-CA supplement to v3 ActCode pattern)
  private static final String SUPP_A = "http://example.org/supplement/a-fr|1.0.0";

  // A and B: MAIN is authoritative, X and Y are candidates (the THO pattern)
  private static final String RESP_AUTH = "{\"authoritative\":[{\"url\":\""+MAIN+"\"}],"+
      "\"candidates\":[{\"url\":\""+X+"\"},{\"url\":\""+Y+"\"}]}";
  // C: nobody authoritative, X and Y are candidates
  private static final String RESP_CAND = "{\"candidates\":[{\"url\":\""+X+"\"},{\"url\":\""+Y+"\"}]}";
  // the supplement to A: X is authoritative
  private static final String RESP_SUPP = "{\"authoritative\":[{\"url\":\""+X+"\"}]}";
  // the registry knows no server at all
  private static final String RESP_NONE = "{}";

  @BeforeAll
  static void setup() {
    TerminologyClientContext.setAllowNonConformantServers(true);
  }

  @AfterAll
  static void resetNonConformantServers() {
    TerminologyClientContext.setAllowNonConformantServers(false);
  }

  /** server address -> code systems it has CodeSystem resources for (complete content) */
  private final Map<String, Set<String>> hosted = new HashMap<>();
  /** server address -> code systems it has CodeSystem resources for, that say the content is not present */
  private final Map<String, Set<String>> hostedNotPresent = new HashMap<>();
  /** server address -> code systems its TerminologyCapabilities lists, without saying what the content is */
  private final Map<String, Set<String>> listed = new HashMap<>();
  /** server address -> code systems its TerminologyCapabilities lists, saying the content is not present */
  private final Map<String, Set<String>> listedNotPresent = new HashMap<>();
  /** server address -> how it fails when it's searched */
  private final Map<String, RuntimeException> failing = new HashMap<>();
  private boolean registryDown;
  /** servers that fail when they are asked what they support */
  private final Set<String> unreachable = new HashSet<>();
  /** "server|criteria" for every CodeSystem search made */
  private final List<String> searches = new ArrayList<>();

  private class TestManager extends TerminologyClientManager {
    TestManager() {
      super(TestingUtilities.getSharedWorkerContext().getModelContext(), new TestFactory(), quietLogger());
    }

    @Override
    protected JsonObject fetchRegistryJson(String request) throws IOException, JsonException {
      String json;
      if (registryDown) {
        throw new IOException("registry is down");
      }
      if (request.contains(enc(SUPP_A))) {
        json = RESP_SUPP;
      } else if (request.contains(enc(CS_A)) || request.contains(enc(CS_B))) {
        json = RESP_AUTH;
      } else if (request.contains(enc(CS_C))) {
        json = RESP_CAND;
      } else {
        json = RESP_NONE;
      }
      return JsonParser.parseObject(json);
    }
  }

  private static String enc(String url) {
    return org.hl7.fhir.utilities.Utilities.URLEncode(url);
  }

  private ITerminologyClientN makeFakeClient(final String address) {
    return (ITerminologyClientN) Proxy.newProxyInstance(TerminologyClientManagerRoutingTest.class.getClassLoader(),
        new Class<?>[] { ITerminologyClientN.class }, (proxy, method, args) -> {
      switch (method.getName()) {
      case "getAddress": return address;
      case "getUserAgent": return "fhir-core-tests";
      case "getCapabilitiesStatement":
        if (unreachable.contains(address)) {
          throw new EFhirClientException(0, "timed out", new IOException("timed out"));
        }
        return new CapabilityStatement();
      case "getCapabilitiesStatementQuick": return new CapabilityStatement();
      case "getTerminologyCapabilities": return terminologyCapabilities(address);
      case "search": return search(address, (String) args[1]);
      case "toString": return "fake client: " + address;
      case "equals": return proxy == args[0];
      case "hashCode": return System.identityHashCode(proxy);
      default:
        Class<?> rt = method.getReturnType();
        if (rt == boolean.class) return false;
        if (rt == int.class) return 0;
        if (rt == long.class) return 0L;
        return null;
      }
    });
  }

  private TerminologyCapabilities terminologyCapabilities(String address) {
    TerminologyCapabilities tc = new TerminologyCapabilities();
    for (String url : listed.getOrDefault(address, new HashSet<>())) {
      tc.addCodeSystem().setUri(url);
    }
    for (String url : listedNotPresent.getOrDefault(address, new HashSet<>())) {
      tc.addCodeSystem().setUri(url).setContent(CodeSystemContentMode.NOTPRESENT);
    }
    return tc;
  }

  private Bundle search(String address, String criteria) {
    searches.add(address+"|"+criteria);
    if (failing.containsKey(address)) {
      throw failing.get(address);
    }
    Bundle bnd = new Bundle();
    addCodeSystems(bnd, hosted.getOrDefault(address, new HashSet<>()), criteria, CodeSystemContentMode.COMPLETE);
    addCodeSystems(bnd, hostedNotPresent.getOrDefault(address, new HashSet<>()), criteria, CodeSystemContentMode.NOTPRESENT);
    return bnd;
  }

  private void addCodeSystems(Bundle bnd, Set<String> urls, String criteria, CodeSystemContentMode content) {
    for (String url : urls) {
      if (criteria.contains(org.hl7.fhir.utilities.Utilities.escapeUrl(url))) {
        CodeSystem cs = new CodeSystem();
        cs.setUrl(url);
        cs.setContent(content);
        bnd.addEntry().setResource(cs);
      }
    }
  }

  private class TestFactory implements ITerminologyClientFactoryN {
    @Override
    public ITerminologyClientN makeClientN(IModelContext context, String id, String url, String userAgent, ToolingClientLogger logger) throws URISyntaxException {
      return makeFakeClient(url);
    }
    @Override
    public String getVersion() {
      return "R4";
    }
  }

  private static ILoggingService quietLogger() {
    return new ILoggingService() {
      @Override
      public void logMessage(String message) {
      }
      @Override
      public void logDebugMessage(LogCategory category, String message) {
      }
    };
  }

  private TestManager makeManager() throws IOException {
    TestManager mgr = new TestManager();
    mgr.setMasterClient(makeFakeClient(MAIN), "http://main.example.org/tx-reg");
    return mgr;
  }

  private static Set<String> systems(String... urls) {
    Set<String> s = new HashSet<>();
    for (String u : urls) {
      s.add(u);
    }
    return s;
  }

  private static List<String> messages(TerminologyClientManager mgr) {
    List<String> res = new ArrayList<>();
    for (TerminologyClientManager.InternalLogEvent e : mgr.getInternalLog()) {
      res.add(e.getMessage());
    }
    return res;
  }

  private static boolean logged(TerminologyClientManager mgr, String prefix) {
    for (TerminologyClientManager.InternalLogEvent e : mgr.getInternalLog()) {
      if (e.getMessage() != null && e.getMessage().startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  @Test
  void testUnresolvedSystemDoesNotStopPartiallyAuthoritativeServer() throws IOException {
    // a value set drawing on several THO code systems plus one the registry knows nothing
    // about: MAIN is authoritative for all the known ones, so it's chosen, and no candidate
    // server is ever asked whether it has the code systems
    TestManager mgr = makeManager();
    TerminologyClientContext tc = mgr.chooseServer(null, systems(CS_A, CS_B, CS_UNKNOWN), false);
    assertEquals(MAIN, tc.getAddress());
    assertTrue(logged(mgr, "Found partially authoritative server"), "expected partially authoritative routing: "+messages(mgr));
    assertEquals(0, searches.size(), "no candidate should be checked: "+searches);
  }

  @Test
  void testCandidateCheckStopsAtFirstServerThatPasses() throws IOException {
    hosted.put(X, systems(CS_C));
    hosted.put(Y, systems(CS_C));
    TestManager mgr = makeManager();
    TerminologyClientContext tc = mgr.chooseServer(null, systems(CS_C, CS_UNKNOWN), false);
    assertEquals(X, tc.getAddress());
    assertTrue(logged(mgr, "Found candidate server"));
    assertEquals(1, searches.size(), "only the chosen candidate should be checked: "+searches);
    assertTrue(searches.get(0).startsWith(X+"|"));
  }

  @Test
  void testCandidateWithoutCodeSystemIsSkipped() throws IOException {
    hosted.put(Y, systems(CS_C));
    TestManager mgr = makeManager();
    TerminologyClientContext tc = mgr.chooseServer(null, systems(CS_C), false);
    assertEquals(Y, tc.getAddress());
    assertTrue(logged(mgr, "Candidate server "+X+" dropped for "+CS_C), "expected X to be dropped: "+messages(mgr));
  }

  @Test
  void testNoCandidateHasCodeSystemFallsBackToPrimary() throws IOException {
    TestManager mgr = makeManager();
    TerminologyClientContext tc = mgr.chooseServer(null, systems(CS_C), false);
    assertEquals(MAIN, tc.getAddress());
    assertEquals(2, searches.size(), "both candidates should have been checked: "+searches);
  }
  @Test
  void testCandidateWhoseCodeSystemSaysContentNotPresentIsSkipped() throws IOException {
    // a server that holds the concepts in its own tables, and says not-present, has to be
    // registered as authoritative to be used
    hostedNotPresent.put(X, systems(CS_C));
    hosted.put(Y, systems(CS_C));
    TestManager mgr = makeManager();
    TerminologyClientContext tc = mgr.chooseServer(null, systems(CS_C), false);
    assertEquals(Y, tc.getAddress());
    assertTrue(logged(mgr, "Candidate server "+X+" dropped for "+CS_C), "expected X to be dropped: "+messages(mgr));
  }

  @Test
  void testCandidateThatListsCodeSystemInTerminologyCapabilitiesIsUsedWithoutSearching() throws IOException {
    listed.put(X, systems(CS_C));
    TestManager mgr = makeManager();
    TerminologyClientContext tc = mgr.chooseServer(null, systems(CS_C), false);
    assertEquals(X, tc.getAddress());
    assertEquals(0, searches.size(), "the TerminologyCapabilities is enough: "+searches);
  }

  @Test
  void testCandidateWhoseTerminologyCapabilitiesSaysContentNotPresentIsUsedWithoutSearching() throws IOException {
    // listing a code system in TerminologyCapabilities says the server supports it, whatever
    // content it reports (e.g. a stub for a code system it holds in its own tables)
    listedNotPresent.put(X, systems(CS_C));
    hosted.put(Y, systems(CS_C));
    TestManager mgr = makeManager();
    TerminologyClientContext tc = mgr.chooseServer(null, systems(CS_C), false);
    assertEquals(X, tc.getAddress());
    assertEquals(0, searches.size(), "the TerminologyCapabilities is enough: "+searches);
  }

  private static ValueSet valueSetOnA(boolean requireSupplement) {
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/vs/a");
    vs.getCompose().addInclude().setSystem(CS_A);
    if (requireSupplement) {
      vs.addExtension(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED, new CanonicalType(SUPP_A));
    }
    return vs;
  }

  @Test
  void testRequiredSupplementRoutesToServerThatKnowsIt() throws IOException {
    // MAIN is authoritative for A, but the value set requires a supplement to A that only X
    // knows, and X is a candidate for A: the value set has to go to X
    TestManager mgr = makeManager();
    Set<String> systems = Set.of(CS_A); // immutable, as callers sometimes pass
    TerminologyClientContext tc = mgr.chooseServer(valueSetOnA(true), systems, false);
    assertEquals(X, tc.getAddress());
    assertTrue(logged(mgr, "Found partially authoritative server"), "expected partially authoritative routing: "+messages(mgr));
    assertEquals(Set.of(CS_A), systems);
  }

  @Test
  void testNoRequiredSupplementRoutesToAuthoritativeServer() throws IOException {
    TestManager mgr = makeManager();
    TerminologyClientContext tc = mgr.chooseServer(valueSetOnA(false), Set.of(CS_A), false);
    assertEquals(MAIN, tc.getAddress());
  }

  @Test
  void testIsKnownToEcosystem() throws IOException {
    TestManager mgr = makeManager();
    assertTrue(mgr.isKnownToEcosystem(SUPP_A));
    assertTrue(mgr.isKnownToEcosystem(CS_A));
    assertFalse(mgr.isKnownToEcosystem(CS_UNKNOWN));
  }

  @Test
  void testRequiredSupplementSingleServer() throws IOException {
    TestManager mgr = makeManager();
    TerminologyClientContext tc = mgr.chooseSingleServer(valueSetOnA(true), Set.of(CS_A), true);
    assertEquals(X, tc.getAddress());
  }

  private static RuntimeException status(int code) {
    return new EFhirClientException(code, "status "+code);
  }

  private static String serverThatCouldNotBeAsked(TerminologyClientManager mgr, String system) {
    return assertThrows(TerminologyClientManager.CandidateServerUnavailableException.class,
      () -> mgr.chooseServer(null, systems(system), false)).getServer();
  }

  @Test
  void testCandidateThatCannotBeAskedIsPassedOverForOneThatHasTheCodeSystem() throws IOException {
    failing.put(X, status(503));
    hosted.put(Y, systems(CS_C));
    TestManager mgr = makeManager();
    assertEquals(Y, mgr.chooseServer(null, systems(CS_C), false).getAddress());
  }

  @ParameterizedTest
  @ValueSource(ints = {401, 403, 407, 408, 429, 500, 502, 503, 504})
  void testRequestFailsWhenTheOnlyPossibleServerCannotBeAsked(int code) throws IOException {
    failing.put(X, status(code));
    TestManager mgr = makeManager();
    assertEquals(X, serverThatCouldNotBeAsked(mgr, CS_C));

    // and that isn't remembered: it's used once it answers
    failing.clear();
    hosted.put(X, systems(CS_C));
    assertEquals(X, mgr.chooseServer(null, systems(CS_C), false).getAddress());
  }

  @Test
  void testRequestFailsWhenTheOnlyPossibleServerCannotBeReached() throws IOException {
    unreachable.add(X);
    TestManager mgr = makeManager();
    var e = assertThrows(TerminologyClientManager.CandidateServerUnavailableException.class,
      () -> mgr.chooseServer(null, systems(CS_C), false));
    assertEquals(X, e.getServer());
    assertTrue(e.getMessage().contains("timed out"), e.getMessage());

    unreachable.clear();
    listed.put(X, systems(CS_C));
    assertEquals(X, mgr.chooseServer(null, systems(CS_C), false).getAddress());
  }

  @ParameterizedTest
  @ValueSource(ints = {400, 404, 405, 422})
  void testRefusedSearchMeansTheServerDoesNotHaveTheCodeSystem(int code) throws IOException {
    failing.put(X, status(code));
    failing.put(Y, status(code));
    TestManager mgr = makeManager();
    assertEquals(MAIN, mgr.chooseServer(null, systems(CS_C), false).getAddress());
    assertEquals(MAIN, mgr.chooseServer(null, systems(CS_C), false).getAddress());
    assertEquals(2, searches.size(), "that's an answer, so each server is asked once: "+searches);
  }

  @Test
  void testServerThatIsNotApprovedDoesNotFailTheRequest() throws IOException {
    TestManager mgr = makeManager();
    TerminologyClientContext.setAllowNonConformantServers(false);
    try {
      assertEquals(MAIN, mgr.chooseServer(null, systems(CS_C), false).getAddress());
    } finally {
      TerminologyClientContext.setAllowNonConformantServers(true);
    }
  }

  /** without the registry, the primary server is the only candidate, and it's used whether or not it can be checked */
  @Test
  void testPrimaryServerIsUsedWhenNeitherItNorTheRegistryCanBeAsked() throws IOException {
    registryDown = true;
    failing.put(MAIN, status(503));
    TestManager mgr = makeManager();
    assertEquals(MAIN, mgr.chooseServer(null, systems(CS_C), false).getAddress());
  }

  @Test
  void testServerThatKeepsFailingIsNotAskedAgain() throws IOException {
    failing.put(X, status(503));
    TestManager mgr = makeManager();
    for (int i = 0; i < 6; i++) {
      assertEquals(X, serverThatCouldNotBeAsked(mgr, CS_C));
    }
    assertEquals(4, searches.stream().filter(s -> s.startsWith(X)).count(), "searches: "+searches);
  }

  @Test
  void testAnAnswerResetsTheFailureCount() throws IOException {
    failing.put(X, status(503));
    TestManager mgr = makeManager();
    for (int i = 0; i < 3; i++) {
      serverThatCouldNotBeAsked(mgr, CS_C);
    }
    failing.clear();
    hosted.put(X, systems(CS_C));
    mgr.chooseServer(null, systems(CS_C), false);

    failing.put(X, status(503));
    searches.clear();
    for (int i = 0; i < 6; i++) {
      serverThatCouldNotBeAsked(mgr, CS_C+"|2.0");
    }
    assertEquals(4, searches.stream().filter(s -> s.startsWith(X)).count(), "searches: "+searches);
  }
}
