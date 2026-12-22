package org.hl7.fhir.convertors.conv40_N.datatypes40_N;

import org.hl7.fhir.convertors.advisors.impl.BaseAdvisor_40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Address40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Age40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Annotation40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Attachment40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.CodeableConcept40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Coding40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.ContactPoint40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Count40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Distance40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Duration40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.HumanName40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Identifier40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Money40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.MoneyQuantity40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Period40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Quantity40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Range40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Ratio40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.SampledData40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Signature40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.SimpleQuantity40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Timing40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.metadata40_N.ContactDetail40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.metadata40_N.DataRequirement40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.metadata40_N.Expression40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.metadata40_N.ParameterDefinition40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.metadata40_N.RelatedArtifact40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.metadata40_N.TriggerDefinition40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.metadata40_N.UsageContext40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Base64Binary40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Boolean40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Canonical40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Code40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Date40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.DateTime40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Decimal40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Id40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Instant40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Integer40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.MarkDown40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Oid40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.PositiveInt40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.String40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Time40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.UnsignedInt40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Uri40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Url40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Uuid40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.Dosage40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.ElementDefinition40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.Extension40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.Meta40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.Narrative40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N.Reference40_N;
import org.hl7.fhir.convertors.conv40_N.resources40_N.MarketingStatus40_N;
import org.hl7.fhir.convertors.conv40_N.resources40_N.ProductShelfLife40_N;
import org.hl7.fhir.exceptions.FHIRException;

public class Type40_N {

  private final BaseAdvisor_40_N advisor;

  public Type40_N(BaseAdvisor_40_N advisor) {
    this.advisor = advisor;
  }

