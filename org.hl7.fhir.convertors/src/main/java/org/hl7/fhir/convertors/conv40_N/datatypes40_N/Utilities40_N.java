package org.hl7.fhir.convertors.conv40_N.datatypes40_N;

import org.hl7.fhir.convertors.VersionConvertorConstants;
import org.hl7.fhir.convertors.context.ConversionContext40_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.Enumerations.FHIRTypes;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.utilities.Utilities;

public class Utilities40_N {

  public static void convertType(org.hl7.fhir.r4.model.PrimitiveType<?> src, org.hl7.fhir.model.core.Enumeration<FHIRTypes> tgt) {
    // the element, not just its value, so its id and extensions come too (but not a Base marker)
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt, VersionConvertorConstants.EXT_BASE_TYPE_MARKERS);
    String code = src.primitiveValue();
    if (hasBaseMarker(src)) {
      tgt.setValue(FHIRTypes.BASE);

    } else if (Utilities.existsInList(code, "Media")) {
      setType(tgt, code, "DocumentReference");
    
    } else if (Utilities.existsInList(code, "DeviceUseStatement")) {
      setType(tgt, code, "DeviceUsage");
    
    } else if (Utilities.existsInList(code, "DocumentManifest")) {
      setType(tgt, code, "List");
    
    } else if (Utilities.existsInList(code, "MedicinalProduct")) {
      setType(tgt, code, "MedicinalProductDefinition");
    
    } else if (Utilities.existsInList(code, "MedicinalProductAuthorization")) {
      setType(tgt, code, "RegulatedAuthorization");
    
    } else if (Utilities.existsInList(code, "RequestGroup")) {
      setType(tgt, code, "RequestOrchestration");

    } else if (Utilities.existsInList(code, "MedicinalProductIngredient")) {
      setType(tgt, code, "Ingredient");

    } else if (Utilities.existsInList(code, "MedicinalProductManufactured")) {
      setType(tgt, code, "ManufacturedItemDefinition");

    } else if (Utilities.existsInList(code, "MedicinalProductPackaged")) {
      setType(tgt, code, "PackagedProductDefinition");

    } else if (Utilities.existsInList(code, "MedicinalProductPharmaceutical")) {
      setType(tgt, code, "AdministrableProductDefinition");

    } else if (Utilities.existsInList(code, "SubstanceSpecification")) {
      setType(tgt, code, "SubstanceDefinition");

    } else if (Utilities.existsInList(code, "MedicinalProductContraindication", "MedicinalProductIndication", "MedicinalProductInteraction", "MedicinalProductUndesirableEffect", "ClinicalUseDefinition")) {
      setType(tgt, code, "SubstanceDefinition");

    } else if (Utilities.existsInList(code, "EffectEvidenceSynthesis", "CatalogEntry", "ResearchDefinition", "ResearchElementDefinition", "RiskEvidenceSynthesis",
        "Contributor", "ProdCharacteristic", "SubstanceAmount")) {
      setType(tgt, code, "Basic");

    } else if (Utilities.existsInList(code, "Any")) {
      // R5 renamed Any to Resource. setType keeps the original code in the extension, so
      // converting back restores Any rather than leaving Resource behind
      setType(tgt, code, "Resource");
    
    } else {
      tgt.setValue(org.hl7.fhir.model.core.Enumerations.FHIRTypes.fromCode(code));
    }
  }

  private static void setType(org.hl7.fhir.model.core.Enumeration<FHIRTypes> tgt, String original, String value) {
    tgt.setValueAsString(value);
    tgt.addExtension(new Extension().setUrl(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE).setValue(new CodeType(original))); 
  }

  /**
   * @param baseMarker the cross-version extension that records Base for this element, if the type is Base
   *   (VersionConvertorConstants.EXT_PARAMDEF_TYPE_R5 or EXT_DATAREQ_TYPE_R5)
   */
  public static void convertType(org.hl7.fhir.model.core.Enumeration<FHIRTypes> src, org.hl7.fhir.r4.model.CodeType tgt, String baseMarker) {
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt, VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE);
    if (src.hasExtension(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE)) {
      tgt.setValueAsString(src.getExtensionString(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE));
    } else if (src.hasValue()) {
      setR4TypeCode(tgt, src.asStringValue(), baseMarker);
    }
  }

  /**
   * R4 has no Base type code (R5 added it): R4 Type is 'any kind of data type' and Any is 'any kind of
   * resource', and nothing covers both. Base becomes Type, the nearer of the two for the values that have
   * it (e.g. CQL parameters), and the baseMarker extension records Base, so converting back restores it
   */
  private static void setR4TypeCode(org.hl7.fhir.r4.model.PrimitiveType<?> tgt, String code, String baseMarker) {
    if ("Base".equals(code)) {
      tgt.setValueAsString("Type");
      tgt.addExtension(new org.hl7.fhir.r4.model.Extension().setUrl(baseMarker).setValue(new org.hl7.fhir.r4.model.CodeType("Base")));
    } else {
      tgt.setValueAsString(code);
    }
  }

  private static boolean hasBaseMarker(org.hl7.fhir.r4.model.Element src) {
    for (String url : VersionConvertorConstants.EXT_BASE_TYPE_MARKERS) {
      if (src.hasExtension(url) && "Base".equals(src.getExtensionByUrl(url).getValue().primitiveValue())) {
        return true;
      }
    }
    return false;
  }

  /**
   * R4 OperationDefinition.parameter.type is a code from all-types, which includes Any. In R6 the element is
   * a uri from fhir-types, which has no Any - the same intent is spelled Resource there (hence targetProfile:
   * "If type is 'Resource', then this constrains the allowed resource types"). Any and Resource are both
   * valid R4 codes, so the original is kept in an extension: that is the only way the reverse conversion can
   * tell a converted Any from a Resource that was always a Resource
   */
  public static org.hl7.fhir.model.core.UriType convertParameterType(org.hl7.fhir.r4.model.CodeType src) {
    org.hl7.fhir.model.core.UriType tgt = src.hasValue() ? new org.hl7.fhir.model.core.UriType(src.getValueAsString()) : new org.hl7.fhir.model.core.UriType();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt, VersionConvertorConstants.EXT_BASE_TYPE_MARKERS);
    if (hasBaseMarker(src)) {
      tgt.setValue("Base");
    } else if ("Any".equals(src.getValueAsString())) {
      tgt.setValue("Resource");
      tgt.addExtension(new Extension().setUrl(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE).setValue(new CodeType("Any")));
    }
    return tgt;
  }

  public static org.hl7.fhir.r4.model.CodeType convertParameterType(org.hl7.fhir.model.core.UriType src) {
    org.hl7.fhir.r4.model.CodeType tgt = new org.hl7.fhir.r4.model.CodeType();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt, VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE);
    if (src.hasExtension(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE)) {
      tgt.setValueAsString(src.getExtensionString(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE));
    } else if (src.hasValue()) {
      setR4TypeCode(tgt, src.getValueAsString(), VersionConvertorConstants.EXT_OPDEF_PARAM_TYPE_R5);
    }
    return tgt;
  }

  /**
   * R4 Immunization.protocolApplied.doseNumber[x] and seriesDoses[x] are positiveInt|string choices, but
   * CodeableConcepts in R6. The value goes into CodeableConcept.text, and the primitive's id and extensions move
   * to the CodeableConcept - including where the element has no value at all because it only carries extensions
   * (e.g. a data absent reason). Where the source was a positiveInt, that is recorded, so that the original type
   * can be restored converting back
   */
  public static org.hl7.fhir.model.core.CodeableConcept convertPositiveIntOrStringToCodeableConcept(org.hl7.fhir.r4.model.Type src) throws FHIRException {
    if (src == null) {
      return null;
    }
    org.hl7.fhir.model.core.CodeableConcept tgt = new org.hl7.fhir.model.core.CodeableConcept();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.primitiveValue() != null) {
      tgt.setText(src.primitiveValue());
    }
    if (src instanceof org.hl7.fhir.r4.model.PositiveIntType) {
      tgt.addExtension(new Extension().setUrl(VersionConvertorConstants.EXT_ORIGINAL_DATATYPE).setValue(new CodeType("positiveInt")));
    }
    return tgt;
  }

  /**
   * The other half of convertPositiveIntOrStringToCodeableConcept: rebuild the R4 choice from the R6
   * CodeableConcept's text, using the recorded original type where there is one, and defaulting to string where
   * there isn't
   */
  public static org.hl7.fhir.r4.model.Type convertCodeableConceptToPositiveIntOrString(org.hl7.fhir.model.core.CodeableConcept src) throws FHIRException {
    if (src == null) {
      return null;
    }
    org.hl7.fhir.r4.model.PrimitiveType<?> tgt = "positiveInt".equals(src.getExtensionString(VersionConvertorConstants.EXT_ORIGINAL_DATATYPE)) ?
        new org.hl7.fhir.r4.model.PositiveIntType() : new org.hl7.fhir.r4.model.StringType();
    if (src.hasText()) {
      tgt.setValueAsString(src.getText());
    }
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt, VersionConvertorConstants.EXT_ORIGINAL_DATATYPE);
    return tgt;
  }


  /**
   * As for {@link #convertCodeableConceptToPositiveIntOrString(org.hl7.fhir.model.core.CodeableConcept)}, but if the
   * concept has more than text (codings), the whole concept goes on the R4 value in the extension url
   */
  public static org.hl7.fhir.r4.model.Type convertCodeableConceptToPositiveIntOrString(org.hl7.fhir.model.core.CodeableConcept src, String url) throws FHIRException {
    org.hl7.fhir.r4.model.Type tgt = convertCodeableConceptToPositiveIntOrString(src);
    // (the concept's id is the value's, and comes back with it; the text's id and extensions have nowhere else to go)
    if (tgt != null && (src.hasCoding() || src.getTextElement().hasId() || src.getTextElement().hasExtension())) {
      org.hl7.fhir.r4.model.CodeableConcept cc = (org.hl7.fhir.r4.model.CodeableConcept) ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().convertType(src);
      cc.getExtension().removeIf(e -> VersionConvertorConstants.EXT_ORIGINAL_DATATYPE.equals(e.getUrl()));
      ((org.hl7.fhir.r4.model.Element) tgt).addExtension(url, cc);
    }
    return tgt;
  }

  /**
   * The reverse of {@link #convertCodeableConceptToPositiveIntOrString(org.hl7.fhir.model.core.CodeableConcept, String)}
   */
  public static org.hl7.fhir.model.core.CodeableConcept convertPositiveIntOrStringToCodeableConcept(org.hl7.fhir.r4.model.Type src, String url) throws FHIRException {
    org.hl7.fhir.model.core.CodeableConcept tgt = convertPositiveIntOrStringToCodeableConcept(src);
    if (tgt != null && ((org.hl7.fhir.r4.model.Element) src).hasExtension(url)) {
      org.hl7.fhir.model.core.CodeableConcept kept = (org.hl7.fhir.model.core.CodeableConcept) ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().convertType(((org.hl7.fhir.r4.model.Element) src).getExtensionByUrl(url).getValue());
      tgt.getExtension().removeIf(e -> url.equals(e.getUrl()));
      tgt.setId(kept.getId());
      tgt.getCodingList().addAll(kept.getCodingList());
      if (kept.hasText())
        tgt.setTextElement(kept.getTextElement());
    }
    return tgt;
  }

  /**
   * Whether an R4 primitive can hold a value (set as a string): anything can, except an Enumeration, which only
   * holds the codes its enumeration has. (The R4 enumerations have no isValidCode(): fromCode() throws for a code
   * they don't have, so this is where that's caught, rather than around every setValueAsString())
   */
  public static boolean canHoldR4(org.hl7.fhir.r4.model.PrimitiveType<?> tgt, String value) {
    if (!(tgt instanceof org.hl7.fhir.r4.model.Enumeration) || value == null || value.isEmpty())
      return true;
    try {
      ((org.hl7.fhir.r4.model.Enumeration<?>) tgt).getEnumFactory().fromCode(value);
      return true;
    } catch (IllegalArgumentException | FHIRException e) {
      return false;
    }
  }

  /**
   * Whether an R6 primitive can hold a value (set as a string): see canHoldR4
   */
  public static boolean canHoldR6(org.hl7.fhir.model.core.PrimitiveType<?> tgt, String value) {
    if (!(tgt instanceof org.hl7.fhir.model.core.Enumeration) || value == null || value.isEmpty())
      return true;
    try {
      ((org.hl7.fhir.model.core.Enumeration<?>) tgt).getEnumFactory().fromCode(value);
      return true;
    } catch (IllegalArgumentException | FHIRException e) {
      return false;
    }
  }
}
