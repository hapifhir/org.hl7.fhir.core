package org.hl7.fhir.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.BooleanType;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.FilterOperator;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.OperationOutcome;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Codes from a code system this context doesn't have go to the server as one batch, not as a $validate-code each,
 * and get the answer validateCode() gives for them: both for one that is only ever checked on the server (ICD-10),
 * and for one that would be checked here if it were here. When the batch request fails, the codes get its error,
 * rather than a request each
 */
class ValidateCodeBatchUnknownSystemTest {

  private static final String ICD10 = "http://hl7.org/fhir/sid/icd-10";
  private static final String NOT_HERE = "http://example.org/fhir/CodeSystem/not-here";
  private static final String HERE = "http://example.org/fhir/CodeSystem/here";

  @ParameterizedTest
  @ValueSource(strings = {ICD10, NOT_HERE})
  void codesFromASystemThatIsNotHereGoInOneBatch(String system) throws Exception {
    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenAnswer(inv -> answer(inv.getArgument(0), ValidateCodeBatchUnknownSystemTest::valid));
    SimpleWorkerContext ctxt = context(client);

    List<CodingValidationRequest> batch = batch(system, "C00.0", "C00.1", "C00.2");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), batch, null, false);

    verify(client, times(1)).batchValidateCS(any());
    verify(client, never()).validateCS(any());
    for (CodingValidationRequest t : batch) {
      assertTrue(t.getResult().isOk(), t.getResult().getMessage());
      assertEquals("Display of " + t.getCoding().getCode(), t.getResult().getDisplay());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {ICD10, NOT_HERE})
  void aSystemTheServerDoesNotKnowEitherGetsTheAnswerValidateCodeGives(String system) throws Exception {
    ITerminologyClientN single = client();
    when(single.validateCS(any())).thenAnswer(inv -> unknown(system));
    SimpleWorkerContext singleCtxt = context(single);
    ValidationResult expected = singleCtxt.validateCode(ValidationOptions.defaults(), new Coding(system, "C00.0", null), null);
    ValidationResult expectedLater = singleCtxt.validateCode(ValidationOptions.defaults(), new Coding(system, "C00.1", null), null);

    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenAnswer(inv -> answer(inv.getArgument(0), c -> unknown(c.getSystem())));
    SimpleWorkerContext ctxt = context(client);
    List<CodingValidationRequest> batch = batch(system, "C00.0");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), batch, null, false);

    assertAnswer(system, severityWithoutTheSystem(system), errorClassWithoutTheSystem(system), expected, batch.get(0).getResult());

    // and the server isn't asked about the code system again in this run, as with validateCode()
    List<CodingValidationRequest> later = batch(system, "C00.1");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), later, null, false);
    verify(client, times(1)).batchValidateCS(any());
    assertAnswer(system, severityWithoutTheSystem(system), errorClassWithoutTheSystem(system), expectedLater, later.get(0).getResult());
  }

  /**
   * A local error is the answer when the server doesn't know the code system, and is kept in the diagnostics when it
   * does, as validateCode() has it. Here the local check fails on a filter with no value
   */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aLocalErrorIsUsedAsValidateCodeUsesIt(boolean serverKnowsTheSystem) throws Exception {
    Function<Coding, Parameters> server = c -> serverKnowsTheSystem ? invalid(c) : unknown(c.getSystem());
    ITerminologyClientN single = client();
    when(single.validateVS(any())).thenAnswer(inv -> server.apply((Coding) ((Parameters) inv.getArgument(0)).getParameterValue("coding")));
    ValidationResult expected = withHere(context(single)).validateCode(ValidationOptions.defaults(), new Coding(HERE, "acc", null), filterWithNoValue());

    ITerminologyClientN client = client();
    when(client.batchValidateVS(any())).thenAnswer(inv -> answer(inv.getArgument(0), server));
    List<CodingValidationRequest> batch = batch(HERE, "acc");
    withHere(context(client)).validateCodeBatch(ValidationOptions.defaults(), batch, filterWithNoValue(), false);

    ValidationResult actual = batch.get(0).getResult();
    assertAnswer(HERE, IssueSeverity.ERROR, serverKnowsTheSystem ? TerminologyServiceErrorClass.UNKNOWN : TerminologyServiceErrorClass.INTERNAL_ERROR, expected, actual);
    assertEquals(expected.getDiagnostics(), actual.getDiagnostics());
    assertTrue(actual.getDiagnostics().startsWith("Local Error: "), actual.getDiagnostics());
    if (!serverKnowsTheSystem) {
      // the local error, not the server's unknown code system
      assertNotEquals(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED, actual.getErrorClass());
      assertFalse(actual.getMessage().contains("could not be found"), actual.getMessage());
    }
  }

  /** a system that is the url of a value set, not a code system: as validateCode(), the server isn't asked */
  @Test
  void aSystemThatIsAValueSetIsNotSentToTheServer() throws Exception {
    ValueSet vs = filterWithNoValue();
    SimpleWorkerContext single = context(client());
    single.cacheResource(vs);
    ValidationResult expected = single.validateCode(ValidationOptions.defaults(), new Coding(vs.getUrl(), "acc", null), null);

    ITerminologyClientN client = client();
    SimpleWorkerContext ctxt = context(client);
    ctxt.cacheResource(filterWithNoValue());
    List<CodingValidationRequest> batch = batch(vs.getUrl(), "acc");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), batch, null, false);

    verify(client, never()).batchValidateCS(any());
    assertAnswer(vs.getUrl(), IssueSeverity.WARNING, TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, expected, batch.get(0).getResult());
  }

  /** a server that answers the batch request with an error: every code gets that error, without a request each */
  @ParameterizedTest
  @ValueSource(strings = {ICD10, NOT_HERE})
  void aFailedBatchGivesEveryCodeItsError(String system) throws Exception {
    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenThrow(new EFhirClientException(500, "Server returned error code 500", (OperationOutcome) null));
    List<CodingValidationRequest> batch = batch(system, "C00.0", "C00.1");
    context(client).validateCodeBatch(ValidationOptions.defaults(), batch, null, false);

    verify(client, never()).validateCS(any());
    for (CodingValidationRequest t : batch) {
      assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, t.getResult().getErrorClass(), t.getCoding().getCode());
      assertEquals("Server returned error code 500", t.getResult().getMessage());
    }
  }

  static Stream<Arguments> batchFailures() {
    return Stream.of(
      Arguments.of("unknown operation (404)", new EFhirClientException(404, "Server returned error code 404", (OperationOutcome) null), true),
      Arguments.of("405", new EFhirClientException(405, "Server returned error code 405", (OperationOutcome) null), true),
      Arguments.of("501", new EFhirClientException(501, "Server returned error code 501", (OperationOutcome) null), true),
      Arguments.of("400 not-supported", new EFhirClientException(400, "Server returned error code 400", outcome(OperationOutcome.IssueType.NOTSUPPORTED, null)), false),
      Arguments.of("400", new EFhirClientException(400, "Server returned error code 400", outcome(OperationOutcome.IssueType.INVALID, null)), false),
      Arguments.of("413", new EFhirClientException(413, "Server returned error code 413", (OperationOutcome) null), false),
      Arguments.of("500", new EFhirClientException(500, "Server returned error code 500", (OperationOutcome) null), false),
      Arguments.of("500 not-supported", new EFhirClientException(500, "Server returned error code 500", outcome(OperationOutcome.IssueType.NOTSUPPORTED, null)), false),
      Arguments.of("503", new EFhirClientException(503, "Server returned error code 503", (OperationOutcome) null), false),
      Arguments.of("no response", new FHIRException("connect timed out", new SocketTimeoutException("connect timed out")), false),
      Arguments.of("lost cache (404)", new EFhirClientException(404, "Server returned error code 404", outcome(OperationOutcome.IssueType.NOTFOUND, "cache-id-unknown")), false),
      Arguments.of("broken response", new FHIRException("no response"), false)
    );
  }

  /**
   * A server that said it can't do $batch-validate-code isn't asked to again in this run: the codes of later batches get
   * what it said. Any other failure is for that request, so later batches are asked for - once each, not a request a code
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("batchFailures")
  void aServerThatCannotBatchIsNotAskedAgain(String name, RuntimeException failure, boolean remembered) throws Exception {
    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenThrow(failure);
    SimpleWorkerContext ctxt = context(client);
    List<CodingValidationRequest> first = batch(ICD10, "C00.0", "C00.1");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), first, null, false);
    List<CodingValidationRequest> later = batch(ICD10, "C00.2", "C00.3");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), later, null, false);

    verify(client, times(remembered ? 1 : 2)).batchValidateCS(any());
    verify(client, never()).validateCS(any());
    assertEquals(remembered ? failure.getMessage() : null, ctxt.getTerminologyClientManager().getBatchUnsupported("https://tx.example.org"));
    List<CodingValidationRequest> all = new ArrayList<>(first);
    all.addAll(later);
    for (CodingValidationRequest t : all) {
      assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, t.getResult().getErrorClass(), t.getCoding().getCode());
      assertEquals(failure.getMessage(), t.getResult().getMessage());
    }
  }

  static Stream<Arguments> valueSetBatchFailures() {
    return Stream.of(
      Arguments.of("404", new EFhirClientException(404, "Server returned error code 404", (OperationOutcome) null), false),
      Arguments.of("404 not-supported", new EFhirClientException(404, "Server returned error code 404", outcome(OperationOutcome.IssueType.NOTSUPPORTED, null)), false),
      Arguments.of("405", new EFhirClientException(405, "Server returned error code 405", (OperationOutcome) null), true)
    );
  }

  /**
   * For ValueSet/$batch-validate-code a 404 can be about the value set, which says nothing about other value sets, so
   * it isn't taken as the operation being unsupported, even when it says not-supported
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("valueSetBatchFailures")
  void aValueSet404IsNotRemembered(String name, RuntimeException failure, boolean remembered) throws Exception {
    ITerminologyClientN client = client();
    when(client.batchValidateVS(any())).thenThrow(failure);
    SimpleWorkerContext ctxt = withHere(context(client));
    List<CodingValidationRequest> first = batch(HERE, "acc");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), first, filterWithNoValue(), false);
    List<CodingValidationRequest> later = batch(HERE, "acc");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), later, filterWithNoValue(), false);

    verify(client, times(remembered ? 1 : 2)).batchValidateVS(any());
    assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, later.get(0).getResult().getErrorClass(), later.get(0).getResult().getMessage());
  }

  /** answers out of step with the codes: the ones before are used, and the codes from there on get the mismatch */
  @Test
  void answersForOtherCodesAreNotUsed() throws Exception {
    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenAnswer(inv -> answer(inv.getArgument(0), c -> valid(new Coding(c.getSystem(), "C00.1".equals(c.getCode()) ? "C00.9" : c.getCode(), null))));
    List<CodingValidationRequest> batch = batch(ICD10, "C00.0", "C00.1", "C00.2");
    context(client).validateCodeBatch(ValidationOptions.defaults(), batch, null, false);

    assertTrue(batch.get(0).getResult().isOk(), batch.get(0).getResult().getMessage());
    for (CodingValidationRequest t : batch.subList(1, 3)) {
      assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, t.getResult().getErrorClass(), t.getCoding().getCode());
      assertTrue(t.getResult().getMessage().contains("C00.9"), t.getResult().getMessage());
    }
  }

  /** chooseServer() finds no server when none is configured at all: that's the answer for running without one */
  @Test
  void noServerConfigured() throws Exception {
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    ctxt.setExpansionParameters(new Parameters());
    List<CodingValidationRequest> batch = batch(ICD10, "C00.0");
    ctxt.validateCodeBatch(ValidationOptions.defaults().withNoClient(), batch, null, false);
    assertEquals(TerminologyServiceErrorClass.NOSERVICE, batch.get(0).getResult().getErrorClass(), batch.get(0).getResult().getMessage());
  }

  @ParameterizedTest
  @ValueSource(strings = {ICD10, NOT_HERE})
  void withoutAServerTheAnswerIsTheOneValidateCodeGives(String system) throws Exception {
    ValidationOptions options = ValidationOptions.defaults().withNoServer();
    ValidationResult expected = context(client()).validateCode(options, new Coding(system, "C00.0", null), null);
    List<CodingValidationRequest> batch = batch(system, "C00.0");
    context(client()).validateCodeBatch(options, batch, null, false);
    assertAnswer(system, severityWithoutTheSystem(system), TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, expected, batch.get(0).getResult());
  }

  /**
   * Without the code system, a code from ICD-10 is an error, as it's only ever checked on a server; one from an example
   * code system gets a warning that the code system isn't known, with no error class
   */
  private static IssueSeverity severityWithoutTheSystem(String system) {
    return ICD10.equals(system) ? IssueSeverity.ERROR : IssueSeverity.WARNING;
  }

  private static TerminologyServiceErrorClass errorClassWithoutTheSystem(String system) {
    return ICD10.equals(system) ? TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED : null;
  }

  /** the answer is the one validateCode() gives, which has this severity and error class */
  private static void assertAnswer(String system, IssueSeverity severity, TerminologyServiceErrorClass errorClass, ValidationResult expected, ValidationResult actual) {
    assertEquals(severity, expected.getSeverity(), system);
    assertEquals(errorClass, expected.getErrorClass(), system);
    assertEquals(expected.getSeverity(), actual.getSeverity(), system);
    assertEquals(expected.getMessage(), actual.getMessage(), system);
    assertEquals(expected.getErrorClass(), actual.getErrorClass(), system);
  }

  private static ITerminologyClientN client() {
    ITerminologyClientN client = mock(ITerminologyClientN.class);
    when(client.getAddress()).thenReturn("https://tx.example.org");
    return client;
  }

  private static SimpleWorkerContext context(ITerminologyClientN client) throws Exception {
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    ctxt.setExpansionParameters(new Parameters());
    ctxt.getTerminologyClientManager().setMasterClient(client, null);
    return ctxt;
  }

  private static SimpleWorkerContext withHere(SimpleWorkerContext ctxt) {
    CodeSystem cs = new CodeSystem();
    cs.setUrl(HERE);
    cs.setVersion("1");
    cs.setStatus(PublicationStatus.ACTIVE);
    cs.setContent(CodeSystemContentMode.COMPLETE);
    cs.addConcept().setCode("acc").setDisplay("Accepted");
    ctxt.cacheResource(cs);
    return ctxt;
  }

  private static ValueSet filterWithNoValue() {
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/filter-no-value");
    vs.setVersion("1");
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(HERE).addFilter().setProperty("concept").setOp(FilterOperator.ISA);
    return vs;
  }

  private static OperationOutcome outcome(OperationOutcome.IssueType type, String txIssueType) {
    OperationOutcome oo = new OperationOutcome();
    OperationOutcome.OperationOutcomeIssueComponent iss = oo.addIssue().setSeverity(OperationOutcome.IssueSeverity.ERROR).setCode(type);
    iss.getDetails().setText("failed");
    if (txIssueType != null) {
      iss.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", txIssueType, null);
    }
    return oo;
  }

  private static List<CodingValidationRequest> batch(String system, String... codes) {
    List<CodingValidationRequest> batch = new ArrayList<>();
    for (String code : codes) {
      batch.add(new CodingValidationRequest(new Coding(system, code, null)));
    }
    return batch;
  }

  private static Parameters answer(Parameters batch, Function<Coding, Parameters> answer) {
    Parameters resp = new Parameters();
    for (Parameters.ParametersParameterComponent p : batch.getParameters("validation")) {
      resp.addParameter().setName("validation").setResource(answer.apply((Coding) ((Parameters) p.getResource()).getParameterValue("coding")));
    }
    return resp;
  }

  private static Parameters valid(Coding c) {
    Parameters r = new Parameters();
    r.addParameter("result", new BooleanType(true));
    r.addParameter("system", new UriType(c.getSystem()));
    r.addParameter("code", new CodeType(c.getCode()));
    r.addParameter("display", new StringType("Display of " + c.getCode()));
    return r;
  }

  private static Parameters invalid(Coding c) {
    Parameters r = new Parameters();
    r.addParameter("result", new BooleanType(false));
    r.addParameter("system", new UriType(c.getSystem()));
    r.addParameter("code", new CodeType(c.getCode()));
    r.addParameter("message", new StringType("The code '" + c.getCode() + "' is not in the value set"));
    return r;
  }

  private static Parameters unknown(String system) {
    Parameters r = new Parameters();
    r.addParameter("result", new BooleanType(false));
    r.addParameter("message", new StringType("A definition for CodeSystem '" + system + "' could not be found, so the code cannot be validated"));
    r.addParameter("x-caused-by-unknown-system", new CanonicalType(system));
    return r;
  }
}
