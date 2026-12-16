package org.hl7.fhir.convertors.conv43_N.resources43_N;

import org.hl7.fhir.convertors.conv43_N.datatypes43_N.Utilities43_N;
import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Identifier43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.Period43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.CrossVersionElements43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.ResearchSubject;

/**
 * R4B ResearchSubject <-> R6 ResearchSubject
 *
 * status        R4B status is the subject's progress (http://hl7.org/fhir/research-subject-status). In R6 that's a
 *               subjectState with that code; R6 status is a (required) publication status, which defaults to
 *               unknown, and anything but a plain unknown is a 5.0 extension in R4B. Going back, R4B status is the
 *               code of the last subjectState with a code in that system; that subjectState isn't kept unless it's
 *               more than the code, and the other subjectStates are 6.0 extensions
 * individual    is R6 subject
 * assignedArm,  are the names of R4B ResearchStudy arms: 4.3 extensions
 * actualArm
 * consent       R6 has many: the first, and the rest as 6.0 extensions
 */
public class ResearchSubject43_N {

  public static final String STATUS_SYSTEM = "http://hl7.org/fhir/research-subject-status";
  private static final String[] R4B_ONLY = {"assignedArm", "actualArm"};
  private static final String[] V6 = {"subjectMilestone", "comparisonGroup"};

