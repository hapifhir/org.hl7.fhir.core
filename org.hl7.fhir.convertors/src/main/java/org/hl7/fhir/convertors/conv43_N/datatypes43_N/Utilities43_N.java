package org.hl7.fhir.convertors.conv43_N.datatypes43_N;

import org.hl7.fhir.convertors.VersionConvertorConstants;
import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.Enumerations.FHIRTypes;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.utilities.Utilities;

public class Utilities43_N {

  public static void convertType(org.hl7.fhir.r4b.model.PrimitiveType<?> src, org.hl7.fhir.model.core.Enumeration<FHIRTypes> tgt) {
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
  public static void convertType(org.hl7.fhir.model.core.Enumeration<FHIRTypes> src, org.hl7.fhir.r4b.model.Enumeration<org.hl7.fhir.r4b.model.Enumerations.FHIRAllTypes> tgt, String baseMarker) {
    if (src.hasExtension(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE)) {
      tgt.setValueAsString(src.getExtensionString(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE));
    } else if (src.hasValue()) {
      setR4BTypeCode(tgt, src.asStringValue(), baseMarker);
    }
  }

  /**
   * R4B has no Base type code (R5 added it): R4B Type is 'any kind of data type' and Any is 'any kind of
   * resource', and nothing covers both. Base becomes Type, the nearer of the two for the values that have
   * it (e.g. CQL parameters), and the baseMarker extension records Base, so converting back restores it
   */
  private static void setR4BTypeCode(org.hl7.fhir.r4b.model.PrimitiveType<?> tgt, String code, String baseMarker) {
    if ("Base".equals(code)) {
      tgt.setValueAsString("Type");
      tgt.addExtension(new org.hl7.fhir.r4b.model.Extension().setUrl(baseMarker).setValue(new org.hl7.fhir.r4b.model.CodeType("Base")));
    } else {
      tgt.setValueAsString(code);
    }
  }

  private static boolean hasBaseMarker(org.hl7.fhir.r4b.model.Element src) {
    for (String url : VersionConvertorConstants.EXT_BASE_TYPE_MARKERS) {
      if (src.hasExtension(url) && "Base".equals(src.getExtensionByUrl(url).getValue().primitiveValue())) {
        return true;
      }
    }
    return false;
  }

  /**
   * R4B OperationDefinition.parameter.type is a code from all-types, which includes Any. In R6 the element is
   * a uri from fhir-types, which has no Any - the same intent is spelled Resource there (hence targetProfile:
   * "If type is 'Resource', then this constrains the allowed resource types"). Any and Resource are both
   * valid R4B codes, so the original is kept in an extension: that is the only way the reverse conversion can
   * tell a converted Any from a Resource that was always a Resource
   */
  public static org.hl7.fhir.model.core.UriType convertParameterType(org.hl7.fhir.r4b.model.Enumeration<org.hl7.fhir.r4b.model.Enumerations.FHIRAllTypes> src) {
    org.hl7.fhir.model.core.UriType tgt = src.hasValue() ? new org.hl7.fhir.model.core.UriType(src.getValueAsString()) : new org.hl7.fhir.model.core.UriType();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt, VersionConvertorConstants.EXT_BASE_TYPE_MARKERS);
    if (hasBaseMarker(src)) {
      tgt.setValue("Base");
    } else if ("Any".equals(src.getValueAsString())) {
      tgt.setValue("Resource");
      tgt.addExtension(new Extension().setUrl(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE).setValue(new CodeType("Any")));
    }
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.Enumeration<org.hl7.fhir.r4b.model.Enumerations.FHIRAllTypes> convertParameterType(org.hl7.fhir.model.core.UriType src) {
    org.hl7.fhir.r4b.model.Enumeration<org.hl7.fhir.r4b.model.Enumerations.FHIRAllTypes> tgt = new org.hl7.fhir.r4b.model.Enumeration<>(new org.hl7.fhir.r4b.model.Enumerations.FHIRAllTypesEnumFactory());
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt, VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE);
    if (src.hasExtension(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE)) {
      tgt.setValue(org.hl7.fhir.r4b.model.Enumerations.FHIRAllTypes.fromCode(src.getExtensionString(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE)));
    } else if (src.hasValue()) {
      setR4BTypeCode(tgt, src.getValue(), VersionConvertorConstants.EXT_OPDEF_PARAM_TYPE_R5);
    }
    return tgt;
  }

  /**
   * R4B Immunization.protocolApplied.doseNumber[x] and seriesDoses[x] are positiveInt|string choices, but
   * CodeableConcepts in R6. The value goes into CodeableConcept.text, and the primitive's id and extensions move
   * to the CodeableConcept - including where the element has no value at all because it only carries extensions
   * (e.g. a data absent reason). Where the source was a positiveInt, that is recorded, so that the original type
   * can be restored converting back
   */
  public static org.hl7.fhir.model.core.CodeableConcept convertPositiveIntOrStringToCodeableConcept(org.hl7.fhir.r4b.model.DataType src) throws FHIRException {
    if (src == null) {
      return null;
    }
    org.hl7.fhir.model.core.CodeableConcept tgt = new org.hl7.fhir.model.core.CodeableConcept();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    if (src.primitiveValue() != null) {
      tgt.setText(src.primitiveValue());
    }
    if (src instanceof org.hl7.fhir.r4b.model.PositiveIntType) {
      tgt.addExtension(new Extension().setUrl(VersionConvertorConstants.EXT_ORIGINAL_DATATYPE).setValue(new CodeType("positiveInt")));
    }
    return tgt;
  }

  /**
   * The other half of convertPositiveIntOrStringToCodeableConcept: rebuild the R4B choice from the R6
   * CodeableConcept's text, using the recorded original type where there is one, and defaulting to string where
   * there isn't
   */
  public static org.hl7.fhir.r4b.model.DataType convertCodeableConceptToPositiveIntOrString(org.hl7.fhir.model.core.CodeableConcept src) throws FHIRException {
    if (src == null) {
      return null;
    }
    org.hl7.fhir.r4b.model.PrimitiveType<?> tgt = "positiveInt".equals(src.getExtensionString(VersionConvertorConstants.EXT_ORIGINAL_DATATYPE)) ?
        new org.hl7.fhir.r4b.model.PositiveIntType() : new org.hl7.fhir.r4b.model.StringType();
    if (src.hasText()) {
      tgt.setValueAsString(src.getText());
    }
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt, VersionConvertorConstants.EXT_ORIGINAL_DATATYPE);
    return tgt;
  }


  /**
   * Whether an R4B primitive can hold a value (set as a string): an enumeration can only hold the codes its enum knows
   */
  public static boolean canHoldR4B(org.hl7.fhir.r4b.model.PrimitiveType<?> tgt, String value) {
    if (!(tgt instanceof org.hl7.fhir.r4b.model.Enumeration) || value == null || value.isEmpty())
      return true;
    try {
      ((org.hl7.fhir.r4b.model.Enumeration<?>) tgt).getEnumFactory().fromCode(value);
      return true;
    } catch (IllegalArgumentException | FHIRException e) {
      return false;
    }
  }

  /**
   * Whether an R6 primitive can hold a value (set as a string): see canHoldR4B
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
