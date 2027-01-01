package org.hl7.fhir.utilities.fhirpath;

import org.hl7.fhir.utilities.fhirpath.FHIRPathDateArithmetic.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.TimeZone;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Date/time arithmetic as https://hl7.org/fhirpath/#datetime-arithmetic has it. A result of null is no
 * result (empty)
 */
class FHIRPathDateArithmeticTests {

  private static final Kind D = Kind.DATE;
  private static final Kind DT = Kind.DATETIME;
  private static final Kind T = Kind.TIME;

  private static Arguments add(Kind kind, String value, String amount, String unit, String expected) {
    return Arguments.of(kind, value, amount, unit, false, expected);
  }

  private static Arguments sub(Kind kind, String value, String amount, String unit, String expected) {
    return Arguments.of(kind, value, amount, unit, true, expected);
  }

  /** the examples in the specification */
  static Stream<Arguments> specification() {
    return Stream.of(
      add(D, "1973-12-25", "7", "days", "1974-01-01"),
      add(D, "1973-12-25", "7.9", "days", "1974-01-01"),
      add(D, "1973-12-25", "1", "week", "1974-01-01"),
      add(D, "2019-03-01", "24", "months", "2021-03-01"),
      add(D, "2026-01-31", "1", "month", "2026-02-28"),
      add(DT, "2026-01-01T13:00:00", "30", "minutes", "2026-01-01T13:30:00"),
      add(DT, "1973-12-25T00:00:00.000+10:00", "42.53", "seconds", "1973-12-25T00:00:42.530+10:00"),
      add(D, "1973-12-25", "1", "d", "1973-12-26"),
      add(T, "23:30:00", "1", "hour", "00:30:00"),
      add(T, "01:00:00", "48", "hour", "01:00:00"),
      add(D, "2014", "24", "months", "2016"),
      add(D, "2014", "23", "months", "2015"),
      add(D, "2016", "365", "days", "2017"),
      add(D, "2014", "11", "months", "2014"),
      add(D, "2026-02", "5", "weeks", "2026-03"),
      add(D, "2026-02", "4", "weeks", "2026-02"),
      sub(T, "00:30:00", "1", "hour", "23:30:00"),
      sub(T, "01:00:00", "2", "hours", "23:00:00"),
      sub(D, "2014", "24", "months", "2012"),
      sub(D, "2019-03-01", "24", "months", "2017-03-01"),
      sub(D, "2014", "1", "month", "2014"),
      sub(D, "2026-02", "1", "day", "2026-02")
    );
  }

  /** the result has the time zone offset of the value, or none: whatever is added, and in whatever unit */
  static Stream<Arguments> timeZones() {
    return Stream.of(
      add(DT, "2018-01-01T10:00:00", "1", "hour", "2018-01-01T11:00:00"),
      add(DT, "2018-01-01T10:00:00Z", "1", "hour", "2018-01-01T11:00:00Z"),
      add(DT, "2018-01-01T10:00:00+10:00", "1", "hour", "2018-01-01T11:00:00+10:00"),
      add(DT, "2018-01-01T10:00:00-05:00", "1", "hour", "2018-01-01T11:00:00-05:00"),
      add(DT, "2018-01-01T10:00:00+05:30", "1", "hour", "2018-01-01T11:00:00+05:30"),
      add(DT, "2018-01-01T10:00:00+14:00", "1", "hour", "2018-01-01T11:00:00+14:00"),
      add(DT, "2018-01-01T10:00:00-12:00", "1", "hour", "2018-01-01T11:00:00-12:00"),
      add(DT, "2018-01-01T10:00:00+00:00", "1", "hour", "2018-01-01T11:00:00+00:00"),
      sub(DT, "2018-01-01T10:00:00+10:00", "1", "hour", "2018-01-01T09:00:00+10:00"),
      add(DT, "2018-01-01T10:00:00+10:00", "1", "year", "2019-01-01T10:00:00+10:00"),
      add(DT, "2018-01-01T10:00:00+10:00", "1", "month", "2018-02-01T10:00:00+10:00"),
      add(DT, "2018-01-01T10:00:00+10:00", "1", "week", "2018-01-08T10:00:00+10:00"),
      add(DT, "2018-01-01T10:00:00+10:00", "1", "day", "2018-01-02T10:00:00+10:00"),
      add(DT, "2018-01-01T10:00:00+10:00", "1", "minute", "2018-01-01T10:01:00+10:00"),
      add(DT, "2018-01-01T10:00:00+10:00", "1", "second", "2018-01-01T10:00:01+10:00"),
      add(DT, "2018-01-01T10:00:00.000+10:00", "1", "millisecond", "2018-01-01T10:00:00.001+10:00"),
      // across midnight, the end of a month and the end of a year: the offset stays, the date moves
      add(DT, "2018-12-31T23:30:00+10:00", "1", "hour", "2019-01-01T00:30:00+10:00"),
      sub(DT, "2018-01-01T00:30:00-05:00", "1", "hour", "2017-12-31T23:30:00-05:00"),
      add(DT, "2018-02-28T23:00:00Z", "2", "hours", "2018-03-01T01:00:00Z"),
      // a day on which clocks change somewhere: a day is a day, and an hour is an hour
      add(DT, "2018-03-11T01:30:00-05:00", "1", "hour", "2018-03-11T02:30:00-05:00"),
      add(DT, "2018-03-10T12:00:00-05:00", "1", "day", "2018-03-11T12:00:00-05:00"),
      add(DT, "2018-10-07T01:30:00+10:00", "24", "hours", "2018-10-08T01:30:00+10:00"),
      add(DT, "2018-01-01T10:00+10:00", "90", "minutes", "2018-01-01T11:30+10:00"),
      add(DT, "2018-01-01T10:00Z", "1", "day", "2018-01-02T10:00Z")
    );
  }

