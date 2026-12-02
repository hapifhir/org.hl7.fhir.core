package org.hl7.fhir.convertors.conv50_N.datatypes50_N.special50_N;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.hl7.fhir.convertors.context.ConversionContext50_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.Property;

/**
 * Carries R6 elements that R5 doesn't have in extensions, and back again, generically (by element name, using
 * the R6 model's properties). The extension url is the cross-version extension for the element
 * (http://hl7.org/fhir/[version]/StructureDefinition/extension-[Type].[element]), except where R5 already has a
 * core extension with the same meaning and type, which is used instead (see {@link #R5_CORE_EXTENSIONS})
 * <p>
 * Values whose type R5 doesn't have are carried as complex extensions by {@link CrossVersionDatatype50_N}
 */
public class CrossVersionElements50_N {

  /**
   * The metadata elements that R5 added to the canonical resources that didn't have them in R5
   * (CodeSystem, ValueSet, ConceptMap, NamingSystem...)
   */
  public static final String[] R5_METADATA = {"approvalDate", "lastReviewDate", "effectivePeriod", "topic", "author",
    "editor", "reviewer", "endorser", "relatedArtifact", "copyrightLabel"};

  /**
   * R5 core extensions that are exactly the R6 element (same meaning, same type)
   */
  public static final Map<String, String> R5_CORE_EXTENSIONS = Map.of();

  public static String url(String type, String version, String name) {
    // the R5 core extensions are for resource level elements (from R5)
    String core = "6.0".equals(version) && !type.contains(".") ? R5_CORE_EXTENSIONS.get(name) : null;
    return core != null ? core : "http://hl7.org/fhir/" + version + "/StructureDefinition/extension-" + type + "." + name;
  }

  /**
   * @return the extension urls for the named elements - for the ignore list when copying the R5 extensions
   */
  public static String[] urls(String type, String version, String[] names, String... others) {
    List<String> res = new ArrayList<>();
    for (String n : names) {
      res.add(url(type, version, n));
    }
    for (String o : others) {
      res.add(o);
    }
    return res.toArray(new String[0]);
  }

  /**
   * R6 to R5: add the values of the named elements of src to extensions (the list from the R5 target's getExtension())
   */
  public static void elementsToExtensions(Base src, List<org.hl7.fhir.r5.model.Extension> extensions, String version, String... names) throws FHIRException {
    elementsToExtensionsForPath(src, src.fhirType(), extensions, version, names);
  }

  /**
   * As for {@link #elementsToExtensions}, where the element's path isn't its fhirType() (e.g. ConceptMap
   * target.product, which reuses the dependsOn type)
   */
  public static void elementsToExtensionsForPath(Base src, String path, List<org.hl7.fhir.r5.model.Extension> extensions, String version, String... names) throws FHIRException {
    for (String name : names) {
      Property p = src.getChildByName(name);
      if (p == null) {
        throw new FHIRException("Unknown element " + src.fhirType() + "." + name);
      }
      String url = url(path, version, name);
      for (Base v : p.getValues())
        addR5Extension(extensions, url, v);
    }
  }

