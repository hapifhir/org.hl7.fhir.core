package org.hl7.fhir.utilities.npm;

import lombok.Getter;
import lombok.Setter;
import lombok.With;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.HTTPResult;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.npm.PackageList.PackageListEntry;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.hl7.fhir.utilities.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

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

/**
 * This is a package cache manager implementation that uses a local disk cache
 *
 * <p>
 * API:
 * <p>
 * constructor
 * getPackageUrl
 * getPackageId
 * findPackageCache
 * addPackageToCache
 *
 * @author Grahame Grieve
 */
@Slf4j
public class FilesystemPackageCacheManager extends BasePackageCacheManager implements IPackageCacheManager {

  private final FilesystemPackageCacheManagerLocks locks;

  private final FilesystemPackageCacheManagerLocks.LockParameters lockParameters;

  // When running in testing mode, some packages are provided from the test case repository rather than by the normal means
  // the PackageProvider is responsible for this. if no package provider is defined, or it declines to handle the package, 
  // then the normal means will be used
  public interface IPackageProvider {
    boolean handlesPackage(String id, String version);
    InputStreamWithSrc provide(String id, String version) throws IOException;
  }

  private static IPackageProvider packageProvider;
  public static final String PACKAGE_REGEX = "^[a-zA-Z][A-Za-z0-9\\_\\-]*(\\.[A-Za-z0-9\\_\\-]+)+$";
  public static final String PACKAGE_VERSION_REGEX = "^[A-Za-z][A-Za-z0-9\\_\\-]*(\\.[A-Za-z0-9\\_\\-]+)+\\#[A-Za-z0-9\\-\\_\\$]+(\\.[A-Za-z0-9\\-\\_\\$]+)*$";
  public static final String PACKAGE_VERSION_REGEX_OPT = "^[A-Za-z][A-Za-z0-9\\_\\-]*(\\.[A-Za-z0-9\\_\\-]+)+(\\#[A-Za-z0-9\\-\\_]+(\\.[A-Za-z0-9\\-\\_]+)*)?$";
  private static final Logger ourLog = LoggerFactory.getLogger(FilesystemPackageCacheManager.class);
  private static final String CACHE_VERSION = "4"; // second version - see wiki page

  @Getter
  private final CIBuildClient ciBuildClient;

  @Nonnull
  private final File cacheFolder;

  private final List<NpmPackage> temporaryPackages = new ArrayList<>();

  private boolean suppressErrors;
  private boolean allowDuplicateNames;

  @Setter
  @Getter
  private boolean minimalMemory;

  public static class Builder {

    @Getter
    private final File cacheFolder;

    @With
    @Getter
    private final List<PackageServer> packageServers;

    @With
    @Getter
    private final CIBuildClient ciBuildClient;

    @With
    @Getter
    private final FilesystemPackageCacheManagerLocks.LockParameters lockParameters;

    /**
     * If set, what the package servers answer to catalog searches and version lists, and their 404s for unknown
     * packages, are kept in it and reused. The list of IG builds on build.fhir.org is not: it is how current
     * builds are found.
     * See {@link RegistryAnswerCache}.
     */
    @With
    @Getter
    private final RegistryAnswerCache registryAnswerCache;

    public Builder() throws IOException {
      this.cacheFolder = getUserCacheFolder();
      this.packageServers = getPackageServersFromFHIRSettings();
      this.lockParameters = null;
      this.ciBuildClient = new CIBuildClient();
      this.registryAnswerCache = null;
    }

    private Builder(File cacheFolder, List<PackageServer> packageServers, CIBuildClient ciBuildClient, FilesystemPackageCacheManagerLocks.LockParameters lockParameters, RegistryAnswerCache registryAnswerCache) {
      this.cacheFolder = cacheFolder;
      this.packageServers = packageServers;
      this.ciBuildClient = ciBuildClient;
      this.lockParameters = lockParameters;
      this.registryAnswerCache = registryAnswerCache;
    }

    private File getUserCacheFolder() throws IOException {
      return ManagedFileAccess.file(Utilities.path(System.getProperty("user.home"), ".fhir", "packages"));
    }

    private List<PackageServer> getPackageServersFromFHIRSettings() {
      List<PackageServer> packageServers = new ArrayList<>(getConfiguredServers());
      if (!isIgnoreDefaultPackageServers()) {
        packageServers.addAll(getDefaultServers());
      }
      return packageServers;
    }

    protected boolean isIgnoreDefaultPackageServers() {
      return FhirSettings.isIgnoreDefaultPackageServers();
    }

    @Nonnull
    protected List<PackageServer> getDefaultServers() {
      return PackageServer.defaultServers();
    }

    protected List<PackageServer> getConfiguredServers() {
      return PackageServer.getConfiguredServers();
    }

    public Builder withCacheFolder(String cacheFolderPath) throws IOException {
      File cacheFolder = ManagedFileAccess.file(cacheFolderPath);
      if (!cacheFolder.exists()) {
        throw new FHIRException("The folder '" + cacheFolder + "' could not be found");
      }
      return new Builder(cacheFolder, this.packageServers, this.ciBuildClient, this.lockParameters, this.registryAnswerCache);
    }

