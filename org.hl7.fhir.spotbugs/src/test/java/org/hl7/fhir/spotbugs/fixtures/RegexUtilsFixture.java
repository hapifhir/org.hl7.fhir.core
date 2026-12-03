package org.hl7.fhir.spotbugs.fixtures;

import org.apache.commons.lang3.RegExUtils;
import org.hl7.fhir.utilities.regex.RegexUtils;

public class RegexUtilsFixture {

  String callApacheRegExUtils(String s) {
    return RegExUtils.removeAll(s, "a+");
  }

  String callFhirRegexUtils(String s) {
    return RegexUtils.replaceAll(s, "a+", "b");
  }
}
