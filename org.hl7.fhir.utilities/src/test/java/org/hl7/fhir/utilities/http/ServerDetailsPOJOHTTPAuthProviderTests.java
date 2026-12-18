package org.hl7.fhir.utilities.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.List;
import java.util.Map;

import org.hl7.fhir.utilities.settings.ServerDetailsPOJO;
import org.junit.jupiter.api.Test;

class ServerDetailsPOJOHTTPAuthProviderTests {

  private static final String SERVER = "https://tx.example.org/r4";

  private ServerDetailsPOJOHTTPAuthProvider provider(ServerDetailsPOJO server) {
    return new ServerDetailsPOJOHTTPAuthProvider(List.of(server));
  }

  private URL url(String s) throws MalformedURLException {
    return new URL(s);
  }

  @Test
  void aUrlThatIsNotOneOfTheServersGetsNoHeaders() throws MalformedURLException {
    ServerDetailsPOJOHTTPAuthProvider p = provider(ServerDetailsPOJO.builder().url(SERVER).authenticationType("token").token("t").build());
    assertFalse(p.canProvideHeaders(url("https://other.example.org/r4/metadata")));
    assertTrue(p.getHeaders(url("https://other.example.org/r4/metadata")).isEmpty());
  }

  @Test
  void aTokenIsSentAsABearerToken() throws MalformedURLException {
    ServerDetailsPOJOHTTPAuthProvider p = provider(ServerDetailsPOJO.builder().url(SERVER).authenticationType("Token").token("t").build());
    assertEquals(Map.of("Authorization", "Bearer t"), p.getHeaders(url(SERVER + "/metadata")));
  }

  @Test
  void anUnknownAuthenticationTypeIsNoAuthentication() throws MalformedURLException {
    ServerDetailsPOJO server = ServerDetailsPOJO.builder().url(SERVER).authenticationType("oauth").token("t").headers(Map.of("X-Test", "1")).build();
    assertEquals(HTTPAuthenticationMode.NONE, ServerDetailsPOJOHTTPAuthProvider.getHTTPAuthenticationMode(server));
    ServerDetailsPOJOHTTPAuthProvider p = provider(server);
    // asked for every request: the same answer each time, with the server's own headers and no credentials
    assertEquals(Map.of("X-Test", "1"), p.getHeaders(url(SERVER + "/metadata")));
    assertEquals(Map.of("X-Test", "1"), p.getHeaders(url(SERVER + "/metadata")));
  }

  @Test
  void credentialsWithNoAuthenticationTypeAreNotUsed() throws MalformedURLException {
    // (there's a warning in the log about it, once)
    ServerDetailsPOJO server = ServerDetailsPOJO.builder().url(SERVER).token("t").build();
    assertEquals(HTTPAuthenticationMode.NONE, ServerDetailsPOJOHTTPAuthProvider.getHTTPAuthenticationMode(server));
    ServerDetailsPOJOHTTPAuthProvider p = provider(server);
    assertTrue(p.getHeaders(url(SERVER + "/metadata")).isEmpty());
    assertTrue(p.getHeaders(url(SERVER + "/metadata")).isEmpty());
  }

  @Test
  void noServerDetailsIsNoAuthentication() {
    assertEquals(HTTPAuthenticationMode.NONE, ServerDetailsPOJOHTTPAuthProvider.getHTTPAuthenticationMode(null));
  }
}
