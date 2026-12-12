package org.hl7.fhir.utilities.regex;

/**
 * Stand-in for the real org.hl7.fhir.utilities RegexUtils, so that the detector tests don't depend on that
 * module. The detector matches it by class name only.
 */
public class RegexUtils {

  private RegexUtils() {
  }

  public static String replaceAll(String input, String regex, String replacement) {
    return input;
  }
}
