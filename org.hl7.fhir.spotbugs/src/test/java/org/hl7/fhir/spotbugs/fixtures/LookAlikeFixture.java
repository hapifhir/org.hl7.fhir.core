package org.hl7.fhir.spotbugs.fixtures;

import java.util.regex.Matcher;

public class LookAlikeFixture {

  static class Coding {
    boolean matches(Coding other) {
      return this == other;
    }

    String[] split(String s) {
      return new String[] {s};
    }
  }

  boolean otherMatches(Coding a, Coding b) {
    return a.matches(b);
  }

  String[] otherSplit(Coding a) {
    return a.split("\\s+");
  }

  boolean matcherMatches(Matcher matcher) {
    return matcher.matches();
  }

  String stringReplace(String s) {
    return s.replace("a", "b");
  }
}