    public Builder withSystemCacheFolder() throws IOException {
      final File systemCacheFolder;
      if (Utilities.isWindows()) {
        systemCacheFolder = ManagedFileAccess.file(Utilities.path(System.getenv("ProgramData"), ".fhir", "packages"));
      } else {
        systemCacheFolder = ManagedFileAccess.file(Utilities.path("/var", "lib", ".fhir", "packages"));
      }
      return new Builder(systemCacheFolder,  this.packageServers, this.ciBuildClient, this.lockParameters, this.registryAnswerCache);
    }

    public Builder withTestingCacheFolder() throws IOException {
      return new Builder(ManagedFileAccess.file(Utilities.path("[tmp]", ".fhir", "packages")), this.packageServers, this.ciBuildClient, this.lockParameters, this.registryAnswerCache);
    }

    public FilesystemPackageCacheManager build() throws IOException {
      final FilesystemPackageCacheManagerLocks locks;
      try {
        locks = FilesystemPackageCacheManagerLocks.getFilesystemPackageCacheManagerLocks(cacheFolder);
      } catch (RuntimeException e) {
        if (e.getCause() instanceof IOException) {
          throw (IOException) e.getCause();
        } else {
          throw e;
        }
      }
      FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager(cacheFolder, packageServers, ciBuildClient, locks, lockParameters);
      if (registryAnswerCache != null) {
        pcm.setClientFactory(server -> new PackageClient(server, registryAnswerCache));
      }
      return pcm;
    }
  }

  private FilesystemPackageCacheManager(@Nonnull File cacheFolder, @Nonnull List<PackageServer> packageServers, CIBuildClient ciBuildClient, @Nonnull FilesystemPackageCacheManagerLocks locks, @Nullable FilesystemPackageCacheManagerLocks.LockParameters lockParameters) throws IOException {
    super(packageServers);
    this.cacheFolder = cacheFolder;
    this.ciBuildClient = ciBuildClient;
    this.locks = locks;
    this.lockParameters = lockParameters;
    prepareCacheFolder();
  }

  /**
   * Check if the cache folder exists and is valid.
   * <p>
   * If it doesn't exist, create it.
   * <p>
   * If it does exist and isn't valid, delete it and create a new one.
   * <p>
   * If it does exist and is valid, just do some cleanup (delete temp download directories, etc.)
   *
   * @throws IOException if the cache folder can't be created
   */
  protected void prepareCacheFolder() throws IOException {
    locks.getCacheLock().doWriteWithLock(() -> {

      if (!(cacheFolder.exists())) {
        FileUtilities.createDirectory(cacheFolder.getAbsolutePath());
        checkCacheFolderUsable(true);
        createIniFile();
      } else {
        checkCacheFolderUsable(false);
        if (!iniFileExists()) {
          createIniFile();
        }
        if (!isIniFileCurrentVersion()) {
          clearCache();
          createIniFile();
        }
        deleteOldTempDirectories();
        cleanUpCorruptPackages();
      }
      return null;
    });
  }

  /**
   * The cache folder has to be a folder that can be listed. Creating it fails silently (File.mkdirs()), and a folder
   * that can't be read lists as null, so without this the first use of the cache failed with a NullPointerException
   * instead of saying what's wrong (e.g. the system cache, /var/lib/.fhir/packages, which the user may not be allowed
   * to create)
   *
   * @param created whether the folder has just been created (or that was tried)
   * @throws IOException saying which folder, and what's wrong with it
   */
  private void checkCacheFolderUsable(boolean created) throws IOException {
    if (!cacheFolder.isDirectory()) {
      throw new IOException(created
          ? "The package cache folder "+cacheFolder.getAbsolutePath()+" doesn't exist, and couldn't be created (does this user have permission to create it?)"
          : "The package cache folder "+cacheFolder.getAbsolutePath()+" isn't a folder");
    }
    if (cacheFolder.list() == null) {
      throw new IOException("The package cache folder "+cacheFolder.getAbsolutePath()+" can't be read by this user");
    }
  }

  /*
    Look for .lock files that are not actively held by a process. If found, delete the lock file, and the package
    referenced.
   */
  protected void cleanUpCorruptPackages() throws IOException {
    for (File file : Objects.requireNonNull(cacheFolder.listFiles())) {
      if (FilesystemPackageCacheManagerLocks.isLockFile(file.getName())) {
        if (locks.getCacheLock().canLockFileBeHeldByThisProcess(file)) {
          String packageDirectoryName = file.getName().substring(0, file.getName().length() - 5);
          log.info("Detected potential incomplete package installed in cache: " + packageDirectoryName + ". Attempting to delete");

          File packageDirectory = ManagedFileAccess.file(Utilities.path(cacheFolder, packageDirectoryName));
          if (packageDirectory.exists()) {
            FileUtilities.clearDirectory(packageDirectory.getAbsolutePath());
            packageDirectory.delete();
          }
          file.delete();
          log.info("Deleted potential incomplete package: " + packageDirectoryName);
        }
      }
    }
  }

  private boolean iniFileExists() throws IOException {
    String iniPath = getPackagesIniPath();
    File iniFile = ManagedFileAccess.file(iniPath);
    return iniFile.exists();
  }

  private boolean isIniFileCurrentVersion() throws IOException {
    String iniPath = getPackagesIniPath();
    IniFile ini = new IniFile(iniPath);
    String version = ini.getStringProperty("cache", "version");
    return CACHE_VERSION.equals(version);
  }

  /**
   * Temp directories are where addPackageToCache extracts a package before renaming it into place. That runs
   * under a package lock, which is a file lock, but this cleanup runs under the cache lock, which is in-process only -
   * so another process sharing the cache folder can be installing into one of these right now. Only delete the ones
   * that are too old to still be in use.
   */
  private static final long TEMP_DIRECTORY_MAX_AGE_MILLIS = 60L * 60L * 1000L;

