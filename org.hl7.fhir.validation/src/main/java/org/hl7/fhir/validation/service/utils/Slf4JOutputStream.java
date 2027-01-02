package org.hl7.fhir.validation.service.utils;

import lombok.extern.slf4j.Slf4j;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Sends what is written to the log, one log entry per line. The bytes are taken to be UTF-8 (a
 * multi-byte character never contains the byte for a line feed, so lines can be split on bytes).
 * What is left after the last line feed is logged when the stream is flushed by close().
 */
@Slf4j
public class Slf4JOutputStream extends OutputStream {

  private ByteArrayOutputStream line = new ByteArrayOutputStream();

  @Override
  public void write(int b) throws IOException {
    if (b == '\n') {
      logLine();
    } else {
      line.write(b);
    }
  }

  @Override
  public void close() throws IOException {
    if (line.size() > 0) {
      logLine();
    }
  }

  private void logLine() {
    String s = new String(line.toByteArray(), StandardCharsets.UTF_8);
    if (s.endsWith("\r")) {
      s = s.substring(0, s.length() - 1);
    }
    log.info(s);
    line = new ByteArrayOutputStream();
  }
}
