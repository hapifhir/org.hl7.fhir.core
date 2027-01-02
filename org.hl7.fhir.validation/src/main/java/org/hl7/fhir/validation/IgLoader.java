package org.hl7.fhir.validation;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.convertors.factory.*;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.Constants;
import org.hl7.fhir.model.core.ImplementationGuide;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.context.IContextResourceLoaderN;
import org.hl7.fhir.services.fml.StructureMapTools;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.ByteProvider;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.IniFile;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.HTTPResult;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.IPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.turtle.Turtle;
import org.hl7.fhir.validation.ValidationEngine.IValidationEngineLoader;
import org.hl7.fhir.validation.ValidatorUtils.SourceFile;
import org.hl7.fhir.validation.service.utils.Common;
import org.hl7.fhir.validation.service.utils.VersionSourceInformation;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Slf4j
public class IgLoader implements IValidationEngineLoader, SimpleWorkerContext.ILoaderFactory {

  /**
   * This is used in testing to allow tests to deal with unreleased packages 
   */
  public interface IDirectPackageProvider {

    InputStream fetchByPackage(String src) throws IOException;

  }

  public static class SourceWithFHIRVersion {

    @Getter private final String fhirVersion;
    @Getter private final String source;

    public SourceWithFHIRVersion(String src) throws FHIRException {
      if (src.startsWith("[") && src.indexOf(']', 1) > 1) {
        String statedVersion = src.substring(1, src.indexOf(']', 1));
        this.source = src.substring(src.indexOf(']', 1) + 1);
        // a name (R4) becomes its version (4.0.1), since what loads the source goes by the start of the version
        this.fhirVersion = VersionUtilities.fixForSpecialValue(statedVersion);
        // 4.1 and 4.3 (R4B) are not in the list of major versions, but they are loaded (see loadResourceByVersion)
        if (!VersionUtilities.isSupportedVersion(statedVersion) && !Utilities.existsInList(this.fhirVersion, VersionUtilities.SUPPORTED_MAJOR_VERSIONS)
            && !Utilities.existsInList(this.fhirVersion, "4.1", "4.3")) {
          throw new FHIRException("Unsupported FHIR Version: " + statedVersion + " valid versions are " + VersionUtilities.listSupportedVersions());
        }
      } else {
        this.fhirVersion = null;
        this.source = src;
      }
    }

    public SourceWithFHIRVersion(String fhirVersion, String source) {
      this.fhirVersion = fhirVersion;
      this.source = source;
    }
  }

  private static final String[] IGNORED_EXTENSIONS = {"md", "css", "js", "png", "gif", "jpg", "html", "tgz", "pack", "zip"};
  private static final String[] EXEMPT_FILES = {"spec.internals", "version.info", "schematron.zip", "package.json"};
  private static final int SCAN_HEADER_SIZE = 2048;

  @Getter private final IPackageCacheManager packageCacheManager;
  @Getter private final SimpleWorkerContext context;
  @Getter private final String version;
  @Getter private final boolean isDebug;
  @Getter @Setter private IDirectPackageProvider directProvider;

  public IgLoader(FilesystemPackageCacheManager packageCacheManager,
                  SimpleWorkerContext context,
                  String theVersion) {
      this(packageCacheManager, context, theVersion, false);
  }

  public IgLoader(IPackageCacheManager packageCacheManager,
                  SimpleWorkerContext context,
                  String theVersion,
                  boolean isDebug) {
      this.packageCacheManager = packageCacheManager;
      this.context = context;
      this.version = theVersion;
      this.isDebug = isDebug;
  }

