package org.hl7.fhir.utilities;

import ca.uhn.fhir.model.api.TemporalPrecisionEnum;
import org.apache.commons.lang3.time.FastDateFormat;
import org.hl7.fhir.exceptions.FHIRException;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.condition.JRE.*;

public class DateTimeUtilTests {

  private static final org.slf4j.Logger ourLog = org.slf4j.LoggerFactory.getLogger(DateTimeUtilTests.class.getName());

  private static Stream<Arguments> getToHumanDisplayParams() {
    return Stream.of(
      Arguments.of(TimeZone.getTimeZone("EST"), TemporalPrecisionEnum.YEAR, new Date("2002/02/04"), "dummyValueAsString"),
      Arguments.of(TimeZone.getTimeZone("EST"), TemporalPrecisionEnum.MONTH, new Date("2002/02/04"), "dummyValueAsString"),
      Arguments.of(TimeZone.getTimeZone("EST"), TemporalPrecisionEnum.DAY, new Date("2002/02/04"), "dummyValueAsString"),
      Arguments.of(TimeZone.getTimeZone("EST"), TemporalPrecisionEnum.MILLI, new Date("2002/02/04"), "4-Feb-2002 12:00:00 AM"),
      Arguments.of(TimeZone.getTimeZone("EST"), TemporalPrecisionEnum.SECOND, new Date("2002/02/04"), "4-Feb-2002 12:00:00 AM"),
      Arguments.of(TimeZone.getTimeZone("EST"), TemporalPrecisionEnum.MINUTE, new Date("2002/02/04"), "4-Feb-2002 12:00:00 AM"),

      Arguments.of(TimeZone.getTimeZone("UTC"), TemporalPrecisionEnum.YEAR, new Date("2002/02/04"), "dummyValueAsString"),
      Arguments.of(TimeZone.getTimeZone("UTC"), TemporalPrecisionEnum.MONTH, new Date("2002/02/04"), "dummyValueAsString"),
      Arguments.of(TimeZone.getTimeZone("UTC"), TemporalPrecisionEnum.DAY, new Date("2002/02/04"), "dummyValueAsString"),
      Arguments.of(TimeZone.getTimeZone("UTC"), TemporalPrecisionEnum.MILLI, new Date("2002/02/04"), "4-Feb-2002 12:00:00 AM"),
      Arguments.of(TimeZone.getTimeZone("UTC"), TemporalPrecisionEnum.SECOND, new Date("2002/02/04"), "4-Feb-2002 12:00:00 AM"),
      Arguments.of(TimeZone.getTimeZone("UTC"), TemporalPrecisionEnum.MINUTE, new Date("2002/02/04"), "4-Feb-2002 12:00:00 AM")

    );
  }

  @Disabled
  @ParameterizedTest
  @MethodSource("getToHumanDisplayParams")
  void testToHumanDisplay(TimeZone theTimeZone, TemporalPrecisionEnum thePrecision, Date theValue, String expected) {
    final String humanDisplay = DateTimeUtil.toHumanDisplay(theTimeZone, thePrecision, theValue, "dummyValueAsString");
    assertEquals(expected, humanDisplay);
  }

  private static Stream<Arguments> getToHumanDisplayLocalTimezoneDummyParams() {
    return Stream.of(
      Arguments.of(TemporalPrecisionEnum.YEAR, new Date("2002/02/04"), "dummyValueAsString"),
      Arguments.of(TemporalPrecisionEnum.MONTH, new Date("2002/02/04"), "dummyValueAsString"),
      Arguments.of(TemporalPrecisionEnum.DAY, new Date("2002/02/04"), "dummyValueAsString")
    );
  }

