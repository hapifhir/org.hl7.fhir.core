package org.hl7.fhir.test;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Quantity;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

/** a UCUM Quantity with unit text but no code has no UCUM unit: it isn't the unit '1' */
class FHIRPathQuantityWithoutCodeTests {

  private static FHIRPathEngine fp;

  @BeforeAll
  static void setUp() throws Exception {
    // needs the UCUM service, which the shared context has
    fp = new FHIRPathEngine(new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext()));
  }

  @ParameterizedTest
  @CsvSource(delimiter = ';', nullValues = "null", value = {
    // unit | code | expression | expected result (null: empty)
    "%;null;$this < 10 '%';null",
    "%;null;$this > 0.065 '1';null",
    "%;null;$this = 6.5 '1';null",
    "%;null;$this ~ 6.5 '1';false",
    "mg;null;$this = 6.5 'mg';null",
    "%;null;$this = $this;true",
    "%;%;$this < 10 '%';true",
    "%;%;$this = 0.065 '1';true"
  })
  void testNoCode(String unit, String code, String expression, String expected) {
    Quantity q = new Quantity().setValue(new BigDecimal("6.5")).setUnit(unit)
      .setSystem("http://unitsofmeasure.org").setCode(code);
    List<Base> result = fp.evaluate(q, expression);
    if (expected == null) {
      Assertions.assertTrue(result.isEmpty(), expression);
    } else {
      Assertions.assertEquals(1, result.size(), expression);
      Assertions.assertEquals(expected, result.get(0).primitiveValue(), expression);
    }
  }

  @Test
  void testNoCodeOnEitherSide() {
    Parameters p = new Parameters();
    for (String unit : new String[] {"mg", "g"}) {
      p.addParameter().setName(unit).setValue(new Quantity().setValue(new BigDecimal("6.5")).setUnit(unit)
        .setSystem("http://unitsofmeasure.org"));
    }
    Assertions.assertTrue(fp.evaluate(p, "parameter[0].value = parameter[1].value").isEmpty());
  }
}
