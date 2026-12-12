package org.hl7.fhir.spotbugs.fixtures;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.RegExUtils;
import org.hl7.fhir.utilities.regex.RegexUtils;

public class LambdaFixture {

  static final Function<String, String> STATIC_FIELD_LAMBDA = s -> s.replaceAll("a+", "b");

  static final Function<String, Pattern> STATIC_FIELD_METHOD_REFERENCE = Pattern::compile;

  private final Predicate<String> constructorPredicate;

  LambdaFixture() {
    constructorPredicate = v -> v.matches("a+");
  }

  List<Pattern> explicitPatternInLambda(List<String> values) {
    return values.stream().map(v -> Pattern.compile(v)).collect(Collectors.toList());
  }

  List<String> regexUtilsInLambda(List<String> values) {
    return values.stream().map(v -> RegexUtils.replaceAll(v, "a+", "b")).collect(Collectors.toList());
  }

  static List<String> staticMethodWithLambda(List<String> values) {
    return values.stream().filter(v -> v.matches("a+")).collect(Collectors.toList());
  }

  List<Long> nestedLambda(List<String> values) {
    return values.stream().map(v -> values.stream().filter(w -> w.matches(v)).count()).collect(Collectors.toList());
  }

  List<Pattern> patternCompileReference(List<String> values) {
    return values.stream().map(Pattern::compile).collect(Collectors.toList());
  }

  BiPredicate<String, CharSequence> patternMatchesReference() {
    return Pattern::matches;
  }

  BiPredicate<String, String> stringMatchesReference() {
    return String::matches;
  }

  BiFunction<String, String, String[]> stringSplitReference() {
    return String::split;
  }

  BiFunction<String, String, String> regexUtilsReference() {
    return RegExUtils::removeAll;
  }

  Supplier<Function<String, Pattern>> methodReferenceInLambda() {
    return () -> Pattern::compile;
  }

  List<String[]> fastPathSplitInLambda(List<String> values) {
    return values.stream().map(v -> v.split(",")).collect(Collectors.toList());
  }

  List<String> nonRegexMethodReference(List<String> values) {
    return values.stream().map(String::toUpperCase).collect(Collectors.toList());
  }
}