  // (a switch on fhirType(): a SimpleQuantity or MoneyQuantity is a Quantity to fhirType(), and an Enumeration is
  // a code, so those cases check the class as well)
  public org.hl7.fhir.model.core.DataType convertType(org.hl7.fhir.r4.model.Type src) throws FHIRException {
    if (src == null || src.isEmpty()) return null;
    switch (src.fhirType()) {
    case "base64Binary":
      return Base64Binary40_N.convertBase64Binary((org.hl7.fhir.r4.model.Base64BinaryType) src);
    case "boolean":
      return Boolean40_N.convertBoolean((org.hl7.fhir.r4.model.BooleanType) src);
    case "canonical":
      return Canonical40_N.convertCanonical((org.hl7.fhir.r4.model.CanonicalType) src);
    case "code":
      if (src instanceof org.hl7.fhir.r4.model.CodeType)
        return Code40_N.convertCode((org.hl7.fhir.r4.model.CodeType) src);
      break;
    case "date":
      return Date40_N.convertDate((org.hl7.fhir.r4.model.DateType) src);
    case "dateTime":
      return DateTime40_N.convertDateTime((org.hl7.fhir.r4.model.DateTimeType) src);
    case "decimal":
      return Decimal40_N.convertDecimal((org.hl7.fhir.r4.model.DecimalType) src);
    case "id":
      return Id40_N.convertId((org.hl7.fhir.r4.model.IdType) src);
    case "instant":
      return Instant40_N.convertInstant((org.hl7.fhir.r4.model.InstantType) src);
    case "unsignedInt":
      return UnsignedInt40_N.convertUnsignedInt((org.hl7.fhir.r4.model.UnsignedIntType) src);
    case "positiveInt":
      return PositiveInt40_N.convertPositiveInt((org.hl7.fhir.r4.model.PositiveIntType) src);
    case "integer":
      return Integer40_N.convertInteger((org.hl7.fhir.r4.model.IntegerType) src);
    case "markdown":
      return MarkDown40_N.convertMarkdown((org.hl7.fhir.r4.model.MarkdownType) src);
    case "oid":
      return Oid40_N.convertOid((org.hl7.fhir.r4.model.OidType) src);
    case "time":
      return Time40_N.convertTime((org.hl7.fhir.r4.model.TimeType) src);
    case "url":
      return Url40_N.convertUrl((org.hl7.fhir.r4.model.UrlType) src);
    case "uuid":
      return Uuid40_N.convertUuid((org.hl7.fhir.r4.model.UuidType) src);
    case "uri":
      return Uri40_N.convertUri((org.hl7.fhir.r4.model.UriType) src);
    case "string":
      return String40_N.convertString((org.hl7.fhir.r4.model.StringType) src);
    case "Extension":
      return Extension40_N.convertExtension((org.hl7.fhir.r4.model.Extension) src);
    case "Narrative":
      return Narrative40_N.convertNarrative((org.hl7.fhir.r4.model.Narrative) src);
    case "Address":
      return Address40_N.convertAddress((org.hl7.fhir.r4.model.Address) src);
    case "Age":
      return Age40_N.convertAge((org.hl7.fhir.r4.model.Age) src);
    case "Annotation":
      return Annotation40_N.convertAnnotation((org.hl7.fhir.r4.model.Annotation) src);
    case "Attachment":
      return Attachment40_N.convertAttachment((org.hl7.fhir.r4.model.Attachment) src);
    case "CodeableConcept":
      return CodeableConcept40_N.convertCodeableConcept((org.hl7.fhir.r4.model.CodeableConcept) src);
    case "Coding":
      return Coding40_N.convertCoding((org.hl7.fhir.r4.model.Coding) src);
    case "ContactDetail":
      return ContactDetail40_N.convertContactDetail((org.hl7.fhir.r4.model.ContactDetail) src);
    case "ContactPoint":
      return ContactPoint40_N.convertContactPoint((org.hl7.fhir.r4.model.ContactPoint) src);
    case "Count":
      return Count40_N.convertCount((org.hl7.fhir.r4.model.Count) src);
    case "DataRequirement":
      return DataRequirement40_N.convertDataRequirement((org.hl7.fhir.r4.model.DataRequirement) src);
    case "Distance":
      return Distance40_N.convertDistance((org.hl7.fhir.r4.model.Distance) src);
    case "Dosage":
      return Dosage40_N.convertDosage((org.hl7.fhir.r4.model.Dosage) src);
    case "Duration":
      return Duration40_N.convertDuration((org.hl7.fhir.r4.model.Duration) src);
    case "Expression":
      return Expression40_N.convertExpression((org.hl7.fhir.r4.model.Expression) src);
    case "HumanName":
      return HumanName40_N.convertHumanName((org.hl7.fhir.r4.model.HumanName) src);
    case "Identifier":
      return Identifier40_N.convertIdentifier((org.hl7.fhir.r4.model.Identifier) src);
    case "MarketingStatus":
      return MarketingStatus40_N.convertMarketingStatus((org.hl7.fhir.r4.model.MarketingStatus) src);
    case "Meta":
      return Meta40_N.convertMeta((org.hl7.fhir.r4.model.Meta) src);
    case "Money":
      return Money40_N.convertMoney((org.hl7.fhir.r4.model.Money) src);
    case "ParameterDefinition":
      return ParameterDefinition40_N.convertParameterDefinition((org.hl7.fhir.r4.model.ParameterDefinition) src);
    case "Period":
      return Period40_N.convertPeriod((org.hl7.fhir.r4.model.Period) src);
    case "ProductShelfLife":
      return ProductShelfLife40_N.convertProductShelfLife((org.hl7.fhir.r4.model.ProductShelfLife) src);
    case "Quantity":
      if (src instanceof org.hl7.fhir.r4.model.MoneyQuantity)
        return MoneyQuantity40_N.convertMoneyQuantity((org.hl7.fhir.r4.model.MoneyQuantity) src);
      if (src instanceof org.hl7.fhir.r4.model.SimpleQuantity)
        return SimpleQuantity40_N.convertSimpleQuantity((org.hl7.fhir.r4.model.SimpleQuantity) src);
      return Quantity40_N.convertQuantity((org.hl7.fhir.r4.model.Quantity) src);
    case "Range":
      return Range40_N.convertRange((org.hl7.fhir.r4.model.Range) src);
    case "Ratio":
      return Ratio40_N.convertRatio((org.hl7.fhir.r4.model.Ratio) src);
    case "Reference":
      return Reference40_N.convertReference((org.hl7.fhir.r4.model.Reference) src);
    case "RelatedArtifact":
      return RelatedArtifact40_N.convertRelatedArtifact((org.hl7.fhir.r4.model.RelatedArtifact) src);
    case "SampledData":
      return SampledData40_N.convertSampledData((org.hl7.fhir.r4.model.SampledData) src);
    case "Signature":
      return Signature40_N.convertSignature((org.hl7.fhir.r4.model.Signature) src);
    case "Timing":
      return Timing40_N.convertTiming((org.hl7.fhir.r4.model.Timing) src);
    case "TriggerDefinition":
      return TriggerDefinition40_N.convertTriggerDefinition((org.hl7.fhir.r4.model.TriggerDefinition) src);
    case "UsageContext":
      return UsageContext40_N.convertUsageContext((org.hl7.fhir.r4.model.UsageContext) src);
    case "ElementDefinition":
      return ElementDefinition40_N.convertElementDefinition((org.hl7.fhir.r4.model.ElementDefinition) src);
    default:
      break;
    }
    if (advisor.failFastOnNullOrUnknownEntry()) {
      throw new FHIRException("The type " + src.fhirType()+" cannot be converted from R4 to RN");
    } else {
      return null;
    }
  }

