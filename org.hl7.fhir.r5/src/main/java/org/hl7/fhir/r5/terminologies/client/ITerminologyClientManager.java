package org.hl7.fhir.r5.terminologies.client;

public interface ITerminologyClientManager {
  public ITerminologyClient5 getMasterClient();

  /** Why the server at this address can't do $batch-validate-code, if it has said so in this run, or null */
  public String getBatchUnsupported(String server);
}
