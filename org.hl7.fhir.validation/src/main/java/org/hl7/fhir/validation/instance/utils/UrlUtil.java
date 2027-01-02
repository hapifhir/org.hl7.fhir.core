package org.hl7.fhir.validation.instance.utils;

import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.utilities.CommaSeparatedStringBuilder;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

public class UrlUtil {
  // RFC 3986: % is followed by two hex digits, and these are the other characters a fragment can have
  private static final Pattern BAD_PERCENT_ENCODING = Pattern.compile("%(?![0-9A-Fa-f]{2})");
  private static final Pattern NOT_A_FRAGMENT_CHAR = Pattern.compile("[^A-Za-z0-9\\-._~!$&'()*+,;=:@/?%]");

  /**
   * The base64 text in the data of a data: url. The data is made of url characters, so any of them may be percent
   * encoded (RFC 2397), and a fragment that follows it is not part of it
   */
  private static String readBase64Data(String data) {
    int hash = data.indexOf('#');
    if (BAD_PERCENT_ENCODING.matcher(data).find() || (hash >= 0 && NOT_A_FRAGMENT_CHAR.matcher(data.substring(hash + 1)).find())) {
      return data; // not a valid url: the % or the # stays, and neither is a base64 character
    }
    if (hash >= 0) {
      data = data.substring(0, hash);
    }
    // URLDecoder is for form data, where + is a space; here it is a base64 character
    return data.indexOf('%') < 0 ? data : URLDecoder.decode(data.replace("+", "%2B"), StandardCharsets.UTF_8);
  }

  public static String checkValidUrl(String value, IWorkerContext context) {
    if (value == null) {
      return null;
    }
    if (Utilities.noString(value)) {
      return context.formatMessage(I18nConstants.XHTML_URL_EMPTY);
    }

    if (value.startsWith("data:")) {
      // the first comma ends the media type. What follows is the data: in base64 it has no comma, but otherwise it
      // can have them (an SVG image written out, for instance)
      String rest = value.substring(5);
      int comma = rest.indexOf(',');
      // (most urls have neither, and the data can be very large)
      if (comma >= 0 && rest.substring(0, comma).endsWith(";base64") && (rest.indexOf('%', comma) >= 0 || rest.indexOf('#', comma) >= 0)) {
        rest = rest.substring(0, comma + 1) + readBase64Data(rest.substring(comma + 1));
      }
      String[] p = comma < 0 || comma == rest.length() - 1 ? new String[] { rest } : new String[] { rest.substring(0, comma), rest.substring(comma + 1) };
      if (p.length < 2) {
        return context.formatMessage(I18nConstants.XHTML_URL_DATA_NO_DATA, value);        
      } else if (p[0].endsWith(";base64") && p[1].contains(",")) {
        return context.formatMessage(I18nConstants.XHTML_URL_DATA_DATA_INVALID_COMMA, value);                
      } else if (p[0].endsWith(";base64") && !Base64Util.isValidBase64(p[1])) {
        return context.formatMessage(I18nConstants.XHTML_URL_DATA_DATA_INVALID, value);                        
      } else {
        if (p[0].startsWith(" ")) {
          p[0] = Utilities.trimWS(p[0]); 
        }
        String mimetype = (p[0].endsWith(";base64")) ? p[0].substring(0, p[0].lastIndexOf(";")) : p[0];
        if (!mimetype.trim().isEmpty()) {
          String mMsg = MimeTypeUtil.checkValidMimeType(mimetype);
          if (mMsg != null) {
            return context.formatMessage(I18nConstants.XHTML_URL_DATA_MIMETYPE, value, mMsg);                  
          }
        }
      }
      return null;
    } else {
      Set<Character> invalidChars = new HashSet<>();
      int c = 0;
      for (char ch : value.toCharArray()) {
        if (!Utilities.isValidUrlChar(ch)) { // the same list escapeUrlChars uses
          c++;
          invalidChars.add(ch);
        }
      }
      if (invalidChars.isEmpty()) {
        return null;
      } else {
        Set<String> ss = new HashSet<>();
        for (Character ch : invalidChars) {
          ss.add("'"+ch.toString()+"'");
        }
        return context.formatMessagePlural(c, I18nConstants.XHTML_URL_INVALID_CHARS, CommaSeparatedStringBuilder.join(",", Utilities.sorted(ss)));
      }
    }
  }
}
