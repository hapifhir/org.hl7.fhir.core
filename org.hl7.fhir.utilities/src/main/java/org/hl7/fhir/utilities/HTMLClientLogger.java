package org.hl7.fhir.utilities;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * Records the requests a client makes as HTML: each entry has an anchor l{id}, where id is what getLastId() returns
 * (the IG publisher publishes this file as qa-tx.html, and links to the entries). Everything written is escaped,
 * and headers that carry secrets are masked.
 * <p>
 * Thread safe - see BaseClientLogger
 */
public class HTMLClientLogger extends BaseClientLogger {

  private static final int MAX_REQUEST_BODY = 1000000;

  public HTMLClientLogger(String log) throws IOException {
    super(log);
  }

  @Override
  protected String formatRequest(String id, String method, String url, List<String> headers, byte[] body) {
    StringBuilder b = new StringBuilder();
    b.append("<hr/><a name=\"l").append(id).append("\"> </a>").append(EOLN);
    b.append("<p>#").append(id).append("</p>").append(EOLN);
    b.append("<pre>").append(EOLN);
    b.append(Utilities.escapeXml(method + " " + url + " HTTP/1.1")).append(EOLN);
    if (headers != null) {
      for (String s : headers) {
        b.append(Utilities.escapeXmlText(ToolingClientLogger.presentHeader(s))).append(EOLN);
      }
    }
    if (body != null) {
      if (body.length > MAX_REQUEST_BODY) {
        body = Arrays.copyOf(body, MAX_REQUEST_BODY);
      }
      b.append(EOLN);
      b.append(Utilities.escapeXmlText(new String(body, StandardCharsets.UTF_8))).append(EOLN);
    }
    b.append("</pre>").append(EOLN);
    return b.toString();
  }

  @Override
  protected String formatResponse(String outcome, List<String> headers, byte[] body, long elapsed) {
    StringBuilder b = new StringBuilder();
    b.append("<pre>").append(EOLN);
    b.append(Utilities.escapeXml(outcome)).append(EOLN);
    if (headers != null) {
      for (String s : headers) {
        b.append(Utilities.escapeXml(ToolingClientLogger.presentHeader(s))).append(EOLN);
      }
    }
    if (body != null) {
      b.append(EOLN);
      b.append(Utilities.escapeXml(new String(body, StandardCharsets.UTF_8))).append(EOLN);
    }
    b.append("</pre>").append(EOLN);
    return b.toString();
  }

  @Override
  protected String formatNoOutcome() {
    return "<pre>" + EOLN + "No outcome was recorded for this request" + EOLN + "</pre>" + EOLN;
  }

  @Override
  protected String formatFailure(String error, long elapsed) {
    return "<pre>" + EOLN
        + "No Response (" + Utilities.escapeXml(Utilities.describeDuration(elapsed)) + "): " + Utilities.escapeXml(error) + EOLN
        + "</pre>" + EOLN;
  }
}
