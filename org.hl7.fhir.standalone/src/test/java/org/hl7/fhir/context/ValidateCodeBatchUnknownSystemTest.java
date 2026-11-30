package org.hl7.fhir.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.BooleanType;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.Test;

/**
 * Codes from a code system this context doesn't have go to the server as one batch, not as a $validate-code each,
 * and get the answer validateCode() gives for them: both for one that is only ever checked on the server (ICD-10),
 * and for one that would be checked here if it were here
 */
class ValidateCodeBatchUnknownSystemTest {

  private static final String ICD10 = "http://hl7.org/fhir/sid/icd-10";
  private static final String NOT_HERE = "http://example.org/fhir/CodeSystem/not-here";

  @Test
  void codesFromASystemThatIsNotHereGoInOneBatch() throws Exception {
    codesFromASystemThatIsNotHereGoInOneBatch(ICD10);
    codesFromASystemThatIsNotHereGoInOneBatch(NOT_HERE);
  }

  @Test
  void aSystemTheServerDoesNotKnowEitherGetsTheAnswerValidateCodeGives() throws Exception {
    aSystemTheServerDoesNotKnowEitherGetsTheAnswerValidateCodeGives(ICD10);
    aSystemTheServerDoesNotKnowEitherGetsTheAnswerValidateCodeGives(NOT_HERE);
  }

  @Test
  void aFailedBatchGetsTheAnswersValidateCodeGives() throws Exception {
    aFailedBatchGetsTheAnswersValidateCodeGives(ICD10);
    aFailedBatchGetsTheAnswersValidateCodeGives(NOT_HERE);
  }

  @Test
  void aServerThatIsDownIsNotAskedAgainForEveryCode() throws Exception {
    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenThrow(new FHIRException("connect timed out", new SocketTimeoutException("connect timed out")));
    when(client.validateCS(any())).thenThrow(new FHIRException("connect timed out", new SocketTimeoutException("connect timed out")));
    List<CodingValidationRequest> batch = batch(ICD10, "C00.0", "C00.1", "C00.2");
    context(client).validateCodeBatch(ValidationOptions.defaults(), batch, null, false);

    verify(client, times(1)).batchValidateCS(any());
    verify(client, times(1)).validateCS(any());
    for (CodingValidationRequest t : batch) {
      assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, t.getResult().getErrorClass(), t.getCoding().getCode());
      assertEquals(batch.get(0).getResult().getMessage(), t.getResult().getMessage());
    }
  }

  @Test
  void aServerThatFailsOneCodeIsStillAskedAboutTheOthers() throws Exception {
    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenThrow(new FHIRException("batch-validate-code is not supported"));
    when(client.validateCS(any())).thenAnswer(inv -> {
      Coding c = (Coding) ((Parameters) inv.getArgument(0)).getParameterValue("coding");
      if ("C00.0".equals(c.getCode())) {
        throw new FHIRException("Code 'C00.0' is not a valid code syntax");
      }
      return valid(c);
    });
    List<CodingValidationRequest> batch = batch(ICD10, "C00.0", "C00.1", "C00.2");
    context(client).validateCodeBatch(ValidationOptions.defaults(), batch, null, false);

    verify(client, times(3)).validateCS(any());
    assertEquals(TerminologyServiceErrorClass.SERVER_ERROR, batch.get(0).getResult().getErrorClass());
    assertTrue(batch.get(1).getResult().isOk(), batch.get(1).getResult().getMessage());
    assertTrue(batch.get(2).getResult().isOk(), batch.get(2).getResult().getMessage());
  }

  @Test
  void withoutAServerTheAnswerIsTheOneValidateCodeGives() throws Exception {
    withoutAServerTheAnswerIsTheOneValidateCodeGives(ICD10);
    withoutAServerTheAnswerIsTheOneValidateCodeGives(NOT_HERE);
  }

  private void codesFromASystemThatIsNotHereGoInOneBatch(String system) throws Exception {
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

  private void aSystemTheServerDoesNotKnowEitherGetsTheAnswerValidateCodeGives(String system) throws Exception {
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

    assertSame(system, expected, batch.get(0).getResult());

    // and the server isn't asked about the code system again in this run, as with validateCode()
    List<CodingValidationRequest> later = batch(system, "C00.1");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), later, null, false);
    verify(client, times(1)).batchValidateCS(any());
    assertSame(system, expectedLater, later.get(0).getResult());
  }

  /** e.g. a server that can't do $batch-validate-code: the codes are checked one at a time instead */
  private void aFailedBatchGetsTheAnswersValidateCodeGives(String system) throws Exception {
    ITerminologyClientN client = client();
    when(client.batchValidateCS(any())).thenThrow(new FHIRException("batch-validate-code is not supported"));
    when(client.validateCS(any())).thenAnswer(inv -> valid((Coding) ((Parameters) inv.getArgument(0)).getParameterValue("coding")));
    List<CodingValidationRequest> batch = batch(system, "C00.0", "C00.1");
    context(client).validateCodeBatch(ValidationOptions.defaults(), batch, null, false);

    verify(client, times(2)).validateCS(any());
    for (CodingValidationRequest t : batch) {
      assertTrue(t.getResult().isOk(), t.getResult().getMessage());
      assertEquals("Display of " + t.getCoding().getCode(), t.getResult().getDisplay());
    }
  }

  private void withoutAServerTheAnswerIsTheOneValidateCodeGives(String system) throws Exception {
    ValidationOptions options = ValidationOptions.defaults().withNoServer();
    ValidationResult expected = context(client()).validateCode(options, new Coding(system, "C00.0", null), null);
    List<CodingValidationRequest> batch = batch(system, "C00.0");
    context(client()).validateCodeBatch(options, batch, null, false);
    assertSame(system, expected, batch.get(0).getResult());
  }

  private static void assertSame(String system, ValidationResult expected, ValidationResult actual) {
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
