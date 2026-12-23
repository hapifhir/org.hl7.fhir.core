package org.hl7.fhir.standalone.terminology.client;

import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.client.ITerminologyClientFactoryN;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyCache;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.json.JsonException;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.SocketTimeoutException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A lookup that failed (registry or terminology server down, timeout, error) must not be
 * persisted in the tx cache as if it were an answer, or every later run reuses it. A server
 * that answered 'not found' is still remembered.
 *
 * No network access: the registry is faked by overriding fetchRegistryJson(), and the
 * terminology clients are dynamic proxies.
 */
class TerminologyClientManagerFailureTest {

  private static final String MAIN = "https://main.example.org/r4";
  private static final String CS = "https://example.org/cs/colours";
  private static final String VS = "https://example.org/vs/colours";
  private static final String RESP = "{\"formatVersion\":\"1\",\"authoritative\":[{\"server-name\":\"Main\",\"url\":\""+MAIN+"\"}]}";

  @TempDir
  Path folder;

  @BeforeAll
  static void setup() {
    TerminologyClientContext.setAllowNonConformantServers(true);
  }

  @AfterAll
  static void resetNonConformantServers() {
    TerminologyClientContext.setAllowNonConformantServers(false);
  }

  private static class TestManager extends TerminologyClientManager {
    boolean registryDown;
    String response = RESP;

    TestManager(ITerminologyClientFactoryN factory) {
      super(TestingUtilities.getSharedWorkerContext().getModelContext(), factory, new ILoggingService() {
        @Override
        public void logMessage(String message) {
        }
        @Override
        public void logDebugMessage(LogCategory category, String message) {
        }
      });
    }

    @Override
    protected JsonObject fetchRegistryJson(String request) throws IOException, JsonException {
      if (registryDown) {
        throw new SocketTimeoutException("Read timed out");
      }
      return JsonParser.parseObject(response);
    }
  }

  // serverDown: every search fails; otherwise every search is answered with an empty bundle (not found)
  private static ITerminologyClientN makeFakeClient(final String address, final boolean serverDown) {
    return makeFakeClient(address, serverDown, false);
  }

  // expandDown: every $expand fails; otherwise it is answered with nothing
  private static ITerminologyClientN makeFakeClient(final String address, final boolean serverDown, final boolean expandDown) {
    return makeFakeClient(address, serverDown, expandDown, null);
  }

