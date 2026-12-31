package org.hl7.fhir.standalone.context;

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

import ca.uhn.fhir.parser.DataFormatException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.extern.slf4j.Slf4j;
import lombok.*;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.exceptions.TerminologyServiceException;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.Bundle.BundleEntryComponent;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.fml.StructureMap;
import org.hl7.fhir.model.fml.StructureMap.StructureMapModelModeVS;
import org.hl7.fhir.model.fml.StructureMap.StructureMapStructureComponent;
import org.hl7.fhir.model.utilities.JurisdictionUtilities;
import org.hl7.fhir.model.utilities.formats.IParser;
import org.hl7.fhir.services.client.ITerminologyClientFactoryN;
import org.hl7.fhir.services.client.TerminologyClientR6;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.hl7.fhir.services.context.IContextResourceLoaderN;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.context.PackageResourceLoader;
import org.hl7.fhir.services.utilities.PackageHackerRN;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.services.xver.XVerExtensionManagerFactory;
import org.hl7.fhir.utilities.HTMLClientLogger;
import org.hl7.fhir.utilities.TextClientLogger;
import org.hl7.fhir.utilities.filesystem.CSFileInputStream;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.hl7.fhir.utilities.npm.BasePackageCacheManager;
import org.hl7.fhir.utilities.npm.IPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.npm.NpmPackage.PackageResourceInformation;
import org.hl7.fhir.utilities.npm.PackageLoadController;
import org.hl7.fhir.utilities.*;

import java.io.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.*;

/**
 * This is a stand alone implementation of worker context for use inside a tool.
 * It loads from the validation package (validation-min.xml.zip), and has a 
 * very light client to connect to an open unauthenticated terminology service
 *
 * Meant to be thread safe once it is sealed, but not yet safe to rely on - see BaseWorkerContext, and "Thread Safety"
 * in the README.
 */

@Slf4j

public class SimpleWorkerContext extends BaseWorkerContext implements IWorkerContext {

  public interface ILoaderFactory {

    IContextResourceLoaderN makeLoaderN(IModelContext context, String version);
  }

  @Deprecated(forRemoval = true)
  public interface IValidatorFactory {
    IResourceValidator makeValidator(IWorkerContext ctxt) throws FHIRException;
    IResourceValidator makeValidator(IWorkerContext ctxts, XVerExtensionManager xverManager) throws FHIRException;
  }

  public class InternalCanonicalResourceProxy extends CanonicalResourceProxy {

    public InternalCanonicalResourceProxy(String type, String id, String url, String version) {
      super(type, id, url, version, null, null, null);
    }

    @Override
    public CanonicalResource loadResource() throws FHIRException {
      throw new Error("not done yet");
    }

  }

  public interface ILoadFilter {
    boolean isOkToLoad(Resource resource);
    boolean isOkToLoad(String resourceType);
  }

  private String revision;
  private String date;
  private boolean progress;

  private final List<String> loadedPackages = new ArrayList<>(); // id#version. Guarded by itself: packages are loaded into a sealed context too
  // The packages that are being loaded now (id#version), and the thread that is loading each. Guarded by loadedPackages,
  // which is also what a thread that wants one of them waits on (see startLoadingPackage())
  private final Map<String, Thread> loadingPackages = new HashMap<>();
  private boolean canNoTS;
  private volatile XVerExtensionManager xverManager; // made when the context is sealed, or on first use before that
  private boolean allowLazyLoading = true;
  private IPackageCacheManager packageCacheManager;
  @Getter private ILoaderFactory loaderFactory;
  @Getter PackageLoadController packageLoadController;
  @Getter private IValidatorFactory validatorFactory;

  private SimpleWorkerContext(IModelContext context) throws IOException, FHIRException {
    super(context);
    packageLoadController = new PackageLoadController();
  }

  private SimpleWorkerContext() throws IOException, FHIRException {
    super(ModelContext.fullCoreContext());
    packageLoadController = new PackageLoadController();
  }

  private SimpleWorkerContext(IModelContext context, Locale locale) throws IOException, FHIRException {
    super(context, locale);
    packageLoadController = new PackageLoadController();
  }

  public SimpleWorkerContext(SimpleWorkerContext other) throws IOException, FHIRException {
    super(other.modelContext);
    copy(other);
  }

  @Override
  protected BaseWorkerContext newStagingCopy() throws IOException, FHIRException {
    return new SimpleWorkerContext(this);
  }

  private SimpleWorkerContext(SimpleWorkerContext other, Locale locale) throws IOException, FHIRException {
    super(other.modelContext, locale);
    copy(other);
  }
  
  protected void copy(SimpleWorkerContext other) {
    super.copy(other);
    addBinaries(other);
    version = other.version;
    revision = other.revision;
    date = other.date;
    progress = other.progress;
    loadedPackages.addAll(other.getLoadedPackages());
    canNoTS = other.canNoTS;
    // not the other's cross-version extension manager: that one works on the other context. This gets its own
    allowLazyLoading = other.allowLazyLoading;
    packageCacheManager = other.packageCacheManager;
    loaderFactory = other.loaderFactory;
    packageLoadController = other.packageLoadController.copy();
  }

  // -- Initializations
  @AllArgsConstructor(access = AccessLevel.PRIVATE)
  public static class SimpleWorkerContextBuilder {

    @Getter
    private IModelContext context;

    @With
    private final String terminologyCachePath;
    @With
    private final boolean cacheTerminologyClientErrors;
    @With
    private final boolean alwaysUseTerminologyServer;
    @With
    private final boolean readOnlyCache;

    @With
    private final Locale locale;

    @With
    private final String userAgent;

    @With
    private final boolean allowLoadingDuplicates;