  /**
   * Load a package (and the packages it depends on) into the context.
   *
   * @param igs not used, and can be null. If a list is passed, each ImplementationGuide resource that is loaded is
   *   added to it, as it always was, but nothing in this library reads the list afterwards: the implementation
   *   guides are found in the context (IWorkerContext.allImplementationGuides()). The parameter will be removed
   * @param binaries
   * @param src Source of the IG
   *
   * @param recursive
   * @throws IOException
   * @throws FHIRException
   *
   * @see IgLoader#loadIgSource(String, boolean, boolean) loadIgSource for detailed description of the src parameter
   */
  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "anchored package name pattern, safe")
  public void loadIg(List<ImplementationGuide> igs,
                     Map<String, ByteProvider> binaries,
                     String src,
                     boolean recursive) throws IOException, FHIRException {

    final SourceWithFHIRVersion sourceWithFHIRVersion = new SourceWithFHIRVersion(src);

    //anchored package name pattern, safe
    NpmPackage npm = sourceWithFHIRVersion.getSource().matches(FilesystemPackageCacheManager.PACKAGE_VERSION_REGEX_OPT) && !ManagedFileAccess.file(sourceWithFHIRVersion.getSource()).exists() ? getPackageCacheManager().loadPackage(sourceWithFHIRVersion.getSource(), null) : null;
    if (npm == null && ManagedFileAccess.file(sourceWithFHIRVersion.getSource()).exists()) {
      // try treating the file as an npm
      try {
        File packageFile = ManagedFileAccess.file(sourceWithFHIRVersion.getSource());
        if (packageFile.isDirectory()) {
          // a folder that has a package.tgz (the output of the IG publisher) is that package, and is loaded like one
          packageFile = ManagedFileAccess.file(Utilities.path(sourceWithFHIRVersion.getSource(), "package.tgz"));
        }
        npm = NpmPackage.fromPackage(ManagedFileAccess.inStream(packageFile));
      } catch (Exception e) {
        // nothing - any errors will be properly handled later in the process
      }
    }
    if (npm != null) {
      for (String s : npm.dependencies()) {
        if (!getContext().getLoadedPackages().contains(s)) {
          if (!VersionUtilities.isCorePackage(s)) {
            loadIg(igs, binaries, s, false);
          }
        }
      }
      StringBuilder packageLoadLine = new StringBuilder();
      packageLoadLine.append("  Load " + sourceWithFHIRVersion.getSource());
      if (!sourceWithFHIRVersion.getSource().contains("#")) {
        packageLoadLine.append("#" + npm.version());
      }
      IContextResourceLoaderN loader = loaderForPackage(npm);
      loader.setPatchUrls(VersionUtilities.isCorePackage(npm.id()));
      int count = getContext().loadFromPackage(npm, loader, false);
      log.info(packageLoadLine + " - " + count + " resources (" + getContext().clock().milestone() + ")");
    } else {
      StringBuilder packageLoadLine = new StringBuilder();
      packageLoadLine.append("  Load " + sourceWithFHIRVersion.getSource());
      String canonical = null;
      int count = 0;
      Map<String, ByteProvider> source = loadIgSource(sourceWithFHIRVersion.getSource(), recursive, true);
      String version = Constants.VERSION;
      if (getVersion() != null) {
        version = getVersion();
      }
      if (source.containsKey("version.info")) {
        version = readInfoVersion(source.get("version.info"));
      }
      if (sourceWithFHIRVersion.getFhirVersion() != null) {
        version = sourceWithFHIRVersion.getFhirVersion();
      }

      for (Map.Entry<String, ByteProvider> t : source.entrySet()) {
        String fn = t.getKey();
        if (!exemptFile(fn)) {
          Resource r = loadFileWithErrorChecking(version, t, fn);
          if (r != null) {
            count++;
            getContext().cacheResource(r);
            if (r instanceof ImplementationGuide) {
              canonical = ((ImplementationGuide) r).getUrl();
              if (igs != null) {
                igs.add((ImplementationGuide) r);
              }
              if (canonical != null && canonical.contains("/ImplementationGuide/")) {
                Resource r2 = r.copy(Base.COPY_NOTHING);
                ((ImplementationGuide) r2).setUrl(canonical.substring(0, canonical.indexOf("/ImplementationGuide/")));
                getContext().cacheResource(r2);
              }
            }
          }
        }
      }
      if (canonical != null) {
        ValidatorUtils.grabNatives(binaries, source, canonical);
      }
      log.info(packageLoadLine + " - " + count + " resources (" + getContext().clock().milestone() + ")");
    }
  }

  /**
   *
   * @param source
   * @param opName
   * @param asIg
   * @return
   * @throws FHIRException
   * @throws IOException
   *
   *    * @see IgLoader#loadIgSource(String, boolean, boolean) loadIgSource for detailed description of the src parameter
   */

  public Content loadContent(String source, String opName, boolean asIg, boolean mustLoad) throws FHIRException, IOException {
    Map<String, ByteProvider> s = loadIgSource(source, false, asIg);
    Content res = new Content();
    if (!mustLoad && s.size() == 0) {
      return null;
    }
    if (s.size() != 1)
      throw new FHIRException("Unable to find resource " + source + " to " + opName);
    for (Map.Entry<String, ByteProvider> t : s.entrySet()) {
      res.setFocus(t.getValue());
      if (t.getKey().endsWith(".json"))
        res.setCntType(FhirFormat.JSON);
      else if (t.getKey().endsWith(".ndjson"))
        res.setCntType(FhirFormat.NDJSON);
      else if (t.getKey().endsWith(".xml"))
        res.setCntType(FhirFormat.XML);
      else if (t.getKey().endsWith(".ttl"))
        res.setCntType(FhirFormat.TURTLE);
      else if (t.getKey().endsWith(".shc"))
        res.setCntType(FhirFormat.SHC);
      else if (t.getKey().endsWith(".shl"))
        res.setCntType(FhirFormat.SHL);
      else if (t.getKey().endsWith(".txt"))
        res.setCntType(FhirFormat.TEXT);
      else if (t.getKey().endsWith(".fml") || t.getKey().endsWith(".map"))
        res.setCntType(FhirFormat.FML);
      else
        throw new FHIRException("Todo: Determining resource type is not yet done");
    }
    return res;
  }

  /**
   * Fetch the files of an IG or other source.
   * <p>
   * If src resolves to a package, the package itself is not loaded into the context: its files are only returned
   * (see {@link #loadPackage(NpmPackage, boolean)}, called with loadInContext = false). Its dependencies are loaded
   * into the context as separate packages, and their files are not in the returned map.
   *
   * @param src can be one of the following:
   *      <br> - a canonical url for an ig - this will be converted to a package id and loaded into the cache
   *      <br> - a package id for an ig - this will be loaded into the cache
   *      <br> - a direct reference to a package ("package.tgz") - this will be extracted by the cache manager, but not put in the cache
   *      <br> - a folder containing resources - these will be loaded directly
   * @param recursive if true and src resolves to a folder, recursively find and load IgSources from that directory
   * @param explore should be true if we're trying to load an -ig parameter, and false if we're loading source
   *
   * @return the files of src by name, without the files of its dependencies
   * @throws FHIRException
   * @throws IOException
   */
  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "anchored package name patterns, safe")
  public Map<String, ByteProvider> loadIgSource(String src,
                                          boolean recursive,
                                          boolean explore) throws FHIRException, IOException {
    //
    if (Common.isNetworkPath(src)) {
      String v = null;
      if (src.contains("|")) {
        v = src.substring(src.indexOf("|") + 1);
        src = src.substring(0, src.indexOf("|"));
      }
      String pid = explore ? getPackageCacheManager().getPackageId(src) : null;
      if (!Utilities.noString(pid))
        return fetchByPackage(pid + (v == null ? "" : "#" + v), false);
      else
        return fetchFromUrl(src + (v == null ? "" : "|" + v), explore);
    }

    //anchored package name patterns, safe
    boolean isPackageRef = src.matches(FilesystemPackageCacheManager.PACKAGE_REGEX) || src.matches(FilesystemPackageCacheManager.PACKAGE_VERSION_REGEX);
    File f = ManagedFileAccess.file(Utilities.path(src));
    if (f.exists()) {
      if (f.isDirectory() && ManagedFileAccess.file(Utilities.path(src, "package.tgz")).exists()) {
        FileInputStream stream = ManagedFileAccess.inStream(Utilities.path(src, "package.tgz"));
        try {
          return loadPackage(stream, Utilities.path(src, "package.tgz"), false);
        } finally {
          stream.close();
        }
      }
      if (f.isDirectory() && ManagedFileAccess.file(Utilities.path(src, "igpack.zip")).exists()) {
        FileInputStream stream = ManagedFileAccess.inStream(Utilities.path(src, "igpack.zip"));
        try {
          return readZip(stream);
        } finally {
          stream.close();
        }
      }
      if (f.isDirectory() && ManagedFileAccess.file(Utilities.path(src, "validator.pack")).exists()) {
        FileInputStream stream = ManagedFileAccess.inStream(Utilities.path(src, "validator.pack"));
        try {
          return readZip(stream);
        } finally {
          stream.close();
        }
      }
      if (f.isDirectory()) {
        return scanDirectory(f, recursive);
      }
      FileInputStream stream = ManagedFileAccess.inStream(src);
      try {
        if (src.endsWith(".tgz")) {
          Map<String, ByteProvider> res = loadPackage(stream, src, false);
          return res;
        }
        if (src.endsWith(".pack")) {
          return readZip(stream);
        }
        if (src.endsWith("igpack.zip")) {
          return readZip(stream);
        }
      } finally {
        stream.close();
      }

      FhirFormat fmt = ResourceChecker.checkIsResource(getContext(), FileUtilities.fileToBytes(f), src, true);
      if (fmt != null) {
        Map<String, ByteProvider> res = new HashMap<String, ByteProvider>();
        res.put(FileUtilities.changeFileExt(src, "." + fmt.getExtension()), ByteProvider.forFile(src));
        return res;
      }
    } else if (isPackageRef && !src.endsWith(".zip") && !src.endsWith(".tgz")) {
      return fetchByPackage(src, false);
    }
    throw new FHIRException("Unable to find/resolve/read " + (explore ? "-ig " : "") + src);
  }

  public void scanForIgVersion(String src,
                               boolean recursive,
                               VersionSourceInformation versions) throws IOException {
    Map<String, ByteProvider> source = loadIgSourceForVersion(src, recursive, true, versions);
    if (source != null) {
      if (source.containsKey("version.info")) {
        versions.see(readInfoVersion(source.get("version.info")), "version.info in " + src);
      } else if (source.size() == 1) {
        for (ByteProvider v : source.values()) {
          scanForFhirVersion(versions, src, v);
        }
      }
    }
  }

  public void scanForVersions(List<String> sources, VersionSourceInformation versions) throws FHIRException, IOException {
    List<SourceFile> refs = new ArrayList<>();
    ValidatorUtils.parseSources(sources, refs, context);
    for (SourceFile ref : refs) {
      Content cnt = loadContent(ref.getRef(), "validate", false, true);      
      scanForFhirVersion(versions, ref.getRef(), cnt.getFocus());
    }
  }

  private void scanForFhirVersion(VersionSourceInformation versions, String ref, ByteProvider bp) throws IOException {
    byte[] cnt = bp.getBytes();
    String s = FileUtilities.bytesToString(cnt.length > SCAN_HEADER_SIZE ? Arrays.copyOfRange(cnt, 0, SCAN_HEADER_SIZE) : cnt).trim();
    try {
      int i = s.indexOf("fhirVersion");
      if (i > 1) {
        boolean xml = s.charAt(i - 1) == '<';
        int start = i;
        i = find(s, i, '"');
        if (!xml) {
          i = find(s, i+1, '"');          
        }
        if (i > 0) {
          int j = find(s, i+1, '"');
          if (j > 0) {
            String v = s.substring(i+1, j);
            if (VersionUtilities.isSemVer(v, true)) {
              versions.see(VersionUtilities.getMajMin(v), "fhirVersion in " + ref);
              return;
            }
          }
        }
        i = find(s, start, '\'');
        if (!xml) {
          i = find(s, i+1, '\'');
        }
        if (i > 0) {
          int j = find(s, i+1, '\'');
          if (j > 0) {
            String v = s.substring(i+1, j);
            if (VersionUtilities.isSemVer(v, true)) {
              versions.see(VersionUtilities.getMajMin(v), "fhirVersion in " + ref);
              return;
            }
          }
        }
      }
    } catch (Exception e) {
      // nothing
    }
    if (s.contains("http://hl7.org/fhir/3.0")) {
      versions.see("3.0", "Profile in " + ref);
      return;
    }
    if (s.contains("http://hl7.org/fhir/1.0")) {
      versions.see("1.0", "Profile in " + ref);
      return;
    }
    if (s.contains("http://hl7.org/fhir/4.0")) {
      versions.see("4.0", "Profile in " + ref);
      return;
    }
    if (s.contains("http://hl7.org/fhir/1.4")) {
      versions.see("1.4", "Profile in " + ref);
      return;
    }
  }

  private int find(String s, int i, char c) {
    while (i < s.length() && s.charAt(i) != c) {
      i++;
    }
    return i == s.length() ? -1 : i;
  }

  protected Map<String, ByteProvider> readZip(InputStream stream) throws IOException {
    Map<String, ByteProvider> res = new HashMap<>();
    ZipInputStream zip = new ZipInputStream(stream);
    ZipEntry zipEntry;
    while ((zipEntry = zip.getNextEntry()) != null) {
      String entryName = zipEntry.getName();
      if (entryName.contains("..") || Path.of(entryName).isAbsolute()) {
        throw new RuntimeException("Entry with an illegal path: " + entryName);
      }
      ByteArrayOutputStream b = new ByteArrayOutputStream();
      int n;
      byte[] buf = new byte[1024];
      while ((n = ((InputStream) zip).read(buf, 0, 1024)) > -1) {
        b.write(buf, 0, n);
      }
      res.put(entryName, ByteProvider.forBytes(b.toByteArray()));
      zip.closeEntry();
    }
    zip.close();
    return res;
  }

  private String loadPackageForVersion(InputStream stream) throws FHIRException, IOException {
    return NpmPackage.fromPackage(stream).fhirVersion();
  }

  private InputStream fetchFromUrlSpecific(String source, boolean optional) throws FHIRException, IOException {
    try {
      HTTPResult res = ManagedWebAccess.get(Arrays.asList("web"), source + "?nocache=" + System.currentTimeMillis());
      res.checkThrowException();
      return new ByteArrayInputStream(res.getContent());
    } catch (IOException e) {
      if (optional)
        return null;
      else
        throw e;
    }
  }

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "anchored package name patterns, safe")
  private Map<String, ByteProvider> loadIgSourceForVersion(String src,
                                                     boolean recursive,
                                                     boolean explore,
                                                     VersionSourceInformation versions) throws FHIRException, IOException {
    if (Common.isNetworkPath(src)) {
      String v = null;
      if (src.contains("|")) {
        v = src.substring(src.indexOf("|") + 1);
        src = src.substring(0, src.indexOf("|"));
      }
      String pid = getPackageCacheManager().getPackageId(src);
      if (!Utilities.noString(pid)) {
        versions.see(fetchVersionByPackage(pid + (v == null ? "" : "#" + v)), "Package " + src);
        return null;
      } else {
        return fetchVersionFromUrl(src + (v == null ? "" : "|" + v), explore, versions);
      }
    }

    //anchored package name patterns, safe
    boolean isPackageRef = src.matches(FilesystemPackageCacheManager.PACKAGE_REGEX) || src.matches(FilesystemPackageCacheManager.PACKAGE_VERSION_REGEX);
    File f = ManagedFileAccess.file(Utilities.path(src));
    if (f.exists()) {
      if (f.isDirectory() && ManagedFileAccess.file(Utilities.path(src, "package.tgz")).exists()) {
        versions.see(loadPackageForVersion(ManagedFileAccess.inStream(Utilities.path(src, "package.tgz"))), "Package " + src);
        return null;
      }
      if (f.isDirectory() && ManagedFileAccess.file(Utilities.path(src, "igpack.zip")).exists())
        return readZip(ManagedFileAccess.inStream(Utilities.path(src, "igpack.zip")));
      if (f.isDirectory() && ManagedFileAccess.file(Utilities.path(src, "validator.pack")).exists())
        return readZip(ManagedFileAccess.inStream(Utilities.path(src, "validator.pack")));
      if (f.isDirectory())
        return scanDirectory(f, recursive);
      if (src.endsWith(".tgz")) {
        versions.see(loadPackageForVersion(ManagedFileAccess.inStream(src)), "Package " + src);
        return null;
      }
      if (src.endsWith(".pack"))
        return readZip(ManagedFileAccess.inStream(src));
      if (src.endsWith("igpack.zip"))
        return readZip(ManagedFileAccess.inStream(src));
      FhirFormat fmt = ResourceChecker.checkIsResource(getContext(), FileUtilities.fileToBytes(f), src, true);
      if (fmt != null) {
        Map<String, ByteProvider> res = new HashMap<String, ByteProvider>();
        res.put(FileUtilities.changeFileExt(src, "." + fmt.getExtension()), ByteProvider.forFile(src));
        return res;
      }
    } else if (isPackageRef && !src.endsWith(".zip") && !src.endsWith(".tgz")) {
      versions.see(fetchVersionByPackage(src), "Package " + src);
      return null;
    }
    throw new FHIRException("Unable to find/resolve/read -ig " + src);
  }


  private Map<String, ByteProvider> fetchByPackage(String src, boolean loadInContext) throws FHIRException, IOException {
    NpmPackage pi;
    
    if (directProvider != null) {
      InputStream stream = directProvider.fetchByPackage(src);
      if (stream != null) {
        pi = NpmPackage.fromPackage(stream);
        return loadPackage(pi, loadInContext);
      }
    }
    String id = src;
    String version = null;
    if (src.contains("#")) {
      id = src.substring(0, src.indexOf("#"));
      version = src.substring(src.indexOf("#") + 1);
    }
    if (version == null) {
      version = getPackageCacheManager().getLatestVersion(id, false);
    } else if (VersionUtilities.isSemVerWithWildcards(version)) {
      version = getPackageCacheManager().getLatestVersion(id, version);
    }
    if (version == null) {
      pi = getPackageCacheManager().loadPackageFromCacheOnly(id);
      if (pi != null)
        log.info("   ... Using version " + pi.version());
    } else
      pi = getPackageCacheManager().loadPackage(id, version);
    if (pi == null) {
      throw new FHIRException("Unable to find package "+src);
    } else
      return loadPackage(pi, loadInContext);
  }

  private Map<String, ByteProvider> loadPackage(InputStream stream, String name, boolean loadInContext) throws FHIRException, IOException {
    return loadPackage(NpmPackage.fromPackage(stream), loadInContext);
  }

  /**
   * Load the dependencies of a package into the context, and return the files of the package itself.
   *
   * @param pi the package
   * @param loadInContext whether to load the package itself into the context. This does not apply to its dependencies:
   *      those that are not loaded yet are always loaded into the context, except for core packages
   *
   * @return the files of the package by name, without the files of its dependencies
   * @throws FHIRException
   * @throws IOException
   */
  public Map<String, ByteProvider> loadPackage(NpmPackage pi, boolean loadInContext) throws FHIRException, IOException {
    Map<String, ByteProvider> res = new HashMap<String, ByteProvider>();
    for (String s : pi.dependencies()) {
      if (s.endsWith(".x") && s.length() > 2) {
        String packageMajorMinor = s.substring(0, s.length() - 2);
        boolean found = false;
        for (String loadedPackage : getContext().getLoadedPackages()) {
          if (loadedPackage.startsWith(packageMajorMinor)) {
            found = true;
            break;
          }
        }
        if (found)
          continue;
      }
      if (!getContext().getLoadedPackages().contains(s)) {
        if (!VersionUtilities.isCorePackage(s)) {
          log.info("+  .. load IG from " + s);
          fetchByPackage(s, true);
        }
      }
    }

    if (!pi.isCoreExamples()) {
      if (loadInContext) {
        //      getContext().getLoadedPackages().add(pi.name() + "#" + pi.version());
        getContext().loadFromPackage(pi, ValidatorUtils.loaderForVersion(context.getModelContext(), pi.fhirVersion()));
      }
      for (String s : pi.listResources("CodeSystem", "ConceptMap", "ImplementationGuide", "CapabilityStatement", "SearchParameter", "Conformance", "StructureMap", "ValueSet", "StructureDefinition")) {
        res.put(s, pi.getProvider("package", s));
      }
    }
    String ini = "[FHIR]\r\nversion=" + pi.fhirVersion() + "\r\n";
    res.put("version.info", ByteProvider.forBytes(ini.getBytes()));
    return res;
  }

  private Map<String, ByteProvider> resolvePackage(String id, String v, boolean loadInContext) throws FHIRException, IOException {
    NpmPackage pi = getPackageCacheManager().loadPackage(id, v);
    if (pi != null && v == null)
      log.info("   ... Using version " + pi.version());
    return loadPackage(pi,  loadInContext);
  }

  private String readInfoVersion(ByteProvider bs) throws IOException {
    String is = FileUtilities.bytesToString(bs.getBytes());
    is = is.trim();
    IniFile ini = new IniFile(new ByteArrayInputStream(FileUtilities.stringToBytes(is)));
    return ini.getStringProperty("FHIR", "version");
  }

  private byte[] fetchFromUrlSpecific(String source, String contentType, boolean optional, List<String> errors) throws FHIRException, IOException {
    try {
      try {
        // try with cache-busting option and then try without in case the server doesn't support that
        HTTPResult res = ManagedWebAccess.get(Arrays.asList("web"),source + "?nocache=" + System.currentTimeMillis(), contentType);
        res.checkThrowException();
        return res.getContent();
      } catch (Exception e) {
        HTTPResult res = ManagedWebAccess.get(Arrays.asList("web"), source, contentType);
        res.checkThrowException();
        return res.getContent();
      }
    } catch (IOException e) {
      if (errors != null) {
        errors.add("Error accessing " + source + ": " + e.getMessage());
      }
      if (optional)
        return null;
      else
        throw e;
    }
  }

  private Map<String, ByteProvider> fetchVersionFromUrl(String src,
                                                  boolean explore,
                                                  VersionSourceInformation versions) throws FHIRException, IOException {
    if (src.endsWith(".tgz")) {
      versions.see(loadPackageForVersion(fetchFromUrlSpecific(src, false)), "From Package " + src);
      return null;
    }
    if (src.endsWith(".pack"))
      return readZip(fetchFromUrlSpecific(src, false));
    if (src.endsWith("igpack.zip"))
      return readZip(fetchFromUrlSpecific(src, false));

    InputStream stream = null;
    if (explore) {
      stream = fetchFromUrlSpecific(Utilities.pathURL(src, "package.tgz"), true);
      if (stream != null) {
        versions.see(loadPackageForVersion(stream), "From Package at " + src);
        return null;
      }
      // todo: these options are deprecated - remove once all IGs have been rebuilt post R4 technical correction
      stream = fetchFromUrlSpecific(Utilities.pathURL(src, "igpack.zip"), true);
      if (stream != null)
        return readZip(stream);
      stream = fetchFromUrlSpecific(Utilities.pathURL(src, "validator.pack"), true);
      if (stream != null)
        return readZip(stream);
      stream = fetchFromUrlSpecific(Utilities.pathURL(src, "validator.pack"), true);
      //// -----
    }

    // ok, having tried all that... now we'll just try to access it directly
    byte[] cnt;
    if (stream == null)
      cnt = fetchFromUrlSpecific(src, "application/json", true, null);
    else
      cnt = FileUtilities.streamToBytes(stream);

    FhirFormat fmt = ResourceChecker.checkIsResource(getContext(), cnt, src, true);
    if (fmt != null) {
      Map<String, ByteProvider> res = new HashMap<String, ByteProvider>();
      res.put(FileUtilities.changeFileExt(src, "." + fmt.getExtension()), ByteProvider.forBytes(cnt));
      return res;
    }
    String fn = Utilities.path("[tmp]", "fetch-resource-error-content.bin");
    FileUtilities.bytesToFile(cnt, fn);
    log.error("Error Fetching " + src);
    log.error("Some content was found, saved to " + fn);
    log.error("1st 100 bytes = " + presentForDebugging(cnt));
    throw new FHIRException("Unable to find/resolve/read " + (explore ? "-ig " : "") + src);
  }

  private String fetchVersionByPackage(String src) throws FHIRException, IOException {
    String id = src;
    String version = null;
    if (src.contains("#")) {
      id = src.substring(0, src.indexOf("#"));
      version = src.substring(src.indexOf("#") + 1);
    }
    if (version == null) {
      version = getPackageCacheManager().getLatestVersion(id, false);
    }
    NpmPackage pi = null;
    if (version == null) {
      pi = getPackageCacheManager().loadPackageFromCacheOnly(id);
      if (pi != null)
        log.info("   ... Using version " + pi.version());
    } else
      pi = getPackageCacheManager().loadPackage(id, version);
    if (pi == null) {
      throw new FHIRException("Unable to resolve package "+src);
    } else {
      return pi.fhirVersion();
    }
  }

  private Map<String, ByteProvider> fetchFromUrl(String src, boolean explore) throws FHIRException, IOException {
    if (src.endsWith(".tgz"))
      return loadPackage(fetchFromUrlSpecific(src, false), src, false);
    if (src.endsWith(".pack"))
      return readZip(fetchFromUrlSpecific(src, false));
    if (src.endsWith("igpack.zip"))
      return readZip(fetchFromUrlSpecific(src, false));

    InputStream stream = null;
    if (explore) {
      stream = fetchFromUrlSpecific(Utilities.pathURL(src, "package.tgz"), true);
      if (stream != null) {
        try {
          return loadPackage(stream, Utilities.pathURL(src, "package.tgz"), false);
        } catch (Exception e) {
          // nothing
        }
      }    
    }

    // ok, having tried all that... now we'll just try to access it directly
    byte[] cnt;
    List<String> errors = new ArrayList<>();
    cnt = fetchFromUrlSpecific(src, "application/json", true, errors);
    if (cnt == null) {
      cnt = fetchFromUrlSpecific(src, "application/xml", true, errors);
    }
    if (cnt == null) {
      throw new FHIRException("Unable to fetch content from " + src + " (" + errors.toString() + ")");

    }
    FhirFormat fmt = checkFormat(cnt, src);
    if (fmt != null) {
      Map<String, ByteProvider> res = new HashMap<>();
      res.put(FileUtilities.changeFileExt(src, "." + fmt.getExtension()), ByteProvider.forBytes(cnt));
      return res;
    }
    throw new FHIRException("Unable to read content from " + src + ": cannot determine format");
  }

  private boolean isIgnoreFile(File ff) {
    if (ff.getName().startsWith(".")) {
      return true;
    }
    return Utilities.existsInList(Utilities.getFileExtension(ff.getName()).toLowerCase(), IGNORED_EXTENSIONS);
  }

  private Map<String, ByteProvider> scanDirectory(File f, boolean recursive) throws IOException {
    Map<String, ByteProvider> res = new HashMap<>();
    List<File> folders = new ArrayList<>();
    for (File ff : f.listFiles()) {
      if (ff.isDirectory() && recursive) {
        // the .git folder of a checkout is not content (the folder itself: a path such as name.github.io is fine)
        if (!".git".equals(ff.getName())) {
          folders.add(ff);
        }
      } else if (!ff.isDirectory() && !isIgnoreFile(ff)) {
        FhirFormat fmt = ResourceChecker.checkIsResource(getContext(), FileUtilities.fileToBytes(ff), ff.getAbsolutePath(), true);
        if (fmt != null) {
          res.put(FileUtilities.changeFileExt(ff.getName(), "." + fmt.getExtension()), ByteProvider.forFile(ff));
        }
      }
    }
    for (File ff : folders) {
      for (Map.Entry<String, ByteProvider> e : scanDirectory(ff, true).entrySet()) {
        // files in different folders can have the same name. All of them are loaded: the name of one that
        // is already there is kept, and the other gets the name of its folder in front
        String key = e.getKey();
        while (res.containsKey(key)) {
          key = ff.getName() + "/" + key;
        }
        res.put(key, e.getValue());
      }
    }
    return res;
  }

  private String resolvePackageForVersion(String id, String v) throws FHIRException, IOException {
    NpmPackage pi = getPackageCacheManager().loadPackage(id, v);
    return pi.fhirVersion();
  }

  private String presentForDebugging(byte[] cnt) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < Integer.min(cnt.length, 50); i++) {
      b.append(Integer.toHexString(cnt[i]));
    }
    return b.toString();
  }

  private FhirFormat checkFormat(byte[] cnt, String filename) throws IOException {
    String text = FileUtilities.bytesToString(cnt);
    log.info("   ..Detect format for " + filename);
    try {
      org.hl7.fhir.utilities.json.parser.JsonParser.parseObject(cnt);
      return FhirFormat.JSON;
    } catch (Exception e) {
      log.debug("Not JSON: " + e.getMessage());
    }
    try {
      ValidatorUtils.parseXml(cnt);
      return FhirFormat.XML;
    } catch (Exception e) {
      log.debug("Not XML: " + e.getMessage());
    }
    try {
      new Turtle().parse(FileUtilities.bytesToString(cnt));
      return FhirFormat.TURTLE;
    } catch (Exception e) {
      log.debug("Not Turtle: " + e.getMessage());
    }
    try {
      new StructureMapTools(getContext(), null, null).parse(FileUtilities.bytesToString(cnt), null);
      return FhirFormat.TEXT;
    } catch (Exception e) {
      log.debug("Not Text: " + e.getMessage());
    }
    log.debug("     .. not a resource: " + filename);
    return null;
  }

  private boolean exemptFile(String fn) {
    return Utilities.existsInList(fn, EXEMPT_FILES);
  }

  protected Resource loadFileWithErrorChecking(String version, Map.Entry<String, ByteProvider> t, String fn) {
    log.debug("* load file: " + fn);
    Resource r = null;
    try {
      r = loadResourceByVersion(version, t.getValue().getBytes(), fn);
      log.debug(" .. success");
    } catch (Exception e) {
      log.error("* load file: " + fn + " - ignored due to error: " + (e.getMessage() == null ? " (null - NPE)" : e.getMessage()));
      if (isDebug() || ((e.getMessage() != null && e.getMessage().contains("cannot be cast")))) {
       log.debug(e.getMessage(), e);
      }
      // no need to see this unless debugging? log.error(e.getMessage(), e);
    }
    return r;
  }

  /** whether loadResourceByVersion() reads resources of this FHIR version */
  public static boolean loadsResourcesOfVersion(String fhirVersion) {
    return fhirVersion != null && Utilities.startsWithInList(fhirVersion, "1.0", "1.4", "3.0", "4.0", "4.1", "4.3", "5.0", "6.0");
  }

  public Resource loadResourceByVersion(String fhirVersion, byte[] content, String fn) throws IOException, FHIRException {
    Resource r;
    if (fhirVersion.startsWith("3.0")) {
      org.hl7.fhir.dstu3.model.Resource res;
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        res = new org.hl7.fhir.dstu3.formats.XmlParser().parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        res = new org.hl7.fhir.dstu3.formats.JsonParser().parse(new ByteArrayInputStream(content));
      else
        throw new FHIRException("Unsupported format for " + fn);
      r = VersionConvertorFactory_30_N.convertResource(res);
    } else if (fhirVersion.startsWith("4.0")) {
      org.hl7.fhir.r4.model.Resource res;
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        res = new org.hl7.fhir.r4.formats.XmlParser().parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        res = new org.hl7.fhir.r4.formats.JsonParser().parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".txt") || fn.endsWith(".map")  || fn.endsWith(".fml"))
        res = new org.hl7.fhir.r4.utils.StructureMapUtilities(org.hl7.fhir.r4.context.SimpleWorkerContext.fromNothing()).parse(new String(content), fn);
      else
        throw new FHIRException("Unsupported format for " + fn);
      r = VersionConvertorFactory_40_N.convertResource(res);
    } else if (fhirVersion.startsWith("4.3") || fhirVersion.startsWith("4.1")) {
      org.hl7.fhir.r4b.model.Resource res;
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        res = new org.hl7.fhir.r4b.formats.XmlParser().parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        res = new org.hl7.fhir.r4b.formats.JsonParser().parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".txt") || fn.endsWith(".map")  || fn.endsWith(".fml"))
        res = new org.hl7.fhir.r4b.utils.structuremap.StructureMapUtilities(org.hl7.fhir.r4b.context.SimpleWorkerContext.fromNothing()).parse(new String(content), fn);
      else
        throw new FHIRException("Unsupported format for " + fn);
      r = VersionConvertorFactory_43_N.convertResource(res);
    } else if (fhirVersion.startsWith("1.4")) {
      org.hl7.fhir.dstu2016may.model.Resource res;
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        res = new org.hl7.fhir.dstu2016may.formats.XmlParser().parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        res = new org.hl7.fhir.dstu2016may.formats.JsonParser().parse(new ByteArrayInputStream(content));
      else
        throw new FHIRException("Unsupported format for " + fn);
      r = VersionConvertorFactory_14_N.convertResource(res);
    } else if (fhirVersion.startsWith("1.0")) {
      org.hl7.fhir.dstu2.model.Resource res;
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        res = new org.hl7.fhir.dstu2.formats.XmlParser().parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        res = new org.hl7.fhir.dstu2.formats.JsonParser().parse(new ByteArrayInputStream(content));
      else
        throw new FHIRException("Unsupported format for " + fn);
      r = VersionConvertorFactory_10_N.convertResource(res, new org.hl7.fhir.convertors.misc.IGR2ConvertorAdvisor5());
    } else if (fhirVersion.startsWith("5.0")) {
      org.hl7.fhir.r5.model.Resource res;
      r = null;
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        res = new org.hl7.fhir.r5.formats.XmlParser().parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        res = new org.hl7.fhir.r5.formats.JsonParser().parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".txt") || fn.endsWith(".map") || fn.endsWith(".fml")) {
        res = null; // we can't use the old R5 code here -so we just treat it as R6. This will become painful later
        r = new StructureMapTools(context).parse(new String(content), fn);
      } else
        throw new FHIRException("Unsupported format for " + fn);
      if (r == null) {
        r = VersionConvertorFactory_50_N.convertResource(res);
      }
    } else if (fhirVersion.startsWith("6.0")) {
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        r = new XmlParser(context.getModelContext()).parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        r = new JsonParser(context.getModelContext()).parse(new ByteArrayInputStream(content));
      else if (fn.endsWith(".txt"))
        r = new StructureMapTools(getContext(), null, null).parse(FileUtilities.bytesToString(content), fn);
      else if (fn.endsWith(".map") || fn.endsWith(".fml"))
        r = new StructureMapTools(context).parse(new String(content), fn);
      else
        throw new FHIRException("Unsupported format for " + fn);
    } else
      throw new FHIRException("Unsupported version " + fhirVersion);
    return r;
  }

  @Override
  public void load(Content cnt) throws FHIRException, IOException {
    Resource res = loadResourceByVersion(version, cnt.getFocus().getBytes(), cnt.getExampleFileName());
    context.cacheResource(res);
  }


  public void loadPackage(String idAndVer) throws IOException {
    NpmPackage npm = packageCacheManager.loadPackage(idAndVer);
    if (npm == null) {
      throw new FHIRException("Unable to load package " + idAndVer);
    }
    for (String s : npm.dependencies()) {
      if (!getContext().getLoadedPackages().contains(s)) {
//        if (!VersionUtilities.isCorePackage(s)) {
//          loadIg(igs, binaries, s, false);
//        }
      }
    }
    StringBuilder packageLoadLine = new StringBuilder();
    packageLoadLine.append("  Load " + idAndVer);
    if (!idAndVer.contains("#")) {
      packageLoadLine.append("#" + npm.version());
    }
    IContextResourceLoaderN loader = loaderForPackage(npm);
    loader.setPatchUrls(VersionUtilities.isCorePackage(npm.id()));
    int count = getContext().loadFromPackage(npm, loader);
    log.info(packageLoadLine + " - " + count + " resources (" + getContext().clock().milestone() + ")");
  }

  private IContextResourceLoaderN loaderForPackage(NpmPackage npm) {
    IContextResourceLoaderN loader = ValidatorUtils.loaderForVersion(context.getModelContext(), npm.fhirVersion());
    if (loader == null) {
      throw new FHIRException("Unable to load package " + npm.name() + "#" + npm.version() + ": its FHIR version " + npm.fhirVersion() + " is not supported");
    }
    return loader;
  }

  @Override
  public IContextResourceLoaderN makeLoaderN(IModelContext context, String version) {
    return ValidatorUtils.loaderForVersion(context, version);
  }

}
