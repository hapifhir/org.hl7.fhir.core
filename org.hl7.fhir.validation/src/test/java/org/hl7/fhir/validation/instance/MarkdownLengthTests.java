package org.hl7.fhir.validation.instance;

import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.ValidatorSession;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarkdownLengthTests {

  @ParameterizedTest
  @CsvSource({
    "1048576, 0",
    "1048577, 1",
  })
  void testMarkdownHasTheLengthLimitOfString(int length, int errorCount) {
    String json = "{\"resourceType\":\"CodeSystem\",\"status\":\"draft\",\"content\":\"not-present\",\"description\":\""
      + "a".repeat(length) + "\"}";
    InstanceValidator validator = new InstanceValidator(TestingUtilities.getSharedWorkerContext(), null, null);
    List<ValidationMessage> messages = new ArrayList<>();

    validator.validate(new ValidationFrame(new ValidatorSession(), messages),
      new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), FhirFormat.JSON);

    assertEquals(errorCount, messages.stream()
      .filter(m -> I18nConstants.TYPE_SPECIFIC_CHECKS_DT_STRING_LENGTH.equals(m.getMessageId()))
      .count());
  }
}