  private void deleteOldTempDirectories() throws IOException {
    long cutoff = System.currentTimeMillis() - TEMP_DIRECTORY_MAX_AGE_MILLIS;
    for (File f : Objects.requireNonNull(cacheFolder.listFiles())) {
      if (f.isDirectory() && UUIDUtilities.isValidUUID(f.getName()) && f.lastModified() < cutoff) {
        FileUtilities.clearDirectory(f.getAbsolutePath());
        f.delete();
      }
    }
  }

  public String getFolder() {
    return cacheFolder.getAbsolutePath();
  }

  private NpmPackage loadPackageInfo(String path) throws IOException {
    checkDuplicateNamesMarker(path);
    return minimalMemory ? NpmPackage.fromFolderMinimal(path, false) : NpmPackage.fromFolder(path, false);
  }

  private void clearCache() throws IOException {
    for (File f : Objects.requireNonNull(cacheFolder.listFiles())) {
      if (f.isDirectory()) {
        FileUtilities.atomicDeleteDirectory(f.getAbsolutePath());
      } else if (!f.getName().equals("packages.ini")
        // These files are package locks. They could interfere with running processes.
        ) {
        if (FilesystemPackageCacheManagerLocks.isLockFile(f.getName())) {
          log.warn("Encountered package lock while clearing cache: {} It is possible that another process is modifying this cache. Lock-file deletion was not attempted.", f.getAbsolutePath());
        } else {
          FileUtils.forceDelete(f);
        }
      }

    }
  }

  private void createIniFile() throws IOException {
    IniFile ini = new IniFile(getPackagesIniPath());
    ini.setStringProperty("cache", "version", CACHE_VERSION, null);
    ini.save();
  }

  private String getPackagesIniPath() throws IOException {
    return Utilities.path(cacheFolder, "packages.ini");
  }

  private void checkValidVersionString(String version, String id) {
    if (Utilities.noString(version)) {
      throw new FHIRException("Cannot add package " + id + " to the package cache - a version must be provided");
    }
    if (version.startsWith("file:")) {
      throw new FHIRException("Cannot add package " + id + " to the package cache - the version '" + version + "' is illegal in this context");
    }
    if (!(
      Utilities.existsInList(version, "current", "dev")
        || isCurrentBranch(version)
        || VersionUtilities.isSemVer(version, true)
    )) {
      throw new FHIRException("Cannot add package " + id + " to the package cache - the version '" + version + "' is illegal - must be a valid SemVer, or 'current', 'current$branch' or 'dev'");
    }
  }

