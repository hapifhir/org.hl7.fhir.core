package org.hl7.fhir.utilities.json;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * JsonUtilities.isJsonNumber: whether text is a number as the JSON grammar (RFC 8259) has it - an optional minus, an
 * integer part with no leading zeros, an optional fraction and an optional exponent. It's what decides whether a
 * decimal's text can be written into JSON as it is (lexical numbers)
 */
class JsonUtilitiesTests {

  @ParameterizedTest
  @ValueSource(strings = {"0", "-0", "1", "-1", "10", "1234567890", "0.5", "-0.5", "1.50", "1.0000000000000000001",
    "1e5", "1E5", "1e+5", "1e-5", "-1.5E-10", "0e0", "123456789012345678901234567890"})
  void numbers(String v) {
    assertTrue(JsonUtilities.isJsonNumber(v), v);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "-", "+1", ".5", "1.", "01", "-01", "00", "1e", "1e+", "1.e5", "0x10", " 1", "1 ", "1,5",
    "NaN", "Infinity", "-Infinity", "1..2", "1e5.5", "--1", "１"})
  void notNumbers(String v) {
    assertFalse(JsonUtilities.isJsonNumber(v), v);
  }

  @org.junit.jupiter.api.Test
  void nullIsNotANumber() {
    assertFalse(JsonUtilities.isJsonNumber(null));
  }
}
