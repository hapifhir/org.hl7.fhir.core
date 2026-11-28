package org.hl7.fhir.utilities.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ValidationMessageTest {

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
    "Bundle.entry[0].resource.name | Bundle.entry[0].resource.name",
    "Bundle.entry[0].resource/*Patient/123*/.name | Bundle.entry[0].resource.name",
    "Bundle.entry[0].resource/*Bundle/b1*/.entry[1].resource/*Observation/o1*/.code | Bundle.entry[0].resource.entry[1].resource.code",
    // an invalid id containing "*/" leaves a comment end before the next comment start; this used to run out of memory
    "Bundle.entry[0].resource/*Patient/a*/b*/.contained[0]/*Observation/o1*/ | Bundle.entry[0].resourceb*/.contained[0]/*Observation/o1*/",
    // a comment start without an end; this used to loop forever
    "Patient.name/*x | Patient.name/*x"
  })
  void testGetStrippedLocation(String location, String expected) {
    ValidationMessage message = new ValidationMessage().setLocation(location);
    assertEquals(expected, assertTimeoutPreemptively(Duration.ofSeconds(10), message::getStrippedLocation));
  }
}
