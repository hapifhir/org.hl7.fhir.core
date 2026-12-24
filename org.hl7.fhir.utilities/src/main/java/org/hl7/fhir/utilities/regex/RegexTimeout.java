package org.hl7.fhir.utilities.regex;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * <p>This utility class executes common regular expression methods and times out if processing takes longer than expected.</p>
 * <p>500ms is the default timeout.</p>
 * <p>The timeout is enforced on the calling thread: the input is wrapped in a {@link DeadlineCharSequence}
 * that throws once a deadline has passed. Because the regex engine reads the input character-by-character
 * (via {@link CharSequence#charAt(int)}) as it matches - including while backtracking - a runaway (ReDoS)
 * evaluation is aborted promptly without spawning a worker thread. The deadline is checked once every
 * {@link DeadlineCharSequence#CHECK_INTERVAL} characters rather than on every one: a runaway evaluation reads
 * millions of characters so it is still stopped promptly, while an ordinary match over a large value no longer
 * pays for a {@link System#nanoTime()} call per character, which can cost more than the match itself.</p>
 *
 * <p>Compiled patterns are cached, since the callers pass the regex as a string and the same handful of
 * expressions - the ones the specifications put on the primitive types - are evaluated over and over.
 * {@link Pattern} is immutable and thread safe; a matcher is still created per call. Some of those
 * expressions don't need the regex engine at all - see {@link PrimitiveRegexes}.</p>
 */
@SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "Regex sourced from regex parameter; user-supplied at runtime, with timeout enforcement")
public final class RegexTimeout {

  private RegexTimeout() {
    throw new UnsupportedOperationException("This utility class should not be instantiated");
  }

  static final long DEFAULT_TIMEOUT = 500;

  /**
   * The regexes come from the specifications and from profiles, so there is no reason for this to grow
   * without limit, but a cap means a caller that generates expressions can't turn it into a leak
   */
  private static final int MAX_CACHED_PATTERNS = 1000;

  private static final Map<String, Pattern> PATTERNS = new ConcurrentHashMap<>();

  private static Pattern patternFor(String regex) {
    Pattern res = PATTERNS.get(regex);
    if (res == null) {
      res = Pattern.compile(regex);
      if (PATTERNS.size() < MAX_CACHED_PATTERNS) {
        PATTERNS.put(regex, res);
      }
    }
    return res;
  }

  /**
   * Whether a regex is one the regex engine accepts, without evaluating it against anything.
   *
   * @param regex the regular expression
   * @return null if the regex is valid, or else what is wrong with it (the regex engine's description, and where)
   */
  public static String syntaxError(String regex) {
    try {
      patternFor(regex);
      return null;
    } catch (PatternSyntaxException e) {
      return e.getIndex() >= 0 ? e.getDescription() + " near index " + e.getIndex() : e.getDescription();
    }
  }

  private static <T> T runWithDeadline(Function<CharSequence, T> regexOp, CharSequence input, long timeoutMillis) throws TimeoutException {
    long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
    try {
      return regexOp.apply(new DeadlineCharSequence(input, deadlineNanos));
    } catch (RegexTimeoutException e) {
      throw new TimeoutException("Regex evaluation timed out after " + timeoutMillis + "ms");
    }
  }

  /**
   * Wrapper around {@link String#matches(String)} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the regular expression to which the charSequence is to be matched
   * @return true if, and only if, the charSequence matches the given regular expression
   * @throws TimeoutException if processing runs longer than the default timeout in milliseconds
   */
  public static boolean matches(CharSequence charSequence, String regex) throws TimeoutException {
    return matches(charSequence, regex, DEFAULT_TIMEOUT);
  }

  /**
   * Wrapper around {@link String#matches(String)} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the regular expression to which the charSequence is to be matched
   * @param timeoutMillis the timeout in milliseconds
   * @return true if, and only if, the charSequence matches the given regular expression
   * @throws TimeoutException if processing runs longer than timeoutMillis milliseconds
   */
  public static boolean matches(CharSequence charSequence, String regex, long timeoutMillis) throws TimeoutException {
    Boolean known = PrimitiveRegexes.matchesRegex(regex, charSequence);
    if (known != null) {
      // a hand written equivalent: a single linear pass, so there is nothing for the deadline to protect against
      return known;
    }
    return runWithDeadline(seq -> patternFor(regex).matcher(seq).matches(), charSequence, timeoutMillis);
  }

  /**
   * Wrapper around {@link java.util.regex.Matcher#find()} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the regular expression to search for within the charSequence
   * @return true if a subsequence of the input sequence matches the pattern
   * @throws TimeoutException if processing runs longer than the default timeout in milliseconds
   */
  public static boolean find(CharSequence charSequence, String regex) throws TimeoutException {
    return find(charSequence, regex, DEFAULT_TIMEOUT);
  }

  /**
   * Wrapper around {@link java.util.regex.Matcher#find()} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the regular expression to search for within the charSequence
   * @param timeoutMillis the timeout in milliseconds
   * @return true if a subsequence of the input sequence matches the pattern
   * @throws TimeoutException if processing runs longer than timeoutMillis milliseconds
   */
  public static boolean find(CharSequence charSequence, String regex, long timeoutMillis) throws TimeoutException {
    return runWithDeadline(seq -> patternFor(regex).matcher(seq).find(), charSequence, timeoutMillis);
  }

  /**
   * Wrapper around {@link String#replaceAll(String, String)} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the regular expression to which the charSequence is to be matched
   * @param replacement the string to be substituted for each match
   * @return the resulting string
   * @throws TimeoutException if processing runs longer than the default timeout in milliseconds
   */
  public static String replaceAll(CharSequence charSequence, String regex, String replacement) throws TimeoutException {
    return replaceAll(charSequence, regex, replacement, DEFAULT_TIMEOUT);
  }

  /**
   * Wrapper around {@link String#replaceAll(String, String)} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the regular expression to which the charSequence is to be matched
   * @param replacement the string to be substituted for each match
   * @param timeoutMillis the timeout in milliseconds
   * @return the resulting string
   * @throws TimeoutException if processing runs longer than timeoutMillis milliseconds
   */
  public static String replaceAll(CharSequence charSequence, String regex, String replacement, long timeoutMillis) throws TimeoutException {
    return runWithDeadline(seq -> patternFor(regex).matcher(seq).replaceAll(replacement), charSequence, timeoutMillis);
  }

  /**
   * As {@link #replaceAll(CharSequence, String, String)}, but gives up, returning null, as soon as the result is
   * longer than maxLength characters: a replacement can make a string many times longer (a pattern that matches
   * the empty string matches between every character), and this finds out before it's all been made
   * @param maxLength the most characters the result can have (0 or less: no limit)
   * @return the resulting string, or null if it would be longer than maxLength
   * @throws TimeoutException if processing runs longer than the default timeout in milliseconds
   */
  public static String replaceAllWithLimit(CharSequence charSequence, String regex, String replacement, int maxLength) throws TimeoutException {
    return runWithDeadline(seq -> {
      java.util.regex.Matcher m = patternFor(regex).matcher(seq);
      StringBuffer b = new StringBuffer();
      while (m.find()) {
        m.appendReplacement(b, replacement);
        if (maxLength > 0 && b.length() > maxLength) {
          return null;
        }
      }
      m.appendTail(b);
      return maxLength > 0 && b.length() > maxLength ? null : b.toString();
    }, charSequence, DEFAULT_TIMEOUT);
  }

  /**
   * Wrapper around {@link String#replaceFirst(String, String)} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the regular expression to which the charSequence is to be matched
   * @param replacement the string to be substituted for the first match
   * @return the resulting string
   * @throws TimeoutException if processing runs longer than the default timeout in milliseconds
   */
  public static String replaceFirst(CharSequence charSequence, String regex, String replacement) throws TimeoutException {
    return replaceFirst(charSequence, regex, replacement, DEFAULT_TIMEOUT);
  }

  /**
   * Wrapper around {@link String#replaceFirst(String, String)} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the regular expression to which the charSequence is to be matched
   * @param replacement the string to be substituted for the first match
   * @param timeoutMillis the timeout in milliseconds
   * @return the resulting string
   * @throws TimeoutException if processing runs longer than timeoutMillis milliseconds
   */
  public static String replaceFirst(CharSequence charSequence, String regex, String replacement, long timeoutMillis) throws TimeoutException {
    return runWithDeadline(seq -> patternFor(regex).matcher(seq).replaceFirst(replacement), charSequence, timeoutMillis);
  }

  /**
   * Wrapper around {@link String#split(String)} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the delimiting regular expression
   * @return the array of strings computed by splitting the charSequence around matches of the given regular expression
   * @throws TimeoutException if processing runs longer than the default timeout in milliseconds
   */
  public static String[] split(CharSequence charSequence, String regex) throws TimeoutException {
    return split(charSequence, regex, DEFAULT_TIMEOUT);
  }

  /**
   * Wrapper around {@link String#split(String)} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the delimiting regular expression
   * @param timeoutMillis the timeout in milliseconds
   * @return the array of strings computed by splitting the charSequence around matches of the given regular expression
   * @throws TimeoutException if processing runs longer than timeoutMillis milliseconds
   */
  public static String[] split(CharSequence charSequence, String regex, long timeoutMillis) throws TimeoutException {
    return runWithDeadline(seq -> patternFor(regex).split(seq), charSequence, timeoutMillis);
  }

  /**
   * Wrapper around {@link String#split(String, int)} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the delimiting regular expression
   * @param limit the result threshold
   * @return the array of strings computed by splitting the charSequence around matches of the given regular expression
   * @throws TimeoutException if processing runs longer than the default timeout in milliseconds
   */
  public static String[] split(CharSequence charSequence, String regex, int limit) throws TimeoutException {
    return split(charSequence, regex, limit, DEFAULT_TIMEOUT);
  }

  /**
   * Wrapper around {@link String#split(String, int)} which will throw an exception if processing runs longer than expected.
   * @param charSequence the charSequence
   * @param regex the delimiting regular expression
   * @param limit the result threshold
   * @param timeoutMillis the timeout in milliseconds
   * @return the array of strings computed by splitting the charSequence around matches of the given regular expression
   * @throws TimeoutException if processing runs longer than timeoutMillis milliseconds
   */
  public static String[] split(CharSequence charSequence, String regex, int limit, long timeoutMillis) throws TimeoutException {
    return runWithDeadline(seq -> patternFor(regex).split(seq, limit), charSequence, timeoutMillis);
  }

  /**
   * Thrown by {@link DeadlineCharSequence} when the evaluation deadline is exceeded. It propagates out of the
   * regex engine and is translated into a {@link TimeoutException} by {@link #runWithDeadline}. The stack trace
   * is suppressed as it carries no useful information.
   */
  private static final class RegexTimeoutException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    RegexTimeoutException() {
      super(null, null, false, false);
    }
  }

  /**
   * <p>
   * CharSequence that aborts once a deadline has passed -- as might be necessary to recover from a loose regex
   * on unexpected challenging input. The regex engine reads the input via {@link #charAt(int)} as it matches
   * (including while backtracking), so checking the deadline there aborts a runaway evaluation on the calling
   * thread, with no separate worker thread required.
   * </p>
   * <p>
   * Adapted from <a href="https://stackoverflow.com/a/910798">this StackOverflow answer</a> (originally
   * interrupt-based; changed here to a deadline check).
   * </p>
   */
  static final class DeadlineCharSequence implements CharSequence {
      /**
       * How many characters are read between deadline checks. Catastrophic backtracking reads orders of
       * magnitude more than this before it becomes slow, so it is still caught, and an ordinary match no
       * longer pays for a clock read per character
       */
      static final int CHECK_INTERVAL = 1024;

      private final CharSequence inner;
      private final long deadlineNanos;
      private int countdown = CHECK_INTERVAL;

      public DeadlineCharSequence(CharSequence inner, long deadlineNanos) {
          super();
          this.inner = inner;
          this.deadlineNanos = deadlineNanos;
      }

      public char charAt(int index) {
          if (--countdown <= 0) {
              countdown = CHECK_INTERVAL;
              if (System.nanoTime() > deadlineNanos) {
                  throw new RegexTimeoutException();
              }
          }
          return inner.charAt(index);
      }

      public int length() {
          return inner.length();
      }

      public CharSequence subSequence(int start, int end) {
          return new DeadlineCharSequence(inner.subSequence(start, end), deadlineNanos);
      }

      @Override
      public String toString() {
          return inner.toString();
      }
  }
}
