package org.hl7.fhir.convertors.conv43_N.resources43_N;

import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Attachment43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Coding43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.SimpleQuantity43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Canonical43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.MarkDown43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.CrossVersionElements43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CodeableConcept;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Evidence;
import org.hl7.fhir.r4b.model.Enumeration;
import org.hl7.fhir.r4b.model.Enumerations;
import org.hl7.fhir.r4b.model.RelatedArtifact;

// copied from Evidence50_N: R4B has the R5 Evidence (it was the draft that went into R5), except that
// statistic, statistic.sampleSize, statistic.attributeEstimate and certainty have description as a string, not markdown

public class Evidence43_N {

  // classification, variableDefinition.comparatorCategory, statistic.sampleSize.numberAnalyzed
  // and modelCharacteristic.intended/applied are new in R6 - carried in R4B as cross-version extensions
  // R5 elements that the R4B draft of Evidence doesn't have: 5.0 cross-version extensions in R4B
  private static final String[] V5 = {"versionAlgorithm", "name", "experimental", "purpose", "copyright", "copyrightLabel"};
  public static final String STUDY_DESIGN_EXTENSION_URL = "http://hl7.org/fhir/5.0/StructureDefinition/extension-Evidence.studyDesign";
  // R4B RelatedArtifact has no resourceReference
  // R6 relationship types R4B RelatedArtifact.type doesn't have
  public static final String RELATES_TO_TYPE_EXTENSION_URL = "http://hl7.org/fhir/6.0/StructureDefinition/extension-Evidence.relatesTo.type";
  public static final String RELATES_TO_REFERENCE_EXTENSION_URL = "http://hl7.org/fhir/5.0/StructureDefinition/extension-RelatedArtifact.resourceReference";
  public static final String CLASSIFICATION_EXTENSION_URL = "http://hl7.org/fhir/6.0/StructureDefinition/extension-Evidence.classification";
  public static final String COMPARATOR_CATEGORY_EXTENSION_URL = "http://hl7.org/fhir/6.0/StructureDefinition/extension-Evidence.variableDefinition.comparatorCategory";
  public static final String ROLE_SUBTYPE_EXTENSION_URL = "http://hl7.org/fhir/6.0/StructureDefinition/extension-Evidence.variableDefinition.roleSubtype";
  public static final String NUMBER_ANALYZED_EXTENSION_URL = "http://hl7.org/fhir/6.0/StructureDefinition/extension-Evidence.statistic.sampleSize.numberAnalyzed";
  public static final String MC_INTENDED_EXTENSION_URL = "http://hl7.org/fhir/6.0/StructureDefinition/extension-Evidence.statistic.modelCharacteristic.intended";
  public static final String MC_APPLIED_EXTENSION_URL = "http://hl7.org/fhir/6.0/StructureDefinition/extension-Evidence.statistic.modelCharacteristic.applied";
  public static final String EVIDENCE_VARIABLE_DEFINITION_VARIABLE_ROLE = "http://hl7.org/fhir/6.0/StructureDefinition/extension-Evidence.variableDefinition.variableRole";

