package org.hl7.fhir.r4b.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.hl7.fhir.r4b.fhirpath.FHIRPathEngine;
import org.hl7.fhir.r4b.model.Base;
import org.hl7.fhir.r4b.model.Patient;
import org.hl7.fhir.r4b.test.utils.TestingUtilities;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * FHIRPathEngine.setLegacyFunctionArgumentFocus: function arguments are evaluated against the context the function is
 * called in ($this), as FHIRPath says; with the flag, against the function's input (the focus), as this engine did
 * before 2026-12 (for HAPI). The fhir-test-cases group testFunctionArgumentContext has the FHIRPath tests
 */
class FHIRPathLegacyArgumentFocusTests {

  private static Patient patient() {
    Patient p = new Patient();
    p.addName().setFamily("Chalmers").addGiven("Peter").addGiven("James");
    p.addName().addGiven("Jim");
    p.addName().setFamily("Windsor").addGiven("Peter").addGiven("James");
    return p;
  }

  static Stream<Arguments> cases() {
    return Stream.of(
      // expression, result ($this), result (legacy: the focus)
      Arguments.of("Patient.name.exclude(Patient.name[0]).given", "Jim,Peter,James", "Peter,James,Jim,Peter,James"),
      Arguments.of("Patient.name.where(family.exists() and family.startsWith(family.substring(0,1))).count()", "2", "0"),
      Arguments.of("Patient.name.given.take(name.count())", "Peter,James,Jim", ""),
      Arguments.of("Patient.name.select(given.exclude(given.first()))", "James,James", "Peter,James,Jim,Peter,James"),
      Arguments.of("Patient.name.first().family.startsWith(Patient.name.first().family.substring(0,3))", "true", ""),
      // union() evaluated its argument against $this before, and still does, with or without the flag
      Arguments.of("Patient.name.select(given.union(family))", "Peter,James,Chalmers,Jim,Peter,James,Windsor", "Peter,James,Chalmers,Jim,Peter,James,Windsor")
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void argumentsAreEvaluatedAgainstThisUnlessLegacy(String expression, String expected, String expectedLegacy) {
    FHIRPathEngine fp = new FHIRPathEngine(TestingUtilities.context());
    assertEquals(expected, values(fp.evaluate(patient(), expression)));
    fp.setLegacyFunctionArgumentFocus(true);
    assertEquals(expectedLegacy, values(fp.evaluate(patient(), expression)));
  }

  private static String values(List<Base> list) {
    return list.stream().map(Base::primitiveValue).collect(Collectors.joining(","));
  }
}
