package org.hl7.fhir.utilities.settings;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

@Slf4j
public class FhirSettings {

  
  public static final String FHIR_SETTINGS_PATH = "fhir.settings.path";
  private static String explicitFilePath = null;
  private static Boolean prohibitNetworkAccess;

  public static void setExplicitFilePath(String explicitFilePath) {
    if (instance != null) {
      throw new IllegalStateException("Attempted to set explicitFilePath after FhirSettings has already been initialized with path: " + instance.filePath);
    }
    if (FhirSettings.explicitFilePath != null) {
      throw new IllegalStateException("Attempted to set explicitFilePath to " + explicitFilePath + " when already set to " + FhirSettings.explicitFilePath);
    }
    FhirSettings.explicitFilePath = explicitFilePath;
  }
  private final FhirSettingsPOJO fhirSettingsPOJO;

  public static String getFilePath() {
    getInstance();
    return instance.filePath;
  }

  public static FhirSettingsPOJO getFhirSettingsPOJO() {
    getInstance();
    return instance.fhirSettingsPOJO.copy();
  }

  final String filePath;
  private FhirSettings(FhirSettingsPOJO fhirSettingsPOJO, String filePath) {
    this.fhirSettingsPOJO = fhirSettingsPOJO;
    this.filePath = filePath;
  }

  public static String getApiKey(String key) {
    getInstance();
    return instance.fhirSettingsPOJO.getApiKeys() != null
      ? instance.fhirSettingsPOJO.getApiKeys().get(key)
      : null;
  }

  public static boolean hasApiKey(String key) {
    getInstance();
    return instance.fhirSettingsPOJO.getApiKeys() != null && instance.fhirSettingsPOJO.getApiKeys().get(key) != null;
  }

