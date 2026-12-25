package org.hl7.fhir.convertors.conv10_50;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_10_50;
import org.hl7.fhir.dstu2.model.SearchParameter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

public class SearchParameter10_50Test {

  @Test
  @DisplayName("Test dstu2 -> r5 SearchParameter conversion without a base, as for 9 in hl7.fhir.r2.core.")
  public void testDstu2_R5WithoutBase() {
    SearchParameter src = new SearchParameter();
    src.setUrl("http://hl7.org/fhir/SearchParameter/location-extensions-Location-alias");

    assertTrue(convert(src).getBase().isEmpty());
  }

  @Test
  @DisplayName("Test dstu2 -> r5 SearchParameter conversion with a base.")
  public void testDstu2_R5WithBase() {
    SearchParameter src = new SearchParameter();
    src.setBase("Patient");

    org.hl7.fhir.r5.model.SearchParameter tgt = convert(src);

    assertEquals(1, tgt.getBase().size());
    assertEquals("Patient", tgt.getBase().get(0).getCode());
  }

  private org.hl7.fhir.r5.model.SearchParameter convert(SearchParameter src) {
    return (org.hl7.fhir.r5.model.SearchParameter) VersionConvertorFactory_10_50.convertResource(src);
  }
}
