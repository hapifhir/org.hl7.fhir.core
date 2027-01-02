package org.hl7.fhir.validation.instance.advisor;

import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.Enumerations.BindingStrength;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Element.SpecialElement;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor.AdditionalBindingPurpose;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor.CodedContentValidationAction;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor.ElementValidationAction;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor.InvariantValidationAction;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor.ReferenceDestinationType;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor.ResourceValidationAction;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor.SpecialValidationAction;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor.SpecialValidationRule;
import org.hl7.fhir.services.validation.constants.BindingKind;
import org.hl7.fhir.services.validation.constants.ContainedReferenceValidationPolicy;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The rules in an advisor file that control what validation runs: the same rules in the text format and in the json
 * format give the same advice, from each of the methods that the validator calls
 */
class RulesDrivenPolicyAdvisorHookTests {

  private static final String PROFILE = "http://example.org/StructureDefinition/my-patient";
  private static final String PATIENT = "http://hl7.org/fhir/StructureDefinition/Patient";
  private static final String VS = "http://example.org/ValueSet/codes";

  private static final String TEXT = String.join("\n",
      "# messages to suppress",
      "- MSG_DEPRECATED # with a comment",
      "- http://hl7.org/fhir/StructureDefinition/DomainResource#dom-6",
      "- MSG_WITH_PATH@Patient.name # with a comment",
      "",
      "# rules",
      "resource (type=Binary):",
      "resource (path=Bundle.entry.resource): base # not the profiles",
      "resource (structure=" + PATIENT + "|5.0.0): base stated",
      "element (path=Patient.identifier.*): cardinality",
      "element (structure=" + PROFILE + ", id=Patient.name): invariants bindings",
      "element (id=\"Patient.extension:race, really\"): status",
      "element (path=Observation.**.code): additional-bindings",
      "coded (system=http://loinc.org): vs-check invalid-code",
      "coded (valueSet=" + VS + ", kind=extensible):",
      "coded (binding=additional, kind=preferred): status",
      "coded (binding=max): vs-check",
      "coded (type=Quantity, id=Observation.value*): code-rule",
      "coded (path=Patient.language): vs-check not-found invalid-code invalid-display cannot-infer code-rule vs-invalid status",
      "reference (url=http://example.org/fhir/*): exists type",
      "reference (url=urn:uuid:*): ",
      "reference (destination=external, path=Observation.subject): valid",
      "reference (path=Observation.performer): type",
      "reference (path=Observation.encounter): exists",
      "contained (kind=bundled, containerType=Bundle, containerId=b1): type",
      "contained (kind=contained, path=Patient.contained):",
      "contained (kind=parameter): valid",
      "special (rule=CODESYSTEM_*, type=CodeSystem):",
      "special (rule=valueset_import_checks): check",
      "special (path=ValueSet.compose.*):",
      "element (path=Patient.telecom): cardinality invariants bindings additional-bindings status fixed",
      "invariant (key=dom-6):",
      "invariant (key=pat-*, structure=" + PROFILE + "): warning",
      "invariant (id=Patient.contact, path=Patient.contact): check",
      "reference (structure=" + PROFILE + ", id=Patient.managingOrganization): exists",
      "reference (destination=contained, path=Patient.generalPractitioner):",
      "contained (type=Binary):",
      "contained (id=keep-me, elementId=Bundle.entry.resource): valid",
      "contained (containerType=List, structure=http://hl7.org/fhir/StructureDefinition/List): type");

  private static final String JSON = "{\n"
      + "  \"comment\" : \"a comment\",\n"
      + "  \"suppress\" : [\"MSG_DEPRECATED\", \"http://hl7.org/fhir/StructureDefinition/DomainResource#dom-6\", \"MSG_WITH_PATH@Patient.name\"],\n"
      + "  \"rules\" : [\n"
      + rule("resource", "", "type", "Binary") + ",\n"
      + rule("resource", "base", "path", "Bundle.entry.resource") + ",\n"
      + rule("resource", "base stated", "structure", PATIENT + "|5.0.0") + ",\n"
      + rule("element", "cardinality", "path", "Patient.identifier.*") + ",\n"
      + rule("element", "invariants bindings", "structure", PROFILE, "id", "Patient.name") + ",\n"
      + rule("element", "status", "id", "Patient.extension:race, really") + ",\n"
      + rule("element", "additional-bindings", "path", "Observation.**.code") + ",\n"
      + rule("coded", "vs-check invalid-code", "system", "http://loinc.org") + ",\n"
      + rule("coded", "", "valueSet", VS, "kind", "extensible") + ",\n"
      + rule("coded", "status", "binding", "additional", "kind", "preferred") + ",\n"
      + rule("coded", "vs-check", "binding", "max") + ",\n"
      + rule("coded", "code-rule", "type", "Quantity", "id", "Observation.value*") + ",\n"
      + rule("coded", "vs-check not-found invalid-code invalid-display cannot-infer code-rule vs-invalid status", "path", "Patient.language") + ",\n"
      + rule("reference", "exists type", "url", "http://example.org/fhir/*") + ",\n"
      + rule("reference", "", "url", "urn:uuid:*") + ",\n"
      + rule("reference", "valid", "destination", "external", "path", "Observation.subject") + ",\n"
      + rule("reference", "type", "path", "Observation.performer") + ",\n"
      + rule("reference", "exists", "path", "Observation.encounter") + ",\n"
      + rule("contained", "type", "kind", "bundled", "containerType", "Bundle", "containerId", "b1") + ",\n"
      + rule("contained", "", "kind", "contained", "path", "Patient.contained") + ",\n"
      + rule("contained", "valid", "kind", "parameter") + ",\n"
      + rule("special", "", "rule", "CODESYSTEM_*", "type", "CodeSystem") + ",\n"
      + rule("special", "check", "rule", "valueset_import_checks") + ",\n"
      + rule("special", "", "path", "ValueSet.compose.*") + ",\n"
      + rule("element", "cardinality invariants bindings additional-bindings status fixed", "path", "Patient.telecom") + ",\n"
      + rule("invariant", "", "key", "dom-6") + ",\n"
      + rule("invariant", "warning", "key", "pat-*", "structure", PROFILE) + ",\n"
      + rule("invariant", "check", "id", "Patient.contact", "path", "Patient.contact") + ",\n"
      + rule("reference", "exists", "structure", PROFILE, "id", "Patient.managingOrganization") + ",\n"
      + rule("reference", "", "destination", "contained", "path", "Patient.generalPractitioner") + ",\n"
      + rule("contained", "", "type", "Binary") + ",\n"
      + rule("contained", "valid", "id", "keep-me", "elementId", "Bundle.entry.resource") + ",\n"
      + rule("contained", "type", "containerType", "List", "structure", "http://hl7.org/fhir/StructureDefinition/List") + "\n"
      + "  ]\n"
      + "}\n";

