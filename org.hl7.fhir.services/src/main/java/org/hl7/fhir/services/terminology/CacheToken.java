package org.hl7.fhir.services.terminology;

import lombok.Getter;
import lombok.Setter;

import java.util.function.Supplier;

public class CacheToken {
  @Getter @Setter
  private String name;

  @Getter @Setter
  private String key;
  @Getter @Setter
  private String request;

  /**
   * The hash of the definitions that decide the answer, which is part of the key, and what works it out, to check that
   * it is still the same when the answer is stored (see TerminologyCache.addDefinitions)
   */
  @Getter @Setter
  private String definitionsHash;
  @Getter @Setter
  private Supplier<String> definitions;

}
