package org.hl7.fhir.dstu3.utils;

import org.hl7.fhir.dstu3.fhirpath.FHIRLexer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FHIRLexerTest {
  @ParameterizedTest
  @ValueSource(strings = {"a", "ab", "a1", "ab_c", "a_bc", "a_", "Patient", "value_x"})
  void isTokenAcceptsNames(String name) {
    Assertions.assertTrue(new FHIRLexer(name).isToken());
  }

  @Test
  void isTokenRejectsNonNames() {
    Assertions.assertFalse(new FHIRLexer("1a").isToken());
    Assertions.assertFalse(new FHIRLexer("'a'").isToken());
  }
}
