package org.hl7.fhir.utilities;

import java.util.regex.Pattern;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Manual check for RegexUsageDetector. DELETE ME.
  */
public class RegexDetectorManualCheck {

    // 1. REGEX_EXPLICIT_PATTERN_USAGE: Pattern.compile stored in a static field
  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "case 1")
  static final Pattern STATIC_FIELD_COMPILE = Pattern.compile("a+b");

}
