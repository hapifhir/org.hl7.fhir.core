package org.hl7.fhir.standalone.context;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientFactoryN;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A worker context that starts from recorded metadata (TerminologyClientManager.setUseRecordedMetadata), when what was
 * recorded about a server is out of date, or the server can't be reached. The registry is a local web server, and the
 * terminology servers are mocks.
 */
class RecordedMetadataContextTests {

  private static final String SYSTEM = "http://candidate.test/cs";
  private static final String MAIN = "https://main.example.org/fhir";
  private static final String CANDIDATE = "https://candidate.example.org/fhir";

  @TempDir
  Path folder;
  private MockWebServer registry;

  @BeforeEach
  void setUp() throws IOException {
    TerminologyClientContext.setAllowNonConformantServers(true);
    ManagedWebAccess.setSsrfProtectionEnabled(false); // the registry is http, on localhost
    registry = new MockWebServer();
    registry.setDispatcher(new Dispatcher() {
      @Override
      public MockResponse dispatch(RecordedRequest request) {
        return new MockResponse().setHeader("Content-Type", "application/json")
          .setBody("{\"formatVersion\":\"1\",\"candidates\":[{\"server-name\":\"test\",\"url\":\"" + CANDIDATE + "\"}]}");
      }
    });
    registry.start();
  }

  @AfterEach
  void tearDown() throws IOException {
    ManagedWebAccess.setSsrfProtectionEnabled(true);
    registry.shutdown();
    TerminologyClientContext.setAllowNonConformantServers(false);
  }

  private static ITerminologyClientN client(String address, String version, String... systems) {
    ITerminologyClientN client = mock(ITerminologyClientN.class);
    when(client.getAddress()).thenReturn(address);
    when(client.getCapabilitiesStatement()).thenAnswer(inv -> statement(version));
    when(client.getTerminologyCapabilities()).thenAnswer(inv -> {
      TerminologyCapabilities tc = new TerminologyCapabilities();
      tc.getSoftware().setVersion(version);
      for (String system : systems) {
        tc.addCodeSystem().setUri(system);
      }
      return tc;
    });
    when(client.search(any(), any())).thenReturn(new Bundle());
    when(client.validateCS(any())).thenAnswer(inv -> valid());
    return client;
  }

  private static CapabilityStatement statement(String version) {
    CapabilityStatement cs = new CapabilityStatement();
    cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion(version));
    return cs;
  }

  private static Parameters valid() {
    Parameters valid = new Parameters();
    valid.addParameter("result", true);
    valid.addParameter("system", SYSTEM);
    valid.addParameter("code", "a");
    valid.addParameter("display", "A");
    return valid;
  }

  /** a run: a new context on the same cache folder */
  private SimpleWorkerContext run(ITerminologyClientN main, ITerminologyClientN candidate) throws IOException {
    ITerminologyClientFactoryN factory = mock(ITerminologyClientFactoryN.class);
    try {
      when(factory.makeClientN(any(), any(), any(), any(), any())).thenReturn(candidate);
    } catch (URISyntaxException e) {
      throw new IOException(e);
    }
    when(factory.getVersion()).thenReturn("5.0");
    SimpleWorkerContext context = new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
    context.initTxCache(folder.toString());
    context.getTxClientManager().setUseRecordedMetadata(true);
    context.connectToTSServer(factory, main, registry.url("/tx-reg").toString());
    context.setExpansionParameters(new Parameters());
    context.setCanRunWithoutTerminology(true);
    return context;
  }

  /** a run that records both servers */
  private void record(String... systems) throws IOException {
    route(run(client(MAIN, "1"), client(CANDIDATE, "1", systems)));
  }

  private static String route(SimpleWorkerContext context) {
    return context.getTxClientManager().chooseServer(null, Set.of(SYSTEM), false).getAddress();
  }

  private static ValidationResult validate(SimpleWorkerContext context, String code) {
    return context.validateCode(ValidationOptions.defaults(), new Coding().setSystem(SYSTEM).setCode(code), null);
  }

  private static ValueSet valueSet() {
    ValueSet vs = new ValueSet();
    vs.setUrl("http://candidate.test/vs").setStatus(PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(SYSTEM);
    return vs;
  }

  /** the server's status is about its metadata: it isn't its answer about the value set, so it isn't kept for later runs */
  @Test
  void aFailureToConnectIsNotKeptAsTheExpansion() throws IOException {
    record(SYSTEM);
    ITerminologyClientN candidate = client(CANDIDATE, "1", SYSTEM);
    doThrow(new FHIRException("Error fetching the server's conformance statement: not found", new EFhirClientException(404, "not found")))
      .when(candidate).getCapabilitiesStatement();
    var outcome = run(client(MAIN, "1"), candidate).expandVS(valueSet(), true, false);
    assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, outcome.getErrorClass(), outcome.getError());
    verify(candidate, never()).expandValueset(any(), any());

    ITerminologyClientN working = client(CANDIDATE, "1", SYSTEM);
    ValueSet expanded = valueSet();
    expanded.getExpansion().setTotal(0);
    when(working.expandValueset(any(), any())).thenReturn(expanded);
    outcome = run(client(MAIN, "1"), working).expandVS(valueSet(), true, false);
    assertNull(outcome.getError());
    verify(working).expandValueset(any(), any());
  }

  @Test
  void aServerThatNoLongerSupportsTheCodeSystemIsNotUsedOnceItIsContacted() throws IOException {
    record(SYSTEM);
    SimpleWorkerContext context = run(client(MAIN, "2"), client(CANDIDATE, "2"));

    assertEquals(CANDIDATE, route(context), "what was recorded is all that's known");
    assertTrue(context.getTxSupportInfo(SYSTEM, null).isSupported());
    validate(context, "a");

    assertEquals(MAIN, route(context));
    assertFalse(context.getTxSupportInfo(SYSTEM, null).isSupported());
  }

  @Test
  void aServerThatSupportsTheCodeSystemNowIsUsed() throws IOException {
    record();
    ITerminologyClientN candidate = client(CANDIDATE, "2", SYSTEM);
    SimpleWorkerContext context = run(client(MAIN, "2"), candidate);

    // it isn't recorded as supporting it, so it's asked
    assertEquals(CANDIDATE, route(context));
    verify(candidate).getCapabilitiesStatement();
    assertTrue(context.getTxSupportInfo(SYSTEM, null).isSupported());
  }

  /** there's no other server to use instead: see setUseRecordedMetadata */
  @Test
  void aRecordedServerThatIsDownIsAnErrorUntilItAnswers() throws IOException {
    record(SYSTEM);
    ITerminologyClientN main = client(MAIN, "1");
    ITerminologyClientN candidate = client(CANDIDATE, "1", SYSTEM);
    doThrow(new EFhirClientException(0, "timed out", new IOException("timed out"))).when(candidate).getCapabilitiesStatement();
    SimpleWorkerContext context = run(main, candidate);

    ValidationResult result = validate(context, "a");
    assertFalse(result.isOk());
    assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, result.getErrorClass(), result.getMessage());
    verify(main, never()).validateCS(any());
    assertFalse(context.isNoTerminologyServer());

    doReturn(statement("1")).when(candidate).getCapabilitiesStatement();
    // (another code: a request that failed isn't made again for a while)
    result = validate(context, "b");
    assertTrue(result.isOk(), result.getMessage());
  }
}
