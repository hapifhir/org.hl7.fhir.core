package org.hl7.fhir.validation.instance.utils;

import org.apache.commons.codec.binary.Base64InputStream;
import org.hl7.fhir.utilities.Utilities;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class Base64Util {
  /** what is wrong with text that is not base64 */
  public enum Base64Problem { BAD_CHARACTER, PADDING_NOT_AT_END, TOO_MUCH_PADDING, BAD_LENGTH }

  /** the first thing that is wrong with text that is not base64: what, and for a bad character, which and where (from 1) */
  public static class Base64Issue {
    private final Base64Problem problem;
    private final char character;
    private final int position;

    Base64Issue(Base64Problem problem, char character, int position) {
      this.problem = problem;
      this.character = character;
      this.position = position;
    }

    public Base64Problem getProblem() {
      return problem;
    }

    public char getCharacter() {
      return character;
    }

    public int getPosition() {
      return position;
    }
  }

  /**
   * Whether the text is base64 (RFC 4648 section 4), leaving white space aside: only the characters of the base64
   * alphabet, in groups of four, with padding (=) only at the end, and no more than two of it.
   *
   * This doesn't decode the text, which is much easier on memory for big payloads
   */
  public static boolean isValidBase64(String theEncoded) {
    return theEncoded != null && checkBase64(theEncoded) == null;
  }

  /** null if the text is base64 (see isValidBase64), or else the first thing that is wrong with it */
  public static Base64Issue checkBase64(String theEncoded) {
    int charCount = 0;
    int padding = 0;
    for (int i = 0; i < theEncoded.length(); i++) {
      char nextChar = theEncoded.charAt(i);
      if (Utilities.isWhitespace(nextChar)) {
        continue;
      }
      if (nextChar == '=') {
        padding++;
        if (padding > 2) {
          return new Base64Issue(Base64Problem.TOO_MUCH_PADDING, nextChar, i + 1);
        }
      } else if ((nextChar >= 'A' && nextChar <= 'Z') || (nextChar >= 'a' && nextChar <= 'z') || (nextChar >= '0' && nextChar <= '9') || nextChar == '+' || nextChar == '/') {
        if (padding > 0) {
          return new Base64Issue(Base64Problem.PADDING_NOT_AT_END, nextChar, i + 1);
        }
      } else {
        return new Base64Issue(Base64Problem.BAD_CHARACTER, nextChar, i + 1);
      }
      charCount++;
    }
    return charCount % 4 == 0 ? null : new Base64Issue(Base64Problem.BAD_LENGTH, ' ', charCount);
  }

  public static boolean base64HasWhitespace(String theEncoded) {
    if (theEncoded == null) {
      return false;
    }
    for (int i = 0; i < theEncoded.length(); i++) {
      char nextChar = theEncoded.charAt(i);
      if (Utilities.isWhitespace(nextChar)) {
        return true;
      }
    }
    return false;
  }

  public static int countBase64DecodedBytes(String theEncoded) {
    Base64InputStream inputStream = new Base64InputStream(new ByteArrayInputStream(theEncoded.getBytes(StandardCharsets.UTF_8)));
    try {
      try {
        for (int counter = 0; ; counter++) {
          if (inputStream.read() == -1) {
            return counter;
          }
        }
      } finally {
          inputStream.close();
      }
    } catch (IOException e) {
      throw new IllegalStateException(e); // should not happen
    }
  }

}