  private static Stream<Arguments> getToHumanDisplayLocalTimezoneParams_Java25() {
    return Stream.concat(
      getToHumanDisplayLocalTimezoneDummyParams(),
      Stream.of(
      Arguments.of(TemporalPrecisionEnum.MILLI, new Date("2002/02/04"), "4 Feb 2002, 00:00:00"),
      Arguments.of(TemporalPrecisionEnum.SECOND, new Date("2002/02/04"), "4 Feb 2002, 00:00:00"),
      Arguments.of(TemporalPrecisionEnum.MINUTE, new Date("2002/02/04"), "4 Feb 2002, 00:00:00")
    ));
  }

  private static Stream<Arguments> getToHumanDisplayLocalTimezoneParams_Java17_24() {
    return Stream.concat(
      getToHumanDisplayLocalTimezoneDummyParams(),
      Stream.of(
        Arguments.of(TemporalPrecisionEnum.MILLI, new Date("2002/02/04"), "04-Feb-2002 00:00:00"),
        Arguments.of(TemporalPrecisionEnum.SECOND, new Date("2002/02/04"), "04-Feb-2002 00:00:00"),
        Arguments.of(TemporalPrecisionEnum.MINUTE, new Date("2002/02/04"), "04-Feb-2002 00:00:00")
      ));
  }

  private static Locale defaultLocale;

  @BeforeAll
  public static void beforeAll() {
    defaultLocale = Locale.getDefault();
    ourLog.info("Test setup: getting current default locale");
    ourLog.info("Locale.getDefault() = {} ", defaultLocale);
    ourLog.info("Test setup: setting default locale to UK for tests");
    Locale.setDefault(Locale.UK);
    ourLog.info("Locale.getDefault() = {}", Locale.getDefault());
    ourLog.info("DateTime format = {}", FastDateFormat.getDateTimeInstance(FastDateFormat.MEDIUM, FastDateFormat.MEDIUM));
  }

  @AfterAll
  static void afterAll() {
    ourLog.info("Test teardown: setting default locale back to default");
    Locale.setDefault(defaultLocale);
    ourLog.info("Locale.getDefault() = {} ", Locale.getDefault());
    ourLog.info("DateTime format =  {}", FastDateFormat.getDateTimeInstance(FastDateFormat.MEDIUM, FastDateFormat.MEDIUM));
  }



  @ParameterizedTest
  @MethodSource("getToHumanDisplayLocalTimezoneParams_Java25")
  @EnabledForJreRange(min = JAVA_25)
  void testToHumanDisplayLocalTimezone_Java25(TemporalPrecisionEnum thePrecision, Date theValue, String expected) {
    testToHumanDisplayLocalTimezone(thePrecision,theValue,  expected);
  }

  @ParameterizedTest
  @MethodSource("getToHumanDisplayLocalTimezoneParams_Java17_24")
  @EnabledForJreRange(min = JAVA_17, max = JAVA_24)
  void testToHumanDisplayLocalTimezone_Java17_24(TemporalPrecisionEnum thePrecision, Date theValue, String expected) {
    testToHumanDisplayLocalTimezone(thePrecision,theValue,  expected);
  }

  void testToHumanDisplayLocalTimezone(TemporalPrecisionEnum thePrecision, Date theValue, String expected){
    final String humanDisplay = DateTimeUtil.toHumanDisplayLocalTimezone(thePrecision, theValue, "dummyValueAsString");
    assertEquals(expected, humanDisplay);
  }

  @Test
  @DisplayName("Date Reasoning Tests")
  void testDateRoutines() {
    assertEquals(8, DateTimeUtil.getDatePrecision("1900-01-01"));
    assertEquals(4, DateTimeUtil.getDatePrecision("1900"));
    assertEquals(6, DateTimeUtil.getDatePrecision("1900-06"));
    assertEquals(14, DateTimeUtil.getDatePrecision("1900-06-06T14:00:00"));
    assertEquals(17, DateTimeUtil.getDatePrecision("1900-06-06T14:00:00.000"));
    assertEquals(8, DateTimeUtil.getDatePrecision("1900-01-01Z"));
    assertEquals(4, DateTimeUtil.getDatePrecision("1900Z"));
    assertEquals(6, DateTimeUtil.getDatePrecision("1900-06Z"));
    assertEquals(14, DateTimeUtil.getDatePrecision("1900-06-06T14:00:00Z"));
    assertEquals(17, DateTimeUtil.getDatePrecision("1900-06-06T14:00:00.000Z"));
    assertEquals(8, DateTimeUtil.getDatePrecision("1900-01-01+10:00"));
    assertEquals(4, DateTimeUtil.getDatePrecision("1900+10:00"));
    assertEquals(6, DateTimeUtil.getDatePrecision("1900-06+10:00"));
    assertEquals(14, DateTimeUtil.getDatePrecision("1900-06-06T14:00:00+10:00"));
    assertEquals(17, DateTimeUtil.getDatePrecision("1900-06-06T14:00:00.000-10:00"));
  }

