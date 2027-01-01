package org.hl7.fhir.utilities.fhirpath;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDateTime;

/**
 * Adding a time-valued quantity to a FHIRPath Date, DateTime or Time, and subtracting one from it
 * (https://hl7.org/fhirpath/#datetime-arithmetic). Used by the FHIRPath engines of every FHIR version.
 * <p>
 * The arithmetic is done on the text of the value, and never through the time zone of this system:
 * the result has the time zone offset that the value has (or none, if it has none), and the same
 * precision. So the answer is the same wherever it is calculated.
 * <ul>
 * <li>a Date takes years, months, weeks and days; a Time takes hours, minutes, seconds and
 * milliseconds; a DateTime takes all of them. Any other unit for the type is an error</li>
 * <li>years and months are calendar durations only: the UCUM units 'a' and 'mo' are an error</li>
 * <li>the decimal part of the quantity counts for seconds only (and gives milliseconds); for any
 * other unit it is ignored</li>
 * <li>a quantity that is more precise than the value is converted to the precision of the value
 * first, and what is left over is dropped: 2014 + 23 months is 2015, and 2026-02 + 4 weeks is
 * 2026-02 (a year is 12 months or 365 days, a month is 30 days)</li>
 * <li>a day of the month that the resulting month does not have is its last day</li>
 * <li>a Time wraps around the day</li>
 * <li>a result outside the years 0001 to 9999, or a quantity too big to work with, is no result</li>
 * </ul>
 */
public class FHIRPathDateArithmetic {

  public enum Kind { DATE, DATETIME, TIME }

