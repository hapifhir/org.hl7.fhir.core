package org.hl7.fhir.utilities.http;

import org.hl7.fhir.utilities.settings.FhirSettingsPOJO;
import org.hl7.fhir.utilities.settings.OAuthClientCredentialsPOJO;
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
    ManagedWebAccess.loadFromFHIRSettings();
  }

  /** Loads the default settings, ignoring fhir-settings.json */
  private static void loadDefaultSettings() {
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder().build());
  }

  private static Map<String, String> headersFor(String url) throws Exception {
    return ManagedWebAccess.fhirAccessor().getHttpAuthHeaderProvider().getHeaders(new URL(url));
  }

  private static ServerDetailsPOJO token(String url, String token) {
    return ServerDetailsPOJO.builder().url(url).authenticationType("token").token(token).build();
  }

  @Test
  void prependedServerDetailsComeFirstAndLeaveTheOtherSettings() throws Exception {
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder()
      .ssrfProtectionEnabled(false)
      .servers(List.of(token("https://tx.example.org", "from-settings"), token("https://other.example.org", "other")))
      .build());

    ManagedWebAccess.prependServerDetails(token("https://tx.example.org", "given"));

    assertThat(headersFor("https://tx.example.org/r4/ValueSet/$expand")).containsEntry("Authorization", "Bearer given");
    assertThat(headersFor("https://other.example.org/x")).containsEntry("Authorization", "Bearer other");
    assertThat(ManagedWebAccess.isSsrfProtectionEnabled()).isFalse();
  }

  @Test
  void withNoSettingsLoaded() throws Exception {
    loadDefaultSettings();
    ManagedWebAccess.prependServerDetails(token("https://tx.example.org", "given"));
    assertThat(headersFor("https://tx.example.org/r4/metadata")).containsEntry("Authorization", "Bearer given");
    assertThat(ManagedWebAccess.fhirAccessor().getHttpAuthHeaderProvider().canProvideHeaders(new URL("https://elsewhere.example.org/r4/metadata"))).isFalse();
  }

  @Test
  void loadingTheSettingsReplacesPrependedDetails() throws Exception {
    loadDefaultSettings();
    ManagedWebAccess.prependServerDetails(token("https://tx.example.org", "given"));
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder().servers(List.of(token("https://tx.example.org", "from-settings"))).build());
    assertThat(headersFor("https://tx.example.org/r4/metadata")).containsEntry("Authorization", "Bearer from-settings");
  }

  @Test
  void prependingTheSameServerAgainReplacesIt() throws Exception {
    loadDefaultSettings();
    ManagedWebAccess.prependServerDetails(token("https://tx.example.org", "first"));
    ManagedWebAccess.prependServerDetails(token("https://tx.example.org", "second"));
    assertThat(headersFor("https://tx.example.org/r4/metadata")).containsEntry("Authorization", "Bearer second");
    loadDefaultSettings();
    assertThat(ManagedWebAccess.fhirAccessor().getHttpAuthHeaderProvider().canProvideHeaders(new URL("https://tx.example.org/r4/metadata"))).isFalse();
  }

  @Test
  void badDetailsAreRefused() {
    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(null)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(token(null, "t"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(token("tx.example.org", "t"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(token("https://tx example.org", "t"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(token("ftp://tx.example.org", "t"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(token("https://tx.example.org", " "))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(ServerDetailsPOJO.builder().url("https://tx.example.org").build())).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(ServerDetailsPOJO.builder().url("https://tx.example.org").authenticationType("basic").username("u").build())).isInstanceOf(IllegalArgumentException.class);
  }

  private static ServerDetailsPOJO oauthClientCredentials(String url, OAuthClientCredentialsPOJO credentials) {
    return ServerDetailsPOJO.builder().url(url).authenticationType("oauth_client_credentials").oauthClientCredentials(credentials).build();
  }

  @Test
  void oauthClientCredentialsDetailsAreAcceptedOnlyWhenUsable() throws Exception {
    loadDefaultSettings();
    OAuthClientCredentialsPOJO credentials = OAuthClientCredentialsPOJO.builder()
      .clientId("client").clientSecret("secret").tokenEndpoint("https://auth.example.org/token").build();

    ManagedWebAccess.prependServerDetails(oauthClientCredentials("https://tx.example.org", credentials));
    assertThat(ManagedWebAccess.fhirAccessor().getHttpAuthHeaderProvider().canRefreshCredentials(new URL("https://tx.example.org/r4/metadata"))).isTrue();

    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(oauthClientCredentials("https://tx.example.org", null)))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("oauthClientCredentials");
    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(oauthClientCredentials("https://tx.example.org", credentials.toBuilder().clientSecret(" ").build())))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("clientSecret");
    assertThatThrownBy(() -> ManagedWebAccess.prependServerDetails(oauthClientCredentials("https://tx.example.org", credentials.toBuilder().tokenEndpoint("http://auth.example.org/token").build())))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("https");
  }

  @Test
  void aBadUrlInTheSettingsDoesntBreakOtherRequests() throws Exception {
    ManagedWebAccess.loadFromSettings(FhirSettingsPOJO.builder()
      .servers(List.of(token("https://bad host.example.org", "bad"), token("https://tx.example.org", "good")))
      .build());
    assertThat(headersFor("https://tx.example.org/r4/metadata")).containsEntry("Authorization", "Bearer good");
  }
}