  public org.hl7.fhir.r4.model.Type convertType(org.hl7.fhir.model.core.DataType src) throws FHIRException {
    if (src == null || src.isEmpty()) return null;
    switch (src.fhirType()) {
    case "base64Binary":
      return Base64Binary40_N.convertBase64Binary((org.hl7.fhir.model.core.Base64BinaryType) src);
    case "boolean":
      return Boolean40_N.convertBoolean((org.hl7.fhir.model.core.BooleanType) src);
    case "canonical":
      return Canonical40_N.convertCanonical((org.hl7.fhir.model.core.CanonicalType) src);
    case "code":
      if (src instanceof org.hl7.fhir.model.core.CodeType)
        return Code40_N.convertCode((org.hl7.fhir.model.core.CodeType) src);
      break;
    case "date":
      return Date40_N.convertDate((org.hl7.fhir.model.core.DateType) src);
    case "dateTime":
      return DateTime40_N.convertDateTime((org.hl7.fhir.model.core.DateTimeType) src);
    case "decimal":
      return Decimal40_N.convertDecimal((org.hl7.fhir.model.core.DecimalType) src);
    case "id":
      return Id40_N.convertId((org.hl7.fhir.model.core.IdType) src);
    case "instant":
      return Instant40_N.convertInstant((org.hl7.fhir.model.core.InstantType) src);
    case "markdown":
      return MarkDown40_N.convertMarkdown((org.hl7.fhir.model.core.MarkdownType) src);
    case "oid":
      return Oid40_N.convertOid((org.hl7.fhir.model.core.OidType) src);
    case "positiveInt":
      return PositiveInt40_N.convertPositiveInt((org.hl7.fhir.model.core.PositiveIntType) src);
    case "string":
      return String40_N.convertString((org.hl7.fhir.model.core.StringType) src);
    case "time":
      return Time40_N.convertTime((org.hl7.fhir.model.core.TimeType) src);
    case "unsignedInt":
      return UnsignedInt40_N.convertUnsignedInt((org.hl7.fhir.model.core.UnsignedIntType) src);
    case "integer":
      return Integer40_N.convertInteger((org.hl7.fhir.model.core.IntegerType) src);
    case "integer64":
      return Integer40_N.convertInteger64((org.hl7.fhir.model.core.Integer64Type) src);
    case "url":
      return Url40_N.convertUrl((org.hl7.fhir.model.core.UrlType) src);
    case "uuid":
      return Uuid40_N.convertUuid((org.hl7.fhir.model.core.UuidType) src);
    case "uri":
      return Uri40_N.convertUri((org.hl7.fhir.model.core.UriType) src);
    case "Extension":
      return Extension40_N.convertExtension((org.hl7.fhir.model.core.Extension) src);
    case "Narrative":
      return Narrative40_N.convertNarrative((org.hl7.fhir.model.core.Narrative) src);
    case "Address":
      return Address40_N.convertAddress((org.hl7.fhir.model.core.Address) src);
    case "Age":
      return Age40_N.convertAge((org.hl7.fhir.model.core.Age) src);
    case "Annotation":
      return Annotation40_N.convertAnnotation((org.hl7.fhir.model.core.Annotation) src);
    case "Attachment":
      return Attachment40_N.convertAttachment((org.hl7.fhir.model.core.Attachment) src);
    case "CodeableConcept":
      return CodeableConcept40_N.convertCodeableConcept((org.hl7.fhir.model.core.CodeableConcept) src);
    case "Coding":
      return Coding40_N.convertCoding((org.hl7.fhir.model.core.Coding) src);
    case "ContactDetail":
      return ContactDetail40_N.convertContactDetail((org.hl7.fhir.model.core.ContactDetail) src);
    case "ContactPoint":
      return ContactPoint40_N.convertContactPoint((org.hl7.fhir.model.core.ContactPoint) src);
    case "Count":
      return Count40_N.convertCount((org.hl7.fhir.model.core.Count) src);
    case "DataRequirement":
      return DataRequirement40_N.convertDataRequirement((org.hl7.fhir.model.core.DataRequirement) src);
    case "Distance":
      return Distance40_N.convertDistance((org.hl7.fhir.model.core.Distance) src);
    case "Dosage":
      return Dosage40_N.convertDosage((org.hl7.fhir.model.core.Dosage) src);
    case "Duration":
      return Duration40_N.convertDuration((org.hl7.fhir.model.core.Duration) src);
    case "Expression":
      return Expression40_N.convertExpression((org.hl7.fhir.model.core.Expression) src);
    case "HumanName":
      return HumanName40_N.convertHumanName((org.hl7.fhir.model.core.HumanName) src);
    case "Identifier":
      return Identifier40_N.convertIdentifier((org.hl7.fhir.model.core.Identifier) src);
    case "MarketingStatus":
      return MarketingStatus40_N.convertMarketingStatus((org.hl7.fhir.model.core.MarketingStatus) src);
    case "Meta":
      return Meta40_N.convertMeta((org.hl7.fhir.model.core.Meta) src);
    case "Money":
      return Money40_N.convertMoney((org.hl7.fhir.model.core.Money) src);
    case "ParameterDefinition":
      return ParameterDefinition40_N.convertParameterDefinition((org.hl7.fhir.model.core.ParameterDefinition) src);
    case "Period":
      return Period40_N.convertPeriod((org.hl7.fhir.model.core.Period) src);
    case "ProductShelfLife":
      return ProductShelfLife40_N.convertProductShelfLife((org.hl7.fhir.model.core.ProductShelfLife) src);
    case "Quantity":
      if (src instanceof org.hl7.fhir.model.core.SimpleQuantity)
        return SimpleQuantity40_N.convertSimpleQuantity((org.hl7.fhir.model.core.SimpleQuantity) src);
      return Quantity40_N.convertQuantity((org.hl7.fhir.model.core.Quantity) src);
    case "Range":
      return Range40_N.convertRange((org.hl7.fhir.model.core.Range) src);
    case "Ratio":
      return Ratio40_N.convertRatio((org.hl7.fhir.model.core.Ratio) src);
    case "Reference":
      return Reference40_N.convertReference((org.hl7.fhir.model.core.Reference) src);
    case "RelatedArtifact":
      return RelatedArtifact40_N.convertRelatedArtifact((org.hl7.fhir.model.core.RelatedArtifact) src);
    case "SampledData":
      return SampledData40_N.convertSampledData((org.hl7.fhir.model.core.SampledData) src);
    case "Signature":
      return Signature40_N.convertSignature((org.hl7.fhir.model.core.Signature) src);
    case "Timing":
      return Timing40_N.convertTiming((org.hl7.fhir.model.core.Timing) src);
    case "TriggerDefinition":
      return TriggerDefinition40_N.convertTriggerDefinition((org.hl7.fhir.model.core.TriggerDefinition) src);
    case "UsageContext":
      return UsageContext40_N.convertUsageContext((org.hl7.fhir.model.core.UsageContext) src);
    case "ElementDefinition":
      return ElementDefinition40_N.convertElementDefinition((org.hl7.fhir.model.core.ElementDefinition) src);
    default:
      break;
    }
    if (advisor.failFastOnNullOrUnknownEntry()) {
      throw new FHIRException("The type " + src.fhirType()+" cannot be converted from RN to R4");
    } else {
      return null;
    }
  }
}
