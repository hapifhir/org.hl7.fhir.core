package org.hl7.fhir.convertors.conv50_N;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Generic checks over the synthetic resources of {@link RoundTrip50_NSynthesiser}, for what the round trip cases can't
 * show:
 * <ul>
 *   <li>a converted resource that is edited before it's converted back: what an extension kept of the original must
 *     not replace, or bring back, an element that was changed or deleted</li>
 *   <li>an id and an extension on every element, which must stay in their element</li>
 * </ul>
 */
class EditedRoundTrip50_NTest {

  private static final int VARIANTS = 4;

  // Known losses: an id or extension on these elements, or on something in them, is lost, and nothing else. Most are carried
  // in an extension the convertor itself makes, with the value only; in Requirements it is the reference in the element. An element that keeps them must be taken off the list
  private static final Set<String> LOSE_IDS_R5 = Set.of(
    "Device.displayName", "Device.url", "DeviceAssociation.operation", "Measure.basis",
    "SpecimenDefinition.typeTested", "TestScript.origin", "TestScript.destination",
    "ValueSet.scope");
  private static final Set<String> LOSE_IDS_R6 = Set.of(
    "ArtifactAssessment.relatesTo", "AuditEvent.entity", "Claim.statusReason", "ClaimResponse.statusReason",
    "ClaimResponse.supportingInfo", "Composition.participant", "Composition.classification",
    "ConceptMap.allowedRelationship", "ConceptMap.group", "CoverageEligibilityRequest.statusReason",
    "CoverageEligibilityResponse.statusReason", "Device.udiCarrier", "Device.additive",
    "DeviceDefinition.url", "DeviceDefinition.version", "DeviceDefinition.name",
    "DeviceDefinition.title", "DeviceDefinition.status", "DeviceDefinition.publisher", "DeviceDefinition.purpose",
    "DeviceDefinition.copyright", "DeviceDefinition.copyrightLabel", "DeviceDefinition.udiDeviceIdentifier",
    "DeviceDefinition.packaging", "DeviceDefinition.additive", "DeviceMetric.status", "Encounter.businessStatus",
    "Evidence.classification", "Evidence.variableDefinition", "EvidenceVariable.citeAs",
    "ExplanationOfBenefit.statusReason", "Goal.acceptance", "Group.status", "Group.combinationMethod",
    "Measure.group", "Measure.supplementalData", "MeasureReport.group", "Medication.packageSize",
    "NutritionProduct.ingredientSummary", "OperationDefinition.synchronicity", "PaymentNotice.statusReason",
    "PaymentReconciliation.statusReason", "PlanDefinition.action", "PractitionerRole.display", "Provenance.why",
    "RequestOrchestration.action", "Requirements.imports", "Requirements.actor", "Requirements.statement",
    "ResearchStudy.citeAs", "ResearchStudy.recruitment", "Specimen.processing", "SpecimenDefinition.typeTested",
    "SubscriptionStatus.notificationEvent", "TerminologyCapabilities.implementation",
    "TerminologyCapabilities.codeSystem", "TerminologyCapabilities.supplements", "ValueSet.compose",
    "VisionPrescription.intent", "VisionPrescription.priority");

  // R5 DeviceAssociation.status holds R6's relationship, and R6's own status is in a 6.0 extension next to it. With the
  // R5 status deleted, the R6 status is still there, and becomes the R5 status
  private static final Set<String> COMES_BACK_IN_R5 = Set.of("DeviceAssociation.status");

  static List<String> r5Types() {
    return RoundTrip50_NSynthesiser.typesR5();
  }

  static List<String> r6Types() {
    return RoundTrip50_NSynthesiser.typesR6();
  }

