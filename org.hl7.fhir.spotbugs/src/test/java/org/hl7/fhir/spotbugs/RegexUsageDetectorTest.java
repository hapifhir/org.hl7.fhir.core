package org.hl7.fhir.spotbugs;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import edu.umd.cs.findbugs.BugCollection;
import edu.umd.cs.findbugs.BugInstance;
import edu.umd.cs.findbugs.FieldAnnotation;
import edu.umd.cs.findbugs.test.SpotBugsExtension;
import edu.umd.cs.findbugs.test.SpotBugsRunner;

@ExtendWith(SpotBugsExtension.class)
class RegexUsageDetectorTest {

  private static final String FIXTURES = "org/hl7/fhir/spotbugs/fixtures/";

  /**
   * Returns "methodName" for each regex bug of the given type, or "field:fieldName" when the bug is attached to a
   * field.
   */
  private static List<String> regexBugLocations(BugCollection bugs, String bugType) {
    return StreamSupport.stream(bugs.spliterator(), false)
      .filter(bug -> bugType.equals(bug.getType()))
      .map(RegexUsageDetectorTest::location)
      .sorted()
      .collect(Collectors.toList());
  }

  private static String location(BugInstance bug) {
    FieldAnnotation field = bug.getPrimaryField();
    return field != null ? "field:" + field.getFieldName() : bug.getPrimaryMethod().getMethodName();
  }

  private static List<BugInstance> regexBugs(BugCollection bugs) {
    return StreamSupport.stream(bugs.spliterator(), false)
      .filter(bug -> bug.getType().startsWith("REGEX_"))
      .collect(Collectors.toList());
  }

  private static BugCollection analyze(SpotBugsRunner spotbugs, String... fixtureClasses) {
    Path[] paths = new Path[fixtureClasses.length];
    for (int i = 0; i < fixtureClasses.length; i++) {
      paths[i] = Paths.get("target/test-classes", fixtureClasses[i] + ".class");
    }
    return spotbugs.performAnalysis(paths);
  }

  @Test
  void explicitPatternUsageIsReported(SpotBugsRunner spotbugs) {
    BugCollection bugs = analyze(spotbugs, FIXTURES + "ExplicitPatternFixture");

    assertThat(regexBugLocations(bugs, RegexUsageDetector.REGEX_EXPLICIT_PATTERN_USAGE))
      .containsExactly("compileInMethod", "field:STATIC_FIELD_PATTERN", "matchesInMethod");
  }

  @Test
  void implicitStringUsageIsReportedExceptFastPathSplits(SpotBugsRunner spotbugs) {
    BugCollection bugs = analyze(spotbugs, FIXTURES + "StringFixture");

    assertThat(regexBugLocations(bugs, RegexUsageDetector.REGEX_IMPLICIT_STRING_USAGE))
      .containsExactly(
        "callMatches",
        "callReplaceAll",
        "callReplaceFirst",
        "splitOnEscapedLetter",
        "splitOnMetacharacter",
        "splitOnNonConstant",
        "splitOnRegex",
        "splitOnRegexWithLimit");
  }

  @Test
  void regexUtilsUsageIsReported(SpotBugsRunner spotbugs) {
    BugCollection bugs = analyze(spotbugs, FIXTURES + "RegexUtilsFixture");

    assertThat(regexBugLocations(bugs, RegexUsageDetector.REGEX_UTILS_USAGE))
      .containsExactly("callApacheRegExUtils", "callFhirRegexUtils");
  }

  @Test
  void lookAlikeMethodsAreNotReported(SpotBugsRunner spotbugs) {
    BugCollection bugs = analyze(spotbugs, FIXTURES + "LookAlikeFixture", FIXTURES + "LookAlikeFixture$Coding");

    assertThat(regexBugs(bugs)).isEmpty();
  }

  @Test
  void lambdasAndMethodReferencesAreReported(SpotBugsRunner spotbugs) {
    BugCollection bugs = analyze(spotbugs, FIXTURES + "LambdaFixture");

    assertThat(regexBugLocations(bugs, RegexUsageDetector.REGEX_EXPLICIT_PATTERN_USAGE))
      .containsExactly(
        "explicitPatternInLambda",
        "field:STATIC_FIELD_METHOD_REFERENCE",
        "methodReferenceInLambda",
        "patternCompileReference",
        "patternMatchesReference");
    assertThat(regexBugLocations(bugs, RegexUsageDetector.REGEX_IMPLICIT_STRING_USAGE))
      .containsExactly(
        "<init>",
        "field:STATIC_FIELD_LAMBDA",
        "nestedLambda",
        "staticMethodWithLambda",
        "stringMatchesReference",
        "stringSplitReference");
    assertThat(regexBugLocations(bugs, RegexUsageDetector.REGEX_UTILS_USAGE))
      .containsExactly("regexUtilsInLambda", "regexUtilsReference");
  }

  @Test
  void suppressionsOnFieldsMethodsAndLambdasAreHonoured(SpotBugsRunner spotbugs) {
    BugCollection bugs = analyze(spotbugs, FIXTURES + "SuppressedFixture");

    assertThat(regexBugLocations(bugs, RegexUsageDetector.REGEX_EXPLICIT_PATTERN_USAGE))
      .containsExactly("field:UNSUPPRESSED_FIELD_PATTERN");
    assertThat(regexBugLocations(bugs, RegexUsageDetector.REGEX_IMPLICIT_STRING_USAGE))
      .containsExactly("lambda$overloadedWithLambda$3", "suppressedWithWrongType", "unsuppressedMethodWithLambda");
  }

  @Test
  void regexBugsAreWithinTheBuildsMaxRank(SpotBugsRunner spotbugs) {
    BugCollection bugs = analyze(spotbugs, FIXTURES + "StringFixture");

    // The SPOTBUGS profile in the root pom.xml fails the build for bugs ranked at or below spotbugs.maxRank (9)
    assertThat(regexBugs(bugs)).isNotEmpty().allSatisfy(bug -> assertThat(bug.getBugRank()).isLessThanOrEqualTo(9));
  }

  @ParameterizedTest
  @ValueSource(strings = {",", ";", "-", "/", ":", " ", "#", "\\.", "\\|", "\\$", "\\[", "\\\\"})
  void fastPathSplitRegexes(String regex) {
    assertThat(RegexUsageDetector.isFastPathSplitRegex(regex)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {".", "|", "$", "\\", "\\s", "\\d", "\\1", ",,", "[,]", "\\s+", ""})
  void regexesThatCompileAPattern(String regex) {
    assertThat(RegexUsageDetector.isFastPathSplitRegex(regex)).isFalse();
  }
}
