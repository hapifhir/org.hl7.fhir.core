package org.hl7.fhir.convertors.conv50_N;

import org.hl7.fhir.convertors.conv50_N.datatypes50_N.special50_N.CrossVersionElements50_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
import org.hl7.fhir.model.ModelContext;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What one version can't hold is kept in an extension in the other. That must not replace a value that was edited
 * since, lose or move ids and extensions, or fail on an extension with a value of another type
 */
class KeptValues50_NTest {

  private static final String PARTICIPANT_TYPE = "http://terminology.hl7.org/CodeSystem/provenance-participant-type";

  private static <T extends org.hl7.fhir.model.core.Resource> T toR6(org.hl7.fhir.r5.model.Resource src) {
    return (T) VersionConvertorFactory_50_N.convertResource(src);
  }

  private static <T extends org.hl7.fhir.r5.model.Resource> T toR5(org.hl7.fhir.model.core.Resource src) {
    return (T) VersionConvertorFactory_50_N.convertResource(src);
  }

  private static <T extends org.hl7.fhir.r5.model.Resource> T r5(String json) throws IOException {
    return (T) new org.hl7.fhir.r5.formats.JsonParser().parse(json);
  }

  private static <T extends org.hl7.fhir.model.core.Resource> T r6(String json) throws IOException {
    return (T) new org.hl7.fhir.model.core.formats.JsonParser(ModelContext.fullCoreContext()).parse(json);
  }

  @Test
  void testDosageEditedInR5() throws IOException {
    org.hl7.fhir.r5.model.MedicationRequest mr = toR5(r6("{\"resourceType\":\"MedicationRequest\",\"status\":\"active\",\"intent\":\"order\","
      + "\"dosageInstruction\":{\"step\":[{\"component\":[{\"text\":\"5mg\"}]},{\"component\":[{\"text\":\"10mg\"}]}]}}"));
    mr.getDosageInstruction().clear();
    mr.addDosageInstruction().setText("STOP - 1mg only");

    org.hl7.fhir.model.core.MedicationRequest back = toR6(mr);
    assertEquals(1, back.getDosageInstruction().getStepList().size());
    assertEquals("STOP - 1mg only", back.getDosageInstruction().getStepList().get(0).getComponentList().get(0).getText());
  }

  @Test
  void testRecorderEditedInR6() throws IOException {
    String json = "{\"resourceType\":\"AllergyIntolerance\",\"participant\":["
      + "{\"function\":{\"coding\":[{\"system\":\"" + PARTICIPANT_TYPE + "\",\"code\":\"author\"}]},\"actor\":{\"reference\":\"Practitioner/A\"}},"
      + "{\"function\":{\"coding\":[{\"system\":\"" + PARTICIPANT_TYPE + "\",\"code\":\"verifier\"}]},\"actor\":{\"reference\":\"Practitioner/V\"}}]}";
    org.hl7.fhir.model.core.AllergyIntolerance ai = toR6(r5(json));
    ai.getRecorder().setReference("Practitioner/EDITED");

    // the edited one, and the participant R6 has no place for
    org.hl7.fhir.r5.model.AllergyIntolerance back = toR5(ai);
    assertEquals(2, back.getParticipant().size());
    assertEquals("author", back.getParticipant().get(0).getFunction().getCodingFirstRep().getCode());
    assertEquals("Practitioner/EDITED", back.getParticipant().get(0).getActor().getReference());
    assertEquals("Practitioner/V", back.getParticipant().get(1).getActor().getReference());
  }

  @Test
  void testRelatesToEditedInR6() throws IOException {
    org.hl7.fhir.model.core.Composition c = toR6(r5("{\"resourceType\":\"Composition\",\"status\":\"final\","
      + "\"relatesTo\":[{\"type\":\"replaces\",\"label\":\"L\",\"resourceReference\":{\"reference\":\"Composition/old\"}}]}"));
    c.getRelatesToList().get(0).getTargetReference().setReference("Composition/new");

    org.hl7.fhir.r5.model.Composition back = toR5(c);
    assertEquals("Composition/new", back.getRelatesToFirstRep().getResourceReference().getReference());
    assertFalse(back.getRelatesToFirstRep().hasExtension());
  }

  @Test
  void testCodeEditedInR5() throws IOException {
    org.hl7.fhir.r5.model.DeviceMetric dm = toR5(r6("{\"resourceType\":\"DeviceMetric\",\"category\":{\"text\":\"mine\",\"coding\":["
      + "{\"system\":\"http://hl7.org/fhir/metric-category\",\"code\":\"measurement\",\"display\":\"Measurement\"}]}}"));
    dm.setCategory(org.hl7.fhir.r5.model.DeviceMetric.DeviceMetricCategory.SETTING);

    org.hl7.fhir.model.core.DeviceMetric back = toR6(dm);
    assertEquals("setting", back.getCategory().getCodingList().get(0).getCode());
    assertFalse(back.getCategory().hasText());
  }

