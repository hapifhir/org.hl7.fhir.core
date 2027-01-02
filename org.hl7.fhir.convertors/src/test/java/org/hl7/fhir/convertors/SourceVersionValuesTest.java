package org.hl7.fhir.convertors;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_30_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_40_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_43_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.utilities.SourceVersionValue;
import org.hl7.fhir.utilities.UserDataNames;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The fixed values and patterns of complex types in a profile keep the value as it was in the version the profile was
 * read in, for the validator to compare with content of that version
 */
class SourceVersionValuesTest {

  private SourceVersionValue source(Base value) {
    Object o = value.getUserData(UserDataNames.SOURCE_VERSION_VALUE);
    assertTrue(o instanceof SourceVersionValue, "no source value");
    return (SourceVersionValue) o;
  }

  private void checkDosage(ElementDefinition ed, String version, String name) {
    assertTrue(ed.hasPattern());
    SourceVersionValue sv = source(ed.getPattern());
    assertEquals(version, sv.getVersion());
    assertEquals("Dosage", sv.getTypeName());
    assertTrue(sv.getJson().contains("\"" + name + "\""), sv.getJson());
    // it goes with the value when the value, or the element it is in, is copied
    assertSame(sv, source(ed.getPattern().copy(Base.COPY_DATA)));
    assertSame(sv, source(ed.copy(Base.COPY_DATA).getPattern()));
  }

  @Test
  void r4PatternKeepsTheR4Value() {
    org.hl7.fhir.r4.model.StructureDefinition sd = new org.hl7.fhir.r4.model.StructureDefinition();
    org.hl7.fhir.r4.model.Dosage dosage = new org.hl7.fhir.r4.model.Dosage();
    dosage.setAsNeeded(new org.hl7.fhir.r4.model.CodeableConcept().setText("pain"));
    sd.getDifferential().addElement().setPath("MedicationRequest.dosageInstruction").setPattern(dosage);
    sd.getDifferential().addElement().setPath("MedicationRequest.priority").setFixed(new org.hl7.fhir.r4.model.CodeType("routine"));
    StructureDefinition res = (StructureDefinition) VersionConvertorFactory_40_N.convertResource(sd);
    checkDosage(res.getDifferential().getElementList().get(0), "4.0", "asNeededCodeableConcept");
    // a primitive is the same text in every version
    assertFalse(res.getDifferential().getElementList().get(1).getFixed().hasUserData(UserDataNames.SOURCE_VERSION_VALUE));
  }

  @Test
  void r4bPatternKeepsTheR4BValue() {
    org.hl7.fhir.r4b.model.StructureDefinition sd = new org.hl7.fhir.r4b.model.StructureDefinition();
    org.hl7.fhir.r4b.model.Dosage dosage = new org.hl7.fhir.r4b.model.Dosage();
    dosage.setAsNeeded(new org.hl7.fhir.r4b.model.CodeableConcept().setText("pain"));
    sd.getDifferential().addElement().setPath("MedicationRequest.dosageInstruction").setPattern(dosage);
    StructureDefinition res = (StructureDefinition) VersionConvertorFactory_43_N.convertResource(sd);
    checkDosage(res.getDifferential().getElementList().get(0), "4.3", "asNeededCodeableConcept");
  }

  @Test
  void r5PatternKeepsTheR5Value() {
    org.hl7.fhir.r5.model.StructureDefinition sd = new org.hl7.fhir.r5.model.StructureDefinition();
    org.hl7.fhir.r5.model.Dosage dosage = new org.hl7.fhir.r5.model.Dosage();
    dosage.addMaxDosePerPeriod().setNumerator(new org.hl7.fhir.r5.model.Quantity(4));
    sd.getDifferential().addElement().setPath("MedicationRequest.dosageInstruction").setPattern(dosage);
    StructureDefinition res = (StructureDefinition) VersionConvertorFactory_50_N.convertResource(sd);
    checkDosage(res.getDifferential().getElementList().get(0), "5.0", "maxDosePerPeriod");
  }

  @Test
  void stu3PatternKeepsTheStu3ValueAcrossR5() {
    org.hl7.fhir.dstu3.model.StructureDefinition sd = new org.hl7.fhir.dstu3.model.StructureDefinition();
    org.hl7.fhir.dstu3.model.Dosage dosage = new org.hl7.fhir.dstu3.model.Dosage();
    dosage.setAsNeeded(new org.hl7.fhir.dstu3.model.CodeableConcept().setText("pain"));
    sd.getDifferential().addElement().setPath("MedicationRequest.dosageInstruction").setPattern(dosage);
    StructureDefinition res = (StructureDefinition) VersionConvertorFactory_30_N.convertResource(sd);
    // converted to R5 and then to R6: it's the STU3 value that is kept, not the R5 one
    checkDosage(res.getDifferential().getElementList().get(0), "3.0", "asNeededCodeableConcept");
  }

  @Test
  void versionsAreMatchedOnMajorAndMinor() {
    SourceVersionValue sv = new SourceVersionValue("4.0", "Dosage", "{}");
    assertTrue(sv.isForVersion("4.0.1"));
    assertTrue(sv.isForVersion("4.0"));
    assertTrue(sv.isForVersion("4.0.1-snapshot"));
    assertFalse(sv.isForVersion("4.3.0"));
    assertFalse(sv.isForVersion("5.0.0"));
    assertFalse(sv.isForVersion(null));
  }
}
