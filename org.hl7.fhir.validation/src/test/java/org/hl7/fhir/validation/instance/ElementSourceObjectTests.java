package org.hl7.fhir.validation.instance;

import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.ElementDefinition.ConstraintSeverity;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.JsonParser;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.validation.ValidatorSession;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.ValidationEngine;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.tests.utilities.TestUtilities;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An Element keeps the JSON it was parsed from only when the validator needs it: for a ViewDefinition whose definition
 * is a logical model, which is checked by the SQL on FHIR validator
 */
class ElementSourceObjectTests {

  private static ValidationEngine engine;

  @BeforeAll
  static void setUp() throws Exception {
    engine = TestUtilities.getValidationEngineNoTxServer("hl7.fhir.r5.core#5.0.0", "5.0.0");
    // as in the versions of SQL on FHIR where a ViewDefinition is a logical model, with just what the test uses
    StructureDefinition sd = new StructureDefinition();
    sd.setUrl(JsonParser.VIEW_DEFINITION_URL);
    sd.setName("ViewDefinition");
    sd.setStatus(PublicationStatus.ACTIVE);
    sd.setKind(StructureDefinitionKind.LOGICAL);
    sd.setAbstract(false);
    sd.setType(sd.getUrl());
    sd.setBaseDefinition("http://hl7.org/fhir/StructureDefinition/Base");
    sd.setDerivation(TypeDerivationRule.SPECIALIZATION);
    addElement(sd, "ViewDefinition", "*");
    addElement(sd, "ViewDefinition.resource", "1").addType().setCode("code");
    ElementDefinition identifier = addElement(sd, "ViewDefinition.identifier", "1");
    identifier.addType().setCode("Identifier");
    identifier.addConstraint().setKey("id-1").setSeverity(ConstraintSeverity.ERROR).setHuman("is an Identifier")
      .setExpression("conformsTo('http://hl7.org/fhir/StructureDefinition/Identifier')");
    sd.setGeneratedSnapshot(true);
    engine.getContext().cacheResource(sd);
  }

  private static ElementDefinition addElement(StructureDefinition sd, String path, String max) {
    ElementDefinition ed = sd.getSnapshot().addElement();
    ed.setId(path);
    ed.setPath(path);
    ed.setMin(0);
    ed.setMax(max);
    ed.getBase().setPath(path).setMin(0).setMax(max);
    return ed;
  }

  @Test
  void jsonResourceDoesNotKeepItsSource() throws Exception {
    Element bundle = parse("{\"resourceType\":\"Bundle\",\"type\":\"collection\",\"entry\":[{\"fullUrl\":\"http://example.org/Patient/1\","
      + "\"resource\":{\"resourceType\":\"Patient\",\"id\":\"1\",\"name\":[{\"family\":\"Test\"}]}}]}", FhirFormat.JSON);
    assertEquals("Test", bundle.getNamedChild("entry").getNamedChild("resource").getNamedChild("name").getChildValue("family"));
    assertNoSource(bundle);
  }

  @Test
  void xmlResourceDoesNotKeepItsSource() throws Exception {
    Element patient = parse("<Patient xmlns=\"http://hl7.org/fhir\"><id value=\"1\"/><text><status value=\"generated\"/>"
      + "<div xmlns=\"http://www.w3.org/1999/xhtml\">x</div></text><name><family value=\"Test\"/></name></Patient>", FhirFormat.XML);
    assertEquals("Test", patient.getNamedChild("name").getChildValue("family"));
    assertNoSource(patient);
  }

  @Test
  void logicalViewDefinitionIsStillChecked() throws Exception {
    String json = "{\"resourceType\":\"ViewDefinition\",\"resource\":\"NotAResource\"}";
    assertInstanceOf(JsonObject.class, parse(json, FhirFormat.JSON).getNativeObject());

    List<ValidationMessage> messages = validate(json);
    assertTrue(messages.stream().anyMatch(m -> m.getMessage().contains("NotAResource")), () -> "not checked: " + messages);
  }

  @Test
  void elementInALogicalViewDefinitionIsNotCheckedAsAViewDefinition() throws Exception {
    // conformsTo() in id-1 validates the identifier by itself
    String json = "{\"resourceType\":\"ViewDefinition\",\"resource\":\"Patient\",\"identifier\":{\"system\":\"urn:ietf:rfc:3986\",\"value\":\"urn:oid:2.16.840.1.113883.4.642\"}}";
    assertNoSource(parse(json, FhirFormat.JSON).getNamedChild("identifier"));

    List<ValidationMessage> messages = validate(json);
    assertTrue(messages.stream().noneMatch(m -> m.getMessage().contains("id-1")), () -> "identifier doesn't conform: " + messages);
  }

  @Test
  void logicalViewDefinitionInABundleKeepsItsSource() throws Exception {
    Element bundle = parse("{\"resourceType\":\"Bundle\",\"type\":\"collection\",\"entry\":[{\"resource\":{\"resourceType\":\""
      + JsonParser.VIEW_DEFINITION_URL + "\",\"resource\":\"Patient\"}}]}", FhirFormat.JSON);
    assertNull(bundle.getNativeObject());
    assertInstanceOf(JsonObject.class, bundle.getNamedChild("entry").getNamedChild("resource").getNativeObject());
  }

  private static Element parse(String source, FhirFormat format) throws Exception {
    return Manager.parseSingle(engine.getContext(), stream(source), format);
  }

  private static List<ValidationMessage> validate(String json) throws Exception {
    List<ValidationMessage> messages = new ArrayList<>();
    engine.getValidator(FhirFormat.JSON).validate(new ValidationFrame(engine.getValidatorSettings(), new ValidatorSession(), messages), stream(json), FhirFormat.JSON);
    return messages;
  }

  private static InputStream stream(String source) {
    return new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8));
  }

  private static void assertNoSource(Element element) {
    assertNull(element.getNativeObject(), element.getPath());
    for (Element child : element.getChildList()) {
      assertNoSource(child);
    }
  }
}
