package org.hl7.fhir.spotbugs.fixtures;

public class StringFixture {

  boolean callMatches(String s) {
    return s.matches("a+");
  }

  String callReplaceAll(String s) {
    return s.replaceAll("a+", "b");
  }

  String callReplaceFirst(String s) {
    return s.replaceFirst("a+", "b");
  }

  String[] splitOnRegex(String s) {
    return s.split("\\s+");
  }

  String[] splitOnRegexWithLimit(String s) {
    return s.split("[,;]", 2);
  }

  String[] splitOnMetacharacter(String s) {
    return s.split(".");
  }

  String[] splitOnNonConstant(String s, String regex) {
    return s.split(regex);
  }

  String[] splitOnEscapedLetter(String s) {
    return s.split("\\d");
  }

  String[] fastPathSplitOnComma(String s) {
    return s.split(",");
  }

  String[] fastPathSplitWithLimit(String s) {
    return s.split(",", -1);
  }

  String[] fastPathSplitOnEscapedDot(String s) {
    return s.split("\\.");
  }

  String[] fastPathSplitOnEscapedPipe(String s) {
    return s.split("\\|");
  }
}
