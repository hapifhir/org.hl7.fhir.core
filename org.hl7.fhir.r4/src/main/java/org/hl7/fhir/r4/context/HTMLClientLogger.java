package org.hl7.fhir.r4.context;

import java.io.IOException;

/**
 * The terminology client loggers don't depend on the FHIR version, and there is one copy of them, in
 * org.hl7.fhir.utilities. This class is only here because the R4 worker context and terminology client
 * API (TerminologyClient.setLogger) is declared in terms of it
 */
public class HTMLClientLogger extends org.hl7.fhir.utilities.HTMLClientLogger {

  public HTMLClientLogger(String log) throws IOException {
    super(log);
  }
}
