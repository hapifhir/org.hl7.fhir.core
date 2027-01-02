package org.hl7.fhir.validation.instance.type;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.SignedJWT;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.binary.Base64;
import org.apache.commons.lang3.StringUtils;
import org.apache.xml.security.c14n.CanonicalizationException;
import org.apache.xml.security.c14n.InvalidCanonicalizerException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.ValidationInformation;
import org.hl7.fhir.model.core.Enumerations.FHIRVersion;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.ElementModelUtilities;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.elementmodel.ParserBase;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.testing.CompareUtilities;
import org.hl7.fhir.services.validation.BundleValidationRule;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.json.model.JsonElement;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.xml.XMLUtil;
import org.hl7.fhir.utilities.*;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.instance.ResourcePercentageLogger;
import org.hl7.fhir.validation.instance.utils.CertificateScanner.CertificateResult;
import org.hl7.fhir.validation.instance.utils.DigitalSignatureSupport.DigitalSignatureWrapper;
import org.hl7.fhir.validation.instance.utils.*;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import javax.xml.parsers.ParserConfigurationException;

@Slf4j
public class BundleValidator extends BaseValidator {
  public class StringWithSource {

    private String reference;
    private Element source;
    private boolean warning;
    private boolean nlLink;

    public StringWithSource(String reference, Element source, boolean warning, boolean nlLink) {
      this.reference = reference;
      this.source = source;
      this.warning = warning;
      this.nlLink = nlLink;
    }

    public String getReference() {
      return reference;
    }

    public Element getSource() {
      return source;
    }

    public boolean isWarning() {
      return warning;
    }

    public boolean isNlLink() {
      return nlLink;
    }

  }


  public final static String URI_REGEX3 = "((http|https)://([A-Za-z0-9\\\\\\.\\:\\%\\$]*\\/)*)?(Account|ActivityDefinition|AllergyIntolerance|AdverseEvent|Appointment|AppointmentResponse|AuditEvent|Basic|Binary|BodySite|Bundle|CapabilityStatement|CarePlan|CareTeam|ChargeItem|Claim|ClaimResponse|ClinicalImpression|CodeSystem|Communication|CommunicationRequest|CompartmentDefinition|Composition|ConceptMap|Condition (aka Problem)|Consent|Contract|Coverage|DataElement|DetectedIssue|Device|DeviceComponent|DeviceMetric|DeviceRequest|DeviceUseStatement|DiagnosticReport|DocumentManifest|DocumentReference|EligibilityRequest|EligibilityResponse|Encounter|Endpoint|EnrollmentRequest|EnrollmentResponse|EpisodeOfCare|ExpansionProfile|ExplanationOfBenefit|FamilyMemberHistory|Flag|Goal|GraphDefinition|Group|GuidanceResponse|HealthcareService|ImagingManifest|ImagingStudy|Immunization|ImmunizationRecommendation|ImplementationGuide|Library|Linkage|List|Location|Measure|MeasureReport|Media|Medication|MedicationAdministration|MedicationDispense|MedicationRequest|MedicationStatement|MessageDefinition|MessageHeader|NamingSystem|NutritionOrder|Observation|OperationDefinition|OperationOutcome|Organization|Parameters|Patient|PaymentNotice|PaymentReconciliation|Person|PlanDefinition|Practitioner|PractitionerRole|Procedure|ProcedureRequest|ProcessRequest|ProcessResponse|Provenance|Questionnaire|QuestionnaireResponse|ReferralRequest|RelatedPerson|RequestGroup|ResearchStudy|ResearchSubject|RiskAssessment|Schedule|SearchParameter|Sequence|ServiceDefinition|Slot|Specimen|StructureDefinition|StructureMap|Subscription|Substance|SupplyDelivery|SupplyRequest|Task|TestScript|TestReport|ValueSet|VisionPrescription)\\/[A-Za-z0-9\\-\\.]{1,64}(\\/_history\\/[A-Za-z0-9\\-\\.]{1,64})?";
  private String serverBase;

  public BundleValidator(BaseValidator parent, String serverBase) {
    super(parent);
    this.serverBase = serverBase;
  }

  public boolean validateBundle(ValidationContext hostContext, List<ValidationMessage> errors, Element bundle, NodeStack stack, boolean checkSpecials, ResourcePercentageLogger pct, ValidationInformation.ValidationMode mode) throws FHIRException {
    boolean ok = true;

    String type = bundle.getNamedChildValue(TYPE, false);
    type = StringUtils.defaultString(type);
    List<Element> entries = new ArrayList<Element>();
    bundle.getNamedChildren(ENTRY, entries);

    List<Element> links = new ArrayList<Element>();
    bundle.getNamedChildren(LINK, links);
    if (links.size() > 0) {
      int i = 0;
      for (Element l : links) {
        ok = validateLink(hostContext.getFrame(), errors, bundle, links, l, stack.push(l, i++, null, null), type, entries) && ok;
      }
    }

    if (entries.size() == 0) {
      ok = rule(hostContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, stack.getLiteralPath(), !(type.equals(DOCUMENT) || type.equals(MESSAGE)), I18nConstants.BUNDLE_BUNDLE_ENTRY_NOFIRST) && ok;
    } else {
      // Get the first entry, the MessageHeader or Document
      Element firstEntry = entries.get(0);
      // Get the stack of the first entry
      NodeStack firstStack = stack.push(firstEntry, 0, null, null);

      String fullUrl = firstEntry.getNamedChildValue(FULL_URL, false);

      if (type.equals(DOCUMENT)) {
        Element resource = firstEntry.getNamedChild(RESOURCE, false);
        if (rule(hostContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, firstEntry.line(), firstEntry.col(), stack.addToLiteralPath(ENTRY, PATH_ARG), resource != null, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOFIRSTRESOURCE)) {
          String id = resource.getNamedChildValue(ID, false);
          ok = validateDocument(hostContext.getFrame(), errors, bundle, entries, resource, firstStack.push(resource, -1, null, null), fullUrl, id) && ok;
        }
        if (!VersionUtilities.isThisOrLater(FHIRVersion._4_0_1.getDisplay(), bundle.getProperty().getStructure().getFhirVersion().getDisplay(), VersionUtilities.VersionPrecision.MINOR)) {
          ok = handleSpecialCaseForLastUpdated(hostContext.getFrame(), bundle, errors, stack) && ok;
        }
        ok = checkAllInterlinked(hostContext.getFrame(), errors, entries, stack, bundle, false) && ok;
      } else if (type.equals(MESSAGE)) {
        Element resource = firstEntry.getNamedChild(RESOURCE, false);
        if (rule(hostContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, firstEntry.line(), firstEntry.col(), stack.addToLiteralPath(ENTRY, PATH_ARG), resource != null, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOFIRSTRESOURCE)) {
          String id = resource.getNamedChildValue(ID, false);
          ok = validateMessage(hostContext.getFrame(), errors, bundle, entries, resource, firstStack.push(resource, -1, null, null), fullUrl, id) && ok;
          ok = checkAllInterlinked(hostContext.getFrame(), errors, entries, stack, bundle, true) && ok;
        }
      } else if (type.equals(SEARCHSET)) {
        ok = checkSearchSet(hostContext.getFrame(), errors, bundle, entries, stack) && ok;
      }
      // We do not yet have rules requiring that the id and fullUrl match when dealing with messaging Bundles
      //      validateResourceIds(errors, UNKNOWN_DATE_TIME, entries, stack);
    }

    int count = 0;
    Map<String, Integer> counter = new HashMap<>();

    boolean fullUrlOptional = Utilities.existsInList(type, "transaction", "transaction-response", "batch", "batch-response");

    for (Element entry : entries) {
      NodeStack estack = stack.push(entry, count, null, null);
      String fullUrl = entry.getNamedChildValue(FULL_URL, false);
      String url = getCanonicalURLForEntry(entry);
      String id = getIdForEntry(entry);
      String rtype = getTypeForEntry(entry);
      ok = checkRequestMatchesResource(hostContext.getFrame(), errors, entry, estack, rtype, id) && ok;

      if (!Utilities.noString(fullUrl)) {
        if (Utilities.isAbsoluteUrl(fullUrl)) {
          boolean fullUrlMatchesRegex = urlPattern.matcher(fullUrl).matches();
          if (rtype != null && fullUrlMatchesRegex) {
            if (rule(hostContext.getFrame(), errors, "2023-11-13", IssueType.INVALID, entry.line(), entry.col(), estack.getLiteralPath(), id != null, I18nConstants.BUNDLE_ENTRY_URL_MATCHES_NO_ID, fullUrl)) {
              ok = rule(hostContext.getFrame(), errors, "2023-11-13", IssueType.INVALID, entry.line(), entry.col(), estack.getLiteralPath(), fullUrl.endsWith("/" + rtype + "/" + id), I18nConstants.BUNDLE_ENTRY_URL_MATCHES_TYPE_ID, fullUrl, rtype, id) && ok;
            } else {
              ok = false;
            }
          }
        } else {
          ok = false;
          rule(hostContext.getFrame(), errors, "2023-11-13", IssueType.INVALID, entry.line(), entry.col(), estack.getLiteralPath(), false, I18nConstants.BUNDLE_ENTRY_URL_ABSOLUTE, fullUrl);
        }
      }
      if (url != null) {
        boolean urlMatchesRegex = urlPattern.matcher(url).matches();
        if (url.equals(fullUrl) && !isV3orV2Url(url)) {
          // the fullUrl can be the canonical URL when that ends with the id. If it does, but is not [base]/[type]/[id],
          // it's allowed, and the author is told that the two would line up better if it were
          if (rule(hostContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, entry.line(), entry.col(), estack.getLiteralPath(), url.endsWith("/" + id), I18nConstants.BUNDLE_BUNDLE_ENTRY_MISMATCHIDURL, url, fullUrl, id)) {
            warning(hostContext.getFrame(), errors, "2026-12-31", IssueType.INVALID, entry.line(), entry.col(), estack.getLiteralPath(), urlMatchesRegex, I18nConstants.BUNDLE_BUNDLE_ENTRY_CANONICAL_NOT_RESTFUL, url, rtype, id);
          } else {
            ok = false;
          }
        }
        ok = rule(hostContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, entry.line(), entry.col(), estack.getLiteralPath(), !url.equals(fullUrl) || serverBase == null || (url.equals(Utilities.pathURL(serverBase, entry.getNamedChild(RESOURCE, false).fhirType(), id))), I18nConstants.BUNDLE_BUNDLE_ENTRY_CANONICAL, url, fullUrl) && ok;
      }

      if (!VersionUtilities.isR2Ver(context.getFHIRVersion())) {
        ok = rule(hostContext.getFrame(), errors, NO_RULE_DATE, IssueType.INVALID, entry.line(), entry.col(), estack.getLiteralPath(), fullUrlOptional || fullUrl != null, I18nConstants.BUNDLE_BUNDLE_ENTRY_FULLURL_REQUIRED) && ok;
      }
      // check bundle profile requests
      if (rtype != null) {
        int rcount = counter.containsKey(rtype) ? counter.get(rtype) + 1 : 0;
        counter.put(rtype, rcount);
        Element res = entry.getNamedChild(RESOURCE, false);
        NodeStack rstack = estack.push(res, -1, null, null);
        for (BundleValidationRule bvr : hostContext.getFrame().getSettings().getBundleValidationRules()) {
          if (meetsRule(bvr, rtype, rcount, count)) {
            StructureDefinition defn = context.fetchResource(StructureDefinition.class, bvr.getProfile(), VersionResolutionRules.defaultRule());
            if (defn == null) {
              // an error on the entry, not an exception: an exception would lose the results of everything validated so far
              ok = rule(hostContext.getFrame(), errors, NO_RULE_DATE, IssueType.NOTFOUND, res.line(), res.col(), rstack.getLiteralPath(), false, I18nConstants.BUNDLE_RULE_PROFILE_UNKNOWN, bvr.getRule(), bvr.getProfile()) && ok;
            } else {
              if (hostContext.getFrame().getSettings().isCrumbTrails()) {
                signpost(hostContext.getFrame(), errors, NO_RULE_DATE, IssueType.INFORMATIONAL, res.line(), res.col(), stack.getLiteralPath(), I18nConstants.VALIDATION_VAL_PROFILE_SIGNPOST_BUNDLE_PARAM, defn.getUrl());
              }
              stack.resetIds();
              ok = validator().startInner(hostContext, errors, res, res, defn, rstack, false, pct, mode, false) && ok;
            }
          }
        }
        // also, while we're here, check the specials, since this doesn't happen anywhere else
        // (they are part of validating the resource against its type, so not if the policy advisor says not to do that)
        if (((InstanceValidator) parent).checksBaseType(hostContext, res, rstack, mode)) {
          ((InstanceValidator) parent).checkSpecials(hostContext, errors, res, rstack, true, pct, mode, true, ok);
        }
      }

      // todo: check specials
      count++;
    }
    // this is the R5 signature approach. hasChild is always false in R6+, so we don't need to specifically test for R6
    if (bundle.hasChild("signature")) {
      ok = validateSignature(hostContext.getFrame(), errors, bundle, null, null, bundle.getNamedChild("signature"), stack) && ok;
    }
    // this is the R6 signature approach
    // it can be preadopted in R5-, so we don't check the version here
    List<Element> signatureProvenances = new ArrayList<>();
    ElementModelUtilities.findSignatures(bundle, signatureProvenances);
    // what each signature covers leaves out the entries holding signing Provenances - the whole
    // entry, so that adding a signature doesn't change what the others signed
    List<Element> signingEntries = signingEntries(bundle, signatureProvenances);
    // For discussion (not in the specification): a patient notes section (LOINC 51855-5) in a document's
    // Composition is left out of what the signatures sign, so that the patient can add notes to a signed
    // document without breaking its signatures. Only a section of the Composition itself, with the title the
    // reader is shown for it ("Patient's Comments", in any case): each one is reported where it is, since nothing in it is
    // covered by the signatures. Any other patient notes section is signed like the rest of the document
    // Whether that is done is a setting (ValidatorSettings.signaturesIgnorePatientComments). When it is off, the section is
    // signed like the rest of the document, and nothing is said about it
    List<Element> excluded = new ArrayList<>(signingEntries);
    if (!signatureProvenances.isEmpty() && hostContext.getFrame().getSettings().isSignaturesIgnorePatientComments()) {
      for (PatientNotesSection notes : patientNotesSections(bundle)) {
        String path = stack.getLiteralPath() + "." + notes.path;
        if (notes.nested) {
          hint(hostContext.getFrame(), errors, "2026-12-15", IssueType.INFORMATIONAL, notes.section.line(), notes.section.col(), path, false, I18nConstants.BUNDLE_SIGNATURE_PATIENT_NOTES_NESTED);
        } else if (!PATIENT_NOTES_TITLE.equalsIgnoreCase(notes.section.getNamedChildValue("title"))) { // case doesn't matter
          hint(hostContext.getFrame(), errors, "2026-12-15", IssueType.INFORMATIONAL, notes.section.line(), notes.section.col(), path, false, I18nConstants.BUNDLE_SIGNATURE_PATIENT_NOTES_TITLE,
            PATIENT_NOTES_TITLE, notes.section.getNamedChildValue("title"));
        } else {
          excluded.add(notes.section);
          warning(hostContext.getFrame(), errors, "2026-12-09", IssueType.INFORMATIONAL, notes.section.line(), notes.section.col(), path, false, I18nConstants.BUNDLE_SIGNATURE_PATIENT_NOTES_EXCLUDED, PATIENT_NOTES_TITLE);
          // the sections inside it are left out with it: each is reported where it is too
          warnExcludedSubSections(hostContext.getFrame(), errors, notes.section, path);
        }
      }
    }
    boolean jades = false; // signatures of the JAdES proposal were checked, and others
    boolean others = false;
    for (Element resource : signatureProvenances) {
      for (Element sig : resource.getChildrenByName("signature")) {
        if (isCheckableSignature(sig)) {
          ok = validateSignature(hostContext.getFrame(), errors, bundle, resource, excluded, sig, stack) && ok;
          if (SIG_FORMAT_JADES.equals(signatureFormat(sig))) {
            jades = true;
          } else {
            others = true;
          }
        } else if (isDigitalSignature(sig)) {
          // a digital signature that isn't checked (no data, or a format the validator doesn't check): the other
          // signatures leave it out of what they sign, so nothing vouches for it. validateSignature says why not
          validateSignature(hostContext.getFrame(), errors, bundle, resource, excluded, sig, stack);
        } else if (sig.hasChild("data") && !isSignatureRepresentation(sig)) {
          // data in a format the validator doesn't know (or with no format): it may be a signature of the content,
          // and if it is, nothing has verified it. It isn't left out of what the other signatures sign
          String fmt = signatureFormat(sig);
          if (fmt == null) {
            hint(hostContext.getFrame(), errors, "2026-12-16", IssueType.NOTSUPPORTED, stack, false, I18nConstants.BUNDLE_SIGNATURE_NOT_VERIFIED_NO_FORMAT);
          } else {
            hint(hostContext.getFrame(), errors, "2026-12-16", IssueType.NOTSUPPORTED, stack, false, I18nConstants.BUNDLE_SIGNATURE_NOT_VERIFIED_FORMAT, fmt);
          }
        }
      }
    }
    // say what the signatures don't cover: the entries left out of what they sign. Nothing in those entries (fullUrl,
    // request, the Provenance's own claims) is verified by them, whether the Provenance has a signature or not
    List<Element> entryList = bundle.getChildrenByName("entry");
    for (Element entry : signingEntries) {
      Element provenance = entry.getNamedChild("resource", false);
      boolean signed = false;
      for (Element sig : provenance.getChildrenByName("signature")) {
        signed = signed || isCheckableSignature(sig);
      }
      // the signatures of the JAdES proposal only leave out the entries that hold a digital signature (digitallySigning):
      // an entry with none is part of what they signed
      boolean signedByJades = jades && digitalSignatures(provenance).isEmpty();
      if (signedByJades && !others) {
        continue; // every signature that was checked covers it
      }
      String fullUrl = entry.getNamedChildValue("fullUrl");
      String id = fullUrl != null ? "'" + fullUrl + "'" : "#" + entryList.indexOf(entry) + " (Provenance/" + provenance.getIdBase() + ")";
      hint(hostContext.getFrame(), errors, "2026-12-07", IssueType.INFORMATIONAL, entry.line(), entry.col(), stack.addToLiteralPath(ENTRY + '[' + entryList.indexOf(entry) + ']'), false,
          signedByJades ? I18nConstants.BUNDLE_SIGNATURE_ENTRY_NOT_COVERED_SOME
            : signed ? I18nConstants.BUNDLE_SIGNATURE_ENTRY_NOT_COVERED : I18nConstants.BUNDLE_SIGNATURE_ENTRY_NOT_COVERED_UNSIGNED, id);
    }
    return ok;
  }



