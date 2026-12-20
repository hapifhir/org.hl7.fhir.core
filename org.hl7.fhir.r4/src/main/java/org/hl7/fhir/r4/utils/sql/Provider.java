package org.hl7.fhir.r4.utils.sql;

import org.hl7.fhir.r4.model.Base;

import java.util.List;



public interface Provider {
  List<Base> fetch(String resourceType);

  Base resolveReference(Base rootResource, String ref, String specifiedResourceType);
}
