package org.hl7.fhir.validation.tests;

import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.validation.BaseValidator;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.ValidatorSession;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.instance.type.StructureMapValidator;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.instance.utils.ValidationContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Target variables whose type the validator can't determine, here because cast() into a choice element doesn't give one
 */
class StructureMapUntypedVariableTests {

  private static final String FML = """
    map "http://example.org/StructureMap/UntypedVariable" = "UntypedVariable"

    uses "http://hl7.org/fhir/StructureDefinition/Patient" alias Patient as source
    uses "http://hl7.org/fhir/StructureDefinition/Patient" alias PatientOut as target
    uses "http://hl7.org/fhir/StructureDefinition/Extension" alias Ext as target

    let nm = 'text';

    group UntypedVariable(source src : Patient, target tgt : PatientOut) {
      src.birthDate as b -> tgt.deceased = cast(b, 'dateTime') as dd then {
        %s
      } "castDeceased";
    }

    group SetUrl(source s : date, target t : Ext) {
      s -> t.url = 'http://example.org/ext' "url";
    }
    """;

  /** the map reported in https://github.com/hapifhir/org.hl7.fhir.core/issues/2934, as an R4 resource */
  private static final String REPORTED_MAP_R4 = """
    {
      "resourceType": "StructureMap",
      "url": "http://example.org/StructureMap/Repro2",
      "name": "Repro2",
      "status": "draft",
      "structure": [
        {"url": "http://hl7.org/fhir/StructureDefinition/Patient", "mode": "source", "alias": "Patient"},
        {"url": "http://hl7.org/fhir/StructureDefinition/Patient", "mode": "target", "alias": "PatientOut"}
      ],
      "group": [{
        "name": "Repro2",
        "typeMode": "none",
        "input": [
          {"name": "src", "type": "Patient", "mode": "source"},
          {"name": "tgt", "type": "PatientOut", "mode": "target"}
        ],
        "rule": [{
          "name": "castDeceased",
          "source": [{"context": "src", "element": "birthDate", "variable": "b"}],
          "target": [{
            "context": "tgt", "contextType": "variable", "element": "deceased", "variable": "dd",
            "transform": "cast", "parameter": [{"valueId": "b"}, {"valueString": "dateTime"}]
          }],
          "rule": [{
            "name": "ext",
            "source": [{"context": "b"}],
            "target": [{"context": "dd", "contextType": "variable", "element": "extension", "variable": "ext"}],
            "rule": [{
              "name": "url",
              "source": [{"context": "b"}],
              "target": [{
                "context": "ext", "contextType": "variable", "element": "url",
                "transform": "copy", "parameter": [{"valueString": "http://example.org/ext"}]
              }]
            }]
          }]
        }]
      }]
    }
    """;

  private static SimpleWorkerContext context;
  private static SimpleWorkerContext contextR4;

  @BeforeAll
  static void setUp() throws Exception {
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
    context = TestingUtilities.getWorkerContext(pcm.loadPackage("hl7.fhir.r5.core", "5.0.0"));
    contextR4 = TestingUtilities.getWorkerContext(pcm.loadPackage("hl7.fhir.r4.core", "4.0.1"));
    contextR4.setExpansionParameters(new Parameters());
  }

  @Test
  void testVariableFromUntypedContextIsKnownInNestedRules() throws Exception {
    assertEquals(List.of(), validate("b -> dd.extension as ext then { b -> ext.url = 'http://example.org/ext' \"url\"; } \"ext\";"));
  }

  @Test
  void testReportedMapOnR4() throws Exception {
    List<ValidationMessage> messages = new ArrayList<>();

    new InstanceValidator(contextR4, null, null).validate(new ValidationFrame(new ValidatorSession(), messages),
        new ByteArrayInputStream(REPORTED_MAP_R4.getBytes(StandardCharsets.UTF_8)), FhirFormat.JSON);

    assertEquals(List.of(), errors(messages), messages.toString());
  }

  @Test
  void testVariableFromUntypedContextCanBePassedToGroup() throws Exception {
    assertEquals(List.of(), validate("b -> dd.extension as ext then SetUrl(b, ext) \"ext\";"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"evaluate(ext, url)", "evaluate(ext, $this.url)", "evaluate(dd, toString())"})
  void testUntypedVariableAsEvaluateContext(String transform) throws Exception {
    assertEquals(List.of(), validate("b -> dd.extension as ext then { b -> tgt.language = " + transform + " \"language\"; } \"ext\";"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"evaluate(n, family)", "evaluate(b, %n.family)"})
  void testSourceVariableIsUsedWhenTargetHasTheSameName(String transform) throws Exception {
    assertEquals(List.of(), validate("src.name as n -> dd.extension as n then { n -> tgt.language = " + transform + " \"language\"; } \"name\";"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"evaluate(nm, family)", "evaluate(b, %nm.family)"})
  void testTargetVariableIsUsedWhenConstantHasTheSameName(String transform) throws Exception {
    assertEquals(List.of(), validate("b -> tgt.name as nm then { b -> tgt.language = " + transform + " \"language\"; } \"name\";"));
  }

  @Test
  void testExpressionIsNotCheckedAgainstConstantWithTheSameName() throws Exception {
    assertEquals(List.of(I18nConstants.SM_TARGET_TRANSFORM_EXPRESSION_ERROR),
        validate("b -> tgt.name as nm then { b -> tgt.language = evaluate(nm, $this.length()) \"language\"; } \"name\";"));
  }

  @Test
  void testInvalidVariableNameIsReportedForUntypedContext() throws Exception {
    assertEquals(List.of(I18nConstants.SM_NAME_INVALID), validate("b -> dd.extension as bad_name \"ext\";"));
  }

  @Test
  void testUndeclaredVariableIsStillReported() throws Exception {
    assertEquals(List.of(I18nConstants.SM_TARGET_CONTEXT_UNKNOWN), validate("b -> other.url = 'http://example.org/ext' \"url\";"));
  }

  /** the message ids of the errors reported for the map with this rule nested in the cast rule */
  private List<String> validate(String rule) throws Exception {
    Element map = Manager.parseSingle(context, new ByteArrayInputStream(FML.formatted(rule).getBytes(StandardCharsets.UTF_8)), FhirFormat.FML);
    FHIRPathEngine engine = new InstanceValidator(context, null, null).getFHIRPathEngine(); // resolves %variables
    StructureMapValidator validator = new StructureMapValidator(new BaseValidator(context, null), engine,
        new ProfileUtilities(context, new ArrayList<>(), null, engine));
    List<ValidationMessage> messages = new ArrayList<>();

    boolean ok = validator.validateStructureMap(new ValidationContext(new ValidationFrame(new ValidatorSession(), messages)),
        messages, map, new NodeStack(context));

    List<String> errors = errors(messages);
    assertEquals(errors.isEmpty(), ok, messages.toString());
    return errors;
  }

  private List<String> errors(List<ValidationMessage> messages) {
    return messages.stream().filter(m -> m.getLevel() == IssueSeverity.ERROR).map(ValidationMessage::getMessageId).toList();
  }
}
