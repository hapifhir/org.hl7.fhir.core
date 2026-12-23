package org.hl7.fhir.standalone.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.services.client.ITerminologyClientFactoryN;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

/**
 * The expansion parameters can fix the version of a code system, and the server is chosen for that version: also by a
 * copy of the context, after the parameters change, and in a later run that uses the same cache folder.
 * <p>
 * The registry is a local web server, and the terminology servers are mocks.
 */
class FixedVersionRoutingTests {

  private static final String SCT = "http://snomed.info/sct";
  private static final String SCT_AU = SCT + "|http://snomed.info/sct/32506021000036107";
  private static final String MAIN = "https://main.example.org/fhir";
  private static final String AU = "https://au.example.org/fhir";
  private static final String GERMAN = "https://de.example.org/fhir";

  @TempDir
  Path folder;
  @TempDir
  Path connectFolder;
  private MockWebServer registry;
  private String registryUrl;

  private static class MockClientFactory implements ITerminologyClientFactoryN {
    @Override
    public ITerminologyClientN makeClientN(IModelContext context, String id, String url, String userAgent, ToolingClientLogger logger) {
      return makeClient(url);
    }

    @Override
    public String getVersion() {
      return "5.0";
    }
  }

  @BeforeEach
  void setup() throws Exception {
    TerminologyClientContext.setAllowNonConformantServers(true);
    ManagedWebAccess.setSsrfProtectionEnabled(false); // the registry is http, on localhost
    registry = new MockWebServer();
    registry.setDispatcher(new Dispatcher() {
      @Override
      public MockResponse dispatch(RecordedRequest request) {
        String query = URLDecoder.decode(request.getPath(), StandardCharsets.UTF_8);
        String server = query.contains(SCT_AU) ? AU : query.contains("language=de") ? GERMAN : MAIN;
        return new MockResponse().setHeader("Content-Type", "application/json")
          .setBody("{\"formatVersion\":\"1\",\"authoritative\":[{\"server-name\":\"test\",\"url\":\"" + server + "\"}]}");
      }
    });
    registry.start();
    registryUrl = registry.url("/tx-reg").toString();
  }

  @AfterEach
  void teardown() throws Exception {
    ManagedWebAccess.setSsrfProtectionEnabled(true);
    registry.shutdown();
    TerminologyClientContext.setAllowNonConformantServers(false);
  }

