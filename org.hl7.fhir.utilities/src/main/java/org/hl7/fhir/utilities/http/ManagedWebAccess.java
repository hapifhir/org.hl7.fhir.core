package org.hl7.fhir.utilities.http;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.
  
  Redistribution and use in source and binary forms, with or without modification, 
  are permitted provided that the following conditions are met:
    
   * Redistributions of source code must retain the above copyright notice, this 
     list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above copyright notice, 
     this list of conditions and the following disclaimer in the documentation 
     and/or other materials provided with the distribution.
   * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.
  
  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
  POSSIBILITY OF SUCH DAMAGE.
  
 */



import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.*;
import java.util.function.BinaryOperator;

import lombok.Getter;

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.utilities.VersionUtil;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.hl7.fhir.utilities.settings.FhirSettingsPOJO;
import org.hl7.fhir.utilities.settings.ServerDetailsPOJO;

import static org.hl7.fhir.utilities.Utilities.existsInList;

/**
 * see security.md - manages web access by the FHIR HAPI Core library
 * <p/>
 * By using accessPolicy, allowedDomains and accessor, a host java application can control 
 * whether this library has direct access to the web (and which domains it is allowed to access),
 * or whether the host application provides controlled access, or whether no access is allowed at all
 * (in which case other information providers need to be provided).
 * <p/>
 * Web access with these managed features is provided through the following four methods:
 * <ul>
 *   <li>{@link #accessor(Iterable)}</li>
 *   <li>{@link #accessor(Iterable, IHTTPAuthenticationProvider)}</li>
 *   <li>{@link #fhirAccessor()}</li>
 *   <li>{@link #fhirAccessor(IHTTPAuthenticationProvider)}</li>
 * </ul>
 * @author Grahame
 *
 */
@Slf4j
public class ManagedWebAccess {

  public interface IWebAccessor {
    HTTPResult get(Iterable<String> serverTypes, String url, String accept, Map<String, String> headers) throws IOException;
    HTTPResult post(Iterable<String> serverTypes, String url, byte[] bytes, String contentType, String accept, Map<String, String> headers) throws IOException;
    HTTPResult put(Iterable<String> serverTypes, String url, byte[] bytes, String contentType, String accept, Map<String, String> headers) throws IOException;
  }

  public interface IFhirWebAccessor {
    HTTPResult httpCall(HTTPRequest httpRequest);
  }

  public enum WebAccessPolicy {
    DIRECT, // access to the web with using policies set via FhirSettings
    MANAGED, // no access except by the IWebAccessor
    PROHIBITED, // no access at all to the web
  }

  @Getter
  private static volatile WebAccessPolicy accessPolicy = WebAccessPolicy.DIRECT; // for legacy reasons

  @Getter
  private static volatile boolean ssrfProtectionEnabled = true;

  //TODO get this from fhir settings
  private static List<String> allowedDomains = new ArrayList<>();
  @Getter
  private static IWebAccessor accessor;

  @Getter
  private static IFhirWebAccessor fhirWebAccessor;

  /**
   * What the library calls itself when the tool using it hasn't said what it is. Package servers
   * and terminology servers see this, with the fhir-core version after it.
   */
  public static final String DEFAULT_USER_AGENT = "hapi-fhir-tooling-client";

  /**
   * Always ends with the fhir-core version (see {@link VersionUtil#toolingUserAgent(String)}), so
   * a server log can tell which tool, and which release of this library, made the request.
   */
  @Getter
  private static volatile String userAgent = VersionUtil.toolingUserAgent(DEFAULT_USER_AGENT);

  // the server details in use. Replaced, never changed, by the (synchronized) methods that set them, so a reader
  // always sees a whole list
  private static volatile List<ServerDetailsPOJO> serverDetailsList;
  private static volatile IHTTPAuthenticationProvider defaultAuthenticationProvider;

  /**
   * Fetches and caches the tokens for the {@code oauth_client_credentials} servers in use. Replaced whenever
   * settings are loaded, so tokens minted under the previous settings don't outlive them: a rotated or revoked
   * client secret takes effect on reload, not when the old token happens to expire. Kept when server details are
   * only added to (see {@link #prependServerDetails(ServerDetailsPOJO)}), so the other servers keep their tokens.
   */
  private static volatile HTTPTokenManager tokenManager = new HTTPTokenManager();

  /**
   * @param accessPolicy the global policy for accessing web resources.
   */
  public static void setAccessPolicy(WebAccessPolicy accessPolicy) {
    ManagedWebAccess.accessPolicy = accessPolicy;
  }

