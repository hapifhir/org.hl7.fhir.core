package org.hl7.fhir.standalone.testing;

import lombok.extern.slf4j.Slf4j;
import org.fhir.ucum.UcumEssenceService;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.context.IContextResourceLoaderN;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyCache;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.npm.BasePackageCacheManager.InputStreamWithSrc;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager.IPackageProvider;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.tests.BaseTestingUtilities;
import org.hl7.fhir.utilities.tests.TestConfig;
import org.hl7.fhir.utilities.tests.TestConstants;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@Slf4j
public class TestingUtilities extends BaseTestingUtilities {

  public static class PackageProvider implements IPackageProvider {

    @Override
    public boolean handlesPackage(String id, String version) {
      return id.equals("hl7.fhir.r5.core");
    }

    @Override
    public InputStreamWithSrc provide(String id, String version) throws IOException {
      return new InputStreamWithSrc(TestingUtilities.loadR5CorePackageSource(), "Test Case Repository", "5.0.0");
    }

  }

  /**
   * The contexts that getSharedWorkerContext() hands out, by FHIR version (major.minor).
   *
   * Not thread safe, and neither is what's in it. The map is a plain HashMap that is filled on first use with no
   * locking, and the contexts are not sealed: they are shared by every test class that asks for one, they load
   * resources lazily and generate snapshots on first use, and some tests add to them. Building a context here also
   * changes settings that apply to the whole JVM (TerminologyCache.setCacheErrors(), the package provider that
   * injectCorePackageLoader() sets). So test classes that use TestingUtilities must not be run in parallel: one
   * thread at a time. A test that needs a context for more than one thread makes its own and seals it
   * (see BaseWorkerContext.seal())
   */
  static public Map<String, SimpleWorkerContext> sharedContexts;

  final static public String DEFAULT_CONTEXT_VERSION = "6.0.0-snapshot1";

  /** Get an existing instantiation of a WorkerContext if available
   *
   * This uses the DEFAULT_CONTEXT_VERSION
   * */
  public static SimpleWorkerContext getSharedWorkerContext() {
    return getSharedWorkerContext(DEFAULT_CONTEXT_VERSION);
  }

  /**
   * Get an existing instantiation of a WorkerContext if available
   *
   * Not thread safe: see sharedContexts. Test classes that use this must not run in parallel
   *
   * @param fhirVersion FHIR Version to get context for
   * @return
   */
  public static SimpleWorkerContext getSharedWorkerContext(String fhirVersion) {
    if (!Utilities.existsInList(fhirVersion, "1.0.2", "3.0.1", "4.0.1", "4.3.0", "5.0.0", "6.0.0-snapshot1")) {
      throw new Error("illegal version: "+fhirVersion);
      
    }
    
    String normalizedVersion = VersionUtilities.getMajMin(fhirVersion);
    if (sharedContexts == null) {
      sharedContexts = new HashMap<>();
    }
    if (!sharedContexts.containsKey(normalizedVersion)) {
      SimpleWorkerContext sharedContext = getWorkerContext(fhirVersion);
        sharedContexts.put(normalizedVersion, sharedContext);
    }
    return sharedContexts.get(normalizedVersion);
  }