  private static final String PATIENT_NOTES_CODE = "51855-5";
  private static final String PATIENT_NOTES_TITLE = "Patient's Comments";

  /** a patient notes section (LOINC 51855-5) of a document's Composition: where it is, and whether it is inside another section */
  private static class PatientNotesSection {
    private final Element section;
    private final String path; // from the Bundle
    private final boolean nested;

    PatientNotesSection(Element section, String path, boolean nested) {
      this.section = section;
      this.path = path;
      this.nested = nested;
    }
  }

  /** The patient notes sections (LOINC 51855-5), at any depth, in a document Bundle's Composition (its first entry) */
  private List<PatientNotesSection> patientNotesSections(Element bundle) {
    List<PatientNotesSection> res = new ArrayList<>();
    if (!"document".equals(bundle.getNamedChildValue("type"))) {
      return res;
    }
    List<Element> entries = bundle.getChildrenByName("entry");
    Element entry = entries.isEmpty() ? null : entries.get(0);
    Element comp = entry == null ? null : entry.getNamedChild("resource", false);
    if (comp != null && "Composition".equals(comp.fhirType())) {
      findPatientNotes(comp, ENTRY + "[0].resource", false, res);
    }
    return res;
  }

  /** a warning on each section, at any depth, inside a patient notes section that the signatures leave out */
  private void warnExcludedSubSections(ValidationFrame frame, List<ValidationMessage> errors, Element parent, String path) {
    int i = 0;
    for (Element section : parent.getChildrenByName("section")) {
      String spath = path + ".section[" + i + "]";
      i++;
      warning(frame, errors, "2026-12-18", IssueType.INFORMATIONAL, section.line(), section.col(), spath, false, I18nConstants.BUNDLE_SIGNATURE_PATIENT_NOTES_SECTION_EXCLUDED);
      warnExcludedSubSections(frame, errors, section, spath);
    }
  }

  private void findPatientNotes(Element parent, String path, boolean nested, List<PatientNotesSection> res) {
    int i = 0;
    for (Element section : parent.getChildrenByName("section")) {
      String spath = path + ".section[" + i + "]";
      i++;
      boolean notes = false;
      Element code = section.getNamedChild("code");
      if (code != null) {
        for (Element coding : code.getChildrenByName("coding")) {
          notes = notes || ("http://loinc.org".equals(coding.getNamedChildValue("system")) && PATIENT_NOTES_CODE.equals(coding.getNamedChildValue("code")));
        }
      }
      if (notes) {
        res.add(new PatientNotesSection(section, spath, nested));
      } else {
        findPatientNotes(section, spath, true, res);
      }
    }
  }

  private boolean validateLink(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> links, Element link, NodeStack stack, String type, List<Element> entries) {
    switch (type) {
    case "document": return validateDocumentLink(frame, errors, bundle, links, link, stack, entries);
    case "message": return validateMessageLink(frame, errors, bundle, links, link, stack, entries);
    case "history":
    case "searchset": return validateSearchLink(frame, errors, bundle, links, link, stack);
    case "collection": return validateCollectionLink(frame, errors, bundle, links, link, stack);
    case "subscription-notification": return validateSubscriptionLink(frame, errors, bundle, links, link, stack);
    case "transaction":
    case "transaction-response":
    case "batch":
    case "batch-response":
      return validateTransactionOrBatchLink(frame, errors, bundle, links, link, stack);
    default:
      return true; // unknown document type, deal with that elsewhere
    }
    //    rule(errors, "2022-12-09", IssueType.INVALID, l.line(), l.col(), stack.getLiteralPath(), false, I18nConstants.BUNDLE_LINK_UNKNOWN, );    
  }

  private boolean validateDocumentLink(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> links, Element link, NodeStack stack, List<Element> entries) {
    boolean ok = true;
    Element relE = link.getNamedChild("relation", false);
    if (relE != null) {
      NodeStack relStack = stack.push(relE, -1, null, null); 
      String rel = relE.getValue();
      warning(frame, errors, "2022-12-09", IssueType.INVALID, relE.line(), relE.col(), relStack.getLiteralPath(), !Utilities.existsInList(rel, "first", "previous", "next", "last"), I18nConstants.BUNDLE_LINK_SEARCH_PROHIBITED, rel);
      if ("self".equals(rel)) {
        ok = rule(frame, errors, "2022-12-09", IssueType.INVALID, relE.line(), relE.col(), relStack.getLiteralPath(), relationshipUnique(rel, link, links), I18nConstants.BUNDLE_LINK_SEARCH_NO_DUPLICATES, rel) && ok;
      }
      if ("stylesheet".equals(rel)) {
        Element urlE = link.getNamedChild("url", false);
        if (urlE != null) {
          NodeStack urlStack = stack.push(urlE, -1, null, null); 
          String url = urlE.getValue();
          if (url != null) {
            if (Utilities.isAbsoluteUrl(url)) {
              // todo: do we need to consider rel = base?
              if (url.equals("https://hl7.org/fhir/fhir.css")) {
                // well, this is ok!
              } else {
                warning(frame, errors, "2022-12-09", IssueType.BUSINESSRULE, urlE.line(), urlE.col(), urlStack.getLiteralPath(), false, I18nConstants.BUNDLE_LINK_STYELSHEET_EXTERNAL);
                if (url.startsWith("http://")) {
                  warning(frame, errors, "2022-12-09", IssueType.BUSINESSRULE, urlE.line(), urlE.col(), urlStack.getLiteralPath(), false, I18nConstants.BUNDLE_LINK_STYELSHEET_INSECURE);
                } 
                if (!Utilities.isAbsoluteUrlLinkable(url)) {
                  warning(frame, errors, "2022-12-09", IssueType.BUSINESSRULE, urlE.line(), urlE.col(), urlStack.getLiteralPath(), false, I18nConstants.BUNDLE_LINK_STYELSHEET_LINKABLE);
                }
              }
            } else {
              // has to resolve in the bundle
              boolean found = false;
              for (Element e : entries) {
                Element res = e.getNamedChild(RESOURCE, false);
                if (res != null && (""+res.fhirType()+"/"+res.getIdBase()).equals(url)) {
                  found = true;
                  break;
                }                
              }
              ok = rule(frame, errors, "2022-12-09", IssueType.NOTFOUND, urlE.line(), urlE.col(), urlStack.getLiteralPath(), found, I18nConstants.BUNDLE_LINK_STYELSHEET_NOT_FOUND) && ok;              
            }
          }
        }
      }
    }
    return ok;
  }

  private boolean validateMessageLink(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> links, Element link, NodeStack stack, List<Element> entries) {
    boolean ok = true;
    Element relE = link.getNamedChild("relation", false);
    if (relE != null) {
      NodeStack relStack = stack.push(relE, -1, null, null); 
      String rel = relE.getValue();
      warning(frame, errors, "2022-12-09", IssueType.INVALID, relE.line(), relE.col(), relStack.getLiteralPath(), !Utilities.existsInList(rel, "first", "previous", "next", "last"), I18nConstants.BUNDLE_LINK_SEARCH_PROHIBITED, rel);
      if ("self".equals(rel)) {
        ok = rule(frame, errors, "2022-12-09", IssueType.INVALID, relE.line(), relE.col(), relStack.getLiteralPath(), relationshipUnique(rel, link, links), I18nConstants.BUNDLE_LINK_SEARCH_NO_DUPLICATES, rel) && ok;
      }
    }
    return ok;
  }

  private boolean validateSearchLink(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> links, Element link,  NodeStack stack) {
    String rel = StringUtils.defaultString(link.getNamedChildValue("relation", false));
    if (Utilities.existsInList(rel, "first", "previous", "next", "last", "self")) {
      return rule(frame, errors, "2022-12-09", IssueType.INVALID, link.line(), link.col(), stack.getLiteralPath(), relationshipUnique(rel, link, links), I18nConstants.BUNDLE_LINK_SEARCH_NO_DUPLICATES, rel);
    } else {
      return true;
    }
  }

  private boolean relationshipUnique(String rel, Element link, List<Element> links) {
    for (Element l : links) {
      if (l != link && rel.equals(l.getNamedChildValue("relation", false))) {
        return false;
      }
      if (l == link) {
        // we only want to complain once, so we only look above this one
        return true; 
      }
    }
    return true;
  }

  private boolean validateCollectionLink(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> links, Element link, NodeStack stack) {
    boolean ok = true;  
    Element relE = link.getNamedChild("relation", false);
    if (relE != null) {
      NodeStack relStack = stack.push(relE, -1, null, null); 
      String rel = relE.getValue();
      warning(frame, errors, "2022-12-09", IssueType.INVALID, relE.line(), relE.col(), relStack.getLiteralPath(), !Utilities.existsInList(rel, "first", "previous", "next", "last"), I18nConstants.BUNDLE_LINK_SEARCH_PROHIBITED, rel);
      if ("self".equals(rel)) {
        ok = rule(frame, errors, "2022-12-09", IssueType.INVALID, relE.line(), relE.col(), relStack.getLiteralPath(), relationshipUnique(rel, link, links), I18nConstants.BUNDLE_LINK_SEARCH_NO_DUPLICATES, rel) && ok;
      }
    }
    return ok;
  }

  private boolean validateSubscriptionLink(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> links, Element link, NodeStack stack) {
    boolean ok = true;  
    Element relE = link.getNamedChild("relation", false);
    if (relE != null) {
      NodeStack relStack = stack.push(relE, -1, null, null); 
      String rel = relE.getValue();
      warning(frame, errors, "2022-12-09", IssueType.INVALID, relE.line(), relE.col(), relStack.getLiteralPath(), !Utilities.existsInList(rel, "first", "previous", "next", "last"), I18nConstants.BUNDLE_LINK_SEARCH_PROHIBITED, rel);
      if ("self".equals(rel)) {
        ok = rule(frame, errors, "2022-12-09", IssueType.INVALID, relE.line(), relE.col(), relStack.getLiteralPath(), relationshipUnique(rel, link, links), I18nConstants.BUNDLE_LINK_SEARCH_NO_DUPLICATES, rel) && ok;
      }
    }
    return ok;
  }

  private boolean validateTransactionOrBatchLink(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> links, Element link, NodeStack stack) {
    boolean ok = true;  
    Element relE = link.getNamedChild("relation", false);
    if (relE != null) {
      NodeStack relStack = stack.push(relE, -1, null, null); 
      String rel = relE.getValue();
      warning(frame, errors, "2022-12-09", IssueType.INVALID, relE.line(), relE.col(), relStack.getLiteralPath(), !Utilities.existsInList(rel, "first", "previous", "next", "last"), I18nConstants.BUNDLE_LINK_SEARCH_PROHIBITED, rel);
      if ("self".equals(rel)) {
        ok = rule(frame, errors, "2022-12-09", IssueType.INVALID, relE.line(), relE.col(), relStack.getLiteralPath(), relationshipUnique(rel, link, links), I18nConstants.BUNDLE_LINK_SEARCH_NO_DUPLICATES, rel) && ok;
      }
    }
    return ok;
  }

