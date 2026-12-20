package org.hl7.fhir.utilities.fhirpath;

/**
 * Checks on the string forms of FHIRPath dates, written out by hand rather than as regular
 * expressions. Used by the FHIRPath engines of every FHIR version for toDate() and convertsToDate()
 */
public class FHIRPathDates {

  private FHIRPathDates() {
    // static methods only
  }

  /**
   * True if s is a FHIRPath date: YYYY, YYYY-MM or YYYY-MM-DD, and a real one on the calendar (no
   * 2015-02-30). The year is 0001 to 9999. There is no time or timezone part: a string with a time
   * is a dateTime, not a date
   */
  public static boolean isDate(String s) {
    if (s == null) {
      return false;
    }
    int len = s.length();
    if (len != 4 && len != 7 && len != 10) {
      return false;
    }
    int year = digits(s, 0, 4);
    if (year < 1) {
      return false;
    }
    if (len == 4) {
      return true;
    }
    if (s.charAt(4) != '-') {
      return false;
    }
    int month = digits(s, 5, 7);
    if (month < 1 || month > 12) {
      return false;
    }
    if (len == 7) {
      return true;
    }
    if (s.charAt(7) != '-') {
      return false;
    }
    int day = digits(s, 8, 10);
    return day >= 1 && day <= daysInMonth(year, month);
  }

  /**
   * The date part of a dateTime or instant (everything before the 'T'), as it is written: the
   * timezone is not applied, so 2024-01-15T23:30:00-05:00 gives 2024-01-15. Null if the result is
   * not a date
   */
  public static String datePart(String dateTime) {
    if (dateTime == null) {
      return null;
    }
    int t = dateTime.indexOf('T');
    String s = t < 0 ? dateTime : dateTime.substring(0, t);
    return isDate(s) ? s : null;
  }

  public static int daysInMonth(int year, int month) {
    switch (month) {
    case 2:
      return isLeapYear(year) ? 29 : 28;
    case 4:
    case 6:
    case 9:
    case 11:
      return 30;
    default:
      return 31;
    }
  }

  public static boolean isLeapYear(int year) {
    return (year % 4 == 0 && year % 100 != 0) || year % 400 == 0;
  }

  /** the value of the ASCII digits in s from start to end, or -1 if any of them is not an ASCII digit */
  private static int digits(String s, int start, int end) {
    int v = 0;
    for (int i = start; i < end; i++) {
      char c = s.charAt(i);
      if (c < '0' || c > '9') {
        return -1;
      }
      v = v * 10 + (c - '0');
    }
    return v;
  }
}
