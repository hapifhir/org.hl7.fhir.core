package org.hl7.fhir.standalone.terminology.client;

import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.services.client.ITerminologyClientFactoryN;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.URISyntaxException;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Live ecosystem tests for language aware routing, using the Czech language claim for
 * EDQM Standard Terms (hl7-cz registers languages: {"cs": ["http://standardterms.edqm.eu"]},
 * with tx.hl7.cz hosting EDQM plus the Czech language designations).
 *
 * These tests talk to the real coordination server (tx-reg), but never to the terminology
 * servers themselves - the clients are fakes, so only routing is tested. The server can be
 * overridden with -Dtx.ecosystem.test.server=http://localhost:3001/r4, and the coordination
 * server with -Dtx.ecosystem.test.registry=http://localhost:3001/tx-reg, to test against a
 * local ecosystem.
 *
 * The tests skip (with a reason) when the ecosystem is unreachable, or when the coordination
 * server is not language aware yet (no languages / language-support properties in the resolve
 * response) - so they become live automatically once the updated registry server is deployed.
 * The Czech routing test also skips while the coordination server doesn't list tx.hl7.cz.
 */
public class TerminologyClientManagerEcosystemTest {

  private static final String MASTER = System.getProperty("tx.ecosystem.test.server", "http://tx.fhir.org/r4");
  private static final String REGISTRY = System.getProperty("tx.ecosystem.test.registry", FhirSettings.getTxEcosystem());
  private static final String EDQM = "http://standardterms.edqm.eu";
  private static final String CZ_SERVER = "https://tx.hl7.cz/r4";

  @BeforeAll
  public static void setup() {
    TerminologyClientContext.setAllowNonConformantServers(true);
  }

  @AfterAll
  static void resetNonConformantServers() {
    TerminologyClientContext.setAllowNonConformantServers(false);
  }

  private static String monitorUrl() {
    return REGISTRY;
  }

  /**
   * skip unless the coordination server is reachable AND language aware: a resolve with a
   * language must mark its entries (languages on authoritative matches, language-support
   * on candidates). Before the updated server is deployed, these tests skip rather than fail.
   */
  private static JsonObject assumeLanguageAwareEcosystem() {
    boolean languageAware = false;
    JsonObject json = null;
    try {
      json = JsonParser.parseObjectFromUrl(Utilities.pathURL(monitorUrl(),
          "resolve?fhirVersion=R4&url="+Utilities.URLEncode(EDQM)+"&language=cs"));
      for (JsonObject item : json.getJsonObjects("authoritative")) {
        if (item.has("languages")) {
          languageAware = true;
        }
      }
      for (JsonObject item : json.getJsonObjects("candidates")) {
        if (item.has("language-support")) {
          languageAware = true;
        }
      }
      Assumptions.assumeTrue(languageAware, "the coordination server at "+monitorUrl()+" is not language aware (yet)");
    } catch (Exception e) {
      Assumptions.assumeTrue(languageAware, "the ecosystem at "+monitorUrl()+" is not reachable: "+e.getMessage());
    }
    return json;
  }

  private static ITerminologyClientN makeFakeClient(final String address) {
    return (ITerminologyClientN) Proxy.newProxyInstance(TerminologyClientManagerEcosystemTest.class.getClassLoader(),
        new Class<?>[] { ITerminologyClientN.class }, (proxy, method, args) -> {
      switch (method.getName()) {
      case "getAddress": return address;
      case "getUserAgent": return "fhir-core-tests";
      case "getCapabilitiesStatement":
      case "getCapabilitiesStatementQuick": return new CapabilityStatement();
      case "getTerminologyCapabilities": return new TerminologyCapabilities();
      case "search": return new Bundle(); // it has nothing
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

  private static class TestFactory implements ITerminologyClientFactoryN {
    @Override
    public ITerminologyClientN makeClientN(IModelContext context, String id, String url, String userAgent, ToolingClientLogger logger) throws URISyntaxException {
      return makeFakeClient(url);
    }
    @Override
    public String getVersion() {
      return "R4";
    }
  }

  private TerminologyClientManager makeManager() throws IOException {
    TerminologyClientManager mgr = new TerminologyClientManager(TestingUtilities.getSharedWorkerContext().getModelContext(), new TestFactory(), new ILoggingService() {
      @Override
      public void logMessage(String message) {
      }
      @Override
      public void logDebugMessage(LogCategory category, String message) {
      }
    });
    mgr.setMasterClient(makeFakeClient(MASTER), REGISTRY);
    return mgr;
  }

  private Set<String> systems() {
    Set<String> s = new HashSet<>();
    s.add(EDQM);
    return s;
  }

  private boolean routedAuthoritatively(TerminologyClientManager mgr) {
    for (TerminologyClientManager.InternalLogEvent e : mgr.getInternalLog()) {
      if (e.getMessage() != null && e.getMessage().startsWith("Found authoritative server")) {
        return true;
      }
    }
    return false;
  }

  @Test
  public void testEdqmInCzechRoutesToCzechServer() throws IOException {
    JsonObject resolution = assumeLanguageAwareEcosystem();
    Assumptions.assumeTrue(resolution.getJsonObjects("authoritative").stream().anyMatch(server -> CZ_SERVER.equals(server.asString("url"))),
        "the coordination server at "+monitorUrl()+" doesn't list "+CZ_SERVER+" at the moment");
    TerminologyClientManager mgr = makeManager();
    TerminologyClientContext tc = mgr.chooseServer(null, systems(), false, "cs");
    assertEquals("a Czech-language EDQM request should route to the server with the Czech language claim",
        CZ_SERVER, tc.getAddress());
    assertTrue(routedAuthoritatively(mgr), "the Czech server should be chosen via its authoritative (language) claim");
  }

  @Test
  public void testEdqmWithoutLanguageIsNotAuthoritativelyRouted() throws IOException {
    assumeLanguageAwareEcosystem();
    TerminologyClientManager mgr = makeManager();
    mgr.chooseServer(null, systems(), false);
    // nobody makes a language independent authoritative claim for EDQM, and the Czech
    // language claim must be invisible to a language-free request
    assertTrue(!routedAuthoritatively(mgr),
        "a language-free EDQM request must not be routed via the Czech language claim");
  }
}