  /**
   * This globally turns off the following:
   *  * requiring all web access to be via https protocol
   *  * preventing access to private and non-public servers
   * WARNING: By default this is TRUE. Only set to FALSE if no untrusted party can influence any of the content being processed, or the validator runs where internal network access poses no risk.
   * @param ssrfProtectionEnabled whether to enable ssrf protection
   */
  public static void setSsrfProtectionEnabled(boolean ssrfProtectionEnabled) {
    if (!ssrfProtectionEnabled) {
      log.warn("SSRF protection is disabled. Content being validated (including packages and other dependencies) can direct the validator to fetch URLs of the content's choosing, including internal network addresses. Only run in this mode if no untrusted party can influence any of the content being processed, or the validator runs where internal network access poses no risk.");
    }
    ManagedWebAccess.ssrfProtectionEnabled = ssrfProtectionEnabled;
  }

  static boolean inAllowedPaths(String pathname) {
    if (allowedDomains.isEmpty()) {
      return true;
    }
    for (String s : allowedDomains) {
      if (pathname.startsWith(s)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Say what the tool is (fhir/validator/6.9.12, say), for every web request made through this
   * class, including package downloads. The fhir-core version is added to it. Loading settings
   * doesn't change it.
   *
   * @param userAgent what the tool is, or null to go back to {@link #DEFAULT_USER_AGENT}
   */
  public static void setUserAgent(String userAgent) {
    ManagedWebAccess.userAgent = VersionUtil.toolingUserAgent(userAgent == null || userAgent.trim().isEmpty() ? DEFAULT_USER_AGENT : userAgent);
  }

  /**
   * Get an accessor for non-FHIR web servers. This web accessor will use the server settings in fhir-settings.json to
   * manage authentication.
   *
   * @param serverTypes server types to be considered by a client
   * @return a web accessor
   */
  public static ManagedWebAccessor accessor(Iterable<String> serverTypes) {
    return new ManagedWebAccessor(serverTypes, userAgent, defaultAuthenticationProvider);
  }

  /**
   * Get an accessor for non-FHIR web servers. This web accessor will only use the provided authenticationProvider to
   * manage authentication. If you need to combine your own authentication provider with the server settings in
   * fhir-settings.json, consider using {@link HTTPAuthenticationProviderChain} to chain your
   * implementation with {@link ServerDetailsPOJOHTTPAuthProvider}
   *
   * @param serverTypes server types to be considered by a client
   * @param authenticationProvider provides necessary headers for authenticating http requests
   * @return a web accessor
   */
  public static ManagedWebAccessor accessor(Iterable<String> serverTypes, IHTTPAuthenticationProvider authenticationProvider) {
    return new ManagedWebAccessor(serverTypes, userAgent, authenticationProvider);
  }

  /**
   * Get an accessor for FHIR servers. This accessor will use the server settings in fhir-settings.json to manage
   * authentication.
   *
   * @return a FHIR accessor
   */
  public static ManagedFhirWebAccessor fhirAccessor() {
    return new ManagedFhirWebAccessor(userAgent, defaultAuthenticationProvider);
  }

  /**
   * Get an accessor for FHIR servers. This web accessor will only use the provided authenticationProvider to
   * manage authentication. If you need to combine your own authentication provider with the server settings in
   * fhir-settings.json, consider using {@link HTTPAuthenticationProviderChain} to chain your
   * implementation with {@link ServerDetailsPOJOHTTPAuthProvider}
   *
   * @param authenticationProvider provides necessary headers for authenticating http requests
   * @return a FHIR accessor
   */
  public static ManagedFhirWebAccessor fhirAccessor(IHTTPAuthenticationProvider authenticationProvider) {
    return new ManagedFhirWebAccessor(userAgent, authenticationProvider);
  }

  public static HTTPResult get(Iterable<String> serverTypes, String url) throws IOException {
    return accessor(serverTypes).get(url);
  }

  public static HTTPResult get(Iterable<String> serverTypes, String url, String accept) throws IOException {
    return accessor(serverTypes).get(url, accept);
  }

  public static HTTPResult post(Iterable<String> serverTypes, String url, byte[] content, String contentType, String accept) throws IOException {
    return accessor(serverTypes).post(url, content, contentType, accept);
  }

  public static HTTPResult put(Iterable<String> serverTypes, String url, byte[] content, String contentType, String accept) throws IOException {
    return accessor(serverTypes).put(url, content, contentType, accept);
  }

  public static HTTPResult httpCall(HTTPRequest httpRequest) throws IOException {
    return fhirAccessor().httpCall(httpRequest);
  }

  /**
   * Loads settings from {@link FhirSettings} alone.
   */
  public static void loadFromFHIRSettings() {
    applySettings(FhirSettings.getFhirSettingsPOJO());
  }

  /**
   * Loads settings from {@link FhirSettings}, combined with the given {@code overrides} using
   * {@link FhirSettingsPOJO#DEFAULT_COMBINATION_LOGIC} (i.e. {@code overrides} takes precedence over
   * {@link FhirSettings} for any non-null scalar field, and its {@code servers} and {@code certificateSources}
   * are appended to those from {@link FhirSettings}).
   * <p/>
   * The servers in {@code overrides} don't take precedence: the details used for a request are the first whose url
   * matches it, so a server from {@link FhirSettings} with a matching url is used instead. To put server details ahead
   * of those in use, see {@link #prependServerDetails(ServerDetailsPOJO)}.
   *
   * @param overrides a {@link FhirSettingsPOJO} to combine with the settings from {@link FhirSettings}
   */
  public static void loadFromFHIRSettings(FhirSettingsPOJO overrides) {
    loadFromFHIRSettings(FhirSettingsPOJO.DEFAULT_COMBINATION_LOGIC, overrides);
  }

  /**
   * Loads settings from {@link FhirSettings}, combined with the given {@code overrides} using the given
   * {@code combinationLogic}.
   *
   * @param combinationLogic a function that takes the settings from {@link FhirSettings} and {@code overrides}
   *                          and returns the combined result
   * @param overrides        a {@link FhirSettingsPOJO} to combine with the settings from {@link FhirSettings}
   */
  public static void loadFromFHIRSettings(BinaryOperator<FhirSettingsPOJO> combinationLogic, FhirSettingsPOJO overrides) {
    applySettings(FhirSettings.getFhirSettingsPOJO().combineWith(combinationLogic, overrides));
  }

  /**
   * Loads settings from the given {@link FhirSettingsPOJO} alone, ignoring {@link FhirSettings}.
   *
   * @param settings the {@link FhirSettingsPOJO} to load settings from
   */
  public static void loadFromSettings(FhirSettingsPOJO settings) {
    applySettings(settings);
  }

  /**
   * As {@link #loadFromSettings(FhirSettingsPOJO)}, with the token manager that will serve the
   * settings' {@code oauth_client_credentials} servers supplied by the caller. For tests.
   */
  static void loadFromSettings(FhirSettingsPOJO settings, HTTPTokenManager tokenManager) {
    applySettings(settings, tokenManager);
  }

  /**
   * Puts the given server details ahead of all the server details in use, so they take precedence over the
   * servers from fhir-settings.json and from earlier calls. No other setting changes.
   * <p/>
   * <b>Warning:</b> this changes global state. {@code ManagedWebAccess} is static, so the details apply to every
   * request made through it after this call, from any thread and any code in the same JVM, not only the caller's.
   * Accessors obtained before the call keep the server details they were created with. An {@code allowHttp}
   * setting in the details applies at once, to every accessor.
   * <p/>
   * Use it for a credential that a tool is given while it runs, rather than one stored in fhir-settings.json. For
   * example, the IG Publisher sends tx.fhir.org a token for an IG that is allowed to send code systems the server
   * already supports.
   * <p/>
   * The details used for a request are the first whose url matches it: the same scheme, host and port, and a path
   * that starts with the url's path. Those details decide the credentials, and also whether the request may use plain
   * HTTP or reach a private network. Set {@code allowHttp} and {@code allowPrivateNetwork} here as well if the server
   * needs them, because these details hide any other details for the same server.
   * <p/>
   * Any details already in use with the same url and type are removed, so calling this again for a server and type
   * replaces the details given before. Loading the settings again, with any of the {@code loadFrom...} methods,
   * replaces all the server details, including the ones given here, so call this after loading them.
   *
   * @param details the server's details and how to authenticate to it.
   *   The details are copied, so changing this object afterwards has no effect.
   * @throws IllegalArgumentException if {@code details} is null, the url isn't an absolute http or https url, or the
   *   authentication type is missing, unknown, or lacks what it needs (a token, an apikey, a username and
   *   password, or usable oauthClientCredentials). Details like that would match nothing, or break every request
   *   they match.
   */
  public static synchronized void prependServerDetails(ServerDetailsPOJO details) {
    checkServerDetails(details);
    List<ServerDetailsPOJO> list = new ArrayList<>();
    list.add(details.copy());
    if (serverDetailsList != null) {
      for (ServerDetailsPOJO d : serverDetailsList) {
        if (!(details.getUrl().equals(d.getUrl()) && Objects.equals(d.getType(), details.getType()))) {
          list.add(d);
        }
      }
    }
    useServerDetails(list);
  }

  private static void checkServerDetails(ServerDetailsPOJO details) {
    if (details == null) {
      throw new IllegalArgumentException("No server details");
    }
    String url = details.getUrl();
    try {
      URI uri = new URI(url);
      if (!existsInList(uri.getScheme(), "http", "https") || uri.getHost() == null) {
        throw new IllegalArgumentException("The server url '" + url + "' is not an absolute http or https url");
      }
      uri.toURL();
    } catch (URISyntaxException | java.net.MalformedURLException | NullPointerException e) {
      throw new IllegalArgumentException("The server url '" + url + "' is not a valid url: " + e.getMessage());
    }
    String auth = details.getAuthenticationType();
    if (auth == null) {
      throw new IllegalArgumentException("The server details for " + url + " have no authentication type");
    }
    switch (auth) {
      case "token":
        require(details.getToken(), "token", url);
        break;
      case "apikey":
        require(details.getApikey(), "apikey", url);
        break;
      case "basic":
        require(details.getUsername(), "username", url);
        require(details.getPassword(), "password", url);
        break;
      case "oauth_client_credentials":
        try {
          FhirSettings.checkValidity(details.getOauthClientCredentials());
        } catch (IllegalArgumentException e) {
          throw new IllegalArgumentException("The server details for " + url + " use oauth_client_credentials but " + e.getMessage());
        }
        break;
      case "none":
        break;
      default:
        throw new IllegalArgumentException("The server details for " + url + " have an unknown authentication type '" + auth + "'");
    }
  }

  private static void require(String value, String name, String url) {
    if (value == null || value.trim().isEmpty()) {
      throw new IllegalArgumentException("The server details for " + url + " have no " + name);
    }
  }

  private static void applySettings(FhirSettingsPOJO settings) {
    applySettings(settings, new HTTPTokenManager());
  }

  private static synchronized void applySettings(FhirSettingsPOJO settings, HTTPTokenManager tokenManager) {
    ManagedWebAccess.tokenManager = tokenManager;
    setAccessPolicy(settings.getProhibitNetworkAccess() != null && settings.getProhibitNetworkAccess() ? WebAccessPolicy.PROHIBITED : WebAccessPolicy.DIRECT);
    setSsrfProtectionEnabled(settings.getSsrfProtectionEnabled() == null || settings.getSsrfProtectionEnabled());
    useServerDetails(new ArrayList<>(settings.getServers() == null ? Collections.emptyList() : settings.getServers()));
  }

  /** called holding the lock */
  private static void useServerDetails(List<ServerDetailsPOJO> list) {
    serverDetailsList = list;
    defaultAuthenticationProvider = new ServerDetailsPOJOHTTPAuthProvider(list, tokenManager);
  }

  /**
   * Returns a secure https url for the provided url unless a matching URL is included in fhir-settings.json
   *
   * @param url an http or https url
   * @return an https url
   */
  public static String makeSecureRef(String url) {
    if (url == null || !url.startsWith("http://") || isDefinedInSettings(url)) {
      return url;
    } else {
      return url.replace("http://", "https://");
    }
  }

  private static boolean isDefinedInSettings(String url) {
    URI uri;
    try {
      uri = new URI(url);
      
      // Check if this URL matches a configured server with allowHttp: true
      // This allows HTTP for trusted internal servers (e.g., Docker service names)
      if (serverDetailsList != null) {
        for (ServerDetailsPOJO server : serverDetailsList) {
          if (server.getAllowHttp() != null && server.getAllowHttp() && server.getUrl() != null && !server.getUrl().isEmpty()) {
            // Match if the URL starts with the configured server URL

            if (ManagedWebAccessUtils.urlMatchesOrigin(url, server.getUrl())) {
              return true;
            }
          }
        }
      }
      
      // Fall back to hardcoded local addresses
      return existsInList(uri.getHost(), "localhost", "local.fhir.org", "127.0.0.1", "[::1]") || (uri.getHost() != null && uri.getHost().endsWith(".localhost"));
    } catch (URISyntaxException e) {
      return false;
    }
  }
}