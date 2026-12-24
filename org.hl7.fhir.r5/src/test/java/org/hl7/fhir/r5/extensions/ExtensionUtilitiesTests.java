package org.hl7.fhir.r5.extensions;

import org.hl7.fhir.r5.model.DecimalType;
import org.hl7.fhir.r5.model.IntegerType;
import org.hl7.fhir.r5.model.Patient;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

class ExtensionUtilitiesTests {

  @Test
  void testGetExtensionFloat() {
    Patient patient = new Patient();
    patient.addExtension("http://example.org/decimal", new DecimalType("1.5"));
    patient.addExtension("http://example.org/integer", new IntegerType(2));
    Assertions.assertEquals(new BigDecimal("1.5"), ExtensionUtilities.getExtensionFloat(patient, "http://example.org/decimal"));
    Assertions.assertNull(ExtensionUtilities.getExtensionFloat(patient, "http://example.org/integer"));
    Assertions.assertNull(ExtensionUtilities.getExtensionFloat(patient, "http://example.org/none"));
  }
}
