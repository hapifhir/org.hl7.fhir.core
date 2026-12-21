package org.hl7.fhir.services.terminology;

import org.hl7.fhir.services.client.ITerminologyClientN;

public interface ITerminologyClientManager {
  public ITerminologyClientN getMasterClient();

  /** Why the server at this address can't do $batch-validate-code, if it has said so in this run, or null */
  public String getBatchUnsupported(String server);
}
