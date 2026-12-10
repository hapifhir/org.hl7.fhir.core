package org.hl7.fhir.utilities.http;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;

import org.hl7.fhir.utilities.VersionUtil;
import org.hl7.fhir.utilities.settings.FhirSettingsPOJO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Package servers need to be able to tell which tool, and which fhir-core release, is downloading
 * from them: every request made through ManagedWebAccess says what the tool is, then fhir-core/{version}.
 */
class ManagedWebAccessUserAgentTest {

  private static final String CORE = "fhir-core/" + VersionUtil.getVersion();

  @AfterEach
  void reset() {
    ManagedWebAccess.setUserAgent(null);
  }

  /** Loads the default settings, ignoring fhir-settings.json */
  private static void loadDefaultSettings() {
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder().build());
  }

  @Test
  void toolNameGetsTheCoreVersion() {
    ManagedWebAccess.setUserAgent("fhir/validator/1.2.3");
    assertEquals("fhir/validator/1.2.3 " + CORE, ManagedWebAccess.getUserAgent());
  }

  @Test
  void noToolNameMeansTheDefault() {
    ManagedWebAccess.setUserAgent(null);
    assertEquals(ManagedWebAccess.DEFAULT_USER_AGENT + " " + CORE, ManagedWebAccess.getUserAgent());
    ManagedWebAccess.setUserAgent("  ");
    assertEquals(ManagedWebAccess.DEFAULT_USER_AGENT + " " + CORE, ManagedWebAccess.getUserAgent());
  }

  @Test
  void loadingSettingsKeepsTheToolName() {
    ManagedWebAccess.setUserAgent("fhir/publisher/2.0.0");
    loadDefaultSettings();
    assertEquals("fhir/publisher/2.0.0 " + CORE, ManagedWebAccess.getUserAgent());
  }

  @Test
  void accessorsUseIt() {
    ManagedWebAccess.setUserAgent("fhir/validator/1.2.3");
    assertEquals("fhir/validator/1.2.3 " + CORE, ManagedWebAccess.accessor(Arrays.asList("web")).getUserAgent());
  }
}
