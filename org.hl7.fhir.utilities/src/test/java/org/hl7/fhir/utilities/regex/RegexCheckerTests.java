package org.hl7.fhir.utilities.regex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.stream.Stream;

import org.hl7.fhir.utilities.i18n.I18nTestClass;
import org.hl7.fhir.utilities.regex.RegexChecker.Kind;
import org.hl7.fhir.utilities.regex.RegexChecker.RegexIssue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class RegexCheckerTests {

  /** the time allowed for a test of how much work the checker does: about a second on a developer machine */
  private static final long TIME_LIMIT_SECONDS = 30;

  /**
   * Work the budget doesn't count only shows as time, so some of these tests time the checker. They time the CPU this
   * thread uses, not the clock: test classes run in parallel, and on a CI runner with a few cores (and the Jacoco agent)
   * the clock time was up to 50 times what it is on a developer machine. Work that isn't counted takes minutes, so a
   * generous limit still catches it
   */
  private static void assertTakesLittleTime(Runnable body) {
    ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    boolean cpu = threads.isCurrentThreadCpuTimeSupported() && threads.isThreadCpuTimeEnabled();
    long start = cpu ? threads.getCurrentThreadCpuTime() : System.nanoTime();
    body.run();
    long taken = TimeUnit.NANOSECONDS.toMillis((cpu ? threads.getCurrentThreadCpuTime() : System.nanoTime()) - start);
    assertTrue(taken < TIME_LIMIT_SECONDS * 1000, "took " + taken + " ms" + (cpu ? " of CPU" : "") + ", more than " + TIME_LIMIT_SECONDS + " s");
  }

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
    "\\s*(\\S|\\s)*",
    "(a+b)*",
    "(\\d+,)*",
    "([^,]+,)*",
    "(Mr|Mrs)*",
    "(ab|ac)+",
    "a{2,5}",
    // general categories are followed exactly: letters aren't white space, or an apostrophe, or digits, or what isn't
    // a letter, and upper case letters aren't lower case ones
    "^\\p{L}+(\\s\\p{L}+)*$",
    "^[\\p{L}]+([ '-][\\p{L}]+)*$",
    "\\p{Lu}\\p{Ll}+( \\p{Lu}\\p{Ll}+)*",
    "(\\p{L}+\\P{L})*",
    "(\\p{Letter}+\\p{Digit})+",
    "(\\pL+\\pN)+",
    "([^\\p{L}]\\p{L}+)+",
    "(\\p{Lu}|\\p{Ll})+",
    "(\\p{^L}|\\p{L})+",
    "(\\p{gc=Nd}|\\p{gc=L})+",
    "(\\p{N}|\u00e9)+",
    // a binary property is known for ASCII
    "(\\p{Upper}|a)+"
  })
  void noIssues(String regex) {
    assertEquals(List.of(), new RegexChecker().check(regex), regex);
  }

  /** shapes that backtrack catastrophically */
  @ParameterizedTest
  @ValueSource(strings = {
    "(a+)+", "(a*)*", "(a+)*b", "(\\w+\\s?)*", "([a-z]+\\.?)*", "(x+x+)+y", "^(([a-z])+.)+[A-Z]([a-z])+$",
    "(a|aa)+", "(\\w|\\d)*", "(a|a)*", "(ab|abab)+", "(a{1,30})+",
    // the R4 base64Binary regex: the \s* that ends one repetition and the \s* that starts the next match the same text
    "(\\s*([0-9a-zA-Z\\+\\=]){4}\\s*)+",
    // a repeated item with a small bound is still a repeated item
    "(aa?)+b", "(a{1,2})+b", "(x?x?)*y", "(a{0,25})+b", "(a{1,25}){1,25}b", "(a{2,})+",
    // a group repeated a fixed number of times, more than a few, backtracks like one repeated without limit
    "(a+){5}", "(a+){10}b", "(a+){26}", "(a+){1,26}", "(.*a){20}", "(a|aa){30}b",
    // a fixed number of fixed-width items, where the item has more than one way to match: 2 ways each time round
    "(\\w|\\d){40}!", "([ab]|[bc]){40}z", "(a|a){40}z", "(a|a){5}z", "((a|a)b){9}",
    // a few of a few of a few is not a few: 64 optional items, however the counts are written
    "((a{1,4}){1,4}){1,4}b", "(((a?){4}){4}){4}b",
    // alternatives that can match the same text between them, whatever their shape
    "(a|b|ab)+c", "(ab?|a)+c", "(a|a?)+b", "((a)|(a))+b", "(a+|b)*", "(\\d+|\\d+\\.)+",
    // extra parentheses, and the other kinds of group, make no difference
    "((a|aa))+b", "((a+)+)", "(?:a+)+", "(?<n>a+)+", "((a+)?)*", "(a*)+", "(a+?)+", "((ab)+)+",
    // a separator in the middle doesn't separate one repetition from the next
    "(a*ba*)+c", "(\\s*,\\s*)+", "(\\s*x\\s*)*", "(\\w+\\s*)+", "(\\w+\\d)+", "([a-z]+)*[0-9]",
    // what's inside an atomic group or a lookaround still backtracks
    "(?>(a+)+b)", "(?=(a+)+b)x", "(?<!(a|a)*b)x",
    // syntax the analysis has to read through: comments mode, a comment group, PCRE's named and branch reset groups,
    // case insensitivity, and the escapes for classes of white space
    "(?x)( a+ )+", "(?#x)(a+)+", "(?'n'a+)+", "(?|a+)+", "(?i)(a|A)+", "(\\s+\\h)+b", "(\\v|\\n)+",
    // Unicode properties: the same shapes as with any other class. A letter above ASCII is a letter, and what a
    // property that isn't known matches doesn't matter where something else is wrong
    "(\\p{L}+)+", "([^\\p{L}]+)+", "(\\p{L}|\\p{Lu})+", "(\\p{L}+\\w)+", "(\\P{Nd}+\\p{L})+", "(\\p{Alpha}|a)+",
    "(\\p{L}|\u00e9)+", "(\\p{L}|[^a])+", "(\\p{Upper}|A)+", "(?i)(\\p{Lu}|k)+", "(\\X+x)+",
    "(\\p{NoSuchProperty}|a)+(b|b)+", "(\\p{IsGreek}+x)+(a+)+",
    // a flag set inside a group ends with the group: (?-i) in the first group doesn't turn off the (?i) for the second
    "(?i)((?-i)x)(a|A)+", "(?i:(a|A)+)", "((?i)a|A)+",
    // from the OWASP ReDoS page
    "^([a-zA-Z0-9])(([\\-.]|[_]+)?([a-zA-Z0-9]+))*(@){1}[a-z0-9]+[.]{1}(([a-z]{2,3})|([a-z]{2,3}[.]{1}[a-z]{2,3}))$"
  })
  void malicious(String regex) {
    List<RegexIssue> issues = new RegexChecker().check(regex);
    assertEquals(1, issues.stream().filter(i -> i.getKind() == Kind.MALICIOUS).count(), regex + ": " + issues);
  }

  /** shapes that look like the malicious ones, but have only one way to match any text (portability is another matter) */
  @ParameterizedTest
  @ValueSource(strings = {
    // a repeated separator, or a group of alternatives as the separator
    "\\S+(\\s+\\S+)*", "[^\\s]+(\\s+[^\\s]+)*", "([a-z]+[0-9]+)+", "(a+b+)+c", "(\\w+(,|;))+", "([a-z]+(-|_))*[a-z]+",
    "(a+,\\s*)+", "(\\s*,\\s*x)+", "(a*b)+", "(a+?b)*",
    // a fixed number of fixed-width items
    "([0-9a-f]{8})+", "(a{5})+", "(a{2}|b{3})+", "(?:[A-Za-z0-9+/]{4})*", "([0-9a-f]{2}:){5}[0-9a-f]{2}", "(a|b){30}c",
    "(a{5}a{5}){9}", "((ab|cd){3}){7}", "(a|a){4}z",
    // how many there must be tells one alternative from the other: the BCP-47 variant rule (5 to 8 characters, or
    // a digit and 3), with a fixed count as well, and the whole BCP-47 language tag
    "(-([A-Za-z0-9]{5,8}|[0-9][A-Za-z0-9]{3}))*", "(-([A-Za-z0-9]{5}|[0-9][A-Za-z0-9]{3}))*", "([a-z]{12}|[a-z]{11}-)+",
    "([A-Za-z]{2,3}(-[A-Za-z]{3}){0,3}|[A-Za-z]{4,8})(-[A-Za-z]{4})?(-([A-Za-z]{2}|[0-9]{3}))?(-([A-Za-z0-9]{5,8}|[0-9][A-Za-z0-9]{3}))*",
    // a few of something that is a count of single characters, or that has one way to match
    "(a{1,4}){1,4}b", "((a?){2}){2}b", "((a?){4}){2}b", "((ab?){4}){4}c",
    // a count that only applies to something with one way to match
    "([0-9]{1,3}\\.){3}[0-9]{1,3}", "(\\d+\\.){3}\\d+", "(\\.[0-9]+){0,10}", "(\\d+\\.){10}", "(ab?){10}c",
    // a few repetitions of a repeated item is a few ways, not a catastrophe
    "(a+){2}", "(a+){4}", "(\\s*\\S+){2}", "a*a*", "\\s*x\\s*", ".*a.*",
    // alternatives that can't match the same text
    "(a|b)*c", "(a|ab)*c", "(ab|a)+c", "(ab|cd)*", "(x|y+)z", "(a?)*", "((a))+", "(a|A)+",
    // the other kinds of group
    "(?:a+b)+", "(?<n>a+b)+", "(?=a+b)(a|b)+", "(?>a+b)+", "(?i)(a|b)+", "(?x)( a + b )+", "(a++b?)+", "(?'n'a+b)+",
    // a flag set in a group ends with the group
    "(?i:x)(a|A)+", "((?i)x)(a|A)+", "(?x: a )(a| a)+",
    // an atomic group matches one way only, whatever its alternatives; with nothing to choose, it's like any other group
    "(?>a|aa)+", "(?>a|a)*b", "((?>ab)|(?>cb))+", "(?>(a|aa)b)+"
  })
  void notMalicious(String regex) {
    List<RegexIssue> issues = new RegexChecker().check(regex);
    assertTrue(issues.stream().noneMatch(i -> i.getKind() == Kind.MALICIOUS), regex + ": " + issues);
  }

  /** a regex that's too long or too deeply nested to be worth analysing is reported as malicious, and isn't analysed */
  @Test
  void limits() {
    assertEquals(List.of(), new RegexChecker().check("a".repeat(RegexChecker.MAX_LENGTH)));
    assertOnlyMalicious(new RegexChecker().check("a".repeat(RegexChecker.MAX_LENGTH + 1)), "characters");
    assertOnlyMalicious(new RegexChecker().check("(a+)+" + "b".repeat(400000)), "characters");
    assertEquals(List.of(), new RegexChecker().check(nested(RegexChecker.MAX_DEPTH)));
    assertOnlyMalicious(new RegexChecker().check(nested(RegexChecker.MAX_DEPTH + 1)), "nested");
    assertOnlyMalicious(new RegexChecker().check("(".repeat(600)), "nested");
    // what's left for the analysis is small enough that it can't take long, however it's built
    assertTakesLittleTime(() -> {
      for (String regex : hostile()) {
        new RegexChecker().check(regex);
      }
    });
  }

  /** what the issue says is wrong with the regex, in English */
  /**
   * Where whether the regex can backtrack catastrophically depends on which characters something matches, and that
   * isn't worked out (a script, a block, a binary property above ASCII, a property that isn't known, a named
   * character, class intersection), the regex is neither passed nor reported as malicious: the issue says that it
   * wasn't checked, and names the first such thing in the regex
   */
  @ParameterizedTest
  @MethodSource("notCheckedRegexes")
  void notChecked(String regex, String notKnown) {
    List<RegexIssue> issues = new RegexChecker().check(regex);
    assertTrue(issues.stream().noneMatch(i -> i.getKind() == Kind.MALICIOUS), regex + ": " + issues);
    List<RegexIssue> notChecked = issues.stream().filter(i -> i.getKind() == Kind.NOT_CHECKED).collect(java.util.stream.Collectors.toList());
    assertEquals(1, notChecked.size(), regex + ": " + issues);
    assertEquals(notKnown + ", and the check does not work out all the characters that matches", feature(notChecked.get(0)));
    assertNull(notChecked.get(0).getEnginesId());
  }

  private static Stream<Arguments> notCheckedRegexes() {
    return Stream.of(
      Arguments.of("(\\p{IsLatin}+\\p{IsGreek})+", "\\p{IsLatin}"),
      Arguments.of("(\\p{script=Latin}+\\p{sc=Han})+", "\\p{script=Latin}"),
      Arguments.of("(\\p{InGreek}+\\p{InCyrillic})+", "\\p{InGreek}"),
      Arguments.of("(\\p{IsGreek}|a)+", "\\p{IsGreek}"),
      Arguments.of("(\\p{Alpha}+\\p{Digit})+", "\\p{Alpha}"),
      Arguments.of("(\\p{Upper}|\\p{Lower})+", "\\p{Upper}"),
      Arguments.of("(\\p{NoSuchProperty}+x)+", "\\p{NoSuchProperty}"),
      Arguments.of("([^\\p{NoSuchProperty}]+x)+", "\\p{NoSuchProperty}"),
      Arguments.of("(\\P{NoSuchProperty}+x)+", "\\P{NoSuchProperty}"),
      Arguments.of("(\\pL|\\p{NoSuchProperty})+", "\\p{NoSuchProperty}"),
      Arguments.of("(\\N{BULLET}|a)+", "\\N{BULLET}"),
      Arguments.of("([\\p{L}&&[a-z]]|a)+", "[\\p{L}&&[a-z]]"),
      // a range above ASCII with too many characters to look at each of them
      Arguments.of("(\\p{L}|[\u4e00-\u9fff])+", "\\p{L}"));
  }

  private static String feature(RegexIssue issue) {
    return new I18nTestClass().formatMessage(issue.getFeatureId(), issue.getFeatureArgs());
  }

  private static void assertOnlyMalicious(List<RegexIssue> issues, String feature) {
    assertEquals(1, issues.size(), issues.toString());
    assertEquals(Kind.MALICIOUS, issues.get(0).getKind());
    assertTrue(feature(issues.get(0)).contains(feature), issues.toString());
  }

  private static String nested(int depth) {
    return "(".repeat(depth) + "a" + ")".repeat(depth);
  }

  /** regexes inside the limits, built to make the analysis work as hard as it can */
  private static List<String> hostile() {
    StringBuilder levels = new StringBuilder("a");
    for (int i = 0; i < RegexChecker.MAX_DEPTH; i++) {
      levels.insert(0, "(").append((char) ('b' + i)).append(")*");
    }
    StringBuilder counts = new StringBuilder("a");
    for (int i = 0; i < RegexChecker.MAX_DEPTH; i++) {
      counts.insert(0, "(").append("){4}");
    }
    StringBuilder empties = new StringBuilder("^");
    for (int i = 0; i < RegexChecker.MAX_DEPTH; i++) {
      empties.insert(0, "(").append("){4}");
    }
    return List.of(levels.toString(), counts.toString(), empties.toString(),
      "(" + "[a-z]|".repeat(160) + "[a-z])*", "(" + ".?".repeat(490) + ")*", "(" + "abcde|".repeat(160) + "abcde)*",
      "(" + "x{1,4}".repeat(160) + ")+", "(" + ".*".repeat(490) + ")+");
  }

  private static Stream<Arguments> portability() {
    return Stream.of(
      Arguments.of("(?=a)b", "lookahead"),
      Arguments.of("(?<!a)b", "lookbehind"),
      Arguments.of("(a)\\1", "a backreference (\\1)"),
      Arguments.of("(a)(b)\\1\\2", "a backreference (\\1)"),
      Arguments.of("(a)\\k<x>", "a named backreference (\\k<..>)"),
      Arguments.of("(?<x>a)", "a named group ((?<..>))"),
      Arguments.of("a\\Kb", "the escape \\K"),
      Arguments.of("a*+", "a possessive quantifier"),
      Arguments.of("a{2}+", "a possessive quantifier"),
      Arguments.of("(?>a)", "an atomic group"),
      Arguments.of("\\Qa.b\\E", "\\Q..\\E quoting"),
      Arguments.of("abc\\z", "the anchor \\z"),
      Arguments.of("(?i)abc", "inline flags"),
      Arguments.of("\\p{javaLowerCase}", "a Java character class (\\p{javaLowerCase})"),
      Arguments.of("[a-z&&[^aeiou]]", "character class intersection (&&)"),
      Arguments.of("(?P<x>a)", "a Python-style named group ((?P<..>))"),
      Arguments.of("\\R", "the escape \\R"),
      Arguments.of("(?'x'a)", "a PCRE group ((?'..))"),
      Arguments.of("(?|a|b)", "a PCRE group ((?|..))"),
      Arguments.of("a(?R)?b", "a PCRE group ((?R..))")
    );
  }

  @ParameterizedTest
  @MethodSource("portability")
  void portability(String regex, String feature) {
    List<RegexIssue> issues = new RegexChecker().check(regex);
    assertEquals(1, issues.size(), regex + ": " + issues);
    assertEquals(Kind.PORTABILITY, issues.get(0).getKind());
    assertEquals(feature, feature(issues.get(0)));
    String engines = new I18nTestClass().formatMessage(issues.get(0).getEnginesId());
    assertTrue(!engines.isEmpty() && !engines.equals(issues.get(0).getEnginesId()), engines);
  }

  /** possessive quantifiers and atomic groups don't backtrack: not portable, but not malicious */
  @ParameterizedTest
  @ValueSource(strings = {"(a++)+", "(?>a+)+"})
  void noBacktracking(String regex) {
    List<RegexIssue> issues = new RegexChecker().check(regex);
    assertEquals(1, issues.size(), regex + ": " + issues);
    assertEquals(Kind.PORTABILITY, issues.get(0).getKind());
  }

  private static Stream<Arguments> details() {
    String nested = "nested quantifiers (a repeated item inside a repeated group, with nothing to tell the repetitions apart)";
    String alternatives = "a repeated group whose alternatives can match the same text";
    return Stream.of(
      Arguments.of("(a+)+", nested),
      Arguments.of("(x+x+)+y", nested),
      Arguments.of("(aa?)+b", nested),
      Arguments.of("(\\s*,\\s*)+", nested),
      Arguments.of("(\\w|\\d)*", alternatives),
      Arguments.of("(a|b|ab)+c", alternatives),
      Arguments.of("((a|aa))+b", alternatives)
    );
  }

  /** a malicious issue says which kind of thing it is, and has no engines */
  @ParameterizedTest
  @MethodSource("details")
  void details(String regex, String feature) {
    List<RegexIssue> issues = new RegexChecker().check(regex);
    assertEquals(1, issues.size(), regex + ": " + issues);
    assertEquals(Kind.MALICIOUS, issues.get(0).getKind());
    assertEquals(feature, feature(issues.get(0)));
    assertNull(issues.get(0).getEnginesId());
  }

  /** which engines have a problem with a feature */
  @Test
  void engines() {
    assertEquals("RE2 (Go, re2js), Python", engines("(a)\\k<x>"));
    assertEquals("Python, which only has (?P<..>)", engines("(?<x>a)"));
    assertEquals("most engines other than PCRE", engines("a\\Kb")); // Java has no \K
    assertEquals("most engines other than Java and PCRE, which don't support it or read it differently", engines("\\R"));
  }

  private static String engines(String regex) {
    List<RegexIssue> issues = new RegexChecker().check(regex);
    assertEquals(1, issues.size(), regex + ": " + issues);
    return new I18nTestClass().formatMessage(issues.get(0).getEnginesId());
  }

  /** a checker remembers the regexes it has checked, and stops checking new ones when the work allowed is used up */
  @Test
  void budget() {
    RegexChecker checker = new RegexChecker(5000);
    assertEquals(1, checker.check("(a+)+").size());
    assertEquals(List.of(), checker.check("[a-z]+"));
    assertTrue(!checker.isExhausted() && !checker.takeExhaustedNotice());
    // this one uses the rest of it
    assertEquals(1, checker.check("(" + ".*".repeat(100) + ")+").size());
    assertTrue(checker.isExhausted());
    assertTrue(!checker.takeExhaustedNotice(), "nothing has gone unchecked yet");
    // seen before: still answered. New: not checked, and it says so once
    assertEquals(1, checker.check("(a+)+").size());
    assertTrue(!checker.takeExhaustedNotice());
    assertEquals(List.of(), checker.check("(b+)+"));
    assertTrue(checker.takeExhaustedNotice());
    assertEquals(List.of(), checker.check("(c+)+"));
    assertTrue(!checker.takeExhaustedNotice());
    // too long is still too long: that takes no work
    assertEquals(1, checker.check("a".repeat(RegexChecker.MAX_LENGTH + 1)).size());
  }

  /** with the default budget, regexes built to be expensive stop being analysed after a few of them */
  @Test
  void budgetLimitsHostileContent() {
    RegexChecker checker = new RegexChecker();
    assertTakesLittleTime(() -> {
      for (int i = 0; i < 5000; i++) {
        checker.check("(" + ".*".repeat(480) + "){" + i + "}");
      }
    });
    assertTrue(checker.isExhausted());
    assertTrue(checker.takeExhaustedNotice());
  }

  /**
   * the budget counts the work on what's inside an atomic group or a possessive repeat, which the analysis comes back
   * to for every copy that counted repeats make of it: a group that only matches nothing takes no place in the
   * automaton, so nothing else limits the copies
   */
  @ParameterizedTest
  @MethodSource("repeatedCopies")
  void budgetLimitsWorkOnRepeatedCopies(String body) {
    RegexChecker checker = new RegexChecker();
    assertTakesLittleTime(() -> {
      for (int i = 0; i < 2000; i++) {
        checker.check("((((((((" + body + "){4}){4}){4}){4}){4}){4}){4}){4}x{" + i + "}");
      }
    });
    assertTrue(checker.isExhausted());
    assertTrue(checker.takeExhaustedNotice());
  }

  private static Stream<String> repeatedCopies() {
    String empty = "\\b".repeat(440);
    return Stream.of(
      "(?>" + empty + "|\\b)",    // an atomic group that matches nothing
      "(?:" + empty + ")*+",      // the same, as a possessive repeat
      "(?>" + empty + "|\\b){9}"); // and in a repeat of a fixed width
  }

  /**
   * Unicode properties take no more work than any other class - nothing is looked up or worked out for them, whether
   * the name is known or not - so content full of them is checked quickly, long before the budget is used up
   */
  @ParameterizedTest
  @ValueSource(strings = {"\\p{L}\\p{Lu}\\P{N}[^\\p{P}]", "\\pq", "\\p{Inq%d}", "\\p{Isq%d}", "\\p{sc=q%d}", "\\P{q%d}", "(?i)[\\p{L}\\p{N}%d]"})
  void unicodePropertiesTakeLittleWork(String property) {
    RegexChecker checker = new RegexChecker();
    assertTakesLittleTime(() -> {
      int n = 0;
      for (int i = 0; i < 2000; i++) {
        StringBuilder regex = new StringBuilder("x{" + i + "}");
        while (regex.length() < 900) {
          regex.append(String.format(property, n++));
        }
        checker.check(regex.toString());
      }
    });
    assertTrue(!checker.isExhausted());
  }

  /**
   * a great many pairs of positions that are each done with as soon as they're found: the search for two paths
   * mustn't take longer over a pair than the work it counts for it (it did, while it kept the pairs in a BitSet)
   */
  @Test
  void budgetLimitsWorkOnPairs() {
    RegexChecker checker = new RegexChecker();
    String shape = "a(?:" + "a|".repeat(469) + "a)";
    assertTakesLittleTime(() -> {
      for (int i = 0; i < 2000; i++) {
        checker.check(shape + "x{" + i + "}");
      }
    });
    assertTrue(checker.isExhausted());
  }

  /** a regex with a great many portability issues is reported for the first of them: each is a message wherever the regex is used */
  @Test
  void portabilityIssuesAreLimited() {
    StringBuilder regex = new StringBuilder();
    for (int i = 0; i < 90; i++) {
      regex.append("\\p{java").append(i).append('}');
    }
    assertEquals(20, new RegexChecker().check(regex.toString()).stream().filter(i -> i.getKind() == Kind.PORTABILITY).count());
  }

  /** ordinary regexes use next to none of the default budget */
  @Test
  void budgetIsAmpleForRealContent() {
    RegexChecker checker = new RegexChecker(RegexChecker.DEFAULT_WORK / 1000);
    for (int i = 0; i < 20; i++) {
      assertEquals(List.of(), checker.check("([0-9]([0-9]([0-9][1-9]|[1-9]0)|[1-9]00)|[1-9]000)(-(0[1-9]|1[0-2])(-(0[1-9]|[1-2][0-9]|3[0-1]))?)?x{" + i + "}"));
    }
    assertTrue(!checker.isExhausted());
  }

  /** a regex that isn't one (no engine will run it) has no issues: it isn't analysed */
  @ParameterizedTest
  @ValueSource(strings = {"(unclosed+)+(", "(a+)+)", "[a-z", "(a+)+\\", "(a+)+\\x{zz}", "(a+)+\\x{}", "(a+)+\\x{110000}", "(a+)+\\uzzzz", "(a+)+\\x1"})
  void notARegex(String regex) {
    assertEquals(List.of(), new RegexChecker().check(regex), regex);
  }

  /** a class inside a class is reported whatever came before it in the regex */
  @Test
  void nestedClassAfterIntersection() {
    List<RegexIssue> issues = new RegexChecker().check("[a&&b]x[c[d]]");
    assertEquals(2, issues.size(), issues.toString());
    assertEquals("character class intersection (&&)", feature(issues.get(0)));
    assertEquals("a character class inside a character class (union or intersection)", feature(issues.get(1)));
  }
}
