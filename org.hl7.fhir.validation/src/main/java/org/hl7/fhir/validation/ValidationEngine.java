package org.hl7.fhir.validation;

import lombok.Getter;
import lombok.Setter;
import lombok.With;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import org.fhir.ucum.UcumEssenceService;
import org.hl7.fhir.convertors.factory.*;
import org.hl7.fhir.convertors.txClient.TerminologyClientFactory;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.Bundle.BundleEntryComponent;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.DateTimeType;
import org.hl7.fhir.model.core.DateType;
import org.hl7.fhir.model.core.DomainResource;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.ImplementationGuide;
import org.hl7.fhir.model.core.OperationOutcome;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.fml.StructureMap;
import org.hl7.fhir.model.utilities.CodeSystemUtilities;
import org.hl7.fhir.model.utilities.EOperationOutcome;
import org.hl7.fhir.model.utilities.OperationOutcomeUtilities;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.model.utilities.formats.FormatUtilities;
import org.hl7.fhir.model.utilities.formats.IParser;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.context.*;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.elementmodel.ObjectConverter;
import org.hl7.fhir.services.elementmodel.ParserBase;
import org.hl7.fhir.services.elementmodel.SHCParser;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.FHIRLexer.FHIRLexerException;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.services.fml.StructureMapTools;
import org.hl7.fhir.services.liquid.BaseTableWrapper;
import org.hl7.fhir.services.liquid.GlobalObject.GlobalObjectRandomFunction;
import org.hl7.fhir.services.renderers.RendererFactory;
import org.hl7.fhir.services.renderers.utils.RenderingContext;
import org.hl7.fhir.services.renderers.utils.RenderingContext.GenerationRules;
import org.hl7.fhir.services.renderers.utils.RenderingContext.ResourceRendererMode;
import org.hl7.fhir.services.renderers.utils.ResourceWrapper;
import org.hl7.fhir.services.testfactory.ProfileBasedFactory;
import org.hl7.fhir.services.testfactory.TestDataFactory;
import org.hl7.fhir.services.testfactory.TestDataHostServices;
import org.hl7.fhir.services.testfactory.dataprovider.InlineTableDataProvider;
import org.hl7.fhir.services.utilities.NamingSystemUtilities;
import org.hl7.fhir.services.validation.IValidationFrame;
import org.hl7.fhir.services.validation.*;
import org.hl7.fhir.services.validation.constants.*;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.ByteProvider;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.IniFile;
import org.hl7.fhir.utilities.SIDUtilities;
import org.hl7.fhir.utilities.SourceLocation;
import org.hl7.fhir.utilities.TimeTracker;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.HTTPResult;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.hl7.fhir.utilities.npm.CommonPackages;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.npm.RegistryAnswerCache;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationMessage.Source;
import org.hl7.fhir.utilities.xhtml.XhtmlComposer;
import org.hl7.fhir.validation.ValidatorUtils.SourceFile;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.instance.MatchetypeValidator;
import org.hl7.fhir.validation.instance.advisor.BasePolicyAdvisorForFullValidation;
import org.hl7.fhir.validation.instance.utils.ValidationContext;
import org.hl7.fhir.validation.service.IPackageInstaller;
import org.hl7.fhir.validation.service.model.HtmlInMarkdownCheck;
import org.hl7.fhir.validation.service.model.InstanceValidatorParameters;
import org.hl7.fhir.validation.service.model.ValidatedFragments;
import org.hl7.fhir.validation.service.model.ValidationTime;
import org.hl7.fhir.validation.service.utils.Common;
import org.hl7.fhir.validation.service.utils.ProfileLoader;
import org.hl7.fhir.validation.service.utils.QuestionnaireMode;
import org.hl7.fhir.validation.service.utils.SchemaValidator;
import org.hl7.fhir.validation.service.utils.ValidationLevel;
import org.slf4j.LoggerFactory;
import org.xml.sax.SAXException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.URISyntaxException;
import java.util.*;
import javax.annotation.Nonnull;

/*
Copyright (c) 2011+, HL7, Inc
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
 * This is just a wrapper around the InstanceValidator class for convenient use
 * <p>
 * The following resource formats are supported: XML, JSON, Turtle
 * The following versions are supported: 1.0.2, 1.4.0, 3.0.2, 4.0.1, and current
 * <p>
 * <b>Threads.</b> One engine is for one thread at a time. That is how the validator CLI uses it, and it isn't safe
 * for more:
 * <ul>
 *   <li>it remembers the urls it has resolved (resolvedUrls) in a plain map that validating adds to;</li>
 *   <li>it is the validator's resource fetcher and policy advisor, and passes what it's asked on to the fetcher and
 *       policy advisor it has been given, which can be changed at any time. The validator requires its fetcher and
 *       advisor to be thread safe, and not to change their advice during a validation, if it is used from more
 *       than one thread (see IValidatorResourceFetcher and IValidationPolicyAdvisor); the engine doesn't meet that;</li>
 *   <li>a copy of an engine (the copy constructor) has the same fetcher, policy advisor and locator objects as the
 *       engine it was copied from, not copies of them. So engines copied from one base engine, each on its own
 *       thread, still call the same objects - and the usual one, StandAloneValidatorFetcher, isn't safe for that
 *       either (see there).</li>
 * </ul>
 * To validate on more than one thread, use an InstanceValidator directly, sealed, on a sealed context, with a
 * ValidatorSession and a ValidationFrame for each call (see those classes), and services that are thread safe.
 * <p>
 * To Use:
 * <p>
 * 1/ Initialize
 * ValidationEngine validator = new ValidationEngine(src);
 * - this must be the packageId of the relevant core specification
 * for the version you want to validate against (e.g. hl7.fhir.r4.core)
 * <p>
 * validator.connectToTSServer(txServer);
 * - this is optional; in the absence of a terminology service, snomed, loinc etc will not be validated
 * <p>
 * validator.loadIg(src);
 * - call this any number of times for the Implementation Guide(s) of interest.
 * - See https://confluence.hl7.org/display/FHIR/Using+the+FHIR+Validator for documentation about the src parameter (-ig parameter)
 * <p>
 * validator.loadQuestionnaire(src)
 * - url or filename of a questionnaire to load. Any loaded questionnaires will be used while validating
 * <p>
 * validator.setNative(doNative);
 * - whether to do xml/json/rdf schema validation as well
 * <p>
 * You only need to do this initialization once. You can validate as many times as you like
 * <p>
 * 2. validate
 * validator.validate(src, profiles);
 * - source (as stream, byte[]), or url or filename of a resource to validate.
 * Also validate against any profiles (as canonical URLS, equivalent to listing them in Resource.meta.profile)
 * <p>
 * if the source is provided as byte[] or stream, you need to provide a format too, though you can
 * leave that as null, and the validator will guess
 * <p>
 * 3. Or, instead of validating, transform (see documentation and use in Validator.java)
 *
 * @author Grahame Grieve
 */
@Slf4j
@Accessors(chain = true)
public class ValidationEngine implements IValidatorResourceFetcher, IValidationPolicyAdvisor, IPackageInstaller, IWorkerContextManager.IPackageLoadingTracker {


  public interface IValidationEngineLoader {

    void load(Content cnt) throws FHIRException, IOException;

  }

  @Getter @Setter private SimpleWorkerContext context;
  @Getter @Setter private Map<String, ByteProvider> binaries = new HashMap<>();
  @Getter @Setter private boolean doNative;
  @Getter @Setter private boolean displayWarnings;
  /** whether progress is shown on the console as each resource is validated. On unless the application turns it off (the http server does) */
  @Getter @Setter private boolean logValidationProgress = true;
  @Getter @Setter private boolean anyExtensionsAllowed = false;
  @Getter @Setter private String version;
  @Getter @Setter private String language;
  @Setter private FilesystemPackageCacheManager pcm;
  /**
   * shared by the validators this engine makes, see {@link ValidatorSettings#getRegistryAnswerCache()}
   */
  @Getter @Setter private RegistryAnswerCache registryAnswerCache = new RegistryAnswerCache();
  @Getter private PrintWriter mapLog;
  @Getter @Setter private boolean debug = false;
  @Getter @Setter private IValidatorResourceFetcher fetcher;
  @Getter @Setter private IValidationPolicyAdvisor policyAdvisor;
  @Getter @Setter private IWorkerContextManager.ICanonicalResourceLocator locator;
  @Getter @Setter private boolean noExtensibleBindingMessages;
  /** see ValidatorSettings.noLocalFileContent. The HTTP server sets this when it's not bound to loopback only */
  @Getter @Setter private boolean noLocalFileContent;
  @Getter @Setter private String aiService;
  @Getter @Setter private Locale locale;
  /**
   * The ImplementationGuide resources found in the packages this engine has loaded.
   *
   * @deprecated not used: nothing reads this list. The validator used to be given it, and now finds the
   *   implementation guides in the context (IWorkerContext.allImplementationGuides()). It is still filled as
   *   packages are loaded (IgLoader.loadIg), for anything outside this library that reads it, and will be removed
   */
  @Deprecated
  @Getter @Setter private List<ImplementationGuide> igs = new ArrayList<>();
  @Getter @Setter private List<String> extensionDomains = new ArrayList<>();
  @Getter @Setter private List<String> certSources = new ArrayList<>();
  @Getter @Setter private List<String> matchetypes = new ArrayList<>();

  // Default validation time out equal to 0 seconds (disabled)
  @Getter @Setter private boolean showTimes;
  @Getter @Setter private FHIRPathEngine fhirPathEngine;
  @Getter @Setter private IgLoader igLoader;

  @Getter
  @Nonnull
  private final InstanceValidatorParameters defaultInstanceValidatorParameters;


  /** the default for the most resources that fetch() keeps converted to the element model */
  public static final int DEFAULT_FETCH_CACHE_MAX_SIZE = 100;

  /**
   * A resource of the context that fetch() converted to the element model, and the resource instance it
   * was converted from (a resource that is replaced in the context is a new instance, and is converted again)
   */
  private static class FetchedElement {
    private final Resource resource;
    private final Element element;

    private FetchedElement(Resource resource, Element element) {
      this.resource = resource;
      this.element = element;
    }
  }

  /**
   * the most resources that fetch() keeps converted, 0 to keep none. It counts resources, not bytes: a converted
   * element takes several times the size of its JSON, and each copy of the engine keeps its own
   */
  @Getter
  private volatile int fetchCacheMaxSize = DEFAULT_FETCH_CACHE_MAX_SIZE;

  /** the resources that fetch() converted, by URL, least recently used first. Guarded by itself */
  private final LinkedHashMap<String, FetchedElement> fetchedElements = new LinkedHashMap<String, FetchedElement>(16, 0.75f, true) {
    @Override
    protected boolean removeEldestEntry(Map.Entry<String, FetchedElement> eldest) {
      return size() > fetchCacheMaxSize;
    }
  };

  /**
   * Creating a validation engine is an expensive operation - takes seconds.
   * Once you have a validation engine created, you can quickly clone it to
   * get one that can load packages without affecting other uses
   *
   * @param other
   * @throws FHIRException
   * @throws IOException
   */
  public ValidationEngine(ValidationEngine other) throws FHIRException, IOException {
    super();
    context = new SimpleWorkerContext(other.context);
    binaries.putAll(other.binaries);
    doNative = other.doNative;
    anyExtensionsAllowed = other.anyExtensionsAllowed;
    version = other.version;
    language = other.language;
    pcm = other.pcm;
    mapLog = other.mapLog;
    debug = other.debug;
    logValidationProgress = other.logValidationProgress;
    fetcher = other.fetcher;
    fetchCacheMaxSize = other.fetchCacheMaxSize; // the converted resources aren't shared
    policyAdvisor = other.policyAdvisor;
    locator = other.locator;
    noExtensibleBindingMessages = other.noExtensibleBindingMessages;
    noLocalFileContent = other.noLocalFileContent;
    aiService = other.aiService;
    locale = other.locale;
    igs.addAll(other.igs);
    extensionDomains.addAll(other.extensionDomains);
    certSources.addAll(other.certSources);
    matchetypes.addAll(other.matchetypes);
    showTimes = other.showTimes;
    // Not the other engine's: they work on its context, and what this engine loads and evaluates is for its own
    if (other.fhirPathEngine != null) {
      fhirPathEngine = new FHIRPathEngine(context);
      fhirPathEngine.setAllowDoubleQuotes(false);
    }
    if (other.igLoader != null) {
      igLoader = new IgLoader(other.igLoader.getPackageCacheManager(), context, other.igLoader.getVersion(), other.igLoader.isDebug());
      igLoader.setDirectProvider(other.igLoader.getDirectProvider());
      if (context.getLoaderFactory() == other.igLoader) {
        context.setLoaderFactory(igLoader); // the copy of the context has the other engine's loader as its factory
      }
    }
    if (other.context.getPackageTracker() == other) {
      context.setPackageTracker(this); // what this engine has resolved depends on what its own context loads
    }
    displayWarnings = other.displayWarnings;
    registryAnswerCache = other.registryAnswerCache;
    defaultInstanceValidatorParameters = new InstanceValidatorParameters(other.defaultInstanceValidatorParameters);
  }

  private final Map<String, Boolean> resolvedUrls = new HashMap<>();

  private ValidationEngine()  {
    defaultInstanceValidatorParameters = new InstanceValidatorParameters();
  }

  private ValidationEngine(InstanceValidatorParameters instanceValidatorParameters)  {
    this.defaultInstanceValidatorParameters = Objects.requireNonNullElseGet(instanceValidatorParameters, InstanceValidatorParameters::new);
  }

