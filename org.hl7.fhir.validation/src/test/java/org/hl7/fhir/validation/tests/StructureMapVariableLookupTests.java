package org.hl7.fhir.validation.tests;

import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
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

/** Which variable a name refers to when a source variable, a target variable or a constant share it */
class StructureMapVariableLookupTests {

  private static final String FML = """
    map "http://example.org/StructureMap/VariableLookup" = "VariableLookup"

    uses "http://hl7.org/fhir/StructureDefinition/Patient" alias Patient as source
    uses "http://hl7.org/fhir/StructureDefinition/Patient" alias PatientOut as target

    let nm = 'text';

    group VariableLookup(source src : Patient, target tgt : PatientOut) {
      src.birthDate as b -> tgt.deceased = cast(b, 'dateTime') as dd then {
        %s
      } "castDeceased";
    }
    """;

  private static SimpleWorkerContext context;

  @BeforeAll
  static void setUp() {
    context = TestingUtilities.getSharedWorkerContext("5.0.0");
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

  /** the message ids of the errors reported for the map with this rule nested in the cast rule */
  private List<String> validate(String rule) throws Exception {
    Element map = Manager.parseSingle(context, new ByteArrayInputStream(FML.formatted(rule).getBytes(StandardCharsets.UTF_8)), FhirFormat.FML);
    FHIRPathEngine engine = new InstanceValidator(context, null, null).getFHIRPathEngine(); // resolves %variables
    StructureMapValidator validator = new StructureMapValidator(new BaseValidator(context, null), engine,
        new ProfileUtilities(context, new ArrayList<>(), null, engine));
    List<ValidationMessage> messages = new ArrayList<>();

    boolean ok = validator.validateStructureMap(new ValidationContext(new ValidationFrame(new ValidatorSession(), messages)),
        messages, map, new NodeStack(context));

    List<String> errors = messages.stream().filter(m -> m.getLevel() == IssueSeverity.ERROR).map(ValidationMessage::getMessageId).toList();
    assertEquals(errors.isEmpty(), ok, messages.toString());
    return errors;
  }
}
