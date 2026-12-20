package org.hl7.fhir.convertors.conv43_N.resources43_N;

import org.hl7.fhir.convertors.VersionConvertorConstants;
import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Annotation43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Identifier43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.Expression43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.metadata43_N.RelatedArtifact43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Canonical43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.DateTime43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Id43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.MarkDown43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.Uri43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.CrossVersionDatatype43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.CrossVersionElements43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.RequestOrchestration;
import org.hl7.fhir.r4b.model.RequestGroup;

/**
 * R4B RequestGroup <-> R6 RequestOrchestration (renamed in R5).
 *
 * Elements R6 added are carried in R4B as cross-version extensions. R4B action.participant is a Reference;
 * R6 action.participant is a backbone element. A participant that is just an actor reference goes to the
 * R4B Reference; anything more goes, whole, into a 5.0 participant extension on the action.
 */
public class RequestOrchestration43_N {

  private static final String RO = "RequestOrchestration";
  private static final String ACTION = "RequestOrchestration.action";
  private static final String RELATED = "RequestOrchestration.action.relatedAction";
  private static final String[] RO_V5 = {"goal"};
  private static final String[] ACTION_V5 = {"linkId", "goal", "input", "output", "location", "definition", "transform", "dynamicValue"};
  private static final String[] ACTION_V6 = {"applicabilityBehavior"};
  private static final String[] RELATED_V5 = {"endRelationship"};
  private static final String PARTICIPANT_URL = CrossVersionElements43_N.url(ACTION, "5.0", "participant");

