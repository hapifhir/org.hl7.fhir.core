package org.hl7.fhir.dstu3.fhirpath;

import org.hl7.fhir.dstu3.model.Base;
import org.hl7.fhir.dstu3.model.BooleanType;
import org.hl7.fhir.dstu3.model.StringType;
import org.hl7.fhir.dstu3.context.IWorkerContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Values are only equal if they are of the same type, or one converts implicitly to the type of the other: a string
 * is not equal to a number or a boolean that is written the same way. As in the R4 and later engines, whose test
 * cases for this are in the FHIRPath test suites
 */
class FHIRPathTypeEqualityTests {

  private static FHIRPathEngine engine() {
    return new FHIRPathEngine(Mockito.mock(IWorkerContext.class));
  }

  @ParameterizedTest
  @CsvSource(delimiter = ';', value = {
    "1 = 1; true",
    "'a' = 'a'; true",
    "true = true; true",
    "1 = '1'; false",
    "'1' = 1; false",
    "true = 'true'; false",
    "'true' = true; false",
    "1 != '1'; true",
    "1 ~ '1'; false",
    "true ~ 'true'; false",
    "1 !~ '1'; true",
    "'a' ~ 'A'; true",
    "'1' in (1 | 2); false",
    "1 in (1 | 2); true",
    "(1 | 2) contains '1'; false",
    "(1 | '1').count() = 2; true",
    "(1 | 1).count() = 1; true",
    "('1' | '1').count() = 1; true"
  })
  void typesThatDoNotConvertAreNotEqual(String expression, boolean expected) throws Exception {
    List<Base> result = engine().evaluate(new StringType("x"), expression);
    assertEquals(1, result.size(), expression);
    assertEquals(expected, ((BooleanType) result.get(0)).booleanValue(), expression);
  }
}
