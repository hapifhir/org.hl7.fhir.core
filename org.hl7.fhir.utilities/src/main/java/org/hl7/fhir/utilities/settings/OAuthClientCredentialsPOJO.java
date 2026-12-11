package org.hl7.fhir.utilities.settings;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.ToString;
import lombok.extern.jackson.Jacksonized;

/**
 * Credentials for the OAuth 2.0 client_credentials grant (RFC 6749 §4.4), used by a
 * {@link ServerDetailsPOJO} whose {@code authenticationType} is {@code oauth_client_credentials}.
 * <pre>
 * "oauthClientCredentials" : {
 *   "clientId" : "...",
 *   "clientSecret" : "...",
 *   "tokenEndpoint" : "https://..."
 * }
 * </pre>
 * The token endpoint must use https: the client secret is sent to it in the request body, and
 * RFC 6749 §2.3.1 and §3.2 require TLS for client authentication at the token endpoint.
 */
@Data
@Builder(toBuilder = true)
@Jacksonized
@AllArgsConstructor
public class OAuthClientCredentialsPOJO {

  String clientId;

  @ToString.Exclude
  String clientSecret;

  String tokenEndpoint;
}