  // R6 to R5, an element of the R5 resource changed or deleted, to R6 and to R5 again
  @ParameterizedTest(name = "{0}")
  @MethodSource("r6Types")
  void testEditedInR5(String type) {
    List<String> failures = new ArrayList<>();
    for (int v = 0; v < VARIANTS; v++) {
      org.hl7.fhir.r5.model.Resource converted = VersionConvertorFactory_50_N.convertResource(markRest(RoundTrip50_NSynthesiser.makeR6(type, v)));
      org.hl7.fhir.r5.model.Resource other = VersionConvertorFactory_50_N.convertResource(RoundTrip50_NSynthesiser.makeR6(type, v + 1));
      for (org.hl7.fhir.r5.model.Property p : converted.children()) {
        if (isBaseElement(p.getName()) || !p.hasValues())
          continue;
        for (boolean delete : new boolean[] {true, false}) {
          org.hl7.fhir.r5.model.Resource edited = converted.copy();
          for (org.hl7.fhir.r5.model.Base b : new ArrayList<>(edited.getChildByName(p.getName()).getValues()))
            edited.removeChild(p.getName(), b);
          if (edited.getChildByName(p.getName()).hasValues())
            clearField(edited, p.getName());
          assertFalse(edited.getChildByName(p.getName()).hasValues(), type + "." + p.getName());
          if (!delete)
            for (org.hl7.fhir.r5.model.Base b : other.getChildByName(p.getName()).getValues()) {
              org.hl7.fhir.r5.model.Base c = b.copy();
              strip(c);
              changeText(c);
              if (!c.isEmpty())
                edited.setProperty(p.getName(), c);
            }
          String expected = text(edited, p.getName());
          String actual;
          try {
            actual = text(VersionConvertorFactory_50_N.convertResource(VersionConvertorFactory_50_N.convertResource(edited)), p.getName());
          } catch (Exception e) {
            actual = stack(e);
          }
          if (!expected.equals(actual) && !(delete && COMES_BACK_IN_R5.contains(type + "." + p.getName())))
            failures.add(type + "." + p.getName() + " variant " + v + (delete ? " deleted" : " changed") + "\n  expected " + expected + "\n  actual   " + actual);
        }
      }
    }
    assertEquals("", String.join("\n", failures));
  }

  // R5 to R6, an element of the R6 resource changed or deleted, to R5 and to R6 again
  @ParameterizedTest(name = "{0}")
  @MethodSource("r5Types")
  void testEditedInR6(String type) {
    List<String> failures = new ArrayList<>();
    for (int v = 0; v < VARIANTS; v++) {
      org.hl7.fhir.model.core.Resource converted = VersionConvertorFactory_50_N.convertResource(markRest(RoundTrip50_NSynthesiser.makeR5(type, v)));
      org.hl7.fhir.model.core.Resource other = VersionConvertorFactory_50_N.convertResource(RoundTrip50_NSynthesiser.makeR5(type, v + 1));
      for (org.hl7.fhir.model.Property p : converted.getChildren()) {
        if (isBaseElement(p.getName()) || !p.hasValues())
          continue;
        for (boolean delete : new boolean[] {true, false}) {
          org.hl7.fhir.model.core.Resource edited = copy(converted);
          for (org.hl7.fhir.model.Base b : new ArrayList<>(edited.getChildByName(p.getName()).getValues()))
            edited.removeChild(p.getName(), b);
          if (edited.getChildByName(p.getName()).hasValues())
            clearField(edited, p.getName());
          assertFalse(edited.getChildByName(p.getName()).hasValues(), type + "." + p.getName());
          if (!delete)
            for (org.hl7.fhir.model.Base b : copy(other).getChildByName(p.getName()).getValues()) {
              strip(b);
              changeText(b);
              if (!b.isEmpty())
                edited.setProperty(p.getName(), b);
            }
          String expected = text(edited, p.getName());
          String actual;
          try {
            actual = text(VersionConvertorFactory_50_N.convertResource(VersionConvertorFactory_50_N.convertResource(edited)), p.getName());
          } catch (Exception e) {
            actual = stack(e);
          }
          if (!expected.equals(actual))
            failures.add(type + "." + p.getName() + " variant " + v + (delete ? " deleted" : " changed") + "\n  expected " + expected + "\n  actual   " + actual);
        }
      }
    }
    assertEquals("", String.join("\n", failures));
  }


