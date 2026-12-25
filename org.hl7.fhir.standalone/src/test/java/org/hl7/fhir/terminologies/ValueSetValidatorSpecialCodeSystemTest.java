package org.hl7.fhir.terminologies;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.FilterOperator;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A value set that lists URIs as codes of the special code system {@code urn:ietf:rfc:3986} is valid: that code system
 * has no list of concepts, but it does define what one of its codes is - an absolute URI - so the codes a value set
 * lists are checked against that definition ({@code SpecialCodeSystem.findConcept}) rather than against a concept
 * list. Such a value set must not be reported as not valid (VALUESET_INVALID_FOR_VALIDATION) when a URI being
 * validated is not in it - that made validation fail for the IHE MHD DocumentReference profiles, which bind
 * {@code content.format} to the IHE format codes (http://ihe.net/fhir/ihe.formatcode.fhir/ValueSet/formatcode). A
 * value set that lists something that isn't a URI under {@code urn:ietf:rfc:3986} is still reported.
 */
class ValueSetValidatorSpecialCodeSystemTest {

  private static final String URI_CS = "urn:ietf:rfc:3986";
  private static final String URI_CODE = "http://hl7.org/fhir/uv/ips/StructureDefinition/Bundle-uv-ips";
  private static final String FORMATS_CS = "http://example.org/fhir/CodeSystem/formats";
  private static final String URI_VS = "http://example.org/fhir/ValueSet/formats-with-uris";
  private static final String OTHER_URI_CODE = "http://example.org/some/other/uri";
  private static final String EXCLUDED_URI_VS = "http://example.org/fhir/ValueSet/formats-with-excluded-uri";
  private static final String URI_FILTER_VS = "http://example.org/fhir/ValueSet/formats-with-uri-filter";
  private static final String UNKNOWN_CODE_VS = "http://example.org/fhir/ValueSet/formats-with-unknown-code";
  private static final String NOT_A_URI_VS = "http://example.org/fhir/ValueSet/formats-with-a-non-uri-code";
  private static final String NOT_A_URI_FILTER_VS = "http://example.org/fhir/ValueSet/formats-with-a-non-uri-filter";

  private SimpleWorkerContext ctxt;

  @BeforeEach
  void setUp() throws Exception {
    ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    ctxt.setExpansionParameters(new Parameters());

    CodeSystem formats = new CodeSystem();
    formats.setUrl(FORMATS_CS);
    formats.setStatus(PublicationStatus.ACTIVE);
    formats.setContent(CodeSystemContentMode.COMPLETE);
    formats.addConcept().setCode("pdf").setDisplay("PDF");
    formats.addConcept().setCode("other").setDisplay("Other");
    ctxt.cacheResource(formats);

    // a URI listed as a concept of urn:ietf:rfc:3986
    ValueSet vs = new ValueSet();
    vs.setUrl(URI_VS);
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(URI_CS).addConcept().setCode(URI_CODE);
    vs.getCompose().addInclude().setSystem(FORMATS_CS).addConcept().setCode("pdf");
    ctxt.cacheResource(vs);

    // the same URI, listed but then excluded, so that validating it fails
    ValueSet evs = new ValueSet();
    evs.setUrl(EXCLUDED_URI_VS);
    evs.setStatus(PublicationStatus.ACTIVE);
    evs.getCompose().addInclude().setSystem(URI_CS).addConcept().setCode(URI_CODE);
    evs.getCompose().addExclude().setSystem(URI_CS).addConcept().setCode(URI_CODE);
    ctxt.cacheResource(evs);

    // the same URI as the value of a concept filter on urn:ietf:rfc:3986
    ValueSet fvs = new ValueSet();
    fvs.setUrl(URI_FILTER_VS);
    fvs.setStatus(PublicationStatus.ACTIVE);
    fvs.getCompose().addInclude().setSystem(URI_CS).addFilter()
      .setProperty("concept").setOp(FilterOperator.ISA).setValue(URI_CODE);
    fvs.getCompose().addInclude().setSystem(FORMATS_CS).addConcept().setCode("pdf");
    ctxt.cacheResource(fvs);

    // control: a code that the complete code system really doesn't have
    ValueSet uvs = new ValueSet();
    uvs.setUrl(UNKNOWN_CODE_VS);
    uvs.setStatus(PublicationStatus.ACTIVE);
    uvs.getCompose().addInclude().setSystem(FORMATS_CS).addConcept().setCode("xml");
    ctxt.cacheResource(uvs);

    // control: a code of urn:ietf:rfc:3986 that is not a URI at all
    ValueSet nvs = new ValueSet();
    nvs.setUrl(NOT_A_URI_VS);
    nvs.setStatus(PublicationStatus.ACTIVE);
    nvs.getCompose().addInclude().setSystem(URI_CS).addConcept().setCode("not-a-uri");
    nvs.getCompose().addInclude().setSystem(FORMATS_CS).addConcept().setCode("pdf");
    ctxt.cacheResource(nvs);

    // control: the same non-URI as the value of a concept filter on urn:ietf:rfc:3986
    ValueSet nfvs = new ValueSet();
    nfvs.setUrl(NOT_A_URI_FILTER_VS);
    nfvs.setStatus(PublicationStatus.ACTIVE);
    nfvs.getCompose().addInclude().setSystem(URI_CS).addFilter()
      .setProperty("concept").setOp(FilterOperator.ISA).setValue("not-a-uri");
    nfvs.getCompose().addInclude().setSystem(FORMATS_CS).addConcept().setCode("pdf");
    ctxt.cacheResource(nfvs);
  }

  private static List<String> messageIds(ValidationResult vr) {
    return vr.getIssues().stream()
      .map(i -> i.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID))
      .collect(Collectors.toList());
  }

  private static void assertNotReportedAsInvalid(ValidationResult vr) {
    assertFalse(messageIds(vr).contains(I18nConstants.VALUESET_INVALID_FOR_VALIDATION), "issues: " + messageIds(vr));
    assertFalse(String.valueOf(vr.getMessage()).contains("is not valid"), vr.getMessage());
    assertFalse(vr.getIssues().stream().anyMatch(i -> i.getDetails().getText().contains("is not valid")),
      "issues: " + messageIds(vr));
  }

  @Test
  void codeNotInValueSetWithUriCodesIsNotReportedAsInvalidValueSet() {
    ValidationResult vr = ctxt.validateCode(ValidationOptions.defaults(), new Coding(URI_CS, URI_CODE, null),
      ctxt.fetchResource(ValueSet.class, EXCLUDED_URI_VS));
    assertFalse(vr.isOk(), "the code is not in the value set");
    assertNotReportedAsInvalid(vr);
  }

  @Test
  void codeNotInValueSetWithAUriConceptFilterIsNotReportedAsInvalidValueSet() {
    ValidationResult vr = ctxt.validateCode(ValidationOptions.defaults(), new Coding(URI_CS, OTHER_URI_CODE, null),
      ctxt.fetchResource(ValueSet.class, URI_FILTER_VS));
    assertFalse(vr.isOk(), "the code is not in the value set");
    assertNotReportedAsInvalid(vr);
  }

  @Test
  void aUriListedInTheValueSetIsStillValid() {
    ValidationResult vr = ctxt.validateCode(ValidationOptions.defaults(), new Coding(URI_CS, URI_CODE, null),
      ctxt.fetchResource(ValueSet.class, URI_VS));
    assertTrue(vr.isOk(), vr.getMessage());
  }

  @Test
  void codeNotInValueSetThatListsAnUnknownCodeIsStillReportedAsInvalidValueSet() {
    // control: a complete code system that really doesn't have the listed code is still reported
    ValidationResult vr = ctxt.validateCode(ValidationOptions.defaults(), new Coding(FORMATS_CS, "xml", null),
      ctxt.fetchResource(ValueSet.class, UNKNOWN_CODE_VS));
    assertFalse(vr.isOk(), "the code is not in the value set");
    assertTrue(messageIds(vr).contains(I18nConstants.VALUESET_INVALID_FOR_VALIDATION), "issues: " + messageIds(vr));
    assertTrue(vr.getMessage().contains("is not valid"), vr.getMessage());
  }

  @Test
  void codeNotInValueSetThatListsANonUriIsStillReportedAsInvalidValueSet() {
    // control: 'not-a-uri' is not a code of urn:ietf:rfc:3986, so the value set is still not valid
    ValidationResult vr = ctxt.validateCode(ValidationOptions.defaults(), new Coding(URI_CS, "not-a-uri", null),
      ctxt.fetchResource(ValueSet.class, NOT_A_URI_VS));
    assertFalse(vr.isOk(), "the code is not in the value set");
    assertTrue(messageIds(vr).contains(I18nConstants.VALUESET_INVALID_FOR_VALIDATION), "issues: " + messageIds(vr));
    assertTrue(vr.getMessage().contains("'not-a-uri'"), vr.getMessage());
  }

  @Test
  void codeNotInValueSetWithANonUriConceptFilterIsStillReportedAsInvalidValueSet() {
    ValidationResult vr = ctxt.validateCode(ValidationOptions.defaults(), new Coding(URI_CS, OTHER_URI_CODE, null),
      ctxt.fetchResource(ValueSet.class, NOT_A_URI_FILTER_VS));
    assertFalse(vr.isOk(), "the code is not in the value set");
    assertTrue(messageIds(vr).contains(I18nConstants.VALUESET_INVALID_FOR_VALIDATION), "issues: " + messageIds(vr));
    assertTrue(vr.getMessage().contains("'concept is-a not-a-uri'"), vr.getMessage());
  }
}
