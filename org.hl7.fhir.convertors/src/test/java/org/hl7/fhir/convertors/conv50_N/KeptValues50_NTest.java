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
        "MedicationRequest.dosageInstruction", "Patient.contact", "AllergyIntolerance.category", "ResearchSubject.subjectState",
        "ResearchSubject.subjectMilestone", "SubstanceDefinition.protein", "SubstanceDefinition.polymer", "SubstanceDefinition.nucleicAcid"}) {
      String url = "http://hl7.org/fhir/6.0/StructureDefinition/extension-" + path;
      org.hl7.fhir.model.core.DomainResource r = toR6(r5("{\"resourceType\":\"" + path.substring(0, path.indexOf(".")) + "\",\"extension\":[{\"url\":\"" + url + "\",\"valueString\":\"x\"}]}"));
      assertEquals(1, r.getExtensionList().size(), path);
      assertEquals("x", r.getExtensionList().get(0).getValue().primitiveValue(), path);
    }
    for (String path : new String[] {"AuditEvent.category", "MeasureReport.scoring", "MeasureReport.improvementNotation", "SpecimenDefinition.subject",
        "DeviceAssociation.status", "DeviceRequest.code", "AllergyIntolerance.participant", "ResearchSubject.progress"}) {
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

  private static final String X6 = "http://hl7.org/fhir/6.0/StructureDefinition/extension-";
  private static final String X5 = "http://hl7.org/fhir/5.0/StructureDefinition/extension-";
  private static final String MARK = "{\"url\":\"http://example.org/e\",\"valueString\":\"e\"}";

  @Test
  void testDeviceAssociationStatusEditedInR5() throws IOException {
    for (String status : new String[] {"active", "entered-in-error"}) {
      org.hl7.fhir.r5.model.DeviceAssociation da = toR5(r6("{\"resourceType\":\"DeviceAssociation\",\"status\":\"" + status + "\","
        + "\"relationship\":{\"coding\":[{\"system\":\"http://example.org/s\",\"code\":\"implanted\"}],\"text\":\"OLD\"}}"));
      da.getStatus().setText("EDITED");
      org.hl7.fhir.model.core.DeviceAssociation edited = toR6(da);
      assertEquals(status, edited.getStatus().toCode());
      org.hl7.fhir.r5.model.DeviceAssociation back = toR5(edited);
      assertEquals("EDITED", back.getStatus().getText());
      assertEquals("implanted", back.getStatus().getCodingFirstRep().getCode());
    }
    // another status in R5 is another one in R6, too
    org.hl7.fhir.r5.model.DeviceAssociation da = toR5(r6("{\"resourceType\":\"DeviceAssociation\",\"status\":\"active\"}"));
    da.setStatus(new org.hl7.fhir.r5.model.CodeableConcept(new org.hl7.fhir.r5.model.Coding("http://hl7.org/fhir/deviceassociation-status", "entered-in-error", null)));
    org.hl7.fhir.model.core.DeviceAssociation back = toR6(da);
    assertEquals("entered-in-error", back.getStatus().toCode());
  }

  @Test
  void testDeviceAssociationStatusWithoutRelationship() throws IOException {
    for (String status : new String[] {"active", "inactive", "unknown", "entered-in-error"}) {
      org.hl7.fhir.model.core.DeviceAssociation back = toR6(toR5(r6("{\"resourceType\":\"DeviceAssociation\",\"status\":\"" + status + "\",\"_status\":{\"id\":\"s1\",\"extension\":[" + MARK + "]}}")));
      assertEquals(status, back.getStatus().toCode());
      assertEquals("s1", back.getStatusElement().getId(), status);
      assertEquals(1, back.getStatusElement().getExtensionList().size(), status);
      assertFalse(back.hasRelationship(), status);
    }
  }

  @Test
  void testDeviceAssociationStatusDeletedInR6() throws IOException {
    org.hl7.fhir.model.core.DeviceAssociation da = toR6(r5("{\"resourceType\":\"DeviceAssociation\",\"status\":{\"coding\":[{\"system\":\"http://example.org/s\",\"code\":\"implanted\"}],\"text\":\"T\"}}"));
    da.setRelationship(null);
    assertFalse(((org.hl7.fhir.r5.model.DeviceAssociation) toR5(da)).hasStatus());

    da = toR6(r5("{\"resourceType\":\"DeviceAssociation\",\"status\":{\"coding\":[{\"system\":\"http://hl7.org/fhir/deviceassociation-status\",\"code\":\"entered-in-error\"}],\"text\":\"T\"}}"));
    org.hl7.fhir.model.core.DeviceAssociation marked = da;
    marked.getStatusElement().addExtension("http://example.org/e", new org.hl7.fhir.model.core.StringType("e"));
    org.hl7.fhir.r5.model.DeviceAssociation back = toR5(marked);
    assertEquals("T", back.getStatus().getText());
    assertEquals(1, back.getStatus().getExtension().size());
    da.setStatusElement(null);
    assertFalse(((org.hl7.fhir.r5.model.DeviceAssociation) toR5(da)).hasStatus());
  }

  // a relationship with a coding R5 has for the status
  @Test
  void testDeviceAssociationRelationshipCodedAsStatus() throws IOException {
    org.hl7.fhir.model.core.DeviceAssociation back = toR6(toR5(r6("{\"resourceType\":\"DeviceAssociation\",\"status\":\"active\","
      + "\"relationship\":{\"coding\":[{\"system\":\"http://hl7.org/fhir/deviceassociation-status\",\"code\":\"unknown\"}]}}")));
    assertEquals("active", back.getStatus().toCode());
    assertEquals("unknown", back.getRelationship().getCodingList().get(0).getCode());
  }

  // an R6 CodeableReference with more than R5's choice can hold, and the choice changed
  @Test
  void testChoiceEditedInR5() throws IOException {
    org.hl7.fhir.r5.model.Claim c = toR5(r6("{\"resourceType\":\"Claim\",\"diagnosis\":[{\"sequence\":1,\"diagnosis\":{\"concept\":{\"text\":\"c\"},\"reference\":{\"reference\":\"Condition/1\"}}}]}"));
    org.hl7.fhir.model.core.Claim same = toR6(c);
    assertEquals("c", same.getDiagnosisList().get(0).getDiagnosis().getConcept().getText());
    assertEquals("Condition/1", same.getDiagnosisList().get(0).getDiagnosis().getReference().getReference());
    c.getDiagnosisFirstRep().setDiagnosis(new org.hl7.fhir.r5.model.CodeableConcept().setText("EDITED"));
    org.hl7.fhir.model.core.Claim back = toR6(c);
    assertEquals("EDITED", back.getDiagnosisList().get(0).getDiagnosis().getConcept().getText());
    assertFalse(back.getDiagnosisList().get(0).getDiagnosis().hasReference());
  }

  private static String participant(String function, String actor) {
    return "{\"id\":\"" + actor + "\",\"extension\":[" + MARK + "],\"function\":{\"coding\":[" + java.util.Arrays.stream(function.split(","))
      .map(f -> "{\"system\":\"" + PARTICIPANT_TYPE + "\",\"code\":\"" + f + "\"}").collect(java.util.stream.Collectors.joining(","))
      + "],\"text\":\"" + function + "\"},\"actor\":{\"reference\":\"Practitioner/" + actor + "\"}}";
  }

  // the participants as [id] function codes: actor, after edit of the R6 resource
  private static String participants(String type, java.util.function.BiConsumer<org.hl7.fhir.model.core.Resource, String> edit, String value, String... participants) throws IOException {
    org.hl7.fhir.model.core.Resource r = toR6(r5("{\"resourceType\":\"" + type + "\",\"participant\":[" + String.join(",", participants) + "]}"));
    edit.accept(r, value);
    org.hl7.fhir.r5.model.Resource back = toR5(r);
    StringBuilder b = new StringBuilder();
    for (org.hl7.fhir.r5.model.Base p : back.getChildByName("participant").getValues()) {
      org.hl7.fhir.r5.model.BackboneElement e = (org.hl7.fhir.r5.model.BackboneElement) p;
      org.hl7.fhir.r5.model.CodeableConcept f = (org.hl7.fhir.r5.model.CodeableConcept) p.getChildByName("function").getValues().get(0);
      org.hl7.fhir.r5.model.Reference a = (org.hl7.fhir.r5.model.Reference) p.getChildByName("actor").getValues().get(0);
      b.append(b.length() == 0 ? "" : " ").append(e.hasId() && e.hasExtension("http://example.org/e") && f.hasText() ? e.getId() : "new").append("=")
        .append(f.getCoding().stream().map(c -> c.getCode()).collect(java.util.stream.Collectors.joining("+"))).append(":").append(a.getReference().replace("Practitioner/", ""));
    }
    return b.toString();
  }

  private static void setActor(org.hl7.fhir.model.core.Resource r, String name, String actor) {
    try {
      r.getClass().getMethod("set" + name, org.hl7.fhir.model.core.Reference.class).invoke(r, actor == null ? null : new org.hl7.fhir.model.core.Reference().setReference("Practitioner/" + actor));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  void testParticipantsAfterRecorderOrAsserterEdited() throws IOException {
    for (String type : new String[] {"AllergyIntolerance", "Condition", "FamilyMemberHistory"}) {
      java.util.function.BiConsumer<org.hl7.fhir.model.core.Resource, String> recorder = (r, v) -> setActor(r, "Recorder", v);
      java.util.function.BiConsumer<org.hl7.fhir.model.core.Resource, String> asserter = (r, v) -> setActor(r, "Asserter", v);
      // only the actor of the participant changes, in its place
      assertEquals("V=verifier:V A=author:X", participants(type, recorder, "X", participant("verifier", "V"), participant("author", "A")), type);
      assertEquals("A=author:A T=attester:X V=verifier:V", participants(type, asserter, "X", participant("author", "A"), participant("attester", "T"), participant("verifier", "V")), type);
      // another author that was kept: that one comes first now
      assertEquals("B=author:B A=author:A", participants(type, recorder, "B", participant("author", "A"), participant("author", "B")), type);
      // one participant with both functions: it stays the one that wasn't changed
      assertEquals("new=author:X A=attester:A", participants(type, recorder, "X", participant("author,attester", "A")), type);
      assertEquals("A=author:A new=attester:X", participants(type, asserter, "X", participant("author,attester", "A")).replace("informant", "attester"), type);
      // deleted
      assertEquals("V=verifier:V", participants(type, recorder, null, participant("author", "A"), participant("verifier", "V")), type);
      assertEquals("A=attester:A", participants(type, recorder, null, participant("author,attester", "A")), type);
      assertEquals("A=verifier:A", participants(type, recorder, null, participant("author,verifier", "A")), type);
      // added
      assertEquals("V=verifier:V new=author:X", participants(type, recorder, "X", participant("verifier", "V")), type);
      // one with both functions, next to others with one of them: the other function keeps its actor
      assertEquals("A=author:A B=author:B new=attester:X", participants(type, asserter, "X", participant("author", "A"), participant("author,attester", "B")).replace("informant", "attester"), type);
      assertEquals("V=attester:V new=author:X A=attester:A", participants(type, recorder, "X", participant("attester", "V"), participant("author,attester", "A")), type);
      assertEquals("B=author+attester:B A=author:A", participants(type, recorder, "B", participant("author", "A"), participant("author,attester", "B")), type);
      assertEquals("B=author:B A=author+attester:A", participants(type, recorder, "B", participant("author,attester", "A"), participant("author", "B")), type);
      assertEquals("V=attester:V B=author+attester:B A=author:A", participants(type, recorder, "B", participant("author", "A"), participant("attester", "V"), participant("author,attester", "B")), type);
      // both, to the same one
      assertEquals("A=author+attester:X", participants(type, (r, v) -> {
        setActor(r, "Recorder", v);
        setActor(r, "Asserter", v);
      }, "X", participant("author,attester", "A")), type);
    }
  }

  @Test
  void testResourceTypeEditedInR5() throws IOException {
    org.hl7.fhir.r5.model.SearchParameter sp = toR5(r6("{\"resourceType\":\"SearchParameter\",\"base\":[\"http://example.org/Custom\"],\"target\":[\"http://example.org/Custom\"]}"));
    sp.getBase().get(0).setValue(org.hl7.fhir.r5.model.Enumerations.VersionIndependentResourceTypesAll.PATIENT);
    org.hl7.fhir.model.core.SearchParameter back = toR6(sp);
    assertEquals("Patient", back.getBaseList().get(0).getValue());
    assertFalse(back.getBaseList().get(0).hasExtension());
    assertEquals("http://example.org/Custom", back.getTargetList().get(0).getValue());

    org.hl7.fhir.r5.model.OperationDefinition od = toR5(r6("{\"resourceType\":\"OperationDefinition\",\"resource\":[\"http://example.org/Custom\"]}"));
    od.getResource().get(0).setValue(org.hl7.fhir.r5.model.Enumerations.VersionIndependentResourceTypesAll.PATIENT);
    org.hl7.fhir.model.core.OperationDefinition backOd = toR6(od);
    assertEquals("Patient", backOd.getResourceList().get(0).getValue());

    od = toR5(r6("{\"resourceType\":\"OperationDefinition\",\"parameter\":[{\"name\":\"p\",\"type\":\"http://example.org/Custom\"}]}"));
    assertEquals("http://example.org/Custom", ((org.hl7.fhir.model.core.OperationDefinition) toR6(od)).getParameterList().get(0).getType());
    od.getParameterFirstRep().setType(org.hl7.fhir.r5.model.Enumerations.FHIRTypes.STRING);
    backOd = toR6(od);
    assertEquals("string", backOd.getParameterList().get(0).getType());
  }

  @Test
  void testActorTypeEditedInR5() throws IOException {
    org.hl7.fhir.r5.model.ActorDefinition ad = toR5(r6("{\"resourceType\":\"ActorDefinition\",\"type\":\"collective\"}"));
    ad.getTypeElement().setValue(org.hl7.fhir.r5.model.Enumerations.ExampleScenarioActorType.PERSON);
    org.hl7.fhir.model.core.ActorDefinition back = toR6(ad);
    assertEquals("person", back.getType().toCode());
    assertFalse(back.getTypeElement().hasExtension());

    // an extension added to the code, through more than one conversion
    ad = toR5(r6("{\"resourceType\":\"ActorDefinition\",\"type\":\"collective\"}"));
    ad.getTypeElement().addExtension("http://example.org/e", new org.hl7.fhir.r5.model.StringType("e"));
    back = toR6(toR5(toR6(ad)));
    assertEquals("collective", back.getType().toCode());
    assertEquals(1, back.getTypeElement().getExtensionList().size());
    // and one of another type, next to a code
    ad = r5("{\"resourceType\":\"ActorDefinition\",\"type\":\"person\",\"_type\":{\"extension\":[{\"url\":\"" + X6 + "ActorDefinition.type\",\"valueString\":\"KEEPME\"}]}}");
    back = toR6(ad);
    assertEquals("person", back.getType().toCode());
    assertEquals(1, back.getTypeElement().getExtensionList().size());
  }

  @Test
  void testMeasureReportScoringEdited() throws IOException {
    for (String name : new String[] {"scoring", "improvementNotation"}) {
      // the report's own, of one without groups, and then a group with another
      org.hl7.fhir.model.core.MeasureReport r = toR6(r5("{\"resourceType\":\"MeasureReport\",\"" + name + "\":{\"text\":\"X\"}}"));
      r.addGroup().setProperty(name, new org.hl7.fhir.model.core.CodeableConcept().setText("Y"));
      assertEquals("Y", text5(toR5(r), name));
      // the groups' own, and then one for the report
      org.hl7.fhir.r5.model.MeasureReport m = toR5(r6("{\"resourceType\":\"MeasureReport\",\"group\":[{\"" + name + "\":{\"text\":\"X\"}},{\"" + name + "\":{\"text\":\"Y\"}}]}"));
      m.setProperty(name, new org.hl7.fhir.r5.model.CodeableConcept().setText("EDITED"));
      org.hl7.fhir.model.core.MeasureReport back = toR6(m);
      for (org.hl7.fhir.model.core.MeasureReport.MeasureReportGroupComponent g : back.getGroupList())
        assertEquals("EDITED", ((org.hl7.fhir.model.core.CodeableConcept) g.getChildByName(name).getValues().get(0)).getText());
    }
  }

  private static String text5(org.hl7.fhir.r5.model.Resource r, String name) {
    return ((org.hl7.fhir.r5.model.CodeableConcept) r.getChildByName(name).getValues().get(0)).getText();
  }

  @Test
  void testSopClassEditedInR6() throws IOException {
    org.hl7.fhir.model.core.ImagingSelection is = toR6(r5("{\"resourceType\":\"ImagingSelection\",\"instance\":[{\"uid\":\"1\",\"sopClass\":{\"system\":\"http://example.org/s\",\"code\":\"abc\"}}]}"));
    is.getInstanceList().get(0).getSopClassElement().addExtension("http://example.org/e", new org.hl7.fhir.model.core.StringType("e"));
    org.hl7.fhir.r5.model.ImagingSelection marked = toR5(is);
    assertEquals("http://example.org/s", marked.getInstanceFirstRep().getSopClass().getSystem());
    assertEquals(1, marked.getInstanceFirstRep().getSopClass().getCodeElement().getExtension().size());
    is.getInstanceList().get(0).getSopClassElement().getExtensionList().removeIf(e -> "http://example.org/e".equals(e.getUrl()));
    is.getInstanceList().get(0).getSopClassElement().setValue("urn:oid:9.9.9");
    org.hl7.fhir.r5.model.ImagingSelection back = toR5(is);
    assertEquals("urn:oid:9.9.9", back.getInstanceFirstRep().getSopClass().getCode());
    assertEquals("urn:ietf:rfc:3986", back.getInstanceFirstRep().getSopClass().getSystem());
    assertFalse(back.getInstanceFirstRep().getSopClass().getCodeElement().hasExtension());
  }

  @Test
  void testAccessionIdentifierEditedInR6() throws IOException {
    String json = "{\"resourceType\":\"Specimen\",\"identifier\":[{\"value\":\"I1\"}],\"accessionIdentifier\":{\"value\":\"A1\"}}";
    org.hl7.fhir.model.core.Specimen s = toR6(r5(json));
    s.getIdentifierList().get(1).setValue("A2");
    org.hl7.fhir.r5.model.Specimen back = toR5(s);
    assertEquals("A2", back.getAccessionIdentifier().getValue());
    assertFalse(back.getAccessionIdentifier().hasType());
    assertEquals(1, back.getIdentifier().size());

    s = toR6(r5(json));
    s.getIdentifierList().remove(1);
    back = toR5(s);
    assertFalse(back.hasAccessionIdentifier());
    assertEquals(1, back.getIdentifier().size());

    // one with its own type, next to another that has the type an accession identifier without one is given
    s = toR6(r5("{\"resourceType\":\"Specimen\",\"identifier\":[{\"type\":{\"coding\":[{\"system\":\"http://terminology.hl7.org/CodeSystem/v2-0203\",\"code\":\"ACSN\"}]},\"value\":\"I1\"}],"
      + "\"accessionIdentifier\":{\"type\":{\"text\":\"own\"},\"value\":\"A1\"}}"));
    s.getIdentifierList().get(1).setValue("A2");
    back = toR5(s);
    assertEquals("A2", back.getAccessionIdentifier().getValue());
    assertEquals("own", back.getAccessionIdentifier().getType().getText());
    assertEquals("I1", back.getIdentifierFirstRep().getValue());
    s.getIdentifierList().remove(1);
    back = toR5(s);
    assertFalse(back.hasAccessionIdentifier());
    assertEquals("I1", back.getIdentifierFirstRep().getValue());
  }

  // an id or extension added to a code, when the concept it was made from was kept
  @Test
  void testExtensionAddedToCode() throws IOException {
    org.hl7.fhir.r5.model.AllergyIntolerance ai = toR5(r6("{\"resourceType\":\"AllergyIntolerance\",\"category\":[{\"text\":\"mine\",\"coding\":["
      + "{\"system\":\"http://terminology.hl7.org/CodeSystem/allergy-intolerance-category\",\"code\":\"food\"}]}]}"));
    ai.getCategory().get(0).addExtension("http://example.org/e", new org.hl7.fhir.r5.model.StringType("e"));
    ai.getCategory().get(0).setId("i1");
    org.hl7.fhir.model.core.AllergyIntolerance back = toR6(ai);
    assertEquals("mine", back.getCategoryList().get(0).getText());
    assertEquals("i1", back.getCategoryList().get(0).getId());
    assertEquals(1, back.getCategoryList().get(0).getExtensionList().size());

    org.hl7.fhir.r5.model.DeviceMetric dm = toR5(r6("{\"resourceType\":\"DeviceMetric\",\"category\":{\"text\":\"mine\",\"coding\":["
      + "{\"system\":\"http://hl7.org/fhir/metric-category\",\"code\":\"measurement\"}]}}"));
    dm.getCategoryElement().addExtension("http://example.org/e", new org.hl7.fhir.r5.model.StringType("e"));
    org.hl7.fhir.model.core.DeviceMetric backDm = toR6(dm);
    assertEquals("mine", backDm.getCategory().getText());
    assertEquals(1, backDm.getCategory().getExtensionList().size());
  }

  @Test
  void testIdsAndExtensionsOfNarrowedElements() throws IOException {
    String e = "{\"id\":\"i1\",\"extension\":[" + MARK + "]}";
    for (String json : new String[] {
        "{\"resourceType\":\"Device\",\"name\":[{\"value\":\"n\",\"type\":{\"coding\":[{\"system\":\"http://hl7.org/fhir/device-nametype\",\"code\":\"user-friendly-name\",\"_code\":" + e + "}]}}]}",
        "{\"resourceType\":\"Device\",\"definition\":\"DeviceDefinition/1\",\"_definition\":" + e + "}",
        "{\"resourceType\":\"TestScript\",\"variable\":[{\"name\":\"v\",\"expression\":{\"language\":\"text/fhirpath\",\"expression\":\"x\",\"_expression\":" + e + "}}]}",
        "{\"resourceType\":\"Requirements\",\"actor\":[{\"id\":\"i1\",\"extension\":[" + MARK + "],\"reference\":\"http://example.org/a\",\"key\":\"k\"}]}"}) {
      org.hl7.fhir.model.core.Resource src = r6(json);
      org.hl7.fhir.model.core.Resource back = toR6(toR5(src));
      assertEquals(json6(src), json6(back));
    }
  }

  @Test
  void testExpressionEditedInR5() throws IOException {
    org.hl7.fhir.r5.model.TestScript t = toR5(r6("{\"resourceType\":\"TestScript\",\"variable\":[{\"name\":\"v\",\"expression\":{\"language\":\"text/fhirpath\",\"expression\":\"x\"}}]}"));
    assertEquals("x", t.getVariableFirstRep().getExpression());
    t.getVariableFirstRep().getExpressionElement().setValue("EDITED");
    org.hl7.fhir.model.testing.TestScript back = toR6(t);
    assertEquals("EDITED", back.getVariableList().get(0).getExpression().getExpression());
    assertFalse(back.getVariableList().get(0).getExpression().hasExtension());
  }

  private static String json6(org.hl7.fhir.model.core.Resource r) throws IOException {
    return new org.hl7.fhir.model.core.formats.JsonParser(ModelContext.fullCoreContext()).composeString(r);
  }

  // an extension the code can't be made from stays an extension, on a code too
  @Test
  void testCodeExtensionWithAnotherType() throws IOException {
    String cc = "\"valueCodeableConcept\":{\"text\":\"KEEPME\"}";
    for (String value : new String[] {cc, "\"valueString\":\"KEEPME\"", "\"valueCode\":\"KEEPME\""})
      for (String code : new String[] {"", "\"status\":\"active\","}) {
        org.hl7.fhir.model.core.Account a = toR6(r5("{\"resourceType\":\"Account\"," + code + "\"_status\":{\"extension\":[{\"url\":\"" + X6 + "Account.status\"," + value + "}]}}"));
        assertEquals(1, a.getStatusElement().getExtensionList().size(), value + code);
        assertEquals(!code.isEmpty(), CrossVersionElements50_N.codeOf(a.getStatusElement()) != null, value + code);
        org.hl7.fhir.r5.model.Account b = toR5(r6("{\"resourceType\":\"Account\"," + code + "\"_status\":{\"extension\":[{\"url\":\"" + X5 + "Account.status\"," + value + "}]}}"));
        assertEquals(1, b.getStatusElement().getExtension().size(), value + code);
        assertEquals(!code.isEmpty(), CrossVersionElements50_N.codeOf(b.getStatusElement()) != null, value + code);
      }
    org.hl7.fhir.r5.model.Library l = toR5(r6("{\"resourceType\":\"Library\",\"relatedArtifact\":[{\"type\":\"citation\",\"extension\":[{\"url\":\"" + X5 + "RelatedArtifact.publicationStatus\",\"valueCode\":\"KEEPME\"}]}]}"));
    assertEquals("KEEPME", l.getRelatedArtifactFirstRep().getExtensionString(X5 + "RelatedArtifact.publicationStatus"));
  }

  // an edit made to an element that still has the extension with what was kept
  @Test
  void testCodeEditedNextToItsExtension() throws IOException {
    org.hl7.fhir.r5.model.Enumeration<org.hl7.fhir.r5.model.Enumerations.PublicationStatus> r5 = CrossVersionElements50_N.toR5Code(
      new org.hl7.fhir.model.core.Enumeration<>(new org.hl7.fhir.model.core.Enumerations.PublicationStatusEnumFactory(), org.hl7.fhir.model.core.Enumerations.PublicationStatus.ACTIVE),
      with(new org.hl7.fhir.r5.model.Enumeration<>(new org.hl7.fhir.r5.model.Enumerations.PublicationStatusEnumFactory(), org.hl7.fhir.r5.model.Enumerations.PublicationStatus.ACTIVE), X5 + "Library.status", "draft"), "Library", "status");
    assertEquals("active", r5.getCode());
    assertFalse(r5.hasExtension());
    org.hl7.fhir.r5.model.Library src = new org.hl7.fhir.r5.model.Library();
    src.setStatus(org.hl7.fhir.r5.model.Enumerations.PublicationStatus.ACTIVE);
    with(src.getStatusElement(), X6 + "Library.status", "draft");
    org.hl7.fhir.model.core.Library back = toR6(src);
    assertEquals("active", back.getStatus().toCode());
    assertFalse(back.getStatusElement().hasExtension());
  }

  private static <T extends org.hl7.fhir.r5.model.Element> T with(T e, String url, String code) {
    e.addExtension(url, new org.hl7.fhir.r5.model.CodeType(code));
    return e;
  }

  // a choice with a value, and an extension with one R5 can't have: the value is the one that counts
  @Test
  void testChoiceGivenAValueInR5() throws IOException {
    org.hl7.fhir.r5.model.Observation o = r5("{\"resourceType\":\"Observation\",\"component\":[{\"code\":{\"text\":\"c\"},\"valueQuantity\":{\"value\":1},"
      + "\"extension\":[{\"url\":\"" + X6 + "Observation.component.value\",\"valueString\":\"old\"}]}]}");
    org.hl7.fhir.model.core.Observation back = toR6(o);
    assertTrue(back.getComponentList().get(0).getValue() instanceof org.hl7.fhir.model.core.Quantity);
  }

  @Test
  void testParameterFocusEditedInR6() throws IOException {
    org.hl7.fhir.model.core.ServiceRequest sr = toR6(r5("{\"resourceType\":\"ServiceRequest\",\"orderDetail\":[{\"parameterFocus\":{\"concept\":{\"text\":\"c\"},\"reference\":{\"reference\":\"Device/1\"}}}]}"));
    org.hl7.fhir.r5.model.ServiceRequest same = toR5(sr);
    assertEquals("Device/1", same.getOrderDetailFirstRep().getParameterFocus().getReference().getReference());
    assertEquals("c", same.getOrderDetailFirstRep().getParameterFocus().getConcept().getText());
    sr.getOrderDetailList().get(0).setParameterFocus(new org.hl7.fhir.model.core.CodeableConcept().setText("EDITED"));
    org.hl7.fhir.r5.model.ServiceRequest back = toR5(sr);
    assertEquals("EDITED", back.getOrderDetailFirstRep().getParameterFocus().getConcept().getText());
    assertFalse(back.getOrderDetailFirstRep().getParameterFocus().hasReference());
  }
}
