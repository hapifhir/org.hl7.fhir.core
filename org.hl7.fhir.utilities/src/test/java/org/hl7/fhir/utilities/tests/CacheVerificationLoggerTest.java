package org.hl7.fhir.utilities.tests;

import org.hl7.fhir.utilities.ToolingClientLogger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * What the cache verification logger prints about an unexpected request ends up in build logs: it uses the same masking
 * as the terminology logs (ToolingClientLogger.presentHeader), so credentials aren't echoed
 */
class CacheVerificationLoggerTest {

  @Test
  void testCredentialsAreRedacted() {
    assertEquals("Api-Key: xxxxxxxxxxxxxxxx", ToolingClientLogger.presentHeader("Api-Key: 1950c95d9a3e"));
    assertEquals("Authorization: xxxxxxxxxxxxxxxx", ToolingClientLogger.presentHeader("Authorization: Bearer abc"));
    assertEquals("X-Auth-Token: xxxxxxxxxxxxxxxx", ToolingClientLogger.presentHeader("X-Auth-Token: abc"));
  }

  @Test
  void testOtherHeadersAreUnchanged() {
    assertEquals("Accept: application/fhir+json; fhirVersion=4.0", ToolingClientLogger.presentHeader("Accept: application/fhir+json; fhirVersion=4.0"));
    assertEquals("no colon here", ToolingClientLogger.presentHeader("no colon here"));
  }
}
