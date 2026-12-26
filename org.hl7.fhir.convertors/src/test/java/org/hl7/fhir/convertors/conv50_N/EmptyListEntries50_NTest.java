package org.hl7.fhir.convertors.conv50_N;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A repeating code element with an empty entry (no value, no id, no extensions) must not produce a null or empty
 * entry in the converted list. Each case converts a list of [empty entry, real entry] and expects only the real
 * entry to come out.
 */
class EmptyListEntries50_NTest {

  private static <T extends Enum<?>> org.hl7.fhir.r5.model.Enumeration<T> r5Code(org.hl7.fhir.r5.model.EnumFactory<T> factory, T value) {
    org.hl7.fhir.r5.model.Enumeration<T> e = new org.hl7.fhir.r5.model.Enumeration<>(factory);
    if (value != null)
      e.setValue(value);
    return e;
  }

  private static <T extends Enum<?>> org.hl7.fhir.model.core.Enumeration<T> r6Code(org.hl7.fhir.model.core.EnumFactory<T> factory, T value) {
    org.hl7.fhir.model.core.Enumeration<T> e = new org.hl7.fhir.model.core.Enumeration<>(factory);
    if (value != null)
      e.setValue(value);
    return e;
  }

  // ---- Timing.repeat.when

  private static List<?> timingWhenToR6() {
    org.hl7.fhir.r5.model.Timing src = new org.hl7.fhir.r5.model.Timing();
    org.hl7.fhir.r5.model.Timing.EventTimingEnumFactory f = new org.hl7.fhir.r5.model.Timing.EventTimingEnumFactory();
    src.getRepeat().getWhen().add(r5Code(f, null));
    src.getRepeat().getWhen().add(r5Code(f, org.hl7.fhir.r5.model.Timing.EventTiming.MORN));
    return ((org.hl7.fhir.model.core.Timing) VersionConvertorFactory_50_N.convertType(src)).getRepeat().getWhenList();
  }

  private static List<?> timingWhenToR5() {
    org.hl7.fhir.model.core.Timing src = new org.hl7.fhir.model.core.Timing();
    org.hl7.fhir.model.core.Timing.TimingRepeatComponent repeat = new org.hl7.fhir.model.core.Timing.TimingRepeatComponent();
    src.setRepeat(repeat);
    org.hl7.fhir.model.core.Timing.EventTimingEnumFactory f = new org.hl7.fhir.model.core.Timing.EventTimingEnumFactory();
    repeat.getWhenList().add(r6Code(f, null));
    repeat.getWhenList().add(r6Code(f, org.hl7.fhir.model.core.Timing.EventTiming.MORN));
    return ((org.hl7.fhir.r5.model.Timing) VersionConvertorFactory_50_N.convertType(src)).getRepeat().getWhen();
  }

  // ---- SearchParameter.modifier

  private static List<?> searchParameterModifierToR6() {
    org.hl7.fhir.r5.model.SearchParameter src = new org.hl7.fhir.r5.model.SearchParameter();
    src.setId("example");
    org.hl7.fhir.r5.model.Enumerations.SearchModifierCodeEnumFactory f = new org.hl7.fhir.r5.model.Enumerations.SearchModifierCodeEnumFactory();
    src.getModifier().add(r5Code(f, null));
    src.getModifier().add(r5Code(f, org.hl7.fhir.r5.model.Enumerations.SearchModifierCode.MISSING));
    return ((org.hl7.fhir.model.core.SearchParameter) VersionConvertorFactory_50_N.convertResource(src)).getModifierList();
  }

  private static List<?> searchParameterModifierToR5() {
    org.hl7.fhir.model.core.SearchParameter src = new org.hl7.fhir.model.core.SearchParameter();
    src.setId("example");
    org.hl7.fhir.model.core.SearchParameter.SearchModifierAllCodesEnumFactory f = new org.hl7.fhir.model.core.SearchParameter.SearchModifierAllCodesEnumFactory();
    src.getModifierList().add(r6Code(f, null));
    src.getModifierList().add(r6Code(f, org.hl7.fhir.model.core.SearchParameter.SearchModifierAllCodes.MISSING));
    return ((org.hl7.fhir.r5.model.SearchParameter) VersionConvertorFactory_50_N.convertResource(src)).getModifier();
  }

  // ---- ElementDefinition.representation and ElementDefinition.type.aggregation

  private static List<?> elementRepresentationToR6() {
    org.hl7.fhir.r5.model.ElementDefinition src = new org.hl7.fhir.r5.model.ElementDefinition();
    src.setPath("Patient.id");
    org.hl7.fhir.r5.model.ElementDefinition.PropertyRepresentationEnumFactory f = new org.hl7.fhir.r5.model.ElementDefinition.PropertyRepresentationEnumFactory();
    src.getRepresentation().add(r5Code(f, null));
    src.getRepresentation().add(r5Code(f, org.hl7.fhir.r5.model.ElementDefinition.PropertyRepresentation.XMLATTR));
    return ((org.hl7.fhir.model.core.ElementDefinition) VersionConvertorFactory_50_N.convertType(src)).getRepresentationList();
  }