  /** the result has the precision of the value */
  static Stream<Arguments> precision() {
    return Stream.of(
      // a quantity in the precision of the value, or less precise than it
      add(D, "2014", "1", "year", "2015"),
      add(D, "2014-06", "1", "year", "2015-06"),
      add(D, "2014-06", "7", "months", "2015-01"),
      add(D, "2014-06-15", "1", "year", "2015-06-15"),
      add(D, "2014-06-15", "1", "month", "2014-07-15"),
      add(DT, "2014-06-15T10", "1", "day", "2014-06-16T10"),
      add(DT, "2014-06-15T10", "15", "hours", "2014-06-16T01"),
      add(DT, "2014-06-15T10:30", "1", "hour", "2014-06-15T11:30"),
      add(DT, "2014-06-15T10:30", "45", "minutes", "2014-06-15T11:15"),
      add(DT, "2014-06-15T10:30:15", "50", "seconds", "2014-06-15T10:31:05"),
      add(DT, "2014-06-15T10:30:15.250", "800", "milliseconds", "2014-06-15T10:30:16.050"),
      add(T, "10", "3", "hours", "13"),
      add(T, "10:00", "30", "minutes", "10:30"),
      add(T, "10:00", "1", "hour", "11:00"),
      add(T, "10:00:00", "30", "minutes", "10:30:00"),
      add(T, "10:00:00.000", "30", "minutes", "10:30:00.000"),
      add(T, "T10:00", "30", "minutes", "10:30"),
      // a quantity that is more precise than the value: converted to its precision, and the rest dropped
      add(D, "2014", "12", "months", "2015"),
      add(D, "2014", "35", "months", "2016"),
      add(D, "2014", "364", "days", "2014"),
      add(D, "2014", "730", "days", "2016"),
      add(D, "2014", "52", "weeks", "2014"),
      add(D, "2014", "53", "weeks", "2015"),
      sub(D, "2014", "23", "months", "2013"),
      sub(D, "2014", "365", "days", "2013"),
      add(D, "2014-06", "29", "days", "2014-06"),
      add(D, "2014-06", "30", "days", "2014-07"),
      add(D, "2014-06", "61", "days", "2014-08"),
      sub(D, "2014-06", "30", "days", "2014-05"),
      add(DT, "2014", "8760", "hours", "2015"),
      add(DT, "2014", "8759", "hours", "2014"),
      add(DT, "2014-06", "720", "hours", "2014-07"),
      add(DT, "2014-06-15", "23", "hours", "2014-06-15"),
      add(DT, "2014-06-15", "24", "hours", "2014-06-16"),
      add(DT, "2014-06-15", "1440", "minutes", "2014-06-16"),
      add(DT, "2014-06-15T10", "59", "minutes", "2014-06-15T10"),
      add(DT, "2014-06-15T10", "60", "minutes", "2014-06-15T11"),
      add(DT, "2014-06-15T10:30", "59", "seconds", "2014-06-15T10:30"),
      add(DT, "2014-06-15T10:30", "60", "seconds", "2014-06-15T10:31"),
      add(DT, "2014-06-15T10:30", "60000", "milliseconds", "2014-06-15T10:31"),
      add(T, "10", "59", "minutes", "10"),
      add(T, "10", "60", "minutes", "11"),
      add(T, "10:30", "59", "seconds", "10:30"),
      add(T, "10:30", "120", "seconds", "10:32"),
      sub(T, "10:30", "60", "seconds", "10:29")
    );
  }

