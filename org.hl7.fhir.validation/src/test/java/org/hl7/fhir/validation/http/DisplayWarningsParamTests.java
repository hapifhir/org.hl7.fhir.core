package org.hl7.fhir.validation.http;

import org.hl7.fhir.validation.service.model.InstanceValidatorParameters;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * displayWarnings on /validateResource: whether a wrong display is a warning rather than an error, for this request.
 * Without it, the server's own setting (-display-issues-are-warnings) applies
 */
class DisplayWarningsParamTests {

  private final ValidateResourceHTTPHandler handler = new ValidateResourceHTTPHandler(null, null);

  @Test
  void displayWarningsTrue() {
    assertEquals(Boolean.TRUE, handler.getInstanceValidatorParameters("displayWarnings=true").getDisplayWarnings());
  }

  @Test
  void displayWarningsFalse() {
    assertEquals(Boolean.FALSE, handler.getInstanceValidatorParameters("displayWarnings=false").getDisplayWarnings());
  }

  @Test
  void displayWarningsNotGivenLeavesItToTheServer() {
    assertNull(handler.getInstanceValidatorParameters("resourceIdRule=required").getDisplayWarnings());
    assertNull(handler.getInstanceValidatorParameters(null).getDisplayWarnings());
  }

  @Test
  void displayWarningsIsCopiedAndCompared() {
    InstanceValidatorParameters params = new InstanceValidatorParameters().setDisplayWarnings(true);
    assertEquals(params, new InstanceValidatorParameters(params));
    assertNotEquals(params, new InstanceValidatorParameters());
    assertNotEquals(params, new InstanceValidatorParameters().setDisplayWarnings(false));
  }
}