    @With
    private final ILoggingService loggingService;
    private boolean defaultExpParams;

    public SimpleWorkerContextBuilder(IModelContext context) {
      this.context = context;
      cacheTerminologyClientErrors = false;
      alwaysUseTerminologyServer = false;
      readOnlyCache = false;
      terminologyCachePath = null;
      locale = null;
      userAgent = null;
      allowLoadingDuplicates = false;
      loggingService = new org.hl7.fhir.utilities.logging.Slf4JLoggingService(log);
    }

    private SimpleWorkerContext getSimpleWorkerContextInstance() throws IOException {
      if (locale != null) {
        return new SimpleWorkerContext(context, locale);
      } else {
        return new SimpleWorkerContext(context);
      }
    }

    public SimpleWorkerContext build() throws IOException {
      SimpleWorkerContext context = getSimpleWorkerContextInstance();
      return build(context);
    }

    private SimpleWorkerContext build(SimpleWorkerContext context) throws IOException {
      if (VersionUtilities.isR2Ver(context.getFHIRVersion()) || VersionUtilities.isR2Ver(context.getFHIRVersion())) {
        log.warn("As of end 2024, FHIR R2 (version "+context.getFHIRVersion()+") is no longer officially supported.");
      }
      context.initTxCache(terminologyCachePath);
      context.setUserAgent(userAgent);
      context.setLogger(loggingService);
      context.cacheResource(new org.hl7.fhir.model.core.formats.JsonParser(context.getModelContext()).parse(MagicResources.spdxCodesAsData()));
      if (defaultExpParams) {
        context.setExpansionParameters(makeExpProfile());
      }
      return context;
    }

    public SimpleWorkerContext fromPackage(NpmPackage pi) throws IOException, FHIRException {
      return fromPackage(pi, null);
    }

    /**
     * As for fromPackage(pi), but using the loader provided (e.g. so that it can set web paths).
     * Unlike fromPackage(pi, loader, genSnapshots), this doesn't finish loading
     */
    public SimpleWorkerContext fromPackage(NpmPackage pi, IContextResourceLoaderN loader) throws IOException, FHIRException {
      SimpleWorkerContext context = getSimpleWorkerContextInstance();
      context.setAllowLoadingDuplicates(allowLoadingDuplicates);
      context.terminologyClientManager.setFactory(TerminologyClientR6.factory());
      context.loadFromPackage(pi, loader, true);
      return build(context);
    }
    
    private Parameters makeExpProfile() {
      // The cache-id is no longer sent as an expansion parameter; it travels as the
      // X-Cache-Id HTTP header, set only when a server-side cache has actually been
      // started via $cache-control?mode=start (see TerminologyClientContext, gated by
      // canUseCacheId). Injecting a random cache-id parameter here made upgraded tx
      // servers reject the request with "the cache '<id>' is not known to this server".
      return new Parameters();
    }

    public SimpleWorkerContext fromPackage(NpmPackage pi, IContextResourceLoaderN loader, boolean genSnapshots) throws IOException, FHIRException {
      SimpleWorkerContext context = getSimpleWorkerContextInstance();
      context.setAllowLoadingDuplicates(allowLoadingDuplicates);      
      context.version = pi.fhirVersion();
      if (loader != null) {
        context.terminologyClientManager.setFactory(loader.txFactory());
      }
      context.loadFromPackage(pi, loader, true);
      context.finishLoading(genSnapshots);
      if (defaultExpParams) {
        context.setExpansionParameters(makeExpProfile());
      }
      return build(context);
    }

    /**
     * Load the working context from the validation pack
     *
     * @param path
     *           filename of the validation pack
     * @return
     * @throws IOException
     * @throws FileNotFoundException
     * @throws FHIRException
     * @throws Exception
     */
    public  SimpleWorkerContext fromPack(String path) throws IOException, FHIRException {
      SimpleWorkerContext context = getSimpleWorkerContextInstance();
      context.setAllowLoadingDuplicates(allowLoadingDuplicates);
      context.loadFromPack(path, null);
      return build(context);
    }

    public SimpleWorkerContext fromPack(String path, IContextResourceLoaderN loader) throws IOException, FHIRException {
      SimpleWorkerContext context = getSimpleWorkerContextInstance();
      context.loadFromPack(path, loader);
      return build(context);
    }

    public SimpleWorkerContext fromClassPath() throws IOException, FHIRException {
      SimpleWorkerContext context = getSimpleWorkerContextInstance();
      context.loadFromStream(SimpleWorkerContext.class.getResourceAsStream("validation.json.zip"), null);
      return build(context);
    }

    public SimpleWorkerContext fromClassPath(String name) throws IOException, FHIRException {
      SimpleWorkerContext context = getSimpleWorkerContextInstance();
      InputStream s = SimpleWorkerContext.class.getResourceAsStream("/" + name);
      context.setAllowLoadingDuplicates(allowLoadingDuplicates);
      context.loadFromStream(s, null);
      return build(context);
    }

    public SimpleWorkerContext fromDefinitions(Map<String, ByteProvider> source, IContextResourceLoaderN loader, PackageInformation pi) throws IOException, FHIRException  {
      SimpleWorkerContext context = getSimpleWorkerContextInstance();
      for (String name : source.keySet()) {
        try {
          context.loadDefinitionItem(name, new ByteArrayInputStream(source.get(name).getBytes()), loader, null, pi);
        } catch (Exception e) {
          log.error("Error loading "+name+": "+e.getMessage());
          throw new FHIRException("Error loading "+name+": "+e.getMessage(), e);
        }
      }
      return build(context);
    }
    public SimpleWorkerContext fromNothing() throws FHIRException, IOException  {
      return build();
    }