  public static class ValidationEngineBuilder {

    @With
    private final String terminologyCachePath;

    @With
    private final String userAgent;

    @With
    private final String version;

    //All three of these may be required to instantiate a txServer
    private final String txServer;
    private final String txLog;
    private final FhirPublication txVersion;
    private final String ecosystem;

    @With
    private final TimeTracker timeTracker;

    @With
    private final boolean canRunWithoutTerminologyServer;

    @With
    private final ILoggingService loggingService;

    @With
    private String thoVersion;

    @With
    private String extensionsVersion;

    @Nonnull
    private InstanceValidatorParameters defaultInstanceValidatorParameters;

    public ValidationEngineBuilder() {
      terminologyCachePath = null;
      userAgent = null;
      version = null;
      txServer = null;
      txLog = null;
      txVersion = null;
      timeTracker = null;
      canRunWithoutTerminologyServer = false;
      ecosystem = FhirSettings.getTxEcosystem();
      loggingService = new org.hl7.fhir.utilities.logging.Slf4JLoggingService(LoggerFactory.getLogger(ValidationEngine.class));
      thoVersion = null;
      extensionsVersion = null;
      defaultInstanceValidatorParameters = new InstanceValidatorParameters();
    }

    private ValidationEngineBuilder(String terminologyCachePath, String userAgent, String version, String txServer, String txLog, FhirPublication txVersion, String ecosystem, TimeTracker timeTracker, boolean canRunWithoutTerminologyServer, ILoggingService loggingService, String thoVersion, String extensionsVersion, InstanceValidatorParameters defaultInstanceValidatorParameters) {
      this.terminologyCachePath = terminologyCachePath;
      this.userAgent = userAgent;
      this.version = version;
      this.txServer = txServer;
      this.txLog = txLog;
      this.txVersion = txVersion;
      this.timeTracker = timeTracker;
      this.canRunWithoutTerminologyServer = canRunWithoutTerminologyServer;
      this.loggingService = loggingService;
      this.ecosystem = ecosystem;
      this.thoVersion = thoVersion;
      this.extensionsVersion = extensionsVersion;
      this.defaultInstanceValidatorParameters = defaultInstanceValidatorParameters;
   }

    /**
     * @deprecated use {@link #withTxServer(String, String, FhirPublication, String)} - true means
     * the default ecosystem if the server is the default one, and none otherwise (FhirSettings.getDefaultTxEcosystemFor()); false means none
     */
    @Deprecated
    public ValidationEngineBuilder withTxServer(String txServer, String txLog, FhirPublication txVersion, boolean useEcosystem) {
      return withTxServer(txServer, txLog, txVersion, useEcosystem ? FhirSettings.getDefaultTxEcosystemFor(txServer) : null);
    }

    /**
     * @param ecosystem the ecosystem coordination server (tx-reg) consulted to route terminology
     * requests to other servers - typically FhirSettings.getTxEcosystem() - or null to send
     * everything to txServer
     */
    public ValidationEngineBuilder withTxServer(String txServer, String txLog, FhirPublication txVersion, String ecosystem) {
      return new ValidationEngineBuilder(terminologyCachePath, userAgent, version, txServer, txLog, txVersion, ecosystem, timeTracker, canRunWithoutTerminologyServer, loggingService, thoVersion, extensionsVersion, defaultInstanceValidatorParameters);
    }

    public ValidationEngineBuilder withNoTerminologyServer() {
      return new ValidationEngineBuilder(terminologyCachePath, userAgent, version, null, null, txVersion, null, timeTracker, true, loggingService, thoVersion, extensionsVersion, defaultInstanceValidatorParameters);
    }

    public ValidationEngineBuilder withDefaultInstanceValidatorParameters(InstanceValidatorParameters defaultInstanceValidatorParameters) {
      final InstanceValidatorParameters instanceValidatorParameters = defaultInstanceValidatorParameters == null ? new InstanceValidatorParameters(): defaultInstanceValidatorParameters;
      return new ValidationEngineBuilder(terminologyCachePath, userAgent, version, txServer, txLog, txVersion, ecosystem, timeTracker, canRunWithoutTerminologyServer, loggingService, thoVersion, extensionsVersion, instanceValidatorParameters);
    }

    public ValidationEngine fromNothing() throws IOException {
      ValidationEngine engine = new ValidationEngine(defaultInstanceValidatorParameters);
      SimpleWorkerContext.SimpleWorkerContextBuilder contextBuilder = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).withLoggingService(loggingService);
      if (terminologyCachePath != null)
        contextBuilder = contextBuilder.withTerminologyCachePath(terminologyCachePath);
      engine.setContext(contextBuilder.build());
      engine.initContext(timeTracker);
      engine.setIgLoader(new IgLoader(engine.getPcm(), engine.getContext(), engine.getVersion(), engine.isDebug()));
      loadTx(engine);
      if (VersionUtilities.isR5Plus(version)) {
        engine.loadPackage("hl7.fhir.uv.extensions", null);
      }
      return engine;
    }

    public ValidationEngine fromSource(String src) throws IOException, URISyntaxException {
      ValidationEngine engine = new ValidationEngine(defaultInstanceValidatorParameters);
      engine.loadCoreDefinitions(src, false, terminologyCachePath, userAgent, timeTracker, loggingService);
      engine.getContext().setCanRunWithoutTerminology(canRunWithoutTerminologyServer);
      engine.getContext().setPackageTracker(engine);
      if (txServer != null) {
        engine.setTerminologyServer(txServer, txLog, txVersion, ecosystem);
      }
      engine.setVersion(version);
      engine.setIgLoader(new IgLoader(engine.getPcm(), engine.getContext(), engine.getVersion(), engine.isDebug()));
      if (thoVersion != null) {
        loadTx(engine);
      }
      if (extensionsVersion != null) {
        loadExt(engine);
      }
      return engine;
    }

    private void loadTx(ValidationEngine engine) throws FHIRException, IOException {
      String pid = null;
      if (VersionUtilities.isR3Ver(version)) {
        pid =  "hl7.terminology.r3";
      }
      if (VersionUtilities.isR4Ver(version)) {
        pid =  "hl7.terminology.r4";
      }
      if (VersionUtilities.isR4BVer(version)) {
        pid =  "hl7.terminology.r4";
      }
      if (VersionUtilities.isR5Plus(version)) {
        pid =  "hl7.terminology.r5";
      }
      if (pid != null) {
        engine.loadPackage(pid, thoVersion);
      }
    }

