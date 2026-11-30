package org.hl7.fhir.r5.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.hl7.fhir.r5.model.BooleanType;
import org.hl7.fhir.r5.model.CanonicalType;
import org.hl7.fhir.r5.model.CodeType;
import org.hl7.fhir.r5.model.Coding;
import org.hl7.fhir.r5.model.Parameters;
import org.hl7.fhir.r5.model.StringType;
import org.hl7.fhir.r5.model.UriType;
import org.hl7.fhir.r5.terminologies.client.ITerminologyClient5;
import org.hl7.fhir.r5.terminologies.utilities.CodingValidationRequest;
import org.hl7.fhir.r5.terminologies.utilities.ValidationResult;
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

  private void codesFromASystemThatIsNotHereGoInOneBatch(String system) throws Exception {
    ITerminologyClient5 client = client();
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
    ITerminologyClient5 single = client();
    when(single.validateCS(any())).thenAnswer(inv -> unknown(system));
    ValidationResult expected = context(single).validateCode(ValidationOptions.defaults(), new Coding(system, "C00.0", null), null);

    ITerminologyClient5 client = client();
    when(client.batchValidateCS(any())).thenAnswer(inv -> answer(inv.getArgument(0), c -> unknown(c.getSystem())));
    SimpleWorkerContext ctxt = context(client);
    List<CodingValidationRequest> batch = batch(system, "C00.0");
    ctxt.validateCodeBatch(ValidationOptions.defaults(), batch, null, false);

    ValidationResult actual = batch.get(0).getResult();
    assertEquals(expected.getSeverity(), actual.getSeverity(), system);
    assertEquals(expected.getMessage(), actual.getMessage(), system);
    assertEquals(expected.getErrorClass(), actual.getErrorClass(), system);

    // and the server isn't asked about the code system again in this run, as with validateCode()
    ctxt.validateCodeBatch(ValidationOptions.defaults(), batch(system, "C00.1"), null, false);
    verify(client, times(1)).batchValidateCS(any());
  }

  private static ITerminologyClient5 client() {
    ITerminologyClient5 client = mock(ITerminologyClient5.class);
    when(client.getAddress()).thenReturn("https://tx.example.org");
    return client;
  }

  private static SimpleWorkerContext context(ITerminologyClient5 client) throws Exception {
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder().fromNothing();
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