    public SimpleWorkerContextBuilder withDefaultParams() {
      defaultExpParams = true;
      return this;
    }
  }

  /**
   * When there is package information (pi), the resources loaded here go through the package hacks
   * (PackageHackerRN.fixPackageResource), just like the ones that are lazy loaded. Loose files and zips
   * (no package information) don't
   */
  private Resource loadDefinitionItem(String name, InputStream stream, IContextResourceLoaderN loader, ILoadFilter filter, PackageInformation pi) throws IOException, FHIRException {
    if (name.endsWith(".xml"))
      return loadFromFile(stream, name, loader, filter, pi);
    else if (name.endsWith(".json"))
      return loadFromFileJson(stream, name, loader, filter, pi);
    else if (name.equals("version.info"))
      readVersionInfo(stream);
    else
      addBinary(name, new BytesProvider(FileUtilities.streamToBytesNoClose(stream)));
    return null;
  }

  /**
   * Connect to a terminology server. ecosystemUrl is the ecosystem coordination server
   * (tx-reg) consulted to route requests to other servers - typically
   * FhirSettings.getTxEcosystem() - or null to use the one server for everything
   */
  public void connectToTSServer(ITerminologyClientFactoryN factory, org.hl7.fhir.services.client.ITerminologyClientN client, String ecosystemUrl) {
    checkNotSealed("terminology server");
    terminologyClientManager.setFactory(factory);
    if (txLog == null) {
      txLog = client.getLogger();
    }
    try {
      terminologyClientManager.setMasterClient(client, ecosystemUrl);
      txLog("Connect to "+client.getAddress());
    } catch (Exception e) {
      if (canRunWithoutTerminology) {
        noTerminologyServer = true;
        logger.logMessage("==============!! Running without terminology server !! ==============");
        if (terminologyClientManager.getMasterClient() != null) {
          logger.logMessage("txServer = "+ terminologyClientManager.getMasterClient().getId());
          logger.logMessage("Error = "+e.getMessage()+"");
        }
        logger.logMessage("=====================================================================");
      } else {
        e.printStackTrace();
        throw new TerminologyServiceException(e);
      }
    }      
  }
  
  /**
   * Connect to a terminology server. ecosystemUrl is the ecosystem coordination server
   * (tx-reg) consulted to route requests to other servers - typically
   * FhirSettings.getTxEcosystem() - or null to use the one server for everything
   */
  public void connectToTSServer(ITerminologyClientFactoryN factory, String address, String software, String log, String ecosystemUrl) {
    checkNotSealed("terminology server");
    try {
      terminologyClientManager.setFactory(factory);
      if (log != null) {
        if (log.endsWith(".htm") || log.endsWith(".html")) {
          txLog = new HTMLClientLogger(log);
        } else if (log.endsWith(".txt") || log.endsWith(".log")) {
          txLog = new TextClientLogger(log);
        } else {
          throw new IllegalArgumentException("Unknown extension for text file logging: \"" + log + "\" expected: .html, .htm, .txt or .log");
        }
      }
      org.hl7.fhir.services.client.ITerminologyClientN client = factory.makeClientN(this.getModelContext(),"tx-server", ManagedWebAccess.makeSecureRef(address), software, txLog);
      // txFactory.makeClient("Tx-Server", txServer, "fhir/publisher", null)
//      terminologyClientManager.setLogger(txLog);
//      terminologyClientManager.setUserAgent(userAgent);
      connectToTSServer(factory, client, ecosystemUrl);
      
    } catch (Exception e) {
      e.printStackTrace();
      throw new FHIRException(formatMessage(canNoTS ? I18nConstants.UNABLE_TO_CONNECT_TO_TERMINOLOGY_SERVER_USE_PARAMETER_TX_NA_TUN_RUN_WITHOUT_USING_TERMINOLOGY_SERVICES_TO_VALIDATE_LOINC_SNOMED_ICDX_ETC_ERROR__ : I18nConstants.UNABLE_TO_CONNECT_TO_TERMINOLOGY_SERVER, e.getMessage(), address), e);
    }
  }

  public void loadFromFile(InputStream stream, String name, IContextResourceLoaderN loader) throws FHIRException {
    loadFromFile(stream, name, loader, null);
  }
  
	public Resource loadFromFile(InputStream stream, String name, IContextResourceLoaderN loader, ILoadFilter filter) throws FHIRException {
	  return loadFromFile(stream, name, loader, filter, null);
	}

  private Resource loadFromFile(InputStream stream, String name, IContextResourceLoaderN loader, ILoadFilter filter, PackageInformation pi) throws FHIRException {
    return cacheFromFile(parseFile(stream, name, loader), name, loader, filter, pi);
  }

  /** The parse of loadFromFile(): nothing is cached. Whatever goes wrong is a FHIRFormatError */
  private Resource parseFile(InputStream stream, String name, IContextResourceLoaderN loader) throws FHIRException {
		Resource f;
		try {
		  if (loader != null)
		    f = loader.loadBundle(stream, false);
		  else {
		    XmlParser xml = new XmlParser(this.getModelContext());
		    f = xml.parse(stream);
		  }
    } catch (DataFormatException e1) {
      throw new FHIRFormatError(formatMessage(I18nConstants.ERROR_PARSING_, name, e1.getMessage()), e1);
    } catch (Exception e1) {
			throw new FHIRFormatError(formatMessage(I18nConstants.ERROR_PARSING_, name, e1.getMessage()), e1);
		}
		return f;
  }

