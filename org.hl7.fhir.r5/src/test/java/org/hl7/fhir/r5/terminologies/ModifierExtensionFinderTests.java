package org.hl7.fhir.r5.terminologies;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;

import org.hl7.fhir.r5.model.Base;
import org.hl7.fhir.r5.model.CodeSystem;
import org.hl7.fhir.r5.model.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.r5.model.ValueSet;
import org.hl7.fhir.r5.terminologies.utilities.ModifierExtensionFinder;
import org.hl7.fhir.utilities.UserDataNames;
import org.junit.jupiter.api.Test;

class ModifierExtensionFinderTests {

  private static final String MOD = "http://example.org/fhir/StructureDefinition/not-understood";

  @Test
  void aCopyWithUserDataDoesNotCarryTheOriginalsAnswer() {
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/mod");
    vs.getCompose().addInclude().setSystem("http://example.org/fhir/CodeSystem/x").addModifierExtension(MOD, new org.hl7.fhir.r5.model.BooleanType(true));
    assertNotNull(ModifierExtensionFinder.find(vs));

    // as in snapshot generation: copy() copies the user data, so the copy has the original's cached answer
    boolean was = Base.isCopyUserData();
    Base.setCopyUserData(true);
    ValueSet copy;
    try {
      copy = vs.copy();
    } finally {
      Base.setCopyUserData(was);
    }
    assertNotNull(copy.getUserData(UserDataNames.tx_modifier_extensions));
    copy.setCompose(null);
    assertNull(ModifierExtensionFinder.find(copy));
    // and the original keeps its own
    assertEquals("ValueSet.compose.include[0]", ModifierExtensionFinder.find(vs).getPath());
  }

  @Test
  void mergedCopiesRecordTheCodeSystemTheyWereMadeFrom() {
    CodeSystem cs = new CodeSystem();
    cs.setUrl("http://example.org/fhir/CodeSystem/base").setVersion("1").setContent(CodeSystemContentMode.COMPLETE);
    cs.addConcept().setCode("a").setDisplay("A");
    CodeSystem sup1 = supplement("1", cs);
    CodeSystem sup2 = supplement("2", cs);

    CodeSystem m1 = CodeSystemUtilities.mergeSupplements(cs, List.of(sup1));
    CodeSystem m2 = CodeSystemUtilities.mergeSupplements(cs, List.of(sup1));
    // a merge into something already merged still records the code system as loaded
    CodeSystem m3 = CodeSystemUtilities.mergeSupplements(m1, List.of(sup2));
    assertSame(cs, m1.getUserData(UserDataNames.CS_SUPPLEMENT_BASE));
    assertSame(cs, m2.getUserData(UserDataNames.CS_SUPPLEMENT_BASE));
    assertSame(cs, m3.getUserData(UserDataNames.CS_SUPPLEMENT_BASE));
  }

  private CodeSystem supplement(String id, CodeSystem cs) {
    CodeSystem sup = new CodeSystem();
    sup.setUrl("http://example.org/fhir/CodeSystem/sup" + id).setVersion("1").setContent(CodeSystemContentMode.SUPPLEMENT).setSupplements(cs.getVersionedUrl());
    sup.addConcept().setCode("a").addDesignation().setLanguage("de").setValue("A " + id);
    return sup;
  }
}