  public static RequestOrchestration convertRequestOrchestration(RequestGroup src) throws FHIRException {
    if (src == null)
      return null;
    RequestOrchestration tgt = new RequestOrchestration();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt, CrossVersionElements43_N.urls(RO, "5.0", RO_V5));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", RO_V5);
    for (org.hl7.fhir.r4b.model.Identifier t : src.getIdentifier())
      tgt.addIdentifier(Identifier43_N.convertIdentifier(t));
    for (org.hl7.fhir.r4b.model.CanonicalType t : src.getInstantiatesCanonical())
      tgt.getInstantiatesCanonicalList().add(Canonical43_N.convertCanonical(t));
    for (org.hl7.fhir.r4b.model.UriType t : src.getInstantiatesUri())
      tgt.getInstantiatesUriList().add(Uri43_N.convertUri(t));
    for (org.hl7.fhir.r4b.model.Reference t : src.getBasedOn())
      tgt.addBasedOn(Reference43_N.convertReference(t));
    for (org.hl7.fhir.r4b.model.Reference t : src.getReplaces())
      tgt.addReplaces(Reference43_N.convertReference(t));
    if (src.hasGroupIdentifier())
      tgt.setGroupIdentifier(Identifier43_N.convertIdentifier(src.getGroupIdentifier()));
    if (src.hasStatus())
      toR6(src.getStatusElement(), tgt.getStatusElement(), src.fhirType(), "status");
    if (src.hasIntent())
      toR6(src.getIntentElement(), tgt.getIntentElement(), src.fhirType(), "intent");
    if (src.hasPriority())
      toR6(src.getPriorityElement(), tgt.getPriorityElement(), src.fhirType(), "priority");
    if (src.hasCode())
      tgt.setCode(CodeableConcept43_N.convertCodeableConcept(src.getCode()));
    if (src.hasSubject())
      tgt.setSubject(Reference43_N.convertReference(src.getSubject()));
    if (src.hasEncounter())
      tgt.setEncounter(Reference43_N.convertReference(src.getEncounter()));
    if (src.hasAuthoredOn())
      tgt.setAuthoredOnElement(DateTime43_N.convertDateTime(src.getAuthoredOnElement()));
    if (src.hasAuthor())
      tgt.setAuthor(Reference43_N.convertReference(src.getAuthor()));
    CodeableConcept43_N.convertReasonsToR6(src.getReasonCode(), src.getReasonReference(), tgt.getReasonList());
    for (org.hl7.fhir.r4b.model.Annotation t : src.getNote())
      tgt.addNote(Annotation43_N.convertAnnotation(t));
    for (RequestGroup.RequestGroupActionComponent t : src.getAction())
      tgt.addAction(convertAction(t));
    return tgt;
  }

  public static RequestGroup convertRequestOrchestration(RequestOrchestration src) throws FHIRException {
    if (src == null)
      return null;
    RequestGroup tgt = new RequestGroup();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt);
    CrossVersionElements43_N.elementsToExtensions(src, tgt.getExtension(), "5.0", RO_V5);
    for (org.hl7.fhir.model.core.Identifier t : src.getIdentifierList())
      tgt.addIdentifier(Identifier43_N.convertIdentifier(t));
    for (org.hl7.fhir.model.core.CanonicalType t : src.getInstantiatesCanonicalList())
      tgt.getInstantiatesCanonical().add(Canonical43_N.convertCanonical(t));
    for (org.hl7.fhir.model.core.UriType t : src.getInstantiatesUriList())
      tgt.getInstantiatesUri().add(Uri43_N.convertUri(t));
    for (org.hl7.fhir.model.core.Reference t : src.getBasedOnList())
      tgt.addBasedOn(Reference43_N.convertReference(t));
    for (org.hl7.fhir.model.core.Reference t : src.getReplacesList())
      tgt.addReplaces(Reference43_N.convertReference(t));
    if (src.hasGroupIdentifier())
      tgt.setGroupIdentifier(Identifier43_N.convertIdentifier(src.getGroupIdentifier()));
    if (src.hasStatus())
      toR4B(src.getStatusElement(), tgt.getStatusElement(), src.fhirType(), "status");
    if (src.hasIntent())
      toR4B(src.getIntentElement(), tgt.getIntentElement(), src.fhirType(), "intent");
    if (src.hasPriority())
      toR4B(src.getPriorityElement(), tgt.getPriorityElement(), src.fhirType(), "priority");
    if (src.hasCode())
      tgt.setCode(CodeableConcept43_N.convertCodeableConcept(src.getCode()));
    if (src.hasSubject())
      tgt.setSubject(Reference43_N.convertReference(src.getSubject()));
    if (src.hasEncounter())
      tgt.setEncounter(Reference43_N.convertReference(src.getEncounter()));
    if (src.hasAuthoredOn())
      tgt.setAuthoredOnElement(DateTime43_N.convertDateTime(src.getAuthoredOnElement()));
    if (src.hasAuthor())
      tgt.setAuthor(Reference43_N.convertReference(src.getAuthor()));
    CodeableConcept43_N.convertReasonsToR4B(src.getReasonList(), tgt.getReasonCode(), tgt.getReasonReference());
    for (org.hl7.fhir.model.core.Annotation t : src.getNoteList())
      tgt.addNote(Annotation43_N.convertAnnotation(t));
    for (RequestOrchestration.RequestOrchestrationActionComponent t : src.getActionList())
      tgt.addAction(convertAction(t));
    return tgt;
  }

  public static RequestOrchestration.RequestOrchestrationActionComponent convertAction(RequestGroup.RequestGroupActionComponent src) throws FHIRException {
    if (src == null)
      return null;
    RequestOrchestration.RequestOrchestrationActionComponent tgt = new RequestOrchestration.RequestOrchestrationActionComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt,
      CrossVersionElements43_N.urls(ACTION, "5.0", ACTION_V5, CrossVersionElements43_N.urls(ACTION, "6.0", ACTION_V6, PARTICIPANT_URL)));
    CrossVersionElements43_N.extensionsToElementsForPath(src.getExtension(), tgt, ACTION, "5.0", ACTION_V5);
    CrossVersionElements43_N.extensionsToElementsForPath(src.getExtension(), tgt, ACTION, "6.0", ACTION_V6);
    if (src.hasPrefix())
      tgt.setPrefixElement(String43_N.convertString(src.getPrefixElement()));
    if (src.hasTitle())
      tgt.setTitleElement(String43_N.convertString(src.getTitleElement()));
    if (src.hasDescription())
      tgt.setDescriptionElement(MarkDown43_N.convertStringToMarkdown(src.getDescriptionElement()));
    if (src.hasTextEquivalent())
      tgt.setTextEquivalentElement(MarkDown43_N.convertStringToMarkdown(src.getTextEquivalentElement()));
    if (src.hasPriority())
      toR6(src.getPriorityElement(), tgt.getPriorityElement(), src.fhirType(), "priority");
    for (org.hl7.fhir.r4b.model.CodeableConcept t : src.getCode())
      tgt.addCode(CodeableConcept43_N.convertCodeableConcept(t));
    for (org.hl7.fhir.r4b.model.RelatedArtifact t : src.getDocumentation())
      tgt.addDocumentation(RelatedArtifact43_N.convertRelatedArtifact(t));
    for (RequestGroup.RequestGroupActionConditionComponent t : src.getCondition()) {
      RequestOrchestration.RequestOrchestrationActionConditionComponent c = tgt.addCondition();
      ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(t, c);
      if (t.hasKind())
        toR6(t.getKindElement(), c.getKindElement(), t.fhirType(), "kind");
      if (t.hasExpression())
        c.setExpression(Expression43_N.convertExpression(t.getExpression()));
    }
    for (RequestGroup.RequestGroupActionRelatedActionComponent t : src.getRelatedAction())
      tgt.addRelatedAction(convertRelatedAction(t));
    // the types R4B and R6 allow differ (R6 RelativeTime)
    CrossVersionElements43_N.choiceToR6(src, src.getExtension(), "RequestOrchestration.action", "timing", tgt, tgt.getExtension());
    // (in the order of their group indexes, if they have them - see below)
    java.util.List<RequestOrchestration.RequestOrchestrationActionParticipantComponent> participants = new java.util.ArrayList<>();
    java.util.Map<RequestOrchestration.RequestOrchestrationActionParticipantComponent, Integer> index = new java.util.IdentityHashMap<>();
    for (org.hl7.fhir.r4b.model.Reference t : src.getParticipant()) {
      RequestOrchestration.RequestOrchestrationActionParticipantComponent p = new RequestOrchestration.RequestOrchestrationActionParticipantComponent();
      p.setActor(Reference43_N.convertReference(t));
      groupIndex(t, p.getActor(), p, index);
      participants.add(p);
    }
    for (org.hl7.fhir.r4b.model.Extension ext : src.getExtension())
      if (PARTICIPANT_URL.equals(ext.getUrl())) {
        RequestOrchestration.RequestOrchestrationActionParticipantComponent p = new RequestOrchestration.RequestOrchestrationActionParticipantComponent();
        CrossVersionDatatype43_N.populateDatatype(ext, p);
        groupIndex(ext, p, p, index);
        participants.add(p);
      }
    if (!index.isEmpty())
      participants.sort((a, b) -> Integer.compare(index.getOrDefault(a, Integer.MAX_VALUE), index.getOrDefault(b, Integer.MAX_VALUE)));
    tgt.getParticipantList().addAll(participants);
    if (src.hasType())
      tgt.setType(CodeableConcept43_N.convertCodeableConcept(src.getType()));
    if (src.hasGroupingBehavior())
      toR6(src.getGroupingBehaviorElement(), tgt.getGroupingBehaviorElement(), src.fhirType(), "groupingBehavior");
    if (src.hasSelectionBehavior())
      toR6(src.getSelectionBehaviorElement(), tgt.getSelectionBehaviorElement(), src.fhirType(), "selectionBehavior");
    if (src.hasRequiredBehavior())
      toR6(src.getRequiredBehaviorElement(), tgt.getRequiredBehaviorElement(), src.fhirType(), "requiredBehavior");
    if (src.hasPrecheckBehavior())
      toR6(src.getPrecheckBehaviorElement(), tgt.getPrecheckBehaviorElement(), src.fhirType(), "precheckBehavior");
    if (src.hasCardinalityBehavior())
      toR6(src.getCardinalityBehaviorElement(), tgt.getCardinalityBehaviorElement(), src.fhirType(), "cardinalityBehavior");
    if (src.hasResource())
      tgt.setResource(Reference43_N.convertReference(src.getResource()));
    for (RequestGroup.RequestGroupActionComponent t : src.getAction())
      tgt.addAction(convertAction(t));
    return tgt;
  }

  public static RequestGroup.RequestGroupActionComponent convertAction(RequestOrchestration.RequestOrchestrationActionComponent src) throws FHIRException {
    if (src == null)
      return null;
    RequestGroup.RequestGroupActionComponent tgt = new RequestGroup.RequestGroupActionComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    CrossVersionElements43_N.elementsToExtensionsForPath(src, ACTION, tgt.getExtension(), "5.0", ACTION_V5);
    CrossVersionElements43_N.elementsToExtensionsForPath(src, ACTION, tgt.getExtension(), "6.0", ACTION_V6);
    if (src.hasPrefix())
      tgt.setPrefixElement(String43_N.convertString(src.getPrefixElement()));
    if (src.hasTitle())
      tgt.setTitleElement(String43_N.convertString(src.getTitleElement()));
    if (src.hasDescription())
      tgt.setDescriptionElement(markdownToString(src.getDescriptionElement()));
    if (src.hasTextEquivalent())
      tgt.setTextEquivalentElement(markdownToString(src.getTextEquivalentElement()));
    if (src.hasPriority())
      toR4B(src.getPriorityElement(), tgt.getPriorityElement(), src.fhirType(), "priority");
    for (org.hl7.fhir.model.core.CodeableConcept t : src.getCodeList())
      tgt.addCode(CodeableConcept43_N.convertCodeableConcept(t));
    for (org.hl7.fhir.model.core.RelatedArtifact t : src.getDocumentationList())
      tgt.addDocumentation(RelatedArtifact43_N.convertRelatedArtifact(t));
    for (RequestOrchestration.RequestOrchestrationActionConditionComponent t : src.getConditionList()) {
      RequestGroup.RequestGroupActionConditionComponent c = tgt.addCondition();
      ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(t, c);
      if (t.hasKind())
        toR4B(t.getKindElement(), c.getKindElement(), t.fhirType(), "kind");
      if (t.hasExpression())
        c.setExpression(Expression43_N.convertExpression(t.getExpression()));
    }
    for (RequestOrchestration.RequestOrchestrationActionRelatedActionComponent t : src.getRelatedActionList())
      tgt.addRelatedAction(convertRelatedAction(t));
    // the types R4B and R6 allow differ (R6 RelativeTime)
    CrossVersionElements43_N.choiceToR4B(src, src.getExtension(), "RequestOrchestration.action", "timing", tgt, tgt.getExtension());
    // R4B participants are references; the rest are extensions. If that changes their order, each gets its position
    // in a group index extension
    boolean reordered = false;
    boolean other = false;
    for (RequestOrchestration.RequestOrchestrationActionParticipantComponent t : src.getParticipantList()) {
      if (isJustAnActorReference(t) && other)
        reordered = true;
      other = other || !isJustAnActorReference(t);
    }
    for (int i = 0; i < src.getParticipantList().size(); i++) {
      RequestOrchestration.RequestOrchestrationActionParticipantComponent t = src.getParticipantList().get(i);
      org.hl7.fhir.r4b.model.Element e;
      if (isJustAnActorReference(t)) {
        e = Reference43_N.convertReference(t.getActorReference());
        tgt.addParticipant((org.hl7.fhir.r4b.model.Reference) e);
      } else {
        e = CrossVersionDatatype43_N.convertToExtension(PARTICIPANT_URL, t);
        tgt.addExtension((org.hl7.fhir.r4b.model.Extension) e);
      }
      if (reordered)
        e.addExtension(VersionConvertorConstants.EXT_GROUP_INDEX, new org.hl7.fhir.r4b.model.IntegerType(i));
    }
    if (src.hasType())
      tgt.setType(CodeableConcept43_N.convertCodeableConcept(src.getType()));
    if (src.hasGroupingBehavior())
      toR4B(src.getGroupingBehaviorElement(), tgt.getGroupingBehaviorElement(), src.fhirType(), "groupingBehavior");
    if (src.hasSelectionBehavior())
      toR4B(src.getSelectionBehaviorElement(), tgt.getSelectionBehaviorElement(), src.fhirType(), "selectionBehavior");
    if (src.hasRequiredBehavior())
      toR4B(src.getRequiredBehaviorElement(), tgt.getRequiredBehaviorElement(), src.fhirType(), "requiredBehavior");
    if (src.hasPrecheckBehavior())
      toR4B(src.getPrecheckBehaviorElement(), tgt.getPrecheckBehaviorElement(), src.fhirType(), "precheckBehavior");
    if (src.hasCardinalityBehavior())
      toR4B(src.getCardinalityBehaviorElement(), tgt.getCardinalityBehaviorElement(), src.fhirType(), "cardinalityBehavior");
    if (src.hasResource())
      tgt.setResource(Reference43_N.convertReference(src.getResource()));
    for (RequestOrchestration.RequestOrchestrationActionComponent t : src.getActionList())
      tgt.addAction(convertAction(t));
    return tgt;
  }

  // the group index on src, if there is one, and the copy of it taken off the R6 element
  private static void groupIndex(org.hl7.fhir.r4b.model.Element src, org.hl7.fhir.model.Base copy, RequestOrchestration.RequestOrchestrationActionParticipantComponent p,
      java.util.Map<RequestOrchestration.RequestOrchestrationActionParticipantComponent, Integer> index) {
    org.hl7.fhir.r4b.model.Extension ext = src.getExtensionByUrl(VersionConvertorConstants.EXT_GROUP_INDEX);
    if (ext != null && ext.getValue() instanceof org.hl7.fhir.r4b.model.IntegerType)
      index.put(p, ((org.hl7.fhir.r4b.model.IntegerType) ext.getValue()).getValue());
    if (copy instanceof org.hl7.fhir.model.core.Element)
      ((org.hl7.fhir.model.core.Element) copy).getExtension().removeIf(e -> VersionConvertorConstants.EXT_GROUP_INDEX.equals(e.getUrl()));
  }

  private static boolean isJustAnActorReference(RequestOrchestration.RequestOrchestrationActionParticipantComponent p) {
    return p.hasActor() && p.getActor() instanceof org.hl7.fhir.model.core.Reference && !p.hasId() && !p.hasExtension() && !p.hasModifierExtension()
      && !p.hasType() && !p.hasTypeCanonical() && !p.hasTypeReference() && !p.hasRole() && !p.hasFunction();
  }

  public static RequestOrchestration.RequestOrchestrationActionRelatedActionComponent convertRelatedAction(RequestGroup.RequestGroupActionRelatedActionComponent src) throws FHIRException {
    RequestOrchestration.RequestOrchestrationActionRelatedActionComponent tgt = new RequestOrchestration.RequestOrchestrationActionRelatedActionComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt, CrossVersionElements43_N.urls(RELATED, "5.0", RELATED_V5));
    CrossVersionElements43_N.extensionsToElementsForPath(src.getExtension(), tgt, RELATED, "5.0", RELATED_V5);
    if (src.hasActionId())
      tgt.setTargetIdElement(Id43_N.convertId(src.getActionIdElement()));
    if (src.hasRelationship())
      toR6(src.getRelationshipElement(), tgt.getRelationshipElement(), src.fhirType(), "relationship");
    if (src.hasOffset())
      tgt.setOffset(ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().convertType(src.getOffset()));
    return tgt;
  }

  public static RequestGroup.RequestGroupActionRelatedActionComponent convertRelatedAction(RequestOrchestration.RequestOrchestrationActionRelatedActionComponent src) throws FHIRException {
    RequestGroup.RequestGroupActionRelatedActionComponent tgt = new RequestGroup.RequestGroupActionRelatedActionComponent();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyBackboneElement(src, tgt);
    CrossVersionElements43_N.elementsToExtensionsForPath(src, RELATED, tgt.getExtension(), "5.0", RELATED_V5);
    if (src.hasTargetId())
      tgt.setActionIdElement(Id43_N.convertId(src.getTargetIdElement()));
    if (src.hasRelationship())
      toR4B(src.getRelationshipElement(), tgt.getRelationshipElement(), src.fhirType(), "relationship");
    if (src.hasOffset())
      tgt.setOffset(ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().convertType(src.getOffset()));
    return tgt;
  }

  private static org.hl7.fhir.r4b.model.StringType markdownToString(org.hl7.fhir.model.core.MarkdownType src) throws FHIRException {
    org.hl7.fhir.r4b.model.StringType tgt = new org.hl7.fhir.r4b.model.StringType(src.getValue());
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    return tgt;
  }

  // the code lists are the same in R4B and R6 (R6 added some relationship types - those can't go to R4B)
  private static void toR6(org.hl7.fhir.r4b.model.Enumeration<?> src, org.hl7.fhir.model.core.Enumeration<?> tgt, String path, String name) throws FHIRException {
    CrossVersionElements43_N.copyCodeToR6(src, tgt, path.replace("RequestGroup", "RequestOrchestration"), name);
  }

  private static void toR4B(org.hl7.fhir.model.core.Enumeration<?> src, org.hl7.fhir.r4b.model.Enumeration<?> tgt, String path, String name) throws FHIRException {
    CrossVersionElements43_N.copyCodeToR4B(src, tgt, path, name);
  }
}