  /** What loadFromFile() does with what it has parsed */
  private Resource cacheFromFile(Resource f, String name, IContextResourceLoaderN loader, ILoadFilter filter, PackageInformation pi) throws FHIRException {
		if (f instanceof Bundle) {
		  Bundle bnd = (Bundle) f;
		  for (BundleEntryComponent e : bnd.getEntryList()) {
		    if (e.getFullUrl() == null) {
		      logger.logDebugMessage(ILoggingService.LogCategory.CONTEXT, "unidentified resource in " + name+" (no fullUrl)");
		    }
	      if (filter == null || filter.isOkToLoad(e.getResource())) {
	        String path = loader != null ? loader.getResourcePath(e.getResource()) : null;
	        if (path != null) {
	          e.getResource().setWebPath(path);
	        }
	        fixPackageResource(e.getResource(), pi);
		      cacheResource(e.getResource());
	      }
		  }
		} else if (f instanceof CanonicalResource) {
		  if (filter == null || filter.isOkToLoad(f)) {
        String path = loader != null ? loader.getResourcePath(f) : null;
        if (path != null) {
          f.setWebPath(path);
        }
        fixPackageResource(f, pi);
		    cacheResource(f);
		  }
		}
		return f;
	}

  private Resource loadFromFileJson(InputStream stream, String name, IContextResourceLoaderN loader, ILoadFilter filter, PackageInformation pi) throws IOException, FHIRException {
    return cacheFromFileJson(parseFileJson(stream, loader), loader, filter, pi);
  }

  /** The parse of loadFromFileJson(): nothing is cached */
  private Resource parseFileJson(InputStream stream, IContextResourceLoaderN loader) throws IOException, FHIRException {
    try {
      if (loader != null) {
        return loader.loadBundle(stream, true);
      } else {
        JsonParser json = new JsonParser(this.getModelContext());
        return json.parse(stream);
      }
    } catch (FHIRFormatError e1) {
      throw new FHIRFormatError(e1.getMessage(), e1);
    }
  }

  /** What loadFromFileJson() does with what it has parsed */
  private Resource cacheFromFileJson(Resource r, IContextResourceLoaderN loader, ILoadFilter filter, PackageInformation pi) throws FHIRException {
    Bundle f = null;
    if (r instanceof Bundle) {
      f = (Bundle) r;
    } else if (loader == null && (filter == null || filter.isOkToLoad(f))) {
      fixPackageResource(r, pi);
      cacheResourceFromPackage(r, pi);
    }
    if (f != null)
      for (BundleEntryComponent e : f.getEntryList()) {
        if (filter == null || filter.isOkToLoad(e.getResource())) {
          String path = loader != null ? loader.getResourcePath(e.getResource()) : null;
          if (path != null) {
            e.getResource().setWebPath(path);
          }
          fixPackageResource(e.getResource(), pi);
          cacheResourceFromPackage(e.getResource(), pi);
        }
    }
    return f;
  }

  /**
   * Loads a resource file from a package now (it's not lazy loaded), as loadDefinitionItem() does.
   *
   * @return false if the resource can't be parsed: that's logged, and nothing is loaded. Only that: the file is read
   *   before it's parsed, and what has been parsed is added to the context after the parse, so a failure in either
   *   of those is thrown
   */
  private boolean loadPackageResourceNow(String filename, NpmPackage pi, IContextResourceLoaderN loader, PackageInformation pii) throws IOException, FHIRException {
    byte[] content = FileUtilities.streamToBytes(ManagedFileAccess.inStream(filename));
    boolean json = filename.endsWith(".json");
    if (!json && !filename.endsWith(".xml")) {
      loadDefinitionItem(filename, new ByteArrayInputStream(content), loader, null, pii);
      return true;
    }
    Resource parsed;
    try {
      parsed = json ? parseFileJson(new ByteArrayInputStream(content), loader) : parseFile(new ByteArrayInputStream(content), filename, loader);
    } catch (IOException | RuntimeException e) {
      // the content is in memory, so whatever is thrown here is the parse (or the loader's conversion) failing
      log.error(formatMessage(I18nConstants.ERROR_READING__FROM_PACKAGE__, filename, pi.name(), pi.version(), e.getMessage())+" - the resource is not loaded");
      return false;
    }
    if (json) {
      cacheFromFileJson(parsed, loader, null, pii);
    } else {
      cacheFromFile(parsed, filename, loader, null, pii);
    }
    return true;
  }

  /**
   * a resource loaded directly from a package (not lazy loaded) gets the same package hacks as one that is lazy loaded
   */
  private void fixPackageResource(Resource r, PackageInformation pi) {
    if (pi != null && r instanceof CanonicalResource) {
      PackageHackerRN.fixPackageResource((CanonicalResource) r, pi);
    }
  }

	private void loadFromPack(String path, IContextResourceLoaderN loader) throws IOException, FHIRException {
		loadFromStream(new CSFileInputStream(path), loader);
	}
  

  @Override
  public int loadFromPackage(NpmPackage npm, IContextResourceLoaderN loader, boolean isMaster) throws IOException, FHIRException {
    return loadFromPackageInt(npm, loader, loader == null ? defaultTypesToLoad() : loader.getTypes(), isMaster);
  }

  public int loadPackage(NpmPackage npm, boolean isMaster) throws IOException, FHIRException {
    IContextResourceLoaderN loader =  loaderFactory.makeLoaderN(this.getModelContext(), npm.fhirVersion());
    return loadFromPackageInt(npm, loader, loader == null ? defaultTypesToLoad() : loader.getTypes(), isMaster);
  }

  public int loadPackage(String idAndVer, boolean isMaster) throws IOException, FHIRException {
    NpmPackage npm = packageCacheManager.loadPackage(idAndVer);
    IContextResourceLoaderN loader =  loaderFactory.makeLoaderN(this.getModelContext(), npm.fhirVersion());
    return loadFromPackageInt(npm, loader, loader == null ? defaultTypesToLoad() : loader.getTypes(), isMaster);
  }

