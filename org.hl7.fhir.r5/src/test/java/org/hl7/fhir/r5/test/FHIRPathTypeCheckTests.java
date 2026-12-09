package org.hl7.fhir.r5.test;

import java.io.IOException;
import java.util.Set;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r5.context.SimpleWorkerContext;
import org.hl7.fhir.r5.fhirpath.FHIRPathEngine;
import org.hl7.fhir.r5.fhirpath.TypeDetails;
import org.hl7.fhir.r5.test.utils.TestingUtilities;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The FHIRPath type checks (FHIRPathEngine.check) on their own, for what the fhir-test-cases suite
 * doesn't show: it only says whether a check passes.
 */
class FHIRPathTypeCheckTests {

  private static FHIRPathEngine fp;
  private static SimpleWorkerContext context;

  @BeforeAll
  static void setUp() throws FHIRException, IOException {
    context = new SimpleWorkerContext((SimpleWorkerContext) TestingUtilities.getSharedWorkerContext());
    fp = new FHIRPathEngine(context);
  }

  @AfterAll
  static void tearDown() {
    fp = null;
    context = null;
  }

  private TypeDetails check(String type, String expression) {
    return fp.check(null, type, type, type, fp.parse(expression));
  }

  @Test
  void testSpecialisedPrimitiveIsItsSystemType() {
    // positiveInt specialises integer, so it is a System.Integer: a legal parameter to substring()
    TypeDetails td = check("Appointment", "'abcdef'.substring(Appointment.minutesDuration)");
    Assertions.assertEquals("SINGLETON[" + TypeDetails.FP_String + "]", td.toString());
  }

  @Test
  void testExtensionWithComputedUrlIsExtensions() {
    // the url isn't known, but the result is a list of extensions, so its value can be asked for
    Assertions.assertEquals("ORDERED[" + TypeDetails.FHIR_NS + "Extension]",
        check("Patient", "Patient.birthDate.extension('http://hl7.org/fhir/StructureDefinition/' + 'patient-birthTime')").toString());
    Assertions.assertEquals("SINGLETON[" + TypeDetails.FP_String + "]",
        check("Patient", "Patient.birthDate.extension('http://hl7.org/fhir/StructureDefinition/' + 'patient-birthTime').value.toString()").toString());
  }

  @Test
  void testExtensionWithUnknownUrlIsExtensions() {
    Assertions.assertEquals("ORDERED[" + TypeDetails.FHIR_NS + "Extension]",
        check("Patient", "Patient.birthDate.extension('http://example.org/unknown')").toString());
  }

  @Test
  void testWhereResolveIsOnUntargetedReference() {
    // Parameters.parameter.value's Reference has no target profiles: where(resolve() is X) makes X the target
    TypeDetails td = check("Parameters", "Parameters.parameter.value.ofType(Reference).where(resolve() is Patient)");
    Assertions.assertEquals("SINGLETON[" + TypeDetails.FHIR_NS + "Reference]", td.toString());
    Assertions.assertEquals(Set.of("Patient"), td.getTargets());
  }
}
