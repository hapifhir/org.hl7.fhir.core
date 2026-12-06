package org.hl7.fhir.utilities.http;

import org.hl7.fhir.utilities.settings.FhirSettingsPOJO;
import org.hl7.fhir.utilities.settings.ServerDetailsPOJO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URL;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManagedWebAccessServerDetailsTests {

  @AfterEach
  void restore() {
    ManagedWebAccess.clearAddedServerDetails();
    ManagedWebAccess.loadFromFHIRSettings();
  }

  private static Map<String, String> headersFor(String url) throws Exception {
    return ManagedWebAccess.fhirAccessor().getHttpAuthHeaderProvider().getHeaders(new URL(url));
  }

  private static ServerDetailsPOJO token(String url, String token) {
    return ServerDetailsPOJO.builder().url(url).authenticationType("token").token(token).build();
  }

  @Test
  void addedServerDetailsComeFirstAndLeaveTheOtherSettings() throws Exception {
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder()
      .ssrfProtectionEnabled(false)
      .servers(List.of(token("https://tx.example.org", "from-settings"), token("https://other.example.org", "other")))
      .build());

    ManagedWebAccess.addServerDetails(token("https://tx.example.org", "given"));

    assertThat(headersFor("https://tx.example.org/r4/ValueSet/$expand")).containsEntry("Authorization", "Bearer given");
    assertThat(headersFor("https://other.example.org/x")).containsEntry("Authorization", "Bearer other");
    assertThat(ManagedWebAccess.isSsrfProtectionEnabled()).isFalse();
  }

  @Test
  void withNoSettingsLoaded() throws Exception {
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder().build());
    ManagedWebAccess.addServerDetails(token("https://tx.example.org", "given"));
    assertThat(headersFor("https://tx.example.org/r4/metadata")).containsEntry("Authorization", "Bearer given");
    assertThat(ManagedWebAccess.fhirAccessor().getHttpAuthHeaderProvider().canProvideHeaders(new URL("https://elsewhere.example.org/r4/metadata"))).isFalse();
  }

  @Test
  void addedDetailsSurviveLoadingTheSettings() throws Exception {
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder().build());
    ManagedWebAccess.addServerDetails(token("https://tx.example.org", "given"));
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder().servers(List.of(token("https://tx.example.org", "from-settings"))).build());
    assertThat(headersFor("https://tx.example.org/r4/metadata")).containsEntry("Authorization", "Bearer given");
    ManagedWebAccess.clearAddedServerDetails();
    assertThat(headersFor("https://tx.example.org/r4/metadata")).containsEntry("Authorization", "Bearer from-settings");
  }

  @Test
  void addingTheSameServerAgainReplacesIt() throws Exception {
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder().build());
    ManagedWebAccess.addServerDetails(token("https://tx.example.org", "first"));
    ManagedWebAccess.addServerDetails(token("https://tx.example.org", "second"));
    assertThat(headersFor("https://tx.example.org/r4/metadata")).containsEntry("Authorization", "Bearer second");
    ManagedWebAccess.clearAddedServerDetails();
    assertThat(ManagedWebAccess.fhirAccessor().getHttpAuthHeaderProvider().canProvideHeaders(new URL("https://tx.example.org/r4/metadata"))).isFalse();
  }

  @Test
  void badDetailsAreRefused() {
    assertThatThrownBy(() -> ManagedWebAccess.addServerDetails(null)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.addServerDetails(token(null, "t"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.addServerDetails(token("tx.example.org", "t"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.addServerDetails(token("https://tx example.org", "t"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.addServerDetails(token("ftp://tx.example.org", "t"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.addServerDetails(token("https://tx.example.org", " "))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.addServerDetails(ServerDetailsPOJO.builder().url("https://tx.example.org").build())).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.addServerDetails(ServerDetailsPOJO.builder().url("https://tx.example.org").authenticationType("basic").username("u").build())).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aBadUrlInTheSettingsDoesntBreakOtherRequests() throws Exception {
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder()
      .servers(List.of(token("https://bad host.example.org", "bad"), token("https://tx.example.org", "good")))
      .build());
    assertThat(headersFor("https://tx.example.org/r4/metadata")).containsEntry("Authorization", "Bearer good");
  }
}
