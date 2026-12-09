package org.hl7.fhir.convertors.conv43_N.resources43_N;

import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Identifier43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.DateTime43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.CrossVersionDatatype43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.CrossVersionElements43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.AdverseEvent;
import org.hl7.fhir.model.core.CodeableReference;
import org.hl7.fhir.model.core.DateTimeType;
import org.hl7.fhir.model.core.Enumeration;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.
  
  Redistribution and use in source and binary forms, with or without modification, 
  are permitted provided that the following conditions are met:
  
   * Redistributions of source code must retain the above copyright notice, this 
     list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above copyright notice, 
     this list of conditions and the following disclaimer in the documentation 
     and/or other materials provided with the distribution.
   * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.
  
  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
  POSSIBILITY OF SUCH DAMAGE.
  
*/

/**
 * R4B AdverseEvent <-> R6 AdverseEvent. R6 added a lot (mostly in R5), and dropped a few things:
 *
 *   status                               R6 only, and required: R4B to R6 defaults to unknown; anything but a plain unknown is a 5.0 extension in R4B
 *   identifier (R4B 0..1, R6 0..*)        first, the rest in 5.0 extensions
 *   event <-> code
 *   date <-> effectDateTime              an R6 effectPeriod is a 6.0 extension
 *   resultingCondition <-> resultingEffect   reference only CodeableReferences; the rest in 5.0 extensions
 *   outcome (R4B 0..1, R6 0..*)           first, the rest in 5.0 extensions
 *   contributor <-> participant.actor    participants with more than an actor in 5.0 extensions
 *   subjectMedicalHistory <-> supportingInfo   reference only CodeableReferences; the rest in 5.0 extensions
 *   severity, referenceDocument          R6 dropped them: 4.3 extensions
 *   suspectEntity.instance               Reference <-> CodeableReference; if there's a concept, the whole thing in a 5.0 extension
 *   suspectEntity.causality (R4B 0..*, R6 0..1)  first, the rest in 4.3 extensions
 *   causality.assessment <-> entityRelatedness, causality.method <-> assessmentMethod, productRelatedness 4.3 extension
 */
public class AdverseEvent43_N {

  private static final String[] V5 = {"expectedInResearchStudy", "contributingFactor", "preventiveAction", "mitigatingAction", "note"};
  private static final String[] V5_LISTS = {"identifier", "resultingEffect", "outcome", "participant", "supportingInfo"};
  private static final String[] R4B_ONLY = {"severity", "referenceDocument"};

