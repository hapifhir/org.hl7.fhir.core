package org.hl7.fhir.dstu3.fhirpath;

import org.hl7.fhir.dstu3.context.IWorkerContext;
import org.hl7.fhir.dstu3.model.Base;
import org.hl7.fhir.dstu3.model.DecimalType;
import org.hl7.fhir.dstu3.model.Patient;
import org.hl7.fhir.dstu3.model.StringType;
import org.hl7.fhir.exceptions.FHIRException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The limits on what an expression from content can make the engine do: repeat() rounds and size, arithmetic on
 * numbers too big to work with, and the length of the trace log (as the R4 and later engines have)
 */
class FHIRPathEngineLimitsTests {

  private static FHIRPathEngine engine() {
    return new FHIRPathEngine(Mockito.mock(IWorkerContext.class));
  }

  @Test
  void repeatThatNeverStopsFindingThingsIsStopped() {
    FHIRException e = assertThrows(FHIRException.class, () -> engine().evaluate(new StringType("x"), "repeat('a')"));
    assertTrue(e.getMessage().contains("after " + FHIRPathEngine.MAX_REPEAT_ROUNDS + " rounds"), e.getMessage());
  }

  @Test
  void repeatThatStopsStillWorks() {
    Patient p = new Patient();
    p.addContact();
    p.addContact();
    assertEquals(2, engine().evaluate(p, "repeat(contact)").size());
  }

  @ParameterizedTest
  @ValueSource(strings = {"$this + 1", "1 + $this", "$this - 1", "$this * 2", "$this / 2", "$this div 2", "$this mod 2"})
  void arithmeticOnAHugeDecimalIsEmpty(String expression) {
    // expanded, 1e999999999 is a billion digits
    List<Base> result = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> engine().evaluate(new DecimalType("1e999999999"), expression));
    assertTrue(result.isEmpty(), expression + " gave " + result);
  }

  @Test
  void arithmeticOnANormalDecimalStillWorks() {
    List<Base> result = engine().evaluate(new DecimalType("2.5"), "$this + 1");
    assertEquals(1, result.size());
    assertEquals("3.5", result.get(0).primitiveValue());
  }

  @Test
  void traceLogIsCut() {
    FHIRPathEngine fp = engine();
    StringType big = new StringType("x".repeat(6000000));
    fp.evaluate(big, "trace('a') | trace('b')");
    // forLog() is " (" + the log + ")": the log is cut at 10,000,000 characters, and then ends with an ellipsis
    String log = fp.forLog();
    assertTrue(log.length() <= 10000000 + 4, "the log is " + log.length() + " characters");
    assertTrue(log.endsWith("\u2026)"), "the log should end with an ellipsis, where it was cut");
  }
}