  @Test
  void testBodySiteIdAndExtension() throws IOException {
    org.hl7.fhir.r5.model.Procedure p = toR5(toR6(r5("{\"resourceType\":\"Procedure\",\"status\":\"completed\",\"bodySite\":[{\"id\":\"i1\",\"text\":\"arm\"}]}")));
    assertEquals("i1", p.getBodySiteFirstRep().getId());
    assertEquals("arm", p.getBodySiteFirstRep().getText());
    assertFalse(p.hasExtension());

    org.hl7.fhir.r5.model.Condition c = toR5(toR6(r5("{\"resourceType\":\"Condition\",\"bodySite\":[{\"extension\":["
      + "{\"url\":\"http://example.org/laterality\",\"valueString\":\"left\"}],\"text\":\"arm\"}]}")));
    assertEquals("left", c.getBodySiteFirstRep().getExtensionString("http://example.org/laterality"));
    assertEquals("arm", c.getBodySiteFirstRep().getText());
    assertFalse(c.hasExtension());
  }

  @Test
  void testCategoryExtension() throws IOException {
    org.hl7.fhir.r5.model.AllergyIntolerance ai = toR5(toR6(r5("{\"resourceType\":\"AllergyIntolerance\",\"category\":[\"food\"],"
      + "\"_category\":[{\"extension\":[{\"url\":\"http://example.org/e\",\"valueString\":\"e\"}]}]}")));
    assertEquals("food", ai.getCategory().get(0).getCode());
    assertEquals(1, ai.getCategory().get(0).getExtension().size());
    assertEquals("e", ai.getCategory().get(0).getExtensionString("http://example.org/e"));
  }

  // an extension with a value the element can't have is only an extension, and stays one
  @Test
  void testExtensionWithAnotherType() throws IOException {
    for (String path : new String[] {"AuditEvent.subtype", "Goal.lifecycleStatusReason", "DeviceRequest.product", "DeviceRequest.occurrence",
        "MedicationRequest.dosageInstruction", "Patient.contact", "AllergyIntolerance.category"}) {
      String url = "http://hl7.org/fhir/6.0/StructureDefinition/extension-" + path;
      org.hl7.fhir.model.core.DomainResource r = toR6(r5("{\"resourceType\":\"" + path.substring(0, path.indexOf(".")) + "\",\"extension\":[{\"url\":\"" + url + "\",\"valueString\":\"x\"}]}"));
      assertEquals(1, r.getExtensionList().size(), path);
      assertEquals("x", r.getExtensionList().get(0).getValue().primitiveValue(), path);
    }
    for (String path : new String[] {"AuditEvent.category", "MeasureReport.scoring", "MeasureReport.improvementNotation", "SpecimenDefinition.subject",
        "DeviceAssociation.status", "DeviceRequest.code", "AllergyIntolerance.participant"}) {
      String url = "http://hl7.org/fhir/5.0/StructureDefinition/extension-" + path;
      org.hl7.fhir.r5.model.DomainResource r = toR5(r6("{\"resourceType\":\"" + path.substring(0, path.indexOf(".")) + "\",\"extension\":[{\"url\":\"" + url + "\",\"valueString\":\"x\"}]}"));
      assertEquals(1, r.getExtension().size(), path);
      assertEquals("x", r.getExtension().get(0).getValue().primitiveValue(), path);
    }
  }

  // the names in extension urls come from the content, so they can't be cached without a limit
  @Test
  void testNamesFromContentAreNotCached() throws Exception {
    Field f = CrossVersionElements50_N.class.getDeclaredField("HAS_ELEMENT");
    f.setAccessible(true);
    Set<?> cache = (Set<?>) f.get(null);
    for (int i = 0; i < 50; i++) {
      String name = "testNamesFromContent" + i;
      org.hl7.fhir.r5.model.Patient p = new org.hl7.fhir.r5.model.Patient();
      p.addExtension(CrossVersionElements50_N.url("Patient", "6.0", name), new org.hl7.fhir.r5.model.StringType("x"));
      toR5(toR6(p));
      assertTrue(cache.stream().noneMatch(k -> k.toString().contains(name)), name);
    }
  }

  @Test
  void testLicenseSnia() throws IOException {
    org.hl7.fhir.r5.model.ImplementationGuide ig = toR5(r6("{\"resourceType\":\"ImplementationGuide\",\"status\":\"active\",\"license\":\"SNIA\"}"));
    assertEquals("SNIA", ig.getLicense().toCode());
  }
}
