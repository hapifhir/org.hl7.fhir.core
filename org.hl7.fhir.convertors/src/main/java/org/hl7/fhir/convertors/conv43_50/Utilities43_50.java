package org.hl7.fhir.convertors.conv43_50;

import org.hl7.fhir.convertors.VersionConvertorConstants;
import org.hl7.fhir.convertors.context.ConversionContext43_50;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r4b.model.Enumerations.FHIRAllTypes;
import org.hl7.fhir.r5.model.CodeType;
import org.hl7.fhir.r5.model.Enumerations.FHIRTypes;
import org.hl7.fhir.r5.model.Extension;
import org.hl7.fhir.utilities.Utilities;

public class Utilities43_50 {

  public static void convertType(org.hl7.fhir.r4b.model.Enumeration<FHIRAllTypes> src, org.hl7.fhir.r5.model.Enumeration<FHIRTypes> tgt) {
    if (hasBaseMarker(src)) {
      tgt.setValue(FHIRTypes.BASE);

    } else if (Utilities.existsInList(src.primitiveValue(), "Media")) {
      setType(tgt, src.primitiveValue(), "DocumentReference");
    
    } else if (Utilities.existsInList(src.primitiveValue(), "DeviceUseStatement")) {
      setType(tgt, src.primitiveValue(), "DeviceUsage");
    
    } else if (Utilities.existsInList(src.primitiveValue(), "DocumentManifest")) {
      setType(tgt, src.primitiveValue(), "List");
    
    } else if (Utilities.existsInList(src.primitiveValue(), "MedicinalProduct")) {
      setType(tgt, src.primitiveValue(), "MedicinalProductDefinition");
    
    } else if (Utilities.existsInList(src.primitiveValue(), "MedicinalProductAuthorization")) {
      setType(tgt, src.primitiveValue(), "RegulatedAuthorization");
    
    } else if (Utilities.existsInList(src.primitiveValue(), "RequestGroup")) {
      setType(tgt, src.primitiveValue(), "RequestOrchestration");

    } else if (Utilities.existsInList(src.primitiveValue(), "MedicinalProductIngredient")) {
      setType(tgt, src.primitiveValue(), "Ingredient");

    } else if (Utilities.existsInList(src.primitiveValue(), "MedicinalProductManufactured")) {
      setType(tgt, src.primitiveValue(), "ManufacturedItemDefinition");

    } else if (Utilities.existsInList(src.primitiveValue(), "MedicinalProductPackaged")) {
      setType(tgt, src.primitiveValue(), "PackagedProductDefinition");

    } else if (Utilities.existsInList(src.primitiveValue(), "MedicinalProductPharmaceutical")) {
      setType(tgt, src.primitiveValue(), "AdministrableProductDefinition");

    } else if (Utilities.existsInList(src.primitiveValue(), "SubstanceSpecification")) {
      setType(tgt, src.primitiveValue(), "SubstanceDefinition");

    } else if (Utilities.existsInList(src.primitiveValue(), "MedicinalProductContraindication", "MedicinalProductIndication", "MedicinalProductInteraction", "MedicinalProductUndesirableEffect", "ClinicalUseDefinition")) {
      setType(tgt, src.primitiveValue(), "SubstanceDefinition");

    } else if (Utilities.existsInList(src.primitiveValue(), "EffectEvidenceSynthesis", "CatalogEntry", "ResearchDefinition", "ResearchElementDefinition", "RiskEvidenceSynthesis",
        "Contributor", "ProdCharacteristic", "SubstanceAmount")) {
      setType(tgt, src.primitiveValue(), "Basic");

    } else if (Utilities.existsInList(src.primitiveValue(), "Any")) {
      // R5 renamed Any to Resource. setType keeps the original code in the extension, so
      // converting back restores Any rather than leaving Resource behind
      setType(tgt, src.primitiveValue(), "Resource");
    
    } else {
      tgt.setValue(org.hl7.fhir.r5.model.Enumerations.FHIRTypes.fromCode(src.primitiveValue()));
    }
  }

