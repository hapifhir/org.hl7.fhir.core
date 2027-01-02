package org.hl7.fhir.utilities.npm;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.Validate;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.http.HTTPResultException;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

@Slf4j
public abstract class BasePackageCacheManager implements IPackageCacheManager {

  protected final List<PackageServer> myPackageServers;
  private Function<PackageServer, PackageClient> myClientFactory = PackageClient::new;

  @Getter @Setter protected PackageLoadController loadControl;

  /**
   * Constructor
   */
  public BasePackageCacheManager() {
    super();
    myPackageServers = new ArrayList<>();
  }

  protected BasePackageCacheManager(@Nonnull List<PackageServer> thePackageServers) {
    myPackageServers = thePackageServers;
  }
  /**
   * Provide a new client factory implementation
   */
  public void setClientFactory(Function<PackageServer, PackageClient> theClientFactory) {
    Validate.notNull(theClientFactory, "theClientFactory must not be null");
    myClientFactory = theClientFactory;
  }

  protected PackageClient newPackageClient(PackageServer server) {
    return myClientFactory.apply(server);
  }

  public List<PackageServer> getPackageServers() {
    return myPackageServers;
  }

  /**
   * Add a package server that can be used to fetch remote packages
   */
  public void addPackageServer(@Nonnull PackageServer thePackageServer) {
    Validate.notNull(thePackageServer, "thePackageServer must not be null or empty");
    if (!myPackageServers.contains(thePackageServer)) {
      myPackageServers.add(thePackageServer);
    }
  }


  /**
   * Load the latest version of the identified package from the cache - it it exists
   */
  public NpmPackage loadPackageFromCacheOnly(String id) throws IOException {
    return loadPackageFromCacheOnly(id, null);
  }

  /**
   * Try to load a package from all registered package servers, and return <code>null</code>
   * if it can not be found at any of them.
   */
  @Nullable
  protected InputStreamWithSrc loadFromPackageServer(String id, String version) throws FileNotFoundException {
    return loadFromPackageServer(id, version, new LinkedHashMap<>());
  }

  /**
   * @param failures why each server (by its url) failed. A failure that is already there for a server is kept
   */
  @Nullable
  protected InputStreamWithSrc loadFromPackageServer(String id, String version, Map<String, String> failures) throws FileNotFoundException {

    for (PackageServer nextPackageServer : getPackageServers()) {
      if (okToUsePackageServer(nextPackageServer.getUrl(), id)) {
        PackageClient packageClient = myClientFactory.apply(nextPackageServer);
        try {
          if (Utilities.noString(version)) {
            version = packageClient.getLatestVersion(id, false);
          }
          if (VersionUtilities.versionHasWildcards(version)) {
            version = packageClient.getLatestVersion(id, version);
            if (version == null) {
              return null;
            }
          }

          InputStream stream = packageClient.fetch(id, version);
          String url = packageClient.url(id, version);
          return new InputStreamWithSrc(stream, url, version);
        } catch (IOException e) {
          log.debug("Failed to resolve package {}#{} from server: {} ({})", id, version, nextPackageServer, e.getMessage());
          failures.putIfAbsent(nextPackageServer.getUrl(), describeFailure(e));
        }
      }
    }

    return null;
  }

  /**
   * Whether a failure, as described by describeFailure(), is the server saying that it doesn't have the package
   */
  static boolean isNotFound(String failure) {
    return "HTTP 404".equals(failure) || "HTTP 410".equals(failure);
  }

  private static String describeFailure(IOException e) {
    if (e.getCause() instanceof HTTPResultException httpError) {
      return "HTTP " + httpError.httpCode;
    }
    return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
  }

  // hack - we have a hacked 1.4.0 out there. Only packages2.fhir.org has it.
  // this is not a long term thing, but it's not clear how to release patches for 
  // 1.4.0
  private boolean okToUsePackageServer(String server, String id) {
    if (PackageServer.PRIMARY_SERVER.equals(server) && "hl7.fhir.r2b.core".equals(id)) {
      return false;
    }
    return true;
  }

  public abstract NpmPackage loadPackageFromCacheOnly(String id, @Nullable String version) throws IOException;

  @Override
  public String getPackageUrl(String statedPackageId) throws IOException {
    String actualPackageId = stripAlias(statedPackageId);
    String result = null;
    NpmPackage npm = loadPackageFromCacheOnly(actualPackageId);
    if (npm != null) {
      return npm.canonical();
    }

    for (PackageServer nextPackageServer : getPackageServers()) {
      result = getPackageUrl(actualPackageId, nextPackageServer);
      if (result != null) {
        return result;
      }
    }

    return result;
  }


  private String getPackageUrl(String packageId, PackageServer server) throws IOException {
    PackageClient pc = myClientFactory.apply(server);
    List<PackageInfo> res = pc.search(packageId, null, null, false, null, true);
    if (res.size() == 0) {
      return null;
    } else {
      // the canonical, not the download url, consistent with the cache-hit branch in getPackageUrl(String)
      return res.get(0).getCanonical();
    }
  }


  @Override
  public String getPackageId(String canonicalUrl) throws IOException {
    String result = null;

    for (PackageServer nextPackageServer : getPackageServers()) {
      result = getPackageId(canonicalUrl, nextPackageServer);
      if (result != null) {
        break;
      }
    }

    return result;
  }

  private String getPackageId(String canonical, PackageServer server) throws IOException {
    if (canonical == null) {
      return null;
    }
    PackageClient pc = myClientFactory.apply(server);
    // exact match, because the server searches canonicals by partial match - e.g. http://hl7.org.au/fhir/
    // is the canonical url for the HL7 Australia base package, and the root of all the others
    List<PackageInfo> res = pc.search(null, canonical, null, false, null, true);
    if (res.size() == 0) {
      return null;
    } else {
      return res.get(0).getId();
    }
  }

  public static class InputStreamWithSrc {

    public InputStream stream;
    public String url;
    public String version;

    public InputStreamWithSrc(InputStream stream, String url, String version) {
      this.stream = stream;
      this.url = url;
      this.version = version;
    }
  }

  @Override
  public NpmPackage loadPackage(String statedIdAndVer) throws FHIRException, IOException {
    String actualIdAndVer = stripAlias(statedIdAndVer);
    return loadPackage(actualIdAndVer, null);
  }


  /**
   * The NPM Alias format is:
   *   npm install <alias>@npm:<name>:
   *   
   * (see https://docs.npmjs.com/cli/v8/commands/npm-install)
   * 
   * We're using that format to allow us to use more than one version of the same package in packages.json,
   * but what the prefix actually is is irrelevant here - we just load the actual package the user 
   * is interested in
   * 
   * Corollary: you will get a different package name than you asked for when using aliases
   * 
   * @param id
   * @return
   */
  protected String stripAlias(String id) {
    if (id != null && id.contains("@npm:")) {
      return id.substring(id.indexOf("@npm:")+5);
    } else {
      return id;
    }
  }

  /**
   * this is a one way transform, but it must maintain uniqueness
   *
   * @ is ok in file names, but / is not
   *
   * @param id
   * @return
   */
  protected String encodeIdForFilesystem(String id) {
    if (id != null && id.startsWith("@") && id.contains("/")) {
      return id.replace("/", "$");
    } else {
      return id;
    }
  }
}