  private static List<?> elementRepresentationToR5() {
    org.hl7.fhir.model.core.ElementDefinition src = new org.hl7.fhir.model.core.ElementDefinition();
    src.setPath("Patient.id");
    org.hl7.fhir.model.core.ElementDefinition.PropertyRepresentationEnumFactory f = new org.hl7.fhir.model.core.ElementDefinition.PropertyRepresentationEnumFactory();
    src.getRepresentationList().add(r6Code(f, null));
    src.getRepresentationList().add(r6Code(f, org.hl7.fhir.model.core.ElementDefinition.PropertyRepresentation.XMLATTR));
    return ((org.hl7.fhir.r5.model.ElementDefinition) VersionConvertorFactory_50_N.convertType(src)).getRepresentation();
  }

  private static List<?> elementTypeAggregationToR6() {
    org.hl7.fhir.r5.model.ElementDefinition src = new org.hl7.fhir.r5.model.ElementDefinition();
    src.setPath("Patient.managingOrganization");
    org.hl7.fhir.r5.model.ElementDefinition.TypeRefComponent type = src.addType().setCode("Reference");
    org.hl7.fhir.r5.model.ElementDefinition.AggregationModeEnumFactory f = new org.hl7.fhir.r5.model.ElementDefinition.AggregationModeEnumFactory();
    type.getAggregation().add(r5Code(f, null));
    type.getAggregation().add(r5Code(f, org.hl7.fhir.r5.model.ElementDefinition.AggregationMode.BUNDLED));
    return ((org.hl7.fhir.model.core.ElementDefinition) VersionConvertorFactory_50_N.convertType(src)).getTypeList().get(0).getAggregationList();
  }

  private static List<?> elementTypeAggregationToR5() {
    org.hl7.fhir.model.core.ElementDefinition src = new org.hl7.fhir.model.core.ElementDefinition();
    src.setPath("Patient.managingOrganization");
    org.hl7.fhir.model.core.ElementDefinition.TypeRefComponent type = src.addType();
    type.setCode("Reference");
    org.hl7.fhir.model.core.ElementDefinition.AggregationModeEnumFactory f = new org.hl7.fhir.model.core.ElementDefinition.AggregationModeEnumFactory();
    type.getAggregationList().add(r6Code(f, null));
    type.getAggregationList().add(r6Code(f, org.hl7.fhir.model.core.ElementDefinition.AggregationMode.BUNDLED));
    return ((org.hl7.fhir.r5.model.ElementDefinition) VersionConvertorFactory_50_N.convertType(src)).getType().get(0).getAggregation();
  }

  // ---- CoverageEligibilityRequest.purpose (a resource-level list)

  private static List<?> eligibilityPurposeToR6() {
    org.hl7.fhir.r5.model.CoverageEligibilityRequest src = new org.hl7.fhir.r5.model.CoverageEligibilityRequest();
    src.setId("example");
    org.hl7.fhir.r5.model.CoverageEligibilityRequest.EligibilityRequestPurposeEnumFactory f = new org.hl7.fhir.r5.model.CoverageEligibilityRequest.EligibilityRequestPurposeEnumFactory();
    src.getPurpose().add(r5Code(f, null));
    src.getPurpose().add(r5Code(f, org.hl7.fhir.r5.model.CoverageEligibilityRequest.EligibilityRequestPurpose.BENEFITS));
    return ((org.hl7.fhir.model.core.CoverageEligibilityRequest) VersionConvertorFactory_50_N.convertResource(src)).getPurposeList();
  }

  private static List<?> eligibilityPurposeToR5() {
    org.hl7.fhir.model.core.CoverageEligibilityRequest src = new org.hl7.fhir.model.core.CoverageEligibilityRequest();
    src.setId("example");
    org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurposeEnumFactory f = new org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurposeEnumFactory();
    src.getPurposeList().add(r6Code(f, null));
    src.getPurposeList().add(r6Code(f, org.hl7.fhir.model.core.CoverageEligibilityRequest.EligibilityRequestPurpose.BENEFITS));
    return ((org.hl7.fhir.r5.model.CoverageEligibilityRequest) VersionConvertorFactory_50_N.convertResource(src)).getPurpose();
  }

  // ---- CapabilityStatement.patchFormat (a code in R5, an enumeration in R6) and rest.resource.referencePolicy

  private static List<?> patchFormatToR6() {
    org.hl7.fhir.r5.model.CapabilityStatement src = new org.hl7.fhir.r5.model.CapabilityStatement();
    src.setId("example");
    src.getPatchFormat().add(new org.hl7.fhir.r5.model.CodeType());
    src.getPatchFormat().add(new org.hl7.fhir.r5.model.CodeType("application/json-patch+json"));
    return ((org.hl7.fhir.model.core.CapabilityStatement) VersionConvertorFactory_50_N.convertResource(src)).getPatchFormatList();
  }