  /** the UCUM year ('a') or month ('mo'): a definite duration, which can't be added to a date */
  public static class DefiniteDurationException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String unit;
    public DefiniteDurationException(String unit) {
      super("The definite duration '"+unit+"' can't be used in date arithmetic");
      this.unit = unit;
    }
    public String getUnit() {
      return unit;
    }
  }

  /** a unit that isn't a unit of time */
  public static class UnknownUnitException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String unit;
    public UnknownUnitException(String unit) {
      super("The unit '"+unit+"' is not a unit of time");
      this.unit = unit;
    }
    public String getUnit() {
      return unit;
    }
  }

  /** a unit of time that the type doesn't take: hours for a Date, days for a Time */
  public static class UnitNotAllowedException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String unit;
    private final Kind kind;
    public UnitNotAllowedException(String unit, Kind kind) {
      super("The unit '"+unit+"' can't be used with a "+kind);
      this.unit = unit;
      this.kind = kind;
    }
    public String getUnit() {
      return unit;
    }
    public Kind getKind() {
      return kind;
    }
  }

  // the precisions of a value, and the units of a quantity, from the least precise
  private static final int YEAR = 0;
  private static final int MONTH = 1;
  private static final int DAY = 2;
  private static final int HOUR = 3;
  private static final int MINUTE = 4;
  private static final int SECOND = 5;

  // more than any date or time can be moved by, in any unit (9999 years is about 3.2E14 milliseconds)
  private static final BigDecimal MAX = new BigDecimal("1E15");
  private static final MathContext MC = new MathContext(40, RoundingMode.DOWN);

  private FHIRPathDateArithmetic() {
  }

  private static final int MAX_DIGITS = 50;

  /**
   * @param kind what the value is
   * @param value the value, as it is written: 2014, 2014-03-01, 2014-03-01T10:30:00.000+10:00, 10:30 (a
   *   Time may have T in front)
   * @param amount the value of the quantity
   * @param unit the unit of the quantity: a calendar duration (year, years, ...) or a UCUM code (wk, d, h,
   *   min, s, ms)
   * @param subtract whether to subtract the quantity
   * @return the result, written as the value is - with the same precision, and the same time zone offset
   *   if it has one - or null if there is no result
   */
  public static String add(Kind kind, String value, BigDecimal amount, String unit, boolean subtract) {
    int unitLevel = unitLevel(unit);
    if (kind == Kind.DATE && unitLevel > DAY || kind == Kind.TIME && unitLevel < HOUR) {
      throw new UnitNotAllowedException(unit, kind);
    }
    if (value == null || amount == null || amount.abs().compareTo(MAX) > 0) {
      return null;
    }
    if (amount.scale() > MAX_DIGITS || amount.precision() > MAX_DIGITS) {
      // an amount with more digits than any date or time has use for (1E-400, say): working with it as it is
      // would write all those digits out, so there's no result for it, as for one that is too big
      return null;
    }
    Parsed v = parse(kind, value);
    if (v == null) {
      return null;
    }
    BigDecimal q = subtract ? amount.negate() : amount;
    if (isWeek(unit)) {
      q = q.multiply(BigDecimal.valueOf(7));
    } else if (isMillisecond(unit)) {
      q = q.setScale(0, RoundingMode.DOWN).divide(BigDecimal.valueOf(1000), MC);
    }
    // a quantity that is more precise than the value: in the precision of the value
    int level = unitLevel;
    while (level > v.precision) {
      if (level == SECOND || level == MINUTE) {
        q = q.divide(BigDecimal.valueOf(60), MC);
        level--;
      } else if (level == HOUR) {
        q = q.divide(BigDecimal.valueOf(24), MC);
        level--;
      } else if (level == DAY && v.precision == YEAR) {
        q = q.divide(BigDecimal.valueOf(365), MC);
        level = YEAR;
      } else if (level == DAY) {
        q = q.divide(BigDecimal.valueOf(30), MC);
        level--;
      } else {
        q = q.divide(BigDecimal.valueOf(12), MC);
        level--;
      }
    }
    long whole;
    long nanos = 0;
    try {
      whole = q.setScale(0, RoundingMode.DOWN).longValueExact();
      if (level == SECOND) {
        // the decimal part counts for seconds, to the millisecond
        nanos = q.subtract(new BigDecimal(whole)).movePointRight(3).setScale(0, RoundingMode.DOWN).longValueExact() * 1000000L;
      }
    } catch (ArithmeticException e) {
      return null;
    }
    LocalDateTime t;
    try {
      switch (level) {
      case YEAR: t = v.time.plusYears(whole); break;
      case MONTH: t = v.time.plusMonths(whole); break;
      case DAY: t = v.time.plusDays(whole); break;
      case HOUR: t = v.time.plusHours(whole); break;
      case MINUTE: t = v.time.plusMinutes(whole); break;
      default: t = v.time.plusSeconds(whole).plusNanos(nanos); break;
      }
    } catch (DateTimeException | ArithmeticException e) {
      return null;
    }
    if (kind != Kind.TIME && (t.getYear() < 1 || t.getYear() > 9999)) {
      return null;
    }
    return v.write(kind, t);
  }

  private static boolean isWeek(String unit) {
    return "week".equals(unit) || "weeks".equals(unit) || "wk".equals(unit);
  }

  private static boolean isMillisecond(String unit) {
    return "millisecond".equals(unit) || "milliseconds".equals(unit) || "ms".equals(unit);
  }

  private static int unitLevel(String unit) {
    if (unit == null) {
      throw new UnknownUnitException(unit);
    }
    switch (unit) {
    case "year": case "years": return YEAR;
    case "month": case "months": return MONTH;
    case "week": case "weeks": case "wk": return DAY;
    case "day": case "days": case "d": return DAY;
    case "hour": case "hours": case "h": return HOUR;
    case "minute": case "minutes": case "min": return MINUTE;
    case "second": case "seconds": case "s": return SECOND;
    case "millisecond": case "milliseconds": case "ms": return SECOND;
    case "a": case "mo": throw new DefiniteDurationException(unit);
    default: throw new UnknownUnitException(unit);
    }
  }

  /** a value, taken apart: the date and time it is, how precise it is, and how it was written */
  private static class Parsed {
    private LocalDateTime time;
    private int precision;
    private int fractionDigits; // of the seconds: 0 if there is no decimal point
    private String offset = ""; // Z, +hh:mm or -hh:mm, as written

    private String write(Kind kind, LocalDateTime t) {
      StringBuilder b = new StringBuilder();
      if (kind != Kind.TIME) {
        b.append(pad(t.getYear(), 4));
        if (precision >= MONTH) {
          b.append('-').append(pad(t.getMonthValue(), 2));
        }
        if (precision >= DAY) {
          b.append('-').append(pad(t.getDayOfMonth(), 2));
        }
        if (precision >= HOUR) {
          b.append('T');
        }
      }
      if (precision >= HOUR) {
        b.append(pad(t.getHour(), 2));
      }
      if (precision >= MINUTE) {
        b.append(':').append(pad(t.getMinute(), 2));
      }
      if (precision >= SECOND) {
        b.append(':').append(pad(t.getSecond(), 2));
        // as many decimals as the value had, and at least milliseconds if the result has any
        int digits = t.getNano() != 0 ? Math.max(fractionDigits, 3) : fractionDigits;
        if (digits > 0) {
          b.append('.').append(pad(t.getNano(), 9), 0, Math.min(digits, 9));
        }
      }
      b.append(offset);
      return b.toString();
    }
  }

  private static String pad(int value, int length) {
    String s = Integer.toString(value);
    StringBuilder b = new StringBuilder();
    for (int i = s.length(); i < length; i++) {
      b.append('0');
    }
    return b.append(s).toString();
  }

  private static Parsed parse(Kind kind, String value) {
    Parsed p = new Parsed();
    String date = null;
    String time = null;
    if (kind == Kind.TIME) {
      time = value.startsWith("T") ? value.substring(1) : value;
    } else {
      int t = value.indexOf('T');
      date = t < 0 ? value : value.substring(0, t);
      time = t < 0 ? null : value.substring(t + 1);
    }
    int year = 2000;
    int month = 1;
    int day = 1;
    if (date != null) {
      // yyyy, yyyy-MM or yyyy-MM-dd
      if (date.length() != 4 && date.length() != 7 && date.length() != 10) {
        return null;
      }
      year = number(date, 0, 4);
      p.precision = YEAR;
      if (date.length() >= 7) {
        if (date.charAt(4) != '-') {
          return null;
        }
        month = number(date, 5, 7);
        p.precision = MONTH;
      }
      if (date.length() == 10) {
        if (date.charAt(7) != '-') {
          return null;
        }
        day = number(date, 8, 10);
        p.precision = DAY;
      }
      if (year < 1 || month < 1 || month > 12 || day < 1 || day > FHIRPathDates.daysInMonth(year, month)) {
        return null;
      }
    }
    int hour = 0;
    int minute = 0;
    int second = 0;
    int nano = 0;
    if (time != null) {
      if (kind == Kind.DATE || (date != null && p.precision != DAY)) {
        return null;
      }
      // the time zone offset, if there is one
      int z = time.indexOf('Z');
      if (z < 0) {
        z = time.indexOf('+');
      }
      if (z < 0) {
        z = time.indexOf('-');
      }
      if (z >= 0) {
        if (kind == Kind.TIME) {
          return null;
        }
        p.offset = time.substring(z);
        time = time.substring(0, z);
      }
      // hh, hh:mm, hh:mm:ss or hh:mm:ss.fff
      if (time.length() < 2) {
        return null;
      }
      hour = number(time, 0, 2);
      p.precision = HOUR;
      if (time.length() > 2) {
        if (time.length() < 5 || time.charAt(2) != ':') {
          return null;
        }
        minute = number(time, 3, 5);
        p.precision = MINUTE;
      }
      if (time.length() > 5) {
        if (time.length() < 8 || time.charAt(5) != ':') {
          return null;
        }
        second = number(time, 6, 8);
        p.precision = SECOND;
      }
      if (time.length() > 8) {
        if (time.charAt(8) != '.' || time.length() == 9 || time.length() > 18) {
          return null;
        }
        p.fractionDigits = time.length() - 9;
        int f = number(time, 9, time.length());
        if (f < 0) {
          return null;
        }
        for (int i = p.fractionDigits; i < 9; i++) {
          f = f * 10;
        }
        nano = f;
      }
      if (second == 60) {
        second = 59; // a leap second: counted as the last second of the minute
      }
      if (hour < 0 || hour > 23 || minute < 0 || minute > 59 || second < 0 || second > 59) {
        return null;
      }
    } else if (kind == Kind.TIME) {
      return null;
    }
    p.time = LocalDateTime.of(year, month, day, hour, minute, second, nano);
    return p;
  }

  /** the value of the ASCII digits in s from start to end, or -1 if any of them is not an ASCII digit */
  private static int number(String s, int start, int end) {
    int res = 0;
    for (int i = start; i < end; i++) {
      char ch = s.charAt(i);
      if (ch < '0' || ch > '9') {
        return -1;
      }
      res = res * 10 + (ch - '0');
    }
    return res;
  }

}