  public static String getNpmPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getNpmPath();
  }

  public static boolean hasNpmPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getNpmPath() != null;
  }
  public static boolean hasRubyPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getRubyPath() != null;
  }

  public static String getRubyPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getRubyPath();
  }

  public static String getGemPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getGemPath();
  }

  public static boolean hasFhirTestCasesPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getFhirTestCasesPath() != null;
  }

  public static String getFhirTestCasesPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getFhirTestCasesPath();
  }

  public static boolean hasDiffToolPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getDiffToolPath() != null;
  }

  public static String getDiffToolPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getDiffToolPath();
  }

  public static boolean hasTempPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getTempPath() != null;
  }

  public static String getTempPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getTempPath();
  }

  public static boolean hasTestIGsPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getTestIgsPath() != null;
  }

  public static String getTestIgsPath() {
    getInstance();
    return instance.fhirSettingsPOJO.getTestIgsPath();
  }

  public static boolean hasPackageSigningKey() {
    getInstance();
    return instance.fhirSettingsPOJO.getPackageSigningKey() != null;
  }

  /** The path of the key NPM packages are signed with (see NpmPackageSigner), or null */
  public static String getPackageSigningKey() {
    getInstance();
    return instance.fhirSettingsPOJO.getPackageSigningKey();
  }

  public static boolean hasProhibitNetworkAccess() {
    if (prohibitNetworkAccess != null) {
      return true;
    }
    getInstance();
    return instance.fhirSettingsPOJO.getProhibitNetworkAccess() != null;
  }

  public static boolean isProhibitNetworkAccess() {
    if (prohibitNetworkAccess != null) {
      return prohibitNetworkAccess;
    }
    getInstance();
    return instance.fhirSettingsPOJO.getProhibitNetworkAccess() != null && instance.fhirSettingsPOJO.getProhibitNetworkAccess();
  }

  public static String getTxFhirProduction() {
    getInstance();
    return instance.fhirSettingsPOJO.getTxFhirProduction() == null
      ? FhirSettingsPOJO.TX_SERVER_PROD
      : instance.fhirSettingsPOJO.getTxFhirProduction();
  }

  public static String getTxFhirDevelopment() {
    getInstance();
    return instance.fhirSettingsPOJO.getTxFhirDevelopment() == null
      ? FhirSettingsPOJO.TX_SERVER_DEV
      : instance.fhirSettingsPOJO.getTxFhirDevelopment();
  }

  public static String getTxFhirLocal() {
    getInstance();
    return instance.fhirSettingsPOJO.getTxFhirLocal() == null
      ? FhirSettingsPOJO.TX_SERVER_LOCAL
      : instance.fhirSettingsPOJO.getTxFhirLocal();
  }

  /**
   * The terminology ecosystem coordination server (the tx-reg registry) that the
   * terminology client consults to find which server is authoritative for a code
   * system or value set. This is independent of the terminology server itself.
   */
  public static String getTxEcosystem() {
    getInstance();
    return instance.fhirSettingsPOJO.getTxEcosystem() == null
      ? FhirSettingsPOJO.TX_ECOSYSTEM
      : instance.fhirSettingsPOJO.getTxEcosystem();
  }

  /**
   * The ecosystem to use with a terminology server when none has been nominated explicitly: the
   * default ecosystem (getTxEcosystem()) for the default terminology server (getTxFhirProduction(),
   * with or without a FHIR version path such as /r4 after it), and none (null) for any other server.
   *
   * The ecosystem routes requests on to other servers, so a caller that nominates a terminology
   * server of its own - a private server, say, for data that must not leave the organisation -
   * doesn't get its requests sent anywhere else unless it nominates an ecosystem as well
   */
  public static String getDefaultTxEcosystemFor(String txServer) {
    if (txServer == null) {
      return null;
    }
    String prod = stripSlash(getTxFhirProduction());
    String server = stripSlash(txServer);
    if (server.equals(prod)) {
      return getTxEcosystem();
    }
    if (server.startsWith(prod + "/") && server.indexOf('/', prod.length() + 1) < 0) {
      return getTxEcosystem();
    }
    return null;
  }

  private static String stripSlash(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }
  
  private static FhirSettings instance = null;

  private static FhirSettings getInstance()  {
    if (instance == null) {
      try {
        instance = getInstanceFromPath(explicitFilePath);
      } catch (IOException e) {
        log.error("Unable to load FHIR settings from path:" + explicitFilePath + ". Loading default settings instead.", e);
        instance = new FhirSettings(new FhirSettingsPOJO(), null);
      }
    }
    return instance;
  }

  protected static FhirSettings getInstanceFromPath(String explicitFilePath) throws IOException {
    final String filePath;
    filePath = getSettingsFilePath(explicitFilePath);
    return new FhirSettings(getFhirSettingsPOJO(filePath), filePath);
  }

  protected static String getSettingsFilePath(String explicitFilePath) {
    if (explicitFilePath != null) {
      log.debug("getting fhir-settings.json from explicit path: {}", explicitFilePath);
      return explicitFilePath;
    }

    final String systemProperty = System.getProperty(FHIR_SETTINGS_PATH);
    if (systemProperty != null) {
      log.debug("getting fhir-settings.json from fhir.settings.path system property: {}", systemProperty);
      return systemProperty;
    }
    try {
      log.debug("getting fhir-settings.json from default location in user.home");
      return getDefaultSettingsPath();
    } catch (IOException e) {
      log.error("Unable to construct default settings path from user.home", e);
      return null;
    }
  }

  static FhirSettingsPOJO getFhirSettingsPOJO(String filePath) throws IOException {
    final File file = ManagedFileAccess.file(filePath);

    if (!file.exists()) {
      return new FhirSettingsPOJO();
    }

    final ObjectMapper objectMapper = new ObjectMapper();
    objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    final InputStream inputStream = ManagedFileAccess.inStream(file);
    FhirSettingsPOJO settings = objectMapper.readValue(inputStream, FhirSettingsPOJO.class);
    normalizeSettings(settings);
    return settings;
  }

  /**
   * Normalizes settings after deserialization to ensure required fields have safe defaults.
   * This prevents NPEs when switch statements expect non-null values.
   * <p/>
   * An unusable {@code oauth_client_credentials} entry is logged here but left as it is, and
   * fails closed at the point of use: every request to that server fails with an
   * {@link IOException} naming the problem, rather than going out unauthenticated. Throwing here
   * instead would propagate to {@link #getInstance()}, which substitutes an empty
   * {@link FhirSettingsPOJO} - so one incomplete server entry would silently discard the whole
   * settings file for the life of the JVM, taking npm paths, api keys, proxy configuration and
   * every other server's credentials with it.
   */
  private static void normalizeSettings(FhirSettingsPOJO settings) {
    if (settings == null || settings.getServers() == null) {
      return;
    }

    for (ServerDetailsPOJO server : settings.getServers()) {
      if (server == null) {
        continue;
      }
      if (server.getAuthenticationType() == null) {
        server.setAuthenticationType("none");
      }
      if ("oauth_client_credentials".equals(server.getAuthenticationType())) {
        try {
          checkValidity(server.getOauthClientCredentials());
        } catch (IllegalArgumentException e) {
          log.error("Server entry for {} has authenticationType 'oauth_client_credentials' but {}."
            + " Requests to this server will fail; the rest of the settings are unaffected.",
            server.getUrl() != null ? server.getUrl() : "(unknown)", e.getMessage());
        }
      }
    }
  }

  /**
   * Checks that a server's {@code oauthClientCredentials} can be used to request a token.
   *
   * @throws IllegalArgumentException describing the first missing or unusable field, phrased to
   *   follow the name of the server or configuration it belongs to
   */
  public static void checkValidity(OAuthClientCredentialsPOJO credentials) throws IllegalArgumentException {
    if (credentials == null) {
      throw new IllegalArgumentException("is missing its oauthClientCredentials");
    }
    if (StringUtils.isBlank(credentials.getClientId())) {
      throw new IllegalArgumentException("is missing required field: clientId");
    }
    if (StringUtils.isBlank(credentials.getClientSecret())) {
      throw new IllegalArgumentException("is missing required field: clientSecret");
    }
    if (StringUtils.isBlank(credentials.getTokenEndpoint())) {
      throw new IllegalArgumentException("is missing required field: tokenEndpoint");
    }
    if (!StringUtils.startsWithIgnoreCase(credentials.getTokenEndpoint(), "https://")) {
      throw new IllegalArgumentException("has a tokenEndpoint that does not use https");
    }
    try {
      URI.create(credentials.getTokenEndpoint()).toURL();
    } catch (IllegalArgumentException | MalformedURLException e) {
      throw new IllegalArgumentException("has a malformed tokenEndpoint");
    }
  }

  protected static String getDefaultSettingsPath() throws IOException {
    return Utilities.path(System.getProperty("user.home"), ".fhir", "fhir-settings.json");
  }

  public static boolean isSSRFProtectionEnabled() {
    getInstance();
    if (instance.fhirSettingsPOJO.getSsrfProtectionEnabled() != null) {
      return instance.fhirSettingsPOJO.getSsrfProtectionEnabled();
    }
    return true;
  }

  public static boolean isIgnoreDefaultPackageServers() {
    getInstance();
    if (instance.fhirSettingsPOJO.getIgnoreDefaultPackageServers() == null) {
      return false;
    }
    return instance.fhirSettingsPOJO.getIgnoreDefaultPackageServers();
  }

  public static List<ServerDetailsPOJO> getServers() {
    getInstance();
    if (instance.fhirSettingsPOJO.getServers() == null) {
      return Collections.emptyList();
    }
    return Arrays.asList(instance.fhirSettingsPOJO.getServers().toArray(new ServerDetailsPOJO[]{}));
  }

  public static List<String> getCertificateSources() {
    getInstance();
    if (instance.fhirSettingsPOJO.getCertificateSources() == null) {
      return Collections.emptyList();
    }
    return instance.fhirSettingsPOJO.getCertificateSources();
  }
}
