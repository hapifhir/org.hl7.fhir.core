package org.hl7.fhir.r4b.context;

import java.io.IOException;

/**
 * @deprecated the terminology client loggers don't depend on the FHIR version, and there is now one
 *   copy of them: use org.hl7.fhir.utilities.TextClientLogger
 */
@Deprecated
public class TextClientLogger extends org.hl7.fhir.utilities.TextClientLogger {

  public TextClientLogger(String log) throws IOException {
    super(log);
  }
}
