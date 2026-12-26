package org.hl7.fhir.convertors.conv50_N.datatypes50_N.special50_N;

import org.hl7.fhir.convertors.context.ConversionContext50_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.Property;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Carries the elements one version has and the other doesn't in cross-version extensions, and back again,
 * generically (by element name, using the models' property lists). An R5 element R6 doesn't have goes in R6 as
 * http://hl7.org/fhir/5.0/StructureDefinition/extension-[path].[element], and an R6 element R5 doesn't have goes in
 * R5 as http://hl7.org/fhir/6.0/StructureDefinition/extension-[path].[element].
 * <p>
 * {@link #carryToR6} and {@link #carryToR5} are called by the copy methods (Element50_N.copyElement,
 * Resource50_N.copyDomainResource), so every convertor gets them. An element a convertor maps itself (a renamed or
 * moved one) is listed in {@link #HANDLED}, so it isn't carried as well. The synthetic round trip cases (every
 * element of every type populated) are what checks that list: an element missing from it comes back twice.
 * <p>
 * Values whose type the other version doesn't have are carried as complex extensions by {@link CrossVersionDatatype50_N}
 */
public class CrossVersionElements50_N {

  public static String url(String type, String version, String name) {
    return "http://hl7.org/fhir/" + version + "/StructureDefinition/extension-" + type + "." + name;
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
      Property p = r6Child(src, name);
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
      // a data type R5 doesn't have (e.g. DosageDetails): the element might be a choice, so the type is recorded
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
    Property p = r6Child(src, name);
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
    Property p = r6Child(tgt, name);
    tgtExtensions.removeIf(e -> url.equals(e.getUrl()) && fits(p, e));
  }

  /**
   * R5 to R6: set the named elements of tgt from the extensions (the R5 source's getExtension()). The caller
   * should also leave these extensions out when it copies the rest
   */
  public static void extensionsToElements(List<org.hl7.fhir.r5.model.Extension> extensions, Base tgt, String version, String... names) throws FHIRException {
    extensionsToElementsForPath(extensions, tgt, tgt.fhirType(), version, names);
  }

  /**
   * As for {@link #extensionsToElements}, where the element's path isn't its fhirType()
   */
  public static void extensionsToElementsForPath(List<org.hl7.fhir.r5.model.Extension> extensions, Base tgt, String path, String version, String... names) throws FHIRException {
    for (String name : names) {
      String url = url(path, version, name);
      for (org.hl7.fhir.r5.model.Extension ext : extensions) {
        if (url.equals(ext.getUrl())) {
          Property p = r6Child(tgt, name);
          if (p == null) {
            throw new FHIRException("Unknown element " + tgt.fhirType() + "." + name);
          }
          if (!fits(p, ext))
            continue; // not a value of the element: only an extension (the caller keeps it)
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
   * R5 to R6: the extensions for the named elements of tgt that {@link #extensionsToElementsForPath} doesn't use, as their
   * value isn't one the element can have. They stay extensions, so a caller that left them all out adds these again
   */
  public static void misfitsToR6(List<org.hl7.fhir.r5.model.Extension> extensions, Base tgt, String path, List<org.hl7.fhir.model.core.Extension> tgtExtensions, String... names) throws FHIRException {
    for (String name : names)
      for (org.hl7.fhir.r5.model.Extension e : extensions)
        if (url(path, "6.0", name).equals(e.getUrl()) && !fits(r6Child(tgt, name), e))
          tgtExtensions.add(Extension50_N.convertExtension(e));
  }

  /**
   * R6 to R5: as for {@link #misfitsToR6}, for {@link #extensionsToR5Elements}
   */
  public static void misfitsToR5(List<org.hl7.fhir.model.core.Extension> extensions, org.hl7.fhir.r5.model.Base tgt, String path, List<org.hl7.fhir.r5.model.Extension> tgtExtensions, String... names) throws FHIRException {
    for (String name : names)
      for (org.hl7.fhir.model.core.Extension e : extensions)
        if (url(path, "5.0", name).equals(e.getUrl()) && !fits(r5Child(tgt, name), e))
          tgtExtensions.add(Extension50_N.convertExtension(e));
  }

  // The element names one side has and the other hasn't, per pair of model classes, so the carrying doesn't list
  // every property of every element it copies (that made a conversion several times slower)
  private static final Map<String, List<String>> R5_ONLY = new java.util.concurrent.ConcurrentHashMap<>();
  private static final Map<String, List<String>> R6_ONLY = new java.util.concurrent.ConcurrentHashMap<>();
  // the names asked about come from extension urls in the content, so only the ones the models have are cached: there is
  // a limited number of those
  private static final java.util.Set<String> HAS_ELEMENT = java.util.concurrent.ConcurrentHashMap.newKeySet();

  // the R5 properties of src (by their own names, value[x] for a choice) that tgt's R6 model has no element for
  private static List<String> r5Only(org.hl7.fhir.r5.model.Base src, Base tgt) {
    return R5_ONLY.computeIfAbsent(src.getClass().getName() + "|" + tgt.getClass().getName(), k -> {
      List<String> res = new ArrayList<>();
      String path = src.fhirType();
      for (org.hl7.fhir.r5.model.Property p : src.children()) {
        String name = p.getName().replace("[x]", "");
        if (!isBaseElement(name) && !isHandled(path, name) && r6Child(tgt, name) == null)
          res.add(p.getName());
      }
      return res;
    });
  }

  // the R6 properties of src that tgt's R5 model has no element for
  private static List<String> r6Only(Base src, org.hl7.fhir.r5.model.Base tgt) {
    return R6_ONLY.computeIfAbsent(src.getClass().getName() + "|" + tgt.getClass().getName(), k -> {
      List<String> res = new ArrayList<>();
      String path = src.fhirType();
      for (Property p : src.getChildren()) {
        String name = p.getName().replace("[x]", "");
        if (!isBaseElement(name) && !isHandled(path, name) && r5Child(tgt, name) == null)
          res.add(p.getName());
      }
      return res;
    });
  }

  // whether b's model has an element called name (a choice by its bare name)
  private static boolean hasElement(Base b, String name) {
    String key = "6|" + b.getClass().getName() + "|" + name;
    if (HAS_ELEMENT.contains(key))
      return true;
    boolean has = r6Child(b, name) != null;
    if (has)
      HAS_ELEMENT.add(key);
    return has;
  }

  private static boolean hasElement(org.hl7.fhir.r5.model.Base b, String name) {
    String key = "5|" + b.getClass().getName() + "|" + name;
    if (HAS_ELEMENT.contains(key))
      return true;
    boolean has = r5Child(b, name) != null;
    if (has)
      HAS_ELEMENT.add(key);
    return has;
  }

  // whether the element name of b has a value (false if b's model has no such element)
  private static boolean hasValue(Base b, String name) {
    if (!hasElement(b, name))
      return false;
    Base[] v = b.getNamedValue(name, false);
    return v != null && java.util.Arrays.stream(v).anyMatch(x -> x != null && !x.isEmpty());
  }

  private static boolean hasValue(org.hl7.fhir.r5.model.Base b, String name) {
    if (!hasElement(b, name))
      return false;
    org.hl7.fhir.r5.model.Property p = r5Child(b, name);
    return p != null && p.getValues().stream().anyMatch(x -> x != null && !x.isEmpty());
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
    for (String prop : r5Only(src, tgt)) {
      org.hl7.fhir.r5.model.Property p = src.getNamedProperty(prop.hashCode(), prop, false);
      if (p == null || !p.hasValues())
        continue;
      String name = prop.replace("[x]", "");
      String u = url(path, "5.0", name);
      if (tgtExtensions.stream().noneMatch(e -> u.equals(e.getUrl())))
        r5ElementsToExtensions(src, path, tgtExtensions, name);
    }
    if (!srcExtensions.isEmpty())
      newElementsToR6(src, srcExtensions, tgt, tgtExtensions);
  }

  /**
   * R5 to R6: the 6.0 extensions on src for tgt's own elements (not its descendants) become those elements, and are
   * removed from tgtExtensions. Only for an element R5 has no value for: one R5 doesn't have, or a choice whose R6 type
   * R5 doesn't allow. An extension for an element the R5 source has a value for is just an extension, and is kept as
   * it is
   */
  private static void newElementsToR6(org.hl7.fhir.r5.model.Base src, List<org.hl7.fhir.r5.model.Extension> srcExtensions, Base tgt, List<org.hl7.fhir.model.core.Extension> tgtExtensions) throws FHIRException {
    String path = tgt.fhirType();
    if (hasElement(tgt, "versionAlgorithm")) {
      for (org.hl7.fhir.r5.model.Extension ext : srcExtensions)
        if (org.hl7.fhir.convertors.VersionConvertorConstants.EXT_VERSION_ALGORITHM.equals(ext.getUrl()) && ext.hasValue() && !hasValue(tgt, "versionAlgorithm"))
          tgt.setProperty("versionAlgorithm[x]", ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(ext.getValue()));
      tgtExtensions.removeIf(e -> org.hl7.fhir.convertors.VersionConvertorConstants.EXT_VERSION_ALGORITHM.equals(e.getUrl()));
    }
    String version = "6.0";
    String prefix = "http://hl7.org/fhir/" + version + "/StructureDefinition/extension-" + path + ".";
    java.util.Set<String> names = new java.util.LinkedHashSet<>();
    for (org.hl7.fhir.r5.model.Extension ext : srcExtensions)
      if (ext.getUrl() != null && ext.getUrl().startsWith(prefix) && !ext.getUrl().substring(prefix.length()).contains("."))
        names.add(ext.getUrl().substring(prefix.length()));
    for (String name : names) {
      if (!hasElement(tgt, name) || isHandled(path, name) || hasValue(src, name))
        continue;
      // if something else already set the element, the extension is just a copy of it
      if (!hasValue(tgt, name))
        extensionsToElementsForPath(srcExtensions, tgt, path, version, name);
      String u = url(path, version, name);
      Property p = r6Child(tgt, name);
      tgtExtensions.removeIf(e -> u.equals(e.getUrl()) && fits(p, e));
    }
  }

  /**
   * R6 to R5: the reverse of {@link #carryToR6}. Every element of src that R5 doesn't have goes in a 6.0 extension
   * on tgt, and the 5.0 extensions on src become tgt's elements again (and are removed from tgtExtensions): only for
   * an element the R6 source has no value for (one R6 doesn't have, or a choice whose R5 type R6 doesn't allow)
   */
  public static void carryToR5(Base src, org.hl7.fhir.r5.model.Base tgt, List<org.hl7.fhir.model.core.Extension> srcExtensions,
      List<org.hl7.fhir.r5.model.Extension> tgtExtensions) throws FHIRException {
    if (src.isPrimitive() || src instanceof org.hl7.fhir.model.core.Extension)
      return;
    // only the same element on both sides (see carryToR6)
    if (!src.fhirType().equals(tgt.fhirType())
        && !(src instanceof org.hl7.fhir.model.core.BackboneElement && tgt instanceof org.hl7.fhir.r5.model.BackboneElement))
      return;
    String srcPath = src.fhirType();
    for (String prop : r6Only(src, tgt)) {
      if (!hasValue(src, prop.replace("[x]", "")))
        continue;
      String name = prop.replace("[x]", "");
      if ("versionAlgorithm".equals(name)) {
        // all the canonical resources use the same extension for this
        if (tgtExtensions.stream().noneMatch(e -> org.hl7.fhir.convertors.VersionConvertorConstants.EXT_VERSION_ALGORITHM.equals(e.getUrl())))
          tgtExtensions.add(new org.hl7.fhir.r5.model.Extension(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_VERSION_ALGORITHM,
            ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.model.core.DataType) src.getNamedValue(name, false)[0])));
        continue;
      }
      String u = url(srcPath, "6.0", name);
      if (tgtExtensions.stream().noneMatch(e -> u.equals(e.getUrl())))
        elementsToExtensionsForPath(src, srcPath, tgtExtensions, "6.0", name);
    }
    if (srcExtensions.isEmpty())
      return;
    String path = tgt.fhirType();
    String prefix = "http://hl7.org/fhir/5.0/StructureDefinition/extension-" + path + ".";
    java.util.Set<String> names = new java.util.LinkedHashSet<>();
    for (org.hl7.fhir.model.core.Extension ext : srcExtensions)
      if (ext.getUrl() != null && ext.getUrl().startsWith(prefix)) {
        String name = ext.getUrl().substring(prefix.length());
        if (!name.contains(".") && hasElement(tgt, name) && !isHandled(path, name) && !hasValue(src, name))
          names.add(name);
      }
    if (names.isEmpty())
      return;
    extensionsToR5Elements(srcExtensions, tgt, path, names.toArray(new String[0]));
    for (String name : names) {
      String u = url(path, "5.0", name);
      org.hl7.fhir.r5.model.Property p = r5Child(tgt, name);
      tgtExtensions.removeIf(e -> u.equals(e.getUrl()) && fits(p, e));
    }
  }

  /**
   * R6-only elements (by path) that the resource convertors map to something in R5 themselves (a renamed element, or
   * an extension with another url), so newElementsToR5/R6 leave them alone
   */
  private static final Map<String, java.util.Set<String>> HANDLED = new java.util.HashMap<>();
  static {
    // The elements the 50_N convertors map themselves (renamed, moved, or carried in an extension with its own url),
    // so the generic carrying in carryToR6 / carryToR5 leaves them to the convertor. R5 and R6 names together, by
    // path; HandledElements50_NScanner lists candidates, and the synthetic round trip cases show what is missing
    handled("Account", "covers", "parent");
    handled("Account.guarantor", "account", "limit", "rank", "responsibility");
    handled("ActivityDefinition", "dosage", "dosageInstruction");
    handled("ActorDefinition", "baseDefinition", "category", "derivedFrom", "type");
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
    handled("Claim.diagnosis", "diagnosis");
    handled("Claim.item", "subject");
    handled("Claim.procedure", "procedure");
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
    handled("DeviceAssociation", "focus", "operation", "relationship", "relationshipStatus", "statusReason");
    handled("DeviceDefinition",
      "additive", "approvalDate", "copyright", "copyrightLabel", "date", "deviceVersion", "effectivePeriod",
      "experimental", "jurisdiction", "languageCode", "lastReviewDate", "name", "outputLanguage", "owner",
      "publisher", "purpose", "status", "title", "url", "useContext", "version", "versionAlgorithm");
    handled("DeviceDefinition.hasPart", "definition");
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
    handled("Evidence.variableDefinition", "comparatorCategory", "roleSubtype", "variableRole");
    handled("EvidenceVariable", "citeAs", "definition", "relatedArtifact", "relatesTo");
    handled("ExampleScenario.actor", "definition");
    handled("ExampleScenario.process.step.operation", "definition");
    handled("ExplanationOfBenefit",
      "originalPrescription", "patient", "prescription", "request", "statusReason", "subject");
    handled("ExplanationOfBenefit.addItem", "category", "informationSequence", "subject");
    handled("ExplanationOfBenefit.careTeam", "responsible");
    handled("ExplanationOfBenefit.diagnosis", "diagnosis");
    handled("ExplanationOfBenefit.item", "subject");
    handled("ExplanationOfBenefit.item.adjudication", "decisionDate");
    handled("ExplanationOfBenefit.procedure", "procedure");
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
    handled("ImagingStudy", "procedure");
    handled("ImagingStudy.series", "laterality");
    handled("ImagingStudy.series.instance", "numberOfFrames");
    handled("List", "contributor");
    handled("Location", "code");
    handled("Measure", "basis", "compositeScoring", "reportingFrequency", "scoring", "scoringUnit", "type");
    handled("Measure.group",
      "basisRequirement", "component", "compositeScoring", "improvementNotationGuidance", "scoringPrecision", "title");
    handled("Measure.group.population", "title");
    handled("Measure.group.stratifier", "title");
    handled("Measure.group.stratifier.component", "unit", "valueSet");
    handled("Measure.supplementalData", "unit", "valueSet");
    handled("MeasureReport", "category", "improvementNotation", "messages", "scoring");
    handled("MeasureReport.group",
      "calculatedDate", "compositeScoring", "description", "improvementNotation", "improvementNotationGuidance",
      "scoring", "title", "type");
    handled("MeasureReport.group.population", "countQuantity", "description", "title");
    handled("MeasureReport.group.stratifier", "description", "title");
    handled("MeasureReport.group.stratifier.stratum.component", "description");
    handled("MeasureReport.group.stratifier.stratum.population", "countQuantity");
    handled("Medication", "batch", "instance", "packageSize");
    handled("Medication.ingredient", "role");
    handled("Medication.instance", "identifier");
    handled("MedicationAdministration", "occurence", "occurrence");
    handled("MedicationDispense", "doseAdministrationAid", "fillNumber", "renderedDosageInstruction");
    handled("MedicationRequest",
      "effectiveDosePeriod", "effectiveTiming", "isRecordOfRequest", "renderedDosageInstruction");
    handled("MedicationRequest.dispenseRequest", "destination");
    handled("MedicationStatement", "author", "renderedDosageInstruction");
    handled("MessageHeader", "author", "sender");
    handled("MessageHeader.destination", "target");
    handled("MessageHeader.source", "sender");
    handled("NutritionIntake", "consumedItem", "instantiatesCanonical", "instantiatesUri", "nutritionItem");
    handled("NutritionIntake.consumedItem", "amount", "notConsumed", "notConsumedReason", "rate", "schedule");
    handled("NutritionIntake.nutritionItem", "consumedItem", "notConsumedItem");
    handled("NutritionIntake.nutritionItem.consumedItem", "totalIntake");
    handled("NutritionOrder",
      "additive", "instantiates", "instantiatesCanonical", "instantiatesUri", "orderer", "requester");
    handled("NutritionOrder.additive", "modularType", "routeOfAdministration");
    handled("NutritionOrder.enteralFormula",
      "additive", "baseFormulaProductName", "baseFormulaType", "caloricDensity", "deliveryDevice", "maxVolumeToAdminister",
      "maxVolumeToDeliver", "productName", "routeOfAdministration", "type");
    handled("NutritionOrder.enteralFormula.additive", "type");
    handled("NutritionOrder.oralDiet", "caloricDensity", "fluidConsistencyType");
    handled("NutritionOrder.oralDiet.texture", "foodType", "type");
    handled("NutritionOrder.supplement", "caloricDensity");
    handled("NutritionProduct", "energy", "ingredientSummary", "knownAllergen");
    handled("NutritionProduct.ingredient", "allergen", "amount");
    handled("NutritionProduct.nutrient", "amount");
    handled("Observation", "context", "instantiates", "organizer", "statusReason", "supportingDevice");
    handled("ObservationDefinition", "bodySite", "bodyStructure", "device", "supportingDevice");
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
    handled("Procedure", "bodySite", "bodyStructure", "outcome");
    handled("Provenance", "why");
    handled("RelatedArtifact", "publicationDate", "publicationStatus", "url");
    handled("RelatedPerson", "role");
    handled("RequestOrchestration.action", "applicabilityBehavior");
    handled("Requirements", "imports");
    handled("Requirements.actor", "key");
    handled("Requirements.statement", "actor", "category", "partOf");
    handled("Requirements.statement.derivedFrom", "key", "reference");
    handled("ResearchStudy",
      "citeAs", "outcomeMeasure", "primaryPurposeType", "purposeType", "relatedArtifact", "relatesTo");
    handled("ResearchStudy.label", "language");
    handled("ResearchStudy.objective.outcomeMeasure",
      "comparator", "endpointAnalysisPlan", "eventHandling", "intervention", "population", "summaryMeasure");
    handled("ResearchStudy.recruitment", "description");
    handled("ResearchSubject",
      "actualComparisonGroup", "assignedComparisonGroup", "comparisonGroup", "progress", "subjectMilestone",
      "subjectState");
    handled("ResearchSubject.progress", "type");
    handled("SearchParameter", "aliasCode");
    handled("ServiceRequest",
      "asNeeded", "asNeededFor", "bodySite", "bodyStructure", "instantiatesCanonical", "instantiatesUri",
      "statusReason");
    handled("Specimen", "focus");
    handled("Specimen.collection", "bodySite", "bodyStructure");
    handled("Specimen.container", "device");
    handled("Specimen.processing", "device", "performer");
    handled("Specimen.processing.additive", "quantity");
    handled("SpecimenDefinition", "subject");
    handled("SpecimenDefinition.typeTested.container", "cap", "description", "device", "type");
    handled("SpecimenDefinition.typeTested.container.additive", "additive", "quantity", "type");
    handled("Subscription.filterBy", "event", "resource", "resourceType");
    handled("SubscriptionStatus.notificationEvent", "authorizationHint", "relatedQuery", "triggerEvent");
    handled("SubscriptionTopic", "resourceTrigger", "trigger");
    handled("SubstanceDefinition",
      "glycosylationType", "informationSource", "nucleicAcid", "polymer", "protein", "referenceInformation");
    handled("SubstanceDefinition.relationship",
      "interaction", "measurementType", "organism", "organismType", "ratioHighLimitAmount");
    handled("Task", "focus");
    handled("Task.focus", "value");
    handled("TerminologyCapabilities", "supplements");
    handled("TerminologyCapabilities.codeSystem", "supplement", "versionAlgorithm");
    handled("TerminologyCapabilities.codeSystem.version", "code", "content", "supplement", "value");
    handled("TerminologyCapabilities.implementation", "fragmentSupport", "supplementSupport");
    handled("TestReport", "description");
    handled("TestScript", "destination", "origin", "testSystem");
    handled("TestScript.setup.action.assert.requirement", "link", "reference");
    handled("Timing.repeat", "endOffset", "startOffset");
    handled("ValueSet", "scope");
    handled("ValueSet.compose.include.filter", "filter");
    handled("VisionPrescription", "basedOn", "effectiveEndDate", "groupIdentifier", "intent", "priority");
    // list in one version, one value in the other (listToChoiceR6 / choiceToListR5)
    handled("HealthcareService", "availability");
    handled("PractitionerRole", "availability");
    handled("Location", "hoursOfOperation");
    handled("ImagingSelection", "derivedFrom");
    // narrowed types (narrowToR6 / widenToR5)
    handled("Device", "definition");
    handled("Provenance", "authorization");
    handled("ArtifactAssessment", "citeAs");
    handled("Evidence", "citeAs");
    handled("Appointment.recurrenceTemplate.monthlyTemplate", "dayOfWeek", "nthWeekOfMonth");
    handled("AuditEvent", "category", "subtype", "type", "code");
    handled("ClinicalUseDefinition.contraindication", "indication");
    handled("ClinicalUseDefinition.indication", "undesirableEffect", "intendedEffect");
    handled("ImagingStudy.series.instance", "sopClass");
    handled("MedicationRequest.dispenseRequest", "dispenserInstruction");
    handled("DiagnosticReport", "conclusionCode");
    handled("Procedure", "followUp");
    handled("ClinicalUseDefinition", "subject");
    handled("AdverseEvent", "resultingEffect");
    handled("Immunization.protocolApplied", "doseNumber", "seriesDoses");
    handled("Coverage", "network");
    handled("ResearchStudy.objective", "outcomeMeasure");
    handled("ResearchStudy.outcomeMeasure", "reference", "type");
    handled("ResearchStudy.objective.outcomeMeasure", "endpoint", "type");
    // kept whole when the other version doesn't give them back (restoreR5 / restoreR6): only the convertor can tell
    // whether what was kept is still right, when there is no value
    handled("AdverseEvent", "contributingFactor", "mitigatingAction", "preventiveAction", "supportingInfo");
    handled("ArtifactAssessment", "content");
    handled("BiologicallyDerivedProduct", "productCategory");
    handled("CapabilityStatement", "rest");
    handled("DeviceAssociation", "bodyStructure", "status");
    handled("DeviceDefinition", "contact", "deviceName", "productionIdentifierInUDI", "regulatoryIdentifier");
    handled("Evidence", "statistic");
    handled("MedicationDispense", "dosageInstruction");
    handled("MedicationRequest", "dosageInstruction");
    handled("MedicationStatement", "dosage");
    handled("Observation", "bodyStructure");
    handled("RegulatedAuthorization", "case");
    handled("ResearchStudy", "comparisonGroup", "objective");
    handled("Specimen", "collection");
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

  /**
   * The other direction: R5 elements that R6 doesn't have, carried in R6 as 5.0 cross-version extensions
   * (http://hl7.org/fhir/5.0/StructureDefinition/extension-[path].[element]). R5 to R6: add the extensions for
   * the named elements of src (an R5 element whose path is path)
   */
  public static void r5ElementsToExtensions(org.hl7.fhir.r5.model.Base src, String path, List<org.hl7.fhir.model.core.Extension> extensions, String... names) throws FHIRException {
    for (String name : names) {
      org.hl7.fhir.r5.model.Property p = r5Child(src, name);
      if (p == null) {
        throw new FHIRException("Unknown element " + src.fhirType() + "." + name);
      }
      String url = url(path, "5.0", name);
      for (org.hl7.fhir.r5.model.Base v : p.getValues())
        addR6Extension(extensions, url, v);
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
          if (p != null && !fits(p, ext))
            continue; // not a value of the element: only an extension (the caller keeps it)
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
      Property p = r6Child(src, name);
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
   * R5 to R6 for a choice element whose types changed: the value, if R6 allows its type, and otherwise a 5.0
   * extension. A 6.0 extension (an R6 type R5 doesn't allow, from {@link #choiceToR5}) is the R6 value
   */
  public static void choiceToR6(org.hl7.fhir.r5.model.Base src, List<org.hl7.fhir.r5.model.Extension> srcExtensions, String path, String name,
      Base tgt, List<org.hl7.fhir.model.core.Extension> tgtExtensions) throws FHIRException {
    String url6 = url(path, "6.0", name);
    Property tp = r6Child(tgt, name);
    tgtExtensions.removeIf(e -> url6.equals(e.getUrl()) && fits(tp, e));
    org.hl7.fhir.r5.model.Property p = r5Child(src, name);
    if (hasValue(src, name)) {
      org.hl7.fhir.r5.model.Base v = p.getValues().get(0);
      if (allows(r6Child(tgt, name), v.fhirType()) && hasR6Type(v.fhirType()))
        tgt.setProperty(name + "[x]", ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.r5.model.DataType) v));
      else
        r5ElementsToExtensions(src, path, tgtExtensions, name);
    } else {
      // only when R5 has no value: one set since the conversion replaces the R6 value that was kept
      extensionsToElementsForPath(srcExtensions, tgt, path, "6.0", name);
    }
  }

  /**
   * R6 to R5: the reverse of {@link #choiceToR6}
   */
  public static void choiceToR5(Base src, List<org.hl7.fhir.model.core.Extension> srcExtensions, String path, String name,
      org.hl7.fhir.r5.model.Base tgt, List<org.hl7.fhir.r5.model.Extension> tgtExtensions) throws FHIRException {
    String url5 = url(path, "5.0", name);
    org.hl7.fhir.r5.model.Property tp = r5Child(tgt, name);
    tgtExtensions.removeIf(e -> url5.equals(e.getUrl()) && fits(tp, e));
    Property p = r6Child(src, name);
    if (hasValue(src, name)) {
      Base v = p.getValues().get(0);
      if (tp != null && allows(tp.getTypeCode(), v.fhirType()) && CrossVersionDatatype50_N.isR5Type(v))
        tgt.setProperty(name + "[x]", ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.model.core.DataType) v));
      else
        elementsToExtensionsForPath(src, path, tgtExtensions, "6.0", name);
    } else {
      extensionsToR5Elements(srcExtensions, tgt, path, name);
    }
  }

  /**
   * R5 to R6 for an element that is a list in R5 and a single value (or choice) in R6: the first value is R6's when
   * convert makes a value of a type R6 allows (convert returns null when it can't), and the rest go in 5.0 extensions on tgt (all of
   * them, in order, when the first can't be R6's). A 6.0 extension on src (an R6 value R5 can't hold, from
   * {@link #choiceToListR5}) is R6's value
   */
  public static void listToChoiceR6(org.hl7.fhir.r5.model.Base src, List<org.hl7.fhir.r5.model.Extension> srcExtensions, String name,
      Base tgt, List<org.hl7.fhir.model.core.Extension> tgtExtensions,
      java.util.function.Function<org.hl7.fhir.r5.model.Base, org.hl7.fhir.model.core.DataType> convert) throws FHIRException {
    String path = src.fhirType();
    String url6 = url(path, "6.0", name);
    Property tp = r6Child(tgt, name);
    tgtExtensions.removeIf(e -> url6.equals(e.getUrl()) && fits(tp, e));
    org.hl7.fhir.r5.model.Property p = r5Child(src, name);
    List<org.hl7.fhir.r5.model.Base> values = p == null ? new ArrayList<>() : p.getValues();
    int from = 0;
    if (!values.isEmpty()) {
      org.hl7.fhir.model.core.DataType first = convert.apply(values.get(0));
      if (first != null && allows(tp, first.fhirType())) {
        tgt.setProperty(tp.getName(), first);
        from = 1;
      }
    }
    String url5 = url(path, "5.0", name);
    for (org.hl7.fhir.r5.model.Base v : values.subList(from, values.size()))
      addR6Extension(tgtExtensions, url5, v);
    if (from == 0 && !srcExtensions.isEmpty())
      extensionsToElementsForPath(srcExtensions, tgt, path, "6.0", name);
  }

  /**
   * R6 to R5: the reverse of {@link #listToChoiceR6}. convert returns null for a value R5's list can't hold, which goes
   * in a 6.0 extension on tgt instead
   */
  public static void choiceToListR5(Base src, List<org.hl7.fhir.model.core.Extension> srcExtensions, String name,
      org.hl7.fhir.r5.model.Base tgt, List<org.hl7.fhir.r5.model.Extension> tgtExtensions,
      java.util.function.Function<Base, org.hl7.fhir.r5.model.DataType> convert) throws FHIRException {
    String path = src.fhirType();
    String url5 = url(path, "5.0", name);
    org.hl7.fhir.r5.model.Property tp = r5Child(tgt, name);
    tgtExtensions.removeIf(e -> url5.equals(e.getUrl()) && fits(tp, e));
    Property p = r6Child(src, name);
    if (p != null && p.hasValues()) {
      Base v = p.getValues().get(0);
      org.hl7.fhir.r5.model.DataType c = convert.apply(v);
      if (c != null && tp != null && allows(tp.getTypeCode(), c.fhirType()))
        tgt.setProperty(tp.getName(), c);
      else
        addR5Extension(tgtExtensions, url(path, "6.0", name), v);
    }
    if (!srcExtensions.isEmpty())
      extensionsToR5Elements(srcExtensions, tgt, path, name);
  }

  /**
   * R5 to R6 for an element whose type R6 narrowed (e.g. a CodeableReference that is a canonical in R6): to makes the R6
   * value (null when it can't), and back makes the R5 value from it again. When back(to(src)) isn't src, src is kept
   * whole in the 5.0 extension url on the R6 element that has the element (holderExtensions is its extension list), so
   * the way back ({@link #widenToR5}) is exact
   */
  public static <A extends org.hl7.fhir.r5.model.DataType, B extends org.hl7.fhir.model.core.DataType> B narrowToR6(A src,
      java.util.function.Function<A, B> to, java.util.function.Function<B, A> back, List<org.hl7.fhir.model.core.Extension> holderExtensions, String url) throws FHIRException {
    if (src == null || src.isEmpty())
      return null;
    B v = to.apply(src);
    A again = v == null ? null : back.apply(v);
    if (again == null || !again.equalsDeep(src))
      holderExtensions.add(new org.hl7.fhir.model.core.Extension(url, ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(src)));
    return v;
  }

  /**
   * R6 to R5: the reverse of {@link #narrowToR6}. holderExtensions are the R6 element's extensions, and tgtExtensions the
   * R5 one's (the extension, which the copy methods copied, is removed from them). The kept value is only used when to
   * still makes R6's value of it: if not, R6's value was changed since, and that is the one to convert
   */
  public static <A extends org.hl7.fhir.r5.model.DataType, B extends org.hl7.fhir.model.core.DataType> A widenToR5(B src, Class<A> type,
      java.util.function.Function<A, B> to, java.util.function.Function<B, A> back, List<org.hl7.fhir.model.core.Extension> holderExtensions, List<org.hl7.fhir.r5.model.Extension> tgtExtensions, String url) throws FHIRException {
    tgtExtensions.removeIf(e -> url.equals(e.getUrl()) && type.isInstance(e.getValue()));
    boolean none = src == null || src.isEmpty();
    for (org.hl7.fhir.model.core.Extension e : holderExtensions)
      if (url.equals(e.getUrl()) && e.hasValue()) {
        org.hl7.fhir.r5.model.DataType kept = ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(e.getValue());
        if (type.isInstance(kept)) {
          B made = to.apply(type.cast(kept));
          if (made == null || made.isEmpty() ? none : !none && made.equalsDeep(src))
            return type.cast(kept);
        }
      }
    return none ? null : back.apply(src);
  }

  /**
   * As for {@link #narrowToR6}, for a list: when any value doesn't come back as it was, all of them are kept in the
   * extension (in order) and R6's list is left empty
   */
  public static <A extends org.hl7.fhir.r5.model.DataType, B extends org.hl7.fhir.model.core.DataType> void narrowListToR6(List<A> src, List<B> tgt,
      java.util.function.Function<A, B> to, java.util.function.Function<B, A> back, List<org.hl7.fhir.model.core.Extension> holderExtensions, String url) throws FHIRException {
    List<B> res = new ArrayList<>();
    boolean exact = true;
    for (A a : src) {
      B v = to.apply(a);
      A again = v == null ? null : back.apply(v);
      if (again == null || !again.equalsDeep(a))
        exact = false;
      res.add(v);
    }
    if (exact)
      tgt.addAll(res);
    else
      for (A a : src)
        holderExtensions.add(new org.hl7.fhir.model.core.Extension(url, ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(a)));
  }

  /**
   * R6 to R5: the reverse of {@link #narrowListToR6}
   */
  public static <A extends org.hl7.fhir.r5.model.DataType, B extends org.hl7.fhir.model.core.DataType> void widenListToR5(List<B> src, List<A> tgt, Class<A> type,
      java.util.function.Function<B, A> back, List<org.hl7.fhir.model.core.Extension> holderExtensions, List<org.hl7.fhir.r5.model.Extension> tgtExtensions, String url) throws FHIRException {
    tgtExtensions.removeIf(e -> url.equals(e.getUrl()) && type.isInstance(e.getValue()));
    tgt.clear(); // the copy methods' generic carrying may have taken them already
    for (org.hl7.fhir.model.core.Extension e : holderExtensions)
      if (url.equals(e.getUrl()) && e.hasValue()) {
        org.hl7.fhir.r5.model.DataType kept = ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(e.getValue());
        if (type.isInstance(kept))
          tgt.add(type.cast(kept));
      }
    // when values were kept, this list was empty: what is in it was added since
    for (B v : src)
      tgt.add(back.apply(v));
  }

  /**
   * R5 to R6 for an element both versions have, with types that don't convert (e.g. R5 references where R6 has the
   * content inline): R5's values go in 5.0 extensions on tgt, and the 6.0 extensions on src (R6's values, from
   * {@link #typeChangedToR5}) are R6's values again
   */
  public static void typeChangedToR6(org.hl7.fhir.r5.model.Base src, List<org.hl7.fhir.r5.model.Extension> srcExtensions, String name,
      Base tgt, List<org.hl7.fhir.model.core.Extension> tgtExtensions) throws FHIRException {
    String path = src.fhirType();
    String url6 = url(path, "6.0", name);
    Property tp = r6Child(tgt, name);
    tgtExtensions.removeIf(e -> url6.equals(e.getUrl()) && fits(tp, e));
    r5ElementsToExtensions(src, path, tgtExtensions, name);
    if (!srcExtensions.isEmpty())
      extensionsToElementsForPath(srcExtensions, tgt, path, "6.0", name);
  }

  /**
   * R6 to R5: the reverse of {@link #typeChangedToR6}
   */
  public static void typeChangedToR5(Base src, List<org.hl7.fhir.model.core.Extension> srcExtensions, String name,
      org.hl7.fhir.r5.model.Base tgt, List<org.hl7.fhir.r5.model.Extension> tgtExtensions) throws FHIRException {
    String path = src.fhirType();
    String url5 = url(path, "5.0", name);
    org.hl7.fhir.r5.model.Property tp = r5Child(tgt, name);
    tgtExtensions.removeIf(e -> url5.equals(e.getUrl()) && fits(tp, e));
    elementsToExtensionsForPath(src, path, tgtExtensions, "6.0", name);
    if (!srcExtensions.isEmpty())
      extensionsToR5Elements(srcExtensions, tgt, path, name);
  }

  /**
   * R6 to R5, the mirror of {@link #narrowToR6}: for an element whose type R5 has narrower than R6 (e.g. an R6
   * CodeableReference that is a CodeableConcept in R5). When back(to(src)) isn't src, src is kept whole in the 6.0
   * extension url on the R5 element that has the element
   */
  public static <A extends org.hl7.fhir.r5.model.DataType, B extends org.hl7.fhir.model.core.DataType> A narrowToR5(B src,
      java.util.function.Function<B, A> to, java.util.function.Function<A, B> back, List<org.hl7.fhir.r5.model.Extension> holderExtensions, String url) throws FHIRException {
    if (src == null || src.isEmpty())
      return null;
    A v = to.apply(src);
    B again = v == null ? null : back.apply(v);
    if (again == null || !again.equalsDeep(src))
      holderExtensions.add(new org.hl7.fhir.r5.model.Extension(url, ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(src)));
    return v;
  }

  /**
   * R5 to R6: the reverse of {@link #narrowToR5}
   */
  public static <A extends org.hl7.fhir.r5.model.DataType, B extends org.hl7.fhir.model.core.DataType> B widenToR6(A src, Class<B> type,
      java.util.function.Function<B, A> to, java.util.function.Function<A, B> back, List<org.hl7.fhir.r5.model.Extension> holderExtensions, List<org.hl7.fhir.model.core.Extension> tgtExtensions, String url) throws FHIRException {
    tgtExtensions.removeIf(e -> url.equals(e.getUrl()) && type.isInstance(e.getValue()));
    boolean none = src == null || src.isEmpty();
    for (org.hl7.fhir.r5.model.Extension e : holderExtensions)
      if (url.equals(e.getUrl()) && e.hasValue()) {
        org.hl7.fhir.model.core.DataType kept = ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(e.getValue());
        if (type.isInstance(kept)) {
          A made = to.apply(type.cast(kept));
          if (made == null || made.isEmpty() ? none : !none && made.equalsDeep(src))
            return type.cast(kept);
        }
      }
    return none ? null : back.apply(src);
  }

  /**
   * As for {@link #narrowToR5}, for a list: when any value doesn't come back as it was, all of them are kept in the
   * extension (in order) and R5's list is left empty
   */
  public static <A extends org.hl7.fhir.r5.model.DataType, B extends org.hl7.fhir.model.core.DataType> void narrowListToR5(List<B> src, List<A> tgt,
      java.util.function.Function<B, A> to, java.util.function.Function<A, B> back, List<org.hl7.fhir.r5.model.Extension> holderExtensions, String url) throws FHIRException {
    List<A> res = new ArrayList<>();
    boolean exact = true;
    for (B b : src) {
      A v = to.apply(b);
      B again = v == null ? null : back.apply(v);
      if (again == null || !again.equalsDeep(b))
        exact = false;
      res.add(v);
    }
    if (exact)
      tgt.addAll(res);
    else
      for (B b : src)
        holderExtensions.add(new org.hl7.fhir.r5.model.Extension(url, ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(b)));
  }

  /**
   * R5 to R6: the reverse of {@link #narrowListToR5}
   */
  public static <A extends org.hl7.fhir.r5.model.DataType, B extends org.hl7.fhir.model.core.DataType> void widenListToR6(List<A> src, List<B> tgt, Class<B> type,
      java.util.function.Function<A, B> back, List<org.hl7.fhir.r5.model.Extension> holderExtensions, List<org.hl7.fhir.model.core.Extension> tgtExtensions, String url) throws FHIRException {
    tgtExtensions.removeIf(e -> url.equals(e.getUrl()) && type.isInstance(e.getValue()));
    tgt.clear(); // the copy methods' generic carrying may have taken them already
    for (org.hl7.fhir.r5.model.Extension e : holderExtensions)
      if (url.equals(e.getUrl()) && e.hasValue()) {
        org.hl7.fhir.model.core.DataType kept = ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType(e.getValue());
        if (type.isInstance(kept))
          tgt.add(type.cast(kept));
      }
    // when values were kept, this list was empty: what is in it was added since
    for (A v : src)
      tgt.add(back.apply(v));
  }

  /**
   * R5 to R6, for an extension the caller reads itself (and leaves out when it copies the rest): the values of the type
   * of the extensions with the url. One with a value of another type is only an extension, so it is added to tgtExtensions
   */
  public static <T extends org.hl7.fhir.r5.model.DataType> List<T> valuesR5(List<org.hl7.fhir.r5.model.Extension> srcExtensions, List<org.hl7.fhir.model.core.Extension> tgtExtensions, String url, Class<T> type) throws FHIRException {
    List<T> res = new ArrayList<>();
    for (org.hl7.fhir.r5.model.Extension e : srcExtensions)
      if (url.equals(e.getUrl())) {
        if (type.isInstance(e.getValue()))
          res.add(type.cast(e.getValue()));
        else
          tgtExtensions.add(Extension50_N.convertExtension(e));
      }
    return res;
  }

  /**
   * R6 to R5, for an extension the caller reads itself (and leaves out when it copies the rest): the values of the type
   * of the extensions with the url. One with a value of another type is only an extension, so it is added to tgtExtensions
   */
  public static <T extends org.hl7.fhir.model.core.DataType> List<T> valuesR6(List<org.hl7.fhir.model.core.Extension> srcExtensions, List<org.hl7.fhir.r5.model.Extension> tgtExtensions, String url, Class<T> type) throws FHIRException {
    List<T> res = new ArrayList<>();
    for (org.hl7.fhir.model.core.Extension e : srcExtensions)
      if (url.equals(e.getUrl())) {
        if (type.isInstance(e.getValue()))
          res.add(type.cast(e.getValue()));
        else
          tgtExtensions.add(Extension50_N.convertExtension(e));
      }
    return res;
  }

  /**
   * Whether two lists hold the same elements in the same order (for a convertor that restructures elements, to see
   * whether the other version gives them back)
   */
  public static boolean sameR5(List<? extends org.hl7.fhir.r5.model.Base> a, List<? extends org.hl7.fhir.r5.model.Base> b) {
    if (a.size() != b.size())
      return false;
    for (int i = 0; i < a.size(); i++)
      if (!a.get(i).equalsDeep(b.get(i)))
        return false;
    return true;
  }

  public static boolean sameR6(List<? extends Base> a, List<? extends Base> b) {
    if (a.size() != b.size())
      return false;
    for (int i = 0; i < a.size(); i++)
      if (!a.get(i).equalsDeep(b.get(i)))
        return false;
    return true;
  }

  /**
   * Whether any of the named elements of src has a value (so a convertor only checks the elements that are there)
   */
  public static boolean hasAnyValue(Base src, String... names) {
    for (String name : names)
      if (hasValue(src, name))
        return true;
    return false;
  }

  public static boolean hasR5Extension(List<org.hl7.fhir.r5.model.Extension> extensions, String url) {
    return extensions.stream().anyMatch(e -> url.equals(e.getUrl()));
  }

  public static boolean hasR6Extension(List<org.hl7.fhir.model.core.Extension> extensions, String url) {
    return extensions.stream().anyMatch(e -> url.equals(e.getUrl()));
  }

  /**
   * R5 to R6 for an element a convertor restructures: again is what the way back makes of tgt. When the R5 element
   * name of src isn't what again has, src's values are kept whole in 5.0 extensions on tgt (tgtExtensions), and
   * {@link #restoreR5} uses them on the way back
   */
  public static void keepR5IfNotRegenerated(org.hl7.fhir.r5.model.Base src, org.hl7.fhir.r5.model.Base again, String name, List<org.hl7.fhir.model.core.Extension> tgtExtensions) throws FHIRException {
    org.hl7.fhir.r5.model.Property a = r5Child(src, name);
    org.hl7.fhir.r5.model.Property b = r5Child(again, name);
    if (a != null && b != null && !sameButForEmptyR5(a.getValues(), b.getValues()))
      r5ElementsToExtensions(src, src.fhirType(), tgtExtensions, name);
  }

  /**
   * R6 to R5: when R5 values of the element name were kept by {@link #keepR5IfNotRegenerated}, they replace what the
   * convertor made of tgt's element (the extensions are removed from tgtExtensions). They are only used when R6 still has
   * what they were converted to: if not, the R6 element was changed since, and what the convertor made of it stays
   */
  public static void restoreR5(List<org.hl7.fhir.model.core.Extension> srcExtensions, org.hl7.fhir.r5.model.Base tgt, String name, List<org.hl7.fhir.r5.model.Extension> tgtExtensions) throws FHIRException {
    String path = tgt.fhirType();
    String url = url(path, "5.0", name);
    org.hl7.fhir.r5.model.Property p = r5Child(tgt, name);
    tgtExtensions.removeIf(e -> url.equals(e.getUrl()) && fits(p, e));
    if (srcExtensions.stream().noneMatch(e -> url.equals(e.getUrl()) && fits(p, e)))
      return;
    org.hl7.fhir.r5.model.Resource kept = newR5Resource(path);
    extensionsToR5Elements(srcExtensions, kept, path, name);
    if (!sameR5(notEmptyR5(madeAgainR5(kept, name, url)), notEmptyR5(p.getValues())))
      return;
    for (org.hl7.fhir.r5.model.Base v : new ArrayList<>(p.getValues()))
      tgt.removeChild(p.getName(), v);
    for (org.hl7.fhir.r5.model.Base v : r5Child(kept, name).getValues())
      tgt.setProperty(p.getName(), v);
  }

  // what the element name of r is after a conversion to R6 and back, without the extension that keeps it
  private static List<org.hl7.fhir.r5.model.Base> madeAgainR5(org.hl7.fhir.r5.model.Resource r, String name, String url) throws FHIRException {
    org.hl7.fhir.model.core.Resource converted = ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertResource(r);
    if (converted instanceof org.hl7.fhir.model.core.DomainResource)
      ((org.hl7.fhir.model.core.DomainResource) converted).getExtensionList().removeIf(e -> url.equals(e.getUrl()));
    return r5Child(ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertResource(converted), name).getValues();
  }

  /**
   * R6 to R5, the mirror of {@link #keepR5IfNotRegenerated}
   */
  public static void keepR6IfNotRegenerated(Base src, Base again, String name, List<org.hl7.fhir.r5.model.Extension> tgtExtensions) throws FHIRException {
    Property a = r6Child(src, name);
    Property b = r6Child(again, name);
    if (a != null && b != null && !sameButForEmptyR6(a.getValues(), b.getValues()))
      elementsToExtensionsForPath(src, src.fhirType(), tgtExtensions, "6.0", name);
  }

  /**
   * R5 to R6, the mirror of {@link #restoreR5}
   */
  public static void restoreR6(List<org.hl7.fhir.r5.model.Extension> srcExtensions, Base tgt, String name, List<org.hl7.fhir.model.core.Extension> tgtExtensions) throws FHIRException {
    String path = tgt.fhirType();
    String url = url(path, "6.0", name);
    Property p = r6Child(tgt, name);
    tgtExtensions.removeIf(e -> url.equals(e.getUrl()) && fits(p, e));
    if (srcExtensions.stream().noneMatch(e -> url.equals(e.getUrl()) && fits(p, e)))
      return;
    org.hl7.fhir.model.core.Resource kept = newR6Resource(path);
    extensionsToElementsForPath(srcExtensions, kept, path, "6.0", name);
    if (!sameR6(notEmptyR6(madeAgainR6(kept, name, url)), notEmptyR6(p.getValues())))
      return;
    for (Base v : new ArrayList<>(p.getValues()))
      tgt.removeChild(p.getName(), v);
    for (Base v : r6Child(kept, name).getValues())
      tgt.setProperty(p.getName(), v);
  }

  // what the element name of r is after a conversion to R5 and back, without the extension that keeps it
  private static List<Base> madeAgainR6(org.hl7.fhir.model.core.Resource r, String name, String url) throws FHIRException {
    org.hl7.fhir.r5.model.Resource converted = ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertResource(r);
    if (converted instanceof org.hl7.fhir.r5.model.DomainResource)
      ((org.hl7.fhir.r5.model.DomainResource) converted).getExtension().removeIf(e -> url.equals(e.getUrl()));
    return r6Child(ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertResource(converted), name).getValues();
  }

  private static org.hl7.fhir.r5.model.Resource newR5Resource(String type) throws FHIRException {
    return org.hl7.fhir.r5.model.ResourceFactory.createResource(type);
  }

  private static org.hl7.fhir.model.core.Resource newR6Resource(String type) throws FHIRException {
    return (org.hl7.fhir.model.core.Resource) org.hl7.fhir.model.core.ResourceFactory.createResourceOrType(type);
  }

  private static List<org.hl7.fhir.r5.model.Base> notEmptyR5(List<org.hl7.fhir.r5.model.Base> values) {
    return values.stream().filter(v -> v != null && !v.isEmpty()).collect(java.util.stream.Collectors.toList());
  }

  private static List<Base> notEmptyR6(List<Base> values) {
    return values.stream().filter(v -> v != null && !v.isEmpty()).collect(java.util.stream.Collectors.toList());
  }

  /**
   * As sameR5, but an empty element anywhere in either list doesn't count: the convertors drop an empty element (an
   * entry in a list of codes that has no value, say), so it never comes back, and that isn't a reason to keep the
   * whole element in an extension
   */
  private static boolean sameButForEmptyR5(List<org.hl7.fhir.r5.model.Base> a, List<org.hl7.fhir.r5.model.Base> b) {
    if (sameR5(a, b))
      return true;
    List<org.hl7.fhir.r5.model.Base> va = notEmptyR5(a);
    List<org.hl7.fhir.r5.model.Base> vb = notEmptyR5(b);
    if (va.size() != vb.size())
      return false;
    for (int i = 0; i < va.size(); i++)
      if (!sameButForEmptyR5(va.get(i), vb.get(i)))
        return false;
    return true;
  }

  private static boolean sameButForEmptyR5(org.hl7.fhir.r5.model.Base a, org.hl7.fhir.r5.model.Base b) {
    if (a.equalsDeep(b))
      return true;
    if (!a.fhirType().equals(b.fhirType()) || a.isPrimitive() != b.isPrimitive())
      return false;
    if (a.isPrimitive() && !java.util.Objects.equals(a.primitiveValue(), b.primitiveValue()))
      return false;
    List<org.hl7.fhir.r5.model.Property> pa = a.children();
    List<org.hl7.fhir.r5.model.Property> pb = b.children();
    if (pa.size() != pb.size())
      return false;
    for (int i = 0; i < pa.size(); i++) {
      if (!pa.get(i).getName().equals(pb.get(i).getName()) || !sameButForEmptyR5(pa.get(i).getValues(), pb.get(i).getValues()))
        return false;
    }
    return true;
  }

  /** as sameButForEmptyR5 */
  private static boolean sameButForEmptyR6(List<Base> a, List<Base> b) {
    if (sameR6(a, b))
      return true;
    List<Base> va = notEmptyR6(a);
    List<Base> vb = notEmptyR6(b);
    if (va.size() != vb.size())
      return false;
    for (int i = 0; i < va.size(); i++)
      if (!sameButForEmptyR6(va.get(i), vb.get(i)))
        return false;
    return true;
  }

  private static boolean sameButForEmptyR6(Base a, Base b) {
    if (a.equalsDeep(b))
      return true;
    if (!a.fhirType().equals(b.fhirType()) || a.isPrimitive() != b.isPrimitive())
      return false;
    if (a.isPrimitive() && !java.util.Objects.equals(a.primitiveValue(), b.primitiveValue()))
      return false;
    List<Property> pa = a.getChildren();
    List<Property> pb = b.getChildren();
    if (pa.size() != pb.size())
      return false;
    for (int i = 0; i < pa.size(); i++) {
      if (!pa.get(i).getName().equals(pb.get(i).getName()) || !sameButForEmptyR6(pa.get(i).getValues(), pb.get(i).getValues()))
        return false;
    }
    return true;
  }

  // whether a cross-version extension for the element p holds a value p can have. One that doesn't wasn't made by these
  // convertors: it is kept as any other extension is
  private static boolean fits(Property p, org.hl7.fhir.r5.model.Extension ext) {
    return p != null && fits(p.getTypeCode(), ext.hasValue() ? ext.getValue().fhirType() : null, originalType(ext));
  }

  private static boolean fits(Property p, org.hl7.fhir.model.core.Extension ext) {
    return p != null && fits(p.getTypeCode(), ext.hasValue() ? ext.getValue().fhirType() : null, originalType(ext));
  }

  private static boolean fits(org.hl7.fhir.r5.model.Property p, org.hl7.fhir.model.core.Extension ext) {
    return p != null && fits(p.getTypeCode(), ext.hasValue() ? ext.getValue().fhirType() : null, originalType(ext));
  }

  private static boolean fits(org.hl7.fhir.r5.model.Property p, org.hl7.fhir.r5.model.Extension ext) {
    return p != null && fits(p.getTypeCode(), ext.hasValue() ? ext.getValue().fhirType() : null, originalType(ext));
  }

  private static boolean fits(String typeCode, String valueType, String originalType) {
    String type = originalType != null ? originalType : valueType;
    if (type != null)
      return allows(typeCode, type);
    // no value: the content of a backbone element (which has no type, or the path of the one it is the same as)
    return org.hl7.fhir.utilities.Utilities.noString(typeCode) || typeCode.startsWith("@") || "BackboneElement".equals(typeCode) || "Element".equals(typeCode);
  }

  // the type addR5Extension and addR6Extension recorded, for a type the other version doesn't have
  private static String originalType(org.hl7.fhir.r5.model.Extension ext) {
    String t = ext.hasValue() ? ext.getValue().getExtensionString(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE) : null;
    return t != null ? t : ext.getExtensionString(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE);
  }

  private static String originalType(org.hl7.fhir.model.core.Extension ext) {
    String t = ext.hasValue() ? ext.getValue().getExtensionString(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE) : null;
    return t != null ? t : ext.getExtensionString(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE);
  }

  // an R5 value in a 5.0 extension (see r5ElementsToExtensions)
  private static void addR6Extension(List<org.hl7.fhir.model.core.Extension> extensions, String url, org.hl7.fhir.r5.model.Base v) throws FHIRException {
    if (v.isEmpty())
      return;
    if (v instanceof org.hl7.fhir.r5.model.Enumeration) {
      org.hl7.fhir.model.core.CodeType code = new org.hl7.fhir.model.core.CodeType(v.primitiveValue());
      ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement((org.hl7.fhir.r5.model.Element) v, code);
      extensions.add(new org.hl7.fhir.model.core.Extension(url, code));
    } else if (v instanceof org.hl7.fhir.r5.model.DataType && hasR6Type(v.fhirType())) {
      extensions.add(new org.hl7.fhir.model.core.Extension(url, ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().convertType((org.hl7.fhir.r5.model.DataType) v)));
    } else {
      org.hl7.fhir.model.core.Extension ext = CrossVersionDatatype50_N.convertR5ElementToExtension(url, v);
      // a data type R6 doesn't have (Contributor): the element might be a choice, so the type is recorded
      if (!v.fhirType().contains("."))
        ext.addExtension(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE, new org.hl7.fhir.model.core.CodeType(v.fhirType()));
      extensions.add(ext);
    }
  }

  /**
   * R6 to R5 for a code: tgt is the R5 code the enumeration convertor made. If it has no R5 code (the R6 code isn't in
   * the R5 value set), the R6 code goes in a 6.0 extension on the R5 element. If the R6 element carries a 5.0
   * extension (an R5 code R6 doesn't have, from {@link #toR6Code}), that's the R5 code
   */
  public static <T extends Enum<?>> org.hl7.fhir.r5.model.Enumeration<T> toR5Code(org.hl7.fhir.model.core.Enumeration<?> src,
      org.hl7.fhir.r5.model.Enumeration<T> tgt, String path, String name) {
    if (tgt == null)
      return null;
    String url5 = url(path, "5.0", name);
    String url6 = url(path, "6.0", name);
    // a code R6 has since been given replaces the one that was kept
    if (codeOf(src) != null)
      tgt.getExtension().removeIf(e -> isCode(e, url5, tgt));
    org.hl7.fhir.r5.model.Extension kept = tgt.getExtension().stream().filter(e -> isCode(e, url5, tgt)).findFirst().orElse(null);
    if (kept != null) {
      tgt.setValueAsString(kept.getValue().primitiveValue());
      tgt.getExtension().removeIf(e -> isCode(e, url5, tgt));
    } else if (src != null && src.getValue() != null && isNull(tgt.getValue()) && tgt.getExtension().stream().noneMatch(e -> url6.equals(e.getUrl()) && e.getValue() instanceof org.hl7.fhir.r5.model.CodeType)) {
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
    String url5 = url(path, "5.0", name);
    String url6 = url(path, "6.0", name);
    // a code R5 has since been given replaces the one that was kept
    if (codeOf(src) != null)
      tgt.getExtensionList().removeIf(e -> isCode(e, url6, tgt));
    org.hl7.fhir.model.core.Extension kept = tgt.getExtensionList().stream().filter(e -> isCode(e, url6, tgt)).findFirst().orElse(null);
    if (kept != null) {
      tgt.setValueAsString(kept.getValue().primitiveValue());
      tgt.getExtensionList().removeIf(e -> isCode(e, url6, tgt));
    } else if (src != null && src.getValue() != null && !isNull(src.getValue()) && isNull(tgt.getValue()) && tgt.getExtensionList().stream().noneMatch(e -> url5.equals(e.getUrl()) && e.getValue() instanceof org.hl7.fhir.model.core.CodeType)) {
      tgt.setValue(null);
      tgt.addExtension(url5, new org.hl7.fhir.model.core.CodeType(src.getValueAsString()));
    }
    return tgt;
  }

  // whether e is the extension url with a code that code (an enumeration, or any code) can have. Another one wasn't made
  // by these convertors: it is kept as any other extension is
  private static boolean isCode(org.hl7.fhir.r5.model.Extension e, String url, org.hl7.fhir.r5.model.PrimitiveType<?> code) {
    return url.equals(e.getUrl()) && e.getValue() instanceof org.hl7.fhir.r5.model.CodeType && e.getValue().hasPrimitiveValue()
      && (!(code instanceof org.hl7.fhir.r5.model.Enumeration) || isValidCode(c -> ((org.hl7.fhir.r5.model.Enumeration<?>) code).getEnumFactory().fromCode(c) != null, e.getValue().primitiveValue()));
  }

  private static boolean isCode(org.hl7.fhir.model.core.Extension e, String url, org.hl7.fhir.model.core.PrimitiveType<?> code) {
    return url.equals(e.getUrl()) && e.getValue() instanceof org.hl7.fhir.model.core.CodeType && e.getValue().hasPrimitiveValue()
      && (!(code instanceof org.hl7.fhir.model.core.Enumeration) || isValidCode(c -> ((org.hl7.fhir.model.core.Enumeration<?>) code).getEnumFactory().fromCode(c) != null, e.getValue().primitiveValue()));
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
    // with the id and extensions, which the convertor copied to the code
    org.hl7.fhir.model.core.CodeableConcept regenerated = tgt.hasValue() && !"?".equals(tgt.getValueAsString()) ? back.apply((T) tgt.copy()) : null;
    if (regenerated == null || !regenerated.equalsDeep(src)) {
      tgt.getExtension().clear();
      tgt.setId(null);
      tgt.addExtension(url, org.hl7.fhir.convertors.conv50_N.datatypes50_N.general50_N.CodeableConcept50_N.convertCodeableConcept(src));
    }
    return tgt;
  }

  /**
   * R5 to R6: the reverse of {@link #conceptToR5Code}: the concept kept in the extension url on src, if to still makes
   * the code of src from it, or else (no concept was kept, or the code was changed since) converted, which is what the
   * convertor made of the R5 code
   */
  public static org.hl7.fhir.model.core.CodeableConcept r5CodeToConcept(org.hl7.fhir.r5.model.PrimitiveType<?> src, org.hl7.fhir.model.core.CodeableConcept converted,
      java.util.function.Function<org.hl7.fhir.model.core.CodeableConcept, ? extends org.hl7.fhir.r5.model.PrimitiveType<?>> to, String url) throws FHIRException {
    if (src == null || !src.hasExtension(url) || !(src.getExtensionByUrl(url).getValue() instanceof org.hl7.fhir.r5.model.CodeableConcept))
      return converted;
    org.hl7.fhir.model.core.CodeableConcept kept = org.hl7.fhir.convertors.conv50_N.datatypes50_N.general50_N.CodeableConcept50_N.convertCodeableConcept((org.hl7.fhir.r5.model.CodeableConcept) src.getExtensionByUrl(url).getValue());
    org.hl7.fhir.r5.model.PrimitiveType<?> made = to.apply(kept);
    if (java.util.Objects.equals(codeOf(made), codeOf(src))) {
      // with the id and extensions the code was given since
      ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement(src, kept, url);
      return kept;
    }
    if (converted != null)
      converted.getExtensionList().removeIf(e -> url.equals(e.getUrl()));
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
    // with the id and extensions, which the convertor copied to the code
    org.hl7.fhir.r5.model.CodeableConcept regenerated = tgt.hasValue() && !"?".equals(tgt.getValueAsString())
      ? back.apply((T) tgt.copy(java.util.EnumSet.noneOf(org.hl7.fhir.model.Base.CopyObjectOptions.class))) : null;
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
  public static org.hl7.fhir.r5.model.CodeableConcept r6CodeToConcept(org.hl7.fhir.model.core.PrimitiveType<?> src, org.hl7.fhir.r5.model.CodeableConcept converted,
      java.util.function.Function<org.hl7.fhir.r5.model.CodeableConcept, ? extends org.hl7.fhir.model.core.PrimitiveType<?>> to, String url) throws FHIRException {
    if (src == null || !src.hasExtension(url) || !(src.getExtensionByUrl(url).getValue() instanceof org.hl7.fhir.model.core.CodeableConcept))
      return converted;
    org.hl7.fhir.r5.model.CodeableConcept kept = org.hl7.fhir.convertors.conv50_N.datatypes50_N.general50_N.CodeableConcept50_N.convertCodeableConcept((org.hl7.fhir.model.core.CodeableConcept) src.getExtensionByUrl(url).getValue());
    org.hl7.fhir.model.core.PrimitiveType<?> made = to.apply(kept);
    if (java.util.Objects.equals(codeOf(made), codeOf(src))) {
      // with the id and extensions the code was given since
      ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement(src, kept, url);
      return kept;
    }
    if (converted != null)
      converted.getExtension().removeIf(e -> url.equals(e.getUrl()));
    return converted;
  }

  /**
   * Whether check (a model's isValidCode) says code is valid. The R5 model's isValidCode throws for a code it doesn't
   * know (unless invalid codes are configured to be accepted), rather than saying no
   */
  public static boolean isValidCode(java.util.function.Predicate<String> check, String code) {
    try {
      return code != null && check.test(code);
    } catch (FHIRException | IllegalArgumentException e) { // an enum factory throws the second
      return false;
    }
  }

  /**
   * The code, or null if there is none: an enumeration with only an id or extensions may have no value, or the NULL
   * constant, which is written as "?"
   */
  public static String codeOf(org.hl7.fhir.r5.model.PrimitiveType<?> e) {
    return e == null || (e instanceof org.hl7.fhir.r5.model.Enumeration && isNull(((org.hl7.fhir.r5.model.Enumeration<?>) e).getValue())) ? null : e.getValueAsString();
  }

  public static String codeOf(org.hl7.fhir.model.core.PrimitiveType<?> e) {
    return e == null || (e instanceof org.hl7.fhir.model.core.Enumeration && isNull(((org.hl7.fhir.model.core.Enumeration<?>) e).getValue())) ? null : e.getValueAsString();
  }

  // the enumeration convertors use the NULL constant for 'no matching code'
  private static boolean isNull(Enum<?> e) {
    return e == null || "NULL".equals(e.name());
  }

  /**
   * R6 to R5: the code kept by {@link #keepUnknownR5Code} (the extension was copied onto the R5 code with the rest)
   */
  public static void restoreR5Code(org.hl7.fhir.r5.model.PrimitiveType<?> tgt, String url) {
    if (tgt == null)
      return;
    org.hl7.fhir.r5.model.Extension kept = tgt.getExtension().stream().filter(e -> isCode(e, url, tgt)).findFirst().orElse(null);
    if (kept != null) {
      tgt.getExtension().removeIf(e -> isCode(e, url, tgt));
      if (codeOf(tgt) == null) // a code set since the conversion replaces the one that was kept
        tgt.setValueAsString(kept.getValue().primitiveValue());
    }
  }

  /**
   * Whether R6's element name of tgt allows the type of the (R6) value v (for a convertor that maps a choice itself)
   */
  public static boolean allowsR6(Base tgt, String name, Base v) {
    return allows(r6Child(tgt, name), v.fhirType());
  }

  /**
   * Whether R5's element name of tgt allows the type of the (R5) value v
   */
  public static boolean allowsR5(org.hl7.fhir.r5.model.Base tgt, String name, org.hl7.fhir.r5.model.Base v) {
    org.hl7.fhir.r5.model.Property p = r5Child(tgt, name);
    return p != null && allows(p.getTypeCode(), v.fhirType());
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
    return !"Contributor".equals(type);
  }

  // the R5 property for name, allowing for choice elements (name[x])
  // (by the generated name switch: getChildByName lists every property to find one)
  private static org.hl7.fhir.r5.model.Property r5Child(org.hl7.fhir.r5.model.Base b, String name) {
    org.hl7.fhir.r5.model.Property p = b.getNamedProperty(name.hashCode(), name, false);
    if (p == null)
      p = b.getNamedProperty((name + "[x]").hashCode(), name + "[x]", false);
    if (p == null)
      p = b.getChildByName(name);
    return p != null ? p : b.getChildByName(name + "[x]");
  }

  // the R6 property for name, allowing for choice elements (name[x])
  private static Property r6Child(Base b, String name) {
    Property p = b.getNamedProperty(name, false);
    if (p == null)
      p = b.getNamedProperty(name + "[x]", false);
    return p != null ? p : b.getChildByName(name);
  }
}
