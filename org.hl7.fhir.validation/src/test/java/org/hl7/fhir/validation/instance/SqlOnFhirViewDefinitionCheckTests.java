package org.hl7.fhir.validation.instance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.json.model.JsonArray;
import org.hl7.fhir.utilities.json.model.JsonElement;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.ValidationEngine;
import org.hl7.fhir.validation.tests.utilities.TestUtilities;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The SQL on FHIR check of InstanceValidator.checkSpecials(), for instances of the ViewDefinition logical model
 * (http://hl7.org/fhir/uv/sql-on-fhir/StructureDefinition/ViewDefinition). It works on a copy of the parser's
 * JSON, which must keep the locations that the check reports its issues at.
 */
class SqlOnFhirViewDefinitionCheckTests {

  private static final String LOGICAL_URL = "http://hl7.org/fhir/uv/sql-on-fhir/StructureDefinition/ViewDefinition";
  private static final String UNKNOWN_RESOURCE = "The resource 'NotAResource' is not a valid resource type";

  private static ValidationEngine engine;
  private static InstanceValidator validator;
  private static StructureDefinition logicalModel;

  @BeforeAll
  static void setUpAll() throws Exception {
    engine = TestUtilities.getValidationEngineNoTxServer("hl7.fhir.r5.core#5.0.0", "5.0.0");
    // no published package has the logical model any more (3.0.0-ballot makes ViewDefinition a resource), so
    // it is made from the resource definition. Its type is its URL, as in the logical model, so the instances
    // aren't of type 'ViewDefinition' and don't go to ViewDefinitionValidator
    NpmPackage npm = new FilesystemPackageCacheManager.Builder().build()
      .loadPackage("hl7.fhir.uv.sql-on-fhir#3.0.0-ballot");
    logicalModel = (StructureDefinition) new JsonParser(ModelContext.fullCoreContext())
      .parse(npm.loadResource("StructureDefinition-ViewDefinition.json"));
    String resourceUrl = logicalModel.getUrl();
    for (ElementDefinition ed : logicalModel.getSnapshot().getElementList()) {
      if (ed.hasContentReference() && ed.getContentReference().startsWith(resourceUrl + "#")) {
        ed.setContentReference(ed.getContentReference().substring(resourceUrl.length()));
      }
    }
    logicalModel.setUrl(LOGICAL_URL);
    logicalModel.setKind(StructureDefinitionKind.LOGICAL);
    logicalModel.setType(LOGICAL_URL);
    engine.getContext().cacheResource(logicalModel);
    validator = engine.getValidator(FhirFormat.JSON);
  }

  @AfterAll
  static void tearDownAll() {
    validator = null;
    engine = null;
    logicalModel = null;
  }

  private static String view(String resource) {
    return "{\n"
      + "  \"name\": \"vt_test\",\n"
      + "  \"status\": \"active\",\n"
      + "  \"resource\": \"" + resource + "\",\n"
      + "  \"select\": [ { \"column\": [ { \"name\": \"id\", \"path\": \"id\" } ] } ]\n"
      + "}";
  }

  private static Element validate(String json, List<ValidationMessage> messages) {
    return validator.validate(null, messages, new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)),
      FhirFormat.JSON, List.of(logicalModel));
  }

  private static List<ValidationMessage> unknownResource(List<ValidationMessage> messages) {
    return messages.stream().filter(m -> m.getMessage().contains(UNKNOWN_RESOURCE)).collect(Collectors.toList());
  }

  private static String describe(List<ValidationMessage> messages) {
    return messages.stream().map(m -> m.getLevel() + " " + m.getLocation() + ": " + m.getMessage()).collect(Collectors.joining("\n"));
  }

  @Test
  void validViewDefinitionHasNoIssueFromTheCheck() {
    List<ValidationMessage> messages = new ArrayList<>();
    validate(view("Patient"), messages);
    assertTrue(unknownResource(messages).isEmpty(), () -> describe(messages));
  }

  @Test
  void invalidViewDefinitionReportsItsIssues() {
    List<ValidationMessage> messages = new ArrayList<>();
    validate(view("NotAResource"), messages);
    List<ValidationMessage> found = unknownResource(messages);
    assertEquals(1, found.size(), () -> describe(messages));
    assertEquals(ValidationMessage.IssueSeverity.ERROR, found.get(0).getLevel());
    // at the location of 'resource' in the source
    assertEquals(4, found.get(0).getLine(), () -> describe(found));
    assertTrue(found.get(0).getCol() > 1, () -> describe(found));
  }

  /** the parser accepts duplicate property names (and reports them), and so must the copy for the check */
  @Test
  void invalidViewDefinitionWithDuplicatePropertyReportsItsIssues() {
    List<ValidationMessage> messages = new ArrayList<>();
    validate(view("NotAResource").replace("\"status\": \"active\",", "\"status\": \"active\", \"status\": \"draft\","), messages);
    assertEquals(1, unknownResource(messages).size(), () -> describe(messages));
  }

  /**
   * ValidationEngine.fetch() returns copies of an element, which share the parser's JSON. The check gives the
   * same issues for each copy, and doesn't change the shared JSON
   */
  @Test
  void invalidViewDefinitionCopiesReportTheirIssues() {
    List<ValidationMessage> direct = new ArrayList<>();
    Element original = validate(view("NotAResource"), direct);
    assertNotNull(original);
    JsonObject shared = (JsonObject) original.getNativeObject();
    assertFalse(shared.hasUserData(UserDataNames.db_columns), "the check works on its own copy of the JSON");

    for (int i = 0; i < 2; i++) {
      Element copy = original.copy(Base.COPY_ALL);
      copy.numberChildren();
      assertSame(shared, copy.getNativeObject());
      List<ValidationMessage> messages = new ArrayList<>();
      validator.validate(null, messages, null, copy, List.of(logicalModel));
      List<ValidationMessage> found = unknownResource(messages);
      assertEquals(1, found.size(), () -> describe(messages));
      assertEquals(unknownResource(direct).get(0).getLine(), found.get(0).getLine());
      assertEquals(unknownResource(direct).get(0).getCol(), found.get(0).getCol());
      assertFalse(shared.hasUserData(UserDataNames.db_columns), "the check works on its own copy of the JSON");
    }
  }

  @Test
  void copyKeepsLocationsAndDuplicates() throws Exception {
    JsonObject source = org.hl7.fhir.utilities.json.parser.JsonParser.parseObject(
      "{\n  \"a\": [ { \"b\": 1 }, \"c\" ],\n  \"a\": true\n}", true, true);
    JsonObject copy = (JsonObject) InstanceValidator.copyJsonForViewDefinitionCheck(source);

    assertNotSame(source, copy);
    assertEquals(source.toString(), copy.toString());
    assertEquals(2, copy.getProperties().size());
    assertSameLocations(source, copy);
  }

  private static void assertSameLocations(JsonElement source, JsonElement copy) {
    assertNotNull(copy.getStart());
    assertEquals(source.getStart().toString(), copy.getStart().toString());
    assertEquals(String.valueOf(source.getEnd()), String.valueOf(copy.getEnd()));
    if (source instanceof JsonObject) {
      for (int i = 0; i < ((JsonObject) source).getProperties().size(); i++) {
        assertSameLocations(((JsonObject) source).getProperties().get(i).getValue(), ((JsonObject) copy).getProperties().get(i).getValue());
      }
    } else if (source instanceof JsonArray) {
      for (int i = 0; i < ((JsonArray) source).size(); i++) {
        assertSameLocations(((JsonArray) source).get(i), ((JsonArray) copy).get(i));
      }
    }
  }
}