  /** the decimal part of the quantity counts for seconds only */
  static Stream<Arguments> decimals() {
    return Stream.of(
      add(D, "2014-06-15", "1.9", "years", "2015-06-15"),
      add(D, "2014-06-15", "1.9", "months", "2014-07-15"),
      add(D, "2014-06-15", "1.9", "weeks", "2014-06-28"),
      add(D, "2014-06-15", "1.9", "days", "2014-06-16"),
      sub(D, "2014-06-15", "1.9", "days", "2014-06-14"),
      add(DT, "2014-06-15T10:30:00", "1.9", "hours", "2014-06-15T11:30:00"),
      add(DT, "2014-06-15T10:30:00", "1.9", "minutes", "2014-06-15T10:31:00"),
      // seconds: the decimals are milliseconds, and the result shows them
      add(DT, "2014-06-15T10:30:00", "1.5", "seconds", "2014-06-15T10:30:01.500"),
      add(DT, "2014-06-15T10:30:00Z", "1.5", "seconds", "2014-06-15T10:30:01.500Z"),
      add(DT, "2014-06-15T10:30:00.0", "1.5", "seconds", "2014-06-15T10:30:01.500"),
      add(DT, "2014-06-15T10:30:00.000", "1", "second", "2014-06-15T10:30:01.000"),
      add(DT, "2014-06-15T10:30:00.5", "0.5", "seconds", "2014-06-15T10:30:01.0"),
      sub(DT, "2014-06-15T10:30:00", "0.25", "seconds", "2014-06-15T10:29:59.750"),
      add(DT, "2014-06-15T10:30:00", "0.0004", "seconds", "2014-06-15T10:30:00"),
      add(DT, "2014-06-15T10:30:00", "500", "milliseconds", "2014-06-15T10:30:00.500"),
      add(DT, "2014-06-15T10:30:00", "1000", "milliseconds", "2014-06-15T10:30:01"),
      add(DT, "2014-06-15T10:30:00", "1.9", "milliseconds", "2014-06-15T10:30:00.001"),
      add(T, "10:30:00", "1.5", "seconds", "10:30:01.500"),
      add(T, "10:30:00.250", "250", "ms", "10:30:00.500")
    );
  }

  /** the calendar: the ends of months, leap years, and a Time that wraps around the day */
  static Stream<Arguments> calendar() {
    return Stream.of(
      add(D, "2024-01-31", "1", "month", "2024-02-29"),
      add(D, "2023-01-31", "1", "month", "2023-02-28"),
      add(D, "2024-02-29", "1", "year", "2025-02-28"),
      add(D, "2024-02-29", "4", "years", "2028-02-29"),
      sub(D, "2024-03-31", "1", "month", "2024-02-29"),
      add(D, "2023-12-31", "1", "day", "2024-01-01"),
      sub(D, "2024-01-01", "1", "day", "2023-12-31"),
      add(D, "2024-02-28", "1", "day", "2024-02-29"),
      add(D, "2023-02-28", "1", "day", "2023-03-01"),
      add(D, "2014-06-15", "0", "days", "2014-06-15"),
      add(D, "2014-06-15", "-1", "days", "2014-06-14"),
      sub(D, "2014-06-15", "-1", "days", "2014-06-16"),
      add(D, "2014-06-15", "1", "wk", "2014-06-22"),
      add(DT, "2014-06-15T10:30:00", "1", "h", "2014-06-15T11:30:00"),
      add(DT, "2014-06-15T10:30:00", "1", "min", "2014-06-15T10:31:00"),
      add(DT, "2014-06-15T10:30:00", "1", "s", "2014-06-15T10:30:01"),
      add(DT, "2014-06-15T10:30:00.000", "1", "ms", "2014-06-15T10:30:00.001"),
      add(T, "23:59:59", "1", "second", "00:00:00"),
      sub(T, "00:00:00", "1", "second", "23:59:59"),
      add(T, "12:00", "1440", "minutes", "12:00"),
      add(T, "12:00:00", "86400", "seconds", "12:00:00"),
      add(T, "23:59:59.999", "1", "millisecond", "00:00:00.000"),
      add(T, "10:30:00", "1", "min", "10:31:00")
    );
  }

