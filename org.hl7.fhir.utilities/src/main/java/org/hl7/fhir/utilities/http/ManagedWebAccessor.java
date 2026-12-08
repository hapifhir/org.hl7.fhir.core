package org.hl7.fhir.utilities.http;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Manages access via a simple HTTP client for making requests to a server with no FHIR-specific code.
 */
public class ManagedWebAccessor extends ManagedWebAccessorBase<ManagedWebAccessor> {

  /** Retry count for the underlying client; null leaves {@link ManagedHTTPClient}'s default. */
  private Integer retries;

  private boolean followRedirects = true;

  private SSLSocketFactory sslSocketFactory;
  private X509TrustManager trustManager;

  public ManagedWebAccessor(Iterable<String> serverTypes, String userAgent, IHTTPAuthenticationProvider httpAuthHeaderProvider) {
    super(serverTypes, userAgent, httpAuthHeaderProvider);
  }

  /**
   * Overrides how many times the underlying client retries an unsuccessful response. Use 0 for a
   * request that must not be repeated - e.g. one carrying credentials, where a retry re-sends them
   * and an error response is usually permanent rather than transient.
   * Only applies under {@link ManagedWebAccess.WebAccessPolicy#DIRECT}.
   */
  public ManagedWebAccessor withRetries(int retries) {
    this.retries = retries;
    return this;
  }

  /**
   * Returns a 3xx response to the caller rather than following it. Use for a request whose body
   * carries a credential: following a redirect would re-send the body to the redirect target.
   * Only applies under {@link ManagedWebAccess.WebAccessPolicy#DIRECT}.
   */
  public ManagedWebAccessor withoutRedirects() {
    this.followRedirects = false;
    return this;
  }

  /**
   * Replaces the platform's TLS trust for requests made by this accessor. Intended for tests,
   * which need to reach an https server presenting a self-signed certificate; nothing at runtime
   * calls it. Only applies under {@link ManagedWebAccess.WebAccessPolicy#DIRECT}.
   */
  ManagedWebAccessor withTrust(SSLSocketFactory sslSocketFactory, X509TrustManager trustManager) {
    this.sslSocketFactory = sslSocketFactory;
    this.trustManager = trustManager;
    return this;
  }

  private Map<String, String> newHeaders(String urlString) throws IOException {
    URL url = URI.create(urlString).toURL();
    Map<String, String> headers = new HashMap<>(this.getHeaders());
    if (this.getHttpAuthHeaderProvider().canProvideHeaders(url)) {
      headers.putAll(this.getHttpAuthHeaderProvider().getHeaders(url));
    }
    if (getUserAgent() != null) {
      headers.put("User-Agent", getUserAgent());
    }
    return headers;
  }

  private ManagedHTTPClient setupManagedHTTPClient(String url) throws IOException {
    if (!ManagedWebAccess.inAllowedPaths(url)) {
      throw new IOException("The pathname '"+url+"' cannot be accessed by policy");
    }
    ManagedHTTPClient.ManagedHTTPClientBuilder builder = ManagedHTTPClient.builder();

    builder.authProvider(getHttpAuthHeaderProvider())
      .ssrfProtectionEnabled(isSSRFProtectionEnabled());

    if (retries != null) {
      builder.retries(retries);
      // Zero retries means the request must be sent at most once - so OkHttp must not silently
      // re-send it after a connection failure either.
      builder.retryOnConnectionFailure(retries > 0);
    }
    builder.followRedirects(followRedirects);
    builder.sslSocketFactory(sslSocketFactory).trustManager(trustManager);

    List<HTTPHeader> headers = new ArrayList<>();

    for (Map.Entry<String, String> entry : this.getHeaders().entrySet()) {
      headers.add(new HTTPHeader(entry.getKey(), entry.getValue()));
    }

    if (getUserAgent() != null) {
      headers.add(new HTTPHeader("User-Agent", getUserAgent()));
    }
    builder.headers(headers);
    return builder.build();
  }

  public HTTPResult get(String url) throws IOException {
    return get(url, null);
  }

  public HTTPResult get(String url, String accept) throws IOException {
    return switch (ManagedWebAccess.getAccessPolicy()) {
      case DIRECT -> setupManagedHTTPClient(url).get(url, accept);
      case MANAGED -> ManagedWebAccess.getAccessor().get(getServerTypes(), url, accept, newHeaders(url));
      case PROHIBITED -> throw new IOException("Access to the internet is not allowed by local security policy");
      default -> throw new IOException("Internal Error");
    };
  }

  public HTTPResult post(String url, byte[] content, String contentType) throws IOException {
    return post(url, content, contentType, null);
  }

  public HTTPResult post(String url, byte[] content, String contentType, String accept) throws IOException {
    return switch (ManagedWebAccess.getAccessPolicy()) {
      case DIRECT -> setupManagedHTTPClient(url).post(url, contentType, content, accept);
      case MANAGED -> ManagedWebAccess.getAccessor().post(getServerTypes(), url, content, contentType, accept, newHeaders(url));
      case PROHIBITED -> throw new IOException("Access to the internet is not allowed by local security policy");
      default -> throw new IOException("Internal Error");
    };
  }

  public HTTPResult put(String url, byte[] content, String contentType) throws IOException {
    return put(url, content, contentType, null);
  }

  public HTTPResult put(String url, byte[] content, String contentType, String accept) throws IOException {
    return switch (ManagedWebAccess.getAccessPolicy()) {
      case DIRECT -> setupManagedHTTPClient(url).put(url, contentType, content, accept);
      case MANAGED -> ManagedWebAccess.getAccessor().put(getServerTypes(), url, content, contentType, accept, newHeaders(url));
      case PROHIBITED -> throw new IOException("Access to the internet is not allowed by local security policy");
      default -> throw new IOException("Internal Error");
    };
  }
}
