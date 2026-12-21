package org.hl7.fhir.spotbugs.fixtures;

import java.util.regex.Pattern;

public class ExplicitPatternFixture {

  static final Pattern STATIC_FIELD_PATTERN = Pattern.compile("a+b");

  Pattern compileInMethod(String regex) {
    return Pattern.compile(regex);
  }

  boolean matchesInMethod(String regex, String input) {
    return Pattern.matches(regex, input);
  }
}