  public static SimpleWorkerContext getWorkerContext(String fhirVersion) {

    FilesystemPackageCacheManager pcm;
    try {
      pcm = new FilesystemPackageCacheManager.Builder().build();
      SimpleWorkerContext sharedContext = null;
      sharedContext = getWorkerContext(pcm.loadPackage(VersionUtilities.packageForVersion(fhirVersion), fhirVersion));
      sharedContext.setUcumService(new UcumEssenceService(TestingUtilities.loadTestResourceStream("ucum", "ucum-essence.xml")));
      sharedContext.setExpansionParameters(new Parameters());
      if (!sharedContext.hasPackage("hl7.terminology.r5", null)) {
        NpmPackage utg = pcm.loadPackage("hl7.terminology.r5");
        log.info("Loading THO: "+utg.name()+"#"+utg.version());
        sharedContext.loadFromPackage(utg, new TestPackageLoader(Utilities.stringSet("CodeSystem", "ValueSet", "NamingSystem"), sharedContext, utg));
      } 
      if (!sharedContext.hasPackage("hl7.fhir.uv.extensions", null)) {
        NpmPackage ext = pcm.loadPackage("hl7.fhir.uv.extensions", ExtensionDefinitions.EXTENSIONS_WORKING_VERSION);
        log.info("Loading Extensions: "+ext.name()+"#"+ext.version());
        sharedContext.loadFromPackage(ext, new TestPackageLoader(Utilities.stringSet("CodeSystem", "ValueSet", "StructureDefinition"), sharedContext, ext));
      }
      return sharedContext;
    } catch (Exception e) {
      e.printStackTrace();
      throw new Error(e);
    }
  }

  private static InputStream loadR5CorePackageSource() throws IOException {
    return TestingUtilities.loadTestResourceStream("r5", "packages", "hl7.fhir.r5.core.tgz");
  }

  public static String getTerminologyCacheDirectory() {
    return TestConfig.getInstance().getTxCacheDirectory("org.hl7.fhir.r5");
  }

  public static SimpleWorkerContext getWorkerContext(NpmPackage npmPackage) throws Exception {
    ModelContext mc = ModelContext.fullCoreContext();
    SimpleWorkerContext swc = new SimpleWorkerContext.SimpleWorkerContextBuilder(mc).withAllowLoadingDuplicates(true).withUserAgent(TestConstants.USER_AGENT)
        .withTerminologyCachePath(getTerminologyCacheDirectory()).fromPackage(npmPackage, new TestPackageLoader(SimpleWorkerContext.defaultTypesToLoad(), mc, npmPackage));
    TerminologyCache.setCacheErrors(true);
    return swc;
  }

  public static SimpleWorkerContext getWorkerContext(NpmPackage npmPackage, IContextResourceLoaderN loader) throws Exception {
    SimpleWorkerContext swc = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).withAllowLoadingDuplicates(true).withUserAgent(TestConstants.USER_AGENT)
        .withTerminologyCachePath(getTerminologyCacheDirectory()).fromPackage(npmPackage, loader, true);
    TerminologyCache.setCacheErrors(true);
    return swc;
  }

  static public String fixedpath;
  static public String contentpath;

  public static String home() throws IOException {
    if (fixedpath != null)
      return fixedpath;
    String s = System.getenv("FHIR_HOME");
    if (!Utilities.noString(s))
      return s;
    s = "C:\\work\\org.hl7.fhir\\build";
    // #TODO - what should we do with this?
    s = "/Users/jamesagnew/git/fhir";
    if (ManagedFileAccess.file(s).exists())
      return s;
    throw new Error("FHIR Home directory not configured");
  }


  public static String content() throws IOException {
    if (contentpath != null)
      return contentpath;
    String s = "R:\\fhir\\publish";
    if (ManagedFileAccess.file(s).exists())
      return s;
    return Utilities.path(home(), "publish");
  }

  // diretory that contains all the US implementation guides
  public static String us() throws IOException {
    if (fixedpath != null)
      return fixedpath;
    String s = System.getenv("FHIR_HOME");
    if (!Utilities.noString(s))
      return s;
    s = "C:\\work\\org.hl7.fhir.us";
    if (ManagedFileAccess.file(s).exists())
      return s;
    throw new Error("FHIR US directory not configured");
  }

  public static void injectCorePackageLoader() {
    FilesystemPackageCacheManager.setPackageProvider(new PackageProvider());
  }

  public static boolean runningAsSurefire() {
    return "true".equals(System.getProperty("runningAsSurefire") != null ? System.getProperty("runningAsSurefire").toLowerCase(Locale.ENGLISH) : "");
  }
}