  /** no result: outside the years 0001 to 9999, a quantity too big to work with, or a value that isn't one */
  static Stream<Arguments> noResult() {
    return Stream.of(
      add(D, "9999-12-31", "1", "day", null),
      add(D, "9999", "1", "year", null),
      sub(D, "0001-01-01", "1", "day", null),
      sub(D, "0001", "1", "year", null),
      add(D, "2014-06-15", "1E16", "days", null),
      add(D, "2014-06-15", "1E400", "days", null),
      add(D, "2014-06-15", "1E-400", "days", null),
      add(DT, "2014-06-15T10:30:00", "1E-400", "milliseconds", null),
      add(D, "2014-06-15", "100000000", "years", null),
      add(DT, "2014-06-15T10:30:00", "1E16", "seconds", null),
      add(D, "2014-13-01", "1", "day", null),
      add(D, "2014-02-30", "1", "day", null),
      add(D, "20140615", "1", "day", null),
      add(D, "not a date", "1", "day", null),
      add(D, "", "1", "day", null),
      add(D, null, "1", "day", null),
      add(D, "2014-06-15T10:30:00", "1", "day", null),
      add(DT, "2014-06-15T25:00:00", "1", "day", null),
      add(DT, "2014-06T10:00", "1", "day", null),
      add(T, "25:00", "1", "hour", null),
      add(T, "10:60", "1", "hour", null),
      add(T, "10:30:00Z", "1", "hour", null),
      add(T, "1030", "1", "hour", null)
    );
  }

  @ParameterizedTest(name = "{1} {4} {2} {3}")
  @MethodSource({"specification", "timeZones", "precision", "decimals", "calendar", "noResult"})
  void testArithmetic(Kind kind, String value, String amount, String unit, boolean subtract, String expected) {
    assertEquals(expected, FHIRPathDateArithmetic.add(kind, value, new BigDecimal(amount), unit, subtract));
  }

  /** the answer does not depend on the time zone of the system that works it out */
  @ParameterizedTest
  @ValueSource(strings = {"UTC", "Australia/Sydney", "America/New_York", "Asia/Kolkata", "Pacific/Kiritimati", "Etc/GMT+12", "Europe/London"})
  void testSystemTimeZoneDoesNotMatter(String zone) {
    TimeZone original = TimeZone.getDefault();
    try {
      TimeZone.setDefault(TimeZone.getTimeZone(zone));
      assertEquals("2018-01-01T11:00:00", FHIRPathDateArithmetic.add(DT, "2018-01-01T10:00:00", BigDecimal.ONE, "hour", false));
      assertEquals("2018-01-01T11:00:00Z", FHIRPathDateArithmetic.add(DT, "2018-01-01T10:00:00Z", BigDecimal.ONE, "hour", false));
      assertEquals("2018-01-01T11:00:00+10:00", FHIRPathDateArithmetic.add(DT, "2018-01-01T10:00:00+10:00", BigDecimal.ONE, "hour", false));
      assertEquals("2018-03-11T03:30:00-05:00", FHIRPathDateArithmetic.add(DT, "2018-03-11T01:30:00-05:00", new BigDecimal(2), "hours", false));
      assertEquals("2018-03-25T02:30:00", FHIRPathDateArithmetic.add(DT, "2018-03-25T01:30:00", BigDecimal.ONE, "hour", false));
      assertEquals("2018-10-07T02:30:00", FHIRPathDateArithmetic.add(DT, "2018-10-07T01:30:00", BigDecimal.ONE, "hour", false));
      assertEquals("2018-01-02", FHIRPathDateArithmetic.add(D, "2018-01-01", BigDecimal.ONE, "day", false));
      assertEquals("2017-12-31", FHIRPathDateArithmetic.add(D, "2018-01-01", BigDecimal.ONE, "day", true));
      assertEquals("00:30", FHIRPathDateArithmetic.add(T, "23:30", BigDecimal.ONE, "hour", false));
    } finally {
      TimeZone.setDefault(original);
    }
  }

