package org.hl7.fhir.utils;

import java.util.stream.Stream;

import org.hl7.fhir.services.fhirpath.FHIRLexer;
import org.hl7.fhir.services.fhirpath.FHIRLexer.FHIRLexerException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class FHIRLexerTest {
  @Test
  @DisplayName("Test that a 'null' current value returns 'false' when FHIRLexer.isConstant() is called, and not NPE.")
  void getCurrent() {
    FHIRLexer lexer = new FHIRLexer(null, null, false, true);
    String lexerCurrent = lexer.getCurrent();
    Assertions.assertNull(lexerCurrent);
    Assertions.assertFalse(lexer.isConstant());
  }

  @ParameterizedTest
  @ValueSource(strings = {"'\\u'", "'\\u00'", "'\\u004'", "'\\uZZZZ'", "'\\u-041'", "'\\u+041'"})
  void processConstantRejectsInvalidUnicodeEscape(String constant) {
    FHIRLexer lexer = new FHIRLexer(null, null, false, true);
    Assertions.assertThrows(FHIRLexerException.class, () -> lexer.processConstant(constant));
  }

  @ParameterizedTest
  @ValueSource(strings = {"'\\u'", "'\\u00'", "'\\u004'", "'\\uZZZZ'", "'\\u-041'", "'\\u+041'"})
  void processFixedNameRejectsInvalidUnicodeEscape(String constant) {
    FHIRLexer lexer = new FHIRLexer(null, null, false, true);
    String name = "`" + constant.substring(1, constant.length() - 1) + "`";
    Assertions.assertThrows(FHIRLexerException.class, () -> lexer.processFixedName(name));
  }

  @ParameterizedTest
  @MethodSource("escapes")
  void processConstantReadsEscapes(String constant, String expected) {
    Assertions.assertEquals(expected, new FHIRLexer(null, null, false, true).processConstant("'" + constant + "'"));
  }

  @ParameterizedTest
  @MethodSource("escapes")
  void processFixedNameReadsEscapes(String name, String expected) {
    Assertions.assertEquals(expected, new FHIRLexer(null, null, false, true).processFixedName("`" + name + "`"));
  }

  private static Stream<Arguments> escapes() {
    return Stream.of(
      Arguments.of("\\u006eame", "name"),
      Arguments.of("na\\tme", "na\tme"),
      Arguments.of("a\\\\b", "a\\b"),
      Arguments.of("a\\`b", "a`b"),
      Arguments.of("a\\'b", "a'b"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"a", "ab", "a1", "ab_c", "a_bc", "a_", "Patient", "value_x"})
  void isTokenAcceptsNames(String name) {
    Assertions.assertTrue(new FHIRLexer(name, null, false, false).isToken());
  }

  @Test
  void isTokenRejectsNonNames() {
    Assertions.assertFalse(new FHIRLexer("1a", null, false, false).isToken());
    Assertions.assertFalse(new FHIRLexer("'a'", null, false, false).isToken());
  }

  @ParameterizedTest
  @MethodSource("comments")
  void locationAfterComment(String source, int line, int column) {
    FHIRLexer lexer = new FHIRLexer(source, null, false, false);
    lexer.next(); // a
    Assertions.assertEquals("b", lexer.getCurrent());
    Assertions.assertEquals(line, lexer.getCurrentStartLocation().getLine());
    Assertions.assertEquals(column, lexer.getCurrentStartLocation().getColumn());
  }

  private static Stream<Arguments> comments() {
    return Stream.of(
      // a /* c */ b: b is at column 11
      Arguments.of("a /* c */ b", 1, 11),
      Arguments.of("a /* comment */ b", 1, 17),
      Arguments.of("a /* x\n y */ b", 2, 7),
      Arguments.of("a // c\n b", 2, 2));
  }
}