  // As for testEditedInR5, with one string anywhere in the resource changed, and the extensions beside it left as they are
  @ParameterizedTest(name = "{0}")
  @MethodSource("r6Types")
  void testNestedEditInR5(String type) {
    Set<String> failures = new TreeSet<>();
    Set<String> done = new TreeSet<>(); // each path once, in the first variant that has it
    for (int v = 0; v < VARIANTS; v++) {
      org.hl7.fhir.r5.model.Resource converted = VersionConvertorFactory_50_N.convertResource(RoundTrip50_NSynthesiser.makeR6(type, v));
      List<String> paths = strings5(converted, type).stream().map(java.util.Map.Entry::getValue).collect(Collectors.toList());
      for (int i = 0; i < paths.size(); i++) {
        if (!done.add(paths.get(i)))
          continue;
        org.hl7.fhir.r5.model.Resource edited = converted.copy();
        java.util.Map.Entry<org.hl7.fhir.r5.model.StringType, String> e = strings5(edited, type).get(i);
        e.getKey().setValue(e.getKey().getValue() + " edited");
        String expected = all(edited);
        String actual;
        try {
          actual = all(VersionConvertorFactory_50_N.convertResource(VersionConvertorFactory_50_N.convertResource(edited)));
        } catch (Exception x) {
          actual = stack(x);
        }
        if (!expected.equals(actual))
          failures.add(e.getValue());
      }
    }
    assertEquals("", String.join("\n", failures));
  }

  // the strings of r with their paths, but not those in a cross-version extension
  private static List<java.util.Map.Entry<org.hl7.fhir.r5.model.StringType, String>> strings5(org.hl7.fhir.r5.model.Base b, String path) {
    List<java.util.Map.Entry<org.hl7.fhir.r5.model.StringType, String>> res = new ArrayList<>();
    if (b.getClass() == org.hl7.fhir.r5.model.StringType.class && b.hasPrimitiveValue())
      res.add(java.util.Map.entry((org.hl7.fhir.r5.model.StringType) b, path));
    for (org.hl7.fhir.r5.model.Property p : b.children())
      if (!isBaseElement(p.getName()) || !(b instanceof org.hl7.fhir.r5.model.Resource))
        for (org.hl7.fhir.r5.model.Base c : p.getValues())
          if (c != null && !(c instanceof org.hl7.fhir.r5.model.Extension))
            res.addAll(strings5(c, path + "." + p.getName().replace("[x]", "")));
    return res;
  }

  private static String all(org.hl7.fhir.r5.model.Resource r) {
    List<String> parts = new ArrayList<>();
    for (org.hl7.fhir.r5.model.Property p : r.children())
      if (!isBaseElement(p.getName()))
        parts.add(p.getName() + ": " + dump(p.getValues()));
    return String.join("\n", parts);
  }

  // As for testEditedInR6, with one string anywhere in the resource changed, and the extensions beside it left as they are
  @ParameterizedTest(name = "{0}")
  @MethodSource("r5Types")
  void testNestedEditInR6(String type) {
    Set<String> failures = new TreeSet<>();
    Set<String> done = new TreeSet<>(); // each path once, in the first variant that has it
    for (int v = 0; v < VARIANTS; v++) {
      org.hl7.fhir.model.core.Resource converted = VersionConvertorFactory_50_N.convertResource(RoundTrip50_NSynthesiser.makeR5(type, v));
      List<String> paths = strings6(converted, type).stream().map(java.util.Map.Entry::getValue).collect(Collectors.toList());
      for (int i = 0; i < paths.size(); i++) {
        if (!done.add(paths.get(i)))
          continue;
        org.hl7.fhir.model.core.Resource edited = copy(converted);
        java.util.Map.Entry<org.hl7.fhir.model.core.StringType, String> e = strings6(edited, type).get(i);
        e.getKey().setValue(e.getKey().getValue() + " edited");
        String expected = all(edited);
        String actual;
        try {
          actual = all(VersionConvertorFactory_50_N.convertResource(VersionConvertorFactory_50_N.convertResource(edited)));
        } catch (Exception x) {
          actual = stack(x);
        }
        if (!expected.equals(actual))
          failures.add(e.getValue());
      }
    }
    assertEquals("", String.join("\n", failures));
  }

  // the strings of r with their paths, but not those in a cross-version extension
  private static List<java.util.Map.Entry<org.hl7.fhir.model.core.StringType, String>> strings6(org.hl7.fhir.model.Base b, String path) {
    List<java.util.Map.Entry<org.hl7.fhir.model.core.StringType, String>> res = new ArrayList<>();
    if (b.getClass() == org.hl7.fhir.model.core.StringType.class && b.hasPrimitiveValue())
      res.add(java.util.Map.entry((org.hl7.fhir.model.core.StringType) b, path));
    for (org.hl7.fhir.model.Property p : b.getChildren())
      if (!isBaseElement(p.getName()) || !(b instanceof org.hl7.fhir.model.core.Resource))
        for (org.hl7.fhir.model.Base c : p.getValues())
          if (c != null && !(c instanceof org.hl7.fhir.model.core.Extension))
            res.addAll(strings6(c, path + "." + p.getName().replace("[x]", "")));
    return res;
  }