  private static void addR5Extension(List<org.hl7.fhir.r5.model.Extension> extensions, String url, Base v) throws FHIRException {
    if (v.isEmpty()) {
      // an empty element (e.g. one a getXElement() call made) has nothing to carry: an extension for it would have no
      // value, and be invalid
      return;
    }
    if (v instanceof org.hl7.fhir.model.core.Enumeration) {
      org.hl7.fhir.r5.model.CodeType code = new org.hl7.fhir.r5.model.CodeType(v.primitiveValue());
      ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement((org.hl7.fhir.model.core.Element) v, code);
      extensions.add(new org.hl7.fhir.r5.model.Extension(url, code));
    } else if (CrossVersionDatatype50_N.isR5Type(v)) {
      extensions.add(new org.hl7.fhir.r5.model.Extension(url, ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.model.core.DataType) v)));
    } else if (v.isPrimitive()) {
      // a primitive type R5 doesn't have (integer64): a string, marked with the R6 type
      org.hl7.fhir.r5.model.StringType str = new org.hl7.fhir.r5.model.StringType(v.primitiveValue());
      ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement((org.hl7.fhir.model.core.Element) v, str);
      str.addExtension(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE, new org.hl7.fhir.r5.model.CodeType(v.fhirType()));
      extensions.add(new org.hl7.fhir.r5.model.Extension(url, str));
    } else {
      org.hl7.fhir.r5.model.Extension ext = CrossVersionDatatype50_N.convertToExtension(url, v);
      // a data type R5 doesn't have (e.g. CodeableReference): the element might be a choice, so the type is recorded
      if (!v.fhirType().contains("."))
        ext.addExtension(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE, new org.hl7.fhir.r5.model.CodeType(v.fhirType()));
      extensions.add(ext);
    }
  }

  /**
   * R6 to R5 for an element R6 allows more of than R5 does: the caller puts the first value in the R5 element, and this
   * puts the rest in cross-version extensions (6.0)
   */
  public static void extraValuesToR5(Base src, String name, List<org.hl7.fhir.r5.model.Extension> tgtExtensions) throws FHIRException {
    valuesToR5(src, name, 1, tgtExtensions);
  }

  /**
   * As for {@link #extraValuesToR5}, for the values from index from on
   */
  public static void valuesToR5(Base src, String name, int from, List<org.hl7.fhir.r5.model.Extension> tgtExtensions) throws FHIRException {
    Property p = src.getChildByName(name);
    if (p == null || p.getValues().size() <= from)
      return;
    String path = src.fhirType();
    String url = url(path, "6.0", name);
    for (Base v : p.getValues().subList(from, p.getValues().size()))
      addR5Extension(tgtExtensions, url, v);
  }

  /**
   * R5 to R6: the reverse of {@link #extraValuesToR5} (call after the R5 element's value has been added)
   */
  public static void extraValuesToR6(List<org.hl7.fhir.r5.model.Extension> srcExtensions, Base tgt, String name, List<org.hl7.fhir.model.core.Extension> tgtExtensions) throws FHIRException {
    String path = tgt.fhirType();
    String version = "6.0";
    String url = url(path, version, name);
    extensionsToElementsForPath(srcExtensions, tgt, path, version, name);
    tgtExtensions.removeIf(e -> url.equals(e.getUrl()));
  }

  /**
   * R5 to R6: set the named elements of tgt from the extensions (the R5 source's getExtension()). The caller
   * should also leave these extensions out when it copies the rest (see {@link #urls})
   */
  public static void extensionsToElements(List<org.hl7.fhir.r5.model.Extension> extensions, Base tgt, String version, String... names) throws FHIRException {
    extensionsToElementsForPath(extensions, tgt, tgt.fhirType(), version, names);
  }

  /**
   * As for {@link #extensionsToElements}, where the element's path isn't its fhirType()
   */
  public static void extensionsToElementsForPath(List<org.hl7.fhir.r5.model.Extension> extensions, Base tgt, String path, String version, String... names) throws FHIRException {
    for (String name : names) {
      Property p = tgt.getChildByName(name);
      if (p == null) {
        throw new FHIRException("Unknown element " + tgt.fhirType() + "." + name);
      }
      String url = url(path, version, name);
      for (org.hl7.fhir.r5.model.Extension ext : extensions) {
        if (url.equals(ext.getUrl())) {
          String type = ext.hasValue() ? ext.getValue().getExtensionString(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE)
            : ext.getExtensionString(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE);
          if (ext.hasValue() && type != null) {
            // a primitive type R5 doesn't have (see addR5Extension)
            org.hl7.fhir.model.core.DataType v = (org.hl7.fhir.model.core.DataType) org.hl7.fhir.model.core.ResourceFactory.createType(type);
            ((org.hl7.fhir.model.core.PrimitiveType<?>) v).setValueAsString(ext.getValue().primitiveValue());
            tgt.setProperty(p.getName(), v);
          } else if (ext.hasValue()) {
            tgt.setProperty(p.getName(), ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(ext.getValue()));
          } else if (type != null) {
            // a data type R5 doesn't have (see addR5Extension)
            org.hl7.fhir.model.core.DataType v = (org.hl7.fhir.model.core.DataType) org.hl7.fhir.model.core.ResourceFactory.createType(type);
            CrossVersionDatatype50_N.populateDatatype(ext, v, org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE);
            tgt.setProperty(p.getName(), v);
          } else {
            CrossVersionDatatype50_N.populateDatatype(ext, CrossVersionDatatype50_N.addChild(tgt, name));
          }
        }
      }
    }
  }

  /**
   * R6 to R5: every element of src that R5 doesn't have (tgt has no element of that name) goes in a cross-version
   * extension on tgt: 6.0. handled: the R6-only elements the caller deals with
   * itself (e.g. ones it maps to a renamed R5 element). An extension that's already there isn't added again
   */
  public static void newElementsToR5(Base src, org.hl7.fhir.r5.model.Base tgt, List<org.hl7.fhir.r5.model.Extension> tgtExtensions, String... handled) throws FHIRException {
    if (src instanceof org.hl7.fhir.model.core.Extension)
      return;
    String path = src.fhirType();
    for (Property p : src.getChildren()) {
      String name = p.getName().replace("[x]", "");
      if (!p.hasValues() || org.hl7.fhir.utilities.Utilities.existsInList(name, handled) || isBaseElement(name) || isHandled(path, name) || r5Child(tgt, name) != null)
        continue;
      if ("versionAlgorithm".equals(name)) {
        // all the canonical resources use the same extension for this
        if (tgtExtensions.stream().noneMatch(e -> org.hl7.fhir.convertors.VersionConvertorConstants.EXT_VERSION_ALGORITHM.equals(e.getUrl())))
          tgtExtensions.add(new org.hl7.fhir.r5.model.Extension(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_VERSION_ALGORITHM,
            ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.model.core.DataType) p.getValues().get(0))));
        continue;
      }
      String version = "6.0";
      String u = url(path, version, name);
      if (tgtExtensions.stream().noneMatch(e -> u.equals(e.getUrl())))
        elementsToExtensionsForPath(src, path, tgtExtensions, version, name);
    }
  }

  /**
   * R5 to R6: the reverse of {@link #newElementsToR5}. Call after the extensions have been copied: the extensions for
   * tgt's own elements (not its descendants) that tgt doesn't already have a value for become elements, and are removed
   * from tgtExtensions
   */
  public static void newElementsToR6(List<org.hl7.fhir.r5.model.Extension> srcExtensions, Base tgt, List<org.hl7.fhir.model.core.Extension> tgtExtensions) throws FHIRException {
    String path = tgt.fhirType();
    Property va = tgt.getChildByName("versionAlgorithm");
    if (va != null) {
      for (org.hl7.fhir.r5.model.Extension ext : srcExtensions)
        if (org.hl7.fhir.convertors.VersionConvertorConstants.EXT_VERSION_ALGORITHM.equals(ext.getUrl()) && ext.hasValue() && !va.hasValues())
          tgt.setProperty("versionAlgorithm[x]", ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(ext.getValue()));
      tgtExtensions.removeIf(e -> org.hl7.fhir.convertors.VersionConvertorConstants.EXT_VERSION_ALGORITHM.equals(e.getUrl()));
    }
    for (String version : new String[] {"6.0"}) {
      String prefix = "http://hl7.org/fhir/" + version + "/StructureDefinition/extension-" + path + ".";
      java.util.Set<String> names = new java.util.LinkedHashSet<>();
      for (org.hl7.fhir.r5.model.Extension ext : srcExtensions)
        if (ext.getUrl() != null && ext.getUrl().startsWith(prefix) && !ext.getUrl().substring(prefix.length()).contains("."))
          names.add(ext.getUrl().substring(prefix.length()));
      // and the R5 core extensions that url() uses instead
      if ("6.0".equals(version) && !path.contains("."))
        for (Map.Entry<String, String> e : R5_CORE_EXTENSIONS.entrySet())
          if (srcExtensions.stream().anyMatch(x -> e.getValue().equals(x.getUrl())))
            names.add(e.getKey());
      for (String name : names) {
        Property p = tgt.getChildByName(name);
        if (p == null || isHandled(path, name))
          continue;
        // if something else already set the element, the extension is just a copy of it
        if (!p.hasValues())
          extensionsToElementsForPath(srcExtensions, tgt, path, version, name);
        String u = url(path, version, name);
        tgtExtensions.removeIf(e -> u.equals(e.getUrl()));
      }
    }
  }

  /**
   * R5 to R6, generically, for one element or resource: every element of src that R6 doesn't have (tgt's model has
   * no element of that name) goes in a 5.0 cross-version extension on tgt; and the 6.0 extensions on src (R6 elements
   * an earlier R6 to R5 conversion carried) become tgt's elements again. Called by the copy methods, so every
   * convertor gets it; an element a convertor maps itself (a renamed one) is listed in {@link #HANDLED}
   */
  public static void carryToR6(org.hl7.fhir.r5.model.Base src, Base tgt, List<org.hl7.fhir.r5.model.Extension> srcExtensions,
      List<org.hl7.fhir.model.core.Extension> tgtExtensions) throws FHIRException {
    if (src.isPrimitive() || src instanceof org.hl7.fhir.r5.model.Extension)
      return;
    // only the same element on both sides: a convertor also copies between types (a CodeableConcept into a
    // CodeableReference), and then the elements one has and the other hasn't are not the same element's. A backbone
    // element the convertor maps to one of another name (R5 SubscriptionTopic.resourceTrigger, R6 trigger) is the
    // same element: the extensions are named by each side's own path
    if (!src.fhirType().equals(tgt.fhirType())
        && !(src instanceof org.hl7.fhir.r5.model.BackboneElement && tgt instanceof org.hl7.fhir.model.core.BackboneElement))
      return;
    String path = src.fhirType();
    for (org.hl7.fhir.r5.model.Property p : src.children()) {
      String name = p.getName().replace("[x]", "");
      if (!p.hasValues() || isBaseElement(name) || isHandled(path, name) || tgt.getChildByName(name) != null)
        continue;
      String u = url(path, "5.0", name);
      if (tgtExtensions.stream().noneMatch(e -> u.equals(e.getUrl())))
        r5ElementsToExtensions(src, path, tgtExtensions, name);
    }
    newElementsToR6(srcExtensions, tgt, tgtExtensions);
  }

  /**
   * R6 to R5: the reverse of {@link #carryToR6}. Every element of src that R5 doesn't have goes in a 6.0 extension
   * on tgt, and the 5.0 extensions on src become tgt's elements again (and are removed from tgtExtensions)
   */
  public static void carryToR5(Base src, org.hl7.fhir.r5.model.Base tgt, List<org.hl7.fhir.model.core.Extension> srcExtensions,
      List<org.hl7.fhir.r5.model.Extension> tgtExtensions) throws FHIRException {
    if (src.isPrimitive() || src instanceof org.hl7.fhir.model.core.Extension)
      return;
    // only the same element on both sides (see carryToR6)
    if (!src.fhirType().equals(tgt.fhirType())
        && !(src instanceof org.hl7.fhir.model.core.BackboneElement && tgt instanceof org.hl7.fhir.r5.model.BackboneElement))
      return;
    newElementsToR5(src, tgt, tgtExtensions);
    String path = tgt.fhirType();
    String prefix = "http://hl7.org/fhir/5.0/StructureDefinition/extension-" + path + ".";
    java.util.Set<String> names = new java.util.LinkedHashSet<>();
    for (org.hl7.fhir.model.core.Extension ext : srcExtensions)
      if (ext.getUrl() != null && ext.getUrl().startsWith(prefix)) {
        String name = ext.getUrl().substring(prefix.length());
        if (!name.contains(".") && r5Child(tgt, name) != null && !isHandled(path, name))
          names.add(name);
      }
    if (names.isEmpty())
      return;
    extensionsToR5Elements(srcExtensions, tgt, path, names.toArray(new String[0]));
    for (String name : names) {
      String u = url(path, "5.0", name);
      tgtExtensions.removeIf(e -> u.equals(e.getUrl()));
    }
  }

  /**
   * R6-only elements (by path) that the resource convertors map to something in R5 themselves (a renamed element, or
   * an extension with another url), so newElementsToR5/R6 leave them alone
   */
  private static final Map<String, java.util.Set<String>> HANDLED = new java.util.HashMap<>();
  static {
    // The elements the 50_N convertors carry in extensions themselves (each with its own url), so the generic
    // carrying in carryToR6 / carryToR5 leaves them to the convertor
    handled("Account", "covers", "parent");
    handled("Account.guarantor", "account", "limit", "rank", "responsibility");
    handled("ActorDefinition", "category", "type");
    handled("AdministrableProductDefinition", "code");
    handled("AdverseEvent.suspectEntity", "occurrence");
    handled("ArtifactAssessment", "relatesTo");
    handled("AuditEvent.entity", "description");
    handled("Availability", "period");
    handled("BiologicallyDerivedProduct", "therapyIdentifier");
    handled("BiologicallyDerivedProduct.collection", "procedure", "sourceOrganization");
    handled("BodyStructure.includedStructure", "image", "morphology", "origin");
    handled("CapabilityStatement", "actorDefinition");
    handled("CapabilityStatement.rest.resource", "definition");
    handled("CareTeam.participant", "supportingInfo");
    handled("Claim", "statusReason");
    handled("Claim.careTeam", "responsible");
    handled("Claim.item", "subject");
    handled("Claim.supportingInfo", "subCategory");
    handled("ClaimResponse", "statusReason", "supportingInfo");
    handled("ClaimResponse.addItem", "category", "informationSequence", "subject");
    handled("ClaimResponse.item", "informationSequence");
    handled("ClaimResponse.item.adjudication", "decisionDate");
    handled("ClaimResponse.processNote", "class");
    handled("ClinicalUseDefinition.contraindication", "management");
    handled("ClinicalUseDefinition.interaction", "severity");
    handled("ClinicalUseDefinition.interaction.interactant", "route");
    handled("ClinicalUseDefinition.undesirableEffect", "management");
    handled("Composition", "basedOn", "classification", "consent", "participant");
    handled("Composition.section", "note");
    handled("ConceptMap", "allowedRelationship");
    handled("ConceptMap.group.element", "comment");
    handled("ConceptMap.group.unmapped", "comment");
    handled("Coverage", "contract", "insurancePlan", "statusReason");
    handled("Coverage.class", "code");
    handled("CoverageEligibilityRequest", "statusReason");
    handled("CoverageEligibilityResponse", "statusReason");
    handled("DetectedIssue", "expectedOnsetType", "managementCode", "medicationClass", "qualityOfEvidence");
    handled("Device", "additive", "cycle", "displayName", "duration", "endpoint", "gateway", "mode", "owner", "url");
    handled("Device.udiCarrier", "deviceIdentifierSystem");
    handled("DeviceAssociation", "focus", "operation", "relationshipStatus");
    handled("DeviceDefinition",
      "additive", "approvalDate", "copyright", "copyrightLabel", "date", "effectivePeriod", "experimental",
      "jurisdiction", "lastReviewDate", "name", "owner", "publisher", "purpose", "status", "title", "url",
      "useContext", "version", "versionAlgorithm");
    handled("DeviceDefinition.regulatoryIdentifier", "identifierSystem");
    handled("DeviceDefinition.udiDeviceIdentifier", "deviceIdentifierSystem");
    handled("DeviceMetric", "availability", "status");
    handled("DeviceRequest", "location");
    handled("DiagnosticReport",
      "communication", "comparison", "procedure", "recommendation", "relatesTo", "statusReason");
    handled("Dosage", "condition", "safety");
    handled("ElementDefinition.binding.additional", "key");
    handled("Encounter", "businessStatus");
    handled("Endpoint", "availability");
    handled("Endpoint.payload", "profileCanonical", "profileUri");
    handled("EventDefinition", "library");
    handled("Evidence", "classification");
    handled("Evidence.statistic.modelCharacteristic", "applied", "intended");
    handled("Evidence.statistic.sampleSize", "numberAnalyzed");
    handled("Evidence.variableDefinition", "comparatorCategory", "roleSubtype", "variableRole");
    handled("EvidenceVariable", "citeAs", "definition");
    handled("ExampleScenario.actor", "definition");
    handled("ExampleScenario.process.step.operation", "definition");
    handled("ExplanationOfBenefit", "originalPrescription", "statusReason");
    handled("ExplanationOfBenefit.addItem", "category", "informationSequence", "subject");
    handled("ExplanationOfBenefit.careTeam", "responsible");
    handled("ExplanationOfBenefit.item", "subject");
    handled("ExplanationOfBenefit.item.adjudication", "decisionDate");
    handled("ExplanationOfBenefit.processNote", "class");
    handled("ExplanationOfBenefit.supportingInfo", "subCategory");
    handled("Flag", "supportingInfo");
    handled("Goal", "acceptance", "recorder");
    handled("Group",
      "active", "combinationMethod", "combinationThreshold", "contact", "copyright", "copyrightLabel", "date",
      "experimental", "publisher", "purpose", "status", "title", "url", "useContext", "version", "versionAlgorithm");
    handled("Group.characteristic",
      "description", "determiner", "duration", "formula", "instances", "method", "offset");
    handled("Group.member", "involvement");
    handled("GuidanceResponse", "indicator", "inputParameters", "location", "topic");
    handled("HealthcareService", "referralRequired");
    handled("HealthcareService.eligibility", "period", "value");
    handled("ImagingSelection", "modality");
    handled("ImagingSelection.instance",
      "frameNumber", "referencedContentItemIdentifier", "regionOfInterest", "segmentNumber", "subset",
      "waveFormChannel");
    handled("ImagingStudy.series", "laterality");
    handled("ImagingStudy.series.instance", "numberOfFrames");
    handled("List", "contributor");
    handled("Location", "code");
    handled("Measure", "basis", "compositeScoring", "reportingFrequency", "scoring", "scoringUnit", "type");
    handled("Measure.group",
      "basisRequirement", "component", "compositeScoring", "improvementNotationGuidance", "scoringPrecision",
      "title");
    handled("Measure.group.population", "title");
    handled("Measure.group.stratifier", "title");
    handled("Measure.group.stratifier.component", "unit", "valueSet");
    handled("Measure.supplementalData", "unit", "valueSet");
    handled("MeasureReport", "category", "messages");
    handled("MeasureReport.group",
      "calculatedDate", "compositeScoring", "description", "improvementNotationGuidance", "title", "type");
    handled("MeasureReport.group.population", "countQuantity", "description", "title");
    handled("MeasureReport.group.stratifier", "description", "title");
    handled("MeasureReport.group.stratifier.stratum.component", "description");
    handled("MeasureReport.group.stratifier.stratum.population", "countQuantity");
    handled("Medication", "packageSize");
    handled("Medication.ingredient", "role");
    handled("Medication.instance", "identifier");
    handled("MedicationDispense", "doseAdministrationAid", "fillNumber");
    handled("MedicationRequest", "isRecordOfRequest");
    handled("MedicationRequest.dispenseRequest", "destination");
    handled("MedicationStatement", "author");
    handled("MessageHeader", "author");
    handled("MessageHeader.destination", "target");
    handled("NutritionIntake", "instantiatesCanonical", "instantiatesUri");
    handled("NutritionIntake.nutritionItem.consumedItem", "totalIntake");
    handled("NutritionOrder", "instantiates", "instantiatesCanonical", "instantiatesUri");
    handled("NutritionOrder.additive", "routeOfAdministration");
    handled("NutritionOrder.enteralFormula", "caloricDensity");
    handled("NutritionOrder.oralDiet", "caloricDensity", "fluidConsistencyType");
    handled("NutritionOrder.supplement", "caloricDensity");
    handled("NutritionProduct", "energy", "ingredientSummary", "knownAllergen");
    handled("NutritionProduct.ingredient", "allergen");
    handled("Observation", "context", "instantiates", "organizer", "statusReason", "supportingDevice");
    handled("ObservationDefinition", "supportingDevice");
    handled("ObservationDefinition.qualifiedValue", "interpretation");
    handled("OperationDefinition", "synchronicity");
    handled("Organization.qualification", "status");
    handled("Patient.contact", "additionalAddress", "additionalName", "role");
    handled("PaymentNotice", "claimIdentifier", "patient", "statusReason");
    handled("PaymentReconciliation", "statusReason");
    handled("PaymentReconciliation.allocation", "characteristics", "noteNumber");
    handled("PaymentReconciliation.processNote", "class", "number");
    handled("PlanDefinition.action", "applicabilityBehavior");
    handled("Practitioner.qualification", "status");
    handled("PractitionerRole", "display");
    handled("Provenance", "why");
    handled("RelatedArtifact", "publicationDate", "publicationStatus", "url");
    handled("RelatedPerson", "role");
    handled("RequestOrchestration.action", "applicabilityBehavior");
    handled("Requirements", "imports");
    handled("Requirements.actor", "key");
    handled("Requirements.statement", "actor", "category", "partOf");
    handled("ResearchStudy", "citeAs");
    handled("ResearchStudy.label", "language");
    handled("ResearchStudy.objective.outcomeMeasure",
      "comparator", "endpointAnalysisPlan", "eventHandling", "intervention", "population", "summaryMeasure");
    handled("ResearchStudy.recruitment", "description");
    handled("ResearchSubject", "actualComparisonGroup", "assignedComparisonGroup", "comparisonGroup");
    handled("ResearchSubject.progress", "type");
    handled("SearchParameter", "aliasCode");
    handled("ServiceRequest", "instantiatesCanonical", "instantiatesUri", "statusReason");
    handled("Specimen", "focus");
    handled("Specimen.processing", "device", "performer");
    handled("Specimen.processing.additive", "quantity");
    handled("SpecimenDefinition.typeTested.container", "cap", "description", "device", "type");
    handled("SpecimenDefinition.typeTested.container.additive", "quantity");
    handled("Subscription.filterBy", "event");
    handled("SubscriptionStatus.notificationEvent", "authorizationHint", "relatedQuery", "triggerEvent");
    handled("SubstanceDefinition",
      "glycosylationType", "informationSource", "nucleicAcid", "polymer", "protein", "referenceInformation");
    handled("SubstanceDefinition.relationship",
      "interaction", "measurementType", "organism", "organismType", "ratioHighLimitAmount");
    handled("TerminologyCapabilities", "supplements");
    handled("TerminologyCapabilities.codeSystem", "supplement", "versionAlgorithm");
    handled("TerminologyCapabilities.codeSystem.version", "content", "supplement");
    handled("TerminologyCapabilities.implementation", "fragmentSupport", "supplementSupport");
    handled("TestScript", "destination", "origin");
    handled("Timing.repeat", "endOffset", "startOffset");
    handled("ValueSet.compose.include.filter", "filter");
    handled("VisionPrescription", "basedOn", "effectiveEndDate", "groupIdentifier", "intent", "priority");
    // The elements the 50_N convertors map themselves without an extension: an element a convertor reads from its
    // source that the other version has no element of that name for (a renamed element, e.g. R5 AuditEvent.category
    // and R6 subtype). Listed by HandledElements50_NScanner (test sources) - rerun it when the convertors change
    handled("Account", "covers", "parent");
    handled("Account.guarantor", "account", "limit", "rank", "responsibility");
    handled("ActivityDefinition", "dosage", "dosageInstruction");
    handled("ActorDefinition", "baseDefinition", "category", "derivedFrom");
    handled("AdministrableProductDefinition", "code");
    handled("AdverseEvent", "effect", "occurrence");
    handled("AdverseEvent.suspectEntity", "occurrence");
    handled("AllergyIntolerance", "asserter", "participant", "recorder");
    handled("ArtifactAssessment", "relatesTo");
    handled("ArtifactAssessment.content", "relatesTo");
    handled("AuditEvent", "category", "code", "subtype", "type");
    handled("AuditEvent.entity", "description");
    handled("Availability", "period");
    handled("BiologicallyDerivedProduct", "therapyIdentifier");
    handled("BiologicallyDerivedProduct.collection", "procedure", "source", "sourceOrganization", "sourcePatient");
    handled("BodyStructure.includedStructure", "image", "morphology", "origin");
    handled("CapabilityStatement", "actorDefinition");
    handled("CapabilityStatement.rest.resource", "definition");
    handled("CareTeam.participant", "coverage", "effective", "supportingInfo");
    handled("Claim", "patient", "prescription", "request", "statusReason", "subject");
    handled("Claim.careTeam", "responsible");
    handled("Claim.item", "subject");
    handled("Claim.supportingInfo", "subCategory");
    handled("ClaimResponse", "patient", "statusReason", "subject", "supportingInfo");
    handled("ClaimResponse.addItem", "category", "informationSequence", "subject");
    handled("ClaimResponse.item", "informationSequence");
    handled("ClaimResponse.item.adjudication", "decisionDate");
    handled("ClaimResponse.processNote", "class");
    handled("ClinicalUseDefinition.contraindication", "management");
    handled("ClinicalUseDefinition.interaction", "severity");
    handled("ClinicalUseDefinition.interaction.interactant", "route");
    handled("ClinicalUseDefinition.undesirableEffect", "management");
    handled("Composition", "basedOn", "classification", "consent", "participant");
    handled("Composition.relatesTo", "target");
    handled("Composition.section", "note");
    handled("ConceptMap", "allowedRelationship");
    handled("ConceptMap.group.element", "comment");
    handled("ConceptMap.group.unmapped", "comment");
    handled("Condition", "asserter", "bodySite", "bodyStructure", "participant", "recorder");
    handled("Consent.policyBasis", "uri", "url");
    handled("Consent.verification", "date", "type", "verificationDate", "verificationType");
    handled("Coverage", "contract", "insurancePlan", "statusReason");
    handled("Coverage.class", "code");
    handled("CoverageEligibilityRequest", "statusReason");
    handled("CoverageEligibilityResponse", "statusReason");
    handled("DetectedIssue", "expectedOnsetType", "managementCode", "medicationClass", "qualityOfEvidence");
    handled("Device",
      "additive", "cycle", "deviceVersion", "displayName", "duration", "endpoint", "gateway", "mode", "owner", "url",
      "version");
    handled("Device.udiCarrier", "deviceIdentifierSystem");
    handled("DeviceAssociation", "focus", "operation", "relationship", "relationshipStatus");
    handled("DeviceDefinition",
      "additive", "approvalDate", "copyright", "copyrightLabel", "date", "deviceVersion", "effectivePeriod",
      "experimental", "jurisdiction", "languageCode", "lastReviewDate", "name", "outputLanguage", "owner",
      "publisher", "purpose", "status", "title", "url", "useContext", "versionAlgorithm");
    handled("DeviceDefinition.hasPart", "definition", "reference");
    handled("DeviceDefinition.regulatoryIdentifier", "deviceIdentifier", "identifier", "identifierSystem");
    handled("DeviceDefinition.udiDeviceIdentifier", "deviceIdentifierSystem");
    handled("DeviceDefinition.version", "component", "type", "value");
    handled("DeviceMetric", "availability", "status");
    handled("DeviceRequest", "code", "location", "product");
    handled("DiagnosticReport",
      "communication", "comparison", "procedure", "recommendation", "relatesTo", "statusReason");
    handled("DocumentReference", "bodySite", "bodyStructure");
    handled("Dosage", "condition", "safety");
    handled("ElementDefinition.binding.additional", "key");
    handled("Encounter", "businessStatus");
    handled("Endpoint", "availability");
    handled("Endpoint.payload", "profileCanonical", "profileUri");
    handled("EpisodeOfCare", "patient", "subject");
    handled("EventDefinition", "library");
    handled("Evidence", "classification", "relatedArtifact", "relatesTo");
    handled("Evidence.statistic.modelCharacteristic", "applied", "attribute", "attributeEstimate", "intended");
    handled("Evidence.statistic.sampleSize", "numberAnalyzed");
    handled("Evidence.variableDefinition", "comparatorCategory", "roleSubtype");
    handled("EvidenceVariable", "citeAs", "definition", "relatedArtifact", "relatesTo");
    handled("ExampleScenario.actor", "definition");
    handled("ExampleScenario.process.step.operation", "definition");
    handled("ExplanationOfBenefit",
      "originalPrescription", "patient", "prescription", "request", "statusReason", "subject");
    handled("ExplanationOfBenefit.addItem", "category", "informationSequence", "subject");
    handled("ExplanationOfBenefit.careTeam", "responsible");
    handled("ExplanationOfBenefit.item", "subject");
    handled("ExplanationOfBenefit.item.adjudication", "decisionDate");
    handled("ExplanationOfBenefit.processNote", "class");
    handled("ExplanationOfBenefit.supportingInfo", "subCategory");
    handled("FamilyMemberHistory", "asserter", "participant", "recorder");
    handled("Flag", "supportingInfo");
    handled("Goal",
      "acceptance", "achievementStatusDate", "lifecycleStatusReason", "recorder", "statusDate", "statusReason");
    handled("Group",
      "active", "combinationMethod", "combinationThreshold", "contact", "copyright", "copyrightLabel", "date",
      "experimental", "publisher", "purpose", "status", "title", "url", "useContext", "version", "versionAlgorithm");
    handled("Group.characteristic",
      "description", "determiner", "duration", "formula", "instances", "method", "offset");
    handled("Group.member", "involvement");
    handled("GuidanceResponse", "indicator", "inputParameters", "location", "topic");
    handled("HealthcareService", "referralRequired");
    handled("HealthcareService.eligibility", "period", "value");
    handled("ImagingSelection", "imageRegion3D", "modality");
    handled("ImagingSelection.instance",
      "frameNumber", "referencedContentItemIdentifier", "regionOfInterest", "segmentNumber", "subset",
      "waveFormChannel");
    handled("ImagingStudy.series", "laterality");
    handled("ImagingStudy.series.instance", "numberOfFrames");
    handled("List", "contributor");
    handled("Location", "code");
    handled("Measure", "basis", "compositeScoring", "reportingFrequency", "scoring", "scoringUnit", "type");
    handled("Measure.group",
      "basisRequirement", "component", "compositeScoring", "improvementNotationGuidance", "scoringPrecision",
      "title");
    handled("Measure.group.population", "title");
    handled("Measure.group.stratifier", "title");
    handled("Measure.group.stratifier.component", "unit", "valueSet");
    handled("Measure.supplementalData", "unit", "valueSet");
    handled("MeasureReport", "category", "messages");
    handled("MeasureReport.group.population", "countQuantity", "description", "title");
    handled("MeasureReport.group.stratifier", "description", "title");
    handled("MeasureReport.group.stratifier.stratum.component", "description");
    handled("MeasureReport.group.stratifier.stratum.population", "countQuantity");
    handled("Medication", "batch", "instance", "packageSize");
    handled("Medication.ingredient", "role");
    handled("MedicationAdministration", "occurence", "occurrence");
    handled("MedicationDispense", "doseAdministrationAid", "fillNumber");
    handled("MedicationRequest", "effectiveDosePeriod", "effectiveTiming", "isRecordOfRequest");
    handled("MedicationRequest.dispenseRequest", "destination");
    handled("MedicationStatement", "author");
    handled("MessageHeader", "author", "sender");
    handled("MessageHeader.destination", "target");
    handled("NutritionIntake", "consumedItem", "instantiatesCanonical", "instantiatesUri", "nutritionItem");
    handled("NutritionOrder",
      "additive", "instantiates", "instantiatesCanonical", "instantiatesUri", "orderer", "requester");
    handled("NutritionOrder.enteralFormula", "maxVolumeToAdminister", "productName", "type");
    handled("NutritionOrder.oralDiet", "caloricDensity", "fluidConsistencyType");
    handled("NutritionOrder.oralDiet.texture", "foodType", "type");
    handled("NutritionOrder.supplement", "caloricDensity");
    handled("NutritionProduct", "energy", "ingredientSummary", "knownAllergen");
    handled("NutritionProduct.ingredient", "allergen");
    handled("Observation", "context", "instantiates", "organizer", "statusReason", "supportingDevice");
    handled("ObservationDefinition", "bodySite", "bodyStructure", "supportingDevice");
    handled("ObservationDefinition.qualifiedValue", "gender", "interpretation", "sexParameterForClinicalUse");
    handled("OperationDefinition", "synchronicity");
    handled("Organization.qualification", "status");
    handled("Patient.contact", "additionalAddress", "additionalName", "role");
    handled("PaymentNotice", "claimIdentifier", "patient", "statusReason");
    handled("PaymentReconciliation", "statusReason");
    handled("PaymentReconciliation.allocation", "characteristics", "noteNumber");
    handled("PaymentReconciliation.processNote", "class", "number");
    handled("PlanDefinition.action", "applicabilityBehavior");
    handled("Practitioner.qualification", "status");
    handled("PractitionerRole", "display");
    handled("Procedure", "bodySite", "bodyStructure");
    handled("Provenance", "why");
    handled("RelatedArtifact", "publicationDate", "publicationStatus", "url");
    handled("RelatedPerson", "role");
    handled("RequestOrchestration.action", "applicabilityBehavior");
    handled("Requirements", "imports");
    handled("Requirements.statement", "actor", "category", "partOf");
    handled("Requirements.statement.derivedFrom", "key", "reference");
    handled("ResearchStudy",
      "citeAs", "outcomeMeasure", "primaryPurposeType", "purposeType", "relatedArtifact", "relatesTo");
    handled("ResearchStudy.recruitment", "description");
    handled("ResearchSubject",
      "actualComparisonGroup", "assignedComparisonGroup", "comparisonGroup", "progress", "subjectMilestone",
      "subjectState");
    handled("SearchParameter", "aliasCode");
    handled("ServiceRequest", "instantiatesCanonical", "instantiatesUri", "statusReason");
    handled("Specimen", "accessionIdentifier", "focus");
    handled("Specimen.collection", "bodySite", "bodyStructure");
    handled("Specimen.processing", "device", "performer");
    handled("Specimen.processing.additive", "quantity");
    handled("SpecimenDefinition", "subject");
    handled("SpecimenDefinition.typeTested.container", "cap", "description", "device", "type");
    handled("SpecimenDefinition.typeTested.container.additive", "additive", "quantity", "type");
    handled("Subscription.filterBy", "event", "resource", "resourceType");
    handled("SubscriptionStatus.notificationEvent", "authorizationHint", "relatedQuery", "triggerEvent");
    handled("SubscriptionTopic", "resourceTrigger", "trigger");
    handled("SubstanceDefinition", "glycosylationType", "informationSource", "referenceInformation");
    handled("SubstanceDefinition.relationship",
      "interaction", "measurementType", "organism", "organismType", "ratioHighLimitAmount");
    handled("Task.focus", "value");
    handled("TerminologyCapabilities", "supplements");
    handled("TerminologyCapabilities.codeSystem", "supplement", "versionAlgorithm");
    handled("TerminologyCapabilities.codeSystem.version", "code", "content", "supplement", "value");
    handled("TerminologyCapabilities.implementation", "fragmentSupport", "supplementSupport");
    handled("Timing.repeat", "endOffset", "startOffset");
    handled("ValueSet", "scope");
    handled("ValueSet.compose.include.filter", "filter");
    handled("VisionPrescription", "basedOn", "effectiveEndDate", "groupIdentifier", "intent", "priority");
    // Renamed or moved elements the scanner can't see (read through a child, src.getSource().getSender(), or a name
    // that looks like a typed choice name, asNeededFor beside asNeeded[x]); found by RoundTrip50_NTest
    handled("MessageHeader", "sender");
    handled("MessageHeader.source", "sender");
    handled("ServiceRequest", "asNeeded", "asNeededFor");
    handled("MeasureReport", "scoring", "improvementNotation");
    handled("NutritionOrder", "additive");
    handled("NutritionOrder.enteralFormula", "additive");
    handled("NutritionOrder.additive", "modularType");
    handled("NutritionOrder.enteralFormula.additive", "type");
    // R5's names for the enteral formula elements R6 renamed (the convertor takes two parameters, so the scanner
    // doesn't see it); type and routeOfAdministration are lists in R6, the extra values travel in 6.0 extensions
    // R5 ServiceRequest.bodySite is part of R6 bodyStructure (the convertor maps it)
    handled("ServiceRequest", "bodySite");
    // elements whose extra or unfitting values the convertors carry in extensions themselves (so the generic carrying
    // doesn't make elements of those extensions a second time)
    handled("ServiceRequest", "bodyStructure");
    handled("Specimen.container", "device");
    // the testing IG convertor (igs/rN/testing/TestingR5Convertor) carries these itself
    handled("TestReport", "description");
    handled("TestScript", "testSystem");
    // R5 NutritionIntake.consumedItem is R6 nutritionItem with its consumedItem / notConsumedItem lists (a renamed
    // backbone element, which the scanner can't follow)
    handled("NutritionIntake.consumedItem", "schedule", "amount", "rate", "notConsumed", "notConsumedReason");
    handled("NutritionIntake.nutritionItem", "consumedItem", "notConsumedItem");
    handled("Procedure", "outcome");
    handled("ImagingStudy", "procedure");
    handled("Claim.diagnosis", "diagnosis");
    handled("Claim.procedure", "procedure");
    handled("ExplanationOfBenefit.diagnosis", "diagnosis");
    handled("ExplanationOfBenefit.procedure", "procedure");
    handled("DeviceDefinition.hasPart", "definition");
    handled("NutritionOrder.enteralFormula", "type", "routeOfAdministration");
    handled("NutritionOrder.enteralFormula", "baseFormulaType", "baseFormulaProductName", "maxVolumeToDeliver", "routeOfAdministration");
    handled("Task", "focus");
    handled("MedicationRequest", "renderedDosageInstruction");
    handled("MedicationDispense", "renderedDosageInstruction");
    handled("MedicationStatement", "renderedDosageInstruction");
  }

  private static void handled(String path, String... names) {
    HANDLED.computeIfAbsent(path, k -> new java.util.HashSet<>()).addAll(java.util.Arrays.asList(names));
  }

  private static boolean isHandled(String path, String name) {
    return HANDLED.containsKey(path) && HANDLED.get(path).contains(name);
  }

  // the elements every resource or element has, which the copy methods look after
  private static boolean isBaseElement(String name) {
    return org.hl7.fhir.utilities.Utilities.existsInList(name, "id", "meta", "implicitRules", "language", "text", "contained", "extension", "modifierExtension");
  }

  private static final Map<String, Boolean> R5_ELEMENTS = new java.util.concurrent.ConcurrentHashMap<>();

  // whether R5 has the element path.name (path is a resource or type name, then backbone element names)
  private static boolean inR5(String path, String name) {
    return R5_ELEMENTS.computeIfAbsent(path + "." + name, k -> {
      try {
        String[] parts = org.hl7.fhir.utilities.Utilities.simpleSplit(path, ".");
        org.hl7.fhir.r5.model.Base b = org.hl7.fhir.r5.model.ResourceFactory.createResourceOrType(parts[0]);
        for (int i = 1; i < parts.length; i++) {
          if (b.getChildByName(parts[i]) == null)
            return false;
          b = b.makeProperty(parts[i].hashCode(), parts[i]);
        }
        return b.getChildByName(name) != null;
      } catch (Exception e) {
        return false;
      }
    });
  }

  /**
   * The other direction: R5 elements that R6 doesn't have, carried in R6 as 4.0 cross-version extensions
   * (http://hl7.org/fhir/4.0/StructureDefinition/extension-[path].[element]). R5 to R6: add the extensions for
   * the named elements of src (an R5 element whose path is path)
   */
  public static void r5ElementsToExtensions(org.hl7.fhir.r5.model.Base src, String path, List<org.hl7.fhir.model.core.Extension> extensions, String... names) throws FHIRException {
    for (String name : names) {
      org.hl7.fhir.r5.model.Property p = r5Child(src, name);
      if (p == null) {
        throw new FHIRException("Unknown element " + src.fhirType() + "." + name);
      }
      String url = url(path, "5.0", name);
      for (org.hl7.fhir.r5.model.Base v : p.getValues()) {
        if (v.isEmpty()) {
          // nothing to carry (see addR5Extension)
          continue;
        }
        if (v instanceof org.hl7.fhir.r5.model.Enumeration) {
          org.hl7.fhir.model.core.CodeType code = new org.hl7.fhir.model.core.CodeType(v.primitiveValue());
          ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement((org.hl7.fhir.r5.model.Element) v, code);
          extensions.add(new org.hl7.fhir.model.core.Extension(url, code));
        } else if (v instanceof org.hl7.fhir.r5.model.DataType && hasR6Type(v.fhirType())) {
          extensions.add(new org.hl7.fhir.model.core.Extension(url, ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.r5.model.DataType) v)));
        } else {
          org.hl7.fhir.model.core.Extension ext = CrossVersionDatatype50_N.convertR5ElementToExtension(url, v);
          // a data type R6 doesn't have (e.g. Contributor): the element might be a choice, so the type is recorded
          if (!v.fhirType().contains("."))
            ext.addExtension(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE, new org.hl7.fhir.model.core.CodeType(v.fhirType()));
          extensions.add(ext);
        }
      }
    }
  }

  /**
   * R6 to R5: set the named elements of tgt (an R5 element whose path is path) from the 5.0 extensions. The caller
   * should also leave these extensions out when it copies the rest (see {@link #urls})
   */
  public static void extensionsToR5Elements(List<org.hl7.fhir.model.core.Extension> extensions, org.hl7.fhir.r5.model.Base tgt, String path, String... names) throws FHIRException {
    for (String name : names) {
      String url = url(path, "5.0", name);
      for (org.hl7.fhir.model.core.Extension ext : extensions) {
        if (url.equals(ext.getUrl())) {
          org.hl7.fhir.r5.model.Property p = r5Child(tgt, name);
          String type = ext.getExtensionString(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE);
          if (ext.hasValue()) {
            tgt.setProperty(p == null ? name : p.getName(), ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(ext.getValue()));
          } else if (type != null) {
            // a data type R6 doesn't have (see r5ElementsToExtensions)
            org.hl7.fhir.r5.model.Base v = org.hl7.fhir.r5.model.ResourceFactory.createType(type);
            org.hl7.fhir.model.core.Extension copy = new org.hl7.fhir.model.core.Extension();
            copy.setId(ext.getId());
            for (org.hl7.fhir.model.core.Extension sub : ext.getExtensionList())
              if (!org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE.equals(sub.getUrl()))
                copy.addExtension(sub);
            CrossVersionDatatype50_N.populateR5Element(copy, v);
            tgt.setProperty(p == null ? name : p.getName(), v);
          } else {
            CrossVersionDatatype50_N.populateR5Element(ext, tgt.addChild(name));
          }
        }
      }
    }
  }

  /**
   * R5 to R6: copy the named elements, which have the same name and type in R5 and R6 (for resources where R5 and
   * R6 share little more than their names, and the shared elements are copied by name)
   */
  public static void copySameElements(org.hl7.fhir.r5.model.Base src, Base tgt, String... names) throws FHIRException {
    for (String name : names) {
      org.hl7.fhir.r5.model.Property p = r5Child(src, name);
      if (p == null) {
        throw new FHIRException("Unknown element " + src.fhirType() + "." + name);
      }
      for (org.hl7.fhir.r5.model.Base v : p.getValues()) {
        if (v instanceof org.hl7.fhir.r5.model.Enumeration) {
          org.hl7.fhir.model.core.CodeType code = new org.hl7.fhir.model.core.CodeType(v.primitiveValue());
          ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement((org.hl7.fhir.r5.model.Element) v, code);
          tgt.setProperty(p.getName(), code);
        } else {
          tgt.setProperty(p.getName(), ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.r5.model.DataType) v));
        }
      }
    }
  }

  /**
   * R6 to R5: the reverse of {@link #copySameElements(org.hl7.fhir.r5.model.Base, Base, String...)}
   */
  public static void copySameElements(Base src, org.hl7.fhir.r5.model.Base tgt, String... names) throws FHIRException {
    for (String name : names) {
      Property p = src.getChildByName(name);
      if (p == null) {
        throw new FHIRException("Unknown element " + src.fhirType() + "." + name);
      }
      for (Base v : p.getValues()) {
        if (v instanceof org.hl7.fhir.model.core.Enumeration) {
          org.hl7.fhir.r5.model.CodeType code = new org.hl7.fhir.r5.model.CodeType(v.primitiveValue());
          ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement((org.hl7.fhir.model.core.Element) v, code);
          tgt.setProperty(name, code);
        } else {
          tgt.setProperty(name, ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.model.core.DataType) v));
        }
      }
    }
  }

  /**
   * R5 to R6 for a choice element whose types changed: the value, if R6 allows its type, and otherwise a 4.0
   * extension. A 6.0 extension (an R6 type R5 doesn't allow, from {@link #choiceToR5}) is the R6 value
   */
  public static void choiceToR6(org.hl7.fhir.r5.model.Base src, List<org.hl7.fhir.r5.model.Extension> srcExtensions, String path, String name,
      Base tgt, List<org.hl7.fhir.model.core.Extension> tgtExtensions) throws FHIRException {
    String url5 = url(path, "6.0", name);
    tgtExtensions.removeIf(e -> url5.equals(e.getUrl()));
    org.hl7.fhir.r5.model.Property p = r5Child(src, name);
    if (p != null && p.hasValues()) {
      org.hl7.fhir.r5.model.Base v = p.getValues().get(0);
      if (allows(tgt.getChildByName(name), v.fhirType()) && hasR6Type(v.fhirType()))
        tgt.setProperty(name + "[x]", ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.r5.model.DataType) v));
      else
        r5ElementsToExtensions(src, path, tgtExtensions, name);
    }
    extensionsToElementsForPath(srcExtensions, tgt, path, "6.0", name);
  }

  /**
   * R6 to R5: the reverse of {@link #choiceToR6}
   */
  public static void choiceToR5(Base src, List<org.hl7.fhir.model.core.Extension> srcExtensions, String path, String name,
      org.hl7.fhir.r5.model.Base tgt, List<org.hl7.fhir.r5.model.Extension> tgtExtensions) throws FHIRException {
    String url4 = url(path, "5.0", name);
    tgtExtensions.removeIf(e -> url4.equals(e.getUrl()));
    Property p = src.getChildByName(name);
    if (p != null && p.hasValues()) {
      Base v = p.getValues().get(0);
      org.hl7.fhir.r5.model.Property tp = r5Child(tgt, name);
      if (tp != null && allows(tp.getTypeCode(), v.fhirType()) && CrossVersionDatatype50_N.isR5Type(v))
        tgt.setProperty(name + "[x]", ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.model.core.DataType) v));
      else
        elementsToExtensionsForPath(src, path, tgtExtensions, "6.0", name);
    }
    extensionsToR5Elements(srcExtensions, tgt, path, name);
  }

  /**
   * R6 to R5 for a code: tgt is the R5 code the enumeration convertor made. If it has no R5 code (the R6 code isn't in
   * the R5 value set), the R6 code goes in a 6.0 extension on the R5 element. If the R6 element carries a 4.0
   * extension (an R5 code R6 doesn't have, from {@link #toR6Code}), that's the R5 code
   */
  public static <T extends Enum<?>> org.hl7.fhir.r5.model.Enumeration<T> toR5Code(org.hl7.fhir.model.core.Enumeration<?> src,
      org.hl7.fhir.r5.model.Enumeration<T> tgt, String path, String name) {
    if (tgt == null)
      return null;
    String url4 = url(path, "5.0", name);
    String url6 = url(path, "6.0", name);
    if (tgt.hasExtension(url4)) {
      tgt.setValueAsString(tgt.getExtensionByUrl(url4).getValue().primitiveValue());
      tgt.getExtension().removeIf(e -> url4.equals(e.getUrl()));
    } else if (src != null && src.getValue() != null && isNull(tgt.getValue()) && !tgt.hasExtension(url6)) {
      tgt.setValue(null);
      tgt.addExtension(url6, new org.hl7.fhir.r5.model.CodeType(src.getValueAsString()));
    }
    return tgt;
  }

  /**
   * R5 to R6: the reverse of {@link #toR5Code}
   */
  public static <T extends Enum<?>> org.hl7.fhir.model.core.Enumeration<T> toR6Code(org.hl7.fhir.r5.model.Enumeration<?> src,
      org.hl7.fhir.model.core.Enumeration<T> tgt, String path, String name) {
    if (tgt == null)
      return null;
    String url4 = url(path, "5.0", name);
    String url6 = url(path, "6.0", name);
    if (tgt.hasExtension(url6)) {
      tgt.setValueAsString(tgt.getExtensionByUrl(url6).getValue().primitiveValue());
      tgt.getExtension().removeIf(e -> url6.equals(e.getUrl()));
    } else if (src != null && src.getValue() != null && !isNull(src.getValue()) && isNull(tgt.getValue()) && !tgt.hasExtension(url4)) {
      tgt.setValue(null);
      tgt.addExtension(url4, new org.hl7.fhir.model.core.CodeType(src.getValueAsString()));
    }
    return tgt;
  }

  /**
   * R6 to R5 for a code copied as is: if R5 doesn't know the code, it goes in a 6.0 extension instead; a 4.0
   * extension (from {@link #copyCodeToR6}) is the R5 code
   */
  public static void copyCodeToR5(org.hl7.fhir.model.core.PrimitiveType<?> src, org.hl7.fhir.r5.model.PrimitiveType<?> tgt, String path, String name) throws FHIRException {
    ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement(src, tgt);
    String url4 = url(path, "5.0", name);
    String url6 = url(path, "6.0", name);
    if (tgt.hasExtension(url4)) {
      tgt.setValueAsString(tgt.getExtensionByUrl(url4).getValue().primitiveValue());
      tgt.getExtension().removeIf(e -> url4.equals(e.getUrl()));
    } else if (src.getValue() != null) {
      try {
        tgt.setValueAsString(src.getValueAsString());
      } catch (IllegalArgumentException | FHIRException e) {
        tgt.setValue(null);
        tgt.addExtension(url6, new org.hl7.fhir.r5.model.CodeType(src.getValueAsString()));
      }
    }
  }

  /**
   * R5 to R6: the reverse of {@link #copyCodeToR5}
   */
  public static void copyCodeToR6(org.hl7.fhir.r5.model.PrimitiveType<?> src, org.hl7.fhir.model.core.PrimitiveType<?> tgt, String path, String name) throws FHIRException {
    ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement(src, tgt);
    String url4 = url(path, "5.0", name);
    String url6 = url(path, "6.0", name);
    if (tgt.hasExtension(url6)) {
      tgt.setValueAsString(tgt.getExtensionByUrl(url6).getValue().primitiveValue());
      tgt.getExtension().removeIf(e -> url6.equals(e.getUrl()));
    } else if (src.getValue() != null) {
      try {
        tgt.setValueAsString(src.getValueAsString());
      } catch (IllegalArgumentException | FHIRException e) {
        tgt.setValue(null);
        tgt.addExtension(url4, new org.hl7.fhir.model.core.CodeType(src.getValueAsString()));
      }
    }
  }

  /**
   * R5 to R6 for a code an enumeration convertor maps: when R6 has no such code (the convertor left no value, which
   * would be written as "?"), the R5 code is kept in a 5.0 extension on the R6 element instead. The way back is
   * {@link #restoreR5Code} with the same url
   */
  public static <T extends Enum<?>> org.hl7.fhir.model.core.Enumeration<T> keepUnknownR5Code(org.hl7.fhir.r5.model.PrimitiveType<?> src,
      org.hl7.fhir.model.core.Enumeration<T> tgt, String path, String name) {
    if (tgt != null && src != null && src.hasValue() && isNull(tgt.getValue())) {
      tgt.setValue(null);
      String url = url(path, "5.0", name);
      if (!tgt.hasExtension(url))
        tgt.addExtension(url, new org.hl7.fhir.model.core.CodeType(src.getValueAsString()));
    }
    return tgt;
  }

  /**
   * Whether system is the code system r5System names: the same url, or the terminology.hl7.org url of a code system
   * that R5 names by its hl7.org/fhir url (the R6 examples use the terminology.hl7.org urls)
   */
  public static boolean sameCodeSystem(String r5System, String system) {
    if (r5System == null || system == null)
      return false;
    if (r5System.equals(system))
      return true;
    String core = "http://hl7.org/fhir/";
    return r5System.startsWith(core) && system.equals("http://terminology.hl7.org/CodeSystem/" + r5System.substring(core.length()));
  }

  /**
   * R6 to R5, for an R6 CodeableConcept that is a code in R5: tgt is the R5 code the convertor made (back is the
   * convertor the other way). When back would not make the concept again as it was (another system or display, more
   * codings, text, extensions), the whole concept goes in the 6.0 extension url on tgt instead, so the way back
   * ({@link #r5CodeToConcept}) is exact
   */
  @SuppressWarnings("unchecked")
  public static <T extends org.hl7.fhir.r5.model.PrimitiveType<?>> T conceptToR5Code(org.hl7.fhir.model.core.CodeableConcept src, T tgt,
      java.util.function.Function<T, org.hl7.fhir.model.core.CodeableConcept> back, String url) throws FHIRException {
    if (tgt == null || src == null)
      return tgt;
    T bare = (T) tgt.copy();
    bare.getExtension().clear();
    bare.setId(null);
    org.hl7.fhir.model.core.CodeableConcept regenerated = bare.hasValue() && !"?".equals(bare.getValueAsString()) ? back.apply(bare) : null;
    if (regenerated == null || !regenerated.equalsDeep(src)) {
      tgt.getExtension().clear();
      tgt.setId(null);
      tgt.addExtension(url, org.hl7.fhir.convertors.conv50_N.datatypes50_N.general50_N.CodeableConcept50_N.convertCodeableConcept(src));
    }
    return tgt;
  }

  /**
   * R5 to R6: the reverse of {@link #conceptToR5Code}: the concept kept in the extension url on src, or else
   * converted (what the convertor made of the R5 code)
   */
  public static org.hl7.fhir.model.core.CodeableConcept r5CodeToConcept(org.hl7.fhir.r5.model.PrimitiveType<?> src,
      org.hl7.fhir.model.core.CodeableConcept converted, String url) throws FHIRException {
    if (src != null && src.hasExtension(url) && src.getExtensionByUrl(url).getValue() instanceof org.hl7.fhir.r5.model.CodeableConcept)
      return org.hl7.fhir.convertors.conv50_N.datatypes50_N.general50_N.CodeableConcept50_N.convertCodeableConcept((org.hl7.fhir.r5.model.CodeableConcept) src.getExtensionByUrl(url).getValue());
    return converted;
  }

  /**
   * R5 to R6, the mirror of {@link #conceptToR5Code}: an R5 CodeableConcept that is a code in R6. When back would not
   * make the concept again as it was, the whole concept goes in the 5.0 extension url on tgt
   */
  @SuppressWarnings("unchecked")
  public static <T extends org.hl7.fhir.model.core.PrimitiveType<?>> T conceptToR6Code(org.hl7.fhir.r5.model.CodeableConcept src, T tgt,
      java.util.function.Function<T, org.hl7.fhir.r5.model.CodeableConcept> back, String url) throws FHIRException {
    if (tgt == null || src == null)
      return tgt;
    T bare = (T) tgt.copy(java.util.EnumSet.noneOf(org.hl7.fhir.model.Base.CopyObjectOptions.class));
    bare.getExtensionList().clear();
    bare.setId(null);
    org.hl7.fhir.r5.model.CodeableConcept regenerated = bare.hasValue() && !"?".equals(bare.getValueAsString()) ? back.apply(bare) : null;
    if (regenerated == null || !regenerated.equalsDeep(src)) {
      tgt.getExtensionList().clear();
      tgt.setId(null);
      tgt.addExtension(url, org.hl7.fhir.convertors.conv50_N.datatypes50_N.general50_N.CodeableConcept50_N.convertCodeableConcept(src));
    }
    return tgt;
  }

  /**
   * R6 to R5: the reverse of {@link #conceptToR6Code}
   */
  public static org.hl7.fhir.r5.model.CodeableConcept r6CodeToConcept(org.hl7.fhir.model.core.PrimitiveType<?> src,
      org.hl7.fhir.r5.model.CodeableConcept converted, String url) throws FHIRException {
    if (src != null && src.hasExtension(url) && src.getExtensionByUrl(url).getValue() instanceof org.hl7.fhir.model.core.CodeableConcept)
      return org.hl7.fhir.convertors.conv50_N.datatypes50_N.general50_N.CodeableConcept50_N.convertCodeableConcept((org.hl7.fhir.model.core.CodeableConcept) src.getExtensionByUrl(url).getValue());
    return converted;
  }

  // the enumeration convertors use the NULL constant for 'no matching code'
  private static boolean isNull(Enum<?> e) {
    return e == null || "NULL".equals(e.name());
  }

  /**
   * R5 to R6 for a code that R6 maps several R5 codes onto: if the R6 code doesn't make the same R5 code again
   * (regenerated), the R5 code is kept as a 5.0 extension on the R6 code
   */
  public static void keepR5Code(org.hl7.fhir.r5.model.PrimitiveType<?> src, org.hl7.fhir.model.core.Element tgt, org.hl7.fhir.r5.model.PrimitiveType<?> regenerated, String url) {
    if (src != null && src.hasValue() && tgt != null && (regenerated == null || !src.getValueAsString().equals(regenerated.getValueAsString())))
      tgt.addExtension(url, new org.hl7.fhir.model.core.CodeType(src.getValueAsString()));
  }

  /**
   * R6 to R5: the code kept by {@link #keepR5Code} (the extension was copied onto the R5 code with the rest)
   */
  public static void restoreR5Code(org.hl7.fhir.r5.model.PrimitiveType<?> tgt, String url) {
    if (tgt != null && tgt.hasExtension(url)) {
      tgt.setValueAsString(tgt.getExtensionByUrl(url).getValue().primitiveValue());
      tgt.getExtension().removeIf(e -> url.equals(e.getUrl()));
    }
  }

  private static boolean allows(Property p, String type) {
    return p != null && allows(p.getTypeCode(), type);
  }

  private static boolean allows(String typeCode, String type) {
    if (typeCode == null)
      return false;
    for (String t : org.hl7.fhir.utilities.Utilities.simpleSplit(typeCode, "|")) {
      t = t.trim();
      if (t.contains("("))
        t = t.substring(0, t.indexOf("("));
      if (t.equals(type) || t.equals("*") || (t.equals("Quantity") && isQuantity(type)) || (isQuantityProfile(t) && isQuantityProfile(type)))
        return true;
    }
    return false;
  }

  // Quantity and its profiles are the same type (the R5 parser makes a Quantity for a SimpleQuantity element)
  private static boolean isQuantityProfile(String type) {
    return org.hl7.fhir.utilities.Utilities.existsInList(type, "Quantity", "SimpleQuantity", "MoneyQuantity");
  }

  // the profiles and specializations of Quantity are allowed wherever Quantity is
  private static boolean isQuantity(String type) {
    return org.hl7.fhir.utilities.Utilities.existsInList(type, "SimpleQuantity", "MoneyQuantity", "Age", "Count", "Distance", "Duration");
  }

  // R5 datatypes that R6 doesn't have (they go into complex extensions)
  private static boolean hasR6Type(String type) {
    return !org.hl7.fhir.utilities.Utilities.existsInList(type, "ProdCharacteristic", "SubstanceAmount", "MarketingStatus", "Population", "Contributor");
  }

  // the R5 property for name, allowing for choice elements (name[x])
  private static org.hl7.fhir.r5.model.Property r5Child(org.hl7.fhir.r5.model.Base b, String name) {
    org.hl7.fhir.r5.model.Property p = b.getChildByName(name);
    return p != null ? p : b.getChildByName(name + "[x]");
  }
}