  public static Set<String> defaultTypesToLoad() {
    // there's no penalty for listing resources that don't exist, so we just all the relevant possibilities for all versions 
    return Utilities.stringSet("CodeSystem", "ValueSet", "ConceptMap", "NamingSystem", 
                         "StructureDefinition", // "StructureMap",
                         "SearchParameter", "OperationDefinition", "CapabilityStatement", "Conformance",
                         "Questionnaire", "ImplementationGuide", "Measure", "CompartmentDefinition" );
  }
 
  @Override
  public int loadFromPackageAndDependencies(NpmPackage pi, IContextResourceLoaderN loader, BasePackageCacheManager pcm) throws IOException, FHIRException {
    return loadFromPackageAndDependenciesInt(pi, loader, pcm, pi.name()+"#"+pi.version());
  }

  public int loadFromPackageAndDependenciesInt(NpmPackage pi, IContextResourceLoaderN loader, BasePackageCacheManager pcm, String path) throws IOException, FHIRException {
    int t = 0;

    for (String e : pi.dependencies()) {
      if (!isPackageLoaded(e) && !VersionUtilities.isCorePackage(e)) {
        NpmPackage npm = pcm.loadPackage(e);
        if (!VersionUtilities.versionMatches(version, npm.fhirVersion())) {
          log.info(formatMessage(I18nConstants.PACKAGE_VERSION_MISMATCH, e, version, npm.fhirVersion(), path));
        }
        t = t + loadFromPackageAndDependenciesInt(npm, loader.getNewLoader(npm), pcm, path+" -> "+npm.name()+"#"+npm.version());
      }
    }
    t = t + loadFromPackageInt(pi, loader, loader.getTypes(), false);
    return t;
  }

