package org.hl7.fhir.validation.instance.type;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.ValidationEngine;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.tests.utilities.TestUtilities;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConceptMapValidatorTests {

  private static final String CS_URL = "http://example.org/CodeSystem/cs";
  private static final String SOURCE_VS = "http://example.org/ValueSet/source|1.0";
  private static final String TARGET_VS = "http://example.org/ValueSet/target|2.0";

  private static ValidationEngine engine;
  private static InstanceValidator validator;

  @BeforeAll
  static void setUpAll() throws Exception {
    engine = TestUtilities.getValidationEngineNoTxServer("hl7.fhir.r5.core#5.0.0", "5.0.0");
    JsonParser parser = new JsonParser(ModelContext.fullCoreContext());
    engine.getContext().cacheResource(parser.parse("{\"resourceType\":\"CodeSystem\",\"url\":\"" + CS_URL + "\",\"version\":\"1.0\","
        + "\"status\":\"active\",\"content\":\"complete\",\"concept\":[{\"code\":\"in\"},{\"code\":\"out\"}]}"));
    for (String vs : new String[] {SOURCE_VS, TARGET_VS}) {
      String[] urlAndVersion = vs.split("\\|");
      engine.getContext().cacheResource(parser.parse("{\"resourceType\":\"ValueSet\",\"url\":\"" + urlAndVersion[0] + "\",\"version\":\"" + urlAndVersion[1] + "\","
          + "\"status\":\"active\",\"compose\":{\"include\":[{\"system\":\"" + CS_URL + "\",\"concept\":[{\"code\":\"in\"}]}]}}"));
    }
    validator = engine.getValidator(FhirFormat.JSON);
  }

  @AfterAll
  static void tearDownAll() {
    validator = null;
    engine = null;
  }

  @Test
  void codeOutsideScopeNamesTheScopeValueSet() {
    String cm = "{\"resourceType\":\"ConceptMap\",\"url\":\"http://example.org/ConceptMap/cm\",\"status\":\"draft\","
        + "\"sourceScopeCanonical\":\"" + SOURCE_VS + "\",\"targetScopeCanonical\":\"" + TARGET_VS + "\","
        + "\"group\":[{\"source\":\"" + CS_URL + "|1.0\",\"target\":\"" + CS_URL + "|1.0\","
        + "\"element\":[{\"code\":\"out\",\"target\":[{\"code\":\"out\",\"relationship\":\"equivalent\"}]}]}]}";
    List<ValidationMessage> messages = new ArrayList<>();
    validator.validate(null, messages, new ByteArrayInputStream(cm.getBytes(StandardCharsets.UTF_8)), FhirFormat.JSON);

    assertMessageNames(messages, I18nConstants.CONCEPTMAP_GROUP_SOURCE_CODE_INVALID_VS, SOURCE_VS);
    assertMessageNames(messages, I18nConstants.CONCEPTMAP_GROUP_TARGET_CODE_INVALID_VS, TARGET_VS);
  }

  private static void assertMessageNames(List<ValidationMessage> messages, String id, String vs) {
    List<ValidationMessage> found = messages.stream().filter(m -> id.equals(m.getMessageId())).collect(Collectors.toList());
    assertEquals(1, found.size(), "Expected one " + id + " in " + messages);
    assertTrue(found.get(0).getMessage().endsWith("in the value set " + vs), found.get(0).getMessage());
  }
}
