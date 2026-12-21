package org.hl7.fhir.convertors.conv43_N;

import org.hl7.fhir.convertors.VersionConvertorConstants;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_43_N;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.Library;
import org.hl7.fhir.model.core.OperationDefinition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * R4B has no Base type code (R5 added it), and nothing in R4B covers both data types (Type) and resources (Any).
 * Converting to R4B, Base becomes Type, with a cross-version extension recording Base, so converting back restores
 * Base (e.g. the CQL subsystem reports a CQL type that has no FHIR type as Base)
 */
class BaseTypeCode43_NTest {

  private static Library library(Enumerations.FHIRTypes type) {
    Library src = new Library();
    src.setUrl("http://example.org/Library/lib");
    src.setStatus(Enumerations.PublicationStatus.DRAFT);
    src.getType().addCoding().setSystem("http://terminology.hl7.org/CodeSystem/library-type").setCode("logic-library");
    src.addParameter().setName("p").setUse(Enumerations.OperationParameterUse.OUT).setMin(0).setMax("1").setType(type);
    src.addDataRequirement().setType(type);
    return src;
  }

  private static OperationDefinition operation(String type) {
    OperationDefinition src = new OperationDefinition();
    src.setUrl("http://example.org/OperationDefinition/op");
    src.setName("Op");
    src.setStatus(Enumerations.PublicationStatus.DRAFT);
    src.setKind(OperationDefinition.OperationKind.OPERATION);
    src.setCode("op");
    src.setSystem(true);
    src.setType(false);
    src.setInstance(false);
    src.addParameter().setName("p").setUse(Enumerations.OperationParameterUse.OUT).setMin(0).setMax("1").setType(type);
    return src;
  }

  @Test
  @DisplayName("Base in ParameterDefinition.type and DataRequirement.type becomes Type, marked as Base")
  void testLibraryBase() {
    org.hl7.fhir.r4b.model.Library r4 = (org.hl7.fhir.r4b.model.Library) VersionConvertorFactory_43_N.convertResource(library(Enumerations.FHIRTypes.BASE));
    assertEquals("Type", r4.getParameterFirstRep().getTypeElement().getValueAsString());
    assertEquals("Base", r4.getParameterFirstRep().getTypeElement().getExtensionByUrl(VersionConvertorConstants.EXT_PARAMDEF_TYPE_R5).getValue().primitiveValue());
    assertEquals("Type", r4.getDataRequirementFirstRep().getTypeElement().getValueAsString());
    assertEquals("Base", r4.getDataRequirementFirstRep().getTypeElement().getExtensionByUrl(VersionConvertorConstants.EXT_DATAREQ_TYPE_R5).getValue().primitiveValue());
  }

  @Test
  @DisplayName("Base in ParameterDefinition.type and DataRequirement.type comes back as Base, without the marker")
  void testLibraryRoundTrip() {
    org.hl7.fhir.r4b.model.Library r4 = (org.hl7.fhir.r4b.model.Library) VersionConvertorFactory_43_N.convertResource(library(Enumerations.FHIRTypes.BASE));
    Library back = (Library) VersionConvertorFactory_43_N.convertResource(r4);
    assertEquals(Enumerations.FHIRTypes.BASE, back.getParameterFirstRep().getType());
    assertFalse(back.getParameterFirstRep().getTypeElement().hasExtension());
    assertEquals(Enumerations.FHIRTypes.BASE, back.getDataRequirementFirstRep().getType());
    assertFalse(back.getDataRequirementFirstRep().getTypeElement().hasExtension());
  }

  @Test
  @DisplayName("other types are unchanged and unmarked")
  void testLibraryOther() {
    org.hl7.fhir.r4b.model.Library r4 = (org.hl7.fhir.r4b.model.Library) VersionConvertorFactory_43_N.convertResource(library(Enumerations.FHIRTypes.STRING));
    assertEquals("string", r4.getParameterFirstRep().getTypeElement().getValueAsString());
    assertFalse(r4.getParameterFirstRep().getTypeElement().hasExtension());
    assertEquals("string", r4.getDataRequirementFirstRep().getTypeElement().getValueAsString());
    assertFalse(r4.getDataRequirementFirstRep().getTypeElement().hasExtension());
  }

  @Test
  @DisplayName("Base in OperationDefinition.parameter.type becomes Type, marked as Base, and comes back as Base")
  void testOperationBase() {
    org.hl7.fhir.r4b.model.OperationDefinition r4 = (org.hl7.fhir.r4b.model.OperationDefinition) VersionConvertorFactory_43_N.convertResource(operation("Base"));
    assertEquals("Type", r4.getParameterFirstRep().getTypeElement().getValueAsString());
    assertEquals("Base", r4.getParameterFirstRep().getTypeElement().getExtensionByUrl(VersionConvertorConstants.EXT_OPDEF_PARAM_TYPE_R5).getValue().primitiveValue());
    OperationDefinition back = (OperationDefinition) VersionConvertorFactory_43_N.convertResource(r4);
    assertEquals("Base", back.getParameterFirstRep().getType());
    assertFalse(back.getParameterFirstRep().getTypeElement().hasExtension());
  }

  @Test
  @DisplayName("Resource in OperationDefinition.parameter.type is unchanged")
  void testOperationResource() {
    org.hl7.fhir.r4b.model.OperationDefinition r4 = (org.hl7.fhir.r4b.model.OperationDefinition) VersionConvertorFactory_43_N.convertResource(operation("Resource"));
    assertEquals("Resource", r4.getParameterFirstRep().getTypeElement().getValueAsString());
  }
}