  private static void setType(org.hl7.fhir.r5.model.Enumeration<FHIRTypes> tgt, String original, String value) {
    tgt.setValueAsString(value);
    tgt.addExtension(new Extension().setUrl(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE).setValue(new CodeType(original))); 
  }

  /**
   * @param baseMarker the cross-version extension that records Base for this element, if the type is Base
   *   (VersionConvertorConstants.EXT_PARAMDEF_TYPE_R5, EXT_DATAREQ_TYPE_R5 or EXT_OPDEF_PARAM_TYPE_R5)
   */
  public static void convertType(org.hl7.fhir.r5.model.Enumeration<FHIRTypes> src, org.hl7.fhir.r4b.model.Enumeration<FHIRAllTypes> tgt, String baseMarker) {
    if (src.hasExtension(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE)) {
      tgt.setValueAsString(src.getExtensionString(VersionConvertorConstants.EXT_OPDEF_ORIGINAL_TYPE));
    } else if (src.hasValue()) {
      if ("Base".equals(src.asStringValue())) {
        // R4B has no Base type code (R5 added it): R4B Type is 'any kind of data type' and Any is 'any kind
        // of resource', and nothing covers both. Base becomes Type, the nearer of the two for the values that
        // have it (e.g. CQL parameters), and the baseMarker extension records Base, so converting back restores it
        tgt.setValueAsString("Type");
        tgt.addExtension(new org.hl7.fhir.r4b.model.Extension().setUrl(baseMarker).setValue(new org.hl7.fhir.r4b.model.CodeType("Base")));
      } else {
        tgt.setValueAsString(src.asStringValue());
      }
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
   * doseNumber[x] and seriesDoses[x] are positiveInt|string choices in R4B, but plain strings in R5.
   * The conversion is done element by element, not value by value, so that the id and any extensions
   * survive - including on an element that has no value at all (e.g. one that carries only a data absent
   * reason). Where the source is a positiveInt, that is recorded in an extension so that the original type
   * can be restored converting the other way
   */
  public static org.hl7.fhir.r5.model.StringType convertPositiveIntOrStringToString(org.hl7.fhir.r4b.model.DataType src) throws FHIRException {
    if (src == null) {
      return null;
    }
    org.hl7.fhir.r5.model.StringType tgt = src.primitiveValue() != null ? new org.hl7.fhir.r5.model.StringType(src.primitiveValue()) : new org.hl7.fhir.r5.model.StringType();
    ConversionContext43_50.INSTANCE.getVersionConvertor_43_50().copyElement(src, tgt);
    if (src instanceof org.hl7.fhir.r4b.model.PositiveIntType) {
      tgt.addExtension(new Extension(VersionConvertorConstants.EXT_ORIGINAL_DATATYPE, new CodeType("positiveInt")));
    }
    return tgt;
  }

  /**
   * The other half of convertPositiveIntOrStringToString: rebuild the R4B choice from the R5 string,
   * using the recorded original type where there is one, and defaulting to string where there isn't
   */
  public static org.hl7.fhir.r4b.model.DataType convertStringToPositiveIntOrString(org.hl7.fhir.r5.model.StringType src) throws FHIRException {
    if (src == null) {
      return null;
    }
    org.hl7.fhir.r4b.model.PrimitiveType<?> tgt = "positiveInt".equals(src.getExtensionString(VersionConvertorConstants.EXT_ORIGINAL_DATATYPE)) ?
        new org.hl7.fhir.r4b.model.PositiveIntType() : new org.hl7.fhir.r4b.model.StringType();
    if (src.hasValue()) {
      tgt.setValueAsString(src.getValue());
    }
    ConversionContext43_50.INSTANCE.getVersionConvertor_43_50().copyElement(src, tgt, VersionConvertorConstants.EXT_ORIGINAL_DATATYPE);
    return tgt;
  }

}
