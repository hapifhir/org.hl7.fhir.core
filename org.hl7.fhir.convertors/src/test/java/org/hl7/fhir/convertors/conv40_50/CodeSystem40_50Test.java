package org.hl7.fhir.convertors.conv40_50;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_40_50;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class CodeSystem40_50Test {

  @Test
  @DisplayName("an empty CodeSystem.filter.operator entry is not converted R4 -> R5")
  void testEmptyFilterOperatorToR5() {
    org.hl7.fhir.r4.model.CodeSystem src = new org.hl7.fhir.r4.model.CodeSystem();
    src.setId("example");
    org.hl7.fhir.r4.model.CodeSystem.CodeSystemFilterComponent filter = src.addFilter().setCode("concept");
    filter.getOperator().add(new org.hl7.fhir.r4.model.Enumeration<>(new org.hl7.fhir.r4.model.CodeSystem.FilterOperatorEnumFactory()));
    filter.addOperator(org.hl7.fhir.r4.model.CodeSystem.FilterOperator.ISA);

    org.hl7.fhir.r5.model.CodeSystem r5 = (org.hl7.fhir.r5.model.CodeSystem) VersionConvertorFactory_40_50.convertResource(src);

    assertEquals(1, r5.getFilter().get(0).getOperator().size());
    assertNotNull(r5.getFilter().get(0).getOperator().get(0));
    assertEquals(org.hl7.fhir.r5.model.Enumerations.FilterOperator.ISA, r5.getFilter().get(0).getOperator().get(0).getValue());
  }

  @Test
  @DisplayName("an empty CodeSystem.filter.operator entry is not converted R5 -> R4")
  void testEmptyFilterOperatorToR4() {
    org.hl7.fhir.r5.model.CodeSystem src = new org.hl7.fhir.r5.model.CodeSystem();
    src.setId("example");
    org.hl7.fhir.r5.model.CodeSystem.CodeSystemFilterComponent filter = src.addFilter().setCode("concept");
    filter.getOperator().add(new org.hl7.fhir.r5.model.Enumeration<>(new org.hl7.fhir.r5.model.Enumerations.FilterOperatorEnumFactory()));
    filter.addOperator(org.hl7.fhir.r5.model.Enumerations.FilterOperator.ISA);

    org.hl7.fhir.r4.model.CodeSystem r4 = (org.hl7.fhir.r4.model.CodeSystem) VersionConvertorFactory_40_50.convertResource(src);

    assertEquals(1, r4.getFilter().get(0).getOperator().size());
    assertNotNull(r4.getFilter().get(0).getOperator().get(0));
    assertEquals(org.hl7.fhir.r4.model.CodeSystem.FilterOperator.ISA, r4.getFilter().get(0).getOperator().get(0).getValue());
  }
}