  public static org.hl7.fhir.model.core.Evidence convertEvidence(org.hl7.fhir.r4b.model.Evidence src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.Evidence tgt = new org.hl7.fhir.model.core.Evidence();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt, CrossVersionElements43_N.urls("Evidence", "5.0", V5, CLASSIFICATION_EXTENSION_URL, STUDY_DESIGN_EXTENSION_URL));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", V5);
    if (src.hasUrl())
      tgt.setUrlElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Uri43_N.convertUri(src.getUrlElement()));
    for (org.hl7.fhir.r4b.model.Identifier t : src.getIdentifier())
      tgt.getIdentifierList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Identifier43_N.convertIdentifier(t));
    if (src.hasVersion())
      tgt.setVersionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertString(src.getVersionElement()));
    if (src.hasTitle())
      tgt.setTitleElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertString(src.getTitleElement()));
    if (src.hasCiteAsMarkdownType())
      tgt.setCiteAsElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.MarkDown43_N.convertMarkdown(src.getCiteAsMarkdownType()));
    if (src.hasStatus())
      tgt.setStatusElement(org.hl7.fhir.convertors.conv43_N.resources43_N.Enumerations43_N.convertPublicationStatus(src.getStatusElement()));
    if (src.hasDate())
      tgt.setDateElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.DateTime43_N.convertDateTime(src.getDateElement()));
    if (src.hasApprovalDate())
      tgt.setApprovalDateElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Date43_N.convertDate(src.getApprovalDateElement()));
    if (src.hasLastReviewDate())
      tgt.setLastReviewDateElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Date43_N.convertDate(src.getLastReviewDateElement()));
    for (org.hl7.fhir.r4b.model.ContactDetail t : src.getAuthor())
      tgt.getAuthorList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    if (src.hasPublisher())
      tgt.setPublisherElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertString(src.getPublisherElement()));
    for (org.hl7.fhir.r4b.model.ContactDetail t : src.getContact())
      tgt.getContactList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    for (org.hl7.fhir.r4b.model.ContactDetail t : src.getAuthor())
      tgt.getRecorderList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    for (org.hl7.fhir.r4b.model.ContactDetail t : src.getEditor())
      tgt.getEditorList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    for (org.hl7.fhir.r4b.model.ContactDetail t : src.getReviewer())
      tgt.getReviewerList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    for (org.hl7.fhir.r4b.model.ContactDetail t : src.getEndorser())
      tgt.getEndorserList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    for (org.hl7.fhir.r4b.model.UsageContext t : src.getUseContext())
      tgt.getUseContextList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.UsageContext43_N.convertUsageContext(t));
    for (org.hl7.fhir.r4b.model.RelatedArtifact t : src.getRelatedArtifact())
      tgt.getRelatesToList().add(convertEvidenceRelatesToComponent(t));
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.MarkDown43_N.convertMarkdown(src.getDescriptionElement()));
    if (src.hasAssertion())
      tgt.setAssertionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.MarkDown43_N.convertMarkdown(src.getAssertionElement()));
    for (org.hl7.fhir.r4b.model.Annotation t : src.getNote())
      tgt.getNoteList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    for (org.hl7.fhir.r4b.model.Extension t : src.getExtensionsByUrl(CLASSIFICATION_EXTENSION_URL)) {
      org.hl7.fhir.model.core.Evidence.EvidenceClassificationComponent c = tgt.addClassification();
      if (t.hasExtension("type"))
        c.setType(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept((org.hl7.fhir.r4b.model.CodeableConcept) t.getExtensionByUrl("type").getValue()));
      for (org.hl7.fhir.r4b.model.Extension e : t.getExtensionsByUrl("classifier"))
        c.getClassifierList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableReference43_N.convertCodeableReference((org.hl7.fhir.r4b.model.CodeableReference) e.getValue()));
    }
    for (org.hl7.fhir.r4b.model.Evidence.EvidenceVariableDefinitionComponent t : src.getVariableDefinition())
      tgt.getVariableDefinitionList().add(convertEvidenceVariableDefinitionComponent(t));
    if (src.hasSynthesisType())
      tgt.getSynthesisTypeList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getSynthesisType()));
    // R4B has studyType (0..1); R6 has studyDesign (0..*): the first, and any others from extensions
    if (src.hasStudyType())
      tgt.getStudyDesignList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getStudyType()));
    CrossVersionElements43_N.extensionsToElementsForPath(src.getExtension(), tgt, "Evidence", "5.0", "studyDesign");
    for (org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticComponent t : src.getStatistic())
      tgt.getStatisticList().add(convertEvidenceStatisticComponent(t));
    for (org.hl7.fhir.r4b.model.Evidence.EvidenceCertaintyComponent t : src.getCertainty())
      tgt.getCertaintyList().add(convertEvidenceCertaintyComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.Evidence convertEvidence(org.hl7.fhir.model.core.Evidence src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.Evidence tgt = new org.hl7.fhir.r4b.model.Evidence();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt);
    CrossVersionElements43_N.elementsToExtensions(src, tgt.getExtension(), "5.0", V5);
    if (src.hasUrl())
      tgt.setUrlElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Uri43_N.convertUri(src.getUrlElement()));
    for (org.hl7.fhir.model.core.Identifier t : src.getIdentifierList())
      tgt.getIdentifier().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Identifier43_N.convertIdentifier(t));
    if (src.hasVersion())
      tgt.setVersionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertString(src.getVersionElement()));
    if (src.hasTitle())
      tgt.setTitleElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertString(src.getTitleElement()));
    if (src.hasCiteAs())
      tgt.setCiteAs(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.MarkDown43_N.convertMarkdown(src.getCiteAsElement()));
    if (src.hasStatus())
      tgt.setStatusElement(org.hl7.fhir.convertors.conv43_N.resources43_N.Enumerations43_N.convertPublicationStatus(src.getStatusElement()));
    if (src.hasDate())
      tgt.setDateElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.DateTime43_N.convertDateTime(src.getDateElement()));
    if (src.hasApprovalDate())
      tgt.setApprovalDateElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Date43_N.convertDate(src.getApprovalDateElement()));
    if (src.hasLastReviewDate())
      tgt.setLastReviewDateElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Date43_N.convertDate(src.getLastReviewDateElement()));
    for (org.hl7.fhir.model.core.ContactDetail t : src.getAuthorList())
      tgt.getAuthor().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    if (src.hasPublisher())
      tgt.setPublisherElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertString(src.getPublisherElement()));
    for (org.hl7.fhir.model.core.ContactDetail t : src.getContactList())
      tgt.getContact().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    for (org.hl7.fhir.model.core.ContactDetail t : src.getRecorderList())
      tgt.getAuthor().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    for (org.hl7.fhir.model.core.ContactDetail t : src.getEditorList())
      tgt.getEditor().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    for (org.hl7.fhir.model.core.ContactDetail t : src.getReviewerList())
      tgt.getReviewer().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    for (org.hl7.fhir.model.core.ContactDetail t : src.getEndorserList())
      tgt.getEndorser().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.ContactDetail43_N.convertContactDetail(t));
    for (org.hl7.fhir.model.core.UsageContext t : src.getUseContextList())
      tgt.getUseContext().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.UsageContext43_N.convertUsageContext(t));
    for (org.hl7.fhir.model.core.Evidence.EvidenceRelatesToComponent t : src.getRelatesToList())
      tgt.getRelatedArtifact().add(convertEvidenceRelatesToComponent(t));
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.MarkDown43_N.convertMarkdown(src.getDescriptionElement()));
    if (src.hasAssertion())
      tgt.setAssertionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.MarkDown43_N.convertMarkdown(src.getAssertionElement()));
    for (org.hl7.fhir.model.core.Annotation t : src.getNoteList())
      tgt.getNote().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    for (org.hl7.fhir.model.core.Evidence.EvidenceClassificationComponent t : src.getClassificationList()) {
      org.hl7.fhir.r4b.model.Extension ext = new org.hl7.fhir.r4b.model.Extension(CLASSIFICATION_EXTENSION_URL);
      if (t.hasType())
        ext.addExtension("type", org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(t.getType()));
      for (org.hl7.fhir.model.core.CodeableReference c : t.getClassifierList())
        ext.addExtension("classifier", org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableReference43_N.convertCodeableReference(c));
      tgt.addExtension(ext);
    }
    for (org.hl7.fhir.model.core.Evidence.EvidenceVariableDefinitionComponent t : src.getVariableDefinitionList())
      tgt.getVariableDefinition().add(convertEvidenceVariableDefinitionComponent(t));
    for (org.hl7.fhir.model.core.CodeableConcept t : src.getSynthesisTypeList())
      tgt.setSynthesisType(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(t));
    if (src.hasStudyDesign())
      tgt.setStudyType(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getStudyDesignList().get(0)));
    CrossVersionElements43_N.valuesToR4B(src, "studyDesign", 1, tgt.getExtension());
    for (org.hl7.fhir.model.core.Evidence.EvidenceStatisticComponent t : src.getStatisticList())
      tgt.getStatistic().add(convertEvidenceStatisticComponent(t));
    for (org.hl7.fhir.model.core.Evidence.EvidenceCertaintyComponent t : src.getCertaintyList())
      tgt.getCertainty().add(convertEvidenceCertaintyComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.model.core.Evidence.EvidenceRelatesToComponent convertEvidenceRelatesToComponent(org.hl7.fhir.r4b.model.RelatedArtifact src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.Evidence.EvidenceRelatesToComponent tgt = new org.hl7.fhir.model.core.Evidence.EvidenceRelatesToComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt, RELATES_TO_REFERENCE_EXTENSION_URL, RELATES_TO_TYPE_EXTENSION_URL);
    if (src.hasExtension(RELATES_TO_TYPE_EXTENSION_URL)) {
      tgt.setType(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept((org.hl7.fhir.r4b.model.CodeableConcept) src.getExtensionByUrl(RELATES_TO_TYPE_EXTENSION_URL).getValue()));
    } else if (src.hasType()) {
      org.hl7.fhir.model.core.CodeableConcept cc = new org.hl7.fhir.model.core.CodeableConcept();
      ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src.getTypeElement(), cc);
      cc.addCoding("http://terminology.hl7.org/ValueSet/artifact-relationship-type", src.getType().toCode(), src.getType().getDisplay());
      tgt.setType(cc);
    }
    if (src.hasDocument())
      tgt.setTarget(Attachment43_N.convertAttachment(src.getDocument()));
    else if (src.hasExtension(RELATES_TO_REFERENCE_EXTENSION_URL))
      tgt.setTarget(Reference43_N.convertReference((org.hl7.fhir.r4b.model.Reference) src.getExtensionByUrl(RELATES_TO_REFERENCE_EXTENSION_URL).getValue()));
    else if (src.hasResource())
      tgt.setTarget(Canonical43_N.convertCanonical(src.getResourceElement()));
    else if (src.hasUrl())
      tgt.setTarget(new org.hl7.fhir.model.core.UriType(src.getUrl()));
    else if (src.hasCitation())
      tgt.setTarget(MarkDown43_N.convertMarkdown(src.getCitationElement()));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.RelatedArtifact convertEvidenceRelatesToComponent(org.hl7.fhir.model.core.Evidence.EvidenceRelatesToComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.RelatedArtifact tgt = new org.hl7.fhir.r4b.model.RelatedArtifact();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    if (src.hasType()) {
      org.hl7.fhir.r4b.model.Enumeration<RelatedArtifact.RelatedArtifactType> c = new org.hl7.fhir.r4b.model.Enumeration<>(new org.hl7.fhir.r4b.model.RelatedArtifact.RelatedArtifactTypeEnumFactory());
      ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src.getType(), c);
      try {
        c.setValue(RelatedArtifact.RelatedArtifactType.fromCode(src.getType().getCodingFirstRep().getCode()));
        tgt.setTypeElement(c);
      } catch (FHIRException e) {
        // R4B has only 8 relationship types: anything else is carried as the R6 concept
        tgt.addExtension(RELATES_TO_TYPE_EXTENSION_URL, org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getType()));
      }
    }
    if (src.hasTargetReference())
      tgt.addExtension(RELATES_TO_REFERENCE_EXTENSION_URL, Reference43_N.convertReference(src.getTargetReference()));
    else if (src.hasTargetUriType())
      tgt.setUrl(src.getTargetUriType().getValue());
    else if (src.hasTargetCanonicalType())
      tgt.setResourceElement(Canonical43_N.convertCanonical(src.getTargetCanonicalType()));
    else if (src.hasTargetAttachment())
      tgt.setDocument(Attachment43_N.convertAttachment(src.getTargetAttachment()));
    else if (src.hasTargetMarkdownType())
      tgt.setCitationElement(MarkDown43_N.convertMarkdown(src.getTargetMarkdownType()));
    return tgt;
  }

  public static org.hl7.fhir.model.core.Evidence.EvidenceVariableDefinitionComponent convertEvidenceVariableDefinitionComponent(org.hl7.fhir.r4b.model.Evidence.EvidenceVariableDefinitionComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.Evidence.EvidenceVariableDefinitionComponent tgt = new org.hl7.fhir.model.core.Evidence.EvidenceVariableDefinitionComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt, COMPARATOR_CATEGORY_EXTENSION_URL, ROLE_SUBTYPE_EXTENSION_URL);
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.MarkDown43_N.convertMarkdown(src.getDescriptionElement()));
    for (org.hl7.fhir.r4b.model.Annotation t : src.getNote())
      tgt.getNoteList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    if (src.hasVariableRole())
      tgt.setVariableRoleElement(convertEvidenceVariableRole(src.getVariableRole()));
    if (src.hasExtension(ROLE_SUBTYPE_EXTENSION_URL))
      tgt.setRoleSubtype(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept((org.hl7.fhir.r4b.model.CodeableConcept) src.getExtensionByUrl(ROLE_SUBTYPE_EXTENSION_URL).getValue()));
    if (src.hasExtension(COMPARATOR_CATEGORY_EXTENSION_URL))
      tgt.setComparatorCategory(src.getExtensionByUrl(COMPARATOR_CATEGORY_EXTENSION_URL).getValue().primitiveValue());
    if (src.hasObserved())
      tgt.setObserved(org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N.convertReference(src.getObserved()));
    if (src.hasIntended())
      tgt.setIntended(org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N.convertReference(src.getIntended()));
    if (src.hasDirectnessMatch())
      tgt.setDirectnessMatch(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getDirectnessMatch()));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.Evidence.EvidenceVariableDefinitionComponent convertEvidenceVariableDefinitionComponent(org.hl7.fhir.model.core.Evidence.EvidenceVariableDefinitionComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.Evidence.EvidenceVariableDefinitionComponent tgt = new org.hl7.fhir.r4b.model.Evidence.EvidenceVariableDefinitionComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.MarkDown43_N.convertMarkdown(src.getDescriptionElement()));
    for (org.hl7.fhir.model.core.Annotation t : src.getNoteList())
      tgt.getNote().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    if (src.hasVariableRole())
      tgt.setVariableRole(convertEvidenceVariableRole(src.getVariableRoleElement()));
    if (src.hasRoleSubtype())
      tgt.addExtension(ROLE_SUBTYPE_EXTENSION_URL, org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getRoleSubtype()));
    if (src.hasComparatorCategory())
      tgt.addExtension(COMPARATOR_CATEGORY_EXTENSION_URL, org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertString(src.getComparatorCategoryElement()));
    if (src.hasObserved())
      tgt.setObserved(org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N.convertReference(src.getObserved()));
    if (src.hasIntended())
      tgt.setIntended(org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N.convertReference(src.getIntended()));
    if (src.hasDirectnessMatch())
      tgt.setDirectnessMatch(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getDirectnessMatch()));
    return tgt;
  }

  public static org.hl7.fhir.model.core.Evidence.EvidenceStatisticComponent convertEvidenceStatisticComponent(org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.Evidence.EvidenceStatisticComponent tgt = new org.hl7.fhir.model.core.Evidence.EvidenceStatisticComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertStringToMarkdown(src.getDescriptionElement()));
    for (org.hl7.fhir.r4b.model.Annotation t : src.getNote())
      tgt.getNoteList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    if (src.hasStatisticType())
      tgt.setStatisticType(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getStatisticType()));
    if (src.hasCategory())
      tgt.setCategory(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getCategory()));
    if (src.hasQuantity())
      tgt.setQuantity(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Quantity43_N.convertQuantity(src.getQuantity()));
    if (src.hasNumberOfEvents())
      tgt.setNumberOfEventsElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getNumberOfEventsElement()));
    if (src.hasNumberAffected())
      tgt.setNumberAffectedElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getNumberAffectedElement()));
    if (src.hasSampleSize())
      tgt.setSampleSize(convertEvidenceStatisticSampleSizeComponent(src.getSampleSize()));
    for (org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticAttributeEstimateComponent t : src.getAttributeEstimate())
      tgt.getAttributeEstimateList().add(convertEvidenceStatisticAttributeEstimateComponent(t));
    for (org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticModelCharacteristicComponent t : src.getModelCharacteristic())
      tgt.getModelCharacteristicList().add(convertEvidenceStatisticModelCharacteristicComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticComponent convertEvidenceStatisticComponent(org.hl7.fhir.model.core.Evidence.EvidenceStatisticComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticComponent tgt = new org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertMarkdownToString(src.getDescriptionElement()));
    for (org.hl7.fhir.model.core.Annotation t : src.getNoteList())
      tgt.getNote().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    if (src.hasStatisticType())
      tgt.setStatisticType(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getStatisticType()));
    if (src.hasCategory())
      tgt.setCategory(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getCategory()));
    if (src.hasQuantity())
      tgt.setQuantity(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Quantity43_N.convertQuantity(src.getQuantity()));
    if (src.hasNumberOfEvents())
      tgt.setNumberOfEventsElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getNumberOfEventsElement()));
    if (src.hasNumberAffected())
      tgt.setNumberAffectedElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getNumberAffectedElement()));
    if (src.hasSampleSize())
      tgt.setSampleSize(convertEvidenceStatisticSampleSizeComponent(src.getSampleSize()));
    for (org.hl7.fhir.model.core.Evidence.EvidenceStatisticAttributeEstimateComponent t : src.getAttributeEstimateList())
      tgt.getAttributeEstimate().add(convertEvidenceStatisticAttributeEstimateComponent(t));
    for (org.hl7.fhir.model.core.Evidence.EvidenceStatisticModelCharacteristicComponent t : src.getModelCharacteristicList())
      tgt.getModelCharacteristic().add(convertEvidenceStatisticModelCharacteristicComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.model.core.Evidence.EvidenceStatisticSampleSizeComponent convertEvidenceStatisticSampleSizeComponent(org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticSampleSizeComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.Evidence.EvidenceStatisticSampleSizeComponent tgt = new org.hl7.fhir.model.core.Evidence.EvidenceStatisticSampleSizeComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt, NUMBER_ANALYZED_EXTENSION_URL);
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertStringToMarkdown(src.getDescriptionElement()));
    for (org.hl7.fhir.r4b.model.Annotation t : src.getNote())
      tgt.getNoteList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    if (src.hasNumberOfStudies())
      tgt.setNumberOfStudiesElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getNumberOfStudiesElement()));
    if (src.hasNumberOfParticipants())
      tgt.setNumberOfParticipantsElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getNumberOfParticipantsElement()));
    if (src.hasKnownDataCount())
      tgt.setKnownDataCountElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getKnownDataCountElement()));
    if (src.hasExtension(NUMBER_ANALYZED_EXTENSION_URL))
      tgt.setNumberAnalyzedElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt((org.hl7.fhir.r4b.model.UnsignedIntType) src.getExtensionByUrl(NUMBER_ANALYZED_EXTENSION_URL).getValue()));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticSampleSizeComponent convertEvidenceStatisticSampleSizeComponent(org.hl7.fhir.model.core.Evidence.EvidenceStatisticSampleSizeComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticSampleSizeComponent tgt = new org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticSampleSizeComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertMarkdownToString(src.getDescriptionElement()));
    for (org.hl7.fhir.model.core.Annotation t : src.getNoteList())
      tgt.getNote().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    if (src.hasNumberOfStudies())
      tgt.setNumberOfStudiesElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getNumberOfStudiesElement()));
    if (src.hasNumberOfParticipants())
      tgt.setNumberOfParticipantsElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getNumberOfParticipantsElement()));
    if (src.hasKnownDataCount())
      tgt.setKnownDataCountElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getKnownDataCountElement()));
    if (src.hasNumberAnalyzed())
      tgt.addExtension(NUMBER_ANALYZED_EXTENSION_URL, org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.UnsignedInt43_N.convertUnsignedInt(src.getNumberAnalyzedElement()));
    return tgt;
  }

  public static org.hl7.fhir.model.core.Evidence.EvidenceStatisticAttributeEstimateComponent convertEvidenceStatisticAttributeEstimateComponent(org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticAttributeEstimateComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.Evidence.EvidenceStatisticAttributeEstimateComponent tgt = new org.hl7.fhir.model.core.Evidence.EvidenceStatisticAttributeEstimateComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertStringToMarkdown(src.getDescriptionElement()));
    for (org.hl7.fhir.r4b.model.Annotation t : src.getNote())
      tgt.getNoteList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    if (src.hasType())
      tgt.setType(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getType()));
    if (src.hasQuantity())
      tgt.setQuantity(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Quantity43_N.convertQuantity(src.getQuantity()));
    if (src.hasLevel())
      tgt.setLevelElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Decimal43_N.convertDecimal(src.getLevelElement()));
    if (src.hasRange())
      tgt.setRange(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Range43_N.convertRange(src.getRange()));
    for (org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticAttributeEstimateComponent t : src.getAttributeEstimate())
      tgt.getAttributeEstimateList().add(convertEvidenceStatisticAttributeEstimateComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticAttributeEstimateComponent convertEvidenceStatisticAttributeEstimateComponent(org.hl7.fhir.model.core.Evidence.EvidenceStatisticAttributeEstimateComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticAttributeEstimateComponent tgt = new org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticAttributeEstimateComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertMarkdownToString(src.getDescriptionElement()));
    for (org.hl7.fhir.model.core.Annotation t : src.getNoteList())
      tgt.getNote().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    if (src.hasType())
      tgt.setType(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getType()));
    if (src.hasQuantity())
      tgt.setQuantity(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Quantity43_N.convertQuantity(src.getQuantity()));
    if (src.hasLevel())
      tgt.setLevelElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Decimal43_N.convertDecimal(src.getLevelElement()));
    if (src.hasRange())
      tgt.setRange(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Range43_N.convertRange(src.getRange()));
    for (org.hl7.fhir.model.core.Evidence.EvidenceStatisticAttributeEstimateComponent t : src.getAttributeEstimateList())
      tgt.getAttributeEstimate().add(convertEvidenceStatisticAttributeEstimateComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.model.core.Evidence.EvidenceStatisticModelCharacteristicComponent convertEvidenceStatisticModelCharacteristicComponent(org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticModelCharacteristicComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.Evidence.EvidenceStatisticModelCharacteristicComponent tgt = new org.hl7.fhir.model.core.Evidence.EvidenceStatisticModelCharacteristicComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt, MC_INTENDED_EXTENSION_URL, MC_APPLIED_EXTENSION_URL);
    if (src.hasCode())
      tgt.setCode(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getCode()));
    if (src.hasValue())
      tgt.setValue(ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().convertType(src.getValue()));
    if (src.hasExtension(MC_INTENDED_EXTENSION_URL))
      tgt.setIntendedElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Boolean43_N.convertBoolean((org.hl7.fhir.r4b.model.BooleanType) src.getExtensionByUrl(MC_INTENDED_EXTENSION_URL).getValue()));
    if (src.hasExtension(MC_APPLIED_EXTENSION_URL))
      tgt.setAppliedElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Boolean43_N.convertBoolean((org.hl7.fhir.r4b.model.BooleanType) src.getExtensionByUrl(MC_APPLIED_EXTENSION_URL).getValue()));
    for (org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticModelCharacteristicVariableComponent t : src.getVariable())
      tgt.getVariableList().add(convertEvidenceStatisticModelCharacteristicVariableComponent(t));
    for (org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticAttributeEstimateComponent t : src.getAttributeEstimate())
      tgt.getAttributeList().add(convertEvidenceStatisticAttributeEstimateComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticModelCharacteristicComponent convertEvidenceStatisticModelCharacteristicComponent(org.hl7.fhir.model.core.Evidence.EvidenceStatisticModelCharacteristicComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticModelCharacteristicComponent tgt = new org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticModelCharacteristicComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasCode())
      tgt.setCode(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getCode()));
    if (src.hasValueQuantity())
      tgt.setValue(SimpleQuantity43_N.convertSimpleQuantity(src.getValueQuantity()));
    if (src.hasIntended())
      tgt.addExtension(MC_INTENDED_EXTENSION_URL, org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Boolean43_N.convertBoolean(src.getIntendedElement()));
    if (src.hasApplied())
      tgt.addExtension(MC_APPLIED_EXTENSION_URL, org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Boolean43_N.convertBoolean(src.getAppliedElement()));
    for (org.hl7.fhir.model.core.Evidence.EvidenceStatisticModelCharacteristicVariableComponent t : src.getVariableList())
      tgt.getVariable().add(convertEvidenceStatisticModelCharacteristicVariableComponent(t));
    for (org.hl7.fhir.model.core.Evidence.EvidenceStatisticAttributeEstimateComponent t : src.getAttributeList())
      tgt.getAttributeEstimate().add(convertEvidenceStatisticAttributeEstimateComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.model.core.Evidence.EvidenceStatisticModelCharacteristicVariableComponent convertEvidenceStatisticModelCharacteristicVariableComponent(org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticModelCharacteristicVariableComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.Evidence.EvidenceStatisticModelCharacteristicVariableComponent tgt = new org.hl7.fhir.model.core.Evidence.EvidenceStatisticModelCharacteristicVariableComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasVariableDefinition())
      tgt.setVariableDefinition(org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N.convertReference(src.getVariableDefinition()));
    if (src.hasHandling())
      tgt.setHandling(convertHandlingCode(src.getHandlingElement()));
    for (org.hl7.fhir.r4b.model.CodeableConcept t : src.getValueCategory())
      tgt.getValueCategoryList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(t));
    for (org.hl7.fhir.r4b.model.Quantity t : src.getValueQuantity())
      tgt.getValueQuantityList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Quantity43_N.convertQuantity(t));
    for (org.hl7.fhir.r4b.model.Range t : src.getValueRange())
      tgt.getValueRangeList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Range43_N.convertRange(t));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticModelCharacteristicVariableComponent convertEvidenceStatisticModelCharacteristicVariableComponent(org.hl7.fhir.model.core.Evidence.EvidenceStatisticModelCharacteristicVariableComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticModelCharacteristicVariableComponent tgt = new org.hl7.fhir.r4b.model.Evidence.EvidenceStatisticModelCharacteristicVariableComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasVariableDefinition())
      tgt.setVariableDefinition(org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N.convertReference(src.getVariableDefinition()));
    if (src.hasHandling())
      tgt.setHandlingElement(convertHandlingCode(src.getHandling()));
    for (org.hl7.fhir.model.core.CodeableConcept t : src.getValueCategoryList())
      tgt.getValueCategory().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(t));
    for (org.hl7.fhir.model.core.Quantity t : src.getValueQuantityList())
      tgt.getValueQuantity().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Quantity43_N.convertQuantity(t));
    for (org.hl7.fhir.model.core.Range t : src.getValueRangeList())
      tgt.getValueRange().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Range43_N.convertRange(t));
    return tgt;
  }

  public static org.hl7.fhir.model.core.Evidence.EvidenceCertaintyComponent convertEvidenceCertaintyComponent(org.hl7.fhir.r4b.model.Evidence.EvidenceCertaintyComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.Evidence.EvidenceCertaintyComponent tgt = new org.hl7.fhir.model.core.Evidence.EvidenceCertaintyComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertStringToMarkdown(src.getDescriptionElement()));
    for (org.hl7.fhir.r4b.model.Annotation t : src.getNote())
      tgt.getNoteList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    if (src.hasType())
      tgt.setType(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getType()));
    if (src.hasRating())
      tgt.setRating(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getRating()));
    if (src.hasRater())
      tgt.getRaterList().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertString(src.getRaterElement()));
    for (org.hl7.fhir.r4b.model.Evidence.EvidenceCertaintyComponent t : src.getSubcomponent())
      tgt.getSubcomponentList().add(convertEvidenceCertaintyComponent(t));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.Evidence.EvidenceCertaintyComponent convertEvidenceCertaintyComponent(org.hl7.fhir.model.core.Evidence.EvidenceCertaintyComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.Evidence.EvidenceCertaintyComponent tgt = new org.hl7.fhir.r4b.model.Evidence.EvidenceCertaintyComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    if (src.hasDescription())
      tgt.setDescriptionElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertMarkdownToString(src.getDescriptionElement()));
    for (org.hl7.fhir.model.core.Annotation t : src.getNoteList())
      tgt.getNote().add(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N.convertAnnotation(t));
    if (src.hasType())
      tgt.setType(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getType()));
    if (src.hasRating())
      tgt.setRating(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getRating()));
    for (org.hl7.fhir.model.core.StringType t : src.getRaterList())
      tgt.setRaterElement(org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N.convertString(t));
    for (org.hl7.fhir.model.core.Evidence.EvidenceCertaintyComponent t : src.getSubcomponentList())
      tgt.getSubcomponent().add(convertEvidenceCertaintyComponent(t));
    return tgt;
  }

  static public org.hl7.fhir.model.core.Enumeration<org.hl7.fhir.model.core.Evidence.EvidenceVariableRole> convertEvidenceVariableRole(org.hl7.fhir.r4b.model.CodeableConcept src) throws FHIRException {
    if (src == null || src.isEmpty())
      return null;
    org.hl7.fhir.model.core.Enumeration<org.hl7.fhir.model.core.Evidence.EvidenceVariableRole> tgt = new org.hl7.fhir.model.core.Enumeration<>(new org.hl7.fhir.model.core.Evidence.EvidenceVariableRoleEnumFactory());
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    if (src.hasCoding("http://terminology.hl7.org/CodeSystem/variable-role", "population")) {
      tgt.setValue(org.hl7.fhir.model.core.Evidence.EvidenceVariableRole.POPULATION);
    } else if (src.hasCoding("http://terminology.hl7.org/CodeSystem/variable-role", "exposure")) {
      tgt.setValue(org.hl7.fhir.model.core.Evidence.EvidenceVariableRole.EXPOSURE);
    } else if (src.hasCoding("http://terminology.hl7.org/CodeSystem/variable-role", "outcome")) {
      tgt.setValue(org.hl7.fhir.model.core.Evidence.EvidenceVariableRole.OUTCOME);
    } else if (src.hasCoding("http://terminology.hl7.org/CodeSystem/variable-role", "covariate")) {
      tgt.setValue(org.hl7.fhir.model.core.Evidence.EvidenceVariableRole.COVARIATE);
    } else {
      tgt.addExtension(EVIDENCE_VARIABLE_DEFINITION_VARIABLE_ROLE, Coding43_N.convertCoding(src.getCodingFirstRep()));
    }
    return tgt;
  }

  static public org.hl7.fhir.r4b.model.CodeableConcept convertEvidenceVariableRole(org.hl7.fhir.model.core.Enumeration<org.hl7.fhir.model.core.Evidence.EvidenceVariableRole> src) throws FHIRException {
    if (src == null || src.isEmpty())
      return null;
    org.hl7.fhir.r4b.model.CodeableConcept tgt = new org.hl7.fhir.r4b.model.CodeableConcept();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    if (src.hasExtension(EVIDENCE_VARIABLE_DEFINITION_VARIABLE_ROLE)) {
      tgt.addCoding(Coding43_N.convertCoding(src.getExtensionByUrl(EVIDENCE_VARIABLE_DEFINITION_VARIABLE_ROLE).getValueCoding()));
    } else if (src.getValue() != null) {
      switch (src.getValue()) {
        case POPULATION:
          tgt.addCoding("http://terminology.hl7.org/CodeSystem/variable-role", "population", "Population");
          break;
        case EXPOSURE:
          tgt.addCoding("http://terminology.hl7.org/CodeSystem/variable-role", "exposure", "Exposure");
          break;
        case OUTCOME:
          tgt.addCoding("http://terminology.hl7.org/CodeSystem/variable-role", "outcome", "Outcome");
          break;
        case COVARIATE:
          tgt.addCoding("http://terminology.hl7.org/CodeSystem/variable-role", "covariate", "Covariate");
          break;
        default:
          break;
      }
    }
    return tgt;
  }

  // also used by EvidenceVariable43_N
  static CodeableConcept convertHandlingCode(Enumeration<Enumerations.EvidenceVariableHandling> src) {
    if (src == null || src.isEmpty())
      return null;
    CodeableConcept tgt = new CodeableConcept();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    if (src.getValue() != null) {
      tgt.addCoding(src.getSystem(), src.getCode(), src.getDisplay());
    }
    return tgt;
  }

  static Enumeration<Enumerations.EvidenceVariableHandling> convertHandlingCode(CodeableConcept src) {
    if (src == null || src.isEmpty())
      return null;
    Enumeration<Enumerations.EvidenceVariableHandling> tgt = new Enumeration<Enumerations.EvidenceVariableHandling>(new Enumerations.EvidenceVariableHandlingEnumFactory());
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    for (Coding t : src.getCodingList()) {
      Enumerations.EvidenceVariableHandling e;
      try {
        e = Enumerations.EvidenceVariableHandling.fromCode(t.getCode());
      } catch (FHIRException ex) {
        continue; // not an R4B code (R4B enums have no isValidCode)
      }
      if (e != null && e.getSystem().equals(t.getSystem())) {
        tgt.setValue(e);
        break;
      }
    }
    return tgt;
  }


}