  /**
   * Whether a file of a package is ig-r4.json, the second form of the ImplementationGuide that some packages have,
   * which is not loaded. It's the name of the file that says so, not the path it is in
   */
  private static boolean isIgR4File(String filename) {
    String name = filename.substring(Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\')) + 1);
    return name.equals("ig-r4.json") || name.equals("ig-r4.jsonX");
  }

  public int loadFromPackageInt(NpmPackage pi, IContextResourceLoaderN loader, Set<String> types, boolean isMaster) throws IOException, FHIRException {
    if (progress) {
      log.info("Load Package "+pi.name()+"#"+pi.version()+ (isMaster ? " (Master)" : ""));
    }
    String idAndVer = pi.id()+"#"+pi.version();
    if (!startLoadingPackage(idAndVer)) {
      return 0;
    }
    try {
      return loadStartedPackage(pi, loader, types, isMaster);
    } finally {
      finishedLoadingPackage(idAndVer);
    }
  }

  private int loadStartedPackage(NpmPackage pi, IContextResourceLoaderN loader, Set<String> types, boolean isMaster) throws IOException, FHIRException {
    int t = 0;
    if (packageTracker != null) {
      packageTracker.packageLoaded(pi.id(), pi.version());
    }
    
    
    if ((types == null || types.size() == 0) &&  loader != null) {
      types = loader.getTypes();
    }
    PackageInformation pii = new PackageInformation(pi, isMaster);
    if (isSealed()) {
      // The context is sealed, so what's in the package is frozen as it goes in - and a profile has to have its snapshot
      // by then, which it may only be able to get from another profile in the package. The package's resources are got
      // ready together before any of them is added: see addAsSet()
      final Set<String> typesToLoad = types;
      final int[] count = new int[1];
      addAsSet(context -> count[0] = ((SimpleWorkerContext) context).loadPackageResources(pi, loader, typesToLoad, pii));
      t = count[0];
    } else {
      t = loadPackageResources(pi, loader, types, pii);
    }
	  for (String s : pi.list("other")) {
	    addBinary(s, new BytesFromPackageProvider(pi, s));
	  }
	  if (version == null) {
	    version = pi.version();
	    if (version.equals("current")) {
	      version = "5.0.0";
	    }
	  }
	  if (loader != null && terminologyClientManager.getFactory() == null) {
	    terminologyClientManager.setFactory(loader.txFactory());
	  }
	  return t;
	}

  /**
   * Registers the resources in a package (and that's all: what else loading a package does is in loadFromPackageInt())
   *
   * @return how many there were
   */
  private int loadPackageResources(NpmPackage pi, IContextResourceLoaderN loader, Set<String> types, PackageInformation pii) throws IOException, FHIRException {
    int t = 0;
    boolean hasIG = false;
    if (VersionUtilities.isR2Ver(pi.fhirVersion()) || !pi.canLazyLoad() || !allowLazyLoading) {
      // can't lazy load R2 because of valueset/codesystem implementation
      if (types == null || types.size() == 0) {
        types = Utilities.stringSet("ImplementationGuide", "StructureDefinition", "ValueSet", "SearchParameter", "OperationDefinition", "Questionnaire", "ConceptMap", "StructureMap", "NamingSystem" );
      }
      for (String s : pi.listResources(types)) {
        try {
          Resource r = loadDefinitionItem(s, pi.load("package", s), loader, null, pii);
          if (r != null) {
            hasIG = "ImplementationGuide".equals(r.fhirType()) || hasIG;
          }
          t++;
        } catch (Exception e) {
          throw new FHIRException(formatMessage(I18nConstants.ERROR_READING__FROM_PACKAGE__, s, pi.name(), pi.version(), e.getMessage()), e);
        }      
      }
    } else {
      if (types == null || types.size() == 0) {
        types = Utilities.stringSet("ImplementationGuide", "StructureDefinition", "ValueSet", "CodeSystem", "SearchParameter", "OperationDefinition", "Questionnaire", "ConceptMap", "StructureMap", "NamingSystem", "Measure" );
      }
      types.add("ImplementationGuide");
      if (loader != null) {
        types = loader.reviewActualTypes(types);
      }
      for (PackageResourceInformation pri : pi.listIndexedResources(types)) {
        if (!isIgR4File(pri.getFilename()) && (loader == null || loader.wantLoad(pi, pri))) {
          try {

            hasIG = "ImplementationGuide".equals(pri.getResourceType()) || hasIG;
            if (!pri.hasId()) {
              // a resource with no id can't be lazy loaded, so it's parsed here. If it can't be parsed, it's left out
              // (and that's logged), and the rest of the package is still loaded - as when a lazy loaded resource
              // can't be parsed. Anything else that goes wrong (the file can't be read, a duplicate resource, a
              // failure adding it to the context) still ends the loading
              if (!loadPackageResourceNow(pri.getFilename(), pi, loader, pii)) {
                continue;
              }
            } else {
              PackageResourceLoader pl = new PackageResourceLoader(pri, loader, pii, this);
              if  (loader != null) {
                pl = loader.editInfo(pl);
              }
              if (pl != null) {
                registerResourceFromPackage(pl, pii);
              }
            }
            t++;
          } catch (FHIRException e) {
            e.printStackTrace();
            throw new FHIRException(formatMessage(I18nConstants.ERROR_READING__FROM_PACKAGE__, pri.getFilename(), pi.name(), pi.version(), e.getMessage()), e);
          }
        }
      }
    }
    if (!hasIG && !pi.isCore()) {
      try {
        registerResourceFromPackage(makeIgResource(pi), pii);
      } catch (Exception e) {
        // GDG 26-Jan 2026 this is not useful for anyone; just distracts people.
        // log.warn("Problem constructing IG for "+pi.vid()+": "+e.getMessage());
      }
    }
    return t;
  }

  private CanonicalResourceProxy makeIgResource(NpmPackage pi) {
    ImplementationGuide ig = new ImplementationGuide();
    ig.setId(pi.name());
    ig.setVersion(pi.version());
    ig.setUrl(makeIgUrl(pi));
    ig.setUserData(UserDataNames.IG_FAKE, true);
    
    var res = new InternalCanonicalResourceProxy(ig.fhirType(), ig.getId(), ig.getUrl(), ig.getVersion());
    res.setResource(ig);
    return res;
  }

  private String makeIgUrl(NpmPackage pi) {
    switch (pi.name()) {
    case "hl7.fhir.pubpack": return "http://hl7.org/fhir/pubpack/ImplementationGuide/hl7.fhir.pubpack"; 
    case "hl7.fhir.xver-extensions": return "http://hl7.org/fhir/xver-extensions/ImplementationGuide/hl7.fhir.xver-extensions";
    case "us.nlm.vsac": return "http://fhir.org/packages/us.nlm.vsac/ImplementationGuide/us.nlm.vsac"; 
    case "us.cdc.phinvads": return "https://phinvads.cdc.gov/vads/fhir/ImplementationGuide/us.cdc.phinvads";
    case "hl7.fhir.us.core.v610": return "http://hl7.org/fhir/us/core/v610/ImplementationGuide/hl7.fhir.us.core.v610";
    case "hl7.fhir.us.core.v311": return "http://hl7.org/fhir/us/core/v311/ImplementationGuide/hl7.fhir.us.core.v311";
    case "fhir.dicom": return "http://fhir.org/packages/fhir.dicom/ImplementationGuide/fhir.dicom";
    default:
      if (pi.name() != null && pi.canonical() != null) {
        return Utilities.pathURL(pi.canonical(), "ImplementationGuide", pi.name());
      } else {
        throw new FHIRException("No IG canonical can be determined for package: "+pi.name()+"#"+pi.version());
      }
    }
  }

  public void loadFromFile(String file, IContextResourceLoaderN loader) throws IOException, FHIRException {
    loadDefinitionItem(file, new CSFileInputStream(file), loader, null, null);
  }
  
	private void loadFromStream(InputStream stream, IContextResourceLoaderN loader) throws IOException, FHIRException {
		ZipInputStream zip = new ZipInputStream(stream);
    ZipEntry zipEntry;
    while ((zipEntry = zip.getNextEntry()) != null) {
      String entryName = zipEntry.getName();
      if (entryName.contains("..")) {
        throw new RuntimeException("Entry with an illegal path: " + entryName);
      }
      loadDefinitionItem(entryName, zip, loader, null, null);
			zip.closeEntry();
		}
		zip.close();
	}

  @SuppressFBWarnings(value = "REGEX_IMPLICIT_STRING_USAGE", justification = "simple character class split; safe")
  private void readVersionInfo(InputStream stream) throws IOException, DefinitionException {
    byte[] bytes = IOUtils.toByteArray(stream);
    addBinary("version.info", new BytesProvider(bytes));

    //simple character class split; safe
    String[] vi = new String(bytes).split("\\r?\\n");
    for (String s : vi) {
      if (s.startsWith("version=")) {
        if (version == null)
        version = s.substring(8);
        else if (!version.equals(s.substring(8))) {
          throw new DefinitionException(formatMessage(I18nConstants.VERSION_MISMATCH_THE_CONTEXT_HAS_VERSION__LOADED_AND_THE_NEW_CONTENT_BEING_LOADED_IS_VERSION_, version, s.substring(8)));
        }
      }
      if (s.startsWith("revision="))
        revision = s.substring(9);
      if (s.startsWith("date="))
        date = s.substring(5);
    }
  }


  /**
   * Adds every file in the folder as a binary. This is part of setting the context up: it can't be done once the
   * context is sealed
   */
  public void loadBinariesFromFolder(String folder) throws IOException {
    checkNotSealedForBinaries();
    for (String n : ManagedFileAccess.file(folder).list()) {
      addBinary(n, new BytesFromFileProvider(Utilities.path(folder, n)));
    }
  }
  
  /**
   * Adds every file in the 'other' folder of the package as a binary. This is part of setting the context up: it can't
   * be done once the context is sealed (loading a package adds its binaries, and that can be done at any time)
   */
  public void loadBinariesFromFolder(NpmPackage pi) throws IOException {
    checkNotSealedForBinaries();
    for (String n : pi.list("other")) {
      addBinary(n, new BytesFromPackageProvider(pi, n));
    }
  }

  private void checkNotSealedForBinaries() {
    if (isSealed()) {
      throw new IllegalStateException("Binaries can't be loaded from a folder once the context is sealed");
    }
  }
  
  public void loadFromFolder(String folder) throws IOException {
    for (String n : ManagedFileAccess.file(folder).list()) {
      if (n.endsWith(".json")) 
        loadFromFile(Utilities.path(folder, n), new JsonParser(this.getModelContext()));
      else if (n.endsWith(".xml")) 
        loadFromFile(Utilities.path(folder, n), new XmlParser(this.getModelContext()));
    }
  }
  
  private void loadFromFile(String filename, IParser p) {
  	Resource r; 
  	try {
  		r = p.parseFile(filename);
      if (r.getResourceType() == "Bundle") {
        for (BundleEntryComponent e : ((Bundle) r).getEntryList()) {
          cacheResource(e.getResource());
        }
     } else {
       cacheResource(r);
     }
  	} catch (Exception e) {
    	return;
    }
  }

 

  @Override
  public String getFHIRVersion() {
    return version;
  }

  
  public List<StructureMap> findTransformsforSource(String url) {
    List<StructureMap> res = new ArrayList<StructureMap>();
    for (StructureMap map : fetchResourcesByType(StructureMap.class)) {
      boolean match = false;
      boolean ok = true;
      for (StructureMapStructureComponent t : map.getStructureList()) {
        if (t.getMode() == StructureMapModelModeVS.SOURCE) {
          match = match || t.getUrl().equals(url);
          ok = ok && t.getUrl().equals(url);
        }
      }
      if (match && ok)
        res.add(map);
    }
    return res;
  }

  @Override
  public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules) {
    T r = super.fetchResource(class_, uri, rules);
    if (r instanceof StructureDefinition) {
      StructureDefinition p = (StructureDefinition)r;
      try {
        fillOutSnapshot(p);
      } catch (Exception e) {
        // not sure what to do in this case?
        log.error("Unable to generate snapshot @3 for "+uri+": "+e.getMessage());
        logger.logDebugMessage(ILoggingService.LogCategory.GENERATE, ExceptionUtils.getStackTrace(e));
      }
    }
    return r;
  }

