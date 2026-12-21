package org.hl7.fhir.r5.terminologies.validation;

import org.hl7.fhir.r5.context.SimpleWorkerContext;
import org.hl7.fhir.r5.extensions.ExtensionDefinitions;
import org.hl7.fhir.r5.model.CodeSystem;
import org.hl7.fhir.r5.model.CodeableConcept;
import org.hl7.fhir.r5.model.Coding;
import org.hl7.fhir.r5.model.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.r5.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r5.model.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.r5.model.PackageInformation;
import org.hl7.fhir.r5.model.Parameters;
import org.hl7.fhir.r5.model.ValueSet;
import org.hl7.fhir.r5.terminologies.utilities.TerminologyOperationContext;
import org.hl7.fhir.r5.terminologies.utilities.ValidationResult;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the R5 value set validator says about the status of a code system that an active value set uses: draft unless
 * the code system's package is one whose drafts aren't reported (ValidationOptions.suppressedDraftPackages), and
 * experimental unless the content being validated is an example (ValidationOptions.example). The validator uses the
 * R6 (standalone) copy of this; the validator test cases cover that one
 */
class ValueSetValidatorStatusTests {

  private static final String CS_URL = "http://example.org/fhir/CodeSystem/status-test";
  private static final String PACKAGE_ID = "example.fhir.status";
  private static final String PACKAGE_VERSION = "1.0.0";

  private static ValueSetValidator validator(boolean draft, boolean experimental, ValidationOptions options) throws Exception {
    SimpleWorkerContext ctxt = new SimpleWorkerContext.SimpleWorkerContextBuilder().fromNothing();
    CodeSystem cs = new CodeSystem();
    cs.setUrl(CS_URL);
    cs.setVersion(PACKAGE_VERSION);
    cs.setStatus(draft ? PublicationStatus.DRAFT : PublicationStatus.ACTIVE);
    cs.setExperimental(experimental);
    cs.setContent(CodeSystemContentMode.COMPLETE);
    cs.addConcept().setCode("a").setDisplay("A");
    ctxt.cacheResourceFromPackage(cs, new PackageInformation(PACKAGE_ID, PACKAGE_VERSION, "5.0.0", new Date()));

    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/status-test");
    vs.setStatus(PublicationStatus.ACTIVE);
    vs.setExperimental(false);
    vs.getCompose().addInclude().setSystem(CS_URL);
    return new ValueSetValidator(ctxt, new TerminologyOperationContext(ctxt, options, "validation"), options, vs, new Parameters(), null, null);
  }

  private static List<String> messageIds(ValidationResult res) {
    List<String> ids = new ArrayList<>();
    for (OperationOutcomeIssueComponent iss : res.getIssues()) {
      String id = iss.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID);
      if (id != null) {
        ids.add(id);
      }
    }
    return ids;
  }

  private static ValidationOptions suppressing(String pkg) {
    ValidationOptions o = new ValidationOptions();
    o.getSuppressedDraftPackages().add(pkg);
    return o;
  }

  private static ValidationOptions example() {
    ValidationOptions o = new ValidationOptions();
    o.setExample(true);
    return o;
  }

  private static Stream<Arguments> cases() {
    return Stream.of(
      // draft code system
      Arguments.of("draft", true, false, new ValidationOptions(), I18nConstants.MSG_DRAFT_SRC_STATUS),
      Arguments.of("draft, package suppressed", true, false, suppressing(PACKAGE_ID), null),
      Arguments.of("draft, package and version suppressed", true, false, suppressing(PACKAGE_ID + "#" + PACKAGE_VERSION), null),
      Arguments.of("draft, another version suppressed", true, false, suppressing(PACKAGE_ID + "#2.0.0"), I18nConstants.MSG_DRAFT_SRC_STATUS),
      Arguments.of("draft, another package suppressed", true, false, suppressing("example.fhir.other"), I18nConstants.MSG_DRAFT_SRC_STATUS),
      Arguments.of("draft, in an example", true, false, example(), I18nConstants.MSG_DRAFT_SRC_STATUS),
      // experimental code system
      Arguments.of("experimental", false, true, new ValidationOptions(), I18nConstants.MSG_EXPERIMENTAL),
      Arguments.of("experimental, in an example", false, true, example(), null),
      Arguments.of("experimental, package suppressed", false, true, suppressing(PACKAGE_ID), I18nConstants.MSG_EXPERIMENTAL));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void statusOfTheCodeSystem(String name, boolean draft, boolean experimental, ValidationOptions options, String expected) throws Exception {
    ValidationResult res = validator(draft, experimental, options).validateCode(new CodeableConcept(new Coding(CS_URL, "a", null)));
    assertTrue(res.isOk(), "the code is valid whatever the status says");
    List<String> ids = messageIds(res);
    List<String> status = ids.stream().filter(id -> id.equals(I18nConstants.MSG_DRAFT_SRC_STATUS) || id.equals(I18nConstants.MSG_DRAFT)
      || id.equals(I18nConstants.MSG_EXPERIMENTAL)).toList();
    assertEquals(expected == null ? List.of() : List.of(expected), status, "all message ids: " + ids);
  }
}
