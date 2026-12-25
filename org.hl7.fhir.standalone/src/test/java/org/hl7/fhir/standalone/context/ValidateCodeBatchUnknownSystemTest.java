package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.BooleanType;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyCache;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Codes from a code system this context doesn't have go to the server as one batch, not as a $validate-code each,
 * and get the answer validateCode() gives for them: both for one that is only ever checked on the server (ICD-10),
 * and for one that would be checked here if it were here
 */
class ValidateCodeBatchUnknownSystemTest {

  private static final String ICD10 = "http://hl7.org/fhir/sid/icd-10";
  private static final String NOT_HERE = "http://example.org/fhir/CodeSystem/not-here";
  private static final String VS_URL = "http://example.org/fhir/ValueSet/not-a-code-system";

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

    // and once validateCode() has found that the server doesn't know the code system, the batch doesn't ask it
    ITerminologyClientN none = client();
    SimpleWorkerContext later = context(none);
    when(none.validateCS(any())).thenAnswer(inv -> unknown(system));
    later.validateCode(ValidationOptions.defaults(), new Coding(system, "C00.0", null), null);
    List<CodingValidationRequest> laterBatch = batch(system, "C00.1");
    later.validateCodeBatch(ValidationOptions.defaults(), laterBatch, null, false);
    verify(none, never()).batchValidateCS(any());
    assertAnswer(system, severityWithoutTheSystem(system), errorClassWithoutTheSystem(system), expectedLater, laterBatch.get(0).getResult());
  }

  /** once a batch finds that the server doesn't know the code system, as validateCode() does, it isn't asked again in this run */
  @ParameterizedTest
  @ValueSource(strings = {ICD10, NOT_HERE})
  void aSystemTheServerDoesNotKnowIsOnlyAskedAboutOnce(String system) throws Exception {
    ITerminologyClientN single = client();
    when(single.validateCS(any())).thenAnswer(inv -> unknown(system));
    SimpleWorkerContext singleCtxt = context(single);
    singleCtxt.validateCode(ValidationOptions.defaults(), new Coding(system, "C00.0", null), null);
    ValidationResult expectedLater = singleCtxt.validateCode(ValidationOptions.defaults(), new Coding(system, "C00.1", null), null);

    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenAnswer(inv -> answer(inv.getArgument(0), c -> unknown(c.getSystem())));
    when(client.validateCS(any())).thenAnswer(inv -> unknown(system));
    SimpleWorkerContext ctxt = context(client);
    ctxt.validateCodeBatch(ValidationOptions.defaults(), batch(system, "C00.0"), null, false);
    List<CodingValidationRequest> later = batch(system, "C00.1");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), later, null, false);
    ValidationResult single2 = ctxt.validateCode(ValidationOptions.defaults(), new Coding(system, "C00.1", null), null);

    verify(client, times(1)).batchValidateCS(any());
    verify(client, never()).validateCS(any());
    assertAnswer(system, severityWithoutTheSystem(system), errorClassWithoutTheSystem(system), expectedLater, later.get(0).getResult());
    assertAnswer(system, severityWithoutTheSystem(system), errorClassWithoutTheSystem(system), expectedLater, single2);
  }

  /** as validateCode() does, a cached answer that the server doesn't know the code system means it isn't asked again in this run */
  @Test
  void aCachedAnswerThatTheServerDoesNotKnowTheSystemIsRemembered() throws Exception {
    ITerminologyClientN first = client();
    when(first.batchValidateCS(any())).thenAnswer(inv -> answer(inv.getArgument(0), c -> unknown(c.getSystem())));
    SimpleWorkerContext firstCtxt = context(first);
    TerminologyCache cache = new TerminologyCache(new Object(), null, firstCtxt);
    firstCtxt.initTxCache(cache);
    firstCtxt.validateCodeBatch(ValidationOptions.defaults(), batch(ICD10, "C00.0"), null, false);
    verify(first, times(1)).batchValidateCS(any());

    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenAnswer(inv -> answer(inv.getArgument(0), c -> unknown(c.getSystem())));
    SimpleWorkerContext ctxt = context(client);
    ctxt.initTxCache(cache);
    ctxt.validateCodeBatch(ValidationOptions.defaults(), batch(ICD10, "C00.0"), null, false);
    verify(client, never()).batchValidateCS(any()); // the answer came from the cache
    ctxt.validateCodeBatch(ValidationOptions.defaults(), batch(ICD10, "C00.1"), null, false);

    verify(client, never()).batchValidateCS(any());
  }

  /** a system that is the url of a value set, not a code system: as validateCode() does, the server isn't asked */
  @Test
  void aSystemThatIsAValueSetIsNotSentToTheServer() throws Exception {
    ValidationResult expected = withValueSet(context(client())).validateCode(ValidationOptions.defaults(), new Coding(VS_URL, "acc", null), null);

    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenAnswer(inv -> answer(inv.getArgument(0), c -> unknown(c.getSystem())));
    List<CodingValidationRequest> batch = batch(VS_URL, "acc");
    withValueSet(context(client)).validateCodeBatch(ValidationOptions.defaults(), batch, null, false);

    verify(client, never()).batchValidateCS(any());
    assertAnswer(VS_URL, IssueSeverity.WARNING, TerminologyServiceErrorClass.BLOCKED_BY_OPTIONS, expected, batch.get(0).getResult());
  }

  /** the batch only sends the url of a value set, which the server may not have, so the codes go one by one, with all of it */
  @ParameterizedTest
  @ValueSource(strings = {ICD10, NOT_HERE})
  void codesForAValueSetAreSentWithTheValueSet(String system) throws Exception {
    ITerminologyClientN client = client();
    when(client.validateVS(any())).thenAnswer(inv -> valid((Coding) ((Parameters) inv.getArgument(0)).getParameterValue("coding")));
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/only-here");
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(system);

    List<CodingValidationRequest> batch = batch(system, "C00.0", "C00.1");
    context(client).validateCodeBatch(ValidationOptions.defaults(), batch, vs, false);

    verify(client, never()).batchValidateVS(any());
    verify(client, times(2)).validateVS(argThat(p -> p.hasParameter("valueSet")));
    for (CodingValidationRequest t : batch) {
      assertTrue(t.getResult().isOk(), t.getResult().getMessage());
    }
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

  private static SimpleWorkerContext withValueSet(SimpleWorkerContext ctxt) {
    ValueSet vs = new ValueSet();
    vs.setUrl(VS_URL);
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(NOT_HERE);
    ctxt.cacheResource(vs);
    return ctxt;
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

  private static Parameters unknown(String system) {
    Parameters r = new Parameters();
    r.addParameter("result", new BooleanType(false));
    r.addParameter("message", new StringType("A definition for CodeSystem '" + system + "' could not be found, so the code cannot be validated"));
    r.addParameter("x-caused-by-unknown-system", new CanonicalType(system));
    return r;
  }
}
