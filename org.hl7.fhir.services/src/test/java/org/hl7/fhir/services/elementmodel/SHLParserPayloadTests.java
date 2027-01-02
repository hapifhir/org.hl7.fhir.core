package org.hl7.fhir.services.elementmodel;

import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.ParserBase.ValidationPolicy;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/**
 * The v of a SMART Health Link payload: the specification has it as a number (an integer, "v":1), optional, 1 if
 * it's there.
 *
 * The payloads here have no key, so that nothing is fetched: that's an error too, which is not what's looked at
 */
class SHLParserPayloadTests {

  private static List<String> messagesAboutV(String payload) throws Exception {
    SHLParser parser = new SHLParser(mock(IWorkerContext.class));
    parser.setupValidation(ValidationPolicy.EVERYTHING);
    String link = "shlink:/" + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    List<String> res = new ArrayList<>();
    for (ValidatedFragment fragment : parser.parse(new ByteArrayInputStream(link.getBytes(StandardCharsets.UTF_8)))) {
      for (ValidationMessage vm : fragment.getErrors()) {
        if ("shl.v".equals(vm.getLocation())) {
          res.add(vm.getMessage());
        }
      }
    }
    return res;
  }

  @ParameterizedTest
  @CsvSource(delimiter = ';', value = {
    "{\"url\":\"https://example.org/shl/x\",\"v\":1};",
    "{\"url\":\"https://example.org/shl/x\"};",
    "{\"url\":\"https://example.org/shl/x\",\"v\":\"1\"};v must be a number",
    "{\"url\":\"https://example.org/shl/x\",\"v\":true};v must be a number",
    "{\"url\":\"https://example.org/shl/x\",\"v\":2};if present, v must be 1",
    "{\"url\":\"https://example.org/shl/x\",\"v\":1.5};if present, v must be 1"
  })
  void theVersionIsTheNumberOne(String payload, String expected) throws Exception {
    assertEquals(expected == null ? List.of() : List.of(expected), messagesAboutV(payload));
  }
}