  private static String all(org.hl7.fhir.model.core.Resource r) {
    List<String> parts = new ArrayList<>();
    for (org.hl7.fhir.model.Property p : r.getChildren())
      if (!isBaseElement(p.getName()))
        parts.add(p.getName() + ": " + dump6(p.getValues()));
    return String.join("\n", parts);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("r5Types")
  void testIdsAndExtensionsR5(String type) {
    List<String> failures = new ArrayList<>();
    Set<String> lost = new TreeSet<>();
    for (int v = 0; v < VARIANTS; v++) {
      org.hl7.fhir.r5.model.Resource src = RoundTrip50_NSynthesiser.makeR5(type, v);
      decorate(src, new int[1]);
      org.hl7.fhir.r5.model.Resource back = VersionConvertorFactory_50_N.convertResource(VersionConvertorFactory_50_N.convertResource(src));
      for (org.hl7.fhir.r5.model.Property p : src.children()) {
        String expected = dump(p.getValues());
        String actual = dump(back.getChildByName(p.getName()).getValues());
        if (!expected.equals(actual))
          lost.add(type + "." + p.getName());
        if (LOSE_IDS_R5.contains(type + "." + p.getName())) {
          expected = withoutMarks(expected);
          actual = withoutMarks(actual);
        }
        if (!expected.equals(actual))
          failures.add(type + "." + p.getName() + " variant " + v + "\n  expected " + expected + "\n  actual   " + actual);
      }
    }
    assertEquals("", String.join("\n", failures));
    assertEquals(LOSE_IDS_R5.stream().filter(n -> n.startsWith(type + ".")).collect(Collectors.toCollection(TreeSet::new)), lost);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("r6Types")
  void testIdsAndExtensionsR6(String type) {
    List<String> failures = new ArrayList<>();
    Set<String> lost = new TreeSet<>();
    for (int v = 0; v < VARIANTS; v++) {
      org.hl7.fhir.model.core.Resource src = RoundTrip50_NSynthesiser.makeR6(type, v);
      decorate(src, new int[1]);
      org.hl7.fhir.model.core.Resource back = VersionConvertorFactory_50_N.convertResource(VersionConvertorFactory_50_N.convertResource(src));
      for (org.hl7.fhir.model.Property p : src.getChildren()) {
        String expected = dump6(p.getValues());
        String actual = dump6(back.getChildByName(p.getName()).getValues());
        if (!expected.equals(actual))
          lost.add(type + "." + p.getName());
        if (LOSE_IDS_R6.contains(type + "." + p.getName())) {
          expected = withoutMarks(expected);
          actual = withoutMarks(actual);
        }
        if (!expected.equals(actual))
          failures.add(type + "." + p.getName() + " variant " + v + "\n  expected " + expected + "\n  actual   " + actual);
      }
    }
    assertEquals("", String.join("\n", failures));
    assertEquals(LOSE_IDS_R6.stream().filter(n -> n.startsWith(type + ".")).collect(Collectors.toCollection(TreeSet::new)), lost);
  }

  private static org.hl7.fhir.model.core.Resource copy(org.hl7.fhir.model.core.Resource r) {
    return r.copy(java.util.EnumSet.noneOf(org.hl7.fhir.model.Base.CopyObjectOptions.class));
  }

  private static String stack(Exception e) {
    return e + " at " + java.util.Arrays.stream(e.getStackTrace()).limit(6).map(StackTraceElement::toString).collect(Collectors.joining(" < "));
  }

  // When the other version allows one value of a list, the others are in extensions, and if the one it has is deleted,
  // the next one takes its place. That is right: the extensions with the others are still there. So the second and later
  // values of every list are marked, and left out when a deleted or changed element is compared
  private static final String REST = "http://example.org/rest";

  private static org.hl7.fhir.r5.model.Resource markRest(org.hl7.fhir.r5.model.Resource r) {
    for (org.hl7.fhir.r5.model.Property p : r.children())
      if (!isBaseElement(p.getName()))
        for (org.hl7.fhir.r5.model.Base b : p.getValues().subList(Math.min(1, p.getValues().size()), p.getValues().size()))
          if (b instanceof org.hl7.fhir.r5.model.Element)
            ((org.hl7.fhir.r5.model.Element) b).addExtension(REST, new org.hl7.fhir.r5.model.BooleanType(true));
    return r;
  }

  private static org.hl7.fhir.model.core.Resource markRest(org.hl7.fhir.model.core.Resource r) {
    for (org.hl7.fhir.model.Property p : r.getChildren())
      if (!isBaseElement(p.getName()))
        for (org.hl7.fhir.model.Base b : p.getValues().subList(Math.min(1, p.getValues().size()), p.getValues().size()))
          if (b instanceof org.hl7.fhir.model.core.Element)
            ((org.hl7.fhir.model.core.Element) b).addExtension(REST, new org.hl7.fhir.model.core.BooleanType(true));
    return r;
  }

  private static boolean isRest(String dump) {
    return dump.contains(REST);
  }

  // the models' removeChild doesn't remove an element with one value when it is a code or a backbone element
  private static void clearField(Object resource, String name) {
    String field = name.replace("[x]", "");
    for (Class<?> c = resource.getClass(); c != null; c = c.getSuperclass())
      for (Field f : c.getDeclaredFields())
        if (f.getName().equals(field) || f.getName().equals(field + "_"))
          try {
            f.setAccessible(true);
            f.set(resource, null);
          } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
          }
  }

  private static boolean isBaseElement(String name) {
    return List.of("id", "meta", "implicitRules", "language", "text", "contained", "extension", "modifierExtension").contains(name);
  }

  private static boolean isCrossVersion(String url) {
    return url != null && url.matches("http://hl7\\.org/fhir/[56]\\.0/StructureDefinition/extension-.*");
  }

  // an id and an extension on every element that has a value
  private static void decorate(org.hl7.fhir.r5.model.Base b, int[] n) {
    for (org.hl7.fhir.r5.model.Property p : b.children())
      if (!isBaseElement(p.getName()))
        for (org.hl7.fhir.r5.model.Base c : p.getValues())
          decorate(c, n);
    if (b instanceof org.hl7.fhir.r5.model.Element) {
      ((org.hl7.fhir.r5.model.Element) b).setId("i" + n[0]);
      ((org.hl7.fhir.r5.model.Element) b).addExtension("http://example.org/e", new org.hl7.fhir.r5.model.StringType("e" + n[0]++));
    }
  }

  private static void decorate(org.hl7.fhir.model.Base b, int[] n) {
    for (org.hl7.fhir.model.Property p : b.getChildren())
      if (!isBaseElement(p.getName()))
        for (org.hl7.fhir.model.Base c : p.getValues())
          decorate(c, n);
    if (b instanceof org.hl7.fhir.model.core.Element) {
      ((org.hl7.fhir.model.core.Element) b).setId("i" + n[0]);
      ((org.hl7.fhir.model.core.Element) b).addExtension("http://example.org/e", new org.hl7.fhir.model.core.StringType("e" + n[0]++));
    }
  }

  // the text of values without what decorate added
  private static String withoutMarks(String dump) {
    String s = dump.replaceAll("id: i\\d+", "").replaceAll("extension: \\{url: \\{http://example\\.org/e\\}; value\\[x\\]: \\{e\\d+\\}\\}", "");
    // and without what that leaves empty
    for (String t = ""; !t.equals(s);) {
      t = s;
      s = s.replaceAll("\\{(; )+", "{").replaceAll("(; )+\\}", "}").replaceAll("(; ){2,}", "; ").replaceAll("(\\w+(\\[x\\])?: )?\\{\\}", "");
    }
    return s;
  }

  // take the cross-version extensions out: an edit is made without them
  private static void strip(org.hl7.fhir.r5.model.Base b) {
    if (b instanceof org.hl7.fhir.r5.model.Element)
      ((org.hl7.fhir.r5.model.Element) b).getExtension().removeIf(e -> isCrossVersion(e.getUrl()));
    for (org.hl7.fhir.r5.model.Property p : b.children())
      for (org.hl7.fhir.r5.model.Base c : p.getValues())
        strip(c);
  }

  private static void strip(org.hl7.fhir.model.Base b) {
    if (b instanceof org.hl7.fhir.model.core.Element)
      ((org.hl7.fhir.model.core.Element) b).getExtensionList().removeIf(e -> isCrossVersion(e.getUrl()));
    for (org.hl7.fhir.model.Property p : b.getChildren())
      for (org.hl7.fhir.model.Base c : p.getValues())
        strip(c);
  }

  // the synthetic strings are the same in every variant: make an edited value differ from the one it replaces
  private static void changeText(org.hl7.fhir.r5.model.Base b) {
    if (b.getClass() == org.hl7.fhir.r5.model.StringType.class && b.hasPrimitiveValue())
      ((org.hl7.fhir.r5.model.StringType) b).setValue(b.primitiveValue() + " edited");
    for (org.hl7.fhir.r5.model.Property p : b.children())
      for (org.hl7.fhir.r5.model.Base c : p.getValues())
        changeText(c);
  }

  private static void changeText(org.hl7.fhir.model.Base b) {
    if (b.getClass() == org.hl7.fhir.model.core.StringType.class && b.hasPrimitiveValue())
      ((org.hl7.fhir.model.core.StringType) b).setValue(b.primitiveValue() + " edited");
    for (org.hl7.fhir.model.Property p : b.getChildren())
      for (org.hl7.fhir.model.Base c : p.getValues())
        changeText(c);
  }

  private static String text(org.hl7.fhir.r5.model.Resource r, String name) {
    return dump(r.getChildByName(name).getValues().stream().filter(b -> !isRest(dump(b))).collect(Collectors.toList()));
  }

  private static String text(org.hl7.fhir.model.core.Resource r, String name) {
    return dump6(r.getChildByName(name).getValues().stream().filter(b -> !isRest(dump(b))).collect(Collectors.toList()));
  }

  // the values as text, without the cross-version extensions and what is empty
  private static String dump(List<? extends org.hl7.fhir.r5.model.Base> values) {
    return values.stream().map(EditedRoundTrip50_NTest::dump).filter(s -> !s.isEmpty()).collect(Collectors.joining(", "));
  }

  private static String dump(org.hl7.fhir.r5.model.Base b) {
    if (b == null || b instanceof org.hl7.fhir.r5.model.Extension && isCrossVersion(((org.hl7.fhir.r5.model.Extension) b).getUrl()))
      return "";
    List<String> parts = new ArrayList<>();
    if (b instanceof org.hl7.fhir.r5.model.Element && ((org.hl7.fhir.r5.model.Element) b).hasId())
      parts.add("id: " + ((org.hl7.fhir.r5.model.Element) b).getId());
    if (b.isPrimitive() && b.hasPrimitiveValue())
      parts.add(b.primitiveValue());
    for (org.hl7.fhir.r5.model.Property p : b.children()) {
      String s = "id".equals(p.getName()) ? "" : dump(p.getValues());
      if (!s.isEmpty())
        parts.add(p.getName() + ": " + s);
    }
    return parts.isEmpty() ? "" : "{" + String.join("; ", parts) + "}";
  }

  private static String dump6(List<? extends org.hl7.fhir.model.Base> values) {
    return values.stream().map(EditedRoundTrip50_NTest::dump).filter(s -> !s.isEmpty()).collect(Collectors.joining(", "));
  }

  private static String dump(org.hl7.fhir.model.Base b) {
    if (b == null || b instanceof org.hl7.fhir.model.core.Extension && isCrossVersion(((org.hl7.fhir.model.core.Extension) b).getUrl()))
      return "";
    List<String> parts = new ArrayList<>();
    if (b instanceof org.hl7.fhir.model.core.Element && ((org.hl7.fhir.model.core.Element) b).hasId())
      parts.add("id: " + ((org.hl7.fhir.model.core.Element) b).getId());
    if (b.isPrimitive() && b.hasPrimitiveValue())
      parts.add(b.primitiveValue());
    for (org.hl7.fhir.model.Property p : b.getChildren()) {
      String s = "id".equals(p.getName()) ? "" : dump6(p.getValues());
      if (!s.isEmpty())
        parts.add(p.getName() + ": " + s);
    }
    return parts.isEmpty() ? "" : "{" + String.join("; ", parts) + "}";
  }
}