    private void loadExt(ValidationEngine engine) throws FHIRException, IOException {
      String pid = null;
      if (VersionUtilities.isR3Ver(version)) {
        pid =  "hl7.fhir.uv.extensions.r3";
      }
      if (VersionUtilities.isR4Ver(version)) {
        pid =  "hl7.fhir.uv.extensions.r4";
      }
      if (VersionUtilities.isR4BVer(version)) {
        pid =  "hl7.fhir.uv.extensions.r4";
      }
      if (VersionUtilities.isR5Plus(version)) {
        pid =  "hl7.fhir.uv.extensions.r5";
      }
      if (pid != null) {
        engine.loadPackage(pid, extensionsVersion);
      }
    }

  }

  /**
   *
   * @param src
   * @param recursive
   * @param terminologyCachePath
   * @param userAgent
   * @param tt
   * @param loggingService
   * @throws FHIRException
   * @throws IOException
   *
   * @see IgLoader#loadIgSource(String, boolean, boolean) loadIgSource for detailed description of the src parameter
   */
  private void loadCoreDefinitions(String src, boolean recursive, String terminologyCachePath, String userAgent, TimeTracker tt, ILoggingService loggingService) throws FHIRException, IOException {
    NpmPackage npm = getPcm().loadPackage(src, null);
    if (npm != null) {
      version = npm.fhirVersion();
      SimpleWorkerContext.SimpleWorkerContextBuilder contextBuilder = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).withLoggingService(loggingService);
      if (terminologyCachePath != null)
        contextBuilder = contextBuilder.withTerminologyCachePath(terminologyCachePath);
      // the validator, whoever built the engine: a tool that gives none of its own is still the
      // validator to a terminology server (see VersionUtil.toolingUserAgent)
      contextBuilder.withUserAgent(userAgent != null ? userAgent : Common.getValidatorUserAgent());

      context = contextBuilder.fromPackage(npm, ValidatorUtils.loaderForVersion(ModelContext.fullCoreContext(), version), false);
    } else {
      Map<String, ByteProvider> source = igLoader.loadIgSource(src, recursive, true);
      if (version == null) {
        version = getVersionFromPack(source);
      }
      SimpleWorkerContext.SimpleWorkerContextBuilder contextBuilder = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext());
      if (terminologyCachePath != null)
        contextBuilder = contextBuilder.withTerminologyCachePath(terminologyCachePath);
      // the validator, whoever built the engine: a tool that gives none of its own is still the
      // validator to a terminology server (see VersionUtil.toolingUserAgent)
      contextBuilder.withUserAgent(userAgent != null ? userAgent : Common.getValidatorUserAgent());
      context = contextBuilder.fromDefinitions(source, ValidatorUtils.loaderForVersion(ModelContext.fullCoreContext(), version), new PackageInformation(src, version, new Date()));
      ValidatorUtils.grabNatives(getBinaries(), source, "http://hl7.org/fhir");
    }
    // ucum-essence.xml should be in the class path. if it's not, ask about how to sort this out 
    // on https://chat.fhir.org/#narrow/stream/179167-hapi
    try {
      ClassLoader classLoader = ValidationEngine.class.getClassLoader();
      InputStream ue = classLoader.getResourceAsStream("ucum-essence.xml");
      context.setUcumService(new UcumEssenceService(ue));
    } catch (Exception e) {
      throw new FHIRException("Error loading UCUM from embedded ucum-essence.xml: "+e.getMessage(), e);
    }
    initContext(tt);
  }

  protected void initContext(TimeTracker tt) throws IOException {
    context.setCanNoTS(true);
    context.setAllowLoadingDuplicates(true); // because of Forge
    context.setExpansionParameters(makeExpProfile());
    if (tt != null) {
      context.setClock(tt);
    }
    NpmPackage npmX = getPcm().loadPackage(CommonPackages.ID_XVER, CommonPackages.VER_XVER);
    context.loadFromPackage(npmX, null);

    this.fhirPathEngine = new FHIRPathEngine(context);
    this.fhirPathEngine.setAllowDoubleQuotes(false);
  }

  private String getVersionFromPack(Map<String, ByteProvider> source) throws FileNotFoundException, IOException {
    if (source.containsKey("version.info")) {
      IniFile vi = new IniFile(new ByteArrayInputStream(removeBom(source.get("version.info").getBytes())));
      return vi.getStringProperty("FHIR", "version");
    } else {
      throw new Error("Missing version.info?");
    }
  }

  private byte[] removeBom(byte[] bs) {
    if (bs.length > 3 && bs[0] == -17 && bs[1] == -69 && bs[2] == -65)
      return Arrays.copyOfRange(bs, 3, bs.length);
    else
      return bs;
  }

  private Parameters makeExpProfile() {
    Parameters ep = new Parameters();
    ep.addParameter("profile-url", "http://hl7.org/fhir/ExpansionProfile/dc8fd4bc-091a-424a-8a3b-6198ef146891"); // change this to blow the cache
    // all defaults....
    return ep;
  }

  /**
   * @deprecated use {@link #connectToTSServer(String, String, FhirPublication, String)} - true means
   * the default ecosystem if the server is the default one, and none otherwise (FhirSettings.getDefaultTxEcosystemFor()); false means none
   */
  @Deprecated
  public String connectToTSServer(String url, String log, FhirPublication version, boolean useEcosystem) throws URISyntaxException, IOException, FHIRException {
    return connectToTSServer(url, log, null, version, useEcosystem ? FhirSettings.getDefaultTxEcosystemFor(url) : null);
  }

  /**
   * @deprecated use {@link #connectToTSServer(String, String, String, FhirPublication, String)} - true means
   * the default ecosystem if the server is the default one, and none otherwise (FhirSettings.getDefaultTxEcosystemFor()); false means none
   */
  @Deprecated
  public String connectToTSServer(String url, String log, String txCachePath, FhirPublication version, boolean useEcosystem) throws URISyntaxException, IOException, FHIRException {
    return connectToTSServer(url, log, txCachePath, version, useEcosystem ? FhirSettings.getDefaultTxEcosystemFor(url) : null);
  }

  /**
   * Connect to a terminology server. ecosystem is the ecosystem coordination server (tx-reg)
   * consulted to route requests to other servers - typically FhirSettings.getTxEcosystem() -
   * or null to send everything to the one server. A null url means no terminology server at
   * all, and then the ecosystem is not consulted either
   */
  public String connectToTSServer(String url, String log, FhirPublication version, String ecosystem) throws URISyntaxException, IOException, FHIRException {
    return connectToTSServer(url, log, null, version, ecosystem);
  }

  public String connectToTSServer(String url, String log, String txCachePath, FhirPublication version, String ecosystem) throws URISyntaxException, IOException, FHIRException {
    context.setTlogging(false);
    if (url == null) {
      context.setCanRunWithoutTerminology(true);
      context.setNoTerminologyServer(true);
      return "n/a: No Terminology Server";
    } else {
      try {
        TerminologyClientFactory factory = new TerminologyClientFactory(version);
        context.connectToTSServer(factory, url, context.getUserAgent(), log, ecosystem);
        return "Connected to Terminology Server at "+url;
      } catch (Exception e) {
        if (context.isCanRunWithoutTerminology()) {
          return "n/a: Running without Terminology Server (error: " + e.getMessage() + ")";
        } else
          throw e;
      }
    }
  }

  public void loadProfile(String src) throws FHIRException, IOException {
    if (context.hasResource(StructureDefinition.class, src))
      return;
    if (context.hasResource(ImplementationGuide.class, src))
      return;

    try {
      byte[] source = ProfileLoader.loadProfileSource(src);
      FhirFormat fmt = FormatUtilities.determineFormat(source);
      IParser parser;
      try {
        parser = FormatUtilities.makeParser(fmt);
      } catch (Error e) {
        // makeParser throws an Error when it can't make a parser. Say what the user can do about it. Only that: an
        // Error from the parse (a StackOverflowError, say) is not about the profile being unknown
        if (e instanceof VirtualMachineError) {
          throw e;
        }
        throw new FHIRException("the profile is not known, and its definition can't be read from here. Use the canonical URL of the profile, and load the file or package that defines it with -ig", e);
      }
      Resource r = parser.parse(source);
      context.cacheResource(r);
    } catch (Exception e) {
      throw new FHIRException("Error loading profile "+src+": "+e.getMessage(), e);
    }
  }

  // testing entry point
  public OperationOutcome validate(FhirFormat format, InputStream stream, List<String> profiles) throws FHIRException, IOException, EOperationOutcome {
    List<ValidationMessage> messages = new ArrayList<ValidationMessage>();
    InstanceValidator validator = getSealedValidator(format);
    validator.validate(newFrame(getValidatorSettings(), messages), stream, format, asSdList(profiles));
    return ValidatorUtils.messagesToOutcome(messages, context, fhirPathEngine);
  }

  public List<StructureDefinition> asSdList(List<String> profiles) throws Error {
    List<StructureDefinition> list = new ArrayList<>();
    if (profiles != null) {
      for (String p : profiles) {
        StructureDefinition sd = context.fetchResource(StructureDefinition.class, p);
        if (sd == null) {
          throw new Error("Unable to resolve profile " + p);
        }
        list.add(sd);
      }
    }
    return list;
  }

  @Deprecated(since="2026-02-20")
  public OperationOutcome validate(String source, List<String> profiles, IValidationEngineLoader loader, boolean all) throws FHIRException, IOException, InterruptedException {
    List<String> l = new ArrayList<String>();
    List<SourceFile> refs = new ArrayList<>();
    l.add(source);
    return (OperationOutcome) validate(l, new InstanceValidatorParameters().setProfiles(profiles), refs, null, loader, all, 0, true);
  }

  public Resource validate(List<String> sources, InstanceValidatorParameters instanceValidatorParameters, List<SourceFile> refs, List<ValidationRecord> record, IValidationEngineLoader loader, boolean all, int delay, boolean first) throws FHIRException, IOException, InterruptedException {
    boolean asBundle = ValidatorUtils.parseSources(sources, refs, context);
    Bundle results = new Bundle();
    results.setType(Bundle.BundleType.COLLECTION);
    boolean found = false;

    for (SourceFile ref : refs) {
      if (ref.isProcess()) {
        found = true;
      }
    }
    if (!found) {
      return null;
    } else if (!first && delay != 0) {
      Thread.sleep(delay);
    }

    // round one: try to read them all natively
    // Ignore if it fails.The purpose of this is to make dependencies 
    // available for other resources to depend on. if it fails to load, there'll be an error if there's
    // something that should've been loaded
    Map<SourceFile, Exception> loadFailures = new HashMap<>();
    for (SourceFile ref : refs) {
      if ((ref.isProcess() || all) && !ref.isKnownToBeMissing()) {
        try {
          ref.setCnt(igLoader.loadContent(ref.getRef(), "validate", false, first));
        } catch (Exception e) {
          // a source that can't be read (empty, format not recognised) is reported below as the result for that source; the others are still validated
          loadFailures.put(ref, e);
        }
        if (loader != null && ref.getCnt() != null) {
          try {
            loader.load(ref.getCnt());
          } catch (Throwable t) {
            log.debug("Error during round 1 scanning: "+t.getMessage());
          }
        }
      }
    }

    for (SourceFile ref : refs) {
      if (loadFailures.containsKey(ref)) {
        Exception e = loadFailures.get(ref);
        log.error("Unable to read " + ref.getRef() + ": " + e.getMessage());
        List<ValidationMessage> messages = new ArrayList<ValidationMessage>();
        messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.EXCEPTION, "$", context.formatMessage(I18nConstants.VALIDATION_CONTENT_NOT_READ, e.getMessage()), IssueSeverity.FATAL).setMessageId(I18nConstants.VALIDATION_CONTENT_NOT_READ));
        if (record != null) {
          record.add(new ValidationRecord(ref.getRef(), messages));
        }
        try {
          OperationOutcome outcome = ValidatorUtils.messagesToOutcome(messages, context, fhirPathEngine);
          ExtensionUtilities.addStringExtension(outcome, ExtensionDefinitions.EXT_OO_FILE, ref.getRef());
          results.addEntry().setResource(outcome);
        } catch (EOperationOutcome eo) {
          throw new FHIRException(eo);
        }
        ref.setProcess(false);
      } else if ((ref.isProcess() || all) && ref.getCnt() != null) {
        TimeTracker.Session tts = context.clock().start("validation");
        context.clock().milestone();
        log.info("  Validate " + ref.getRef());

        try {
          OperationOutcome outcome = validate(ref.getRef(), ref.getCnt().getFocus(), ref.getCnt().getCntType(), instanceValidatorParameters, record, true);
          ExtensionUtilities.addStringExtension(outcome, ExtensionDefinitions.EXT_OO_FILE, ref.getRef());
          log.info(" " + context.clock().milestone());
          results.addEntry().setResource(outcome);
          tts.end();
        } catch (Exception e) {
          log.error("Validation Infrastructure fail validating " + ref + ": " + e.getMessage());
          tts.end();
          throw new FHIRException(e);
        }
        ref.setProcess(false);
      }
    }
    if (asBundle)
      return results;
    else
      return results.getEntryFirstRep().getResource();
  }

  public ValidatedFragments validateAsFragments(byte[] source, FhirFormat cntType, InstanceValidatorParameters instanceValidatorParameters, List<ValidationMessage> messages) throws FHIRException, IOException, EOperationOutcome {
    InstanceValidator validator = getSealedValidator(cntType);

    ValidationFrame frame = newFrame(getValidatorSettings(instanceValidatorParameters), messages);
    validator.validate(frame, new ByteArrayInputStream(source), cntType, asSdList(instanceValidatorParameters.getProfiles()));
    ValidationLevel.removeMessagesBelowLevel(messages, instanceValidatorParameters.getLevel());
    if (frame.getValidatedContent() != null) {
      for (var vf : frame.getValidatedContent()) {
        ValidationLevel.removeMessagesBelowLevel(vf.getErrors(), instanceValidatorParameters.getLevel());
      }
    }
    return new ValidatedFragments(frame.getValidatedContent(),
      ValidationTime.fromTimeTracker(frame.getTimeTracker()));
  }

  /**
   * @deprecated
   */
  @Deprecated(since="2026-02-20")
  public OperationOutcome validate(byte[] source, FhirFormat cntType, List<String> profiles, List<ValidationMessage> messages) throws FHIRException, IOException, EOperationOutcome {
    InstanceValidator validator = getSealedValidator(cntType);

    validator.validate(newFrame(getValidatorSettings(), messages), new ByteArrayInputStream(source), cntType, asSdList(profiles));
    return ValidatorUtils.messagesToOutcome(messages, context, fhirPathEngine);
  }

  public OperationOutcome validate(String location, ByteProvider source, FhirFormat cntType, InstanceValidatorParameters instanceValidatorParameters, List<ValidationRecord> record) throws FHIRException, IOException, EOperationOutcome, SAXException {
    return validate(location, source, cntType, instanceValidatorParameters, record, false);
  }

  /**
   * @param reportFailure if true, an exception while the content is validated becomes a fatal message for this content
   *   (along with whatever was found before it), instead of being thrown. This is what a run over a set of files wants:
   *   one file that can't be validated doesn't cost the results of the others
   */
  private OperationOutcome validate(String location, ByteProvider source, FhirFormat cntType, InstanceValidatorParameters instanceValidatorParameters, List<ValidationRecord> record, boolean reportFailure) throws FHIRException, IOException, EOperationOutcome, SAXException {
    List<ValidationMessage> messages = new ArrayList<ValidationMessage>();
    if (doNative) {
      SchemaValidator.validateSchema(location, cntType, messages);
    }
    InstanceValidator validator = getSealedValidator(cntType);

    ValidationFrame frame = newFrame(getValidatorSettings(instanceValidatorParameters), messages);
    List<StructureDefinition> profiles = asSdList(instanceValidatorParameters.getProfiles());
    Element res = null;
    Throwable failure = null;
    try {
      res = validator.validate(frame, new ByteArrayInputStream(source.getBytes()), cntType, profiles);
    } catch (Throwable e) {
      // Throwable, not Exception: the element model and the validator throw java.lang.Error for some content
      // (e.g. Element.getNamedChild for a repeated element), and a StackOverflowError is about this content too.
      // Running out of memory (or any other VM failure) is not about this content, and is never swallowed
      if (!reportFailure || (e instanceof VirtualMachineError && !(e instanceof StackOverflowError))) {
        throw e;
      }
      failure = e;
      log.error("Validation Infrastructure fail validating " + location + ": " + e, e);
      messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.EXCEPTION, "$", context.formatMessage(I18nConstants.VALIDATION_ENDED_WITH_EXCEPTION, e.toString()), IssueSeverity.FATAL).setMessageId(I18nConstants.VALIDATION_ENDED_WITH_EXCEPTION));
    }
    ValidationLevel.removeMessagesBelowLevel(messages, instanceValidatorParameters.getLevel());
    boolean first = true;
    for (String fn : failure != null ? new ArrayList<String>() : matchetypes) {
      if (first) {
        messages.removeIf(msg -> msg.getLevel() != IssueSeverity.FATAL);
        first = false;
      }
      byte[] cnt = FileUtilities.fileToBytes(fn);
      Element exp = Manager.parseSingle(validator.getContext(), new ByteArrayInputStream(cnt), FormatUtilities.determineFormat(cnt));
      log.info("  Validate against matchetype " + fn);
      MatchetypeValidator mv = new MatchetypeValidator(validator.getFHIRPathEngine());
      ValidationMessage vm = new ValidationMessage(Source.MatchetypeValidator, IssueType.INFORMATIONAL, res.fhirType(), "Validate aginast Matchetype "+fn, IssueSeverity.INFORMATION);
      messages.add(vm);
      List<ValidationMessage> mtErrors = new ArrayList<ValidationMessage>();
      mv.compare(frame, mtErrors, res.fhirType(), exp, res);
      if (mtErrors.isEmpty()) {
        vm.setMessage(vm.getMessage()+" - All OK");
      } else {
        messages.addAll(mtErrors);
      }
    }

    if (showTimes) {
      log.info(location + ": " + frame.reportTimes());
    }
    if (record != null) {
      boolean found = false;
      for (ValidationRecord t : record) {
        if (t.getLocation().equals(location)) {
          found = true;
          t.setMessages(messages);
        }
      }
      if (!found) {
        record.add(new ValidationRecord(location, messages));
      }
    }
    return ValidatorUtils.messagesToOutcome(messages, context, fhirPathEngine);
  }

  /**
   * @deprecated displayOption has never had any effect, and is ignored
   */
  @Deprecated(since="2026-11-21")
  public OperationOutcome validate(String location, byte[] source, FhirFormat cntType, List<String> profiles, IdStatus resourceIdRule, boolean anyExtensionsAllowed, BestPracticeWarningLevel bpWarnings, org.hl7.fhir.services.validation.constants.CheckDisplayOption displayOption) throws FHIRException, IOException, EOperationOutcome, SAXException {
    return validate(location, source, cntType, profiles, resourceIdRule, anyExtensionsAllowed, bpWarnings);
  }

  /**
   * @deprecated
   */
  @Deprecated(since="2026-02-20")
  public OperationOutcome validate(String location, byte[] source, FhirFormat cntType, List<String> profiles, IdStatus resourceIdRule, boolean anyExtensionsAllowed, BestPracticeWarningLevel bpWarnings) throws FHIRException, IOException, EOperationOutcome, SAXException {
    List<ValidationMessage> messages = new ArrayList<ValidationMessage>();
    if (doNative) {
      SchemaValidator.validateSchema(location, cntType, messages);
    }
    InstanceValidator validator = getSealedValidator(cntType);
    ValidatorSettings settings = getValidatorSettings();
    settings.setResourceIdRule(resourceIdRule);
    settings.setBpWarnings(bpWarnings);
    validator.validate(newFrame(settings, messages), new ByteArrayInputStream(source), cntType, asSdList(profiles));
    return ValidatorUtils.messagesToOutcome(messages, context, fhirPathEngine);
  }

  public org.hl7.fhir.services.elementmodel.Element transform(String source, String map) throws FHIRException, IOException {
    Content cnt = igLoader.loadContent(source, "validate", false, true);
    return transform(cnt.getFocus(), cnt.getCntType(), map);
  }

  public StructureMap compile(String mapUri) throws FHIRException, IOException {
    StructureMap map = context.fetchResource(StructureMap.class, mapUri);
    return map;
  }

  public org.hl7.fhir.services.elementmodel.Element transform(ByteProvider source, FhirFormat cntType, String mapUri) throws FHIRException, IOException {
    List<Base> outputs = new ArrayList<>();
    StructureMapTools scu = ValidatingFHIRPathHostServices.attachTo(new StructureMapTools(context, new TransformSupportServices(outputs, mapLog, context)));
    StructureMap map = context.fetchResource(StructureMap.class, mapUri);
    if (map == null) throw new Error("Unable to find map " + mapUri + " (Known Maps = " + context.listMapUrls() + ")");
    org.hl7.fhir.services.elementmodel.Element resource = Manager.build(context, scu.getTargetType(map));
    StructureDefinition sourceSD = getSourceResourceFromStructureMap(scu, map);
    ParserBase parser = Manager.makeParser(context, cntType);
    if (sourceSD.getKind() == StructureDefinition.StructureDefinitionKind.LOGICAL) {
      parser.setLogical(sourceSD);
    }
    org.hl7.fhir.services.elementmodel.Element src = parser.parseSingle(new ByteArrayInputStream(source.getBytes()), null);
    scu.transform(null, src, map, resource);
    resource.populatePaths(null);
    return resource;
  }

  private StructureDefinition getSourceResourceFromStructureMap(StructureMapTools scu, StructureMap map) {
    StructureMap.StructureMapGroupComponent g = map.getGroupList().get(0);
    int count = 0;
    for (StructureMap.StructureMapGroupInputComponent inp : g.getInputList()) {
      if (inp.getMode() == StructureMap.StructureMapInputModeVS.SOURCE)
        count++;
    }
    if (count > 1)
      throw new DefinitionException("This engine does not support multiple source inputs");
    return scu.getSourceType(map);
  }


  public Resource generate(String source, String version) throws FHIRException, IOException, EOperationOutcome {
    Content cnt = igLoader.loadContent(source, "validate", false, true);
    Resource res = igLoader.loadResourceByVersion(version, cnt.getFocus().getBytes(), source);
    RenderingContext rc = new RenderingContext(context, new RendererFactory(), null, null, "http://hl7.org/fhir", "", null, ResourceRendererMode.END_USER, GenerationRules.VALID_RESOURCE);
    genResource(res, rc);
    return (Resource) res;
  }

  public void genResource(Resource res, RenderingContext rc) throws IOException, EOperationOutcome {
    if (res instanceof Bundle) {
      Bundle bnd = (Bundle) res;
      for (BundleEntryComponent be : bnd.getEntryList()) {
        if (be.hasResource()) {
          genResource(be.getResource(), rc);
        }
      }
    } else {
      new RendererFactory().factory(res, rc).renderResource(ResourceWrapper.forResource(rc.getWorker(), res));
    }
  }

  public void convert(String source, String output) throws FHIRException, IOException {
    Content cnt = igLoader.loadContent(source, "validate", false, true);
    Element e = Manager.parseSingle(context, new ByteArrayInputStream(cnt.getFocus().getBytes()), cnt.getCntType());
    try (OutputStream stream = ManagedFileAccess.outStream(output)) {
      Manager.compose(context, e, stream, (output.endsWith(".json") ? FhirFormat.JSON : FhirFormat.XML), OutputStyle.PRETTY, null);
    }
  }

  /**
   * the FHIRPath engine for evaluating or checking an expression outside a validation, with the FHIRPath settings
   * (double quotes, implicit string conversion, case insensitive types) of the engine's settings, as a call to
   * validate() sets them (InstanceValidator.applyFHIRPathSettings). The validator is a new one, so the engine is too
   */
  private FHIRPathEngine fhirPathEngine() throws FHIRException, IOException {
    FHIRPathEngine fpe = this.getValidator(null).getFHIRPathEngine();
    ValidatorSettings settings = getValidatorSettings();
    fpe.setAllowDoubleQuotes(settings.isAllowDoubleQuotesInFHIRPath());
    fpe.setDoImplicitStringConversion(settings.isDoImplicitFHIRPathStringConversion());
    fpe.setFhirPathTypesCaseInsensitive(settings.isFhirPathTypesCaseInsensitive());
    return fpe;
  }

  public String evaluateFhirPath(String source, String expression) throws FHIRException, IOException {
    Content cnt = igLoader.loadContent(source, "validate", false, true);
    FHIRPathEngine fpe = fhirPathEngine();
    Element e = Manager.parseSingle(context, new ByteArrayInputStream(cnt.getFocus().getBytes()), cnt.getCntType());
    ExpressionNode exp = fpe.parse(expression);
    return fpe.evaluateToString(fhirPathContext(), e, e, e, exp);
  }

  public String evaluateFhirPath(byte[] resource, FhirFormat format, String expression) throws FHIRException, IOException {
    FHIRPathEngine fpe = fhirPathEngine();
    Element e = Manager.parseSingle(context, new ByteArrayInputStream(resource), format);
    ExpressionNode exp = fpe.parse(expression);
    return fpe.evaluateToString(fhirPathContext(), e, e, e, exp);
  }

  /**
   * Static type checking of a FHIRPath expression, without evaluating it: the expression is parsed, then checked
   * against the type it would be evaluated on.
   *
   * @param type the type the expression is evaluated on: a type name (Bundle, Coding), a path in one
   *             (Bundle.entry), or the URL of a StructureDefinition
   * @param expression the FHIRPath expression
   * @return the issues found: an error if the expression doesn't parse, or doesn't check against the type; the
   *         warnings the checking raises; and, when there's no error, information on the type the expression returns.
   *         Whatever the expression is, the result is an OperationOutcome: a failure in parsing or checking it is an
   *         error issue, not an exception
   */
  public OperationOutcome checkFhirPath(String type, String expression) throws IOException {
    List<ValidationMessage> messages = new ArrayList<>();
    FHIRPathEngine fpe = fhirPathEngine();
    ExpressionNode exp = null;
    try {
      exp = fpe.parse(expression);
    } catch (FHIRLexerException e) {
      messages.add(fhirPathIssue(ValidationMessage.IssueType.INVALID, ValidationMessage.IssueSeverity.ERROR, e.getMessage(), e.getLocation(), null));
    } catch (RuntimeException | StackOverflowError e) {
      messages.add(fhirPathIssue(ValidationMessage.IssueType.INVALID, ValidationMessage.IssueSeverity.ERROR, fhirPathFailure("parsed", e), null, null));
    }
    if (exp != null) {
      String root = Utilities.isAbsoluteUrl(type) ? null : type.contains(".") ? type.substring(0, type.indexOf('.')) : type;
      try {
        List<FHIRPathEngine.IssueMessage> warnings = new ArrayList<>();
        TypeDetails td = fpe.checkOnTypes(fhirPathContext(), root, root, List.of(type), exp, warnings);
        for (FHIRPathEngine.IssueMessage w : warnings) {
          messages.add(fhirPathIssue(ValidationMessage.IssueType.INVALID, ValidationMessage.IssueSeverity.WARNING, w.getMessage(), null, w.getId()));
        }
        messages.add(fhirPathIssue(ValidationMessage.IssueType.INFORMATIONAL, ValidationMessage.IssueSeverity.INFORMATION,
          "The expression returns " + (td == null || td.hasNoTypes() ? "nothing"
            : (td.getCollectionStatus() == ExpressionNode.CollectionStatus.SINGLETON ? "a single " : "a collection of ") + td.describeMin()), null, null));
      } catch (PathEngineException e) {
        messages.add(fhirPathIssue(ValidationMessage.IssueType.INVALID, ValidationMessage.IssueSeverity.ERROR, e.getMessage(), e.getLocation(), null));
      } catch (FHIRException e) {
        messages.add(fhirPathIssue(ValidationMessage.IssueType.INVALID, ValidationMessage.IssueSeverity.ERROR, e.getMessage(), null, null));
      } catch (RuntimeException | StackOverflowError e) {
        messages.add(fhirPathIssue(ValidationMessage.IssueType.INVALID, ValidationMessage.IssueSeverity.ERROR, fhirPathFailure("checked", e), null, null));
      }
    }
    return OperationOutcomeUtilities.createOutcome(messages);
  }

  /** the message for a parsing or checking failure that isn't a (reported) error in the expression */
  private String fhirPathFailure(String what, Throwable e) {
    if (e instanceof StackOverflowError) {
      return "The expression could not be " + what + ": it is too complex";
    }
    return "The expression could not be " + what + ": " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
  }

  private ValidationMessage fhirPathIssue(ValidationMessage.IssueType type, ValidationMessage.IssueSeverity level, String message, SourceLocation location, String messageId) {
    ValidationMessage vm = location == null
      ? new ValidationMessage(ValidationMessage.Source.InstanceValidator, type, null, message, level)
      : new ValidationMessage(ValidationMessage.Source.InstanceValidator, type, location.getLine(), location.getColumn(), null, message, level);
    if (messageId != null) {
      vm.setMessageId(messageId);
    }
    return vm;
  }

  public OperationOutcome compareMatchetype(byte[] resource, FhirFormat resourceFormat,
      byte[] matchetype, FhirFormat matchetypeFormat) throws FHIRException, IOException {
    InstanceValidator validator = getSealedValidator(resourceFormat);
    Element res = Manager.parseSingle(context, new ByteArrayInputStream(resource), resourceFormat);
    Element exp = Manager.parseSingle(context, new ByteArrayInputStream(matchetype), matchetypeFormat);

    MatchetypeValidator mv = new MatchetypeValidator(validator.getFHIRPathEngine());
    List<ValidationMessage> messages = new ArrayList<>();
    mv.compare(newFrame(getValidatorSettings(), messages), messages, res.fhirType(), exp, res);

    OperationOutcome oo = new OperationOutcome();
    if (messages.isEmpty()) {
      oo.addIssue().setSeverity(OperationOutcome.IssueSeverity.INFORMATION)
        .setCode(OperationOutcome.IssueType.INFORMATIONAL)
        .getDetails().setText("Matchetype comparison: All OK");
    } else {
      for (ValidationMessage msg : messages) {
        oo.addIssue()
          .setSeverity(OperationOutcome.IssueSeverity.fromCode(msg.getLevel().toCode()))
          .setCode(OperationOutcome.IssueType.fromCode(msg.getType().toCode()))
          .getDetails().setText(msg.getMessage());
      }
    }
    ExtensionUtilities.addStringExtension(oo, ExtensionDefinitions.EXT_VALIDATOR_VERSION, ValidatorUtils.getValidatorVersionDescription());
    return oo;
  }

  public byte[] generateTestData(String profileUrl, org.hl7.fhir.utilities.json.model.JsonArray data,
      org.hl7.fhir.utilities.json.model.JsonArray mappings, FhirFormat outputFormat, boolean asBundle) throws Exception {
    StructureDefinition profile = context.fetchResource(StructureDefinition.class, profileUrl);
    if (profile == null) {
      throw new FHIRException("Profile not found: " + profileUrl);
    }
    if (!profile.hasSnapshot()) {
      new ProfileUtilities(context, null, null).setAutoFixSliceNames(true)
          .generateSnapshot(context.fetchResource(StructureDefinition.class, profile.getBaseDefinition()),
              profile, profile.getUrl(), null, profile.getName());
    }

    FHIRPathEngine fpe = new FHIRPathEngine(context);
    TestDataHostServices hs = new TestDataHostServices(context,
        new DateTimeType(new Date()), new DateType(new Date()),
        new StringType(VersionUtilities.getSpecUrl(context.getFHIRVersion())));
    hs.registerFunction(new GlobalObjectRandomFunction());
    hs.registerFunction(new BaseTableWrapper.TableColumnFunction());
    hs.registerFunction(new BaseTableWrapper.TableDateColumnFunction());
    hs.registerFunction(new TestDataFactory.CellLookupFunction());
    hs.registerFunction(new TestDataFactory.TableLookupFunction());
    fpe.setHostServices(hs);

    String baseDataPath = TestDataFactory.getBaseData(false).getAbsolutePath();

    InlineTableDataProvider tbl = new InlineTableDataProvider(data);
    ProfileBasedFactory factory = new ProfileBasedFactory(fpe,
        baseDataPath, tbl, new HashMap<>(),
        mappings != null ? mappings : new org.hl7.fhir.utilities.json.model.JsonArray());
    factory.setTesting(true);

    if (asBundle) {
      Element bundle = Manager.parse(context,
          new ByteArrayInputStream("{\"resourceType\":\"Bundle\",\"type\":\"collection\"}".getBytes()), FhirFormat.JSON).get(0).getElement();
      bundle.makeElement("id").setValue(java.util.UUID.randomUUID().toString().toLowerCase());
      while (tbl.nextRow()) {
        Element resource = factory.generate(profile);
        Element be = bundle.makeElement("entry");
        be.makeElement("fullUrl").setValue("urn:uuid:" + java.util.UUID.randomUUID().toString().toLowerCase());
        // the children move to the entry (they're its children now, and say so); the resource they came from is not used again
        be.makeElement("resource").getChildList().addAll(resource.getChildList());
      }
      tbl.reset();
      ByteArrayOutputStream bs = new ByteArrayOutputStream();
      Manager.compose(context, bundle, bs, outputFormat, OutputStyle.PRETTY, null);
      return bs.toByteArray();
    } else {
      if (tbl.nextRow()) {
        byte[] result = factory.generateFormat(profile, outputFormat);
        tbl.reset();
        return result;
      } else {
        throw new FHIRException("No data rows provided for test data generation");
      }
    }
  }

  public byte[] convertFormat(byte[] resource, FhirFormat inputFormat, FhirFormat outputFormat) throws FHIRException, IOException {
    Element e = Manager.parseSingle(context, new ByteArrayInputStream(resource), inputFormat);
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    Manager.compose(context, e, baos, outputFormat, OutputStyle.PRETTY, null);
    return baos.toByteArray();
  }

  public byte[] generateSnapshot(byte[] resource, FhirFormat format) throws FHIRException, IOException {
    // XML and JSON are read and written in the FHIR version of the context, as the snapshot command does for a file.
    // For a version of the context that there's no reader for (an interim version), it's read as the context reads it
    String versionedName = format == FhirFormat.XML ? "snapshot.xml" : format == FhirFormat.JSON ? "snapshot.json" : null;
    Resource res;
    if (versionedName != null && igLoader != null && IgLoader.loadsResourcesOfVersion(context.getFHIRVersion())) {
      res = igLoader.loadResourceByVersion(context.getFHIRVersion(), resource, versionedName);
    } else {
      versionedName = null;
      Element e = Manager.parseSingle(context, new ByteArrayInputStream(resource), format);
      res = new ObjectConverter(context).convert(e);
    }
    if (!(res instanceof StructureDefinition))
      throw new FHIRException("Require a StructureDefinition for generating a snapshot");
    StructureDefinition sd = (StructureDefinition) res;
    StructureDefinition base = context.fetchResource(StructureDefinition.class, sd.getBaseDefinition());
    if (base == null)
      throw new FHIRException("Unable to find base definition: " + sd.getBaseDefinition());
    new ProfileUtilities(context, null, null).setAutoFixSliceNames(true).generateSnapshot(base, sd, sd.getUrl(), null, sd.getName());
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    if (versionedName != null) {
      handleOutputToStream(sd, versionedName, baos, context.getFHIRVersion());
    } else if (format == FhirFormat.XML) {
      new XmlParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).compose(baos, sd);
    } else {
      new JsonParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).compose(baos, sd);
    }
    return baos.toByteArray();
  }

  public byte[] generateNarrative(byte[] resource, FhirFormat format) throws FHIRException, IOException, EOperationOutcome {
    Element e = Manager.parseSingle(context, new ByteArrayInputStream(resource), format);
    Resource res = new ObjectConverter(context).convert(e);
    RenderingContext rc = new RenderingContext(context, new RendererFactory(), null, null, "http://hl7.org/fhir", "", null, ResourceRendererMode.END_USER, GenerationRules.VALID_RESOURCE);
    genResource(res, rc);
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    if (format == FhirFormat.XML) {
      new XmlParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).compose(baos, res);
    } else {
      new JsonParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).compose(baos, res);
    }
    return baos.toByteArray();
  }

  public byte[] transform(byte[] resource, FhirFormat format, String mapUri, FhirFormat outputFormat) throws FHIRException, IOException {
    Element result = transform(ByteProvider.forBytes(resource), format, mapUri);
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    Manager.compose(context, result, baos, outputFormat, OutputStyle.PRETTY, null);
    return baos.toByteArray();
  }

  /**
   * Build a FHIR Questionnaire from a StructureDefinition profile, covering the
   * whole profile. Equivalent to
   * {@link #generateQuestionnaire(String, FhirFormat, List)} with no selection.
   */
  public byte[] generateQuestionnaire(String profileUrl, FhirFormat outputFormat) throws FHIRException, IOException {
    return generateQuestionnaire(profileUrl, outputFormat, null);
  }

  /**
   * Build a FHIR Questionnaire from a StructureDefinition profile. The Questionnaire
   * is always built from the profile's <b>snapshot</b> (one is generated on the fly if
   * absent). Coded elements have their ValueSets expanded and attached as answer options.
   * The profile must already be resolvable in the engine context (load the containing
   * IG first).
   *
   * <p>When {@code selectExpressions} is non-empty, the full Questionnaire is built and
   * then <b>pruned</b>: each FHIRPath expression is evaluated against every
   * {@code ElementDefinition} of the snapshot, and an element is "selected" if <i>any</i>
   * expression evaluates to {@code true} for it. A Questionnaire item is kept when its
   * element path is selected, is an ancestor of a selected path, or is a descendant of a
   * selected path — so the item tree stays connected. MustSupport filtering is not a
   * special case: pass {@code "mustSupport = true"} as one of the expressions.</p>
   *
   * <p>When {@code selectExpressions} is null/empty the whole Questionnaire is returned.</p>
   *
   * @param profileUrl        canonical URL of the StructureDefinition profile
   * @param outputFormat      format of the returned bytes (JSON or XML)
   * @param selectExpressions FHIRPath expressions evaluated per ElementDefinition;
   *                          null/empty = keep everything
   */
  public byte[] generateQuestionnaire(String profileUrl, FhirFormat outputFormat,
      List<String> selectExpressions) throws FHIRException, IOException {
    StructureDefinition profile = context.fetchResource(StructureDefinition.class, profileUrl);
    if (profile == null) {
      throw new FHIRException("Profile not found: " + profileUrl);
    }
    if (!profile.hasSnapshot()) {
      new ProfileUtilities(context, null, null).setAutoFixSliceNames(true)
          .generateSnapshot(context.fetchResource(StructureDefinition.class, profile.getBaseDefinition()),
              profile, profile.getUrl(), null, profile.getName());
    }

    org.hl7.fhir.services.utilities.QuestionnaireBuilder builder =
        new org.hl7.fhir.services.utilities.QuestionnaireBuilder(context, profile.getUrl());
    builder.setProfile(profile);
    builder.build();
    org.hl7.fhir.model.core.Questionnaire questionnaire = builder.getQuestionnaire();

    if (selectExpressions != null && !selectExpressions.isEmpty()) {
      java.util.Set<String> selectedPaths = selectElementPaths(profile, selectExpressions);
      if (selectedPaths.isEmpty()) {
        throw new FHIRException("None of the select expressions matched any element in profile " + profileUrl);
      }
      pruneQuestionnaireItems(questionnaire.getItemList(), selectedPaths);
      if (questionnaire.getItemList().isEmpty()) {
        throw new FHIRException("Element selection pruned the entire Questionnaire for profile " + profileUrl);
      }
    }

    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    if (outputFormat == FhirFormat.XML) {
      new XmlParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).compose(baos, questionnaire);
    } else {
      new JsonParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).compose(baos, questionnaire);
    }
    return baos.toByteArray();
  }

  /**
   * Evaluate each FHIRPath expression against every {@code ElementDefinition} in the
   * profile's snapshot; collect the {@code path} of every element for which at least
   * one expression evaluates to a singleton {@code true}.
   */
  private java.util.Set<String> selectElementPaths(StructureDefinition profile, List<String> expressions) {
    FHIRPathEngine fpe = new FHIRPathEngine(context);
    List<ExpressionNode> compiled = new ArrayList<>();
    for (String e : expressions) {
      if (e != null && !e.trim().isEmpty()) {
        compiled.add(fpe.parse(e.trim()));
      }
    }
    java.util.Set<String> selected = new java.util.HashSet<>();
    for (ElementDefinition ed : profile.getSnapshot().getElementList()) {
      for (ExpressionNode node : compiled) {
        boolean matched;
        try {
          List<Base> outcome = fpe.evaluate(ed, node);
          matched = outcome.size() == 1 && outcome.get(0).isPrimitive()
              && "true".equals(outcome.get(0).primitiveValue());
        } catch (Exception ex) {
          matched = false; // an expression that doesn't apply to this element is just a non-match
        }
        if (matched) {
          selected.add(ed.getPath());
          break;
        }
      }
    }
    return selected;
  }

  /**
   * Recursively prune a Questionnaire item list to the selected element paths.
   * An item is kept when its element path (derived from its {@code linkId}) is
   * selected, is an ancestor of a selected path, or is a descendant of one — or
   * when it still has kept children. Returns true if the list is non-empty after pruning.
   */
  private static boolean pruneQuestionnaireItems(
      List<org.hl7.fhir.model.core.Questionnaire.QuestionnaireItemComponent> items,
      java.util.Set<String> selectedPaths) {
    items.removeIf(item -> {
      boolean keptChildren = pruneQuestionnaireItems(item.getItemList(), selectedPaths);
      String itemPath = elementPathOfLinkId(item.getLinkId());
      boolean relevant = relatesToSelection(itemPath, selectedPaths);
      return !relevant && !keptChildren;
    });
    return !items.isEmpty();
  }

  /**
   * Derive the element path a Questionnaire item corresponds to from its {@code linkId}.
   * The QuestionnaireBuilder sets linkIds to the element path, sometimes with a
   * {@code -grp} / {@code -display} / {@code -flyover} suffix or a {@code ._type}-style
   * tail; slice names ({@code :sliceName}) are stripped so sliced and unsliced map alike.
   */
  private static String elementPathOfLinkId(String linkId) {
    if (linkId == null) {
      return "";
    }
    String s = linkId;
    for (String suffix : new String[] {"-grp", "-display", "-flyover"}) {
      if (s.endsWith(suffix)) {
        s = s.substring(0, s.length() - suffix.length());
      }
    }
    int us = s.indexOf("._"); // type sub-items, e.g. Patient.deceased._boolean
    if (us >= 0) {
      s = s.substring(0, us);
    }
    StringBuilder b = new StringBuilder();
    for (String seg : Utilities.simpleSplit(s, ".")) {
      int colon = seg.indexOf(':');
      if (b.length() > 0) {
        b.append('.');
      }
      b.append(colon >= 0 ? seg.substring(0, colon) : seg);
    }
    return b.toString();
  }

  private static boolean relatesToSelection(String itemPath, java.util.Set<String> selectedPaths) {
    if (itemPath == null || itemPath.isEmpty()) {
      return false;
    }
    for (String sel : selectedPaths) {
      if (itemPath.equals(sel)                       // the item is itself selected
          || sel.startsWith(itemPath + ".")          // the item is an ancestor of a selection
          || itemPath.startsWith(sel + ".")) {       // the item is a descendant of a selection
        return true;
      }
    }
    return false;
  }

  public byte[] convertVersion(byte[] resource, FhirFormat format, String targetVer) throws Exception {
    Content cnt = new Content();
    cnt.setFocus(ByteProvider.forBytes(resource));
    cnt.setCntType(format);
    Element src = Manager.parseSingle(context, new ByteArrayInputStream(resource), format);
    boolean canDoNative = src.hasChild("url", false);
    if (canDoNative) {
      if (VersionUtilities.isR2Ver(version)) {
        return VersionConvertor.convertVersionNativeR2(context, targetVer, cnt, format);
      } else if (VersionUtilities.isR2BVer(version)) {
        return VersionConvertor.convertVersionNativeR2b(context, targetVer, cnt, format);
      } else if (VersionUtilities.isR3Ver(version)) {
        return VersionConvertor.convertVersionNativeR3(context, targetVer, cnt, format);
      } else if (VersionUtilities.isR4Ver(version)) {
        return VersionConvertor.convertVersionNativeR4(context, targetVer, cnt, format);
      } else if (VersionUtilities.isR4BVer(version)) {
        return VersionConvertor.convertVersionNativeR4b(context, targetVer, cnt, format);
      } else if (VersionUtilities.isR5Ver(version)) {
        return VersionConvertor.convertVersionNativeR5(context, targetVer, cnt, format);
      } else if (VersionUtilities.isR6Ver(version)) {
        return VersionConvertor.convertVersionNativeR6(context, targetVer, cnt, format);
      } else {
        throw new FHIRException("Source version not supported yet: " + version);
      }
    }
    throw new FHIRException("Version conversion via StructureMap not supported in HTTP mode. Resource must have a 'url' element for native conversion.");
  }

  public byte[] compileMap(String mapUri, FhirFormat outputFormat) throws FHIRException, IOException {
    StructureMap map = context.fetchResource(StructureMap.class, mapUri);
    if (map == null) throw new FHIRException("Unable to find map: " + mapUri + " (Known Maps = " + context.listMapUrls() + ")");
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    if (outputFormat == FhirFormat.XML) {
      new XmlParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).compose(baos, map);
    } else {
      new JsonParser(context.getModelContext()).setOutputStyle(OutputStyle.PRETTY).compose(baos, map);
    }
    return baos.toByteArray();
  }

  public StructureDefinition snapshot(String source, String version) throws FHIRException, IOException {
    Content cnt = igLoader.loadContent(source, "validate", false, true);
    Resource res = igLoader.loadResourceByVersion(version, cnt.getFocus().getBytes(), Utilities.getFileNameForName(source));

    if (!(res instanceof StructureDefinition))
      throw new FHIRException("Require a StructureDefinition for generating a snapshot");
    StructureDefinition sd = (StructureDefinition) res;
    StructureDefinition base = context.fetchResource(StructureDefinition.class, sd.getBaseDefinition());

    new ProfileUtilities(context, null, null).setAutoFixSliceNames(true).generateSnapshot(base, sd, sd.getUrl(), null, sd.getName());
    return sd;
  }

  public CanonicalResource loadCanonicalResource(String source, String version) throws FHIRException, IOException {
    Content cnt = igLoader.loadContent(source, "validate", false, true);
    Resource res = igLoader.loadResourceByVersion(version, cnt.getFocus().getBytes(), Utilities.getFileNameForName(source));

    if (!(res instanceof CanonicalResource))
      throw new FHIRException("Require a CanonicalResource");
    return (CanonicalResource) res;
  }

  public void seeResource(Resource r) throws FHIRException {
    context.cacheResource(r);
  }

  public void dropResource(String type, String id) {
    context.dropResource(type, id);
  }

  /**
   * A validator set up for this engine: its fetcher, policy advisor and locale. It carries no settings and no
   * session - those go with each call, in the ValidationFrame. See getValidatorSettings.
   *
   * It is not sealed, so the caller can finish setting it up (signature services, a profile usage tracker): seal it
   * (InstanceValidator.seal()) once that's done, and before it's used from more than one thread
   */
  public InstanceValidator getValidator(FhirFormat format) throws FHIRException, IOException {
    return setUpValidator(new InstanceValidator(context, null, null), format);
  }

  /**
   * A validator for the engine's own calls: as getValidator(format), and sealed, because the engine changes nothing
   * more on it - if the engine's context is sealed (see prepare()). A validator can't be sealed on a context that
   * isn't, and an engine whose context isn't sealed is not for use from more than one thread anyway
   */
  private InstanceValidator getSealedValidator(FhirFormat format) throws FHIRException, IOException {
    InstanceValidator validator = getValidator(format);
    if (context.isSealed()) {
      validator.seal();
    }
    return validator;
  }

  /**
   * A validator created the old way: it holds settings made from the parameters (as getValidatorSettings(parameters)
   * makes them) and a session of its own, and is used through the deprecated methods - from one thread, one call at
   * a time. Use getValidator(format), and pass the settings from getValidatorSettings(parameters) in the ValidatorSession of a ValidationFrame
   */
  @Deprecated(forRemoval = true)
  public InstanceValidator getValidator(FhirFormat format, InstanceValidatorParameters instanceValidatorParameters) throws FHIRException, IOException {
    return setUpValidator(new InstanceValidator(context, null, null, null, getValidatorSettings(instanceValidatorParameters)), format);
  }

  private InstanceValidator setUpValidator(InstanceValidator validator, FhirFormat format) throws FHIRException, IOException {
    context.getTxClientManager().setUsage("validation");
    applyLocale(); // the context is usually sealed by now, and this checks that the locale hasn't been changed since
    validator.setFetcher(this);
    if (format == FhirFormat.SHC) {
      igLoader.loadIg(getIgs(), getBinaries(), SHCParser.CURRENT_PACKAGE, true);
    }
    if (policyAdvisor != null) {
      validator.setPolicyAdvisor(policyAdvisor);
    }
    return validator;
  }

  /** the settings for one call to the validator, from this engine's default parameters. A new object each time */
  /**
   * the content of the certificate files in certSources, read the first time a call needs them. A file that is
   * changed while the engine is in use isn't read again
   */
  private final Map<String, byte[]> certificateFiles = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * a frame for one call: each call the engine makes has a session of its own, so nothing the validator remembers is
   * shared between them (see ValidatorSession)
   */
  private ValidationFrame newFrame(ValidatorSettings settings, List<ValidationMessage> messages) {
    return new ValidationFrame(new ValidatorSession(settings), messages);
  }

  /** the context for evaluating or checking a FHIRPath expression outside a validation (the engine's settings, no messages kept) */
  private ValidationContext fhirPathContext() throws IOException {
    return new ValidationContext(new ValidationFrame(new ValidatorSession(getValidatorSettings()), context, new ArrayList<>()));
  }

  public ValidatorSettings getValidatorSettings() throws IOException {
    return getValidatorSettings(defaultInstanceValidatorParameters);
  }

  /**
   * the settings for one call to the validator: what the parameters say, and what this engine was told
   * (certificates, language, AI service, terminology cache). A new object each time, so the caller can change it
   */
  public ValidatorSettings getValidatorSettings(InstanceValidatorParameters instanceValidatorParameters) throws IOException {
    ValidatorSettings settings = new ValidatorSettings();
    settings.initializeFromParameters(instanceValidatorParameters);

    settings.getCertificateFolders().addAll(FhirSettings.getCertificateSources());
    for (String s : certSources) {
      File f = ManagedFileAccess.file(s);
      if (f.isDirectory()) {
        settings.getCertificateFolders().add(s);
      } else {
        // each call gets a map of its own, but a file is read once (the validator only reads the map)
        byte[] cnt = certificateFiles.get(s);
        if (cnt == null) {
          cnt = FileUtilities.fileToBytes(f);
          certificateFiles.put(s, cnt);
        }
        settings.getCertificates().put(s, cnt);
      }
    }

    // the starting working language of what's validated - not a language of every terminology request
    settings.setValidationLanguage(language);
    // the parameters can say, for this validation; otherwise the engine's setting
    settings.setDisplayWarningMode(instanceValidatorParameters.getDisplayWarnings() != null ? instanceValidatorParameters.getDisplayWarnings() : isDisplayWarnings());
    settings.setRegistryAnswerCache(registryAnswerCache);
    settings.setAssumeValidRestReferences(instanceValidatorParameters.isAssumeValidRestReferences());
    settings.setNoExtensibleWarnings(noExtensibleBindingMessages);
    settings.setNoLocalFileContent(noLocalFileContent);
    settings.setAiService(aiService);
    settings.setCacheFolder(context.getTxCache().getFolder());
    settings.setLogProgress(logValidationProgress);
    // the proposal to leave patient comments out of what a signature signs is being tested at the signatures
    // connectathon. This will be revisited once the connectathon is over
    settings.setSignaturesIgnorePatientComments(true);
    return settings;
  }

  /**
   * Write any terminology answers this engine has picked up but not yet flushed.
   *
   * <p>The terminology cache coalesces writes over a long window, so entries earned during a
   * run sit in memory until something asks for them to be persisted. Call this when a unit of
   * work finishes - the end of a command, the end of a validation pass - so the next run
   * starts with them rather than asking the server again. It is cheap when there is nothing
   * pending, and safe to call as often as you like.
   */
  public void saveTerminologyCache() {
    if (context != null && context.getTxCache() != null) {
      context.getTxCache().save();
    }
  }

  /**
   * The end of setting the engine up: call it once everything that is to be validated against has been loaded. It seals
   * the context (see SimpleWorkerContext.seal()): the snapshots that are missing are generated, and every resource is
   * frozen, so the engine can be used from more than one thread. What's loaded after this has to arrive ready: a
   * profile gets its snapshot as it's added, so what it's based on has to be loaded first
   */
  public void prepare() {
    applyLocale(); // before it's sealed: the locale of a sealed context can't be changed
    context.seal();
  }

  /**
   * Gives the context the locale of this engine (from the language, if no locale was set). The context refuses a
   * different locale once it's sealed, so the locale of an engine has to be set before prepare() is called. If the
   * engine has neither, the context keeps the locale it has
   */
  private void applyLocale() {
    if (locale == null && language != null) {
      locale = Locale.forLanguageTag(language);
    }
    if (locale != null) {
      context.setLocale(locale);
    }
  }

  public void handleOutput(Resource r, String output, String version) throws FHIRException, IOException {
    if (output.startsWith("http://")) {
      ByteArrayOutputStream bs = new ByteArrayOutputStream();
      handleOutputToStream(r, output, bs, version);
      HTTPResult res = ManagedWebAccess.post(Arrays.asList("web"), output, bs.toByteArray(), "application/fhir+xml", "application/fhir+xml");
      res.checkThrowException();
    } else {
      FileOutputStream s = ManagedFileAccess.outStream(output);
      handleOutputToStream(r, output, s, version);
    }
  }

  private void handleOutputToStream(Resource r, String fn, OutputStream s, String version) throws FHIRException, IOException {
    if (fn.endsWith(".html") || fn.endsWith(".htm") && r instanceof DomainResource)
      new XhtmlComposer(XhtmlComposer.HTML, true).compose(s, ((DomainResource) r).getText().getDiv());
    else if (VersionUtilities.isR3Ver(version)) {
      org.hl7.fhir.dstu3.model.Resource res =  VersionConvertorFactory_30_N.convertResource(r);
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        new org.hl7.fhir.dstu3.formats.XmlParser().setOutputStyle(org.hl7.fhir.dstu3.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        new org.hl7.fhir.dstu3.formats.JsonParser().setOutputStyle(org.hl7.fhir.dstu3.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else
        throw new FHIRException("Unsupported format for " + fn);
    } else if (VersionUtilities.isR4Ver(version)) {
      org.hl7.fhir.r4.model.Resource res = VersionConvertorFactory_40_N.convertResource(r);
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        new org.hl7.fhir.r4.formats.XmlParser().setOutputStyle(org.hl7.fhir.r4.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        new org.hl7.fhir.r4.formats.JsonParser().setOutputStyle(org.hl7.fhir.r4.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else if (fn.endsWith(".txt") || fn.endsWith(".map")  || fn.endsWith(".fml"))
        FileUtilities.stringToStream(org.hl7.fhir.r4.utils.StructureMapUtilities.render((org.hl7.fhir.r4.model.StructureMap) res), s);
      else
        throw new FHIRException("Unsupported format for " + fn);
    } else if (VersionUtilities.isR4BVer(version)) {
      org.hl7.fhir.r4b.model.Resource res = org.hl7.fhir.convertors.factory.VersionConvertorFactory_43_N.convertResource(r);
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        new org.hl7.fhir.r4b.formats.XmlParser().setOutputStyle(org.hl7.fhir.r4b.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        new org.hl7.fhir.r4b.formats.JsonParser().setOutputStyle(org.hl7.fhir.r4b.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else
        throw new FHIRException("Unsupported format for " + fn);
    } else if (VersionUtilities.isR5Ver(version) && ((fn.endsWith(".xml") && !fn.endsWith("template.xml")) || (fn.endsWith(".json") && !fn.endsWith("template.json")))) {
      // the resource is in the R6 model: it's converted back to R5 (maps as text are left to the branch below)
      org.hl7.fhir.r5.model.Resource res = org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N.convertResource(r);
      if (fn.endsWith(".xml"))
        new org.hl7.fhir.r5.formats.XmlParser().setOutputStyle(org.hl7.fhir.r5.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else
        new org.hl7.fhir.r5.formats.JsonParser().setOutputStyle(org.hl7.fhir.r5.formats.IParser.OutputStyle.PRETTY).compose(s, res);
    } else if (VersionUtilities.isR2BVer(version)) {
      org.hl7.fhir.dstu2016may.model.Resource res = VersionConvertorFactory_14_N.convertResource(r);
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        new org.hl7.fhir.dstu2016may.formats.XmlParser().setOutputStyle(org.hl7.fhir.dstu2016may.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        new org.hl7.fhir.dstu2016may.formats.JsonParser().setOutputStyle(org.hl7.fhir.dstu2016may.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else
        throw new FHIRException("Unsupported format for " + fn);
    } else if (VersionUtilities.isR2Ver(version)) {
      org.hl7.fhir.dstu2.model.Resource res = VersionConvertorFactory_10_N.convertResource(r, new org.hl7.fhir.convertors.misc.IGR2ConvertorAdvisor5());
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        new org.hl7.fhir.dstu2.formats.XmlParser().setOutputStyle(org.hl7.fhir.dstu2.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        new org.hl7.fhir.dstu2.formats.JsonParser().setOutputStyle(org.hl7.fhir.dstu2.formats.IParser.OutputStyle.PRETTY).compose(s, res);
      else
        throw new FHIRException("Unsupported format for " + fn);
    } else if (VersionUtilities.isR5Plus(version)) {
      if (fn.endsWith(".xml") && !fn.endsWith("template.xml"))
        new XmlParser(context.getModelContext()).setOutputStyle(org.hl7.fhir.model.utilities.formats.OutputStyle.PRETTY).compose(s, r);
      else if (fn.endsWith(".json") && !fn.endsWith("template.json"))
        new JsonParser(context.getModelContext()).setOutputStyle(org.hl7.fhir.model.utilities.formats.OutputStyle.PRETTY).compose(s, r);
      else if (fn.endsWith(".txt") || fn.endsWith(".map")  || fn.endsWith(".fml"))
        FileUtilities.stringToStream(StructureMapTools.render((org.hl7.fhir.model.fml.StructureMap) r), s);
      else
        throw new FHIRException("Unsupported format for " + fn);
    } else
      throw new FHIRException("Encountered unsupported configured version " + version + " loading " + fn);

    s.close();
  }

  public byte[] transformVersion(String source, String targetVer, FhirFormat format, Boolean canDoNative) throws FHIRException, IOException, Exception {
    Content cnt = igLoader.loadContent(source, "validate", false, true);
    org.hl7.fhir.services.elementmodel.Element src = Manager.parseSingle(context, new ByteArrayInputStream(cnt.getFocus().getBytes()), cnt.getCntType());

    // if the src has a url, we try to use the java code 
    if ((canDoNative == null && src.hasChild("url", false)) || (canDoNative != null && canDoNative)) {
      try {
        if (VersionUtilities.isR2Ver(version)) {
          return VersionConvertor.convertVersionNativeR2(context, targetVer, cnt, format);
        } else if (VersionUtilities.isR2BVer(version)) {
          return VersionConvertor.convertVersionNativeR2b(context, targetVer, cnt, format);
        } else if (VersionUtilities.isR3Ver(version)) {
          return VersionConvertor.convertVersionNativeR3(context, targetVer, cnt, format);
        } else if (VersionUtilities.isR4Ver(version)) {
          return VersionConvertor.convertVersionNativeR4(context, targetVer, cnt, format);
        } else if (VersionUtilities.isR4BVer(version)) {
          return VersionConvertor.convertVersionNativeR4b(context, targetVer, cnt, format);
        } else if (VersionUtilities.isR5Ver(version)) {
            return VersionConvertor.convertVersionNativeR5(context, targetVer, cnt, format);
        }else {
          throw new FHIRException("Source version not supported yet: " + version);
        }
      } catch (Exception e) {
        log.error("Conversion failed using Java convertor: " + e.getMessage());
      }
    }
    // ok, we try converting using the structure maps
    log.info("Loading hl7.fhir.xver.r4");
    igLoader.loadIg(getIgs(), getBinaries(), "hl7.fhir.xver.r4", false);
    String type = src.fhirType();
    String url = getMapId(type, targetVer);
    List<Base> outputs = new ArrayList<Base>();
    StructureMapTools scu = ValidatingFHIRPathHostServices.attachTo(new StructureMapTools(context, new TransformSupportServices(outputs, mapLog, context)));
    StructureMap map = context.fetchResource(StructureMap.class, url);
    if (map == null)
      throw new Error("Unable to find map " + url + " (Known Maps = " + context.listMapUrls() + ")");
    org.hl7.fhir.services.elementmodel.Element resource = Manager.build(context, scu.getTargetType(map));
    scu.transform(null, src, map, resource);
    ByteArrayOutputStream bs = new ByteArrayOutputStream();
    Manager.compose(context, resource, bs, format, OutputStyle.PRETTY, null);
    return bs.toByteArray();
  }

  private String getMapId(String type, String targetVer) {
    if (VersionUtilities.isR2Ver(version)) {
      if (VersionUtilities.isR3Ver(targetVer)) {
        return "http://hl7.org/fhir/StructureMap/" + type + "2to3";
      }
    } else if (VersionUtilities.isR3Ver(version)) {
      if (VersionUtilities.isR2Ver(targetVer)) {
        return "http://hl7.org/fhir/StructureMap/" + type + "3to2";
      } else if (VersionUtilities.isR4Ver(targetVer)) {
        return "http://hl7.org/fhir/StructureMap/" + type + "3to4";
      }
    } else if (VersionUtilities.isR4Ver(version)) {
      if (VersionUtilities.isR3Ver(targetVer)) {
        return "http://hl7.org/fhir/StructureMap/" + type + "4to3";
      }
      else if (VersionUtilities.isR5Ver(targetVer)) {
        return "http://hl7.org/fhir/StructureMap/" + type + "4to5";
      }
    } else if (VersionUtilities.isR5Ver(version)) {
      if (VersionUtilities.isR4Ver(targetVer)) {
        return "http://hl7.org/fhir/StructureMap/" + type + "5to4";
      }
    }
    throw new FHIRException("Source/Target version not supported: " + version + " -> " + targetVer);
  }

  /**
   * @deprecated use {@link #setTerminologyServer(String, String, FhirPublication, String)} - true means
   * the default ecosystem if the server is the default one, and none otherwise (FhirSettings.getDefaultTxEcosystemFor()); false means none
   */
  @Deprecated
  public String setTerminologyServer(String src, String log, FhirPublication version, boolean useEcosystem) throws FHIRException, URISyntaxException, IOException {
    return connectToTSServer(src, log, version, useEcosystem ? FhirSettings.getDefaultTxEcosystemFor(src) : null);
  }

  public String setTerminologyServer(String src, String log, FhirPublication version, String ecosystem) throws FHIRException, URISyntaxException, IOException {
    return connectToTSServer(src, log, version, ecosystem);
  }

  public ValidationEngine setMapLog(String mapLog) throws FileNotFoundException {
    if (mapLog != null) {
      this.mapLog = new PrintWriter(mapLog);
    }
    return this;
  }

  public ValidationEngine setSnomedExtension(String sct) {
    Parameters p = getContext().getExpansionParameters();
    p.getParameterList().removeIf(pp -> "system-version".equals(pp.getName()) && pp.hasValueCanonicalType() && pp.getValueCanonicalType().primitiveValue().startsWith("http://snomed.info/sct|"));
    if (sct != null) {
      p.addParameter("system-version", new CanonicalType("http://snomed.info/sct|http://snomed.info/sct/" + sct));
    }
    getContext().setExpansionParameters(p);
    return this;
  }

  public FilesystemPackageCacheManager getPcm() throws IOException {
    if (pcm == null) {
      pcm = new FilesystemPackageCacheManager.Builder().build();
    }
    return pcm;
  }

  @Override
  public byte[] fetchRaw(IResourceValidator validator, String source) throws IOException {
    HTTPResult res = ManagedWebAccess.get(Arrays.asList("web"), source);
    res.checkThrowException();
    return res.getContent();
  }

  @Override
  public boolean packageExists(String id, String ver) throws IOException, FHIRException {
    return getPcm().packageExists(id, ver);
  }

  @Override
  public void loadPackage(String id, String ver) throws IOException, FHIRException {
    igLoader.loadIg(getIgs(), getBinaries(),id + (ver == null ? "" : "#" + ver), true);
  }

  /**
   * Converting a resource of the context to the element model (compose to JSON, parse) is expensive, and
   * invariants such as 'http://.../ConceptMap/x'.resolve() fetch the same resources for every instance that
   * is validated (the InstanceValidator fetches each resource it finds once per validation). So the last used conversions
   * are kept (see setFetchCacheMaxSize()), and each call gets a copy, which the validator can decorate
   * (parents, slices, messages).
   *
   * The kept element is never handed out, it is only copied, under its lock. An element tree can be read by
   * several threads at once (see Element and ValidatorSession), so this isn't needed for the validator's sake;
   * each call gets a tree of its own so that what one call does with it (the validation information on it, or
   * anything an application does to it) is nothing to do with the next. The copies share no mutable state with
   * the kept element: Element.copyValues copies the narrative too, and shares only the parser's source object
   * (nativeObject), which the validator doesn't change (the ViewDefinition check works on its own copy).
   *
   * This assumes that the content of a resource of the context doesn't change after fetchResource()
   * returned it. A resource that is replaced in the context is a new instance, and is converted again
   */
  @Override
  public Element fetch(IResourceValidator validator, IValidationFrame frame, Object appContext, String url) throws FHIRException, IOException {
    Resource resource = context.fetchResource(Resource.class, url);
    if (resource != null) {
      if (fetchCacheMaxSize <= 0) {
        return new ObjectConverter(context).convert(resource);
      }
      Element element;
      synchronized (fetchedElements) {
        FetchedElement fetched = fetchedElements.get(url);
        element = fetched != null && fetched.resource == resource ? fetched.element : null;
      }
      if (element == null) {
        element = new ObjectConverter(context).convert(resource);
        synchronized (fetchedElements) {
          FetchedElement fetched = fetchedElements.get(url);
          if (fetched != null && fetched.resource == resource) {
            element = fetched.element; // converted by another thread in the meantime
          } else {
            fetchedElements.put(url, new FetchedElement(resource, element));
          }
        }
      }
      Element copy;
      synchronized (element) {
        copy = element.copy(Base.COPY_ALL);
      }
      copy.numberChildren(); // copy() doesn't copy the indexes
      return copy;
    }
    if (fetcher != null) {
      return fetcher.fetch(validator, frame, appContext, url);
    }
    return null;
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final Element fetch(IResourceValidator validator, Object appContext, String url) throws FHIRException, IOException {
    // the form without the frame: for a caller that has none
    return fetch(validator, null, appContext, url);
  }

  /**
   * Set the most resources that fetch() keeps converted to the element model (the least recently
   * used are dropped first), 0 to keep none. The default is DEFAULT_FETCH_CACHE_MAX_SIZE
   */
  public void setFetchCacheMaxSize(int fetchCacheMaxSize) {
    synchronized (fetchedElements) {
      this.fetchCacheMaxSize = Math.max(0, fetchCacheMaxSize);
      Iterator<String> iterator = fetchedElements.keySet().iterator();
      while (fetchedElements.size() > this.fetchCacheMaxSize && iterator.hasNext()) {
        iterator.next();
        iterator.remove();
      }
    }
  }

  /** the URLs of the resources that fetch() keeps converted, least recently used first */
  public List<String> getFetchCacheUrls() {
    synchronized (fetchedElements) {
      return new ArrayList<>(fetchedElements.keySet());
    }
  }

  /** drop the resources that fetch() keeps converted to the element model */
  public void clearFetchCache() {
    synchronized (fetchedElements) {
      fetchedElements.clear();
    }
  }

  /**
   * Whether a reference URL points at an HL7 or FHIR Foundation host - {@code hl7.org},
   * {@code fhir.org}, or any subdomain of either. Decided on the parsed host, so a URL that
   * merely mentions one of those names in its path or query does not qualify. Relative
   * references, and anything that fails to parse, are not treated as HL7 hosts.
   */
  public static boolean isHl7OrFhirHost(String url) {
    if (url == null) {
      return false;
    }
    String host;
    try {
      host = new java.net.URI(url).getHost();
    } catch (java.net.URISyntaxException e) {
      return false;
    }
    if (host == null) {
      return false;
    }
    host = host.toLowerCase(java.util.Locale.ROOT);
    for (String domain : new String[] { "hl7.org", "fhir.org" }) {
      if (host.equals(domain) || host.endsWith("." + domain)) {
        return true;
      }
    }
    return false;
  }

  @Override
  public ReferenceValidationPolicy policyForReference(IResourceValidator validator, IValidationFrame frame, Object appContext, String path, String url, ReferenceDestinationType destinationType) {
    Resource resource = context.fetchResource(StructureDefinition.class, url);
    if (resource != null) {
      return ReferenceValidationPolicy.CHECK_VALID;
    }
    if (!isHl7OrFhirHost(url)) {
      return ReferenceValidationPolicy.IGNORE;
    } else if (policyAdvisor != null) {
      return policyAdvisor.policyForReference(validator, frame, appContext, path, url, destinationType);
    } else {
      return ReferenceValidationPolicy.CHECK_EXISTS_AND_TYPE;
    }
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final ReferenceValidationPolicy policyForReference(IResourceValidator validator, Object appContext, String path, String url, ReferenceDestinationType destinationType) {
    // the form without the frame: for a caller that has none
    return policyForReference(validator, null, appContext, path, url, destinationType);
  }

  @Override
  public ContainedReferenceValidationPolicy policyForContained(IResourceValidator validator, Object appContext,
                                                               StructureDefinition structure,
                                                               ElementDefinition element,
                                                               String containerType,
                                                               String containerId,
                                                               Element.SpecialElement containingResourceType,
                                                               String path,
                                                               String url) {
    return ContainedReferenceValidationPolicy.CHECK_VALID;
  }

  @Override
  public EnumSet<CodedContentValidationAction>  policyForCodedContent(IResourceValidator validator, Object appContext,
      String stackPath,
      ElementDefinition definition,
      StructureDefinition structure,
      BindingKind kind,
      AdditionalBindingPurpose purpose,
      ValueSet valueSet,
      List<String> systems) {
    return EnumSet.allOf(CodedContentValidationAction.class);
  }

  @Override
  public boolean resolveURL(IResourceValidator validator, IValidationFrame frame, Object appContext, String path, String url, VersionResolutionRules rules, String type, boolean canonical, List<CanonicalType> targets) throws FHIRException {
    // some of this logic might take a while, and it's not going to change once loaded
    if (resolvedUrls .containsKey(type+"|"+url)) {
      return resolvedUrls.get(type+"|"+url);
    }
    if (!url.startsWith("http://") && !url.startsWith("https://")) { // ignore these
      resolvedUrls.put(type+"|"+url, true);
      return true;
    }
    if (context.fetchResource(Resource.class, url) != null) {
      resolvedUrls.put(type+"|"+url, true);
      return true;
    }
    if (SIDUtilities.isKnownSID(url) ||
        Utilities.existsInList(url, "http://hl7.org/fhir/w5", "http://hl7.org/fhir/fivews", "http://hl7.org/fhir/workflow", "http://hl7.org/fhir/ConsentPolicy/opt-out", "http://hl7.org/fhir/ConsentPolicy/opt-in")) {
      resolvedUrls.put(type+"|"+url, true);
      return true;
    }
    if (Utilities.existsInList(url, "http://loinc.org", "http://unitsofmeasure.org", "http://snomed.info/sct")) {
      resolvedUrls.put(type+"|"+url, true);
      return true;
    }
    if (NamingSystemUtilities.hasNamingSystem(context, url)) {
      resolvedUrls.put(type+"|"+url, true);
      return true;
    }
    if (url.contains("example.org") || url.contains("acme.com")) {
      resolvedUrls.put(type+"|"+url, false);
      return false; // todo... how to access settings from here?
    }
    if (url.contains("*") && !url.contains("?")) {
      List<StructureMap> maps = StructureMapTools.listMaps(context, url);
      if (!maps.isEmpty()) {
        return true;
      }

    }
    if (fetcher != null) {
      try {
        boolean ok = fetcher.resolveURL(validator, frame, appContext, path, url, rules, type, canonical, targets);
        resolvedUrls.put(type+"|"+url, ok);
        return ok;
      } catch (Exception e) {
        e.printStackTrace();
        resolvedUrls.put(type+"|"+url, false);
        return false;
      }
    }
    resolvedUrls.put(type+"|"+url, false);
    return false;
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final boolean resolveURL(IResourceValidator validator, Object appContext, String path, String url, VersionResolutionRules rules, String type, boolean canonical, List<CanonicalType> targets) throws FHIRException {
    // the form without the frame: for a caller that has none
    return resolveURL(validator, null, appContext, path, url, rules, type, canonical, targets);
  }


  @Override
  public CanonicalResource fetchCanonicalResource(IResourceValidator validator, IValidationFrame frame, Object appContext, String url) throws URISyntaxException {
    Resource res = context.fetchResource(Resource.class, url);
    if (res != null) {
      if (res instanceof CanonicalResource) {
        return (CanonicalResource) res;
      } else {
        return null;
      }
    }
    return fetcher != null ? fetcher.fetchCanonicalResource(validator, frame, appContext, url) : null;
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final CanonicalResource fetchCanonicalResource(IResourceValidator validator, Object appContext, String url) throws URISyntaxException {
    // the form without the frame: for a caller that has none
    return fetchCanonicalResource(validator, null, appContext, url);
  }

  @Override
  public boolean fetchesCanonicalResource(IResourceValidator validator, IValidationFrame frame, String url) {
    return fetcher != null && fetcher.fetchesCanonicalResource(validator, frame, url);
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final boolean fetchesCanonicalResource(IResourceValidator validator, String url) {
    // the form without the frame: for a caller that has none
    return fetchesCanonicalResource(validator, null, url);
  }

  @Override
  public void packageLoaded(String pid, String version) {
    resolvedUrls.clear();
  }

  public Resource loadResource(byte[] content, String fn) throws FHIRException, IOException {
    return  igLoader.loadResourceByVersion(version, content, fn);

  }

  @Override
  public EnumSet<ResourceValidationAction> policyForResource(IResourceValidator validator, Object appContext,
      StructureDefinition type, String path) {
    return EnumSet.allOf(ResourceValidationAction.class);
  }

  @Override
  public EnumSet<ElementValidationAction> policyForElement(IResourceValidator validator, Object appContext,
      StructureDefinition structure, ElementDefinition element, String path) {
    return EnumSet.allOf(ElementValidationAction.class);
  }

  @Override
  public Set<ResourceVersionInformation> fetchCanonicalResourceVersions(IResourceValidator validator, IValidationFrame frame, Object appContext, String url) {
    Set<ResourceVersionInformation> res = new HashSet<>();
    for (Resource r : context.fetchResourceVersions(Resource.class, url)) {
      if (r instanceof CanonicalResource) {
        CanonicalResource cr = (CanonicalResource) r;
        res.add(new ResourceVersionInformation(cr.hasVersion() ? cr.getVersion() : "{{unversioned}}", cr.getSourcePackage()));
      }
    }
    if (fetcher != null) {
        res.addAll(fetcher.fetchCanonicalResourceVersions(validator, frame, appContext, url));
    }
    return res;
  }

  /**
   * Final: the validator calls the form with the frame, which is where this class does its work, so an override
   * of this form would never be called. Override the form with the frame
   */
  @Override
  public final Set<ResourceVersionInformation> fetchCanonicalResourceVersions(IResourceValidator validator, Object appContext, String url) {
    // the form without the frame: for a caller that has none
    return fetchCanonicalResourceVersions(validator, null, appContext, url);
  }

  @Override
  public List<StructureDefinition> getImpliedProfilesForResource(IResourceValidator validator, Object appContext,
                                                                 String stackPath, ElementDefinition definition, StructureDefinition structure, Element resource, boolean valid,
                                                                 IMessagingServices msgServices, List<ValidationMessage> messages) {
    return new BasePolicyAdvisorForFullValidation(ReferenceValidationPolicy.CHECK_VALID, null).getImpliedProfilesForResource(validator, appContext, stackPath,
          definition, structure, resource, valid, msgServices, messages);
  }

  @Override
  public String relativeDatePlaceHolder() {
    return policyAdvisor.relativeDatePlaceHolder();
  }

  @Override
  public boolean isSuppressMessageId(String path, String messageId, Object... theMessageArguments) {
    return policyAdvisor.isSuppressMessageId(path, messageId, theMessageArguments);
  }

  @Override
  public ReferenceValidationPolicy getReferencePolicy() {
    return ReferenceValidationPolicy.IGNORE;
  }

  @Override
  public Set<String> getCheckReferencesTo() {
    return policyAdvisor.getCheckReferencesTo();
  }

  /**
   * Loads expansion parameters from a file on the local filesystem.
   *
   * @param expansionParameters the path to a Parameters resource, in either xml or json
   */
  public void loadExpansionParameters(String expansionParameters) {
    log.info("Load Expansion Parameters: "+expansionParameters);
    final byte[] content;
    try {
      content = FileUtilities.fileToBytes(expansionParameters);
    } catch (IOException e) {
      log.error("Unable to read expansion parameters '"+expansionParameters+"': "+e.getMessage());
      throw new FHIRException("Unable to read expansion parameters '"+expansionParameters+"': "+e.getMessage(), e);
    }
    loadExpansionParameters(content, expansionParameters, null);
  }

  /**
   * Loads expansion parameters from content held in memory, for callers that have no access to the validator's
   * filesystem - see org.hl7.fhir.validation.service.ValidationService#validateSources.
   *
   * @param content the serialized Parameters resource
   * @param name the name of the source, used only for logging and error messages
   * @param fileType the format of the content, as a {@link FhirFormat} extension. When null, the format is inferred.
   */
  public void loadExpansionParameters(byte[] content, String name, String fileType) {
    context.setExpansionParameters(parseExpansionParameters(context.getModelContext(), content, name, fileType));
  }

  /**
   * Parses a Parameters resource from serialized content. When fileType identifies the format, only that parser is
   * used. Otherwise, xml parsing is attempted first, then json, and the first successful parse is used.
   */
  public static Parameters parseExpansionParameters(IModelContext context, byte[] content, String name, String fileType) {
    final FhirFormat format = fileType == null ? null : FhirFormat.getFhirFormat(fileType);

    if (format == FhirFormat.XML || format == FhirFormat.JSON) {
      try {
        return (Parameters) newParser(context, format).parse(new ByteArrayInputStream(content));
      } catch (Exception e) {
        throw expansionParametersError(name, "as "+format.getExtension()+": "+e.getMessage(), e);
      }
    }

    final String xmlError;
    try {
      return (Parameters) new XmlParser(context).parse(new ByteArrayInputStream(content));
    } catch (Exception e) {
      xmlError = e.getMessage();
    }
    try {
      return (Parameters) new JsonParser(context).parse(new ByteArrayInputStream(content));
    } catch (Exception e) {
      throw expansionParametersError(name, "as either xml ("+xmlError+") or json ("+e.getMessage()+")", e);
    }
  }

  private static IParser newParser(IModelContext context, FhirFormat format) {
    return format == FhirFormat.XML ? new XmlParser(context) : new JsonParser(context);
  }

  private static FHIRException expansionParametersError(String name, String detail, Exception cause) {
    final String message = "Unable to load expansion parameters '"+name+"' "+detail;
    log.error(message);
    return new FHIRException(message, cause);
  }

  @Override
  public SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, Object appContext, SpecialValidationRule rule, String stackPath, Element resource, Element element) {
    return SpecialValidationAction.CHECK_RULE;
  }

  /*
  * What follows below are the set of methods that used to refer to fields in ValidationEngine that have now been moved
  * to defaultInstanceValidatorParameters. Usages of these methods is strongly discouraged as they will later be removed.
  * */

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isAllowExampleUrls() {
    return defaultInstanceValidatorParameters.isAllowExampleUrls();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setAllowExampleUrls(boolean allowExampleUrls) {
    defaultInstanceValidatorParameters.setAllowExampleUrls(allowExampleUrls);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isAllowDoubleQuotesInFHIRPath() {
    return defaultInstanceValidatorParameters.isAllowDoubleQuotesInFHIRPath();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setAllowDoubleQuotesInFHIRPath(boolean allowDoubleQuotesInFHIRPath) {
    defaultInstanceValidatorParameters.setAllowDoubleQuotesInFHIRPath(allowDoubleQuotesInFHIRPath);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isShowMessagesFromReferences() {
    return defaultInstanceValidatorParameters.isShowMessagesFromReferences();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setShowMessagesFromReferences(boolean showMessagesFromReferences) {
    defaultInstanceValidatorParameters.setShowMessagesFromReferences(showMessagesFromReferences);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isHintAboutNonMustSupport() {
    return defaultInstanceValidatorParameters.isHintAboutNonMustSupport();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setHintAboutNonMustSupport(boolean hintAboutNonMustSupport) {
    defaultInstanceValidatorParameters.setHintAboutNonMustSupport(hintAboutNonMustSupport);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isAssumeValidRestReferences() {
    return defaultInstanceValidatorParameters.isAssumeValidRestReferences();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setAssumeValidRestReferences(boolean assumeValidRestReferences) {
    defaultInstanceValidatorParameters.setAssumeValidRestReferences(assumeValidRestReferences);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public BestPracticeWarningLevel getBestPracticeLevel() {
    return defaultInstanceValidatorParameters.getBestPracticeLevel();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setBestPracticeLevel(BestPracticeWarningLevel bestPracticeLevel) {
    defaultInstanceValidatorParameters.setBestPracticeLevel(bestPracticeLevel);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public List<BundleValidationRule> getBundleValidationRules() {
    return defaultInstanceValidatorParameters.getBundleValidationRules();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setBundleValidationRules(List<BundleValidationRule> bundleValidationRules) {
    defaultInstanceValidatorParameters.setBundleValidationRules(bundleValidationRules);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isCrumbTrails() {
    return defaultInstanceValidatorParameters.isCrumbTrails();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setCrumbTrails(boolean crumbTrails) {
    defaultInstanceValidatorParameters.setCrumbTrails(crumbTrails);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isDoImplicitFHIRPathStringConversion() {
    return defaultInstanceValidatorParameters.isDoImplicitFHIRPathStringConversion();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setDoImplicitFHIRPathStringConversion(boolean doImplicitFHIRPathStringConversion) {
    defaultInstanceValidatorParameters.setDoImplicitFHIRPathStringConversion(doImplicitFHIRPathStringConversion);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isForPublication() {
    return defaultInstanceValidatorParameters.isForPublication();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setForPublication(boolean forPublication) {
    defaultInstanceValidatorParameters.setForPublication(forPublication);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public HtmlInMarkdownCheck getHtmlInMarkdownCheck() {
    return defaultInstanceValidatorParameters.getHtmlInMarkdownCheck();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setHtmlInMarkdownCheck(HtmlInMarkdownCheck htmlInMarkdownCheck) {
    defaultInstanceValidatorParameters.setHtmlInMarkdownCheck(htmlInMarkdownCheck);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public Coding getJurisdiction() {
    return CodeSystemUtilities.readCoding(defaultInstanceValidatorParameters.getJurisdiction());
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setJurisdiction(Coding jurisdiction) {
    // This may not be entirely correct, but this also a completely unused method.
    defaultInstanceValidatorParameters.setJurisdiction(jurisdiction.getCode());
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationLevel getLevel() {
    return defaultInstanceValidatorParameters.getLevel();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setLevel(ValidationLevel level) {
    defaultInstanceValidatorParameters.setLevel(level);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isNoExperimentalContent() {
    return defaultInstanceValidatorParameters.isNoExperimentalContent();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setNoExperimentalContent(boolean noExperimentalContent) {
    defaultInstanceValidatorParameters.setNoExperimentalContent(noExperimentalContent);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isNoInvariantChecks() {
    return defaultInstanceValidatorParameters.isNoInvariants();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setNoInvariantChecks(boolean noInvariantChecks) {
    defaultInstanceValidatorParameters.setNoInvariants(noInvariantChecks);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isNoUnicodeBiDiControlChars() {
    return defaultInstanceValidatorParameters.isNoUnicodeBiDiControlChars();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setNoUnicodeBiDiControlChars(boolean noUnicodeBiDiControlChars) {
    defaultInstanceValidatorParameters.setNoUnicodeBiDiControlChars(noUnicodeBiDiControlChars);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public QuestionnaireMode getQuestionnaireMode() {
    return defaultInstanceValidatorParameters.getQuestionnaireMode();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setQuestionnaireMode(QuestionnaireMode questionnaireMode) {
    defaultInstanceValidatorParameters.setQuestionnaireMode(questionnaireMode);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isSecurityChecks() {
    return defaultInstanceValidatorParameters.isSecurityChecks();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setSecurityChecks(boolean securityChecks) {
    defaultInstanceValidatorParameters.setSecurityChecks(securityChecks);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isShowMessageIds() {
    return defaultInstanceValidatorParameters.isShowMessageIds();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setShowMessageIds(boolean showMessageIds) {
    defaultInstanceValidatorParameters.setShowMessageIds(showMessageIds);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isUnknownCodeSystemsCauseErrors() {
    return defaultInstanceValidatorParameters.isUnknownCodeSystemsCauseErrors();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setUnknownCodeSystemsCauseErrors(boolean unknownCodeSystemsCauseErrors) {
    defaultInstanceValidatorParameters.setUnknownCodeSystemsCauseErrors(unknownCodeSystemsCauseErrors);
    return this;
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public boolean isWantInvariantInMessage() {
    return defaultInstanceValidatorParameters.isWantInvariantsInMessages();
  }

  /**
   * @deprecated This field is now managed by InstanceValidatorParameters. An instance of that parameters object should
   * be used for all getting and setting purposes, and that instance should be passed to ValidationEngine instead of
   * using this method.
   * @since 2025-10-24
   */
  @Deprecated(since = "2025-10-24")
  public ValidationEngine setWantInvariantInMessage(boolean wantInvariantInMessage) {
    defaultInstanceValidatorParameters.setWantInvariantsInMessages(wantInvariantInMessage);
    return this;
  }
}
