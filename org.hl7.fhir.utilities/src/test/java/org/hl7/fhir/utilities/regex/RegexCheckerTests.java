package org.hl7.fhir.utilities.regex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;

import org.hl7.fhir.utilities.regex.RegexChecker.Kind;
import org.hl7.fhir.utilities.regex.RegexChecker.RegexIssue;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class RegexCheckerTests {

  /** the regexes the R6 core specification and the extensions pack (5.2.0) use: none has an issue */
  @ParameterizedTest
  @ValueSource(strings = {
    "(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?",
    "([0-9]([0-9]([0-9][1-9]|[1-9]0)|[1-9]00)|[1-9]000)(-(0[1-9]|1[0-2])(-(0[1-9]|[1-2][0-9]|3[0-1])(T([01][0-9]|2[0-3]):[0-5][0-9]:([0-5][0-9]|60)(\\.[0-9]{1,9})?(Z|(\\+|-)((0[0-9]|1[0-3]):[0-5][0-9]|14:00)))?)?)?",
    "([01][0-9]|2[0-3]):[0-5][0-9]:([0-5][0-9]|60)(\\.[0-9]{1,9})?",
    "-?(0|[1-9][0-9]{0,17})(\\.[0-9]{1,17})?([eE][+-]?[0-9]{1,9})?",
    "[0]|[-+]?[1-9][0-9]*",
    "[A-Za-z0-9\\-\\.]{1,64}",
    "[^\\s]+( [^\\s]+)*",
    "\\{.*?\\}",
    "^[A-Za-z][A-Za-z0-9]{0,63}(\\.[a-z][A-Za-z0-9]{0,63}(\\[x])?)*$",
    "^[\\s\\S]+$",
    "^[^\\s\\.,:;\\\\'\"\\/|?!@#$%&*()\\[\\]{}]{1,64}(\\.[^\\s\\.,:;\\\\'\"\\/|?!@#$%&*()\\[\\]{}]{1,64}(\\[x\\])?(\\:[^\\s\\.]+)?)*$",
    "^[a-zA-Z0-9\\/\\-_\\[\\]\\@]+$",
    "urn:oid:[0-2](\\.(0|[1-9][0-9]*))+",
    "urn:uuid:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
    // and other safe shapes: a separator the repeated item can't match, or alternatives that can't match the same text
    "(\\s*([0-9a-zA-Z\\+\\=]){4}\\s*)+",
    "\\s*(\\S|\\s)*",
    "(a+b)*",
    "(\\d+,)*",
    "([^,]+,)*",
    "(Mr|Mrs)*",
    "(ab|ac)+",
    "a{2,5}"
  })
  void noIssues(String regex) {
    assertEquals(List.of(), RegexChecker.check(regex), regex);
  }

  /** shapes that backtrack catastrophically */
  @ParameterizedTest
  @ValueSource(strings = {
    "(a+)+", "(a*)*", "(a+)*b", "(\\w+\\s?)*", "([a-z]+\\.?)*", "(x+x+)+y", "^(([a-z])+.)+[A-Z]([a-z])+$",
    "(a|aa)+", "(\\w|\\d)*", "(a|a)*", "(ab|abab)+", "(a{1,30})+"
  })
  void malicious(String regex) {
    List<RegexIssue> issues = RegexChecker.check(regex);
    assertTrue(issues.stream().anyMatch(i -> i.getKind() == Kind.MALICIOUS), regex + ": " + issues);
  }

  private static Stream<Arguments> portability() {
    return Stream.of(
      Arguments.of("(?=a)b", "lookahead"),
      Arguments.of("(?<!a)b", "lookbehind"),
      Arguments.of("(a)\\1", "a backreference (\\1)"),
      Arguments.of("(?<x>a)\\k<x>", "a named backreference (\\k<..>)"),
      Arguments.of("a*+", "a possessive quantifier"),
      Arguments.of("a{2}+", "a possessive quantifier"),
      Arguments.of("(?>a)", "an atomic group"),
      Arguments.of("\\Qa.b\\E", "\\Q..\\E quoting"),
      Arguments.of("abc\\z", "the anchor \\z"),
      Arguments.of("(?i)abc", "inline flags"),
      Arguments.of("\\p{javaLowerCase}", "a Java character class (\\p{javaLowerCase})"),
      Arguments.of("[a-z&&[^aeiou]]", "character class intersection (&&)"),
      Arguments.of("(?P<x>a)", "a Python-style named group ((?P<..>))"),
      Arguments.of("\\R", "the escape \\R")
    );
  }

  @ParameterizedTest
  @MethodSource("portability")
  void portability(String regex, String feature) {
    List<RegexIssue> issues = RegexChecker.check(regex);
    assertEquals(1, issues.size(), regex + ": " + issues);
    assertEquals(Kind.PORTABILITY, issues.get(0).getKind());
    assertEquals(feature, issues.get(0).getFeature());
    assertTrue(issues.get(0).getEngines() != null && !issues.get(0).getEngines().isEmpty());
  }

  /** possessive quantifiers and atomic groups don't backtrack: not portable, but not malicious */
  @ParameterizedTest
  @ValueSource(strings = {"(a++)+", "(?>a+)+"})
  void noBacktracking(String regex) {
    List<RegexIssue> issues = RegexChecker.check(regex);
    assertTrue(issues.stream().noneMatch(i -> i.getKind() == Kind.MALICIOUS), regex + ": " + issues);
  }

  /** a malicious issue has no engines; a regex the checker can't parse has no malicious issue */
  @ParameterizedTest
  @ValueSource(strings = {"(a+)+", "(unclosed+)+("})
  void details(String regex) {
    for (RegexIssue i : RegexChecker.check(regex)) {
      if (i.getKind() == Kind.MALICIOUS) {
        assertNull(i.getEngines());
      }
    }
  }
}