  /** a rule in the json format: the options separated by spaces, and the filters as name, value pairs */
  private static String rule(String type, String options, String... filters) {
    StringBuilder b = new StringBuilder("    { \"type\" : \"" + type + "\", \"filters\" : [");
    for (int i = 0; i < filters.length; i += 2) {
      b.append(i == 0 ? "" : ", ").append("{ \"name\" : \"" + filters[i] + "\", \"value\" : \"" + filters[i + 1] + "\" }");
    }
    b.append("], \"options\" : [");
    boolean first = true;
    for (String o : options.split(" ")) {
      if (!o.isEmpty()) {
        b.append(first ? "" : ", ").append("\"" + o + "\"");
        first = false;
      }
    }
    return b.append("] }").toString();
  }

  /** what the rules fall back to when none of them applies: it ignores references, and otherwise checks everything */
  private static IValidationPolicyAdvisor base() {
    return new BasePolicyAdvisorForFullValidation(ReferenceValidationPolicy.IGNORE, null);
  }

  private static RulesDrivenPolicyAdvisor advisor(String format) throws IOException {
    return "json".equals(format) ? new JsonDrivenPolicyAdvisor(base(), "test.json", JSON) : new TextDrivenPolicyAdvisor(base(), "test.txt", TEXT);
  }

  private static RulesDrivenPolicyAdvisor text(String... lines) throws IOException {
    return new TextDrivenPolicyAdvisor(base(), "test.txt", String.join("\n", lines));
  }

  private static StructureDefinition sd(String url, String version, String type) {
    StructureDefinition sd = new StructureDefinition();
    sd.setUrl(url);
    sd.setVersion(version);
    sd.setType(type);
    return sd;
  }

  private static ElementDefinition ed(String id, String... types) {
    ElementDefinition ed = new ElementDefinition();
    ed.setId(id);
    ed.setPath(id.contains(":") ? id.substring(0, id.indexOf(":")) : id);
    for (String t : types) {
      ed.addType().setCode(t);
    }
    return ed;
  }

  private static ElementDefinition bound(String id, BindingStrength strength, String... types) {
    ElementDefinition ed = ed(id, types);
    ed.getBinding().setStrength(strength).setValueSet(VS);
    return ed;
  }

  private static ValueSet vs(String url) {
    ValueSet vs = new ValueSet();
    vs.setUrl(url);
    vs.setVersion("2.0.0");
    return vs;
  }

  private static List<String> systems(String... systems) {
    return new ArrayList<>(Arrays.asList(systems));
  }