  // searchResult: what every search is answered with (when it doesn't fail), and what a read finds
  private static ITerminologyClientN makeFakeClient(final String address, final boolean serverDown, final boolean expandDown, final Bundle searchResult) {
    return (ITerminologyClientN) Proxy.newProxyInstance(TerminologyClientManagerFailureTest.class.getClassLoader(),
        new Class<?>[] { ITerminologyClientN.class }, (proxy, method, args) -> {
      switch (method.getName()) {
      case "getAddress": return address;
      case "getUserAgent": return "fhir-core-tests";
      case "getCapabilitiesStatement":
      case "getCapabilitiesStatementQuick": return new CapabilityStatement();
      case "getTerminologyCapabilities": return new TerminologyCapabilities();
      case "search":
        if (serverDown) {
          throw new SocketTimeoutException("Read timed out");
        }
        return searchResult != null ? searchResult : new Bundle();
      case "read":
        if (searchResult != null) {
          for (Bundle.BundleEntryComponent be : searchResult.getEntryList()) {
            if (be.getResource().getIdBase().equals(args[1])) {
              return be.getResource();
            }
          }
        }
        return null;
      case "expandValueset":
        if (expandDown) {
          throw new SocketTimeoutException("Read timed out");
        }
        return null;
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

  private TestManager makeManager(boolean registryDown, boolean serverDown) throws IOException {
    return makeManager(registryDown, serverDown, null);
  }

  private TestManager makeManager(boolean registryDown, boolean serverDown, Bundle searchResult) throws IOException {
    TestManager mgr = new TestManager(factory(serverDown, searchResult));
    mgr.registryDown = registryDown;
    mgr.setCache(makeCache());
    mgr.setMasterClient(makeFakeClient(MAIN, serverDown, false, searchResult), "http://main.example.org/tx-reg");
    return mgr;
  }

  private static ITerminologyClientFactoryN factory(boolean serverDown) {
    return factory(serverDown, null);
  }

  private static ITerminologyClientFactoryN factory(boolean serverDown, Bundle searchResult) {
    return new ITerminologyClientFactoryN() {
      @Override
      public ITerminologyClientN makeClientN(IModelContext context, String id, String url, String userAgent, ToolingClientLogger logger) throws URISyntaxException {
        return makeFakeClient(url, serverDown, false, searchResult);
      }
      @Override
      public String getVersion() {
        return "R4";
      }
    };
  }

  private TerminologyCache makeCache() throws IOException {
    return new TerminologyCache(new Object(), folder.toString(), TestingUtilities.getSharedWorkerContext());
  }

  private String systemMap() throws IOException {
    File f = folder.resolve("system-map.json").toFile();
    return f.exists() ? FileUtilities.fileToString(f) : "";
  }

  @Test
  void registryFailureIsNotPersisted() throws IOException {
    TestManager mgr = makeManager(true, false);
    mgr.chooseServer(null, Set.of(CS), false);
    assertFalse(systemMap().contains(CS), "a fallback after a registry failure must not be persisted");

    mgr = makeManager(false, false);
    mgr.chooseServer(null, Set.of(CS), false);
    assertTrue(systemMap().contains(CS), "a registry answer is persisted");
  }

  @Test
  void serverFailureIsAFailedLookup() throws IOException {
    TestManager mgr = makeManager(false, true);
    assertNull(mgr.findValueSetOnServer(VS));
    assertTrue(mgr.lookupFailed(VS));
    assertNull(mgr.findCodeSystemOnServer(CS));
    assertTrue(mgr.lookupFailed(CS));
  }

  @Test
  void registryFailureIsAFailedLookup() throws IOException {
    TestManager mgr = makeManager(true, false);
    assertNull(mgr.findValueSetOnServer(VS));
    assertTrue(mgr.lookupFailed(VS));
    assertNull(mgr.findCodeSystemOnServer(CS));
    assertTrue(mgr.lookupFailed(CS));
  }

  @Test
  void lookupsStayFailedOnceTheRegistryIsSwitchedOff() throws IOException {
    TestManager mgr = makeManager(true, false);
    for (int i = 0; i < 4; i++) {
      mgr.findValueSetOnServer(VS + i);
    }
    // the registry is now switched off for this run, so lookups skip it
    assertNull(mgr.findValueSetOnServer(VS));
    assertTrue(mgr.lookupFailed(VS));
    assertNull(mgr.findCodeSystemOnServer(CS));
    assertTrue(mgr.lookupFailed(CS));

    // and in a copy of the manager
    TestManager copy = new TestManager(factory(false));
    copy.copy(mgr);
    assertNull(copy.findCodeSystemOnServer(CS + "-copy"));
    assertTrue(copy.lookupFailed(CS + "-copy"));

    // a new master server starts afresh
    mgr.setMasterClient(makeFakeClient(MAIN, false), null);
    assertNull(mgr.findValueSetOnServer(VS));
    assertFalse(mgr.lookupFailed(VS));
  }

  @Test
  void chooseServerFailsOnlyWhenTheRegistryDoes() throws IOException {
    TestManager mgr = makeManager(false, false);
    mgr.response = "{\"formatVersion\":\"1\"}";
    // the registry says no server has it: an answer
    assertNull(mgr.chooseServer(VS, true));
    assertFalse(mgr.lookupFailed(VS));
    mgr.registryDown = true;
    assertNull(mgr.chooseServer(VS + "-2", true));
    assertTrue(mgr.lookupFailed(VS + "-2"));
  }

  @Test
  void notFoundIsAnAnswer() throws IOException {
    TestManager mgr = makeManager(false, false);
    assertNull(mgr.findValueSetOnServer(VS));
    assertFalse(mgr.lookupFailed(VS));
    assertNull(mgr.findCodeSystemOnServer(CS));
    assertFalse(mgr.lookupFailed(CS));
  }

  @Test
  void failedLookupsAreKeptForTheRunButNotSaved() throws IOException {
    TerminologyCache cache = makeCache();
    cache.cacheValueSet(VS, null, false);
    cache.cacheCodeSystem(CS, null, false);
    cache.cacheValueSet(VS + "-known", null, true);
    cache.cacheCodeSystem(CS + "-known", null);
    assertTrue(cache.hasValueSet(VS));
    assertTrue(cache.hasCodeSystem(CS));

    TerminologyCache next = makeCache();
    assertFalse(next.hasValueSet(VS));
    assertFalse(next.hasCodeSystem(CS));
    assertTrue(next.hasValueSet(VS + "-known"));
    assertTrue(next.hasCodeSystem(CS + "-known"));
  }

  @Test
  void implicitValueSetExpandFailureIsAFailedLookup() throws IOException {
    // not on the server, so it's $expand-ed to see if the server can do it
    String sct = "http://snomed.info/sct?fhir_vs=isa/123";
    TestManager mgr = makeManager(false, false);
    mgr.setExpansionParameters(new Parameters());
    assertNull(mgr.findValueSetOnServer(sct));
    assertFalse(mgr.lookupFailed(sct));

    mgr.setMasterClient(makeFakeClient(MAIN, false, true), "http://main.example.org/tx-reg");
    assertNull(mgr.findValueSetOnServer(sct));
    assertTrue(mgr.lookupFailed(sct));
  }

  private static ValueSet valueSet(String id, String url) {
    ValueSet vs = new ValueSet();
    vs.setId(id);
    vs.setUrl(url);
    vs.setVersion("20260321");
    return vs;
  }

  @Test
  void aValueSetIsFoundByItsUrlNotByAPrefixOfAnother() throws IOException {
    // a server that left matches the url answers ...1267.3 with ...1267.39 too, and ...1267.39 sorts last
    String url = "http://cts.nlm.nih.gov/fhir/ValueSet/2.16.840.1.113762.1.4.1267.3";
    Bundle both = new Bundle();
    both.addEntry().setResource(valueSet("vs3", url));
    both.addEntry().setResource(valueSet("vs39", url + "9"));
    TestManager mgr = makeManager(false, false, both);
    TerminologyCache.SourcedValueSet svs = mgr.findValueSetOnServer(url);
    assertNotNull(svs);
    assertEquals(url, svs.getVs().getUrl());
    svs = mgr.findValueSetOnServer(url + "|20260321");
    assertNotNull(svs);
    assertEquals(url, svs.getVs().getUrl());

    // only the other one: not found (an answer, not a failure)
    Bundle other = new Bundle();
    other.addEntry().setResource(valueSet("vs39", url + "9"));
    mgr = makeManager(false, false, other);
    assertNull(mgr.findValueSetOnServer(url));
    assertFalse(mgr.lookupFailed(url));
  }
}
