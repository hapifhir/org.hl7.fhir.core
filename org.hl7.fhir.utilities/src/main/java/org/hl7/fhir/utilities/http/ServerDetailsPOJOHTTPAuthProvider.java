package org.hl7.fhir.utilities.http;

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.utilities.settings.ServerDetailsPOJO;

import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An {@link IHTTPAuthenticationProvider} implementation that provides authentication information for specific URLs by
 * performing a URL prefix match against an iterable collection of {@link ServerDetailsPOJO} objects. The information
 * for the first matching entry will be used.
 */
@Slf4j
public class ServerDetailsPOJOHTTPAuthProvider implements IHTTPAuthenticationProvider {

  // the servers (url|type) already warned about for an authentication type that isn't known
  private static final Set<String> WARNED_UNKNOWN_TYPES = ConcurrentHashMap.newKeySet();

  private final Iterable<ServerDetailsPOJO> servers;

  public ServerDetailsPOJOHTTPAuthProvider(final Iterable<ServerDetailsPOJO> servers) {
    this.servers = servers;
  }

  @Override
  public boolean isProtocolAllowed(URL url) {
    ServerDetailsPOJO serverDetails = getServerDetails(url);
    if (serverDetails == null) {
      return false;
    }
    if (url.getProtocol().equals("http")) {
      return Boolean.TRUE.equals(serverDetails.getAllowHttp());
    } else {
      return url.getProtocol().equals("https");
    }
  }

  @Override
  public boolean isPrivateNetworkAllowed(URL url) {
    ServerDetailsPOJO serverDetails = getServerDetails(url);
    return serverDetails != null && Boolean.TRUE.equals(serverDetails.getAllowPrivateNetwork());
  }

  @Override
  public boolean canProvideHeaders(URL url) {
    ServerDetailsPOJO serverDetails = getServerDetails(url);
    return serverDetails != null;
  }

  @Override
  public Map<String, String> getHeaders(URL url) {
    ServerDetailsPOJO serverDetails = getServerDetails(url);
    if (serverDetails == null) {
      return Collections.emptyMap(); // not one of the servers: nothing to add
    }
    HTTPAuthenticationMode authenticationMode = getHTTPAuthenticationMode(serverDetails);

    Map<String, String> headers = new HashMap<>();
    switch (authenticationMode) {
      case TOKEN -> {
        String providedToken = serverDetails.getToken();
        headers.put("Authorization", "Bearer " + providedToken);
      }
      case BASIC -> {
        byte[] encodedAuth = ManagedWebAccessUtils.getEncodedBasicAuth(serverDetails.getUsername(), serverDetails.getPassword());
        headers.put("Authorization", "Basic " + new String(encodedAuth));
      }
      case APIKEY -> {
        String providedAPIKey = serverDetails.getApikey();
        headers.put("Api-Key", providedAPIKey);
      }
      default -> { /* do nothing */ }

  }
  if (serverDetails.getHeaders() != null) {
    headers.putAll(serverDetails.getHeaders());
  }
    return headers;
  }

  /**
   * The authentication mode the server details ask for: basic, token or apikey (in any case). No type, or none, is
   * no authentication. So is a type that isn't known, with a warning in the log: requests to that server go without
   * credentials. There's a warning too when there's no type but the details have credentials (a token, an api key or
   * a username): they aren't used, and that's probably not what was meant. This is asked for every request, so each
   * warning is given once for each server and type
   */
  private static boolean hasCredentials(ServerDetailsPOJO serverDetails) {
    return serverDetails.getToken() != null || serverDetails.getApikey() != null || serverDetails.getUsername() != null;
  }

  public static HTTPAuthenticationMode getHTTPAuthenticationMode(ServerDetailsPOJO serverDetails) {
    String type = serverDetails == null ? null : serverDetails.getAuthenticationType();
    if (type == null || type.equalsIgnoreCase("none")) {
      if (type == null && serverDetails != null && hasCredentials(serverDetails) && WARNED_UNKNOWN_TYPES.add(serverDetails.getUrl() + "|")) {
        log.warn("The server details for {} have credentials but no authentication type: no authentication will be used", serverDetails.getUrl());
      }
      return HTTPAuthenticationMode.NONE;
    }
    if (type.equalsIgnoreCase("basic")) {
      return HTTPAuthenticationMode.BASIC;
    }
    if (type.equalsIgnoreCase("token")) {
      return HTTPAuthenticationMode.TOKEN;
    }
    if (type.equalsIgnoreCase("apikey")) {
      return HTTPAuthenticationMode.APIKEY;
    }
    if (WARNED_UNKNOWN_TYPES.add(serverDetails.getUrl() + "|" + type)) {
      log.warn("The server details for {} have an unknown authentication type '{}': no authentication will be used", serverDetails.getUrl(), type);
    }
    return HTTPAuthenticationMode.NONE;
  }

  /**
   * Returns the first {@link ServerDetailsPOJO} whose URL is a prefix of the given URL, or {@code null} if none match.
   * <p>
   * Note: this performs a linear scan on every call and is not optimized for frequent lookups. If performance
   * becomes a concern, consider caching the result or using a more efficient data structure.
   * @param url The URL to match against the servers list
   * @return the associated server details, or {@code null} if no match is found
   */
  private ServerDetailsPOJO getServerDetails(URL url) {
    return ManagedWebAccessUtils.getServer(url.toString(), servers);
  }
}