  private static List<?> patchFormatToR5() {
    org.hl7.fhir.model.core.CapabilityStatement src = new org.hl7.fhir.model.core.CapabilityStatement();
    src.setId("example");
    org.hl7.fhir.model.core.CapabilityStatement.PatchMimeTypesEnumFactory f = new org.hl7.fhir.model.core.CapabilityStatement.PatchMimeTypesEnumFactory();
    src.getPatchFormatList().add(r6Code(f, null));
    src.getPatchFormatList().add(r6Code(f, org.hl7.fhir.model.core.CapabilityStatement.PatchMimeTypes.APPLICATION_JSONPATCHJSON));
    return ((org.hl7.fhir.r5.model.CapabilityStatement) VersionConvertorFactory_50_N.convertResource(src)).getPatchFormat();
  }

  private static List<?> referencePolicyToR6() {
    org.hl7.fhir.r5.model.CapabilityStatement src = new org.hl7.fhir.r5.model.CapabilityStatement();
    src.setId("example");
    org.hl7.fhir.r5.model.CapabilityStatement.CapabilityStatementRestResourceComponent res = src.addRest().addResource();
    res.setType("Patient");
    org.hl7.fhir.r5.model.CapabilityStatement.ReferenceHandlingPolicyEnumFactory f = new org.hl7.fhir.r5.model.CapabilityStatement.ReferenceHandlingPolicyEnumFactory();
    res.getReferencePolicy().add(r5Code(f, null));
    res.getReferencePolicy().add(r5Code(f, org.hl7.fhir.r5.model.CapabilityStatement.ReferenceHandlingPolicy.LITERAL));
    return ((org.hl7.fhir.model.core.CapabilityStatement) VersionConvertorFactory_50_N.convertResource(src))
      .getRestList().get(0).getResourceList().get(0).getReferencePolicyList();
  }

  private static List<?> referencePolicyToR5() {
    org.hl7.fhir.model.core.CapabilityStatement src = new org.hl7.fhir.model.core.CapabilityStatement();
    src.setId("example");
    org.hl7.fhir.model.core.CapabilityStatement.CapabilityStatementRestResourceComponent res = src.addRest().addResource();
    res.setType("Patient");
    org.hl7.fhir.model.core.CapabilityStatement.ReferenceHandlingPolicyEnumFactory f = new org.hl7.fhir.model.core.CapabilityStatement.ReferenceHandlingPolicyEnumFactory();
    res.getReferencePolicyList().add(r6Code(f, null));
    res.getReferencePolicyList().add(r6Code(f, org.hl7.fhir.model.core.CapabilityStatement.ReferenceHandlingPolicy.LITERAL));
    return ((org.hl7.fhir.r5.model.CapabilityStatement) VersionConvertorFactory_50_N.convertResource(src))
      .getRest().get(0).getResource().get(0).getReferencePolicy();
  }

  private static Named<Supplier<List<?>>> named(String name, Supplier<List<?>> conversion) {
    return Named.of(name, conversion);
  }

  static Stream<Named<Supplier<List<?>>>> conversions() {
    return Stream.of(
      named("Timing.repeat.when R5 -> R6", EmptyListEntries50_NTest::timingWhenToR6),
      named("Timing.repeat.when R6 -> R5", EmptyListEntries50_NTest::timingWhenToR5),
      named("SearchParameter.modifier R5 -> R6", EmptyListEntries50_NTest::searchParameterModifierToR6),
      named("SearchParameter.modifier R6 -> R5", EmptyListEntries50_NTest::searchParameterModifierToR5),
      named("ElementDefinition.representation R5 -> R6", EmptyListEntries50_NTest::elementRepresentationToR6),
      named("ElementDefinition.representation R6 -> R5", EmptyListEntries50_NTest::elementRepresentationToR5),
      named("ElementDefinition.type.aggregation R5 -> R6", EmptyListEntries50_NTest::elementTypeAggregationToR6),
      named("ElementDefinition.type.aggregation R6 -> R5", EmptyListEntries50_NTest::elementTypeAggregationToR5),
      named("CoverageEligibilityRequest.purpose R5 -> R6", EmptyListEntries50_NTest::eligibilityPurposeToR6),
      named("CoverageEligibilityRequest.purpose R6 -> R5", EmptyListEntries50_NTest::eligibilityPurposeToR5),
      named("CapabilityStatement.patchFormat R5 -> R6", EmptyListEntries50_NTest::patchFormatToR6),
      named("CapabilityStatement.patchFormat R6 -> R5", EmptyListEntries50_NTest::patchFormatToR5),
      named("CapabilityStatement.rest.resource.referencePolicy R5 -> R6", EmptyListEntries50_NTest::referencePolicyToR6),
      named("CapabilityStatement.rest.resource.referencePolicy R6 -> R5", EmptyListEntries50_NTest::referencePolicyToR5)
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("conversions")
  void testEmptyEntryIsNotConverted(Supplier<List<?>> conversion) {
    List<?> converted = conversion.get();
    assertEquals(1, converted.size(), "only the entry with a value should be converted");
    Object entry = converted.get(0);
    assertNotNull(entry, "no null entry should be added");
    assertFalse(((org.hl7.fhir.instance.model.api.IBase) entry).isEmpty(), "no empty entry should be added");
  }
}
