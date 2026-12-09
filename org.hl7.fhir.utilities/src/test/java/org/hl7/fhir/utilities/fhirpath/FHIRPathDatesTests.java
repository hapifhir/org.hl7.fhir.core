package org.hl7.fhir.utilities.fhirpath;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class FHIRPathDatesTests {

  static Stream<Arguments> dates() {
    return Stream.of(
      Arguments.of("2015", true),
      Arguments.of("2015-02", true),
      Arguments.of("2015-02-04", true),
      Arguments.of("0001-01-01", true),
      Arguments.of("9999-12-31", true),
      Arguments.of("2024-02-29", true),
      Arguments.of("2000-02-29", true),
      Arguments.of("1900-02-29", false),
      Arguments.of("2023-02-29", false),
      Arguments.of("2015-02-30", false),
      Arguments.of("2015-04-31", false),
      Arguments.of("2015-12-31", true),
      Arguments.of("0000", false),
      Arguments.of("0000-01-01", false),
      Arguments.of("2015-00", false),
      Arguments.of("2015-13", false),
      Arguments.of("2015-01-00", false),
      Arguments.of("2015-01-32", false),
      Arguments.of("2015-1-01", false),
      Arguments.of("2015-01-1", false),
      Arguments.of("15", false),
      Arguments.of("20150", false),
      Arguments.of("201502", false),
      Arguments.of("20150204", false),
      Arguments.of("2015/02/04", false),
      Arguments.of("2015-02-04T14:34", false),
      Arguments.of("2015-02-04T", false),
      Arguments.of("2015-02-04Z", false),
      Arguments.of("2015-02-04+10:00", false),
      Arguments.of(" 2015", false),
      Arguments.of("2015 ", false),
      Arguments.of("-2015", false),
      Arguments.of("+015", false),
      Arguments.of("２０１５", false), // fullwidth digits are not ASCII digits
      Arguments.of("", false),
      Arguments.of("not-a-date", false),
      Arguments.of(null, false)
    );
  }

  @ParameterizedTest
  @MethodSource("dates")
  void testIsDate(String s, boolean expected) {
    assertEquals(expected, FHIRPathDates.isDate(s), s);
  }

  static Stream<Arguments> dateParts() {
    return Stream.of(
      Arguments.of("2024-01-15T23:30:00-05:00", "2024-01-15"),
      Arguments.of("2024-01-15T23:30:00Z", "2024-01-15"),
      Arguments.of("2015-02-04T14", "2015-02-04"),
      Arguments.of("2015-02", "2015-02"),
      Arguments.of("2015", "2015"),
      Arguments.of("2015-02-30T10:00", null),
      Arguments.of("T10:00", null),
      Arguments.of(null, null)
    );
  }

  @ParameterizedTest
  @MethodSource("dateParts")
  void testDatePart(String s, String expected) {
    assertEquals(expected, FHIRPathDates.datePart(s), s);
  }
}