  /** the boundary at a precision ends at its last digit (it used to keep the separator after it: 10:30:59.) */
  @ParameterizedTest
  @MethodSource("boundaries")
  void boundaryAtPrecision(String which, String value, int precision, String expected) {
    String result;
    switch (which) {
      case "lowDate": result = DateTimeUtil.lowBoundaryForDate(value, precision); break;
      case "highDate": result = DateTimeUtil.highBoundaryForDate(value, precision); break;
      case "lowTime": result = DateTimeUtil.lowBoundaryForTime(value, precision); break;
      default: result = DateTimeUtil.highBoundaryForTime(value, precision); break;
    }
    assertEquals(expected, result);
  }

  /** 7 and 10 used to be taken as the length of yyyy-MM and yyyy-MM-dd. 7 is not a count of digits that a date can have */
  @Test
  void aPrecisionThatIsNotADigitCountIsAnError() {
    for (int precision : new int[] {0, 5, 7, 9, 11, 13, 15, 16, 18}) {
      assertThrows(FHIRException.class, () -> DateTimeUtil.lowBoundaryForDate("2014-03-15", precision), "low " + precision);
      assertThrows(FHIRException.class, () -> DateTimeUtil.highBoundaryForDate("2014-03-15", precision), "high " + precision);
    }
  }

  private static Stream<Arguments> boundaries() {
    return Stream.of(
      Arguments.of("lowDate", "2014-01-01T08:05:00Z", 14, "2014-01-01T08:05:00Z"),
      Arguments.of("highDate", "2014-01-01T08:05-05:00", 14, "2014-01-01T08:05:59-05:00"),
      Arguments.of("lowDate", "2014", 17, "2014-01-01T00:00:00.000+14:00"),
      // the precision is the number of digits: 8 is the day, 10 the hour, 12 the minute
      Arguments.of("highDate", "2016-02", 8, "2016-02-29"),
      Arguments.of("highDate", "2016-02", 10, "2016-02-29T23-12:00"),
      Arguments.of("highDate", "2016-02", 12, "2016-02-29T23:59-12:00"),
      Arguments.of("lowDate", "2016-02", 10, "2016-02-01T00+14:00"),
      Arguments.of("lowDate", "2016-02", 12, "2016-02-01T00:00+14:00"),
      Arguments.of("lowDate", "2014-03-15T10:30+02:00", 10, "2014-03-15T10+02:00"),
      Arguments.of("highDate", "2014-03-15T10:30+02:00", 12, "2014-03-15T10:30+02:00"),
      Arguments.of("lowDate", "2014-03-15T10", 14, "2014-03-15T10:00:00+14:00"),
      Arguments.of("highDate", "2014-03-15T10", 17, "2014-03-15T10:59:59.999-12:00"),
      Arguments.of("lowDate", "2014-03-15T10:30", 6, "2014-03"),
      Arguments.of("lowDate", "2014-03-15T10:30", 4, "2014"),
      Arguments.of("lowTime", "10", 2, "10"),
      Arguments.of("lowTime", "10", 4, "10:00"),
      Arguments.of("highTime", "10:30", 6, "10:30:59"),
      Arguments.of("highTime", "10:30:00", 9, "10:30:00.999"));
  }
}