  private static ITerminologyClientN makeClient(String address) {
    ITerminologyClientN client = mock(ITerminologyClientN.class);
    when(client.getAddress()).thenReturn(address);
    CapabilityStatement cs = new CapabilityStatement();
    cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion("test"));
    when(client.getCapabilitiesStatement()).thenReturn(cs);
    when(client.getCapabilitiesStatementQuick()).thenReturn(cs);
    when(client.getTerminologyCapabilities()).thenReturn(new TerminologyCapabilities());
    return client;
  }

  /** a context that is connected to the main server and the registry, as at the start of a run */
  private SimpleWorkerContext makeContext(Parameters parameters) throws Exception {
    SimpleWorkerContext context = new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
    // off the shared context's cache before connecting, which saves what the server says about itself
    context.initTxCache(connectFolder.toString());
    // connected before the cache folder is loaded: the shared context may already use another registry, and routes that were saved for one registry
    // are dropped when they are loaded while another is in use
    context.connectToTSServer(new MockClientFactory(), makeClient(MAIN), registryUrl);
    context.initTxCache(folder.toString());
    context.setExpansionParameters(parameters);
    return context;
  }

  private Parameters australian() {
    Parameters p = new Parameters();
    p.addParameter("system-version", new CanonicalType(SCT_AU));
    return p;
  }

  private String serverFor(SimpleWorkerContext context, boolean expand) {
    return context.getTxClientManager().chooseServer(null, Set.of(SCT), expand).getAddress();
  }

  private String serverFor(SimpleWorkerContext context, String system) {
    return context.getTxClientManager().chooseServer(null, Set.of(system), false).getAddress();
  }

  @Test
  void copyChoosesTheServerForTheFixedVersion() throws Exception {
    SimpleWorkerContext copy = new SimpleWorkerContext(makeContext(australian()));

    assertEquals(AU, serverFor(copy, false));
  }

  @Test
  void copyChoosesTheServerForTheDisplayLanguage() throws Exception {
    Parameters german = new Parameters();
    german.addParameter("displayLanguage", "de");
    SimpleWorkerContext copy = new SimpleWorkerContext(makeContext(german));

    assertEquals(GERMAN, serverFor(copy, true));
  }

  @Test
  void changingTheParametersOfACopyLeavesTheOriginalAlone() throws Exception {
    SimpleWorkerContext original = makeContext(australian());
    SimpleWorkerContext copy = new SimpleWorkerContext(original);
    copy.setExpansionParameters(new Parameters());

    assertEquals(MAIN, serverFor(copy, false));
    assertEquals(AU, serverFor(original, false));
  }

  @Test
  void capabilitiesOfAServerTheCopyAddsAreCached() throws Exception {
    SimpleWorkerContext original = makeContext(australian());
    SimpleWorkerContext copy = new SimpleWorkerContext(original);
    serverFor(copy, false);

    assertTrue(original.getTxCache().hasTerminologyCapabilities(AU));
  }

  @Test
  void changingTheFixedVersionChangesTheServer() throws Exception {
    SimpleWorkerContext context = makeContext(new Parameters());
    assertEquals(MAIN, serverFor(context, false));
    context.setExpansionParameters(australian());
    assertEquals(AU, serverFor(context, false));
    context.setExpansionParameters(new Parameters());
    assertEquals(MAIN, serverFor(context, false));

    assertEquals(2, registry.getRequestCount(), "the registry is asked once about each version");
  }

  /** force-system-version applies whatever version the value set asks for, and ahead of system-version */
  @Test
  void aForcedVersionReplacesTheVersionAskedFor() throws Exception {
    Parameters p = new Parameters();
    p.addParameter("system-version", new CanonicalType(SCT + "|http://snomed.info/sct/900000000000207008"));
    p.addParameter("force-system-version", new CanonicalType(SCT_AU));
    SimpleWorkerContext context = makeContext(p);

    assertEquals(AU, serverFor(context, SCT));
    assertEquals(AU, serverFor(context, SCT + "|http://snomed.info/sct/900000000000207008"));
  }

  @Test
  void aDefaultVersionDoesNotReplaceTheVersionAskedFor() throws Exception {
    assertEquals(MAIN, serverFor(makeContext(australian()), SCT + "|http://snomed.info/sct/900000000000207008"));
  }

  /** a displayLanguage that was added for the locale, not by the user, changes with it */
  @Test
  void changingTheLocaleChangesTheServer() throws Exception {
    Parameters english = new Parameters();
    english.addParameter("displayLanguage", "en");
    english.getParameterList().get(0).setUserData(UserDataNames.auto_added_parameter, true);
    SimpleWorkerContext context = makeContext(english);
    assertEquals(MAIN, serverFor(context, true));

    context.setLocale(Locale.GERMAN);

    assertEquals(GERMAN, serverFor(context, true));
  }

  @Test
  void savedRouteIsOnlyUsedForItsOwnVersion() throws Exception {
    assertEquals(AU, serverFor(makeContext(australian()), false));

    assertEquals(MAIN, serverFor(makeContext(new Parameters()), false));
    assertEquals(AU, serverFor(makeContext(australian()), false));
    assertEquals(2, registry.getRequestCount(), "the last run uses the route the first one saved");
  }

  /** older versions saved the route for the fixed version as the route for the code system without a version */
  @Test
  void routeSavedByAnOlderVersionIsAskedForAgain() throws Exception {
    Files.writeString(folder.resolve("system-map.json"), "{\"registry\":\"" + registryUrl + "\",\"systems\":[{\"system\":\"" + SCT
      + "\",\"url\":\"" + SCT_AU + "\",\"authoritative\":[\"" + AU + "\"],\"candidates\":[]}]}");

    assertEquals(MAIN, serverFor(makeContext(new Parameters()), false));
  }
}