  // -- suppression ---------------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void messagesAreSuppressed(String format) throws IOException {
    RulesDrivenPolicyAdvisor a = advisor(format);
    assertTrue(a.isSuppressMessageId("Patient", "MSG_DEPRECATED", new Object[0]));
    assertTrue(a.isSuppressMessageId("Patient", "http://hl7.org/fhir/StructureDefinition/DomainResource#dom-6", new Object[0]));
    assertTrue(a.isSuppressMessageId("Patient.name[0]", "MSG_WITH_PATH", new Object[0]));
    assertFalse(a.isSuppressMessageId("Patient.address[0]", "MSG_WITH_PATH", new Object[0]));
    assertFalse(a.isSuppressMessageId("Patient", "MSG_OTHER", new Object[0]));
  }

  // -- resource ------------------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void resourceRules(String format) throws IOException {
    RulesDrivenPolicyAdvisor a = advisor(format);
    // the paths are as the validator gives them: a nested resource has a comment that says which resource it is
    assertEquals(EnumSet.noneOf(ResourceValidationAction.class),
        a.policyForResource(null, null, sd("http://hl7.org/fhir/StructureDefinition/Binary", "5.0.0", "Binary"), "Bundle.entry[0].resource/*Binary/b1*/"));
    assertEquals(EnumSet.of(ResourceValidationAction.BaseType),
        a.policyForResource(null, null, sd(PATIENT, "5.0.0", "Patient"), "Bundle.entry[3].resource/*Patient/p.1*/"));
    // the validator asks with the definition of the type of the resource: its versioned url
    assertEquals(EnumSet.of(ResourceValidationAction.BaseType, ResourceValidationAction.StatedProfiles),
        a.policyForResource(null, null, sd(PATIENT, "5.0.0", "Patient"), "Patient"));
    // another version of the definition: no rule applies, so the base advisor decides
    assertEquals(EnumSet.allOf(ResourceValidationAction.class),
        a.policyForResource(null, null, sd(PATIENT, "4.0.1", "Patient"), "Patient"));
  }

  @ParameterizedTest
  @CsvSource({
    "'Patient.name[0]', 'Patient.name[0]'",
    "'Bundle.entry[0].resource/*Patient/p.1*/', 'Bundle.entry[0].resource'",
    "'Bundle.entry[0].resource/*Patient/p.1*/.contained[0]/*Organization/o1*/.name', 'Bundle.entry[0].resource.contained[0].name'",
    "'Bundle.entry[0].resource/*Patient', 'Bundle.entry[0].resource'",
    "'', ''"
  })
  void commentsAreNotPartOfThePath(String path, String expected) {
    assertEquals(expected, RulesDrivenPolicyAdvisor.stripComments(path));
  }

  @Test
  void rulesApplyInsideNestedResources() throws IOException {
    // the path of an element in a nested resource starts at the outermost resource
    RulesDrivenPolicyAdvisor a = text("- MSG_WITH_PATH@Bundle.entry.resource.name",
        "element (path=Bundle.entry.resource.identifier.*): cardinality",
        "element (path=Bundle.entry.resource.tele*):");
    assertEquals(EnumSet.of(ElementValidationAction.Cardinality),
        a.policyForElement(null, null, null, ed("Patient.identifier.system"), "Bundle.entry[0].resource/*Patient/p.1*/.identifier[0].system"));
    assertEquals(EnumSet.noneOf(ElementValidationAction.class),
        a.policyForElement(null, null, null, ed("Patient.telecom"), "Bundle.entry[0].resource/*Patient/p.1*/.telecom[0]"));
    assertTrue(a.isSuppressMessageId("Bundle.entry[0].resource/*Patient/p.1*/.name[0]", "MSG_WITH_PATH", new Object[0]));
    assertFalse(a.isSuppressMessageId("Bundle.entry[0].resource/*Patient/p.1*/.address[0]", "MSG_WITH_PATH", new Object[0]));
  }

  @Test
  void pathWildcards() throws IOException {
    RulesDrivenPolicyAdvisor a = text(
        "element (path=Observation.value*): fixed",
        "element (path=Observation.component[0].*.coding): status",
        "element (path=**.extension): cardinality",
        "element (path=Patient.**): invariants");
    // * inside a segment is any run of characters in that segment. The match is case sensitive
    assertEquals(EnumSet.of(ElementValidationAction.Fixed), a.policyForElement(null, null, null, ed("Observation.value[x]"), "Observation.valueQuantity"));
    assertEquals(EnumSet.allOf(ElementValidationAction.class), a.policyForElement(null, null, null, ed("Observation.value[x]"), "Observation.VALUEQuantity"));
    assertEquals(EnumSet.allOf(ElementValidationAction.class), a.policyForElement(null, null, null, ed("Quantity.unit"), "Observation.valueQuantity.unit"));
    // a segment that is * is any one segment; an index in the rule has to match
    assertEquals(EnumSet.of(ElementValidationAction.StatusCheck), a.policyForElement(null, null, null, ed("CodeableConcept.coding"), "Observation.component[0].code.coding[1]"));
    assertEquals(EnumSet.allOf(ElementValidationAction.class), a.policyForElement(null, null, null, ed("CodeableConcept.coding"), "Observation.component[1].code.coding[1]"));
    // ** is any number of segments, at the start, in the middle or at the end
    assertEquals(EnumSet.of(ElementValidationAction.Cardinality), a.policyForElement(null, null, null, ed("Element.extension"), "Observation.code.coding[0].extension[0]"));
    assertEquals(EnumSet.of(ElementValidationAction.Invariants), a.policyForElement(null, null, null, ed("Patient"), "Patient"));
    assertEquals(EnumSet.of(ElementValidationAction.Invariants), a.policyForElement(null, null, null, ed("HumanName.given"), "Patient.name[0].given[1]"));
    // there are no regular expressions: ^ is not special
    RulesDrivenPolicyAdvisor b = text("- MSG_WITH_PATH@^Patient\\.name.*", "reference (url=^urn:uuid:.*):");
    assertFalse(b.isSuppressMessageId("Patient.name[0]", "MSG_WITH_PATH", new Object[0]));
    assertEquals(text().policyForReference(null, null, "Patient.link[0].other", "urn:uuid:1234", ReferenceDestinationType.EXTERNAL),
        b.policyForReference(null, null, "Patient.link[0].other", "urn:uuid:1234", ReferenceDestinationType.EXTERNAL));
    assertEquals(ReferenceValidationPolicy.IGNORE, b.policyForReference(null, null, "Patient.link[0].other", "^urn:uuid:.*", ReferenceDestinationType.EXTERNAL));
  }

  // -- element -------------------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void elementRules(String format) throws IOException {
    RulesDrivenPolicyAdvisor a = advisor(format);
    StructureDefinition base = sd("http://hl7.org/fhir/StructureDefinition/Patient", "5.0.0", "Patient");
    StructureDefinition profile = sd(PROFILE, "1.0.0", "Patient");

    // a path with no index in the rule applies to every repeat, and a final * to everything below
    assertEquals(EnumSet.of(ElementValidationAction.Cardinality), a.policyForElement(null, null, base, ed("Identifier.system"), "Patient.identifier[1].system"));
    assertEquals(EnumSet.of(ElementValidationAction.Cardinality), a.policyForElement(null, null, base, ed("Period.start"), "Patient.identifier[0].period.start"));
    // both filters have to match, and the structure matches with or without its version
    assertEquals(EnumSet.of(ElementValidationAction.Invariants, ElementValidationAction.Bindings), a.policyForElement(null, null, profile, ed("Patient.name"), "Patient.name[0]"));
    assertEquals(EnumSet.allOf(ElementValidationAction.class), a.policyForElement(null, null, base, ed("Patient.name"), "Patient.name[0]"));
    assertEquals(EnumSet.allOf(ElementValidationAction.class), a.policyForElement(null, null, profile, ed("Patient.birthDate"), "Patient.birthDate"));
    // a value that needed quoting in the text format
    assertEquals(EnumSet.of(ElementValidationAction.StatusCheck), a.policyForElement(null, null, base, ed("Patient.extension:race, really"), "Patient.extension[0]"));
    // ** in a path is any number of segments, including none
    assertEquals(EnumSet.of(ElementValidationAction.AdditionalBindings), a.policyForElement(null, null, base, ed("Observation.component.code"), "Observation.component[12].code"));
    assertEquals(EnumSet.of(ElementValidationAction.AdditionalBindings), a.policyForElement(null, null, base, ed("Observation.code"), "Observation.code"));
    assertEquals(EnumSet.allOf(ElementValidationAction.class), a.policyForElement(null, null, base, ed("Observation.code.coding"), "Observation.code.coding[0]"));
    assertEquals(EnumSet.allOf(ElementValidationAction.class), a.policyForElement(null, null, base, ed("Observation.component.value[x]"), "Observation.component[0].value.ofType(Quantity)"));
  }

  @Test
  void theFirstRuleThatAppliesIsUsed() throws IOException {
    RulesDrivenPolicyAdvisor a = text(
        "element (path=Patient.name.family): invariants",
        "element (path=Patient.name.*): cardinality",
        "element: ");
    assertEquals(EnumSet.of(ElementValidationAction.Invariants), a.policyForElement(null, null, null, ed("HumanName.family"), "Patient.name[0].family"));
    assertEquals(EnumSet.of(ElementValidationAction.Cardinality), a.policyForElement(null, null, null, ed("HumanName.given"), "Patient.name[0].given[0]"));
    // a rule with no filters applies to everything that the rules before it didn't
    assertEquals(EnumSet.noneOf(ElementValidationAction.class), a.policyForElement(null, null, null, ed("Patient.active"), "Patient.active"));
    // and the rules for one kind have nothing to say about another
    assertEquals(EnumSet.allOf(ResourceValidationAction.class), a.policyForResource(null, null, sd(PROFILE, "1.0.0", "Patient"), "Patient"));
  }

  @Test
  void theAdviceCanBeChangedByTheCallerWithoutChangingTheRule() throws IOException {
    RulesDrivenPolicyAdvisor a = text("element: invariants");
    a.policyForElement(null, null, null, ed("Patient.active"), "Patient.active").clear();
    assertEquals(EnumSet.of(ElementValidationAction.Invariants), a.policyForElement(null, null, null, ed("Patient.active"), "Patient.active"));
  }

  // -- coded ---------------------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void codedRules(String format) throws IOException {
    RulesDrivenPolicyAdvisor a = advisor(format);
    StructureDefinition obs = sd("http://hl7.org/fhir/StructureDefinition/Observation", "5.0.0", "Observation");
    EnumSet<CodedContentValidationAction> all = EnumSet.allOf(CodedContentValidationAction.class);

    // a system, with or without a version
    assertEquals(EnumSet.of(CodedContentValidationAction.VSCheck, CodedContentValidationAction.InvalidCode),
        a.policyForCodedContent(null, null, "Observation.code", bound("Observation.code", BindingStrength.EXAMPLE, "CodeableConcept"), obs, BindingKind.PRIMARY, null, vs("http://example.org/ValueSet/other"), systems("http://snomed.info/sct", "http://loinc.org|2.78")));
    // the value set, and the strength of the binding
    assertEquals(EnumSet.noneOf(CodedContentValidationAction.class),
        a.policyForCodedContent(null, null, "Observation.category[0]", bound("Observation.category", BindingStrength.EXTENSIBLE, "CodeableConcept"), obs, BindingKind.PRIMARY, null, vs(VS), systems()));
    assertEquals(all,
        a.policyForCodedContent(null, null, "Observation.category[0]", bound("Observation.category", BindingStrength.REQUIRED, "CodeableConcept"), obs, BindingKind.PRIMARY, null, vs(VS), systems()));
    // an additional binding: its purpose is its strength
    assertEquals(EnumSet.of(CodedContentValidationAction.StatusCheck),
        a.policyForCodedContent(null, null, "Observation.category[0]", bound("Observation.category", BindingStrength.REQUIRED, "CodeableConcept"), obs, BindingKind.ADDITIONAL, AdditionalBindingPurpose.Preferred, vs(VS), systems()));
    assertEquals(all,
        a.policyForCodedContent(null, null, "Observation.category[0]", bound("Observation.category", BindingStrength.REQUIRED, "CodeableConcept"), obs, BindingKind.ADDITIONAL, AdditionalBindingPurpose.Required, vs(VS), systems()));
    // the max value set of a binding
    assertEquals(EnumSet.of(CodedContentValidationAction.VSCheck),
        a.policyForCodedContent(null, null, "Observation.category[0]", bound("Observation.category", BindingStrength.REQUIRED, "CodeableConcept"), obs, BindingKind.MAX_VS, null, vs(VS), systems()));
    // the type of the element (any one of them), and a wildcard in the element id
    assertEquals(EnumSet.of(CodedContentValidationAction.CodeRule),
        a.policyForCodedContent(null, null, "Observation.value.ofType(Quantity)", bound("Observation.value[x]", BindingStrength.REQUIRED, "string", "Quantity"), obs, BindingKind.PRIMARY, null, null, systems("http://unitsofmeasure.org")));
    // every option
    assertEquals(all,
        a.policyForCodedContent(null, null, "Patient.language", bound("Patient.language", BindingStrength.REQUIRED, "code"), obs, BindingKind.PRIMARY, null, null, systems()));
  }

  // -- reference -----------------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void referenceRules(String format) throws IOException {
    RulesDrivenPolicyAdvisor a = advisor(format);
    assertEquals(ReferenceValidationPolicy.CHECK_EXISTS_AND_TYPE, a.policyForReference(null, null, "Observation.subject", "http://example.org/fhir/Patient/1", ReferenceDestinationType.EXTERNAL));
    assertEquals(ReferenceValidationPolicy.IGNORE, a.policyForReference(null, null, "Observation.subject", "urn:uuid:5f1e5a5e-5d0a-4b6e-8a3a-3c9a1c1f0b11", ReferenceDestinationType.INTERNAL));
    assertEquals(ReferenceValidationPolicy.CHECK_VALID, a.policyForReference(null, null, "Observation.subject", "Patient/1", ReferenceDestinationType.EXTERNAL));
    assertEquals(ReferenceValidationPolicy.CHECK_TYPE_IF_EXISTS, a.policyForReference(null, null, "Observation.performer[0]", "Practitioner/1", ReferenceDestinationType.EXTERNAL));
    assertEquals(ReferenceValidationPolicy.CHECK_EXISTS, a.policyForReference(null, null, "Observation.encounter", "Encounter/1", ReferenceDestinationType.EXTERNAL));
  }

  @Test
  void aReferenceThatNoRuleAppliesToIsLeftToTheBaseAdvisor() throws IOException {
    IValidationPolicyAdvisor base = new BasePolicyAdvisorForFullValidation(ReferenceValidationPolicy.CHECK_EXISTS, null);
    RulesDrivenPolicyAdvisor a = new TextDrivenPolicyAdvisor(base, "test.txt", "reference (path=Observation.subject): valid");
    assertEquals(ReferenceValidationPolicy.CHECK_VALID, a.policyForReference(null, null, "Observation.subject", "Patient/1", ReferenceDestinationType.EXTERNAL));
    assertEquals(ReferenceValidationPolicy.CHECK_EXISTS, a.policyForReference(null, null, "Observation.device", "Device/1", ReferenceDestinationType.EXTERNAL));
  }

  // -- contained -----------------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void containedRules(String format) throws IOException {
    RulesDrivenPolicyAdvisor a = advisor(format);
    StructureDefinition bundle = sd("http://hl7.org/fhir/StructureDefinition/Bundle", "5.0.0", "Bundle");
    assertEquals(ContainedReferenceValidationPolicy.CHECK_TYPE, a.policyForContained(null, null, bundle, ed("Bundle.entry.resource"), "Bundle", "b1", SpecialElement.BUNDLE_ENTRY, "Bundle.entry[0].resource", bundle.getUrl()));
    // another bundle: no rule applies
    assertEquals(ContainedReferenceValidationPolicy.CHECK_VALID, a.policyForContained(null, null, bundle, ed("Bundle.entry.resource"), "Bundle", "b2", SpecialElement.BUNDLE_ENTRY, "Bundle.entry[0].resource", bundle.getUrl()));
    assertEquals(ContainedReferenceValidationPolicy.IGNORE, a.policyForContained(null, null, bundle, ed("Patient.contained"), "Patient", "p1", SpecialElement.CONTAINED, "Patient.contained[2]", bundle.getUrl()));
    assertEquals(ContainedReferenceValidationPolicy.CHECK_VALID, a.policyForContained(null, null, bundle, ed("Parameters.parameter.resource"), "Parameters", null, SpecialElement.PARAMETER, "Parameters.parameter[0].resource", bundle.getUrl()));
  }

  // -- special -------------------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void specialRules(String format) throws IOException {
    RulesDrivenPolicyAdvisor a = advisor(format);
    Element cs = mock(Element.class);
    when(cs.fhirType()).thenReturn("CodeSystem");
    Element vs = mock(Element.class);
    when(vs.fhirType()).thenReturn("ValueSet");

    assertEquals(SpecialValidationAction.IGNORE_RULE, a.policyForSpecialValidation(null, null, null, SpecialValidationRule.CODESYSTEM_METADATA_CHECKS, "CodeSystem", cs, null));
    assertEquals(SpecialValidationAction.IGNORE_RULE, a.policyForSpecialValidation(null, null, null, SpecialValidationRule.CODESYSTEM_PROPERTY_CHECKS, "CodeSystem", cs, null));
    // filters are not case sensitive; this rule comes before the rule for everything in ValueSet.compose
    assertEquals(SpecialValidationAction.CHECK_RULE, a.policyForSpecialValidation(null, null, null, SpecialValidationRule.VALUESET_IMPORT_CHECKS, "ValueSet.compose.include[0]", vs, null));
    assertEquals(SpecialValidationAction.IGNORE_RULE, a.policyForSpecialValidation(null, null, null, SpecialValidationRule.VALUESET_SYSTEM_CHECKS, "ValueSet.compose.include[0]", vs, null));
    assertEquals(SpecialValidationAction.CHECK_RULE, a.policyForSpecialValidation(null, null, null, SpecialValidationRule.VALUESET_METADATA_CHECKS, "ValueSet", vs, null));
  }

  // -- the forms of the methods that the validator calls now -----------------------------------

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void everyElementOptionIsRead(String format) throws IOException {
    assertEquals(EnumSet.allOf(ElementValidationAction.class), advisor(format).policyForElement(null, null, null, ed("Patient.telecom"), "Patient.telecom[0]"));
  }

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void invariantRules(String format) throws IOException {
    RulesDrivenPolicyAdvisor a = advisor(format);
    StructureDefinition base = sd("http://hl7.org/fhir/StructureDefinition/Patient", "5.0.0", "Patient");
    StructureDefinition profile = sd(PROFILE, "1.0.0", "Patient");
    assertEquals(InvariantValidationAction.SKIP, a.policyForInvariant(null, null, null, base, ed("Patient"), "Patient", "dom-6"));
    assertEquals(InvariantValidationAction.WARNING, a.policyForInvariant(null, null, null, profile, ed("Patient.contact"), "Patient.contact[0]", "pat-1"));
    assertEquals(InvariantValidationAction.CHECK, a.policyForInvariant(null, null, null, base, ed("Patient.contact"), "Patient.contact[0]", "pat-1"));
    // no rule: the base advisor decides
    assertEquals(InvariantValidationAction.CHECK, a.policyForInvariant(null, null, null, base, ed("Patient"), "Patient", "dom-2"));
  }

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void referenceRulesWithTheProfile(String format) throws IOException {
    RulesDrivenPolicyAdvisor a = advisor(format);
    StructureDefinition base = sd("http://hl7.org/fhir/StructureDefinition/Patient", "5.0.0", "Patient");
    StructureDefinition profile = sd(PROFILE, "1.0.0", "Patient");
    assertEquals(ReferenceValidationPolicy.CHECK_EXISTS, a.policyForReference(null, null, null, profile, ed("Patient.managingOrganization"), "Patient.managingOrganization", "Organization/1", ReferenceDestinationType.EXTERNAL));
    // the same reference in another profile: no rule, and the base advisor ignores references that point outside
    assertEquals(ReferenceValidationPolicy.IGNORE, a.policyForReference(null, null, null, base, ed("Patient.managingOrganization"), "Patient.managingOrganization", "Organization/1", ReferenceDestinationType.EXTERNAL));
    // without a rule, references to contained resources and to other resources in what is being validated are validated
    assertEquals(ReferenceValidationPolicy.CHECK_VALID, a.policyForReference(null, null, null, base, ed("Patient.managingOrganization"), "Patient.managingOrganization", "#o1", ReferenceDestinationType.CONTAINED));
    assertEquals(ReferenceValidationPolicy.CHECK_VALID, a.policyForReference(null, null, null, base, ed("Patient.managingOrganization"), "Patient.managingOrganization", "Organization/1", ReferenceDestinationType.INTERNAL));
    // unless a rule says otherwise
    assertEquals(ReferenceValidationPolicy.IGNORE, a.policyForReference(null, null, null, base, ed("Patient.generalPractitioner"), "Patient.generalPractitioner[0]", "#p1", ReferenceDestinationType.CONTAINED));
  }

  @ParameterizedTest
  @ValueSource(strings = { "text", "json" })
  void containedRulesWithTheResource(String format) throws IOException {
    RulesDrivenPolicyAdvisor a = advisor(format);
    StructureDefinition bundle = sd("http://hl7.org/fhir/StructureDefinition/Bundle", "5.0.0", "Bundle");
    StructureDefinition list = sd("http://hl7.org/fhir/StructureDefinition/List", "5.0.0", "List");
    Element binary = mock(Element.class);
    when(binary.fhirType()).thenReturn("Binary");
    when(binary.getIdBase()).thenReturn("keep-me");
    Element patient = mock(Element.class);
    when(patient.fhirType()).thenReturn("Patient");
    when(patient.getIdBase()).thenReturn("keep-me");

    assertEquals(ContainedReferenceValidationPolicy.IGNORE, a.policyForContained(null, null, null, bundle, ed("Bundle.entry.resource"), "Bundle", "b9", SpecialElement.BUNDLE_ENTRY, binary, "Bundle.entry[0].resource", bundle.getUrl()));
    assertEquals(ContainedReferenceValidationPolicy.CHECK_VALID, a.policyForContained(null, null, null, bundle, ed("Bundle.entry.resource"), "Bundle", "b9", SpecialElement.BUNDLE_ENTRY, patient, "Bundle.entry[1].resource", bundle.getUrl()));
    assertEquals(ContainedReferenceValidationPolicy.CHECK_TYPE, a.policyForContained(null, null, null, list, ed("List.contained"), "List", "l1", SpecialElement.CONTAINED, patient, "List.contained[0]", list.getUrl()));
  }

  // -- matching ------------------------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "'http://loinc.org', 'http://loinc.org', true",
    "'http://loinc.org', 'HTTP://LOINC.ORG', true",
    "'http://loinc.org', 'http://loinc.org/vs', false",
    "'http://loinc.org*', 'http://loinc.org/vs', true",
    "'*loinc*', 'http://loinc.org/vs', true",
    "'http://*/ValueSet/*', 'http://example.org/ValueSet/x', true",
    "'http://*/ValueSet/*', 'http://example.org/CodeSystem/x', false",
    "'*', '', true",
    "'a*b*c', 'abc', true",
    "'a*b*c', 'axxbxxbxxc', true",
    "'a*b*c', 'axxbxx', false",
    "'', 'a', false"
  })
  void wildcards(String specifier, String actual, boolean matches) {
    assertEquals(matches, RulesDrivenPolicyAdvisor.wildcardMatches(specifier, actual, false));
  }

  // -- rules that are refused ----------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {
    "slice (path=Patient.name): check ~ Unknown kind of rule 'slice'",
    "element (path=Patient.name) cardinality ~ expected ':' before the options",
    "element (path=Patient.name: cardinality ~ are not closed with ')'",
    "element (path): cardinality ~ expected {name}={value}",
    "element (path=): cardinality ~ the filter 'path' has no value",
    "element (path=...): cardinality ~ the path '...' is not valid",
    "element (path=Patient.name, path=Patient.address): cardinality ~ the filter 'path' is repeated",
    "element (url=http://example.org): cardinality ~ unknown filter 'url'", // a filter for another kind of rule
    "element (id=\"Patient.name): cardinality ~ unterminated quoted value",
    "element (path=Patient.name): warning ~ unknown option 'warning'", // an option for another kind of rule
    "resource: global ~ unknown option 'global'",
    "reference (key=dom-6): exists ~ unknown filter 'key'",
    "contained (system=http://loinc.org): valid ~ unknown filter 'system'",
    "invariant (key=dom-6): skip ~ unknown option 'skip'",
    "special (rule=CODESYSTEM_*): ignore ~ unknown option 'ignore'",
    // a value that a filter can never have
    "contained (kind=bundle): type ~ unknown value 'bundle' for the filter 'kind'",
    "reference (destination=extern): ~ unknown value 'extern' for the filter 'destination'",
    "coded (binding=primry): ~ unknown value 'primry' for the filter 'binding'",
    "coded (kind=strong): ~ unknown value 'strong' for the filter 'kind'",
    "special (rule=CODESYSTEM_METADATA): ~ unknown value 'CODESYSTEM_METADATA' for the filter 'rule'"
  })
  void aRuleThatCannotBeUsedIsRefused(String test) {
    String line = test.substring(0, test.indexOf(" ~ "));
    String reason = test.substring(test.indexOf(" ~ ") + 3);
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> text("# a comment", line));
    assertTrue(e.getMessage().startsWith("Error in advisor file test.txt at line 2: "), e.getMessage());
    assertTrue(e.getMessage().contains(reason), e.getMessage());
  }

  @ParameterizedTest
  @ValueSource(strings = {
    "{ \"rules\" : [ \"element\" ] } ~ a rule must be an object",
    "{ \"rules\" : [ { \"options\" : [] } ] } ~ a rule must have a type",
    "{ \"rules\" : [ { \"type\" : \"slice\" } ] } ~ Unknown kind of rule 'slice'",
    "{ \"rules\" : [ { \"type\" : \"element\", \"filters\" : { \"path\" : \"Patient\" } } ] } ~ the filters of the element rule must be an array",
    "{ \"rules\" : [ { \"type\" : \"element\", \"filters\" : [ \"path=Patient\" ] } ] } ~ must be an object with a name and a value",
    "{ \"rules\" : [ { \"type\" : \"element\", \"filters\" : [ { \"name\" : \"path\" } ] } ] } ~ the filter 'path' has no value",
    "{ \"rules\" : [ { \"type\" : \"element\", \"filters\" : [ { \"name\" : \"url\", \"value\" : \"x\" } ] } ] } ~ unknown filter 'url'",
    "{ \"rules\" : [ { \"type\" : \"element\", \"filters\" : [ { \"name\" : \"path\", \"values\" : \"x\" } ] } ] } ~ unknown property 'values' in a filter",
    "{ \"rules\" : [ { \"type\" : \"element\", \"options\" : \"cardinality\" } ] } ~ the options of the element rule must be an array",
    "{ \"rules\" : [ { \"type\" : \"element\", \"options\" : [ \"warning\" ] } ] } ~ unknown option 'warning'",
    "{ \"rules\" : [ { \"type\" : \"element\", \"options\" : [ 1 ] } ] } ~ unknown option 'null'",
    // a property that is misspelt would otherwise be ignored, and the rule would do something else
    "{ \"rules\" : [ { \"type\" : \"element\", \"filter\" : [ { \"name\" : \"path\", \"value\" : \"Patient.name\" } ], \"options\" : [ \"cardinality\" ] } ] } ~ unknown property 'filter' in a rule",
    "{ \"rules\" : [ { \"type\" : \"element\", \"option\" : [ \"cardinality\" ] } ] } ~ unknown property 'option' in a rule",
    "{ \"rules\" : [ { \"type\" : \"contained\", \"filters\" : [ { \"name\" : \"kind\", \"value\" : \"bundle\" } ] } ] } ~ unknown value 'bundle' for the filter 'kind'"
  })
  void aJsonRuleThatCannotBeUsedIsRefused(String test) {
    String json = test.substring(0, test.indexOf(" ~ "));
    String reason = test.substring(test.indexOf(" ~ ") + 3);
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> new JsonDrivenPolicyAdvisor(base(), "test.json", json));
    assertTrue(e.getMessage().startsWith("Error in advisor file test.json at rules[0]: "), e.getMessage());
    assertTrue(e.getMessage().contains(reason), e.getMessage());
  }

  @ParameterizedTest
  @ValueSource(strings = {
    "{ \"rules\" : { \"type\" : \"resource\", \"options\" : [ \"base\" ] } } ~ Error in advisor file test.json: 'rules' must be an array",
    "{ \"suppress\" : \"MSG_DEPRECATED\" } ~ Error in advisor file test.json: 'suppress' must be an array",
    "{ \"suppress\" : [ 1 ] } ~ Error in advisor file test.json at suppress[0]: a message to suppress must be a string",
    "{ \"rule\" : [ { \"type\" : \"resource\" } ] } ~ Error in advisor file test.json: unknown property 'rule' in the advisor file"
  })
  void aJsonFileThatCannotBeUsedIsRefused(String test) {
    String json = test.substring(0, test.indexOf(" ~ "));
    String reason = test.substring(test.indexOf(" ~ ") + 3);
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> new JsonDrivenPolicyAdvisor(base(), "test.json", json));
    assertTrue(e.getMessage().startsWith(reason), e.getMessage());
  }

  @Test
  void aJsonFileCanHaveComments() throws IOException {
    RulesDrivenPolicyAdvisor j = new JsonDrivenPolicyAdvisor(base(), "test.json",
        "{\n  // why this file exists\n  \"comment\" : \"and a comment property\",\n  \"rules\" : [ { \"type\" : \"element\", \"comment\" : \"nothing is checked\" } ]\n}");
    assertEquals(EnumSet.noneOf(ElementValidationAction.class), j.policyForElement(null, null, null, ed("Patient.active"), "Patient.active"));
  }

  @Test
  void aRuleWithNoFiltersAndNoOptionsIsAccepted() throws IOException {
    RulesDrivenPolicyAdvisor a = text("resource:", "element () : # nothing", "coded( ):", "special:");
    assertEquals(EnumSet.noneOf(ResourceValidationAction.class), a.policyForResource(null, null, sd(PROFILE, "1.0.0", "Patient"), "Patient"));
    assertEquals(EnumSet.noneOf(ElementValidationAction.class), a.policyForElement(null, null, null, ed("Patient.active"), "Patient.active"));
    assertEquals(EnumSet.noneOf(CodedContentValidationAction.class), a.policyForCodedContent(null, null, "Patient.language", ed("Patient.language", "code"), null, BindingKind.PRIMARY, null, null, systems()));
    assertEquals(SpecialValidationAction.IGNORE_RULE, a.policyForSpecialValidation(null, null, null, SpecialValidationRule.VALUESET_METADATA_CHECKS, "ValueSet", null, null));

    RulesDrivenPolicyAdvisor j = new JsonDrivenPolicyAdvisor(base(), "test.json", "{ \"rules\" : [ { \"type\" : \"element\" } ] }");
    assertEquals(EnumSet.noneOf(ElementValidationAction.class), j.policyForElement(null, null, null, ed("Patient.active"), "Patient.active"));
  }
}
