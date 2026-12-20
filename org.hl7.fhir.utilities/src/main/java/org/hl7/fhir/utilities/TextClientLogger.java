package org.hl7.fhir.utilities;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Records the requests a client makes as plain text. Headers that carry secrets are masked.
 * <p>
 * Thread safe - see BaseClientLogger
 */
public class TextClientLogger extends BaseClientLogger {

  public TextClientLogger(String log) throws IOException {
    super(log);
  }

  @Override
  protected String formatRequest(String id, String method, String url, List<String> headers, byte[] body) {
    StringBuilder b = new StringBuilder();
    b.append("\r\n--- ").append(id).append(" -----------------\r\nRequest: \r\n").append(EOLN);
    b.append(method).append(" ").append(url).append(" HTTP/1.1").append(EOLN);
    appendHeadersAndBody(b, headers, body);
    return b.toString();
  }

  @Override
  protected String formatResponse(String outcome, List<String> headers, byte[] body, long elapsed) {
    StringBuilder b = new StringBuilder();
    b.append("\r\n\r\nResponse (").append(Utilities.describeDuration(elapsed)).append("): \r\n").append(EOLN);
    b.append(outcome).append(EOLN);
    appendHeadersAndBody(b, headers, body);
    return b.toString();
  }

  @Override
  protected String formatNoOutcome() {
    return "\r\n\r\nNo outcome was recorded for this request" + EOLN;
  }

  @Override
  protected String formatFailure(String error, long elapsed) {
    return "\r\n\r\nNo Response (" + Utilities.describeDuration(elapsed) + "): \r\n" + EOLN + error + EOLN;
  }

  private void appendHeadersAndBody(StringBuilder b, List<String> headers, byte[] body) {
    if (headers != null) {
      for (String s : headers) {
        b.append(ToolingClientLogger.presentHeader(s)).append(EOLN);
      }
    }
    if (body != null) {
      b.append(EOLN);
      b.append(new String(body, StandardCharsets.UTF_8)).append(EOLN);
    }
  }
}