  private boolean checkSearchSet(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> entries, NodeStack stack) {
    boolean ok = true;

    // warning: should have self link
    List<Element> links = new ArrayList<Element>();
    bundle.getNamedChildren(LINK, links);
    Element selfLink = getSelfLink(links);
    List<String> types = new ArrayList<>();
    if (selfLink == null) {
      warning(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), stack.getLiteralPath(), false, I18nConstants.BUNDLE_SEARCH_NOSELF);
    } else {
      readSearchResourceTypes(selfLink.getNamedChildValue("url", false), types);
      if (types.size() == 0) {
        hint(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), stack.getLiteralPath(), false, I18nConstants.BUNDLE_SEARCH_SELF_NOT_UNDERSTOOD);
      }
    }

    Boolean searchMode = readHasSearchMode(entries);
    if (searchMode != null && searchMode == false) { // if no resources have search mode
      boolean typeProblem = false;
      String rtype = null;
      int count = 0;
      for (Element entry : entries) {
        NodeStack estack = stack.push(entry, count, null, null);
        count++;
        Element res = entry.getNamedChild(RESOURCE, false);
        if (rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), estack.getLiteralPath(), res != null, I18nConstants.BUNDLE_SEARCH_ENTRY_NO_RESOURCE)) {
          NodeStack rstack = estack.push(res, -1, null, null);
          String rt = res.fhirType();
          Boolean bok = checkSearchType(types, rt);
          if (bok == null) {
            typeProblem = true;
            hint(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), rstack.getLiteralPath(), selfLink == null, I18nConstants.BUNDLE_SEARCH_ENTRY_TYPE_NOT_SURE);                       
            String id = res.getNamedChildValue("id", false);
            warning(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), rstack.getLiteralPath(), id != null || "OperationOutcome".equals(rt), I18nConstants.BUNDLE_SEARCH_ENTRY_NO_RESOURCE_ID);
          } else if (bok) {
            if (!"OperationOutcome".equals(rt)) {
              String id = res.getNamedChildValue("id", false);
              warning(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), rstack.getLiteralPath(), id != null, I18nConstants.BUNDLE_SEARCH_ENTRY_NO_RESOURCE_ID);
              if (rtype != null && !rt.equals(rtype)) {
                typeProblem = true;
              } else if (rtype == null) {
                rtype = rt;
              }
            }
          } else {
            typeProblem = true;
            warning(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), estack.getLiteralPath(), false, I18nConstants.BUNDLE_SEARCH_ENTRY_WRONG_RESOURCE_TYPE_NO_MODE, rt, types);            
          }
        } else {
          ok = false;
        }
      }
      if (typeProblem) {
        warning(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), stack.getLiteralPath(), !typeProblem, I18nConstants.BUNDLE_SEARCH_NO_MODE);
      } else {
        hint(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), stack.getLiteralPath(), !typeProblem, I18nConstants.BUNDLE_SEARCH_NO_MODE);        
      }
    } else {
      int count = 0;
      for (Element entry : entries) {
        NodeStack estack = stack.push(entry, count, null, null);
        count++;
        Element res = entry.getNamedChild(RESOURCE, false);
        String sm = null;
        Element s = entry.getNamedChild("search", false);
        if (s != null) {
          sm = s.getNamedChildValue("mode", false);
        }
        warning(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), estack.getLiteralPath(), sm != null, I18nConstants.BUNDLE_SEARCH_NO_MODE);
        if (rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), estack.getLiteralPath(), res != null, I18nConstants.BUNDLE_SEARCH_ENTRY_NO_RESOURCE)) {
          NodeStack rstack = estack.push(res, -1, null, null);
          String rt = res.fhirType();
          String id = res.getNamedChildValue("id", false);
          if (sm != null) {
            if ("match".equals(sm)) {
              ok = rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), rstack.getLiteralPath(), id != null, I18nConstants.BUNDLE_SEARCH_ENTRY_NO_RESOURCE_ID) && ok;
              ok = rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), rstack.getLiteralPath(), types.size() == 0 || checkSearchType(types, rt), I18nConstants.BUNDLE_SEARCH_ENTRY_WRONG_RESOURCE_TYPE_MODE, rt, types) && ok;
            } else if ("include".equals(sm)) {
              ok = rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), rstack.getLiteralPath(), id != null, I18nConstants.BUNDLE_SEARCH_ENTRY_NO_RESOURCE_ID) && ok;
            } else { // outcome
              ok = rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, bundle.line(), bundle.col(), rstack.getLiteralPath(), "OperationOutcome".equals(rt), I18nConstants.BUNDLE_SEARCH_ENTRY_WRONG_RESOURCE_TYPE_OUTCOME, rt) && ok;
            }
          }
        } else {
          ok = false;
        }
      }
    }      
    return ok;
  }

  private Boolean checkSearchType(List<String> types, String rt) {
    if (types.size() == 0) {
      return null;
    } else {      
      return Utilities.existsInList(rt, types);
    }
  }

  private Boolean readHasSearchMode(List<Element> entries) {
    boolean all = true;
    boolean any = false;
    for (Element entry : entries) {
      String sm = null;
      Element s = entry.getNamedChild("search", false);
      if (s != null) {
        sm = s.getNamedChildValue("mode", false);
      }
      if (sm != null) {
        any = true;
      } else {
        all = false;
      }
    }
    if (all) {
      return true;
    } else if (any) {
      return null;      
    } else {
      return false;
    }
  }

  private void readSearchResourceTypes(String ref, List<String> types) {
    if (ref == null) {
      return;
    }
    String[] head = null;
    String[] tail = null;
    if (ref.contains("?")) {
      String[] headSplit = ref.substring(0, ref.indexOf("?")).split("\\/");
      head = headSplit;
      String[] tailSplit = ref.substring(ref.indexOf("?")+1).split("\\&");
      tail = tailSplit;
    } else {
      String[] headSplit = ref.split("\\/");
      head = headSplit;
    }
    if (head == null || head.length == 0) {
      return;
    } else if (context.getResourceNames().contains(head[head.length-1])) {
      types.add(head[head.length-1]);
    } else if (tail != null) {
      for (String s : tail) {
        if (s.startsWith("_type=")) {
          // (the value may be escaped: %2C is a comma)
          String[] typeTokens = Utilities.URLDecode(s.substring(6)).split("\\,");
          for (String t : typeTokens) {
            types.add(t);
          }
        }
      }      
    }
  }

  /**
   * In a transaction or a batch, the request of an entry says what is to be done with its resource, so the two have
   * to agree: a POST or a PUT is to the type of the resource, and a PUT to [type]/[id] is to the id that the
   * resource has (a server has to refuse an update whose id is not the one in the URL). A request with a query
   * (a conditional create or update) names no id, and only its type is compared
   */
  private boolean checkRequestMatchesResource(ValidationFrame frame, List<ValidationMessage> errors, Element entry, NodeStack estack, String rtype, String id) {
    Element request = entry.getNamedChild("request", false);
    if (request == null || rtype == null) {
      return true;
    }
    String method = request.getNamedChildValue("method", false);
    String url = request.getNamedChildValue("url", false);
    if (url == null || !Utilities.existsInList(method, "POST", "PUT")) {
      return true;
    }
    boolean ok = true;
    NodeStack rstack = estack.push(request, -1, null, null);
    String path = url.contains("?") ? url.substring(0, url.indexOf("?")) : url;
    if (Utilities.isAbsoluteUrl(path)) {
      return true; // not a request on this server's resources by type
    }
    while (path.startsWith("/")) {
      path = path.substring(1);
    }
    String[] parts = Utilities.simpleSplit(path, "/");
    if (parts.length == 0 || Utilities.noString(parts[0])) {
      return true; // nothing to compare
    }
    for (String part : parts) {
      if (part.startsWith("$")) {
        // an operation, on the system, a type ([type]/$op) or an instance ([type]/[id]/$op): what is posted to it
        // is whatever the operation takes (a Parameters resource, usually), not a resource of that type
        return true;
      }
    }
    ok = rule(frame, errors, "2026-12-31", IssueType.INVALID, request.line(), request.col(), rstack.getLiteralPath(), parts[0].equals(rtype), I18nConstants.BUNDLE_ENTRY_REQUEST_TYPE_MISMATCH, method, url, rtype) && ok;
    if (ok && "PUT".equals(method) && parts.length == 1 && !url.contains("?")) {
      ok = rule(frame, errors, "2026-12-31", IssueType.INVALID, request.line(), request.col(), rstack.getLiteralPath(), false, I18nConstants.BUNDLE_ENTRY_REQUEST_PUT_NO_ID, url) && ok;
    }
    if (ok && "PUT".equals(method) && parts.length == 2 && !url.contains("?")) {
      ok = rule(frame, errors, "2026-12-31", IssueType.INVALID, request.line(), request.col(), rstack.getLiteralPath(), parts[1].equals(id), I18nConstants.BUNDLE_ENTRY_REQUEST_ID_MISMATCH, url, id == null ? "" : id) && ok;
    }
    return ok;
  }

  private Element getSelfLink(List<Element> links) {
    for (Element link : links) {
      if ("self".equals(link.getNamedChildValue("relation", false))) {
        return link;
      }
    }
    return null;
  }

  private boolean validateDocument(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> entries, Element composition, NodeStack stack, String fullUrl, String id) {
    boolean ok = true;
    // first entry must be a composition
    if (rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, composition.line(), composition.col(), stack.getLiteralPath(), composition.getType().equals("Composition"), I18nConstants.BUNDLE_BUNDLE_ENTRY_DOCUMENT)) {

      // the composition subject etc references must resolve in the bundle
      ok = validateDocumentReference(frame, errors, bundle, entries, composition, stack, fullUrl, id, VersionUtilities.isR5Plus(context.getFHIRVersion()), "subject", "Composition") && ok; // (it repeats from R5 on)
      ok = validateDocumentReference(frame, errors, bundle, entries, composition, stack, fullUrl, id, true, "author", "Composition") && ok;
      ok = validateDocumentReference(frame, errors, bundle, entries, composition, stack, fullUrl, id, false, "encounter", "Composition") && ok;
      ok = validateDocumentReference(frame, errors, bundle, entries, composition, stack, fullUrl, id, false, "custodian", "Composition") && ok;
      ok = validateDocumentSubReference(frame, errors, bundle, entries, composition, stack, fullUrl, id, "Composition", "attester", false, "party") && ok;
      ok = validateDocumentSubReference(frame, errors, bundle, entries, composition, stack, fullUrl, id, "Composition", "event", true, "detail") && ok;

      ok = validateSections(frame, errors, bundle, entries, composition, stack, fullUrl, id) && ok;
    } else {
      ok = false;
    }
    return ok;
  }

  private boolean validateSections(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> entries, Element focus, NodeStack stack, String fullUrl, String id) {
    boolean ok = true;
    List<Element> sections = new ArrayList<Element>();
    focus.getNamedChildren("section", sections);
    int i = 0;
    for (Element section : sections) {
      NodeStack localStack = stack.push(section, i, null, null);

      // technically R4+, but there won't be matches from before that
      ok = validateDocumentReference(frame, errors, bundle, entries, section, stack, fullUrl, id, true, "author", "Section") && ok;
      ok = validateDocumentReference(frame, errors, bundle, entries, section, stack, fullUrl, id, false, "focus", "Section") && ok;

      List<Element> sectionEntries = new ArrayList<Element>();
      section.getNamedChildren(ENTRY, sectionEntries);
      int j = 0;
      for (Element sectionEntry : sectionEntries) {
        NodeStack localStack2 = localStack.push(sectionEntry, j, null, null);
        ok = validateBundleReference(frame, errors, bundle, sectionEntry, "Section Entry", localStack2, fullUrl, "Composition", id) && ok;
        j++;
      }
      ok = validateSections(frame, errors, bundle, entries, section, localStack, fullUrl, id) && ok;
      i++;
    }
    return ok;
  }


  public boolean validateDocumentSubReference(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> entries, Element composition, NodeStack stack, String fullUrl, String id, String title, String parent, boolean repeats, String propName) {
    boolean ok = true;
    List<Element> list = new ArrayList<>();
    composition.getNamedChildren(parent, list);
    int i = 0;
    for (Element elem : list) {
      ok = validateDocumentReference(frame, errors, bundle, entries, elem, stack.push(elem, i, null, null), fullUrl, id, repeats, propName, title + "." + parent) && ok;
      i++;
    }
    return ok;
  }

  public boolean validateDocumentReference(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> entries, Element composition, NodeStack stack, String fullUrl, String id, boolean repeats, String propName, String title) {
    boolean ok = true;

    List<Element> list = new ArrayList<>();
    composition.getNamedChildren(propName, list);
    if (repeats) {
      int i = 0;
      for (Element elem : list) {
        ok = validateBundleReference(frame, errors, bundle, elem, title + "." + propName, stack.push(elem, i, null, null), fullUrl, "Composition", id) && ok;
        i++;
      }
    } else if (list.size() > 0) {
      Element elem = list.get(0);
      ok = validateBundleReference(frame, errors, bundle, elem, title + "." + propName, stack.push(elem, -1, null, null), fullUrl, "Composition", id) && ok;
    }
    return ok;
  }

  private boolean validateMessage(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, List<Element> entries, Element messageHeader, NodeStack stack, String fullUrl, String id) {
    boolean ok = true;
    // first entry must be a messageheader
    if (rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, messageHeader.line(), messageHeader.col(), stack.getLiteralPath(), messageHeader.getType().equals("MessageHeader"), I18nConstants.VALIDATION_BUNDLE_MESSAGE)) {
      List<Element> elements = messageHeader.getChildren("focus");
      for (Element elem : elements)
        ok = validateBundleReference(frame, errors, bundle, elem, "MessageHeader Data", stack.push(elem, -1, null, null), fullUrl, "MessageHeader", id) && ok;
    }
    return ok;
  }

  private boolean validateBundleReference(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, Element ref, String name, NodeStack stack, String fullUrl, String type, String id) {
    String reference = null;
    try {
      reference = ref.getNamedChildValue("reference", false);
    } catch (Error e) {
    }

    if (ref != null && !Utilities.noString(reference) && !reference.startsWith("#")) {
      Element target = resolveInBundle(frame, bundle, reference, fullUrl, type, id, stack, errors, name, ref, false, false);
      if (target == null) {
        return false;
      }
    }
    return true;
  }


  /**
   * As per outline for <a href=http://hl7.org/fhir/stu3/documents.html#content>Document Content</a>:
   * <li>"The document date (mandatory). This is found in Bundle.meta.lastUpdated and identifies when the document bundle
   * was assembled from the underlying resources"</li>
   * <p></p>
   * This check was not being done for release versions < r4.
   * <p></p>
   * Related JIRA ticket is <a href=https://jira.hl7.org/browse/FHIR-26544>FHIR-26544</a>
   *
   * @param bundle {@link org.hl7.fhir.services.elementmodel}
   * @param errors {@link List<ValidationMessage>}
   * @param stack {@link NodeStack}
   */
  private boolean handleSpecialCaseForLastUpdated(ValidationFrame frame, Element bundle, List<ValidationMessage> errors, NodeStack stack) {
    boolean ok = bundle.hasChild(META, false)
        && bundle.getNamedChild(META, false).hasChild(LAST_UPDATED, false)
        && bundle.getNamedChild(META, false).getNamedChild(LAST_UPDATED, false).hasValue();
    ruleHtml(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, stack.getLiteralPath(), ok, I18nConstants.DOCUMENT_DATE_REQUIRED, I18nConstants.DOCUMENT_DATE_REQUIRED_HTML);
    return ok;
  }

  private boolean checkAllInterlinked(ValidationFrame frame, List<ValidationMessage> errors, List<Element> entries, NodeStack stack, Element bundle, boolean isMessage) {
    boolean ok = true;
    List<EntrySummary> entryList = new ArrayList<>();
    Map<Element, EntrySummary> summaryForEntry = new IdentityHashMap<>();
    int i = 0;
    for (Element entry : entries) {
      Element r = entry.getNamedChild(RESOURCE, false);
      if (r != null) {
        EntrySummary e = new EntrySummary(i, entry, r);
        entryList.add(e);
        summaryForEntry.put(entry, e);
      }
      i++;
    }

    for (EntrySummary e : entryList) {
      List<StringWithSource> references = findReferences(e.getEntry());
      for (StringWithSource ref : references) {
        Element tgt = resolveInBundle(frame, bundle, ref.getReference(), e.getEntry().getChildValue(FULL_URL), e.getResource().fhirType(), e.getResource().getIdBase(), stack, errors, ref.getSource().getPath(), ref.getSource(), ref.isWarning() || true, ref.isNlLink());
        if (tgt != null) { 
          EntrySummary t = summaryForEntry.get(tgt); 
          if (t != null ) { 
            if (t != e) { 
              e.getTargets().add(t); 
            } else { 
            } 
          } 
        } 
      }
    }

    Set<EntrySummary> visited = new HashSet<>();
    if (entryList.size() > 0) {
      visitLinked(visited, entryList.get(0));
    }
    visitBundleLinks(frame, visited, summaryForEntry, bundle);
    boolean foundRevLinks;
    do {
      foundRevLinks = false;
      for (EntrySummary e : entryList) {
        if (!visited.contains(e)) {
          boolean add = false;
          for (EntrySummary t : e.getTargets()) {
            if (visited.contains(t)) {
              add = true;
            }
          }
          if (add) {
            if (isMessage) {
              hint(frame, errors, NO_RULE_DATE, IssueType.INFORMATIONAL, e.getEntry().line(), e.getEntry().col(), 
                  stack.addToLiteralPath(ENTRY + '[' + e.getIndex() + ']'), isExpectedToBeReverse(e.getResource().fhirType()), 
                  entryMessage(e, I18nConstants.BUNDLE_BUNDLE_ENTRY_REVERSE_MSG, I18nConstants.BUNDLE_BUNDLE_ENTRY_REVERSE_MSG_NO_FU), entryMessageArgs(e));              
            } else {
              // this was illegal up to R4B, but changed to be legal in R5
              if (VersionUtilities.isR5Plus(context.getFHIRVersion())) {
                hint(frame, errors, NO_RULE_DATE, IssueType.INFORMATIONAL, e.getEntry().line(), e.getEntry().col(), 
                    stack.addToLiteralPath(ENTRY + '[' + e.getIndex() + ']'), isExpectedToBeReverse(e.getResource().fhirType()), 
                    entryMessage(e, I18nConstants.BUNDLE_BUNDLE_ENTRY_REVERSE_R5, I18nConstants.BUNDLE_BUNDLE_ENTRY_REVERSE_R5_NO_FU), entryMessageArgs(e));              
              } else {
                warning(frame, errors, NO_RULE_DATE, IssueType.INVALID, e.getEntry().line(), e.getEntry().col(), 
                    stack.addToLiteralPath(ENTRY + '[' + e.getIndex() + ']'), isExpectedToBeReverse(e.getResource().fhirType()), 
                    entryMessage(e, I18nConstants.BUNDLE_BUNDLE_ENTRY_REVERSE_R4, I18nConstants.BUNDLE_BUNDLE_ENTRY_REVERSE_R4_NO_FU), entryMessageArgs(e));
              }
            }
            foundRevLinks = true;
            visitLinked(visited, e);
          }
        }
      }
    } while (foundRevLinks);

    for (EntrySummary e : entryList) {
      Element entry = e.getEntry();
      if (ElementModelUtilities.isSigningProvenance(e.getResource())) {
        // a signature: its target is the Bundle itself ('#/'), not something the Composition links to (what the
        // signatures don't cover in it is reported where they're checked)
        continue;
      }
      if (isMessage) {
        warning(frame, errors, NO_RULE_DATE, IssueType.INFORMATIONAL, entry.line(), entry.col(), stack.addToLiteralPath(ENTRY + '[' + e.getIndex() + ']'), visited.contains(e),
            entryMessage(e, I18nConstants.BUNDLE_BUNDLE_ENTRY_ORPHAN_MESSAGE, I18nConstants.BUNDLE_BUNDLE_ENTRY_ORPHAN_MESSAGE_NO_FU), entryMessageArgs(e));
      } else {
        ok = rule(frame, errors, NO_RULE_DATE, IssueType.INFORMATIONAL, entry.line(), entry.col(), stack.addToLiteralPath(ENTRY + '[' + e.getIndex() + ']'), visited.contains(e),
            entryMessage(e, I18nConstants.BUNDLE_BUNDLE_ENTRY_ORPHAN_DOCUMENT, I18nConstants.BUNDLE_BUNDLE_ENTRY_ORPHAN_DOCUMENT_NO_FU), entryMessageArgs(e)) && ok;
      }
    }
    return ok;
  }

  /**
   * the entry messages identify the entry by its fullUrl; if it doesn't have one, they say so, and identify it by index and type/id instead
   */
  private String entryMessage(EntrySummary e, String withFullUrl, String noFullUrl) {
    return e.getEntry().getChildValue(FULL_URL) != null ? withFullUrl : noFullUrl;
  }

  private Object[] entryMessageArgs(EntrySummary e) {
    String fullUrl = e.getEntry().getChildValue(FULL_URL);
    if (fullUrl != null) {
      return new Object[] { "'" + fullUrl + "'" };
    } else {
      String id = e.getResource().getIdBase();
      return new Object[] { e.getIndex(), id == null ? e.getResource().fhirType() : e.getResource().fhirType() + "/" + id };
    }
  }



  private void visitBundleLinks(ValidationFrame frame, Set<EntrySummary> visited, Map<Element, EntrySummary> summaryForEntry, Element bundle) {
    List<Element> links = bundle.getChildrenByName("link");
    for (Element link : links) {
      String rel = link.getNamedChildValue("relation", false);
      String url = link.getNamedChildValue("url", false);
      if (rel != null && url != null) {
        if (Utilities.existsInList(rel, "stylesheet")) {
          List<Element> candidates = BundleIndex.forBundle(frame.getSession(), bundle).getByTypeAndId(url);
          if (candidates != null) {
            for (Element entry : candidates) {
              EntrySummary e = summaryForEntry.get(entry);
              if (e != null) {
                visited.add(e);
                break;
              }
            }
          }
        }
      }
    }    
  }

  /** a JWS in JSON serialization: the JAdES proposal (for discussion) */
  private static final String SIG_FORMAT_JADES = "application/jose+json";

  /** the formats of the digital signatures the validator checks (validateSignature) */
  private static final Set<String> CHECKED_SIGNATURE_FORMATS = Set.of("application/jose", SIG_FORMAT_JADES, "application/pkcs7-signature");

  /**
   * the formats that are digital signatures: the ones that are checked, and XML Digital Signature, which isn't. A
   * signature in any other format (an image, say) is a representation of a signature, not a signature of the content
   */
  private static final Set<String> DIGITAL_SIGNATURE_FORMATS = Set.of("application/jose", SIG_FORMAT_JADES, "application/pkcs7-signature", "application/xmldsig+xml");

  /** a signature the validator checks: it has data, in a format the validator checks */
  private static boolean isCheckableSignature(Element sig) {
    String fmt = signatureFormat(sig);
    return sig.hasChild("data") && fmt != null && CHECKED_SIGNATURE_FORMATS.contains(fmt);
  }

  /** a digital signature, by its format: what '#' and the JAdES proposal leave out of what they sign, checked or not */
  private static boolean isDigitalSignature(Element sig) {
    String fmt = signatureFormat(sig);
    return fmt != null && DIGITAL_SIGNATURE_FORMATS.contains(fmt);
  }

  /** a representation of a signature (an image of one, or a PDF), by its format: not a signature of the content, so there's nothing to verify */
  private static boolean isSignatureRepresentation(Element sig) {
    String fmt = signatureFormat(sig);
    return fmt != null && (fmt.startsWith("image/") || "application/pdf".equals(fmt));
  }

  /** a signature's format: its sigFormat as a mime type, without parameters and in lower case (null if it has none) */
  private static String signatureFormat(Element sig) {
    String fmt = sig.getNamedChildValue("sigFormat");
    if (Utilities.noString(fmt)) {
      return null;
    }
    if (fmt.contains(";")) {
      fmt = fmt.substring(0, fmt.indexOf(';'));
    }
    return fmt.trim().toLowerCase(java.util.Locale.ROOT);
  }

  /** an exception's message for a validation message: its class, if it has no message of its own */
  private static String exceptionText(Exception e) {
    return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
  }

  private boolean isExpectedToBeReverse(String fhirType) {
    return Utilities.existsInList(fhirType, "Provenance");
  }

  private String getCanonicalURLForEntry(Element entry) {
    Element e = entry.getNamedChild(RESOURCE, false);
    if (e == null)
      return null;
    return e.getNamedChildValue("url", false);
  }

  private String getIdForEntry(Element entry) {
    Element e = entry.getNamedChild(RESOURCE, false);
    if (e == null)
      return null;
    return e.getNamedChildValue(ID, false);
  }

  private String getTypeForEntry(Element entry) {
    Element e = entry.getNamedChild(RESOURCE, false);
    if (e == null)
      return null;
    return e.fhirType();
  }

  /**
   * Check each resource entry to ensure that the entry's fullURL includes the resource's id
   * value. Adds an ERROR ValidationMessge to errors List for a given entry if it references
   * a resource and fullURL does not include the resource's id.
   *
   * @param errors  List of ValidationMessage objects that new errors will be added to.
   * @param entries List of entry Element objects to be checked.
   * @param stack   Current NodeStack used to create path names in error detail messages.
   */
  private void validateResourceIds(ValidationFrame frame, List<ValidationMessage> errors, List<Element> entries, NodeStack stack) {
    // TODO: Need to handle _version
    int i = 0;
    for (Element entry : entries) {
      String fullUrl = entry.getNamedChildValue(FULL_URL, false);
      Element resource = entry.getNamedChild(RESOURCE, false);
      String id = resource != null ? resource.getNamedChildValue(ID, false) : null;
      if (id != null && fullUrl != null) {
        String urlId = null;
        if (fullUrl.startsWith("https://") || fullUrl.startsWith("http://")) {
          urlId = fullUrl.substring(fullUrl.lastIndexOf('/') + 1);
        } else if (fullUrl.startsWith("urn:uuid") || fullUrl.startsWith("urn:oid")) {
          urlId = fullUrl.substring(fullUrl.lastIndexOf(':') + 1);
        }
        rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, entry.line(), entry.col(), stack.addToLiteralPath("entry[" + i + "]"), urlId.equals(id), I18nConstants.BUNDLE_BUNDLE_ENTRY_IDURLMISMATCH, id, fullUrl);
      }
      i++;
    }
  }

  private void visitLinked(Set<EntrySummary> visited, EntrySummary t) {
    if (!visited.contains(t)) {
      visited.add(t);
      for (EntrySummary e : t.getTargets()) {
        visitLinked(visited, e);
      }
    }
  }

  // not used?
  //  private boolean followResourceLinks(Element entry, Map<String, Element> visitedResources, Map<Element, Element> candidateEntries, List<Element> candidateResources, List<ValidationMessage> errors, NodeStack stack) {
  //    return followResourceLinks(entry, visitedResources, candidateEntries, candidateResources, errors, stack, 0);
  //  }
  //
  //  private boolean followResourceLinks(Element entry, Map<String, Element> visitedResources, Map<Element, Element> candidateEntries, List<Element> candidateResources, List<ValidationMessage> errors, NodeStack stack, int depth) {
  //    boolean ok = true;
  //    Element resource = entry.getNamedChild(RESOURCE, false);
  //    if (visitedResources.containsValue(resource))
  //      return ok;
  //
  //    visitedResources.put(entry.getNamedChildValue(FULL_URL), resource);
  //
  //    String type = null;
  //    Set<String> references = findReferences(resource);
  //    for (String reference : references) {
  //      // We don't want errors when just retrieving the element as they will be caught (with better path info) in subsequent processing
  //      BooleanHolder bh = new BooleanHolder();
  //      IndexedElement r = getFromBundle(stack.getElement(), reference, entry.getChildValue(FULL_URL), new ArrayList<ValidationMessage>(), stack.addToLiteralPath("entry[" + candidateResources.indexOf(resource) + "]"), type, "transaction".equals(stack.getElement().getChildValue(TYPE)), bh);
  //      ok = ok && bh.ok();
  //      if (r != null && !visitedResources.containsValue(r.getMatch())) {
  //        followResourceLinks(candidateEntries.get(r.getMatch()), visitedResources, candidateEntries, candidateResources, errors, stack, depth + 1);
  //      }
  //    }
  //    return ok;
  //  }


  private List<StringWithSource> findReferences(Element start) {
    List<StringWithSource> references = new ArrayList<StringWithSource>();
    findReferences(start, references);
    return references;
  }

  private void findReferences(Element start, List<StringWithSource> references) {
    for (Element child : start.getChildList()) {
      if (child.getType().equals("Reference")) {
        String ref = child.getChildValue("reference");
        if (ref != null && !ref.startsWith("#") && !hasReference(ref, references))
          references.add(new StringWithSource(ref, child, false, false));
      }
      if (Utilities.existsInList(child.getType(), "url", "uri"/*, "canonical"*/) &&
          !Utilities.existsInList(child.getName(), "system") &&
          !Utilities.existsInList(child.getProperty().getDefinition().getPath(), "Bundle.entry.fullUrl", "Coding.system",  "Identifier.system", "Meta.profile", "Extension.url", "Quantity.system",
              "MessageHeader.source.endpoint", "MessageHeader.destination.endpoint", "Endpoint.address")) {
        String ref = child.primitiveValue();
        if (ref != null && !ref.startsWith("#") && !hasReference(ref, references))
          references.add(new StringWithSource(ref, child, true, isNLLink(start)));
      }
      // don't walk into a sub-bundle 
      if (!"Bundle".equals(child.fhirType())) {
        findReferences(child, references);
      }
    }
  }


  private boolean isNLLink(Element parent) {
    return parent != null && "extension".equals(parent.getName()) && "http://hl7.org/fhir/StructureDefinition/narrativeLink".equals(parent.getNamedChildValue("url", false));
  }

  private boolean hasReference(String ref, List<StringWithSource> references) {
    for (StringWithSource t : references) {
      if (ref.equals(t.getReference())) {
        return true;
      }
    }
    return false;
  }

  // hack for pre-UTG v2/v3
  private boolean isV3orV2Url(String url) {
    return url.startsWith("http://hl7.org/fhir/v3/") || url.startsWith("http://hl7.org/fhir/v2/");
  }


  public boolean meetsRule(BundleValidationRule bvr, String rtype, int rcount, int count) {
    if (bvr.getRule() == null) {
      throw new Error(context.formatMessage(I18nConstants.BUNDLE_RULE_NONE));
    }
    String rule =  bvr.getRule();
    String t = rule.contains(":") ? rule.substring(0, rule.indexOf(":")) : Utilities.isInteger(rule) ? null : rule; 
    String index = rule.contains(":") ? rule.substring(rule.indexOf(":")+1) : Utilities.isInteger(rule) ? rule : null;
    if (Utilities.noString(t) && Utilities.noString(index)) {
      throw new Error(context.formatMessage(I18nConstants.BUNDLE_RULE_NONE));
    }
    if (!Utilities.noString(t)) {
      if (!context.getResourceNames().contains(t)) {
        throw new Error(context.formatMessage(I18nConstants.BUNDLE_RULE_UNKNOWN, t));
      }
    }
    if (!Utilities.noString(index)) {
      if (!Utilities.isInteger(index)) {
        throw new Error(context.formatMessage(I18nConstants.BUNDLE_RULE_INVALID_INDEX, index));
      }
    }
    if (t == null) {
      return Integer.toString(count).equals(index);
    } else if (index == null) {
      return t.equals(rtype);
    } else {
      return t.equals(rtype) && Integer.toString(rcount).equals(index);
    }
  }

  private JsonObject parseJsonOrError(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, byte[] source, String msgId) {

    JsonObject object = null;
    try { 
      object = JsonParser.parseObject(source);
    } catch (Exception e) {
      rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, msgId, e.getMessage());              
    }
    return object;
  }
  
  private Document parseXmlOrError(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, byte[] source, String msgId) {
    Document dom = null;
    try { 
      dom = XMLUtil.parseToDom(source, true); // namespace aware: the comparison uses getLocalName()
    } catch (Exception e) {
      rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, msgId, e.getMessage());              
    }
    return dom;
  }

  /**
   * The Bundle entries whose resources are the given signing Provenances
   */
  private List<Element> signingEntries(Element bundle, List<Element> signatureProvenances) {
    List<Element> res = new ArrayList<>();
    for (Element entry : bundle.getChildrenByName("entry")) {
      Element resource = entry.getNamedChild("resource", false);
      if (resource != null) {
        for (Element p : signatureProvenances) {
          if (p == resource) {
            res.add(entry);
          }
        }
      }
    }
    return res;
  }

  /**
   * @param provenance the signing Provenance the signature is in (null for the R5 Bundle.signature): its targets say what was signed
   * @param signatureProvenances what the signed form of the Bundle leaves out: the entries holding signing Provenances, and any patient notes sections (null for the R5 Bundle.signature)
   */
  private boolean validateSignature(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, Element provenance, List<Element> signatureProvenances, Element signature, NodeStack stack) throws FHIRException {
    boolean ok = true;
    String sigFormat = signatureFormat(signature);
    if (Utilities.noString(sigFormat)) {
      hint(frame, errors, "2025-06-13", IssueType.NOTSUPPORTED, stack, !signature.hasChild("data"), 
          I18nConstants.BUNDLE_SIGNATURE_NO_SIG_FORMAT); 
      
      // but maybe we can validate it anyway?
      if (signature.hasChild("data")) {
        try {
          byte[] data = Base64.decodeBase64(signature.getNamedChildValue("data"));
          String d = new String(data);
          if (Utilities.charCount(d,'.') == 2) {
            String[] dParts = d.split("\\.");
            data = Base64.decodeBase64(dParts[0]);
            d = new String(data);
          }
          JsonObject j = JsonParser.parseObject(d);
          if (j.has(DigitalSignatureSupport.JWT_HEADER_ALG)) {
            sigFormat = "application/jose";
          }
          hint(frame, errors, "2025-06-13", IssueType.NOTSUPPORTED, stack, !signature.hasChild("data"), 
              I18nConstants.BUNDLE_SIGNATURE_SIG_FORMAT_JOSE); 
        } catch (Exception e) {
          // nothing
        }
      }
    } 

    if (sigFormat != null) {
      if (sigFormat.startsWith("image/") || Utilities.startsWithInList(sigFormat, "application/pdf")) {
        // we ignore this - probably not a digital signature
      } else if ("application/pkcs7-signature".equals(sigFormat)) {
        String data = signature.getNamedChildValue("data");
        if (data == null) {
          hint(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_NOT_CHECKED_DATA, sigFormat);              
        } else {
          String d = null;
          if (!org.hl7.fhir.utilities.Base64.isBase64(data)) {
            warning(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_NOT_CHECKED_DATA_B64);
          } else {
            d = new String(Base64.decodeBase64(data));
          }
          if (d != null) {
            hint(frame, errors, null, IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_WORK_IN_PROGRESS);                
            ok = validateSignatureDigSig(frame, errors, bundle, stack, provenance, signature, signatureProvenances, d) && ok;
          }
        }
      } else if ("application/jose".equals(sigFormat)) {
        String data = signature.getNamedChildValue("data");
        if (data == null) {
          hint(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_NOT_CHECKED_DATA, sigFormat);              
        } else {
          String d = null;
          if (!org.hl7.fhir.utilities.Base64.isBase64(data)) {
            String[] dataParts = data.split("\\.", -1);
            if (dataParts.length == 3) {
              d = data;
              ok = rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_CHECKED_DATA_B64) && ok;
            } else {
              ok = rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_NOT_CHECKED_DATA_B64) && ok;
            }
          } else {
            d = new String(Base64.decodeBase64(data));
          }
          if (d != null) {
            hint(frame, errors, null, IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_WORK_IN_PROGRESS);                
            ok = validateSignatureJose(frame, errors, bundle, stack, provenance, signature, signatureProvenances, d, null) && ok;
          }
        }
      } else if (SIG_FORMAT_JADES.equals(sigFormat)) {
        // Josh Mandel's JAdES proposal (for discussion): a JWS in JSON serialization (flattened), detached
        String data = signature.getNamedChildValue("data");
        if (data == null) {
          hint(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_NOT_CHECKED_DATA, sigFormat);
        } else if (!org.hl7.fhir.utilities.Base64.isBase64(data)) {
          ok = rule(frame, errors, "2026-12-10", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_NOT_CHECKED_DATA_B64) && ok;
        } else {
          JsonObject jws = parseJsonOrError(frame, errors, stack, Base64.decodeBase64(data), I18nConstants.BUNDLE_SIGNATURE_JADES_INVALID);
          if (jws == null) {
            ok = false;
          } else if (jws.has("signatures")) {
            ok = rule(frame, errors, "2026-12-10", IssueType.NOTSUPPORTED, stack, false, I18nConstants.BUNDLE_SIGNATURE_JADES_GENERAL) && ok;
          } else if (!jws.hasString("protected") || !jws.hasString("signature")) {
            ok = rule(frame, errors, "2026-12-10", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_JADES_INCOMPLETE) && ok;
          } else {
            hint(frame, errors, null, IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_WORK_IN_PROGRESS);
            String compact = jws.asString("protected") + "." + (jws.hasString("payload") ? jws.asString("payload") : "") + "." + jws.asString("signature");
            JsonObject unprotected = jws.has("header") && jws.get("header").isJsonObject() ? jws.getJsonObject("header") : new JsonObject();
            ok = validateSignatureJose(frame, errors, bundle, stack, provenance, signature, digitallySigning(signatureProvenances), compact, unprotected) && ok;
          }
        }
      } else {
        hint(frame, errors, "2025-06-13", IssueType.NOTSUPPORTED, stack, false, I18nConstants.BUNDLE_SIGNATURE_NOT_CHECKED_KIND, sigFormat);      
      }
    }
    return ok;
  }

  /**
   * When there's no Signature.who, the signer is the signing Provenance's agent.who (R6): the identifier of
   * the agent that the certificate names, if there is one, else of the first agent that has one
   */
  private String provenanceAgentWho(Element provenance, Set<String> cnlist) {
    if (provenance == null) {
      return null;
    }
    String first = null;
    for (Element agent : provenance.getChildren("agent")) {
      Element w = agent.getNamedChild("who");
      Element id = w == null ? null : w.getNamedChild("identifier");
      String v = id == null ? null : id.getNamedChildValue("value");
      if (v != null) {
        if (cnlist.contains(v)) {
          return v;
        }
        if (first == null) {
          first = v;
        }
      }
    }
    return first;
  }

  /**
   * What the JAdES proposal leaves out of the Bundle it signs: only the entries holding Provenances that carry a digital
   * signature (a Provenance targeting '#/' without one is part of the Bundle). Anything else in the list (patient notes
   * sections) stays
   */
  private List<Element> digitallySigning(List<Element> excluded) {
    if (excluded == null) {
      return null;
    }
    List<Element> res = new ArrayList<>();
    for (Element e : excluded) {
      Element r = "entry".equals(e.getName()) ? e.getNamedChild("resource", false) : null;
      if (r == null || !"Provenance".equals(r.fhirType()) || !digitalSignatures(r).isEmpty()) {
        res.add(e);
      }
    }
    return res;
  }

  /**
   * @param jades for a JWS in JSON serialization (the JAdES proposal), its unprotected header (empty if none); null for
   *     the compact serialization
   */
  private boolean validateSignatureJose(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, NodeStack stack, Element provenance, Element signature, List<Element> excludedElements, String d, JsonObject jades) {
    boolean ok = true;
    // why the unsigned properties (etsiU: counter-signatures) are not checked, if they are not: said before returning
    String unsignedNotChecked = I18nConstants.BUNDLE_SIGNATURE_ETSIU_REASON_INVALID;
    // -1: keep trailing empty parts (hdr.. is three parts, the last two empty), so that what's checked is what's there
    String[] parts = d.split("\\.", -1);
    if (parts.length != 3) {
      noteUnsignedPropertiesNotChecked(frame, errors, stack, jades, I18nConstants.BUNDLE_SIGNATURE_ETSIU_REASON_INVALID);
      return rule(frame, errors, "2026-12-07", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_JWS_PARTS, parts.length);
    }
    JsonObject header = parseJsonOrError(frame, errors, stack, Base64.decodeBase64(parts[0]), I18nConstants.BUNDLE_SIGNATURE_HEADER_PARSE);
    String canon = null;
    String kid = null;
    boolean xml = false;
    boolean jsonXml = false;
    if (header == null) {
      ok = false;
    } else {
      // a critical header parameter the validator doesn't process means the signature can't be checked (RFC 7515 4.1.11):
      // say so, rather than reporting that the signature didn't verify. b64 (RFC 7797) is processed, as Nimbus does
      if (header.has("crit")) {
        for (String c : critParams(header)) {
          if (!isProcessedCritParam(frame, c)) {
            ok = false;
            rule(frame, errors, "2026-12-07", IssueType.NOTSUPPORTED, stack, false, I18nConstants.BUNDLE_SIGNATURE_CRIT_UNKNOWN, c);
          }
        }
        if (!ok) {
          noteUnsignedPropertiesNotChecked(frame, errors, stack, jades, unsignedNotChecked);
          return false;
        }
      }
      if ("EdDSA".equals(header.asString(DigitalSignatureSupport.JWT_HEADER_ALG))) {
        // RFC 9864: the polymorphic EdDSA is deprecated for the fully-specified Ed25519 (or Ed448)
        hint(frame, errors, "2026-12-06", IssueType.BUSINESSRULE, stack, false, I18nConstants.BUNDLE_SIGNATURE_ALG_EDDSA);
      }
      // we have several concerns here. The first is that we want to find 3 things in the signature:
      // * the time of the signature
      // * the certificate it was signed with 
      // * the canonicalization
      // 
      // we can alternatively get these from 
      // * Signature.when (and have to cross compare it)
      // * the kid in the signature, and then we look up the certificate 
      // * from the Signature.targetFormat (and have to cross compare it 
      
      // 1. Signature time
      String sigT = header.asString(DigitalSignatureSupport.JWT_HEADER_SIGT); // JAdes signature time
      if (sigT != null && Utilities.isInteger(sigT)) {
        warning(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_HEADER_SIG_TIME_WRONG_FORMAT, sigT); 
        sigT = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochSecond(Long.valueOf(sigT)));
      }
      if (sigT == null && header.has(DigitalSignatureSupport.JWT_HEADER_IAT)) {
        String iat = header.asString(DigitalSignatureSupport.JWT_HEADER_IAT);
        if (Utilities.isInteger(iat)) {
          sigT = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochSecond(Long.valueOf(iat)));
        } else {
          // iat is seconds since the epoch; if it is not, say so rather than throwing out of the validator
          ok = rule(frame, errors, "2026-09-02", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_TIME_INVALID, iat) && ok;
        }
      }
      if (sigT == null) {
        warning(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_HEADER_NO_SIG_TIME); 
      } else if (jades != null && header.has(DigitalSignatureSupport.JWT_HEADER_SIGT)) {
        hint(frame, errors, "2026-12-10", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_JADES_SIGT);
      }
      Instant sigTime = null;
      if (sigT != null) {
        sigTime = parseSignatureInstant(frame, errors, stack, sigT, I18nConstants.BUNDLE_SIGNATURE_SIG_TIME_INVALID);
        ok = sigTime != null && ok;
      }
      ok = checkSignatureTimes(frame, errors, stack, signature, provenance, sigT, sigTime, I18nConstants.BUNDLE_SIGNATURE_HEADER_WHEN_MISMATCH) && ok;

      // 2. canonicalisation
      Element tgtFmt = signature.getNamedChild("targetFormat");
      String tcanon = null;
      canon = header.asString("canon");
      if (jades != null && canon == null) {
        ok = rule(frame, errors, "2026-12-10", IssueType.REQUIRED, stack, false, I18nConstants.BUNDLE_SIGNATURE_JADES_NO_CANON) && ok;
      }
      if (tgtFmt != null) {
        try {
          MimeType mt = new MimeType(tgtFmt.primitiveValue());       
          xml = mt.getBase().contains("xml");
          tcanon = mt.getParams().get("canonicalization");
        } catch (Exception e) {
           ok = rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_CANON_ERROR, tgtFmt.primitiveValue(), e.getMessage()) && ok;
        }
      }
      String defCanon = "http://hl7.org/fhir/canonicalization/"+(xml ? "xml"  : "json");
      if (canon == null) {
        if (tcanon == null) {
          canon = defCanon+("document".equals(bundle.getNamedChildValue("type")) ? "#document" : "");
          hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_CANON_DEFAULT, canon);       
        } else {
          canon = tcanon;
        }
      } else { 
        if (tcanon != null) {
          if (jades != null) {
            // the JAdES proposal: canon is signed, and targetFormat isn't, so a difference means the signature is rejected
            ok = rule(frame, errors, "2026-12-10", IssueType.INVALID, stack, canon.equals(tcanon), I18nConstants.BUNDLE_SIGNATURE_CANON_DIFF, canon, tcanon) && ok;
          } else {
            warning(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, canon.equals(tcanon), I18nConstants.BUNDLE_SIGNATURE_CANON_DIFF, canon, tcanon);
          }
        }
        xml = !canon.contains("json");
      }
      
      // 3. purpose
      String purpose = getPurpose(header);
      String purposeDesc = getPurposeDesc(header);
      boolean purposeOk = false;
      List<Element> types = signature.getChildren("type");
      for (Element type : types) {
        String p = null;
        String system = type.getNamedChildValue("system");
        String code = type.getNamedChildValue("code");
        if (code == null) {
          continue; // a type with no code (or a code with no value) can't state the purpose
        }
        if (OIDUtilities.isValidOID(code)) {
          p = "urn:oid:"+code;
        } else {
          p = system+"#"+code;
        }
        if (purpose == null) {
          purpose = p;
          ValidationResult vr = context.validateCode(frame.getTxOptions(), system, null, code, null);
          if (vr.isOk()) {
            purposeDesc = vr.getDisplay();
          }
          break;
        } else if (purpose.equals(p)) {
          purposeOk = true;
          if (purposeDesc == null) {
            ValidationResult vr = context.validateCode(frame.getTxOptions(), system, null, code, null);
            if (vr.isOk()) {
              purposeDesc = vr.getDisplay();
            }
          }
          break;
        }
      }

      // 4. certificate 
      // first, we try to extract the certificate from the signature 
      SigningKey key = resolveKey(frame, header);
      X509Certificate cert = key.cert;
      JWK jwk = key.jwk;
      if (header.has(DigitalSignatureSupport.JWT_HEADER_X5C)) {
        if (key.error != null) {
          ok = false;
          rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_HEADER_X509_ERROR, key.error);
        }
      } else if (header.has("kid")) {
        kid = header.asString("kid");
        if (key.error != null) {
          warning(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_HEADER_CERT_NOT_FOUND_ERROR, kid, key.error);
        } else if (jwk == null) {
          warning(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_HEADER_CERT_NOT_FOUND, kid);
        }
      } else {
        warning(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_HEADER_NO_KID_OR_CERT); 
      }

      // who...
      checkSigner(frame, errors, stack, signature, provenance, cert);
      
      // payload:
      if (!Utilities.noString(parts[1])) {
        warning(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_PRESENT);
      }
      
      if (jwk != null && canon != null) {
        unsignedNotChecked = I18nConstants.BUNDLE_SIGNATURE_ETSIU_REASON_ERROR; // unless the checks get that far
        // try and verify
      
        byte[] toVerify = null;
        try {
          toVerify = makeSignablePayload(bundle, provenance, canon, excludedElements, xml, jsonXml);
        } catch (Exception e) {
          if (frame.getSettings().isDebug()) {
            e.printStackTrace();
          }
          noteUnsignedPropertiesNotChecked(frame, errors, stack, jades, I18nConstants.BUNDLE_SIGNATURE_ETSIU_REASON_PAYLOAD);
          return rule(frame, errors, "2026-12-06", IssueType.EXCEPTION, stack, false, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_ERROR, exceptionText(e)) && ok;
        }

        // finally, we get to verifying the signature

        try {
          org.apache.commons.net.util.Base64.decodeBase64(parts[2]);
        } catch (Exception e) {
          ok = false;
          rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_INVALID, e.getMessage());                            
        }            
        try {
          String reconstituted = parts[0]+"."+Base64URL.encode(toVerify)+"."+parts[2];
          boolean verified = verifyJWT(frame, reconstituted, jwk);
          if (!verified) {
            ok = false;
            if (kid != null) {
              rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_FAIL_KID, kid);
            } else if (jwk.getKeyID() != null) {
              rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_FAIL_CERT_ID, jwk.getKeyID());                
            } else {
              rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_FAIL_CERT);                
            }
            if (!Utilities.noString(parts[1])) {
              byte[] signed = null;
              try {
                signed = org.apache.commons.net.util.Base64.decodeBase64(parts[1]);
              } catch (Exception e) {
                ok = false;
                rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_INVALID, e.getMessage());                            
              }
              if (signed != null) {
                if (!Arrays.equals(toVerify, signed)) {
                  rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_MISMATCH, toVerify.length, signed.length);
                  String diff;
                  try { 
                    JsonObject signedJ = parseJsonOrError(frame, errors, stack, signed, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_INVALID_JSON);
                    JsonObject toSignJ = parseJsonOrError(frame, errors, stack, toVerify, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_INVALID_JSON);
                    diff = new CompareUtilities().compareObjects("payload", "$", toSignJ, signedJ);
                    if (diff == null) {
                      hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_JSON_MATCHES);                
                    } else {
                      hint(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_JSON_NO_MATCH, diff);                                
                    }
                  } catch (Exception e) {
                    ok = false;
                    rule(frame, errors, "2025-06-13", IssueType.EXCEPTION, stack, false, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_INVALID_JSON, e.getMessage());                
                  }
                } else {
                  String b64 = Base64URL.encode(toVerify).toString();
                  ok = rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, parts[1].equals(b64), I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_BASE64_DIFF) && ok;
                }
              } 
            }
          } else {
            hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_OK);
            noteCertificateNotValidated(frame, errors, stack, cert);
          }
          if (jades != null && jades.has("etsiU")) {
            unsignedNotChecked = null; // they are checked
            ok = checkUnsignedProperties(frame, errors, stack, jades, parts[2]) && ok;
          }
          if (cert != null) {
            if (verified) {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_BY_VERIFIED, CommaSeparatedStringBuilder.join(",", Utilities.sorted(DigitalSignatureSupport.getNamesFromCertificate(cert, false))));              
            } else {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_BY, CommaSeparatedStringBuilder.join(",", Utilities.sorted(DigitalSignatureSupport.getNamesFromCertificate(cert, false))));
            }
          }
          if (sigT != null) {
            if (verified) {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_AT_VERIFIED, sigT);              
            } else {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_AT, sigT);
            }
          }
          if (purpose != null) {
            if (verified && purposeOk) {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_FOR_VERIFIED, purpose, purposeDesc);              
            } else {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_FOR, purpose, purposeDesc);
            }
          }
          if (cert != null) {
            hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_CERT_DETAILS, cert.getSubjectX500Principal().getName(), cert.getIssuerX500Principal().getName(), cert.getSerialNumber().toString(16).toUpperCase());
            hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_CERT_SOURCE, certificateToPEMSingleLine(cert));
          }

        } catch (Exception e) {
          ok = false;
          rule(frame, errors, "2025-06-13", IssueType.EXCEPTION, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_ERROR, e.getMessage());                            
        }            
      } else {
        unsignedNotChecked = jwk == null ? I18nConstants.BUNDLE_SIGNATURE_ETSIU_REASON_NO_KEY : I18nConstants.BUNDLE_SIGNATURE_ETSIU_REASON_NO_CANON;
      }
    }
    noteUnsignedPropertiesNotChecked(frame, errors, stack, jades, unsignedNotChecked);
    return ok;
  }
  /**
   * How far the time in the signature and Signature.when may differ and still be taken to
   * describe the same signing event. They are written by different code at (nearly) the same
   * moment, so they are compared as instants with a small allowance rather than as strings -
   * both are instants, and the same instant has many valid lexical forms (see #2385).
   */
  private static final long SIGNATURE_TIME_TOLERANCE_SECONDS = 2;

  static boolean agreeWithin(Instant a, Instant b, long toleranceSeconds) {
    return Duration.between(a, b).abs().compareTo(Duration.ofSeconds(toleranceSeconds)) <= 0;
  }

  /**
   * Parse one of the signature's times. Neither the time in the signature nor Signature.when is
   * known to be well formed - that is what is being validated - so a value that cannot be parsed
   * is reported as a validation message naming the offending value, rather than thrown. Returns
   * null when the value is not a valid instant.
   */
  private Instant parseSignatureInstant(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, String value, String msgId) {
    try {
      return OffsetDateTime.parse(value).toInstant();
    } catch (DateTimeParseException e) {
      rule(frame, errors, "2026-09-02", IssueType.INVALID, stack, false, msgId, value);
      return null;
    }
  }

  /** what checkSigner found: who the signature says signed (null if it doesn't say), and whether the certificate names them */
  private static class SignerCheck {
    private final String idv;
    private final boolean whoMatches;

    private SignerCheck(String idv, boolean whoMatches) {
      this.idv = idv;
      this.whoMatches = whoMatches;
    }
  }

  /**
   * Who signed: Signature.who (or, in a Provenance with no Signature.who, the agent the certificate names), against the
   * names in the signing certificate. The same for every kind of signature
   */
  private SignerCheck checkSigner(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, Element signature, Element provenance, X509Certificate cert) {
    Element who = signature.getNamedChild("who");
    boolean whoMatches = false;
    String idv = null;
    if (cert != null && cert.getSubjectX500Principal() != null && cert.getSubjectX500Principal().getName() != null) {
      Element id = who == null ? null : who.getNamedChild("identifier");
      idv = id == null ? null : id.getNamedChildValue("value");
      Set<String> cnlist = DigitalSignatureSupport.getNamesFromCertificate(cert, frame.getSettings().isDebug());
      if (idv == null && who == null) {
        idv = provenanceAgentWho(provenance, cnlist);
      }
      if (idv != null) {
        whoMatches = cnlist.contains(idv);
        hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, whoMatches, I18nConstants.BUNDLE_SIGNATURE_WHO_MISMATCH, idv, CommaSeparatedStringBuilder.joinWrapped(",", "'", "'", cnlist));
      } else {
        hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_WHO_RECOMMENDED, cert.getSubjectX500Principal().getName());
      }
    } else if (who == null) {
      hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_WHO_NO_INFO);
    } else {
      hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_WHO_NOT_IN_CERT);
    }
    return new SignerCheck(idv, whoMatches);
  }

  /**
   * The time in the signature (sigT, and sigTime, parsed: null if it isn't there or isn't valid, which has been
   * reported) against Signature.when, if there is one, and against the Provenance's occurredDateTime. Signature.when
   * is required outside a Provenance; a signature in a Provenance needn't repeat the Provenance's time (R6 says it
   * shouldn't). The same for every kind of signature
   */
  private boolean checkSignatureTimes(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, Element signature, Element provenance, String sigT, Instant sigTime, String mismatchMsgId) {
    boolean ok = true;
    Element when = signature.getNamedChild("when");
    if (when == null) {
      if (provenance == null) {
        ok = rule(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_NO_WHEN) && ok;
      }
    } else if (sigTime != null && when.primitiveValue() != null) {
      ok = checkTimesAgree(frame, errors, stack, sigTime, sigT, when.primitiveValue(), mismatchMsgId) && ok;
    }
    if (sigTime != null) {
      ok = checkOccurredAgrees(frame, errors, stack, provenance, sigT) && ok;
    }
    return ok;
  }

  /**
   * Cross check the time in the signature against Signature.when. sigTime is the already parsed
   * signature time; sigT is its lexical form, for the message. If Signature.when cannot be
   * parsed, that is reported (naming it, so it is clear which of the two times is at fault) and
   * no comparison is made.
   */
  private boolean checkTimesAgree(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, Instant sigTime, String sigT, String when, String mismatchMsgId) {
    Instant whenTime = parseSignatureInstant(frame, errors, stack, when, I18nConstants.BUNDLE_SIGNATURE_WHEN_INVALID);
    if (whenTime == null) {
      return false;
    }
    return rule(frame, errors, "2025-06-13", IssueType.BUSINESSRULE, stack, agreeWithin(sigTime, whenTime, SIGNATURE_TIME_TOLERANCE_SECONDS), mismatchMsgId, sigT, when);
  }

  /**
   * Cross check the time in the signature against the Provenance's occurredDateTime, which is
   * what the signature's properties are checked against whether or not Signature.when is there
   * (signatures.html). occurredDateTime is a dateTime, so it may be less precise than an instant
   * (a date alone): then it can't be compared, which is a warning. An occurredPeriod, or no
   * occurred[x], isn't compared.
   */
  private boolean checkOccurredAgrees(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, Element provenance, String sigT) {
    Element occurred = provenance == null ? null : provenance.getNamedChild("occurred", false);
    if (occurred == null || !"dateTime".equals(occurred.fhirType())) {
      return true;
    }
    Instant sigTime;
    Instant occurredTime;
    try {
      sigTime = OffsetDateTime.parse(sigT).toInstant();
    } catch (DateTimeParseException e) {
      return true; // already reported
    }
    if (occurred.primitiveValue() == null) {
      return true; // no value (extensions only): nothing to compare
    }
    try {
      occurredTime = OffsetDateTime.parse(occurred.primitiveValue()).toInstant();
    } catch (DateTimeParseException e) {
      warning(frame, errors, "2026-12-09", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_OCCURRED_INVALID, occurred.primitiveValue());
      return true;
    }
    return rule(frame, errors, "2026-12-09", IssueType.BUSINESSRULE, stack, agreeWithin(sigTime, occurredTime, SIGNATURE_TIME_TOLERANCE_SECONDS), I18nConstants.BUNDLE_SIGNATURE_OCCURRED_MISMATCH, sigT, occurred.primitiveValue());
  }

  public String certificateToPEMSingleLine(X509Certificate cert) throws Exception {
    byte[] encoded = cert.getEncoded();
    String base64 = java.util.Base64.getEncoder().encodeToString(encoded);
    return "-----BEGIN CERTIFICATE-----" + base64 + "-----END CERTIFICATE-----";
}
  
  /**
   * The JAdES proposal: a signature's unsigned properties (etsiU), each a base64url JSON object (or the object itself).
   * A cSig is a counter-signature: a JWS in JSON serialization, detached, whose payload is the signature value it is in,
   * made by its own signer. Others (time-stamps, validation data) are not checked
   */
  private boolean checkUnsignedProperties(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, JsonObject unprotected, String signatureValue) {
    boolean ok = true;
    if (!unprotected.get("etsiU").isJsonArray()) {
      return rule(frame, errors, "2026-12-10", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_ETSIU_NOT_ARRAY);
    }
    for (JsonElement item : unprotected.getJsonArray("etsiU")) {
      JsonObject el = null;
      try {
        if (item.isJsonString()) {
          el = JsonParser.parseObject(Base64.decodeBase64(item.asString()));
        } else if (item.isJsonObject()) {
          el = item.asJsonObject();
        }
      } catch (Exception e) {
        el = null;
      }
      if (el == null) {
        ok = rule(frame, errors, "2026-12-10", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_ETSIU_ITEM_INVALID) && ok;
        continue;
      }
      for (String name : el.getNames()) {
        if ("cSig".equals(name) && el.get(name).isJsonObject()) {
          ok = checkCounterSignature(frame, errors, stack, el.getJsonObject(name), signatureValue) && ok;
        } else {
          hint(frame, errors, "2026-12-10", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_ETSIU_NOT_CHECKED, name);
        }
      }
    }
    return ok;
  }

  private boolean checkCounterSignature(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, JsonObject cs, String signatureValue) {
    if (!cs.hasString("protected") || !cs.hasString("signature")) {
      return rule(frame, errors, "2026-12-10", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_CSIG_INCOMPLETE);
    }
    JsonObject header;
    try {
      header = JsonParser.parseObject(Base64.decodeBase64(cs.asString("protected")));
    } catch (Exception e) {
      return rule(frame, errors, "2026-12-10", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_CSIG_INVALID, exceptionText(e));
    }
    String purpose = getPurposeDesc(header) != null ? getPurposeDesc(header) : getPurpose(header);
    String kid = header.asString("kid");
    SigningKey key = resolveKey(frame, header);
    if (key.error != null) {
      return rule(frame, errors, "2026-12-10", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_CSIG_INVALID, key.error);
    }
    JWK jwk = key.jwk;
    X509Certificate cert = key.cert;
    // the signer as the certificate in the header names them; otherwise as the header does
    String signer = header.has(DigitalSignatureSupport.JWT_HEADER_X5C) && cert != null ? cert.getSubjectX500Principal().getName() : kid;
    if (jwk == null) {
      warning(frame, errors, "2026-12-10", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_CSIG_NO_KEY, kid == null ? "?" : kid);
      return true;
    }
    try {
      // what is counter-signed: the signature value it is in (base64url, as it is in the JWS)
      boolean verified = verifyJWT(frame, cs.asString("protected") + "." + signatureValue + "." + cs.asString("signature"), jwk);
      if (verified) {
        hint(frame, errors, "2026-12-10", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_CSIG_OK, purpose == null ? "" : purpose, signer == null ? "" : signer);
        noteCertificateNotValidated(frame, errors, stack, cert);
        return true;
      }
      return rule(frame, errors, "2026-12-10", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_CSIG_FAIL, purpose == null ? "" : purpose, signer == null ? "" : signer);
    } catch (Exception e) {
      return rule(frame, errors, "2026-12-10", IssueType.EXCEPTION, stack, false, I18nConstants.BUNDLE_SIGNATURE_CSIG_INVALID, exceptionText(e));
    }
  }

  /**
   * Said when a signature verifies with a key that came from a certificate. Verifying shows that the holder of the
   * certificate's key signed the content, and nothing more: the validator doesn't build the certificate's chain to a
   * trusted issuer, and doesn't check its validity period or whether it has been revoked - the certificate may be one
   * the signer made. So what the certificate says (who the signer is) is a claim that hasn't been validated
   */
  private void noteCertificateNotValidated(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, X509Certificate cert) {
    if (cert != null) {
      hint(frame, errors, "2026-12-16", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_CERT_NOT_VALIDATED);
    }
  }

  /**
   * Said when a signature has unsigned properties (etsiU: counter-signatures, time-stamps) that aren't looked at,
   * because the checks on the signature stopped before they were reached. reasonId is the message that says why
   * (null if they were checked: nothing is said)
   */
  private void noteUnsignedPropertiesNotChecked(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, JsonObject jades, String reasonId) {
    if (reasonId != null && jades != null && jades.has("etsiU")) {
      hint(frame, errors, "2026-12-16", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_ETSIU_NOT_VERIFIED, context.formatMessage(reasonId));
    }
  }

  private String getPurpose(JsonObject header) {
    JsonObject commId = purposeCommId(header);
    return commId == null ? null : commId.asString(DigitalSignatureSupport.JWT_HEADER_ID);
  }

  private String getPurposeDesc(JsonObject header) {
    JsonObject commId = purposeCommId(header);
    return commId == null ? null : commId.asString(DigitalSignatureSupport.JWT_HEADER_DESC);
  }

  /**
   * the commId of the first signer commitment (srCms) in a signature header, or null: the header comes from the
   * content, so srCms may not be an array, its first item may not be an object, and that may have no commId object
   */
  private JsonObject purposeCommId(JsonObject header) {
    JsonElement srCms = header.get(DigitalSignatureSupport.JWT_HEADER_SRCMS);
    if (srCms == null || !srCms.isJsonArray() || srCms.asJsonArray().size() == 0 || !srCms.asJsonArray().get(0).isJsonObject()) {
      return null;
    }
    JsonElement commId = srCms.asJsonArray().get(0).asJsonObject().get(DigitalSignatureSupport.JWT_HEADER_COMM_ID);
    return commId != null && commId.isJsonObject() ? commId.asJsonObject() : null;
  }

  /**
   * What a signature in a signing Provenance covers: each of the Provenance's targets - "#/" the
   * Bundle (without the entries holding signing Provenances), "#" the Provenance itself without
   * its signatures, anything else the resource of the entry with that fullUrl (a counter-signature:
   * typically another signing Provenance, signatures and all) - in canonical form, and when there
   * is more than one target, as a JSON array of them in target order. (Several targets are only
   * defined for JSON.)
   */
  private byte[] makeSignablePayload(Element bundle, Element provenance, String canon, List<Element> excludedElements, boolean xml, boolean jsonXml) throws IOException, InvalidCanonicalizerException, CanonicalizationException, ParserConfigurationException, SAXException {
    List<String> targets = new ArrayList<>();
    if (provenance != null) {
      for (Element t : provenance.getChildrenByName("target")) {
        String ref = t.getNamedChildValue("reference");
        if (ref == null) {
          throw new FHIRException(context.formatMessage(I18nConstants.BUNDLE_SIGNATURE_TARGET_NO_REFERENCE, targets.size() + 1));
        }
        targets.add(ref);
      }
    }
    if (targets.size() <= 1) {
      return makeSignableBundle(bundle, canon, excludedElements, xml, jsonXml, provenance == null);
    }
    if (xml) {
      throw new FHIRException(context.formatMessage(I18nConstants.BUNDLE_SIGNATURE_MULTIPLE_TARGETS_XML));
    }
    ByteArrayOutputStream ba = new ByteArrayOutputStream();
    ba.write('[');
    boolean first = true;
    for (String ref : targets) {
      if (!first) {
        ba.write(',');
      }
      first = false;
      if ("#/".equals(ref)) {
        ba.write(makeSignableBundle(bundle, canon, excludedElements, false, jsonXml, false));
      } else if ("#".equals(ref)) {
        ba.write(composeCanonicalJson(provenance, digitalSignatures(provenance), jsonXml, isLexical(canon)));
      } else {
        Element target = null;
        int count = 0;
        for (Element entry : bundle.getChildrenByName("entry")) {
          if (ref.equals(entry.getNamedChildValue("fullUrl")) && entry.hasChild("resource")) {
            target = entry.getNamedChild("resource", false);
            count++;
          }
        }
        if (target == null) {
          throw new FHIRException(context.formatMessage(I18nConstants.BUNDLE_SIGNATURE_TARGET_NOT_FOUND, ref));
        }
        if (count > 1) {
          throw new FHIRException(context.formatMessage(I18nConstants.BUNDLE_SIGNATURE_TARGET_AMBIGUOUS, ref, count));
        }
        // (what's left out of the Bundle is left out of the target too: the patient notes sections, when the target is
        // the document's Composition, so that a signature on the Composition and one on the Bundle cover the same of it)
        ba.write(composeCanonicalJson(target, excludedElements, jsonXml, isLexical(canon)));
      }
    }
    ba.write(']');
    return ba.toByteArray();
  }

  /**
   * The signatures '#' leaves out of the Provenance it signs: the digital ones, by their sigFormat.
   * Any other (an image of a handwritten signature, say) is a representation of the signature, and
   * is signed (signatures.html, Signing Bundles)
   */
  private List<Element> digitalSignatures(Element provenance) {
    List<Element> res = new ArrayList<>();
    for (Element sig : provenance.getChildrenByName("signature")) {
      if (isDigitalSignature(sig)) {
        res.add(sig);
      }
    }
    return res;
  }

  /** The JAdES proposal's lexical-preserving JSON canonicalization (for discussion): numbers as they are written */
  public static final String CANON_JSON_LEXICAL = "http://hl7.org/fhir/canonicalization/json-lexical";

  private static boolean isLexical(String canon) {
    return canon != null && canon.startsWith(CANON_JSON_LEXICAL);
  }

  /** A resource in canonical JSON, leaving out the given elements */
  private byte[] composeCanonicalJson(Element resource, List<Element> ignore, boolean jsonXml, boolean lexical) throws IOException {
    ByteArrayOutputStream ba = new ByteArrayOutputStream();
    ParserBase p = Manager.makeParser(context, FhirFormat.JSON);
    p.getElementsToIgnore().clear();
    if (ignore != null) {
      p.getElementsToIgnore().addAll(ignore);
    }
    if (p instanceof org.hl7.fhir.services.elementmodel.JsonParser) {
      ((org.hl7.fhir.services.elementmodel.JsonParser) p).setCanonicalizeXhtml(jsonXml);
      ((org.hl7.fhir.services.elementmodel.JsonParser) p).setLexicalNumbers(lexical);
    }
    p.compose(resource, ba, OutputStyle.CANONICAL, null);
    return ba.toByteArray();
  }

  /**
   * The Bundle as it is signed. bundleSignature: the signature being checked is Bundle.signature
   * (R4/R5), which can't sign itself, so it is left out. A signature in a Provenance ('#/') signs
   * the Bundle.signature of an R4/R5 document along with the rest of it (an image of the author's
   * signature, say): #document leaves out only Bundle.id and Bundle.meta
   */
  private byte[] makeSignableBundle(Element bundle, String canon, List<Element> excludedElements, boolean xml, boolean jsonXml, boolean bundleSignature) throws IOException, InvalidCanonicalizerException, CanonicalizationException, ParserConfigurationException, SAXException {
    byte[] toSign;
    ByteArrayOutputStream ba = new ByteArrayOutputStream();
    // 1. signed with signature data
    ParserBase p = Manager.makeParser(context, xml ? FhirFormat.XML :  FhirFormat.JSON);
    String root = bundle.getPath();
    List<String> filter = new ArrayList<>();
    if (canon.endsWith("#document")) {
      filter.add(root+".id");
      filter.add(root+".meta");
    }
    if (bundleSignature) {
      filter.add(root+".signature");
    }
    p.setCanonicalFilter(filter.toArray(new String[0]));
    if (excludedElements != null) {
      p.getElementsToIgnore().clear();
      p.getElementsToIgnore().addAll(excludedElements);
    }
    if (p instanceof org.hl7.fhir.services.elementmodel.JsonParser) {
      ((org.hl7.fhir.services.elementmodel.JsonParser) p).setCanonicalizeXhtml(jsonXml);
      ((org.hl7.fhir.services.elementmodel.JsonParser) p).setLexicalNumbers(isLexical(canon));
    }
    p.compose(bundle, ba, OutputStyle.CANONICAL, null);
    toSign = ba.toByteArray();
    return xml ? DigitalSignatureSupport.canonicalizeXml(new String(toSign, StandardCharsets.UTF_8), "http://www.w3.org/TR/2001/REC-xml-c14n-20010315") : toSign;
  }

  /** the key a JWS header names (resolveKey): the certificate it came from, if it did, and why it couldn't be had (null if it could, or there was nothing to look for) */
  private static class SigningKey {
    private X509Certificate cert;
    private JWK jwk;
    private String error;
  }

  /**
   * The key to verify a JWS with: from the certificate in the header (x5c), or else found by the header's kid in the
   * certificates and certificate folders the validator was given. No key (jwk null) and no error means nothing was
   * found for the kid, or the header names neither. The same for a signature and a counter-signature
   */
  /** the certificate for a key id, from the certificates and folders in the settings: searched for once in the session */
  private CertificateResult findCertificate(ValidationFrame frame, String kid) throws CertificateException {
    if (kid == null) {
      return null;
    }
    Map<String, Optional<CertificateResult>> known = frame.getSession().getCertificatesByKid();
    Optional<CertificateResult> res = known.get(kid);
    if (res == null) {
      res = Optional.ofNullable(new CertificateScanner().findCertificateByKid(frame.getSettings().getCertificates(), frame.getSettings().getCertificateFolders(), kid));
      Optional<CertificateResult> existing = known.putIfAbsent(kid, res);
      if (existing != null) {
        res = existing;
      }
    }
    return res.orElse(null);
  }

  private SigningKey resolveKey(ValidationFrame frame, JsonObject header) {
    SigningKey res = new SigningKey();
    try {
      if (header.has(DigitalSignatureSupport.JWT_HEADER_X5C)) {
        byte[] der = Base64.decodeBase64(header.getJsonArray(DigitalSignatureSupport.JWT_HEADER_X5C).get(0).asString());
        res.cert = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
        res.jwk = parseX509c(res.cert);
      } else if (header.has("kid")) {
        CertificateResult find = findCertificate(frame, header.asString("kid"));
        if (find != null) {
          res.cert = find.getCertificate();
          res.jwk = find.getJwk() != null ? find.getJwk() : res.cert != null ? parseX509c(res.cert) : null;
        }
      }
    } catch (Exception e) {
      res.error = exceptionText(e);
    }
    return res;
  }

  private JWK parseX509c(X509Certificate certificate) throws CertificateException {
    // Extract the public key
    PublicKey publicKey = certificate.getPublicKey();
    
    // Convert to JWK based on key type
    JWK jwk;
    if (publicKey instanceof RSAPublicKey) {
        jwk = new RSAKey.Builder((RSAPublicKey) publicKey).build();
    } else if (publicKey instanceof ECPublicKey) {
      jwk = new ECKey.Builder(Curve.forECParameterSpec(
          ((ECPublicKey) publicKey).getParams()), (ECPublicKey) publicKey)
          .build();
    } else if (isEd25519(publicKey)) {
      byte[] spki = publicKey.getEncoded();
      jwk = new OctetKeyPair.Builder(Curve.Ed25519, Base64URL.encode(Arrays.copyOfRange(spki, ED25519_SPKI_PREFIX.length, spki.length))).build();
    } else {
        throw new IllegalArgumentException("Unsupported key type: " + publicKey.getAlgorithm());
    }
    return jwk;
  }

  public boolean verifyJWT(ValidationFrame frame, String jwtString, JWK key) throws ParseException, JOSEException {
    // Parse the JWT
    SignedJWT signedJWT = SignedJWT.parse(jwtString);

    // Create verifier based on key type
    JWSVerifier verifier;
    String keyType = key.getKeyType().toString();

    switch (keyType) {
    case "RSA":
      verifier = new RSASSAVerifier(key.toRSAKey().toRSAPublicKey(), frame.getSettings().getJwtHeaderList());
      break;
    case "EC":
      verifier = new ECDSAVerifier(key.toECKey().toECPublicKey(), frame.getSettings().getJwtHeaderList());
      break;
    case "oct":
      verifier = new MACVerifier(key.toOctetSequenceKey());
      break;
    case "OKP":
      return verifyEd25519(frame, jwtString, key.toOctetKeyPair());
    default:
      throw new IllegalArgumentException("Unsupported key type: " + keyType);
    }

    // Verify the signature
    return signedJWT.verify(verifier);
  }

  // the DER prefix of an Ed25519 public key's SubjectPublicKeyInfo (RFC 8410); the 32 bytes of the key follow it
  private static final byte[] ED25519_SPKI_PREFIX = { 0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00 };

  private boolean isEd25519(PublicKey publicKey) {
    byte[] spki = publicKey.getEncoded();
    return spki != null && spki.length == ED25519_SPKI_PREFIX.length + 32
        && Arrays.equals(Arrays.copyOf(spki, ED25519_SPKI_PREFIX.length), ED25519_SPKI_PREFIX);
  }

  /**
   * An Ed25519 JWS signature (alg 'Ed25519', RFC 9864, or the deprecated 'EdDSA'), checked with the
   * JDK's own Ed25519 (Nimbus's needs Google Tink)
   */
  private boolean verifyEd25519(ValidationFrame frame, String jwsString, OctetKeyPair key) throws ParseException, JOSEException {
    if (!Curve.Ed25519.equals(key.getCurve())) {
      throw new IllegalArgumentException("Unsupported OKP curve: " + key.getCurve());
    }
    JWSObject jws = JWSObject.parse(jwsString);
    String alg = jws.getHeader().getAlgorithm().getName();
    if (!"Ed25519".equals(alg) && !"EdDSA".equals(alg)) {
      throw new IllegalArgumentException("The algorithm " + alg + " is not one an Ed25519 key signs with");
    }
    // as Nimbus's verifiers do: a critical header parameter the validator hasn't been told it can defer is a failure (the
    // caller has already reported any)
    if (jws.getHeader().getCriticalParams() != null) {
      for (String c : jws.getHeader().getCriticalParams()) {
        if (!isProcessedCritParam(frame, c)) {
          return false;
        }
      }
    }
    try {
      PublicKey publicKey = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(concat(ED25519_SPKI_PREFIX, key.getDecodedX())));
      Signature verifier = Signature.getInstance("Ed25519");
      verifier.initVerify(publicKey);
      verifier.update(jws.getSigningInput());
      return verifier.verify(jws.getSignature().decode());
    } catch (java.security.SignatureException e) {
      // not a signature this key could have made (not a point on the curve, say): it doesn't verify
      return false;
    } catch (java.security.GeneralSecurityException e) {
      throw new JOSEException(e.getMessage(), e);
    }
  }

  /** b64 (RFC 7797), which the JWS libraries process themselves, and the header parameters the validator is set to defer */
  private boolean isProcessedCritParam(ValidationFrame frame, String c) {
    return "b64".equals(c) || (frame.getSettings().getJwtHeaderList() != null && frame.getSettings().getJwtHeaderList().contains(c));
  }

  private static List<String> critParams(JsonObject header) {
    List<String> res = new ArrayList<>();
    if (header.hasArray("crit")) {
      for (String s : header.getStrings("crit")) {
        res.add(s);
      }
    } else {
      res.add(header.asString("crit")); // not an array: treated as one name, so it isn't silently ignored
    }
    return res;
  }

  private static byte[] concat(byte[] a, byte[] b) {
    byte[] res = Arrays.copyOf(a, a.length + b.length);
    System.arraycopy(b, 0, res, a.length, b.length);
    return res;
  }

  private boolean validateSignatureDigSig(ValidationFrame frame, List<ValidationMessage> errors, Element bundle, NodeStack stack, Element provenance, Element signature, List<Element> signatureProvenances, String d) {
    boolean ok = true;
    Document dom = null;
    try {
      dom = XMLUtil.parseToDom(d, true);
    } catch (Exception e) {
      ok = false;
      rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_INVALID, e.getMessage());   
    }
    
    String canon = null;
    boolean xml = false;
    if (dom == null) {
      ok = false;
    } else {
      DigitalSignatureWrapper dsig = new DigitalSignatureWrapper(dom.getDocumentElement());
      // we have several concerns here. The first is that we want to find 3 things in the signature:
      // * the time of the signature
      // * the certificate it was signed with 
      // * the canonicalization
      // 
      // we can alternatively get these from 
      // * Signature.when (and have to cross compare it)
      // * the kid in the signature, and then we look up the certificate 
      // * from the Signature.targetFormat (and have to cross compare it 
      
      // 1. Signature time
      Instant instant = null;
      Element when = signature.getNamedChild("when");
      String sigT = dsig.getDigSigTime();  
      if (sigT == null) {
        warning(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_NO_SIG_TIME); 
      } else {
        instant = parseSignatureInstant(frame, errors, stack, sigT, I18nConstants.BUNDLE_SIGNATURE_SIG_TIME_INVALID);
        ok = instant != null && ok;
      }
      ok = checkSignatureTimes(frame, errors, stack, signature, provenance, sigT, instant, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_WHEN_MISMATCH) && ok;

      // 2. canonicalisation
      Element tgtFmt = signature.getNamedChild("targetFormat");
      String tcanon = null;
      canon = dsig.getDigSigCanonicalization();
      if (tgtFmt != null) {
        try {
          MimeType mt = new MimeType(tgtFmt.primitiveValue());       
          xml = mt.getBase().contains("xml");
          tcanon = mt.getParams().get("canonicalization");
        } catch (Exception e) {
           ok = rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_CANON_ERROR, tgtFmt.primitiveValue(), e.getMessage()) && ok;
        }
      }
      String defCanon = "http://hl7.org/fhir/canonicalization/"+(xml ? "xml"  : "json");
      if (canon == null) {
        if (tcanon == null) {
          canon = defCanon+("document".equals(bundle.getNamedChildValue("type")) ? "#document" : "");
          hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_CANON_DEFAULT, canon);       
        } else {
          canon = tcanon;
        }
      } else { 
        if (tcanon != null) {
          warning(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, canon.equals(tcanon), I18nConstants.BUNDLE_SIGNATURE_CANON_DIFF, canon, tcanon);
        }
        xml = !canon.contains("json");
      }

      // 3. purpose
      String purpose = dsig.getPurpose();
      String purposeDesc = dsig.getPurposeDesc();
      boolean purposeOk = false;
      List<Element> types = signature.getChildren("type");
      for (Element type : types) {
        String p = null;
        String system = type.getNamedChildValue("system");
        String code = type.getNamedChildValue("code");
        if (code == null) {
          continue; // a type with no code (or a code with no value) can't state the purpose
        }
        if (OIDUtilities.isValidOID(code)) {
          p = "urn:oid:"+code;
        } else {
          p = system+"#"+code;
        }
        if (purpose == null) {
          purpose = p;
          ValidationResult vr = context.validateCode(frame.getTxOptions(), system, null, code, null);
          if (vr.isOk()) {
            purposeDesc = vr.getDisplay();
          }
          break;
        } else if (purpose.equals(p)) {
          purposeOk = true;
          if (purposeDesc == null) {
            ValidationResult vr = context.validateCode(frame.getTxOptions(), system, null, code, null);
            if (vr.isOk()) {
              purposeDesc = vr.getDisplay();
            }
          }
          break;
        }
      }
      
      // 4. certificate 
      // first, we try to extract the certificate from the signature 
      X509Certificate cert = null;
      JWK jwk = null;
      org.w3c.dom.Element x5c = dsig.getDigSigX509();
      if (x5c != null) {
        try {
          String c = x5c.getTextContent();
          byte[] b = Base64.decodeBase64(c);// der format
          CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");
          cert = (X509Certificate) certificateFactory.generateCertificate(new ByteArrayInputStream(b));
          jwk = parseX509c(cert);
        } catch (Exception e) {
          ok = false;
          rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_X509_ERROR, e.getMessage());          
        }
      } else {
        warning(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_NO_CERT); 
      }

      // who...
      SignerCheck signer = checkSigner(frame, errors, stack, signature, provenance, cert);
      String idv = signer.idv;
      boolean whoMatches = signer.whoMatches;
      
      // now, check the digital signature references 
      List<org.w3c.dom.Element> references = dsig.getDigSigReferences();
      if (references.isEmpty()) {
        ok = rule(frame, errors, "2025-06-13", IssueType.NOTSUPPORTED, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_NO_REFERENCES) && ok;                  
      } else if (references.size() > 2) {
        ok = rule(frame, errors, "2025-06-13", IssueType.NOTSUPPORTED, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_REFERENCES_TOO_MANY, references.size()) && ok;                  
      } else if (references.size() == 2) {
        ok = rule(frame, errors, "2025-06-13", IssueType.NOTSUPPORTED, stack, "#".equals(references.get(0).getAttribute("URI")), I18nConstants.BUNDLE_SIGNATURE_DIGSIG_REFERENCE_NOT_UNDERSTOOD, references.get(0).getAttribute("URI")) && ok;        
        dsig.setContentReference(references.get(0));
        ok = rule(frame, errors, "2025-06-13", IssueType.NOTSUPPORTED, stack, "http://uri.etsi.org/01903#SignedProperties".equals(references.get(1).getAttribute("Type")), I18nConstants.BUNDLE_SIGNATURE_DIGSIG_REFERENCE_TYPE_NOT_UNDERSTOOD, references.get(1).getAttribute("Type")) && ok;
        dsig.setXadesReference(references.get(1));
      } else {
        dsig.setContentReference(references.get(0));
        ok = rule(frame, errors, "2025-06-13", IssueType.NOTSUPPORTED, stack, "#".equals(references.get(0).getAttribute("URI")), I18nConstants.BUNDLE_SIGNATURE_DIGSIG_REFERENCE_NOT_UNDERSTOOD, references.get(0).getAttribute("URI")) && ok;
      }
      
      
      if (jwk != null && canon != null) {
        // try and verify
      
        byte[] toSign = null;
        try {
          toSign = makeSignablePayload(bundle, provenance, canon, signatureProvenances, xml, false);
        } catch (Exception e) {
          return rule(frame, errors, "2026-12-06", IssueType.EXCEPTION, stack, false, I18nConstants.BUNDLE_SIGNATURE_PAYLOAD_ERROR, exceptionText(e)) && ok;
        }

        String signatureValueText = dsig.getDigSigSigValue();
        ok = rule(frame, errors, "2025-06-13", IssueType.NOTFOUND, stack, signatureValueText != null, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_NO_SV) && ok;
        byte[] signatureBytes = null;
        try {
          signatureBytes = signatureValueText == null ? null : org.apache.commons.net.util.Base64.decodeBase64(signatureValueText);
        } catch (Exception e) {
          ok = false;
          rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_INVALID, e.getMessage());                            
        }            
        try {
          boolean verified = verifyDigSig(frame, errors, stack, cert, jwk, dsig.getDigSigAlg(), canon, toSign, signatureBytes, instant, dsig, "with");
          if (!verified) {
            ok = false;
            rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_FAIL_CERT); 
            
            String sb = dsig.getDigSigSigned();
            if (sb != null) {
              byte[] signed = null;
              try {
                signed = org.apache.commons.net.util.Base64.decodeBase64(sb);
              } catch (Exception e) {
                ok = false;
                rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_SIGNED_INVALID, e.getMessage());                            
              }
              if (signed != null) {
                if (!Arrays.equals(toSign, signed)) {
                  rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_SIGNED_MISMATCH, toSign.length, signed.length);
                  String diff;
                  try { 
                    Document signedX = parseXmlOrError(frame, errors, stack, signed, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_SIGNED_INVALID_XML);
                    Document toSignX = parseXmlOrError(frame, errors, stack, toSign, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_SIGNED_INVALID_XML);
                    diff = new CompareUtilities().compareElements("payload", "$", toSignX.getDocumentElement(), signedX.getDocumentElement());
                    if (diff == null) {
                      hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_SIGNED_XML_MATCHES);                
                    } else {
                      hint(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_SIGNED_XML_NO_MATCH, diff);                                
                    }
                  } catch (Exception e) {
                    ok = false;
                    rule(frame, errors, "2025-06-13", IssueType.EXCEPTION, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_SIGNED_INVALID_XML, e.getMessage());                
                  }
                } else {
                  hint(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_SIGNED_SAME);
                }
              } 
            }
          } else {
            hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_OK);
            noteCertificateNotValidated(frame, errors, stack, cert);
          }
          if (cert != null) {
            if (idv == null) {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_BY, cert.getSubjectX500Principal().getName());              
            } else  if (verified && whoMatches) {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_BY_VERIFIED, idv);
            } else {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_BY, idv);
            }
          }
          if (verified && ((when != null) || (instant != null && dsig.getXadesReference() != null))) {
            hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_AT_VERIFIED, when != null ? when.primitiveValue() : sigT); // (when is optional in a Provenance)
          } else if (when != null || sigT != null) {
            hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_AT, when != null ? when.primitiveValue() : sigT);
          }
          if (purpose != null) {
            if (verified && purposeOk) {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_FOR_VERIFIED, purpose, purposeDesc);              
            } else {
              hint(frame, errors, "2025-06-13", IssueType.INFORMATIONAL, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIGNED_FOR, purpose, purposeDesc);
            }
          }

        } catch (Exception e) {
          ok = false;
          rule(frame, errors, "2025-06-13", IssueType.EXCEPTION, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_ERROR, e.getMessage());                            
        }            
      } 

    }
    return ok;
  }

  private boolean verifyDigSig(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, X509Certificate cert, JWK jwk, String alg, String canon, byte[] toSign, byte[] signatureBytes, Instant instant, DigitalSignatureWrapper dsig, String name) {
    try {
      String actualDigest = DigitalSignatureSupport.getDigest(toSign, "debug-"+name);
      String expectedDigest = XMLUtil.getNamedChildText(dsig.getContentReference(), "DigestValue");
      rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, actualDigest.equals(expectedDigest), I18nConstants.BUNDLE_SIGNATURE_SIG_DIGEST_MISMATCH, actualDigest, expectedDigest); 

      byte[] xc = null;
      if (dsig.getXadesReference() != null) {
        xc = DigitalSignatureSupport.canonicalizeXml(fixNS(dsig.getXadesSignable()), "http://www.w3.org/2001/10/xml-exc-c14n#");
        actualDigest = DigitalSignatureSupport.getDigest(xc, "debug-xades");
        expectedDigest = XMLUtil.getNamedChildText(dsig.getXadesReference(), "DigestValue");            
        rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, actualDigest.equals(expectedDigest), I18nConstants.BUNDLE_SIGNATURE_SIG_DIGEST_MISMATCH_XADES, actualDigest, expectedDigest); 
      }
      byte[] signedInfoBytes = DigitalSignatureSupport.buildSignInfoXades(cert, toSign, canon, xc, "check-"+name, null, null).getSignable();

      // Map XML DSig algorithm to Java algorithm
      String javaAlgorithm;
      switch (alg) {
      case "http://www.w3.org/2000/09/xmldsig#rsa-sha1":
        javaAlgorithm = "SHA1withRSA";
        break;
      case "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256":
        javaAlgorithm = "SHA256withRSA";
        break;
      case "http://www.w3.org/2001/04/xmldsig-more#rsa-sha512":
        javaAlgorithm = "SHA512withRSA";
        break;
      default:
        rule(frame, errors, "2025-06-13", IssueType.VALUE, stack, false, I18nConstants.BUNDLE_SIGNATURE_SIG_FAIL_CERT); 
        log.error("Unsupported signature algorithm: " + alg);
        return false;
      }
      // Verify the signature
      Signature sig = Signature.getInstance(javaAlgorithm);
      sig.initVerify(cert.getPublicKey());
      sig.update(signedInfoBytes);

      return sig.verify(signatureBytes);

    } catch (Exception e) {
      rule(frame, errors, "2025-06-13", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_SIGNATURE_DIGSIG_SIG_ERROR, e.getMessage());  
      return false;
    }
  }

  private org.w3c.dom.Element fixNS(org.w3c.dom.Element x) {
    if (x.getNamespaceURI() != null) {
      String ns = x.getNamespaceURI();
      
    }
    return x;
  }


}