  @Override
  public <T extends Resource> T fetchResourceRaw(Class<T> class_, String uri, VersionResolutionRules rules) {
    T r = super.fetchResource(class_, uri, rules);
    return r;
  }

  @Override
  public <T extends Resource> T fetchResource(Class<T> class_, String uri, VersionResolutionRules rules, String version, Resource source) {
    T resource = super.fetchResource(class_, uri, rules, version, source);
    if (resource instanceof StructureDefinition) {
      StructureDefinition structureDefinition = (StructureDefinition)resource;
      generateSnapshot(structureDefinition, "4");
    }
    return resource;
  }

  public String listMapUrls() {
    return Utilities.listCanonicalUrls(transforms.keys());
  }

  public boolean isProgress() {
    return progress;
  }

  public void setProgress(boolean progress) {
    checkNotSealed("progress");
    this.progress = progress;
  }

  public void setClock(TimeTracker tt) {
    checkNotSealed("clock");
    clock = tt;
  }

  public boolean isCanNoTS() {
    return canNoTS;
  }

  public void setCanNoTS(boolean canNoTS) {
    checkNotSealed("canNoTS");
    this.canNoTS = canNoTS;
  }

  /**
   * Made when the context is sealed (see prepareForSealing()), so that the threads that share it from then on all
   * find it there. Before that it's made on first use, and there's only the one thread
   */
  public XVerExtensionManager getXVer() {
    XVerExtensionManager x = xverManager;
    if (x == null) {
      x = XVerExtensionManagerFactory.createExtensionManager(this);
      xverManager = x;
    }
    return x;
  }

  @Override
  protected void prepareForSealing() {
    super.prepareForSealing();
    getXVer();
  }

  /**
   * @return the packages that have been loaded (id#version), as they are now: a copy, that can't be changed, and
   *   that doesn't change when another package is loaded.
   *
   *   A package that another thread is still loading isn't in the list: what's in it can't be used yet. Asking for it
   *   to be loaded waits until it has been (see loadFromPackageInt()). The packages that the calling thread itself is
   *   loading are in the list, as they always have been
   */
  @Override
  public List<String> getLoadedPackages() {
    synchronized (loadedPackages) {
      List<String> list = new ArrayList<>(loadedPackages);
      Thread me = Thread.currentThread();
      for (Map.Entry<String, Thread> e : loadingPackages.entrySet()) {
        if (e.getValue() == me) {
          list.add(e.getKey());
        }
      }
      return List.copyOf(list);
    }
  }

