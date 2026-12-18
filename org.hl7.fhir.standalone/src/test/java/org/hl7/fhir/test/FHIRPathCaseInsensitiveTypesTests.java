package org.hl7.fhir.test;

import java.util.List;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Patient;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.FHIRPathEvaluationFrame;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * fhirPathTypesCaseInsensitive: FHIR type names in is() match whatever their case, using the lower case names that
 * the engine's analysis of the context makes. Off, as FHIRPath says, they don't
 */
class FHIRPathCaseInsensitiveTypesTests {

  private static FHIRPathEngine fp;

  @BeforeAll
  static void setUp() throws Exception {
    fp = new FHIRPathEngine(new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext()));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
    // expression | with the setting on | with it off
    "$this.is(Patient)|true|true",
    "$this.is(patient)|true|false",
    "$this.is(FHIR.PATIENT)|true|false",
    "$this.is(Observation)|false|false",
    "$this.is(observation)|false|false",
  })
  void typeNamesMatchWhateverTheirCase(String expression, boolean on, boolean off) {
    Patient patient = new Patient();
    Assertions.assertEquals(on, evaluate(patient, expression, true), expression + ", case insensitive");
    Assertions.assertEquals(off, evaluate(patient, expression, false), expression + ", case sensitive");
  }

  private boolean evaluate(Patient patient, String expression, boolean caseInsensitive) {
    FHIRPathEngine.FHIRPathEngineSettings settings = fp.getSettings().copy();
    settings.setFhirPathTypesCaseInsensitive(caseInsensitive);
    FHIRPathEvaluationFrame frame = new FHIRPathEvaluationFrame(settings);
    List<Base> result = fp.evaluate(null, frame, patient, expression);
    return fp.convertToBoolean(result);
  }
}
