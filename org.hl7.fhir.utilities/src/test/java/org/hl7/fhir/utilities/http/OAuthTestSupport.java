package org.hl7.fhir.utilities.http;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.function.LongSupplier;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import org.hl7.fhir.utilities.settings.OAuthClientCredentialsPOJO;
import org.hl7.fhir.utilities.settings.ServerDetailsPOJO;

/**
 * Shared scaffolding for OAuth client_credentials tests.
 * <p>
 * Token endpoints must use https, so tests run them on a {@link MockWebServer} serving a
 * self-signed certificate. {@link #tokenManager()} and {@link #provider} build the token manager
 * and auth provider with that certificate trusted, so nothing global needs setting or resetting.
 */
final class OAuthTestSupport {

  private static final HeldCertificate LOCALHOST_CERTIFICATE = buildLocalhostCertificate();

  private static final HandshakeCertificates SERVER_CERTIFICATES = new HandshakeCertificates.Builder()
    .heldCertificate(LOCALHOST_CERTIFICATE)
    .build();

  private static final HandshakeCertificates CLIENT_CERTIFICATES = new HandshakeCertificates.Builder()
    .addTrustedCertificate(LOCALHOST_CERTIFICATE.certificate())
    .addPlatformTrustedCertificates()
    .build();

  private OAuthTestSupport() {}

  private static HeldCertificate buildLocalhostCertificate() {
    try {
      // MockWebServer.url() uses the canonical name of the loopback address it binds to
      String canonical = InetAddress.getByName("localhost").getCanonicalHostName();
      return new HeldCertificate.Builder()
        .addSubjectAlternativeName("localhost")
        .addSubjectAlternativeName(canonical)
        .addSubjectAlternativeName("127.0.0.1")
        .build();
    } catch (UnknownHostException e) {
      throw new IllegalStateException(e);
    }
  }

  static MockWebServer startHttpsServer() throws IOException {
    MockWebServer server = new MockWebServer();
    server.useHttps(SERVER_CERTIFICATES.sslSocketFactory(), false);
    server.start();
    return server;
  }

  /** A token manager that trusts the certificate served by {@link #startHttpsServer()}. */
  static HTTPTokenManager tokenManager() {
    return tokenManager(System::nanoTime);
  }

  /** As {@link #tokenManager()}, measuring token expiry with the given clock. */
  static HTTPTokenManager tokenManager(LongSupplier nanoClock) {
    return new HTTPTokenManager(nanoClock, CLIENT_CERTIFICATES.sslSocketFactory(), CLIENT_CERTIFICATES.trustManager());
  }

  /** An auth provider for {@code servers} with its own {@link #tokenManager()}. */
  static ServerDetailsPOJOHTTPAuthProvider provider(ServerDetailsPOJO... servers) {
    return new ServerDetailsPOJOHTTPAuthProvider(List.of(servers), tokenManager());
  }

  static OAuthClientCredentialsPOJO credentials(MockWebServer tokenServer, String clientId, String clientSecret) {
    return OAuthClientCredentialsPOJO.builder()
      .clientId(clientId)
      .clientSecret(clientSecret)
      .tokenEndpoint(tokenServer.url("/token").toString())
      .build();
  }

  /**
   * A server entry for {@code serverUrl} authenticated by the token endpoint on {@code tokenServer}.
   * The MockWebServers are plain http (the resource server) on a loopback address, so this sets
   * the same opt-ins any internal server would need.
   */
  static ServerDetailsPOJO clientCredentialsServer(String serverUrl, MockWebServer tokenServer,
                                                   String clientId, String clientSecret) {
    return ServerDetailsPOJO.builder()
      .url(serverUrl)
      .authenticationType("oauth_client_credentials")
      .type("fhir")
      .oauthClientCredentials(credentials(tokenServer, clientId, clientSecret))
      .allowHttp(true)
      .allowPrivateNetwork(true)
      .build();
  }

  static MockResponse tokenResponse(String accessToken, int expiresIn) {
    return new MockResponse()
      .setBody("{\"access_token\":\"" + accessToken + "\",\"token_type\":\"Bearer\",\"expires_in\":" + expiresIn + "}")
      .addHeader("Content-Type", "application/json")
      .setResponseCode(200);
  }
}
