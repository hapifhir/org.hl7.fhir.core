package org.hl7.fhir.spotbugs.fixtures;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

public class SuppressedFixture {

  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "test fixture")
  static final Pattern SUPPRESSED_FIELD_PATTERN = Pattern.compile("a+b");

  static final Pattern UNSUPPRESSED_FIELD_PATTERN = Pattern.compile("c+d");

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "test fixture")
  static final Function<String, String> SUPPRESSED_FIELD_LAMBDA = s -> s.replaceAll("a+", "b");

  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "test fixture")
  static final Function<String, Pattern> SUPPRESSED_FIELD_METHOD_REFERENCE = Pattern::compile;

  private final Predicate<String> constructorPredicate;

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "test fixture")
  SuppressedFixture() {
    constructorPredicate = v -> v.matches("a+");
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "test fixture")
  boolean suppressedMethod(String s) {
    return s.matches("a+");
  }

  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "wrong bug type")
  boolean suppressedWithWrongType(String s) {
    return s.matches("a+");
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "test fixture")
  List<String> suppressedMethodWithLambda(List<String> values) {
    return values.stream().map(v -> v.replaceAll("a+", "b")).collect(Collectors.toList());
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "overloaded, so the lambda can't be attributed")
  List<String> overloadedWithLambda(List<String> values) {
    return values.stream().map(v -> v.replaceFirst("a+", "b")).collect(Collectors.toList());
  }

  List<String> overloadedWithLambda(List<String> values, String regex) {
    return values;
  }

  List<String> unsuppressedMethodWithLambda(List<String> values) {
    return values.stream().filter(v -> v.matches("a+")).collect(Collectors.toList());
  }

  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "test fixture")
  List<Pattern> suppressedMethodWithMethodReference(List<String> values) {
    return values.stream().map(Pattern::compile).collect(Collectors.toList());
  }
}