  /**
   * @return whether the package has been loaded, or the calling thread is loading it (see getLoadedPackages())
   */
  private boolean isPackageLoaded(String idAndVer) {
    synchronized (loadedPackages) {
      return loadedPackages.contains(idAndVer) || loadingPackages.get(idAndVer) == Thread.currentThread();
    }
  }

  /**
   * Notes a package as loaded, without loading anything, for a host that has put what's in the package into the
   * context itself.
   *
   * @return false if the package was already loaded, or is being loaded - checked and noted in one step, so that two
   *   threads don't both go ahead
   */
  public boolean markPackageLoaded(String idAndVer) {
    synchronized (loadedPackages) {
      if (loadedPackages.contains(idAndVer) || loadingPackages.containsKey(idAndVer)) {
        return false;
      }
      loadedPackages.add(idAndVer);
      return true;
    }
  }

  /**
   * Claims a package for the calling thread to load. Whoever gets true loads the package, and then must call
   * finishedLoadingPackage(), whether or not loading worked.
   *
   * If another thread is loading the package, this waits until it has finished: loading a package is a lot of work,
   * and it's not done twice. The wait is not for the context's lock, and it can't be made by a thread that holds the
   * context's lock: the thread that is loading the package needs that lock to finish.
   *
   * @return false if there's nothing to do: the package has been loaded (perhaps by another thread, just now), or the
   *   calling thread is already loading it
   */
  private boolean startLoadingPackage(String idAndVer) {
    synchronized (loadedPackages) {
      while (true) {
        if (loadedPackages.contains(idAndVer)) {
          return false;
        }
        Thread loading = loadingPackages.get(idAndVer);
        if (loading == null) {
          loadingPackages.put(idAndVer, Thread.currentThread());
          return true;
        }
        if (loading == Thread.currentThread()) {
          return false;
        }
        if (holdsContextLock()) {
          throw new IllegalStateException("The package "+idAndVer+" is being loaded by another thread, and this thread can't wait for it, because it holds the context's lock");
        }
        try {
          loadedPackages.wait();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new FHIRException("Interrupted while waiting for the package "+idAndVer+" to be loaded");
        }
      }
    }
  }

  /**
   * The calling thread has finished loading a package that it claimed with startLoadingPackage(). The package counts
   * as loaded from now, and the threads that are waiting for it carry on.
   *
   * That's so even if loading failed: some of the package may be in the context, and loading it again would add
   * that again. It was the same when a package was noted as loaded before it was loaded
   */
  private void finishedLoadingPackage(String idAndVer) {
    synchronized (loadedPackages) {
      loadingPackages.remove(idAndVer);
      if (!loadedPackages.contains(idAndVer)) {
        loadedPackages.add(idAndVer);
      }
      loadedPackages.notifyAll();
    }
  }

  @Override
  public IPackageCacheManager packageManager() {
    return packageCacheManager;
  }

  @Override
  public void setPackageManager(IPackageCacheManager packageCacheManager) {
    checkNotSealed("packageManager");
    this.packageCacheManager = packageCacheManager;
  }

  public void cachePackage(PackageInformation packageInfo) {
    // nothing yet
  }

  @Override
  public boolean hasPackage(String id, String ver) {
    if (ver == null) {
      for (String p : getLoadedPackages()) {
        if (p.startsWith(id+"#")) {
          return true;
        }
      }
      return false;
    } else {    
      return isPackageLoaded(id+"#"+ver);
    }
  }

  public boolean hasPackage(String idAndver) {
    if (isPackageLoaded(idAndver)) {
      return true;
    }
    // not clear whether the same logic should apply to other cross-version packages?
    if (idAndver.startsWith("hl7.fhir.uv.extensions")) {
      String v = idAndver.substring(idAndver.lastIndexOf("#")+1);
      for (String s : getLoadedPackages()) {
        String v2 = s.substring(s.lastIndexOf("#")+1);
        if (s.startsWith("hl7.fhir.uv.extensions.") && VersionUtilities.isSemVerWithWildcards(v) && VersionUtilities.isSemVer(v2,true) && VersionUtilities.versionMatches(v, v2)) {
          return true;
        }
      }
    }
    return false;
    
  }

  @Override
  public boolean hasPackage(PackageInformation pack) {
    return false;
  }

  @Override
  public PackageInformation getPackage(String id, String ver) {
    return null;
  }

  public boolean isAllowLazyLoading() {
    return allowLazyLoading;
  }

  public void setLoaderFactory(ILoaderFactory loaderFactory) {
    checkNotSealed("loaderFactory");
    this.loaderFactory = loaderFactory;
  }

  public void setValidatorFactory(IValidatorFactory validatorFactory) {
    checkNotSealed("validatorFactory");
    this.validatorFactory = validatorFactory;
  }

  public void setAllowLazyLoading(boolean allowLazyLoading) {
    checkNotSealed("allowLazyLoading");
    this.allowLazyLoading = allowLazyLoading;
  }

  public String loadedPackageSummary() {
     return getLoadedPackages().toString();
  }

  @Override
  public String getSpecUrl() {
    return VersionUtilities.getSpecUrl(getFHIRVersion())+"/";
  }


  // only for testing (and transient)
  public void setXVerManager(XVerExtensionManager value) {
    xverManager = value;
  }


  @Override
  public boolean canLoadPackages() {
    return packageCacheManager != null;
  }

  @Deprecated(forRemoval = true)
  @Override
  public IResourceValidator newValidator() throws FHIRException {
    if (validatorFactory == null)
      throw new Error(formatMessage(I18nConstants.NO_VALIDATOR_CONFIGURED));
    return validatorFactory.makeValidator(this, xverManager).setJurisdiction(JurisdictionUtilities.getJurisdictionCodingFromLocale(Locale.getDefault().getCountry()));
  }
}
