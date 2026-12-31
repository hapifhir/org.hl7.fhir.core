package org.hl7.fhir.validation.instance.utils;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

public class MimeTypeUtil {
  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "anchored MIME type format, safe")
  public static String checkValidMimeType(String mt) {
    //anchored MIME type format, safe
    boolean validMimeType = mt.matches("^(\\w+|\\*)/([\\w.+-]+|\\*)((;\\s*(\\w+)=\\s*(\\S+))?)$");
    if (!validMimeType) {
      return "Mime type invalid";
    }
    return null;
  }
}
