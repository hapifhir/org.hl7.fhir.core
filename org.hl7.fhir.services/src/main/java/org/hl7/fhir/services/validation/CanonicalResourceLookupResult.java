package org.hl7.fhir.services.validation;

import org.hl7.fhir.model.core.CanonicalResource;

public class CanonicalResourceLookupResult {

  CanonicalResource resource;
  String error;

  public CanonicalResourceLookupResult(CanonicalResource resource) {
    this.resource = resource;
  }

  public CanonicalResourceLookupResult(String error) {
    this.error = error;
  }

  public CanonicalResource getResource() {
    return resource;
  }

  public String getError() {
    return error;
  }
  
  
}