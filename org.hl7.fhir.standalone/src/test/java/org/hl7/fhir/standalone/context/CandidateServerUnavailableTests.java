package org.hl7.fhir.standalone.context;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeableConcept;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientFactoryN;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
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
 * When the only server that might support a code system can't be asked, a request that needs it fails with a server
 * error. It doesn't go to the primary server, which would say the code system is unknown, and nothing is remembered, so
 * the request works once the server answers.
 * <p>
 * The registry is a local web server, and the terminology servers are mocks.
 */
class CandidateServerUnavailableTests {

  private static final String SYSTEM = "http://candidate.test/cs";
  private static final String MAIN = "https://main.example.org/fhir";
  private static final String CANDIDATE = "https://candidate.example.org/fhir";

  @TempDir
  Path folder;
  private MockWebServer registry;
  private volatile boolean registryDown;
  private ITerminologyClientN main;
  private ITerminologyClientN candidate;
  private SimpleWorkerContext context;

  private class MockClientFactory implements ITerminologyClientFactoryN {
    @Override
    public ITerminologyClientN makeClientN(IModelContext context, String id, String url, String userAgent, ToolingClientLogger logger) {
      return candidate;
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
        if (registryDown) {
          return new MockResponse().setResponseCode(503);
        }
        return new MockResponse().setHeader("Content-Type", "application/json")
          .setBody("{\"formatVersion\":\"1\",\"candidates\":[{\"server-name\":\"test\",\"url\":\"" + CANDIDATE + "\"}]}");
      }
    });
    registry.start();

    main = makeClient(MAIN);
    candidate = makeClient(CANDIDATE);
    doThrow(new EFhirClientException(0, "timed out", new IOException("timed out"))).when(candidate).getCapabilitiesStatement();

    context = new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
    context.initTxCache(folder.toString());
    context.connectToTSServer(new MockClientFactory(), main, registry.url("/tx-reg").toString());
    context.setExpansionParameters(new Parameters());
    context.setCanRunWithoutTerminology(true);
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
    when(client.getCapabilitiesStatement()).thenReturn(capabilities());
    when(client.getCapabilitiesStatementQuick()).thenReturn(capabilities());
    when(client.getTerminologyCapabilities()).thenReturn(new TerminologyCapabilities());
    when(client.search(any(), any())).thenReturn(new Bundle());
    return client;
  }

  private static CapabilityStatement capabilities() {
    CapabilityStatement cs = new CapabilityStatement();
    cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion("test"));
    return cs;
  }

  /** the server answers now: it supports the code system, and every code in it is valid */
  private void candidateAnswers() {
    doReturn(capabilities()).when(candidate).getCapabilitiesStatement();
    TerminologyCapabilities tc = new TerminologyCapabilities();
    tc.addCodeSystem().setUri(SYSTEM);
    when(candidate.getTerminologyCapabilities()).thenReturn(tc);
    when(candidate.validateCS(any())).thenReturn(valid());
  }

  private static Parameters valid() {
    Parameters valid = new Parameters();
    valid.addParameter("result", true);
    valid.addParameter("system", SYSTEM);
    valid.addParameter("code", "a");
    valid.addParameter("display", "A");
    return valid;
  }

  private static Coding coding() {
    return new Coding().setSystem(SYSTEM).setCode("a");
  }

  private static void assertServerError(ValidationResult result) {
    assertFalse(result.isOk());
    assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, result.getErrorClass(), result.getMessage());
    assertTrue(result.getMessage().contains(CANDIDATE), result.getMessage());
  }

  @Test
  void validatingACodingFailsUntilTheServerAnswers() {
    assertServerError(context.validateCode(ValidationOptions.defaults(), coding(), null));
    verify(main, never()).validateCS(any());

    candidateAnswers();
    ValidationResult result = context.validateCode(ValidationOptions.defaults(), coding(), null);
    assertTrue(result.isOk(), result.getMessage());
  }

  @Test
  void validatingACodeableConceptFailsUntilTheServerAnswers() {
    assertServerError(context.validateCode(ValidationOptions.defaults(), new CodeableConcept().addCoding(coding()), valueSet()));
    verify(main, never()).validateVS(any());

    candidateAnswers();
    when(candidate.validateVS(any())).thenReturn(valid());
    ValidationResult result = context.validateCode(ValidationOptions.defaults(), new CodeableConcept().addCoding(coding()), valueSet());
    assertTrue(result.isOk(), result.getMessage());
  }

  /** the CodeableConcept is valid by the other coding, so whether this one is doesn't matter */
  @Test
  void aCodeableConceptIsValidByAnotherCoding() {
    CodeSystem local = new CodeSystem();
    local.setUrl("http://local.test/cs").setStatus(PublicationStatus.ACTIVE);
    local.setContent(CodeSystemContentMode.COMPLETE);
    local.addConcept().setCode("x");
    context.cacheResource(local);
    ValueSet vs = valueSet();
    vs.getCompose().addInclude().setSystem(local.getUrl());
    CodeableConcept cc = new CodeableConcept().addCoding(coding());
    cc.addCoding().setSystem(local.getUrl()).setCode("x");

    ValidationResult result = context.validateCode(ValidationOptions.defaults(), cc, vs);
    assertTrue(result.isOk(), result.getMessage());
  }

  @Test
  void validatingACodingInAValueSetFails() {
    assertServerError(context.validateCode(ValidationOptions.defaults(), coding(), valueSet()));
  }

  @Test
  void validatingACodeWithNoSystemFails() {
    assertServerError(context.validateCode(ValidationOptions.defaults().withGuessSystem(), "a", valueSet()));
  }

  @Test
  void everyCodeInABatchFails() {
    List<CodingValidationRequest> codes = List.of(new CodingValidationRequest(coding()), new CodingValidationRequest(coding().setCode("b")));
    context.validateCodeBatch(ValidationOptions.defaults(), codes, null, false);

    for (CodingValidationRequest code : codes) {
      assertServerError(code.getResult());
    }
  }

  @Test
  void expandingAValueSetFails() {
    var outcome = context.expandVS(valueSet(), true, false);

    assertNull(outcome.getValueset());
    assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, outcome.getErrorClass());
    assertTrue(outcome.getError().contains(CANDIDATE), outcome.getError());
  }

  @Test
  void subsumptionIsNotKnown() {
    assertNull(context.subsumes(ValidationOptions.defaults(), coding(), coding().setCode("b")));
    verify(main, never()).subsumes(any());
  }

  @Test
  void lookupIsMadeAgainOnceTheServerAnswers() {
    assertNull(context.lookupProperties(ValidationOptions.defaults(), SYSTEM, null, "a", Set.of("p")));
    verify(main, never()).lookupCode(any(Parameters.class));

    candidateAnswers();
    when(candidate.lookupCode(any(Parameters.class))).thenReturn(new Parameters());
    context.lookupProperties(ValidationOptions.defaults(), SYSTEM, null, "a", Set.of("p"));
    verify(candidate).lookupCode(any(Parameters.class));
  }

  @Test
  void aServerThatKeepsFailingIsAskedAgainAfterACacheIsLost() {
    for (int i = 0; i < 6; i++) {
      assertServerError(context.validateCode(ValidationOptions.defaults(), coding().setCode("c" + i), null));
    }
    candidateAnswers();
    assertServerError(context.validateCode(ValidationOptions.defaults(), coding(), null));

    context.getTxClientManager().serverCacheLost();
    ValidationResult result = context.validateCode(ValidationOptions.defaults(), coding(), null);
    assertTrue(result.isOk(), result.getMessage());
  }

  @Test
  void theRegistryIsAskedAgainAfterACacheIsLost() {
    registryDown = true;
    for (int i = 0; i < 6; i++) {
      context.getTxClientManager().findValueSetOnServer("http://candidate.test/vs" + i);
    }
    int asked = registry.getRequestCount();
    registryDown = false;
    context.getTxClientManager().findValueSetOnServer("http://candidate.test/vs");
    assertEquals(asked, registry.getRequestCount(), "it was switched off");
    assertTrue(context.getTxClientManager().lookupFailed("http://candidate.test/vs"));

    context.getTxClientManager().serverCacheLost();
    context.getTxClientManager().findValueSetOnServer("http://candidate.test/vs");
    assertEquals(asked + 1, registry.getRequestCount());
  }

  @Test
  void aServerThatKeepsFailingIsAskedAgainAfterAWhile() {
    for (int i = 0; i < 6; i++) {
      assertServerError(context.validateCode(ValidationOptions.defaults(), coding().setCode("c" + i), null));
    }
    candidateAnswers();
    assertServerError(context.validateCode(ValidationOptions.defaults(), coding(), null));

    context.getTxClientManager().setFailureMemoryMs(0);
    ValidationResult result = context.validateCode(ValidationOptions.defaults(), coding(), null);
    assertTrue(result.isOk(), result.getMessage());
  }

  /** the registry couldn't be asked, so the request goes to the primary server, but only for as long as failures are remembered */
  @Test
  void aCodeSystemIsNotLeftWithThePrimaryServerBecauseTheRegistryFailedOnce() throws Exception {
    candidateAnswers();
    registryDown = true;
    assertEquals(MAIN, context.getTxClientManager().chooseServer(null, Set.of(SYSTEM), false).getAddress());
    registryDown = false;
    assertEquals(MAIN, context.getTxClientManager().chooseServer(null, Set.of(SYSTEM), false).getAddress(), "remembered");

    context.getTxClientManager().setFailureMemoryMs(0);
    assertEquals(CANDIDATE, context.getTxClientManager().chooseServer(null, Set.of(SYSTEM), false).getAddress());
  }

  @Test
  void aCodeSystemIsNotLeftWithThePrimaryServerAfterACacheIsLost() throws Exception {
    candidateAnswers();
    registryDown = true;
    assertEquals(MAIN, context.getTxClientManager().chooseServer(null, Set.of(SYSTEM), false).getAddress());
    registryDown = false;

    context.getTxClientManager().serverCacheLost();
    assertEquals(CANDIDATE, context.getTxClientManager().chooseServer(null, Set.of(SYSTEM), false).getAddress());
  }

  /** once: if it still fails, it is left alone for as long again */
  @Test
  void theRegistryIsAskedAgainAfterAWhile() {
    registryDown = true;
    for (int i = 0; i < 6; i++) {
      context.getTxClientManager().findValueSetOnServer("http://candidate.test/vs" + i);
    }
    int asked = registry.getRequestCount();

    context.getTxClientManager().setFailureMemoryMs(0);
    context.getTxClientManager().findValueSetOnServer("http://candidate.test/vs");
    assertEquals(asked + 1, registry.getRequestCount());
    context.getTxClientManager().setFailureMemoryMs(60000);
    context.getTxClientManager().findValueSetOnServer("http://candidate.test/vs");
    assertEquals(asked + 1, registry.getRequestCount(), "it was switched off again");

    registryDown = false;
    context.getTxClientManager().setFailureMemoryMs(0);
    context.getTxClientManager().findValueSetOnServer("http://candidate.test/vs");
    context.getTxClientManager().setFailureMemoryMs(60000);
    context.getTxClientManager().findValueSetOnServer("http://candidate.test/vs");
    assertEquals(asked + 3, registry.getRequestCount(), "it answers, so it stays on");
  }

  /** otherwise one server that is down turns off all the others */
  @Test
  void askingAboutSupportDoesNotSwitchTerminologyOff() {
    assertTrue(context.getTxSupportInfo(SYSTEM, null).isSupported(), "so that the caller makes its request, and gets the error");
    assertFalse(context.isNoTerminologyServer());
  }

  private static ValueSet valueSet() {
    ValueSet vs = new ValueSet();
    vs.setUrl("http://candidate.test/vs");
    vs.getCompose().addInclude().setSystem(SYSTEM);
    return vs;
  }
}
