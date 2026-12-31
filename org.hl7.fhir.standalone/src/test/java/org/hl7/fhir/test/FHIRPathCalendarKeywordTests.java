package org.hl7.fhir.test;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Quantity;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

/**
 * When a Quantity has a code, the code decides what it is: the unit (display text) is only taken as a calendar duration
 * keyword when there's no code, or the code is the keyword's own UCUM unit. So a resource's {2, 'years', UCUM 'a'}
 * stays 'a' through arithmetic, and isn't turned into calendar years
 */
class FHIRPathCalendarKeywordTests {

  private static FHIRPathEngine fp;

  @BeforeAll
  static void setUp() throws Exception {
    // multiplication needs the UCUM service, which the shared context has
    fp = new FHIRPathEngine(new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext()));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', nullValues = "null", value = {
    // unit | system | code | expression | expected unit of the result
    "years|http://unitsofmeasure.org|a|$this * 2|a",
    "years|http://unitsofmeasure.org|a|$this + $this|a",
    "months|http://unitsofmeasure.org|mo|$this * 2|mo",
    "days|http://unitsofmeasure.org|d|$this * 2|days",
    "days|http://unitsofmeasure.org|d|$this + $this|days",
    "days|http://unitsofmeasure.org|wk|$this * 2|wk",
    "years|null|null|$this * 2|years"
  })
  void testCodeDecides(String unit, String system, String code, String expression, String expectedUnit) {
    Quantity q = new Quantity().setValue(2).setUnit(unit).setSystem(system).setCode(code);
    List<Base> result = fp.evaluate(q, expression);
    Assertions.assertEquals(1, result.size(), expression);
    Quantity r = (Quantity) result.get(0);
    Assertions.assertEquals(expectedUnit, r.getUnit(), unit + "/" + code + ": " + expression);
    Assertions.assertEquals(code, r.getCode(), unit + "/" + code + ": " + expression);
  }

  /**
   * A code from a system that isn't UCUM is not the unit of a FHIRPath Quantity, whatever the unit (display text)
   * says: the Quantity doesn't convert to one, and arithmetic with it has no result
   */
  @Test
  void testCodeFromAnotherSystem() {
    Quantity q = new Quantity().setValue(2).setUnit("years").setSystem("http://example.org/units").setCode("years");
    Assertions.assertTrue(fp.evaluate(q, "$this * 2").isEmpty());
    Assertions.assertTrue(fp.evaluate(q, "$this + $this").isEmpty());
  }
}