  /** a Date takes years, months, weeks and days; a Time takes hours, minutes, seconds and milliseconds */
  static Stream<Arguments> notAllowed() {
    return Stream.of(
      Arguments.of(D, "2014-06-15", "hours"),
      Arguments.of(D, "2014-06-15", "hour"),
      Arguments.of(D, "2014-06-15", "h"),
      Arguments.of(D, "2014-06-15", "minutes"),
      Arguments.of(D, "2014-06-15", "min"),
      Arguments.of(D, "2014-06-15", "seconds"),
      Arguments.of(D, "2014-06-15", "s"),
      Arguments.of(D, "2014-06-15", "milliseconds"),
      Arguments.of(D, "2014-06-15", "ms"),
      Arguments.of(D, "2014", "hours"),
      Arguments.of(T, "10:30", "years"),
      Arguments.of(T, "10:30", "year"),
      Arguments.of(T, "10:30", "months"),
      Arguments.of(T, "10:30", "weeks"),
      Arguments.of(T, "10:30", "wk"),
      Arguments.of(T, "10:30", "days"),
      Arguments.of(T, "10:30", "d")
    );
  }

  @ParameterizedTest(name = "{1} + 1 {2}")
  @MethodSource("notAllowed")
  void testUnitNotAllowed(Kind kind, String value, String unit) {
    FHIRPathDateArithmetic.UnitNotAllowedException e = assertThrows(FHIRPathDateArithmetic.UnitNotAllowedException.class,
      () -> FHIRPathDateArithmetic.add(kind, value, BigDecimal.ONE, unit, false));
    assertEquals(unit, e.getUnit());
    assertEquals(kind, e.getKind());
    assertThrows(FHIRPathDateArithmetic.UnitNotAllowedException.class, () -> FHIRPathDateArithmetic.add(kind, value, BigDecimal.ONE, unit, true));
  }

  @Test
  void testDefiniteDurations() {
    for (Kind kind : Kind.values()) {
      for (String unit : new String[] {"a", "mo"}) {
        FHIRPathDateArithmetic.DefiniteDurationException e = assertThrows(FHIRPathDateArithmetic.DefiniteDurationException.class,
          () -> FHIRPathDateArithmetic.add(kind, "2014-06-15", BigDecimal.ONE, unit, false));
        assertEquals(unit, e.getUnit());
      }
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"mg", "1", "", "Years", "DAYS", "sec", "y", "month ", "{tablets}", "kg/m2"})
  void testNotAUnitOfTime(String unit) {
    assertThrows(FHIRPathDateArithmetic.UnknownUnitException.class, () -> FHIRPathDateArithmetic.add(DT, "2014-06-15T10:30:00", BigDecimal.ONE, unit, false));
    assertThrows(FHIRPathDateArithmetic.UnknownUnitException.class, () -> FHIRPathDateArithmetic.add(DT, "2014-06-15T10:30:00", BigDecimal.ONE, null, false));
  }

  /** a DateTime takes every unit, at every precision it can have */
  @Test
  void testDateTimeTakesEveryUnit() {
    String[] units = {"year", "years", "month", "months", "week", "weeks", "wk", "day", "days", "d", "hour", "hours", "h",
      "minute", "minutes", "min", "second", "seconds", "s", "millisecond", "milliseconds", "ms"};
    String[] values = {"2014", "2014-06", "2014-06-15", "2014-06-15T10", "2014-06-15T10:30", "2014-06-15T10:30:15", "2014-06-15T10:30:15.250",
      "2014-06-15T10:30:15+10:00", "2014-06-15T10:30:15.250Z"};
    for (String value : values) {
      for (String unit : units) {
        String res = FHIRPathDateArithmetic.add(DT, value, BigDecimal.ZERO, unit, false);
        assertEquals(value, res, value+" + 0 "+unit);
      }
    }
  }

  @Test
  void testNoAmount() {
    assertNull(FHIRPathDateArithmetic.add(D, "2014-06-15", null, "days", false));
  }

  @Test
  void testLeapSecond() {
    // a leap second is counted as the last second of its minute
    assertEquals("2017-01-01T00:00:00Z", FHIRPathDateArithmetic.add(DT, "2016-12-31T23:59:60Z", BigDecimal.ONE, "second", false));
    assertEquals("00:00:59", FHIRPathDateArithmetic.add(T, "23:59:60", BigDecimal.ONE, "minute", false));
  }
}