  public static ResearchSubject convertResearchSubject(org.hl7.fhir.r4b.model.ResearchSubject src) throws FHIRException {
    if (src == null)
      return null;
    ResearchSubject tgt = new ResearchSubject();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt,
      CrossVersionElements43_N.urls("ResearchSubject", "6.0", V6, CrossVersionElements43_N.url("ResearchSubject", "5.0", "status"),
        CrossVersionElements43_N.url("ResearchSubject", "6.0", "subjectState"), CrossVersionElements43_N.url("ResearchSubject", "6.0", "consent")));
    CrossVersionElements43_N.r4bElementsToExtensions(src, "ResearchSubject", tgt.getExtension(), R4B_ONLY);
    for (org.hl7.fhir.r4b.model.Identifier t : src.getIdentifier())
      tgt.addIdentifier(Identifier43_N.convertIdentifier(t));
    // R6 status is required, and R4B doesn't have one: unknown, unless the extension says otherwise
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "5.0", "status");
    if (!tgt.hasStatus())
      tgt.setStatus(PublicationStatus.UNKNOWN);
    if (src.hasPeriod())
      tgt.setPeriod(Period43_N.convertPeriod(src.getPeriod()));
    if (src.hasStudy())
      tgt.setStudy(Reference43_N.convertReference(src.getStudy()));
    if (src.hasIndividual())
      tgt.setSubject(Reference43_N.convertReference(src.getIndividual()));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "6.0", "subjectState");
    // if the states are in the extension, they all are (see below)
    if (src.hasStatus() && !tgt.hasSubjectState()) {
      ResearchSubject.ResearchSubjectSubjectStateComponent state = tgt.addSubjectState();
      state.getCode().addCoding().setSystem(STATUS_SYSTEM).setCode(src.getStatusElement().getValueAsString());
      // the status's id and extensions are the code's
      ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src.getStatusElement(), state.getCode().getCodingFirstRep().getCodeElement());
    }
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "6.0", V6);
    if (src.hasConsent())
      tgt.addConsent(Reference43_N.convertReference(src.getConsent()));
    CrossVersionElements43_N.extensionsToElements(src.getExtension(), tgt, "6.0", "consent");
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.ResearchSubject convertResearchSubject(ResearchSubject src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.ResearchSubject tgt = new org.hl7.fhir.r4b.model.ResearchSubject();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyDomainResource(src, tgt, CrossVersionElements43_N.urls("ResearchSubject", "4.3", R4B_ONLY));
    CrossVersionElements43_N.extensionsToR4BElements(src.getExtension(), tgt, "ResearchSubject", R4B_ONLY);
    for (org.hl7.fhir.model.core.Identifier t : src.getIdentifierList())
      tgt.addIdentifier(Identifier43_N.convertIdentifier(t));
    if (src.hasStatus() && (src.getStatus() != PublicationStatus.UNKNOWN || src.getStatusElement().hasExtension() || src.getStatusElement().hasId()))
      CrossVersionElements43_N.elementsToExtensions(src, tgt.getExtension(), "5.0", "status");
    if (src.hasPeriod())
      tgt.setPeriod(Period43_N.convertPeriod(src.getPeriod()));
    if (src.hasStudy())
      tgt.setStudy(Reference43_N.convertReference(src.getStudy()));
    if (src.hasSubject())
      tgt.setIndividual(Reference43_N.convertReference(src.getSubject()));
    ResearchSubject.ResearchSubjectSubjectStateComponent status = null;
    for (ResearchSubject.ResearchSubjectSubjectStateComponent t : src.getSubjectStateList())
      if (t.getCode().hasCoding(STATUS_SYSTEM))
        status = t;
    if (status != null) {
      if (Utilities43_N.canHoldR4B(tgt.getStatusElement(), codeInSystem(status))) {
        tgt.getStatusElement().setValueAsString(codeInSystem(status));
        // the code's id and extensions are the R4B status's
        ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(codingInSystem(status).getCodeElement(), tgt.getStatusElement());
      } else {
        // R6 has codes R4B doesn't: then there's no R4B status, and the subjectState is kept
        tgt.setStatusElement(null);
        status = null;
      }
    }
    String url = CrossVersionElements43_N.url("ResearchSubject", "6.0", "subjectState");
    // the states the R4B status doesn't make again go in the extension - and if any do, they all do (so that their
    // order is kept, and there's no question which of them is the R4B status)
    boolean all = false;
    for (ResearchSubject.ResearchSubjectSubjectStateComponent t : src.getSubjectStateList())
      if (t != status || !isJustTheCode(t))
        all = true;
    for (ResearchSubject.ResearchSubjectSubjectStateComponent t : src.getSubjectStateList())
      if (all)
        tgt.addExtension(org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.CrossVersionDatatype43_N.convertToExtension(url, t));
    CrossVersionElements43_N.elementsToExtensions(src, tgt.getExtension(), "6.0", V6);
    for (org.hl7.fhir.model.core.Reference t : src.getConsentList())
      if (!tgt.hasConsent())
        tgt.setConsent(Reference43_N.convertReference(t));
      else
        tgt.addExtension(CrossVersionElements43_N.url("ResearchSubject", "6.0", "consent"), Reference43_N.convertReference(t));
    return tgt;
  }

  private static org.hl7.fhir.model.core.Coding codingInSystem(ResearchSubject.ResearchSubjectSubjectStateComponent state) {
    for (org.hl7.fhir.model.core.Coding c : state.getCode().getCodingList())
      if (STATUS_SYSTEM.equals(c.getSystem()))
        return c;
    return null;
  }

  private static String codeInSystem(ResearchSubject.ResearchSubjectSubjectStateComponent state) {
    for (org.hl7.fhir.model.core.Coding c : state.getCode().getCodingList())
      if (STATUS_SYSTEM.equals(c.getSystem()))
        return c.getCode();
    return null;
  }

  // a subjectState that the R4B status code makes again exactly
  private static boolean isJustTheCode(ResearchSubject.ResearchSubjectSubjectStateComponent state) {
    ResearchSubject.ResearchSubjectSubjectStateComponent regenerated = new ResearchSubject.ResearchSubjectSubjectStateComponent();
    // (with the code's id and extensions, which are the R4B status's)
    regenerated.getCode().addCoding().setSystem(STATUS_SYSTEM).setCodeElement(codingInSystem(state).getCodeElement().copy(org.hl7.fhir.model.Base.COPY_NOTHING));
    return state.equalsDeep(regenerated);
  }

}
