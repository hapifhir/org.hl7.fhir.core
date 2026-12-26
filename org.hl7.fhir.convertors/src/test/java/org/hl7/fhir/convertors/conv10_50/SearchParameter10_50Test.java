package org.hl7.fhir.convertors.conv10_50;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_10_50;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_10_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
import org.hl7.fhir.r5.model.Enumeration;
import org.hl7.fhir.r5.model.Enumerations.VersionIndependentResourceTypesAll;
import org.hl7.fhir.r5.model.Enumerations.VersionIndependentResourceTypesAllEnumFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * hl7.fhir.r2.core#1.0.2 has search parameters with no base. Converting them must not produce an
 * empty (or null) base entry.
 */
class SearchParameter10_50Test {

  private org.hl7.fhir.dstu2.model.SearchParameter dstu2SearchParameter() {
    org.hl7.fhir.dstu2.model.SearchParameter sp = new org.hl7.fhir.dstu2.model.SearchParameter();
    sp.setId("example");
    sp.setUrl("http://example.org/fhir/SearchParameter/example");
    sp.setName("example");
    sp.setCode("example");
    return sp;
  }

  @Test
  void testDstu2NoBaseToR5() {
    org.hl7.fhir.r5.model.SearchParameter r5 = (org.hl7.fhir.r5.model.SearchParameter) VersionConvertorFactory_10_50.convertResource(dstu2SearchParameter());
    assertTrue(r5.getBase().isEmpty(), "no base entry should be added");
  }

  @Test
  void testDstu2BaseToR5() {
    org.hl7.fhir.dstu2.model.SearchParameter src = dstu2SearchParameter();
    src.setBase("Patient");
    org.hl7.fhir.r5.model.SearchParameter r5 = (org.hl7.fhir.r5.model.SearchParameter) VersionConvertorFactory_10_50.convertResource(src);
    assertEquals(1, r5.getBase().size());
    assertEquals("Patient", r5.getBase().get(0).getCode());
  }

  @Test
  void testDstu2NoBaseToR6() {
    org.hl7.fhir.model.core.SearchParameter r6 = (org.hl7.fhir.model.core.SearchParameter) VersionConvertorFactory_10_N.convertResource(dstu2SearchParameter());
    assertTrue(r6.getBaseList().isEmpty(), "no base entry should be added");
  }

  @Test
  void testR5EmptyBaseAndTargetToR6() {
    org.hl7.fhir.r5.model.SearchParameter src = new org.hl7.fhir.r5.model.SearchParameter();
    src.setId("example");
    src.getBase().add(new Enumeration<VersionIndependentResourceTypesAll>(new VersionIndependentResourceTypesAllEnumFactory()));
    src.addBase(VersionIndependentResourceTypesAll.PATIENT);
    src.getTarget().add(new Enumeration<VersionIndependentResourceTypesAll>(new VersionIndependentResourceTypesAllEnumFactory()));
    org.hl7.fhir.model.core.SearchParameter r6 = (org.hl7.fhir.model.core.SearchParameter) VersionConvertorFactory_50_N.convertResource(src);
    assertEquals(1, r6.getBaseList().size());
    assertNotNull(r6.getBaseList().get(0));
    assertEquals("Patient", r6.getBaseList().get(0).getValue());
    assertTrue(r6.getTargetList().isEmpty(), "no target entry should be added");
  }
}