  public static org.hl7.fhir.model.core.AdverseEvent convertAdverseEvent(org.hl7.fhir.r4b.model.AdverseEvent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.AdverseEvent tgt = new org.hl7.fhir.model.core.AdverseEvent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt, CrossVersionElements43_N.urls("AdverseEvent", "5.0", V5,
      CrossVersionElements43_N.urls("AdverseEvent", "5.0", V5_LISTS, CrossVersionElements43_N.url("AdverseEvent", "6.0", "effect"), url("status"))));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", V5);
    // R6 status is required, and R4B doesn't have one: unknown, unless the extension says otherwise
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", "status");
    if (!tgt.hasStatus())
      tgt.setStatus(AdverseEvent.AdverseEventStatus.UNKNOWN);
    // R6 dropped these
    CrossVersionElements43_N.r4bElementsToExtensions(src, "AdverseEvent", tgt.getExtension(), R4B_ONLY);
    if (src.hasIdentifier())
      tgt.addIdentifier(Identifier43_N.convertIdentifier(src.getIdentifier()));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", "identifier");
    if (src.hasActuality()) {
      tgt.setActualityElement(new Enumeration<>(new AdverseEvent.AdverseEventActualityEnumFactory()));
      CrossVersionElements43_N.copyCodeToR6(src.getActualityElement(), tgt.getActualityElement(), src.fhirType(), "actuality");
    }
    for (org.hl7.fhir.r4b.model.CodeableConcept t : src.getCategory())
      tgt.addCategory(CodeableConcept43_N.convertCodeableConcept(t));
    if (src.hasEvent())
      tgt.setCode(CodeableConcept43_N.convertCodeableConcept(src.getEvent()));
    if (src.hasSubject())
      tgt.setSubject(Reference43_N.convertReference(src.getSubject()));
    if (src.hasEncounter())
      tgt.setEncounter(Reference43_N.convertReference(src.getEncounter()));
    if (src.hasDate())
      tgt.setEffect(DateTime43_N.convertDateTime(src.getDateElement()));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "6.0", "effect");
    if (src.hasDetected())
      tgt.setDetectedElement(DateTime43_N.convertDateTime(src.getDetectedElement()));
    if (src.hasRecordedDate())
      tgt.setRecordedDateElement(DateTime43_N.convertDateTime(src.getRecordedDateElement()));
    for (org.hl7.fhir.r4b.model.Reference t : src.getResultingCondition())
      tgt.addResultingEffect(Reference43_N.convertReferenceToCodeableReference(t));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", "resultingEffect");
    if (src.hasLocation())
      tgt.setLocation(Reference43_N.convertReference(src.getLocation()));
    if (src.hasSeriousness())
      tgt.setSeriousness(CodeableConcept43_N.convertCodeableConcept(src.getSeriousness()));
    if (src.hasOutcome())
      tgt.addOutcome(CodeableConcept43_N.convertCodeableConcept(src.getOutcome()));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", "outcome");
    if (src.hasRecorder())
      tgt.setRecorder(Reference43_N.convertReference(src.getRecorder()));
    for (org.hl7.fhir.r4b.model.Reference t : src.getContributor())
      tgt.addParticipant().setActor(Reference43_N.convertReference(t));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", "participant");
    for (org.hl7.fhir.r4b.model.Reference t : src.getStudy())
      tgt.addStudy(Reference43_N.convertReference(t));
    for (org.hl7.fhir.r4b.model.AdverseEvent.AdverseEventSuspectEntityComponent t : src.getSuspectEntity())
      tgt.addSuspectEntity(convertAdverseEventSuspectEntityComponent(t));
    for (org.hl7.fhir.r4b.model.Reference t : src.getSubjectMedicalHistory())
      tgt.addSupportingInfo(Reference43_N.convertReferenceToCodeableReference(t));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", "supportingInfo");
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.AdverseEvent convertAdverseEvent(org.hl7.fhir.model.core.AdverseEvent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.AdverseEvent tgt = new org.hl7.fhir.r4b.model.AdverseEvent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt, CrossVersionElements43_N.urls("AdverseEvent", "4.3", R4B_ONLY));
    CrossVersionElements43_N.extensionsToR4BElements(src.getExtension(), tgt, "AdverseEvent", R4B_ONLY);
    CrossVersionElements43_N.elementsToExtensions(src, tgt.getExtension(), "5.0", V5);
    // unknown is the default, when there's no extension
    if (src.hasStatus() && (src.getStatus() != AdverseEvent.AdverseEventStatus.UNKNOWN || src.getStatusElement().hasExtension() || src.getStatusElement().hasId()))
      CrossVersionElements43_N.elementsToExtensions(src, tgt.getExtension(), "5.0", "status");
    for (org.hl7.fhir.model.core.Identifier t : src.getIdentifierList()) {
      if (!tgt.hasIdentifier())
        tgt.setIdentifier(Identifier43_N.convertIdentifier(t));
      else
        tgt.addExtension(url("identifier"), Identifier43_N.convertIdentifier(t));
    }
    if (src.hasActuality()) {
      tgt.setActualityElement(new org.hl7.fhir.r4b.model.Enumeration<>(new org.hl7.fhir.r4b.model.AdverseEvent.AdverseEventActualityEnumFactory()));
      CrossVersionElements43_N.copyCodeToR4B(src.getActualityElement(), tgt.getActualityElement(), src.fhirType(), "actuality");
    }
    for (org.hl7.fhir.model.core.CodeableConcept t : src.getCategoryList())
      tgt.addCategory(CodeableConcept43_N.convertCodeableConcept(t));
    if (src.hasCode())
      tgt.setEvent(CodeableConcept43_N.convertCodeableConcept(src.getCode()));
    if (src.hasSubject())
      tgt.setSubject(Reference43_N.convertReference(src.getSubject()));
    if (src.hasEncounter())
      tgt.setEncounter(Reference43_N.convertReference(src.getEncounter()));
    if (src.getEffect() instanceof DateTimeType)
      tgt.setDateElement(DateTime43_N.convertDateTime((DateTimeType) src.getEffect()));
    else if (src.hasEffect())
      tgt.addExtension(CrossVersionElements43_N.url("AdverseEvent", "6.0", "effect"), ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().convertType(src.getEffect()));
    if (src.hasDetected())
      tgt.setDetectedElement(DateTime43_N.convertDateTime(src.getDetectedElement()));
    if (src.hasRecordedDate())
      tgt.setRecordedDateElement(DateTime43_N.convertDateTime(src.getRecordedDateElement()));
    for (CodeableReference t : src.getResultingEffectList()) {
      if (isReferenceOnly(t))
        tgt.addResultingCondition(Reference43_N.convertReference(t.getReference()));
      else
        tgt.addExtension(CrossVersionDatatype43_N.convertToExtension(url("resultingEffect"), t));
    }
    if (src.hasLocation())
      tgt.setLocation(Reference43_N.convertReference(src.getLocation()));
    if (src.hasSeriousness())
      tgt.setSeriousness(CodeableConcept43_N.convertCodeableConcept(src.getSeriousness()));
    for (org.hl7.fhir.model.core.CodeableConcept t : src.getOutcomeList()) {
      if (!tgt.hasOutcome())
        tgt.setOutcome(CodeableConcept43_N.convertCodeableConcept(t));
      else
        tgt.addExtension(url("outcome"), CodeableConcept43_N.convertCodeableConcept(t));
    }
    if (src.hasRecorder())
      tgt.setRecorder(Reference43_N.convertReference(src.getRecorder()));
    for (AdverseEvent.AdverseEventParticipantComponent t : src.getParticipantList()) {
      if (t.hasActor() && !t.hasFunction() && !t.hasId() && !t.hasExtension() && !t.hasModifierExtension())
        tgt.addContributor(Reference43_N.convertReference(t.getActor()));
      else
        tgt.addExtension(CrossVersionDatatype43_N.convertToExtension(url("participant"), t));
    }
    for (org.hl7.fhir.model.core.Reference t : src.getStudyList())
      tgt.addStudy(Reference43_N.convertReference(t));
    for (AdverseEvent.AdverseEventSuspectEntityComponent t : src.getSuspectEntityList())
      tgt.addSuspectEntity(convertAdverseEventSuspectEntityComponent(t));
    for (CodeableReference t : src.getSupportingInfoList()) {
      if (isReferenceOnly(t))
        tgt.addSubjectMedicalHistory(Reference43_N.convertReference(t.getReference()));
      else
        tgt.addExtension(CrossVersionDatatype43_N.convertToExtension(url("supportingInfo"), t));
    }
    return tgt;
  }

  private static String url(String name) {
    return CrossVersionElements43_N.url("AdverseEvent", "5.0", name);
  }

  private static boolean isReferenceOnly(CodeableReference t) {
    return t.hasReference() && !t.hasConcept() && !t.hasId() && !t.hasExtension();
  }

  public static org.hl7.fhir.model.core.AdverseEvent.AdverseEventSuspectEntityComponent convertAdverseEventSuspectEntityComponent(org.hl7.fhir.r4b.model.AdverseEvent.AdverseEventSuspectEntityComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.AdverseEvent.AdverseEventSuspectEntityComponent tgt = new org.hl7.fhir.model.core.AdverseEvent.AdverseEventSuspectEntityComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt,
      CrossVersionElements43_N.url("AdverseEvent.suspectEntity", "5.0", "instance"), CrossVersionElements43_N.url("AdverseEvent.suspectEntity", "6.0", "occurrence"));
    // the whole instance, if there was more than a reference
    CrossVersionElements43_N.extensionsToElementsForPath(src.getExtension(), tgt, "AdverseEvent.suspectEntity", "5.0", "instance");
    if (!tgt.hasInstance() && src.hasInstance())
      tgt.setInstance(Reference43_N.convertReferenceToCodeableReference(src.getInstance()));
    CrossVersionElements43_N.extensionsToElementsForPath(src.getExtension(), tgt, "AdverseEvent.suspectEntity", "6.0", "occurrence");
    // R6 has a single causality
    if (src.hasCausality())
      tgt.setCausality(convertAdverseEventSuspectEntityCausalityComponent(src.getCausalityFirstRep()));
    for (int i = 1; i < src.getCausality().size(); i++)
      tgt.addExtension(CrossVersionDatatype43_N.convertR4BElementToExtension(CrossVersionElements43_N.url("AdverseEvent.suspectEntity", "4.3", "causality"), src.getCausality().get(i)));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.AdverseEvent.AdverseEventSuspectEntityComponent convertAdverseEventSuspectEntityComponent(org.hl7.fhir.model.core.AdverseEvent.AdverseEventSuspectEntityComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.AdverseEvent.AdverseEventSuspectEntityComponent tgt = new org.hl7.fhir.r4b.model.AdverseEvent.AdverseEventSuspectEntityComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt, CrossVersionElements43_N.url("AdverseEvent.suspectEntity", "4.3", "causality"));
    // R4B instance is only a Reference
    if (src.hasInstance()) {
      if (src.getInstance().hasReference())
        tgt.setInstance(Reference43_N.convertReference(src.getInstance().getReference()));
      if (!isReferenceOnly(src.getInstance()))
        tgt.addExtension(CrossVersionDatatype43_N.convertToExtension(CrossVersionElements43_N.url("AdverseEvent.suspectEntity", "5.0", "instance"), src.getInstance()));
    }
    CrossVersionElements43_N.elementsToExtensionsForPath(src, "AdverseEvent.suspectEntity", tgt.getExtension(), "6.0", "occurrence");
    if (src.hasCausality())
      tgt.addCausality(convertAdverseEventSuspectEntityCausalityComponent(src.getCausality()));
    CrossVersionElements43_N.extensionsToR4BElements(src.getExtension(), tgt, "AdverseEvent.suspectEntity", "causality");
    return tgt;
  }

  public static org.hl7.fhir.model.core.AdverseEvent.AdverseEventSuspectEntityCausalityComponent convertAdverseEventSuspectEntityCausalityComponent(org.hl7.fhir.r4b.model.AdverseEvent.AdverseEventSuspectEntityCausalityComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.AdverseEvent.AdverseEventSuspectEntityCausalityComponent tgt = new org.hl7.fhir.model.core.AdverseEvent.AdverseEventSuspectEntityCausalityComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    // R6 dropped productRelatedness
    CrossVersionElements43_N.r4bElementsToExtensions(src, "AdverseEvent.suspectEntity.causality", tgt.getExtension(), "productRelatedness");
    if (src.hasAssessment())
      tgt.setEntityRelatedness(CodeableConcept43_N.convertCodeableConcept(src.getAssessment()));
    if (src.hasMethod())
      tgt.setAssessmentMethod(CodeableConcept43_N.convertCodeableConcept(src.getMethod()));
    if (src.hasAuthor())
      tgt.setAuthor(Reference43_N.convertReference(src.getAuthor()));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.AdverseEvent.AdverseEventSuspectEntityCausalityComponent convertAdverseEventSuspectEntityCausalityComponent(org.hl7.fhir.model.core.AdverseEvent.AdverseEventSuspectEntityCausalityComponent src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.AdverseEvent.AdverseEventSuspectEntityCausalityComponent tgt = new org.hl7.fhir.r4b.model.AdverseEvent.AdverseEventSuspectEntityCausalityComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt, CrossVersionElements43_N.url("AdverseEvent.suspectEntity.causality", "4.3", "productRelatedness"));
    CrossVersionElements43_N.extensionsToR4BElements(src.getExtension(), tgt, "AdverseEvent.suspectEntity.causality", "productRelatedness");
    if (src.hasEntityRelatedness())
      tgt.setAssessment(CodeableConcept43_N.convertCodeableConcept(src.getEntityRelatedness()));
    if (src.hasAssessmentMethod())
      tgt.setMethod(CodeableConcept43_N.convertCodeableConcept(src.getAssessmentMethod()));
    if (src.hasAuthor())
      tgt.setAuthor(Reference43_N.convertReference(src.getAuthor()));
    return tgt;
  }
}
