package org.hl7.fhir.r5.test;

import java.util.List;
import java.util.stream.Stream;

import org.hl7.fhir.r5.fhirpath.FHIRPathEngine;
import org.hl7.fhir.r5.model.Base;
import org.hl7.fhir.r5.model.Patient;
import org.hl7.fhir.r5.test.utils.TestingUtilities;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Decimal division keeps the precision FHIRPath requires (a step size of 10^-8): the quotient is not rounded to
 * the precision of the least precise operand, as org.fhir.ucum.Decimal.divide() does (12.0 / 11.9644 gave 1.00,
 * 1 / 3 gave 0.3)
 */
class FHIRPathDivisionTests {

  private static FHIRPathEngine fp;

  @BeforeAll
  static void setUp() {
    fp = new FHIRPathEngine(TestingUtilities.getSharedWorkerContext());
  }

  static Stream<Arguments> quotients() {
    return Stream.of(
      Arguments.of("12.0 / 11.9644", "1.00297549396543"),
      Arguments.of("1 / 3", "0.33333333"),
      Arguments.of("1.0 / 3", "0.33333333"),
      Arguments.of("100 / 7", "14.28571428"),
      Arguments.of("0.000012 / 7", "0.0000017142857"),
      Arguments.of("123456789 / 7", "17636684.14285714"),
      Arguments.of("-12.0 / 11.9644", "-1.00297549396543")
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("quotients")
  void divisionKeepsPrecision(String expression, String expectedPrefix) {
    List<Base> result = fp.evaluate(new Patient(), expression);
    Assertions.assertEquals(1, result.size());
    Assertions.assertTrue(result.get(0).primitiveValue().startsWith(expectedPrefix), expression + " = " + result.get(0).primitiveValue());
  }

  static Stream<Arguments> exact() {
    return Stream.of(
      Arguments.of("1 / 2", "0.5"),
      Arguments.of("4 / 2", "2"),
      Arguments.of("4.0 / 2.0", "2"),
      Arguments.of("10 / 4", "2.5"),
      Arguments.of("10 / 1", "10")
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("exact")
  void exactQuotients(String expression, String expected) {
    List<Base> result = fp.evaluate(new Patient(), expression);
    Assertions.assertEquals(1, result.size());
    Assertions.assertEquals(expected, result.get(0).primitiveValue());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("emptyCases")
  void emptyResults(String expression) {
    Assertions.assertTrue(fp.evaluate(new Patient(), expression).isEmpty());
  }

  static Stream<Arguments> emptyCases() {
    return Stream.of(Arguments.of("1 / 0"), Arguments.of("0.0 / 0"), Arguments.of("1 / {}"), Arguments.of("{} / 1"));
  }
}