  /**
   * Whether the version is the ci-build of a branch: current$branch. The branch name is used in a
   * url and a folder name, so it is limited to letters, digits, '.', '_' and '-' (not starting with
   * one of those three): a branch with a '/' in its name is not supported
   */
  public static boolean isCurrentBranch(String version) {
    if (version == null || !version.startsWith("current$") || version.length() == 8) {
      return false;
    }
    String branch = version.substring(8);
    for (int i = 0; i < branch.length(); i++) {
      char ch = branch.charAt(i);
      boolean ok = (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')
        || (i > 0 && (ch == '.' || ch == '_' || ch == '-'));
      if (!ok) {
        return false;
      }
    }
    return true;
  }

  protected InputStreamWithSrc loadFromPackageServer(String id, String version) throws FileNotFoundException {
    Map<String, String> failures = new LinkedHashMap<>();
    InputStreamWithSrc retVal = loadFromPackageServer(id, version, failures);
    if (retVal != null) {
      return retVal;
    }

    // a server that failed may have this version: don't silently use another patch, unless any patch will do (e.g. 3.1)
    boolean anyPatch = version == null || Utilities.charCount(version, '.') < 2;
    if (anyPatch || failures.values().stream().allMatch(BasePackageCacheManager::isNotFound)) {
      retVal = loadFromPackageServer(id, VersionUtilities.getMajMin(version) + ".x", failures);
      if (retVal != null) {
        return retVal;
      }
    }

    // ok, well, we'll try the old way
    return fetchTheOldWay(id, version, failures);
  }

  public String getLatestVersion(String statedId, boolean milestonesOnly) throws IOException {
    String id = stripAlias(statedId);
    for (PackageServer nextPackageServer : getPackageServers()) {
      // special case:
      if (!(Utilities.existsInList(id, CommonPackages.ID_PUBPACK, "hl7.terminology.r5") && PackageServer.SECONDARY_SERVER.equals(nextPackageServer.getUrl()))) {
        PackageClient pc = newPackageClient(nextPackageServer);
        try {
          return pc.getLatestVersion(id, milestonesOnly);
        } catch (IOException e) {
          ourLog.info("Failed to determine latest version of package {} from server: {}", id, nextPackageServer.toString());
        }
      }
    }
    try {
      return fetchVersionTheOldWay(id);
    } catch (Exception e) {
      ourLog.info("Failed to determine latest version of package {} from server: {}", id, "build.fhir.org");
    }
    // still here? use the latest version we previously found or at least, is in the cache

    String version = getLatestVersionFromCache(id);
    if (version != null) {
      return version;
    }
    throw new FHIRException("Unable to find the last version for package " + id + ": no local copy, and no network access");
  }

  public String getLatestVersion(String statedId, String versionFilter) throws IOException {
    String id = stripAlias(statedId);
    for (PackageServer nextPackageServer : getPackageServers()) {
      // special case:
      if (!(Utilities.existsInList(id, CommonPackages.ID_PUBPACK, "hl7.terminology.r5") && PackageServer.SECONDARY_SERVER.equals(nextPackageServer.getUrl()))) {
        PackageClient pc = newPackageClient(nextPackageServer);
        try {
          return pc.getLatestVersion(id, versionFilter);
        } catch (IOException e) {
          ourLog.info("Failed to determine latest version of package {} from server: {}", id, nextPackageServer.toString());
        }
      }
    }
    try {
      return fetchVersionTheOldWay(id, versionFilter);
    } catch (Exception e) {
      ourLog.info("Failed to determine latest version of package {} from server: {}", id, "build.fhir.org");
    }
    // still here? use the latest version we previously found or at least, is in the cache

    String version = getLatestVersionFromCache(id, versionFilter);
    if (version != null) {
      return version;
    }
    throw new FHIRException("Unable to find the last version for package " + id + ": no local copy, and no network access");
  }

  public String getLatestVersionFromCache(String statedId) throws IOException {
    String id = stripAlias(statedId);
    String latest = null;
    for (String f : Utilities.reverseSorted(cacheFolder.list())) {
      File cf = ManagedFileAccess.file(Utilities.path(cacheFolder, f));
      if (cf.isDirectory()) {
        if (f.startsWith(id + "#")) {
          String ver = f.substring(f.indexOf("#") + 1);
          if (isLaterVersion(ver, latest)) {
            latest = ver;
          }
        }
      }
    }
    if (latest != null) {
      ourLog.info("Latest version of package {} found locally is {} - using that", id, latest);
    }
    return latest;
  }

  public String getLatestVersionFromCache(String statedId, String versionFilter) throws IOException {
    String id = stripAlias(statedId);
    String latest = null;
    for (String f : Utilities.reverseSorted(cacheFolder.list())) {
      File cf = ManagedFileAccess.file(Utilities.path(cacheFolder, f));
      if (cf.isDirectory()) {
        if (f.startsWith(id + "#")) {
          String ver = f.substring(f.indexOf("#") + 1);
          // (versionMatches() throws for a candidate that isn't a semver, such as current or dev)
          if (VersionUtilities.isSemVer(ver, true) && VersionUtilities.versionMatches(versionFilter, ver) && isLaterVersion(ver, latest)) {
            latest = ver;
          }
        }
      }
    }
    if (latest != null) {
      ourLog.info("Latest version of package {} found locally is {} - using that", id, latest);
    }
    return latest;
  }

  /**
   * Whether a version in the cache is later than the latest found so far. Two semver versions are compared as
   * versions, so 10.0.0 is later than 9.0.0. Anything else (current, dev) is compared as text, as it always was,
   * so that current and dev are later than any release
   */
  private static boolean isLaterVersion(String ver, String latest) {
    if (latest == null) {
      return true;
    }
    if (VersionUtilities.isSemVer(ver, true) && VersionUtilities.isSemVer(latest, true)) {
      try {
        int c = VersionUtilities.compareVersions(ver, latest);
        if (c != 0) {
          return c > 0;
        }
      } catch (NumberFormatException e) {
        // a part that is too large for an int: compare as text
      }
    }
    return ver.compareTo(latest) > 0;
  }

  private NpmPackage loadPackageFromFile(String id, String folder) throws IOException {
    File f = ManagedFileAccess.file(Utilities.path(folder, id));
    if (!f.exists()) {
      throw new FHIRException("Package '" + id + "  not found in folder " + folder);
    }
    if (!f.isDirectory()) {
      throw new FHIRException("File for '" + id + "  found in folder " + folder + ", not a folder");
    }
    File fp = ManagedFileAccess.file(Utilities.path(folder, id, "package", "package.json"));
    if (!fp.exists()) {
      throw new FHIRException("Package '" + id + "  found in folder " + folder + ", but does not contain a package.json file in /package");
    }
    checkDuplicateNamesMarker(f.getAbsolutePath());
    return NpmPackage.fromFolder(f.getAbsolutePath());
  }

  /**
   * Clear the cache
   *
   * @throws IOException If the cache cannot be cleared
   */
  public void clear() throws IOException {
    this.locks.getCacheLock().doWriteWithLock(() -> {
      clearCache();
      return null;
    });
  }

  // ========================= Utilities ============================================================================

  /**
   * Remove a particular package from the cache
   *
   * @param id The id of the package to remove
   * @param version The literal version of the package to remove. Values such as 'current' and 'dev' are not allowed.
   * @throws IOException If the package cannot be removed
   */
  public void removePackage(String statedId, String version) throws IOException {
    String sid = stripAlias(statedId);
    locks.getPackageLock(sid + "#" + version).doWriteWithLock(() -> {

      String f = Utilities.path(cacheFolder, sid + "#" + version);
        File ff = ManagedFileAccess.file(f);
        if (ff.exists()) {
          FileUtilities.atomicDeleteDirectory(f);
        }
      return null;
    }, lockParameters);
  }

  /**
   * Load the identified package from the cache - if it exists
   * <p/>
   * This is for special purpose only (testing, control over speed of loading).
   * <p/>
   * Generally, use the loadPackage method
   *
   * @param id The id of the package to load
   * @param version The version of the package to load. Values such as 'current' and 'dev' are allowed.
   * @return The package, or null if it is not found
   * @throws IOException If the package cannot be loaded
   */
  @Override
  public NpmPackage loadPackageFromCacheOnly(String statedId, @Nullable String version) throws IOException {
    String id = stripAlias(statedId);
    String fid = encodeIdForFilesystem(id);

    if (!Utilities.noString(version) && version.startsWith("file:")) {
      return loadPackageFromFile(id, version.substring(5));
    }

    for (NpmPackage p : temporaryPackages) {
      if (p.name().equals(id) && ("current".equals(version) || "dev".equals(version) || p.version().equals(version))) {
        return p;
      }
      if (p.name().equals(id) && Utilities.noString(version)) {
        return p;
      }
    }

    String foundPackageFolder = findPackageFolder(fid, version);
    if (foundPackageFolder != null) {
      NpmPackage foundPackage = locks.getPackageLock(foundPackageFolder).doReadWithLock(() -> {
        String path = Utilities.path(cacheFolder, foundPackageFolder);
        File directory = ManagedFileAccess.file(path);

        /* Check if the directory still exists now that we have a read lock. findPackageFolder does no locking in order
        to avoid locking every potential package directory, so it's possible that a package deletion has occurred.
        * */
        if (!directory.exists()) {
          return null;
        }
        return loadPackageInfo(path);
      }, lockParameters);
      if (foundPackage != null) {
        if (foundPackage.isIndexed()){
          return foundPackage;
        } else {
          return locks.getPackageLock(foundPackageFolder).doWriteWithLock(() -> {
            File directory = ManagedFileAccess.file(foundPackage.getPath());

        /* Check if the directory still exists now that we have a write lock. findPackageFolder does no locking in order
        to avoid locking every potential package directory, so it's possible that a package deletion has occurred.
        * */
            if (!directory.exists()) {
              return null;
            }

            // Since another thread may have already indexed the package since our read, we need to check again
            NpmPackage output = loadPackageInfo(foundPackage.getPath());
            if (output.isIndexed()) {
              return output;
            }
            String path = Utilities.path(cacheFolder, foundPackageFolder);
            output.checkIndexed(path);
            return output;
          }, lockParameters);
          }
      }
    }
    if ("dev".equals(version))
      return loadPackageFromCacheOnly(id, "current");
    else
      return null;
  }

  private String findPackageFolder(String id, String version) throws IOException {
    String foundPackageFolder = null;
    String foundVersion = null;
    for (String currentPackageFolder : Utilities.reverseSorted(cacheFolder.list())) {
      File cf = ManagedFileAccess.file(Utilities.path(cacheFolder, currentPackageFolder));
      if (cf.isDirectory()) {
        if (currentPackageFolder.equals(id + "#" + version)) {
          return currentPackageFolder;
        }
        if (Utilities.noString(version)) {
          // no version asked for: the latest that is there, as getLatestVersionFromCache() finds it (10.0.0 is later
          // than 9.0.0, and current and dev are later than any release), not the last in the order of the text
          if (currentPackageFolder.startsWith(id + "#")) {
            String folderVersion = currentPackageFolder.substring(id.length() + 1);
            if (isLaterVersion(folderVersion, foundVersion)) {
              foundVersion = folderVersion;
              foundPackageFolder = currentPackageFolder;
            }
          }
          continue;
        }
        // a version with fewer than two dots is a wildcard (1.0 is 1.0.x), except for the ci-builds: current$branch has
        // no dots, and isn't a version that VersionUtilities can match
        if (version != null
          && !Utilities.existsInList(version, "current", "dev")
          && !version.startsWith("current$")
          && (VersionUtilities.isSemVerWithWildcards(version) || Utilities.charCount(version, '.') < 2)
          && currentPackageFolder.contains("#")) {
          String[] parts = currentPackageFolder.split("#");
          if (parts[0].equals(id) && VersionUtilities.isSemVer(parts[1], true) && VersionUtilities.versionMatches(version, parts[1]) && isLaterVersion(parts[1], foundVersion)) {
            foundVersion = parts[1];
            foundPackageFolder = currentPackageFolder;
          }
        }
      }
    }
    return foundPackageFolder;
  }

  /**
   * Add an already fetched package to the cache
   */
  @Override
  public NpmPackage addPackageToCache(String statedId, final String version, final InputStream packageTgzInputStream, final String sourceDesc) throws IOException {
    String actualId = stripAlias(statedId);
    String fileSystemId = encodeIdForFilesystem(actualId);
    checkValidVersionString(version, actualId);
    return locks.getPackageLock(fileSystemId + "#" + version).doWriteWithLock(() -> {

      String tempDir = Utilities.generateUniqueRandomUUIDPath(cacheFolder.getAbsolutePath());

      NpmPackage extractedNpm = NpmPackage.extractFromTgz(packageTgzInputStream, sourceDesc, tempDir, minimalMemory, allowDuplicateNames);

      log.info("");
      log.info("Installing " + stripAlias(actualId) + "#" + version);

      if (!suppressErrors && extractedNpm.name() != null && actualId != null &&
          !fileSystemId.equalsIgnoreCase(encodeIdForFilesystem(extractedNpm.name())) &&
          !fileSystemId.equalsIgnoreCase(encodeIdForFilesystem(extractedNpm.name())+"."+VersionUtilities.getNameForVersion(extractedNpm.fhirVersion()))) {
          throw new IOException("Attempt to import a mis-identified package. Expected " + actualId + ", got " + extractedNpm.name());
      }

      NpmPackage npmPackage;
      String packageRoot = Utilities.path(cacheFolder, fileSystemId + "#" + version);
      try {
        if (!version.equals(extractedNpm.getNpm().asString("version"))) {
          extractedNpm.getNpm().add("original-version", extractedNpm.getNpm().asString("version"));
          extractedNpm.getNpm().remove("version");
          extractedNpm.getNpm().add("version", version);
          FileUtilities.stringToFile(JsonParser.compose(extractedNpm.getNpm(), true), Utilities.path(tempDir, "package", "package.json"));
        }

        final NpmPackage tempPackage = loadPackageInfo(tempDir);
        tempPackage.buildIndexes(packageRoot);

        // a ci-build (current, or a branch's current$branch) replaces the copy it is newer than
        if (!ManagedFileAccess.file(packageRoot).exists()
          || Utilities.existsInList(version, "current", "dev")
          || isCurrentBranch(version)) {
          FileUtilities.createDirectory(packageRoot);
          try {
            FileUtilities.clearDirectory(packageRoot);
          } catch (Throwable t) {
            log.info("Unable to clear directory: " + packageRoot + ": " + t.getMessage() + " - this may cause problems later");
          }
          FileUtilities.renameDirectory(tempDir, packageRoot);

          npmPackage = loadPackageInfo(packageRoot);

          log.info(" done.");
        } else {
          FileUtilities.clearDirectory(tempDir);
          ManagedFileAccess.file(tempDir).delete();
        }
        npmPackage = loadPackageInfo(packageRoot);

        log.info(" loaded @ "+packageRoot);
      } catch (Exception e) {
        try {
          // don't leave a half extracted package behind
          log.info("Clean up package " + packageRoot + " because installation failed: " + e.getMessage());
          e.printStackTrace();
          FileUtilities.clearDirectory(packageRoot);
          ManagedFileAccess.file(packageRoot).delete();
        } catch (Exception ignored) {
          // nothing
        }
        throw e;
      }
      return npmPackage;
    }, lockParameters);
  }

  @Override
  public String getPackageUrl(String statedId) throws IOException {
    String packageId = stripAlias(statedId);
    String result = super.getPackageUrl(packageId);
    if (result == null) {
      result = ciBuildClient.getPackageUrl(packageId);
    }
    return result;
  }

  /**
   * do not use this in minimal memory mode
   * @param packagesFolder
   * @throws IOException
   */
  public void loadFromFolder(String packagesFolder) throws IOException {
    assert !minimalMemory;

    File[] files = ManagedFileAccess.file(packagesFolder).listFiles();
    if (files != null) {
      for (File f : files) {
        if (f.getName().endsWith(".tgz")) {
          FileInputStream fs = ManagedFileAccess.inStream(f);
          try {
            temporaryPackages.add(NpmPackage.fromPackage(fs));
          } finally {
            fs.close();
          }
        }
      }
    }
  }

  @Override
  public NpmPackage loadPackage(String statedId, String version) throws FHIRException, IOException {
    if (version == null && statedId.contains("#")) {
      version = statedId.substring(statedId.indexOf("#") + 1);
      statedId = statedId.substring(0, statedId.indexOf("#"));
    }

    if (version == null) {
      try {
        version = getLatestVersion(statedId, false);
      } catch (Exception e) {
        // version = null; we just don't know the version
      }
    }

    String actualVersion = checkOKToLoadPackage(statedId, version);
    // the branch of a current$branch is used in a folder name and a url: check it before either is made
    if (actualVersion != null
      && actualVersion.startsWith("current$")
      && !isCurrentBranch(actualVersion)) {
      throw new FHIRException("Cannot load package " + statedId + " - the version '" + actualVersion + "' is illegal: the branch must be letters, digits, '.', '_' and '-' (not starting with one of those three)");
    }

    String id = stripAlias(statedId);
    //ok, try to resolve locally
    if (!Utilities.noString(version) && actualVersion.startsWith("file:")) {
      return loadPackageFromFile(id, actualVersion.substring(5));
    }

    NpmPackage p = loadPackageFromCacheOnly(id, actualVersion);
    if (p != null) {
      if ("current".equals(actualVersion)) {
        p = nullIfNotCurrentPackage(id, p, null);
      } else if (isCurrentBranch(actualVersion)) {
        // a branch's ci-build rolls over too, each time the branch is pushed
        p = nullIfNotCurrentPackage(id, p, actualVersion.substring(8));
      }
      if (p != null)
        return p;
    }

    if ("dev".equals(actualVersion)) {
      p = loadPackageFromCacheOnly(id, "current");
      p = nullIfNotCurrentPackage(id, p, null);
      if (p != null)
        return p;
      actualVersion = "current";
    }

    log.info("Installing " + id + "#" + (actualVersion == null ? "?" : actualVersion) + " to the package cache");
    log.info("  Fetching:");

    // nup, don't have it locally (or it's expired)
    FilesystemPackageCacheManager.InputStreamWithSrc source;
    if (false && packageProvider != null && packageProvider.handlesPackage(id, actualVersion)) {
      source = packageProvider.provide(id, actualVersion);
    } else if (Utilities.isAbsoluteUrl(actualVersion)) {
      source = fetchSourceFromUrlSpecific(actualVersion);
    } else if ("current".equals(actualVersion) || (actualVersion != null && actualVersion.startsWith("current$"))) {
      // special case - fetch from ci-build server
      source = ciBuildClient.loadFromCIBuild(id, actualVersion.startsWith("current$") ? actualVersion.substring(8) : null);
    } else {
      source = loadFromPackageServer(id, actualVersion);
    }
    if (source == null) {
      throw new FHIRException("Unable to find package " + id + "#" + actualVersion);
    }
    return addPackageToCache(id, source.version, source.stream, source.url);
  }

  /**
   * This is called before loading any package. It can
   *   * raise an exception, in which case the program terminates
   *   * return null, in which case the package is not loaded
   *   * return a version, in which case the specified version is loaded.
   *
   * Normal behaviour is simply to return the version passed in
   *
   * @param id - proposed package id
   * @param version - proposed package version
   * @return version to load. Or null, to ignore the package. Or throw an exception
   */
  private String checkOKToLoadPackage(String id, String version) {
    if ("fhir.base.template".equals(id)) {
      log.warn("This content depends on fhir.base.template which is no longer considered secure to use");
      log.warn("See Security notification at https://www.fhir.org/guides/security-notices/2026-03-npm-dependencies.html");
    }
    if (loadControl != null) {
      return loadControl.checkOKToLoadPackage(id, version);
    } else {
      return version;
    }
  }

  private InputStreamWithSrc fetchSourceFromUrlSpecific(String url) {
    return new InputStreamWithSrc(fetchFromUrlSpecific(url, false), url, "current");
  }

  private InputStream fetchFromUrlSpecific(String source, boolean optional) throws FHIRException {
    try {
      HTTPResult res = ManagedWebAccess.get(Arrays.asList("web"), source);
      res.checkThrowException();
      return new ByteArrayInputStream(res.getContent());
    } catch (Exception e) {
      if (optional)
        return null;
      else
        throw new FHIRException("Unable to fetch: " + e.getMessage(), e);
    }
  }



  @Override
  public String getPackageId(String canonicalUrl) throws IOException {
    String retVal = findCanonicalInLocalCache(canonicalUrl);

    if (retVal == null) {
      retVal = super.getPackageId(canonicalUrl);
    }

    if (retVal == null) {
      retVal = ciBuildClient.getPackageId(canonicalUrl);
    }

    return retVal;
  }


  public String findCanonicalInLocalCache(String canonicalUrl) {
    try {
      for (String pf : listPackages()) {
        if (ManagedFileAccess.file(Utilities.path(cacheFolder, pf, "package", "package.json")).exists()) {
          JsonObject npm = JsonParser.parseObjectFromFile(Utilities.path(cacheFolder, pf, "package", "package.json"));
          if (canonicalUrl.equals(npm.asString("canonical"))) {
            return npm.asString("name");
          }
        }
      }
    } catch (IOException e) {
    }
    return null;
  }

  // ========================= Package Mgmt API =======================================================================

  /**
   * Checks https://
   *
   * @param id
   * @param npmPackage
   * @return
   */
  private NpmPackage nullIfNotCurrentPackage(String id, NpmPackage npmPackage, String branch) {
    // special case: current versions roll over, and we have to check their currency
    try {
      return ciBuildClient.isCurrent(id, npmPackage, branch) ? npmPackage : null;
    } catch (Exception e) {
      log.info("Unable to check package currency: " + id + ": " + id);
    }
    return npmPackage;
  }

  private static String describeFailures(Map<String, String> failures) {
    if (failures.isEmpty()) {
      return "";
    }
    return failures.entrySet().stream().map(f -> f.getKey() + ": " + f.getValue()).collect(Collectors.joining("; ", " (", ")"));
  }

  // ----- the old way, from before package server, while everything gets onto the package server
  private InputStreamWithSrc fetchTheOldWay(String id, String version, Map<String, String> failures) {
    String url = getUrlForPackage(id);
    if (url == null) {
      try {
        url = ciBuildClient.getPackageUrl(id);
      } catch (Exception ignored) {
      }
    }
    if (url == null) {
      throw new FHIRException("Unable to resolve package id " + id + "#" + version + describeFailures(failures));
    }
    if (url.contains("/ImplementationGuide/")) {
      url = url.substring(0, url.indexOf("/ImplementationGuide/"));
    }
    String packageListUrl = ManagedWebAccess.makeSecureRef(Utilities.pathURL(url, "package-list.json"));

    PackageList packageList;
    try {
      packageList = PackageList.fromUrl(packageListUrl);
    } catch (Exception e) {
      String packageTgzUrl = ManagedWebAccess.makeSecureRef(Utilities.pathURL(url, version, "package.tgz"));

      try {
        return new InputStreamWithSrc(fetchFromUrlSpecific(packageTgzUrl, false), packageTgzUrl, version);
      } catch (Exception e1) {
        throw new FHIRException("Error fetching package directly (" + packageTgzUrl + "), or fetching package list for " + id + " from " + packageListUrl + ": " + e1.getMessage() + describeFailures(failures), e1);
      }
    }
    if (!id.equals(packageList.pid()))
      throw new FHIRException("Package ids do not match in " + packageListUrl + ": " + id + " vs " + packageList.pid());
    for (PackageListEntry packageEntry : packageList.versions()) {
      if (version.equals(packageEntry.version())) {
        String packageTgzUrl = ManagedWebAccess.makeSecureRef(Utilities.pathURL(packageEntry.path(), "package.tgz"));
        return new InputStreamWithSrc(fetchFromUrlSpecific(packageTgzUrl, true), packageTgzUrl, version);
      }
    }

    throw new FHIRException("Unable to find package " + id + "#" + version + describeFailures(failures));
  }


  // ---------- Current Build SubSystem --------------------------------------------------------------------------------------

  private String fetchVersionTheOldWay(String id) throws IOException {
    String url = getUrlForPackage(id);
    if (url == null) {
      try {
        url = ciBuildClient.getPackageUrl(id);
      } catch (Exception e) {
        url = null;
      }
    }
    if (url == null) {
      throw new FHIRException("Unable to resolve package id " + id);
    }
    String secureUrl = ManagedWebAccess.makeSecureRef(url);
    PackageList pl = PackageList.fromUrl(Utilities.pathURL(secureUrl, "package-list.json"));
    if (!id.equals(pl.pid()))
      throw new FHIRException("Package ids do not match in " + pl.source() + ": " + id + " vs " + pl.pid());
    for (PackageListEntry vo : pl.versions()) {
      if (vo.current()) {
        return vo.version();
      }
    }

    return null;
  }

  private String fetchVersionTheOldWay(String id, String versionSpec) throws IOException {
    String url = getUrlForPackage(id);
    if (url == null) {
      try {
        url = ciBuildClient.getPackageUrl(id);
      } catch (Exception e) {
        url = null;
      }
    }
    if (url == null) {
      throw new FHIRException("Unable to resolve package id " + id);
    }
    PackageList pl = PackageList.fromUrl(Utilities.pathURL(url, "package-list.json"));
    if (!id.equals(pl.pid()))
      throw new FHIRException("Package ids do not match in " + pl.source() + ": " + id + " vs " + pl.pid());
    for (PackageListEntry vo : pl.versions()) {
      if (VersionUtilities.versionMatches(versionSpec, vo.version())) {
        return vo.version();
      }
    }

    return null;
  }

  private String getUrlForPackage(String id) {
    if (CommonPackages.ID_XVER.equals(id)) {
      return "https://fhir.org/packages/hl7.fhir.xver-extensions";
    }
    return null;
  }

  public List<String> listPackages() {
    List<String> res = new ArrayList<>();
    for (File f : cacheFolder.listFiles()) {
      if (f.isDirectory() && f.getName().contains("#")) {
        res.add(f.getName());
      }
    }
    return res;
  }

  public interface CacheLockFunction<T> {
    T get() throws IOException;
  }





  public boolean packageExists(String statedId, String ver) throws IOException {
    String id = stripAlias(statedId);
    if (packageInstalled(id, ver)) {
      return true;
    }
    for (PackageServer s : getPackageServers()) {
      if (new PackageClient(s).exists(id, ver)) {
        return true;
      }
    }
    return false;
  }

  public boolean packageInstalled(String statedId, String version) {
    String id = stripAlias(statedId);
    for (NpmPackage p : temporaryPackages) {
      if (p.name().equals(id) && ("current".equals(version) || "dev".equals(version) || p.version().equals(version))) {
        return true;
      }
      if (p.name().equals(id) && Utilities.noString(version)) {
        return true;
      }
    }

    for (String f : Utilities.sorted(cacheFolder.list())) {
      if (f.equals(id + "#" + version) || (Utilities.noString(version) && f.startsWith(id + "#"))) {
        return true;
      }
    }
    if ("dev".equals(version))
      return packageInstalled(id, "current");
    else
      return false;
  }

  public boolean isSuppressErrors() {
    return suppressErrors;
  }

  public void setSuppressErrors(boolean suppressErrors) {
    this.suppressErrors = suppressErrors;
  }

  public boolean isAllowDuplicateNames() {
    return allowDuplicateNames;
  }

  /**
   * A package that was installed leniently (by a cache manager with allowDuplicateNames), and had files skipped, has
   * a marker that says so ({@link NpmPackage#DUPLICATE_NAMES_MARKER}). Only a lenient cache manager may use it: for
   * any other, it's the package the tgz is - one that is refused
   */
  private void checkDuplicateNamesMarker(String path) throws IOException {
    File marker = ManagedFileAccess.file(Utilities.path(path, NpmPackage.DUPLICATE_NAMES_MARKER));
    if (!allowDuplicateNames && marker.exists()) {
      throw new IOException("Refusing to load the package at "+path+" - it has more than one file of the same name ("
        + FileUtilities.fileToString(marker).trim().replace("\n", ", ") + "). It was installed by a tool that "
        + "takes such packages anyway (the XIG), which skipped all but the first. Delete it from the package cache to load it here");
    }
  }

  /**
   * If true, a package with more than one file of the same name is installed anyway, keeping the first (see
   * {@link NpmPackage#readTgz(InputStream, String, long, boolean, NpmPackage.TgzEntryHandler)}). For the XIG only: the
   * package is in the cache, but with a marker ({@link NpmPackage#DUPLICATE_NAMES_MARKER}), and a cache manager that
   * isn't lenient refuses to load it
   */
  public void setAllowDuplicateNames(boolean allowDuplicateNames) {
    this.allowDuplicateNames = allowDuplicateNames;
  }

  public static IPackageProvider getPackageProvider() {
    return packageProvider;
  }

  public static void setPackageProvider(IPackageProvider packageProvider) {
    FilesystemPackageCacheManager.packageProvider = packageProvider;
  }


}
