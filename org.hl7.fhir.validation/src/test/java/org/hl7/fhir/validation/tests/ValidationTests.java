package org.hl7.fhir.validation.tests;


import com.google.common.base.Charsets;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.NotImplementedException;
import org.hl7.fhir.convertors.factory.*;
import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.utilities.CodeSystemUtilities;
import org.hl7.fhir.model.utilities.JurisdictionUtilities;
import org.hl7.fhir.model.utilities.OperationOutcomeUtilities;
import org.hl7.fhir.model.utilities.SnomedUtilities;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.conformance.profile.ProfileUtilities;
import org.hl7.fhir.services.conformance.profile.SnapshotGenerator;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.elementmodel.ObjectConverter;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses.FunctionDetails;
import org.hl7.fhir.services.fhirpath.IHostApplicationServices;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.services.validation.constants.BestPracticeWarningLevel;
import org.hl7.fhir.services.validation.constants.BindingKind;
import org.hl7.fhir.services.validation.constants.ContainedReferenceValidationPolicy;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.services.validation.*;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.services.xver.XVerExtensionManagerFactory;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.fhirpath.FHIRPathConstantEvaluationMode;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.HTTPResult;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.json.JsonException;
import org.hl7.fhir.utilities.json.JsonTrackingParser;
import org.hl7.fhir.utilities.json.JsonUtilities;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.hl7.fhir.utilities.settings.FhirSettingsPOJO;
import org.hl7.fhir.utilities.settings.ServerDetailsPOJO;
import org.hl7.fhir.utilities.tests.CacheVerificationLogger;
import org.hl7.fhir.utilities.validation.IDigitalSignatureServices;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.IgLoader;
import org.hl7.fhir.validation.IgLoader.IDirectPackageProvider;
import org.hl7.fhir.validation.ValidationEngine;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.ValidatorSession;
import org.hl7.fhir.validation.ValidatorSettings;
import org.hl7.fhir.validation.ValidatorUtils;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.instance.InstanceValidator.MatchetypeStatus;
import org.hl7.fhir.validation.instance.MatchetypeValidator;
import org.hl7.fhir.validation.instance.ValidatorMaxMessages;
import org.hl7.fhir.validation.instance.advisor.BasePolicyAdvisorForFullValidation;
import org.hl7.fhir.validation.instance.advisor.JsonDrivenPolicyAdvisor;
import org.hl7.fhir.validation.instance.advisor.TextDrivenPolicyAdvisor;
import org.hl7.fhir.validation.instance.scoring.RuleScore;
import org.hl7.fhir.validation.instance.scoring.ScoreOutcome;
import org.hl7.fhir.validation.instance.scoring.ScoringEngine;
import org.hl7.fhir.validation.instance.scoring.ScoringReporter;
import org.hl7.fhir.validation.instance.utils.CanonicalResourceClient;
import org.hl7.fhir.validation.service.StandAloneValidatorFetcher;
import org.hl7.fhir.validation.service.model.HtmlInMarkdownCheck;
import org.hl7.fhir.validation.tests.utilities.TestFilter;
import org.hl7.fhir.validation.tests.utilities.TestUtilities;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.jupiter.api.Assertions;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;

import java.io.*;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Map.Entry;
import java.util.*;

@RunWith(Parameterized.class)
public class ValidationTests implements IHostApplicationServices, IValidatorResourceFetcher, IValidationPolicyAdvisor, IDigitalSignatureServices, IDirectPackageProvider {

  public static final boolean PRINT_OUTPUT_TO_CONSOLE = true;
  private static final boolean CLONE = true;
  private static final boolean BUILD_NEW = false;
  private static final boolean REVISING_TEST_CASES = false;

  @Parameters(name = "{0} (#{index})")
  public static Iterable<Object[]> data() throws IOException {
    return loadManifest("manifest.json");
  }

  /**
   * The test cases in a manifest in the validator folder of the test cases. There is more than one manifest (see
   * AdvisorValidationTests): they all have the same format, and this class runs the tests in any of them
   */
  protected static Iterable<Object[]> loadManifest(String manifestName) throws IOException {
    String contents = TestingUtilities.loadTestResource("validator", manifestName);

    Map<String, JsonObject> examples = new HashMap<String, JsonObject>();
    Map<String, String> suites = new HashMap<String, String>();
    Map<String, String> versions = new HashMap<String, String>();
    JsonObject manifest = (JsonObject) new com.google.gson.JsonParser().parse(contents);
    // more than one test class loads a manifest (and may do so before the tests of any of them run), so nothing
    // that is particular to one manifest is kept in a single static
    MANIFESTS.put(manifestName, manifest);
    String tho = manifest.getAsJsonObject("versions").get("terminology").getAsString();
    String ext = manifest.getAsJsonObject("versions").get("extensions").getAsString();
    if ((thoVersion != null && !thoVersion.equals(tho)) || (extensionsVersion != null && !extensionsVersion.equals(ext))) {
      // the validation engines are shared by the test classes, and are loaded with these versions
      throw new FHIRException("The validator manifest " + manifestName + " has different versions of terminology and extensions to the other validator manifests");
    }
    thoVersion = tho;
    extensionsVersion = ext;
    for (JsonElement se : manifest.getAsJsonArray("suites")) {
      JsonObject suite = (JsonObject) se;
      String suiteName = JsonUtilities.str(suite, "name");
      if (Utilities.noString(suiteName)) {
        throw new FHIRException("A suite in the validator manifest has no name");
      }
      if (!suite.has("suites")) {
        throw new FHIRException("Suite '" + suiteName + "' in the validator manifest has no version sub-suites");
      }
      for (JsonElement vse : suite.getAsJsonArray("suites")) {
        JsonObject versionSuite = (JsonObject) vse;
        String version = JsonUtilities.str(versionSuite, "version");
        if (Utilities.noString(version)) {
          throw new FHIRException("A sub-suite of suite '" + suiteName + "' in the validator manifest has no version");
        }
        if (!versionSuite.has("tests")) {
          throw new FHIRException("Sub-suite " + version + " of suite '" + suiteName + "' in the validator manifest has no tests");
        }
        for (JsonElement e : versionSuite.getAsJsonArray("tests")) {
          JsonObject o = (JsonObject) e;
          String name = JsonUtilities.str(o, "name");
          String id = VersionUtilities.getNameForVersion(version) + "." + name;
          if (examples.containsKey(id)) {
            throw new FHIRException("Duplicate test case name in the validator manifest: " + id);
          }
          examples.put(id, o);
          MANIFEST_OF_TEST.put(o, manifestName);
          suites.put(id, suiteName);
          versions.put(id, version);
        }
      }
    }

    List<String> names = new ArrayList<String>(examples.size());
    names.addAll(examples.keySet());
    Collections.sort(names);

    TestFilter testFilter = new TestFilter("includedValidationTags", "excludedValidationTags");

    List<Object[]> objects = new ArrayList<Object[]>(examples.size());

    for (String id : names) {
      JsonObject example = examples.get(id);
      JsonArray jsonTags = example.getAsJsonArray("tags");
      List<String> tags = new ArrayList<>(jsonTags == null ? List.of() : jsonTags.asList().stream().map(JsonElement::getAsString).toList());
      if (example.has(MULTI_MODE) && example.get(MULTI_MODE).getAsBoolean()) {
        tags.add(MULTI_MODE); // so that -DincludedValidationTags=multi-mode runs just these
      }
      if (testFilter.shouldRunBasedOnTags(tags)) {
          objects.add(new Object[]{id, examples.get(id), suites.get(id), versions.get(id)});
        }
      }
    return objects;
  }

  /** the manifests that have been loaded, by name, and the name of the manifest that each test case came from */
  private static final Map<String, JsonObject> MANIFESTS = new LinkedHashMap<>();
  private static final Map<JsonObject, String> MANIFEST_OF_TEST = new IdentityHashMap<>();
  private JsonObject content;
  private String suite;
  private String suiteVersion;
  private String version;
  private String name;
  private Map<String, String> packageMap = new HashMap<String, String>();
  private boolean fetchesCanonicals;


  private static ValidationEngine currentEngine;
  private ValidationEngine vCurr;
  /** the settings and the session of the test that is running: every validation the test does shares them, conformsTo() checks included */
  private ValidatorSettings settings;
  private ValidatorSession session;
  private String outputFolder;
  private static String thoVersion;
  private static String extensionsVersion;
  private static String currentVersion;
  private static IgLoader igLoader;

  // -- multi-mode tests ---------------------------------------------------------------------------
  // A test case marked "multi-mode" in the manifest is validated five ways, and must get the same
  // messages each time:
  //   base              - a new validator, a new session, a new frame (as for every test)
  //   old-api           - a new validator used through the old API (it holds the settings and the session)
  //   reused            - a validator that all the multi-mode tests share, with a new session and frame
  //   reused-old-api    - a validator that all the multi-mode tests share, used through the old API
  //   reused-session    - the shared validator again, with a session that all the multi-mode tests share
  // The shared validators and the shared session are for one FHIR version (one engine). They work
  // against one copy of that engine's context, which all the multi-mode tests share, not the copy each
  // test gets - so a multi-mode test can't be one that loads anything into its context (see
  // checkCanBeMultiMode). It is a copy, and not the engine's own context, because validating changes a
  // context (it learns which code systems the terminology server supports, for one), and every test's
  // context is copied from the engine's: what the multi-mode tests did would leak into all the others
  private static final String MULTI_MODE = "multi-mode";
  private static ValidationEngine reusedEngine;
  private static InstanceValidator reusedValidator;
  private static InstanceValidator reusedOldValidator;
  private static ValidatorSettings reusedOldSettings;
  private static ValidatorSession reusedSession;
  /** the settings of the shared session: the settings of each test are copied into them, as for reusedOldSettings */
  private static ValidatorSettings reusedSessionSettings;

  private static void dropReusedValidators() {
    reusedEngine = null;
    reusedValidator = null;
    reusedOldValidator = null;
    reusedOldSettings = null;
    if (reusedSession != null) {
      reusedSession.close();
    }
    reusedSession = null;
    reusedSessionSettings = null;
  }

  public ValidationTests(String name, JsonObject content, String suite, String suiteVersion) throws IOException {
    this.name = name;
    this.content = content;
    this.suite = suite;
    this.suiteVersion = suiteVersion;
    this.outputFolder = Utilities.path("[tmp]", "validator", "validation-output");
    FileUtilities.createDirectory(outputFolder);
  }

  @BeforeClass
  public static void beforeClass() {
    ManagedWebAccess.loadFromFHIRSettings(
      FhirSettingsPOJO.builder()
        .servers(
          List.of(
            ServerDetailsPOJO.builder()
              .url("http://local.fhir.org:960")
              .authenticationType("none")
              .type("web")
              .allowHttp(true)
              .allowPrivateNetwork(true)
              .headers(Collections.emptyMap())
              .build()
          )).build()
    );
    // Exercise the server-side terminology caching protocol across the validation
    // suite. Against a server that doesn't advertise $cache-control this degrades
    // to inlining (no-op); against one that does, the whole suite runs through the
    // cache, which is a good real-world test of the protocol.
    TerminologyClientContext.setCanUseCacheId(true);
  }

  /**
   * The terminology cache only writes to disk once per SAVE_DELAY_MS window, so whatever an
   * engine learned since its last write is still in memory. Once the engine is dropped, nothing
   * will ever write that out, and the next run asks the server again (and adds it to the cache
   * files again) - so flush before letting an engine go.
   */
  private static void saveTerminologyCache() {
    if (currentEngine != null) {
      currentEngine.saveTerminologyCache();
    }
  }

  @AfterClass
  public static void cleanup() throws IOException {
    // the last test's setting would otherwise leak into the test classes that run after this one
    XVerExtensionManagerFactory.setNewLoader(false);
    // one file per manifest. (All the manifests that are loaded are written, as this runs for each test class)
    for (Entry<String, JsonObject> m : MANIFESTS.entrySet()) {
      String content = new GsonBuilder().setPrettyPrinting().create().toJson(m.getValue());
      FileUtilities.stringToFile(content, Utilities.path("[tmp]", "validator-produced-" + m.getKey()));
    }

    saveTerminologyCache();

    dropReusedValidators();
    currentEngine = null;
    currentVersion = null; // the engine for it has gone: the next test class that runs in this JVM builds its own
    igLoader = null;
    TerminologyClientContext.setCanUseCacheId(false); // don't leak the static into other suites
    ManagedWebAccess.loadFromFHIRSettings();
    System.gc();
  }

  @SuppressWarnings("deprecation")
  @Test
  public void test() throws Exception {
    TestingUtilities.injectCorePackageLoader();

    CacheVerificationLogger logger = new CacheVerificationLogger();
//    SHLParser.setTestMode(true);
    long setup = System.nanoTime();

    logOutput("---- " + name + " (suite " + suite + "/" + suiteVersion + ") ---------------------------------------------------------------- (" + System.getProperty("java.vm.name") + ")");
    logOutput("** Core: ");
    String txLog = null;
    if (content.has("txLog")) {
      txLog = content.get("txLog").getAsString();
    } else {
      txLog = "/Users/grahamegrieve/temp/tx.log";
    }
    List<ValidationMessage> messages = new ArrayList<ValidationMessage>();
    version = VersionUtilities.getMajMin(suiteVersion);
    if (!version.equals(currentVersion)) {
      saveTerminologyCache();
      dropReusedValidators(); // they belong to the engine that is going
      currentEngine = buildVersionEngine(version, txLog);
      // The engine that every test of this version starts from is sealed: everything in it is frozen, as it would be in
      // a server. Each test gets a copy of its context, which isn't sealed (see SimpleWorkerContext.seal()), loads what
      // the test needs into it, and seals that before it validates: see sealBeforeValidating()
      currentEngine.prepare();
      currentVersion = version;
    }
    vCurr = CLONE ? new ValidationEngine(currentEngine) : currentEngine;
    if (!vCurr.getContext().isNoTerminologyServer()) {
      vCurr.getContext().getTxClientManager().getMasterClient().setLogger(logger);
    }
    igLoader = new IgLoader(vCurr.getPcm(), vCurr.getContext(), vCurr.getVersion(), true);
    igLoader.setDirectProvider(this);

    if (content.has("use-test") && !content.get("use-test").getAsBoolean()) {
      return;
    }
    byte[] testCaseContent = TestingUtilities.loadTestResource("validator", JsonUtilities.str(content, "file")).getBytes(StandardCharsets.UTF_8);
    // load and process content    
    FhirFormat fmt = determineFormat(content, testCaseContent);
    if (fmt == null) {
      throw new FHIRException("Unknown format in source " + JsonUtilities.str(content, "file"));
    }

    InstanceValidator val = vCurr.getValidator(fmt);
    settings = vCurr.getValidatorSettings();
    session = new ValidatorSession(settings); // one for the test, as the validator once had
    settings.setWantCheckSnapshotUnchanged(true);
    settings.setBpWarnings(BestPracticeWarningLevel.Ignore);
    settings.setDebug(false);
    if (!VersionUtilities.isR5Plus(val.getContext().getFHIRVersion())) {
      settings.setUseValueSetDisplays(true);
    }
    if (content.has("language")) {
      // a test's language is both: the languages of its terminology requests, and the language it's validated in
      settings.setLanguages(content.get("language").getAsString());
      settings.setValidationLanguage(settings.getLanguages().getChosen());
    } else {
      settings.setLanguages(null);
      settings.setValidationLanguage(null);
    }
    if (content.has("certificate")) {
      settings.getCertificates().put(content.get("certificate").getAsString(), TestingUtilities.loadTestResourceBytes("validator", content.get("certificate").getAsString()));
    }

    if (content.has("sct")) {
      vCurr.setSnomedExtension(SnomedUtilities.getCodeFromAlias(content.get("sct").getAsString()));
    } else {
      vCurr.setSnomedExtension(null);
    }
    // the fetcher and the policy advisor of this test: the validators of the other modes get the same ones
    IValidatorResourceFetcher testFetcher;
    if (content.has("fetcher") && "standalone".equals(JsonUtilities.str(content, "fetcher"))) {
      testFetcher = vCurr;
      vCurr.setFetcher(new StandAloneValidatorFetcher(vCurr.getPcm(), vCurr.getContext(), vCurr));
    } else {
      testFetcher = this;
    }
    val.setFetcher(testFetcher);

    IValidationPolicyAdvisor testAdvisor;
    if (!content.has("advisor")) {
      testAdvisor = this;
    } else {
      String fn = content.get("advisor").getAsString();
      String cnt = TestingUtilities.loadTestResource("validator", fn);
      if (fn.endsWith(".json")) {
        testAdvisor = new JsonDrivenPolicyAdvisor(this, fn, cnt);
      } else {
        testAdvisor = new TextDrivenPolicyAdvisor(this, fn, cnt);
      }
    }
    val.setPolicyAdvisor(testAdvisor);

    this.fetchesCanonicals = content.has("fetch-canonicals") && content.get("fetch-canonicals").getAsBoolean();

    if (content.has("wrong-displays"))
      settings.setDisplayWarningMode("warning".equals(content.get("wrong-displays").getAsString()));
    if (content.has("allowed-extension-domain"))
      settings.getExtensionDomains().add(content.get("allowed-extension-domain").getAsString());
    if (content.has("allowed-extension-domains"))
      for (JsonElement a : content.getAsJsonArray("allowed-extension-domains"))
        settings.getExtensionDomains().add(a.getAsString());
    if (content.has("usage")) {
      // use contexts that the caller says apply - what -usage supplies on the command line. These
      // decide whether an additional binding scoped to a use context is in force
      JsonElement usage = content.get("usage");
      if (usage.isJsonArray()) {
        for (JsonElement e : usage.getAsJsonArray()) {
          settings.getUsageContexts().add(parseUsageContext(e));
        }
      } else {
        settings.getUsageContexts().add(parseUsageContext(usage));
      }
    }
    if (content.has("jurisdiction")) {
      // the jurisdiction to validate in - what -jurisdiction supplies on the command line. Either a
      // country code / uv, or system#code. It is itself a use context for additional bindings
      String j = content.get("jurisdiction").getAsString();
      settings.setJurisdiction(j.contains("#") ? CodeSystemUtilities.readCoding(j) : JurisdictionUtilities.getJurisdictionCodingFromLocale(j));
    }
    if (content.has("launch-context")) {
      // launch contexts the caller supplies - what -launch-context provides on the command line.
      // The settings carry the reference as given, so extract the test resource to a real file and
      // name that, which leaves the validator doing the same loading it would do for a real run.
      // A reference with no matching test resource is passed through untouched, which is how the
      // cases that check what happens to an unresolvable reference are written
      for (Map.Entry<String, JsonElement> e : content.getAsJsonObject("launch-context").entrySet()) {
        settings.getLaunchContexts().put(e.getKey(), resolveLaunchContext(e.getValue().getAsString()));
      }
    }
    settings.setForPublication(content.has("for-publication") && "true".equals(content.get("for-publication").getAsString()));
    if (content.has("status-warnings-once-per-session")) {
      settings.setStatusWarningsOncePerSession(content.get("status-warnings-once-per-session").getAsBoolean());
    }
    if (content.has("suppress-draft-warnings-for-package")) {
      // the IG publisher's suppress-draft-warnings-for-package parameter: package ids (optionally #version) whose draft
      // resources aren't reported as draft
      for (JsonElement e : content.getAsJsonArray("suppress-draft-warnings-for-package")) {
        settings.getSuppressedDraftPackages().add(e.getAsString());
      }
    }
    if (content.has("default-version")) {
      settings.setVersionFlexible(content.get("default-version").getAsBoolean());
    } else {
      settings.setVersionFlexible(false);
    }
    if (content.has("no-tx")) {
      boolean notx = "true".equals(content.get("no-tx").getAsString());
      ((SimpleWorkerContext) val.getContext()).setCanRunWithoutTerminology(notx);
      ((SimpleWorkerContext) val.getContext()).setNoTerminologyServer(notx);
      ((SimpleWorkerContext) val.getContext()).setCachingAllowed(!notx);

    }
    packageMap.clear();
    if (content.has("package-map")) {
      for (Entry<String, JsonElement> e : content.getAsJsonObject("package-map").entrySet()) {
        packageMap.put(e.getKey(), e.getValue().getAsString());
      }
    }
    if (content.has("packages")) {
      for (JsonElement e : content.getAsJsonArray("packages")) {
        loadTestPackage(e.getAsString());
      }
    }
    if (content.has("crumb-trail")) {
      settings.setCrumbTrails(content.get("crumb-trail").getAsBoolean());
    }
    if (content.has("supporting")) {
      List<CanonicalResource> supporting = new ArrayList<>();
      for (JsonElement e : content.getAsJsonArray("supporting")) {
        String filename = e.getAsString();
        String contents = TestingUtilities.loadTestResource("validator", filename);
        CanonicalResource mr = (CanonicalResource) loadResource(filename, contents);
        logOutput("load resource " + mr.getUrl());
        supporting.add(mr);
      }
      val.getContext().getManager().cacheResources(supporting);
    }
    if (content.has("supporting5")) {
      for (JsonElement e : content.getAsJsonArray("supporting5")) {
        String filename = e.getAsString();
        String contents = TestingUtilities.loadTestResource("validator", filename);
        CanonicalResource mr = (CanonicalResource) loadResource(filename, contents, "5.0.0");
        logOutput("load resource " + mr.getUrl());
        val.getContext().getManager().cacheResource(mr);
      }
    }
    settings.getBundleValidationRules().clear();
    if (content.has("bundle-param")) {
      settings.getBundleValidationRules().add(new BundleValidationRule().setRule(content.getAsJsonObject("bundle-param").get("rule").getAsString()).setProfile(content.getAsJsonObject("bundle-param").get("profile").getAsString()));
    }
    if (content.has("profiles")) {
      for (JsonElement je : content.getAsJsonArray("profiles")) {
        String filename = je.getAsString();
        String contents = TestingUtilities.loadTestResource("validator", filename);
        StructureDefinition sd = loadProfile(filename, contents, messages, settings.isDebug(), val.getContext());
        logOutput("load resource " + sd.getUrl());
        val.getContext().getManager().cacheResource(sd);
      }
    }
    List<ValidationMessage> errors = new ArrayList<ValidationMessage>();
    if (content.has("debug")) {
      settings.setDebug(content.get("debug").getAsBoolean());
    } else {
      settings.setDebug(false);
    }

    StructureDefinition sd = null;
    if (content.has("ips")) {
      val.getContext().getManager().loadFromPackage(loadPackage("hl7.fhir.uv.ips#1.1.0"), ValidatorUtils.loaderForVersion(currentEngine.getContext().getModelContext(), "4.0.1"));
      if (content.get("ips").getAsString().equals("uv")) {
        sd = val.getContext().fetchResource(StructureDefinition.class, "http://hl7.org/fhir/uv/ips/StructureDefinition/Bundle-uv-ips", VersionResolutionRules.defaultRule());
        settings.getBundleValidationRules().add(new BundleValidationRule().setRule("Composition:0").setProfile("http://hl7.org/fhir/uv/ips/StructureDefinition/Composition-uv-ips"));
      } else if (content.get("ips").getAsString().equals("au")) {
        val.getContext().getManager().loadFromPackage(loadPackage("hl7.fhir.au.base#current"), ValidatorUtils.loaderForVersion(currentEngine.getContext().getModelContext(), "4.0.1"));
        val.getContext().getManager().loadFromPackage(loadPackage("hl7.fhir.au.core#current"), ValidatorUtils.loaderForVersion(currentEngine.getContext().getModelContext(), "4.0.1"));
        val.getContext().getManager().loadFromPackage(loadPackage("hl7.fhir.au.ips#current"), ValidatorUtils.loaderForVersion(currentEngine.getContext().getModelContext(), "4.0.1"));
        sd = val.getContext().fetchResource(StructureDefinition.class, "http://hl7.org.au/fhir/ips/StructureDefinition/Bundle-au-ips", VersionResolutionRules.defaultRule());
        settings.getBundleValidationRules().add(new BundleValidationRule().setRule("Composition:0").setProfile("http://hl7.org/fhir/uv/ips/StructureDefinition/Composition-uv-ips"));
      } else if (content.get("ips").getAsString().equals("nz")) {
        val.getContext().getManager().loadFromPackage(loadPackage("tewhatuora.fhir.nzps#current"), ValidatorUtils.loaderForVersion(currentEngine.getContext().getModelContext(), "4.0.1"));
        sd = val.getContext().fetchResource(StructureDefinition.class, "https://standards.digital.health.nz/fhir/StructureDefinition/nzps-bundle", VersionResolutionRules.defaultRule());
        settings.getBundleValidationRules().add(new BundleValidationRule().setRule("Composition:0").setProfile("http://hl7.org/fhir/uv/ips/StructureDefinition/Composition-uv-ips"));
      } else {
        throw new Error("Unknown IPS " + content.get("ips").getAsString());
      }
    }
    if (content.has("best-practice")) {
      settings.setBpWarnings(BestPracticeWarningLevel.valueOf(content.get("best-practice").getAsString()));
    }
    if (content.has("allow-comments")) {
      settings.setAllowComments(content.get("allow-comments").getAsBoolean());
    }
    if (content.has("examples")) {
      settings.setAllowExamplesInReferences(content.get("examples").getAsBoolean());
    } else {
      settings.setAllowExamplesInReferences(true);
    }
    if (content.has("security-checks")) {
      settings.setSecurityChecks(content.get("security-checks").getAsBoolean());
    }
    // FHIRPath type names (is, as, ofType) that match FHIR types whatever their case: set for every test
    settings.setFhirPathTypesCaseInsensitive(content.has("fhirpath-types-case-insensitive") && content.get("fhirpath-types-case-insensitive").getAsBoolean());
    if (content.has("no-experimental-content")) {
      settings.setNoExperimentalContent(content.get("no-experimental-content").getAsBoolean());
    }
    if (content.has("noHtmlInMarkdown")) {
      settings.setHtmlInMarkdownCheck(HtmlInMarkdownCheck.ERROR);
    }
    // a static, so it must be set for every test, or it leaks into the tests that run after this one
    XVerExtensionManagerFactory.setNewLoader(content.has("new-xver-mode"));
    if (content.has("enforceAggregationOutsideBundles")) {
      settings.setEnforceAggregationOutsideBundles(content.get("enforceAggregationOutsideBundles").getAsBoolean());
    }

    XVerExtensionManager xv = XVerExtensionManagerFactory.createExtensionManager(val.getContext());
    ((SimpleWorkerContext) val.getContext()).setXVerManager(xv);
    val.setXverManager(xv);
    JsonObject mtInfo = null;

    if (content.has("matchetype")) {
      if (content.get("matchetype").isJsonPrimitive()) {
        settings.setMatchetypeStatus(MatchetypeStatus.Required);
      } else {
        mtInfo = content.getAsJsonObject("matchetype");
      }
    }
    List<String> suppress = new ArrayList<>();
    if (content.has("suppress")) {
      for (JsonElement c : content.getAsJsonArray("suppress")) {
        suppress.add(c.getAsString());
      }
    }
    if (content.has("fhir-validator-cli-options")) {
      JsonObject jsonObject = content.getAsJsonObject("fhir-validator-cli-options");
      if (jsonObject.has("max-validation-messages")) {
        settings.setMaxMessages(new ValidatorMaxMessages(jsonObject.get("max-validation-messages").getAsInt(), "validation-tests"));
      }
    }

    val.setSignatureServices(this);
    if (content.has("logical") == false) {
      settings.setAssumeValidRestReferences(content.has("assumeValidRestReferences") ? content.get("assumeValidRestReferences").getAsBoolean() : false);
      logOutput(String.format("Start Validating (%d to set up)", (System.nanoTime() - setup) / 1000000));
      ValidationFrame frame = new ValidationFrame(session, errors);
      // the content is an example (e.g. an example in an IG): what IResourceValidator.setExample says
      frame.setExample(content.has("example") && "true".equals(content.get("example").getAsString()));
      sealBeforeValidating();
      Element res = val.validate(frame, new ByteArrayInputStream(testCaseContent), fmt);
      logOutput(frame.reportTimes());
      List<String> baseMessages = isMultiMode() ? signatures(errors) : null; // before checkOutcomes gets to them
      checkOutcomes(errors, content, "base", null, name, suppress);
      moveOutcomes(content, name, "base");
      if (isMultiMode()) {
        runOtherModes(baseMessages, testCaseContent, fmt, testFetcher, testAdvisor);
      }

      if (mtInfo != null) {
        System.out.print("** Matchetype: ");
        byte[] cnt = TestingUtilities.loadTestResourceBytes("validator", mtInfo.get("source").getAsString());
        Element exp = Manager.parseSingle(val.getContext(), new ByteArrayInputStream(cnt), fmt);
        MatchetypeValidator mv = new MatchetypeValidator(val.getFHIRPathEngine());
        List<ValidationMessage> mtErrors = new ArrayList<ValidationMessage>();
        mv.compare(frame, mtErrors, "$", exp, res);
        checkOutcomes(mtErrors, mtInfo, "matchetype", null, name, suppress);
      }
      if (content.has("scoring")) {
        JsonObject scoring = content.getAsJsonObject("scoring");
        StructureDefinition profile = val.getContext().fetchResource(StructureDefinition.class, scoring.get("profile").getAsString(), VersionResolutionRules.defaultRule());
        List<ValidationMessage> errorsProfile = new ArrayList<ValidationMessage>();
        ValidationFrame scoringFrame = new ValidationFrame(session, errorsProfile);
        Element scoringRes = val.validate(scoringFrame, new ByteArrayInputStream(testCaseContent), fmt, asSdList(profile));
        ScoringEngine engine = new ScoringEngine(val.getContext(), val.getFHIRPathEngine());
        ScoreOutcome score = engine.generateScores(scoringFrame, profile, scoringRes);
        for (RuleScore rule : score.getRules()) {
          System.out.println(rule.summary());
        }
        String template = TestingUtilities.loadTestResource("validator", "templates", "scoring-template.html");
        String html = new ScoringReporter().generateReport(score.getElement(), template, "Test Score");
        FileUtilities.stringToFile(html, Utilities.path("[tmp]", "scoring-test.html"));
      }
    }
    if (content.has("profile")) {
      System.out.print("** Profile: ");
      JsonObject profile = content.getAsJsonObject("profile");
      if (profile.has("valueset-displays")) {
        settings.setUseValueSetDisplays(true);
      }
      if (profile.has("packages")) {
        for (JsonElement e : profile.getAsJsonArray("packages")) {
          loadTestPackage(e.getAsString());
        }
      }
      if (profile.has("debug")) {
        settings.setDebug(profile.get("debug").getAsBoolean());
      }
      if (profile.has("supporting")) {
        // these go into a context that the base validation has sealed, and they can depend on each other, in any order:
        // they are added as a set
        List<CanonicalResource> supporting = new ArrayList<>();
        for (JsonElement e : profile.getAsJsonArray("supporting")) {
          String filename = e.getAsString();
          String contents = TestingUtilities.loadTestResource("validator", filename);
          CanonicalResource mr = (CanonicalResource) loadResource(filename, contents);
          logOutput("load resource " + mr.getUrl());
          supporting.add(mr);
        }
        val.getContext().getManager().cacheResources(supporting);
      }
      if (content.has("suppress")) {
        for (JsonElement c : content.getAsJsonArray("suppress")) {
          suppress.add(c.getAsString());
        }
      }
      String filename = profile.get("source").getAsString();
      if (Utilities.isAbsoluteUrl(filename)) {
        sd = val.getContext().fetchResource(StructureDefinition.class, filename, VersionResolutionRules.defaultRule());
      } else {
        String contents = TestingUtilities.loadTestResource("validator", filename);
        logOutput("Name: " + name + " - profile : " + profile.get("source").getAsString());
        sd = loadProfile(filename, contents, messages, settings.isDebug(), val.getContext());
        logOutput("load resource " + sd.getUrl());
        val.getContext().getManager().cacheResource(sd);
      }
      settings.setAssumeValidRestReferences(profile.has("assumeValidRestReferences") ? profile.get("assumeValidRestReferences").getAsBoolean() : false);
      List<ValidationMessage> errorsProfile = new ArrayList<ValidationMessage>();
      ValidationFrame profileFrame = new ValidationFrame(session, errorsProfile);
      sealBeforeValidating();
      val.validate(profileFrame, new ByteArrayInputStream(testCaseContent), fmt, asSdList(sd));
      logOutput(profileFrame.reportTimes());
      checkOutcomes(errorsProfile, profile, "profile", filename, name, suppress);
      moveOutcomes(profile, name, "profile");
    }
    if (content.has("logical")) {
      System.out.print("** Logical: ");

      JsonObject logical = content.getAsJsonObject("logical");
      if (logical.has("supporting")) {
        for (JsonElement e : logical.getAsJsonArray("supporting")) {
          String filename = e.getAsString();
          String contents = TestingUtilities.loadTestResource("validator", filename);
          CanonicalResource mr = (CanonicalResource) loadResource(filename, contents);
          if (mr instanceof StructureDefinition) {
            SnapshotGenerator.generate(val.getContext(), (StructureDefinition) mr);
          }
          logOutput("load resource " + mr.getUrl());
          val.getContext().getManager().cacheResource(mr);
        }
      }
      if (logical.has("packages")) {
        for (JsonElement e : logical.getAsJsonArray("packages")) {
          loadTestPackage(e.getAsString());
        }
      }
      List<StructureDefinition> profiles = new ArrayList<>();
      if (logical.has("format")) {
        sd = val.getContext().fetchResource(StructureDefinition.class, JsonUtilities.str(logical, "format"), VersionResolutionRules.defaultRule());
        if (sd != null) {
          profiles.add(sd);
        } else {
          throw new Error("Logical Model '" + JsonUtilities.str(logical, "format") + "' not found");
        }
      }
      List<ValidationMessage> errorsLogical = new ArrayList<ValidationMessage>();
      sealBeforeValidating();
      Element le = val.validate(new ValidationFrame(session, errorsLogical), new ByteArrayInputStream(testCaseContent), fmt, profiles);
      if (logical.has("expressions")) {
        FHIRPathEngine fp = new FHIRPathEngine(val.getContext());
        for (JsonElement e : logical.getAsJsonArray("expressions")) {
          String exp = e.getAsString();
          Assert.assertTrue(fp.evaluateToBoolean(null, le, le, le, fp.parse(exp)));
        }
      }
      checkOutcomes(errorsLogical, logical, "logical", "logical", name, suppress);
    }
    logger.verifyHasNoRequests();
  }

  /**
   * Loads a package that a test names: id#version (the version is optional), or the name of a .tgz package file in the
   * validator test folder. The same in every section of a test, whether or not the context has been sealed by then
   */
  private void loadTestPackage(String n) throws Exception {
    logOutput("load package " + n);
    InputStream cnt = n.endsWith(".tgz") ? TestingUtilities.loadTestResourceStream("validator", n) : null;
    if (cnt != null) {
      igLoader.loadPackage(NpmPackage.fromPackage(cnt), true);
    } else {
      igLoader.loadIg(vCurr.getIgs(), vCurr.getBinaries(), n, true);
    }
  }

  /**
   * Seals the test's context, if it isn't yet: every validation is against a sealed context, in which everything is
   * frozen, so anything in the validator that tries to change a definition fails here.
   *
   * It's sealed by the first validation the test does, after everything the test said to load for that validation.
   * What a later section of the test loads (a profile section's packages and supporting resources, after the base
   * validation) goes into a sealed context, and has to arrive ready: that's the path a server takes for what it
   * loads on the fly
   */
  private void sealBeforeValidating() {
    vCurr.prepare();
  }

  private boolean isMultiMode() {
    return content.has(MULTI_MODE) && content.get(MULTI_MODE).getAsBoolean();
  }

  /**
   * The shared validators work against the engine's own context, and the test's validator against a copy of it:
   * they only see the same definitions if the test hasn't loaded anything into its copy, or changed it
   */
  private void checkCanBeMultiMode() {
    for (String n : new String[] {"supporting", "supporting5", "packages", "profiles", "ips", "no-tx", "sct", "new-xver-mode", "package-map"}) {
      if (content.has(n)) {
        throw new FHIRException("Test case " + name + " is marked " + MULTI_MODE + ", but it has '" + n + "', which changes the context the test validates against: "
          + "the validators the multi-mode tests share don't have that context");
      }
    }
  }

  /** what identifies a message, for comparing what two validations produced. In order, so that the lists can be compared */
  private static List<String> signatures(List<ValidationMessage> messages) {
    List<String> list = new ArrayList<>();
    for (ValidationMessage m : messages) {
      list.add(m.getLevel() + " @" + m.getLocation() + " (" + m.getLine() + "," + m.getCol() + ") " + m.getMessageId() + ": " + m.getMessage());
    }
    Collections.sort(list);
    return list;
  }

  /** the validators of the other modes are set up as the test's own validator was */
  private void setUpValidator(InstanceValidator v, IValidatorResourceFetcher fetcher, IValidationPolicyAdvisor advisor) {
    v.setFetcher(fetcher);
    v.setPolicyAdvisor(advisor);
    v.setSignatureServices(this);
  }

  /**
   * The settings of a validator that is used through the old API are the ones it was created with. For the shared
   * one, that is one object for all the tests, so each test's settings are copied into it, field by field
   */
  private static void copySettings(ValidatorSettings from, ValidatorSettings to) throws IllegalAccessException {
    for (Class<?> c = ValidatorSettings.class; c != null && c != Object.class; c = c.getSuperclass()) {
      for (java.lang.reflect.Field f : c.getDeclaredFields()) {
        if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
          f.setAccessible(true);
          f.set(to, f.get(from));
        }
      }
    }
  }

  @SuppressWarnings("removal")
  private void runOtherModes(List<String> baseMessages, byte[] testCaseContent, FhirFormat fmt, IValidatorResourceFetcher fetcher, IValidationPolicyAdvisor advisor) throws Exception {
    checkCanBeMultiMode();
    List<String> failures = new ArrayList<>();

    // a new validator, used through the old API: it holds the settings and the session
    InstanceValidator oldVal = new InstanceValidator(vCurr.getContext(), null, null, null, settings);
    setUpValidator(oldVal, fetcher, advisor);
    List<ValidationMessage> oldErrors = new ArrayList<>();
    oldVal.validate(null, oldErrors, new ByteArrayInputStream(testCaseContent), fmt);
    compareModes(failures, "old-api", baseMessages, oldErrors);

    // the shared validator, with a new session and a new frame
    if (reusedValidator == null) {
      // from the engine, as the test's own validator is: that sets the engine's locale on the context, which is
      // the language of the terminology requests when nothing else says. (The shared validator that uses the old
      // API is made after this one, on the same context)
      reusedEngine = new ValidationEngine(currentEngine);
      reusedValidator = reusedEngine.getValidator(null);
    }
    setUpValidator(reusedValidator, fetcher, advisor);
    List<ValidationMessage> reusedErrors = new ArrayList<>();
    reusedValidator.validate(new ValidationFrame(new ValidatorSession(settings), reusedErrors), new ByteArrayInputStream(testCaseContent), fmt);
    compareModes(failures, "reused", baseMessages, reusedErrors);

    // the shared validator that is used through the old API: one validator, one session, for all the tests
    if (reusedOldValidator == null) {
      reusedOldSettings = new ValidatorSettings();
      reusedOldValidator = new InstanceValidator(reusedEngine.getContext(), null, null, null, reusedOldSettings);
    }
    copySettings(settings, reusedOldSettings);
    setUpValidator(reusedOldValidator, fetcher, advisor);
    List<ValidationMessage> reusedOldErrors = new ArrayList<>();
    reusedOldValidator.validate(null, reusedOldErrors, new ByteArrayInputStream(testCaseContent), fmt);
    compareModes(failures, "reused-old-api", baseMessages, reusedOldErrors);

    // the shared validator, with the session that all the tests share
    if (reusedSession == null) {
      reusedSessionSettings = new ValidatorSettings();
      reusedSession = new ValidatorSession(reusedSessionSettings);
    }
    copySettings(settings, reusedSessionSettings);
    List<ValidationMessage> sessionErrors = new ArrayList<>();
    reusedValidator.validate(new ValidationFrame(reusedSession, sessionErrors), new ByteArrayInputStream(testCaseContent), fmt);
    compareModes(failures, "reused-session", baseMessages, sessionErrors);

    if (!failures.isEmpty()) {
      Assert.fail("Test case " + name + " doesn't validate the same way in every mode:\n" + String.join("\n", failures));
    }
  }

  private void compareModes(List<String> failures, String mode, List<String> baseMessages, List<ValidationMessage> messages) {
    List<String> found = signatures(messages);
    logOutput("** " + mode + ": " + found.size() + " messages" + (found.equals(baseMessages) ? "" : " - NOT the same as base (" + baseMessages.size() + ")"));
    if (found.equals(baseMessages)) {
      return;
    }
    List<String> missing = new ArrayList<>(baseMessages);
    for (String m : found) {
      missing.remove(m);
    }
    List<String> extra = new ArrayList<>(found);
    for (String m : baseMessages) {
      extra.remove(m);
    }
    StringBuilder b = new StringBuilder();
    b.append("  mode ").append(mode).append(": ").append(found.size()).append(" messages, base has ").append(baseMessages.size());
    for (String m : missing) {
      b.append("\n    not in ").append(mode).append(": ").append(m);
    }
    for (String m : extra) {
      b.append("\n    only in ").append(mode).append(": ").append(m);
    }
    failures.add(b.toString());
  }

  private void moveOutcomes(JsonObject focus, String name, String mode) throws IOException {
    if (REVISING_TEST_CASES) {
      if (focus.has("dotnet-brianpos") && focus.get("dotnet-brianpos").isJsonObject()) {
        byte[] json = JsonTrackingParser.writeBytes(focus.getAsJsonObject("dotnet-brianpos").getAsJsonObject("outcome"), true);
        String filename = Utilities.path("/Users/grahamegrieve/work/test-cases/validator/outcomes/brianpos", name.replace("/", "-") + "-" + mode + ".json");
        FileUtilities.bytesToFile(json, filename);
        focus.remove("dotnet-brianpos");
        focus.addProperty("brianpos", "brianpos/" + name.replace("/", "-") + "-" + mode + ".json");
      }
      if (focus.has("firely-sdk-current") && focus.get("firely-sdk-current").isJsonObject()) {
        byte[] json = JsonTrackingParser.writeBytes(focus.getAsJsonObject("firely-sdk-current").getAsJsonArray("output"), true);
        String filename = Utilities.path("/Users/grahamegrieve/work/test-cases/validator/outcomes/firely-sdk-current", name.replace("/", "-") + "-" + mode + ".json");
        FileUtilities.bytesToFile(json, filename);
        focus.remove("firely-sdk-current");
        focus.addProperty("firely-sdk-current", "firely-sdk-current/" + name.replace("/", "-") + "-" + mode + ".json");
      }
      if (content.has("firely-sdk-wip") && focus.get("firely-sdk-wip").isJsonObject()) {
        byte[] json = JsonTrackingParser.writeBytes(focus.getAsJsonObject("firely-sdk-wip").getAsJsonArray("output"), true);
        String filename = Utilities.path("/Users/grahamegrieve/work/test-cases/validator/outcomes/firely-sdk-wip", name.replace("/", "-") + "-" + mode + ".json");
        FileUtilities.bytesToFile(json, filename);
        focus.remove("firely-sdk-wip");
        focus.addProperty("firely-sdk-wip", "firely-sdk-wip/" + name.replace("/", "-") + "-" + mode + ".json");
      }
    }
  }


  private NpmPackage loadPackage(String idAndVer) throws IOException {
    var pcm = new FilesystemPackageCacheManager.Builder().build();
    return pcm.loadPackage(idAndVer);
  }

  private ValidationEngine buildVersionEngine(String ver, String txLog) throws Exception {
    String server = FhirSettings.getTxFhirDevelopment();
    switch (ver) {
      case "1.0":
        return TestUtilities.getValidationEngine("hl7.fhir.r2.core#1.0.2", server, txLog, FhirPublication.DSTU2, true, "1.0.2", true, thoVersion, extensionsVersion);
      case "1.4":
        return TestUtilities.getValidationEngine("hl7.fhir.r2b.core#1.4.0", server, txLog, FhirPublication.DSTU2016May, true, "1.4.0", true, thoVersion, extensionsVersion);
      case "3.0":
        return TestUtilities.getValidationEngine("hl7.fhir.r3.core#3.0.2", server, txLog, FhirPublication.STU3, true, "3.0.2", true, thoVersion, extensionsVersion);
      case "4.0":
        return TestUtilities.getValidationEngine("hl7.fhir.r4.core#4.0.1", server, txLog, FhirPublication.R4, true, "4.0.1", true, thoVersion, extensionsVersion);
      case "4.3":
        return TestUtilities.getValidationEngine("hl7.fhir.r4b.core#4.3.0", server, txLog, FhirPublication.R4B, true, "4.3.0", true, thoVersion, extensionsVersion);
      case "5.0":
        return TestUtilities.getValidationEngine("hl7.fhir.r5.core#5.0.0", server, txLog, FhirPublication.R5, true, "5.0.0", true, thoVersion, extensionsVersion);
    }
    throw new Exception("unknown version " + version);
  }

  private FhirFormat determineFormat(JsonObject config, byte[] cnt) throws IOException {
    String name = JsonUtilities.str(config, "file");
    return org.hl7.fhir.validation.ResourceChecker.checkIsResource(vCurr.getContext(), cnt, name, !JsonUtilities.bool(config, "guess-format"));
  }

  private List<StructureDefinition> asSdList(StructureDefinition sd) {
    List<StructureDefinition> res = new ArrayList<StructureDefinition>();
    res.add(sd);
    return res;
  }

  public StructureDefinition loadProfile(String filename, String contents, List<ValidationMessage> messages, boolean debug, IWorkerContext context) throws IOException, FHIRFormatError, FileNotFoundException, FHIRException, DefinitionException {
    StructureDefinition sd = (StructureDefinition) loadResource(filename, contents);
    ProfileUtilities pu = new ProfileUtilities(context, messages, null);
    pu.setDebug(debug);
    if (!sd.hasSnapshot()) {
      StructureDefinition base = context.fetchResource(StructureDefinition.class, sd.getBaseDefinition(), VersionResolutionRules.defaultRule());
      pu.generateSnapshot(base, sd, sd.getUrl(), null, sd.getTitle());
// (debugging)      new XmlParser().setOutputStyle(OutputStyle.PRETTY).compose(ManagedFileAccess.outStream(Utilities.path("[tmp]", sd.getId()+".xml")), sd);
    }
    for (Resource r : sd.getContained()) {
      if (r instanceof StructureDefinition) {
        StructureDefinition childSd = (StructureDefinition) r;
        if (!childSd.hasSnapshot()) {
          StructureDefinition base = context.fetchResource(StructureDefinition.class, childSd.getBaseDefinition(), VersionResolutionRules.defaultRule());
          pu.generateSnapshot(base, childSd, childSd.getUrl(), null, childSd.getTitle());
        }
      }
    }
    return sd;
  }

  public Resource loadResource(String filename, String contents) throws IOException, FHIRFormatError, FileNotFoundException, FHIRException, DefinitionException {
    return loadResource(filename, contents, version);
  }

  public Resource loadResource(String filename, String contents, String version) throws IOException, FHIRFormatError, FileNotFoundException, FHIRException, DefinitionException {
    try (InputStream inputStream = IOUtils.toInputStream(contents, Charsets.UTF_8)) {
      if (filename.contains(".json")) {
        if (Constants.VERSION.equals(version) || "6.0".equals(version))
          return new JsonParser(currentEngine.getContext().getModelContext()).parse(inputStream);
        else if (org.hl7.fhir.dstu3.model.Constants.VERSION.equals(version) || "3.0".equals(version))
          return VersionConvertorFactory_30_N.convertResource(new org.hl7.fhir.dstu3.formats.JsonParser().parse(inputStream));
        else if (org.hl7.fhir.dstu2016may.model.Constants.VERSION.equals(version) || "1.4".equals(version))
          return VersionConvertorFactory_14_N.convertResource(new org.hl7.fhir.dstu2016may.formats.JsonParser().parse(inputStream));
        else if (org.hl7.fhir.dstu2.model.Constants.VERSION.equals(version) || "1.0".equals(version))
          return VersionConvertorFactory_10_N.convertResource(new org.hl7.fhir.dstu2.formats.JsonParser().parse(inputStream));
        else if (org.hl7.fhir.r4.model.Constants.VERSION.equals(version) || "4.0".equals(version))
          return VersionConvertorFactory_40_N.convertResource(new org.hl7.fhir.r4.formats.JsonParser().parse(inputStream));
        else if (org.hl7.fhir.r4b.model.Constants.VERSION.equals(version) || "4.3".equals(version))
          return VersionConvertorFactory_43_N.convertResource(new org.hl7.fhir.r4b.formats.JsonParser().parse(inputStream));
        else if (org.hl7.fhir.r5.model.Constants.VERSION.equals(version) || "5.0".equals(version))
          return VersionConvertorFactory_50_N.convertResource(new org.hl7.fhir.r5.formats.JsonParser().parse(inputStream));
        else
          throw new FHIRException("unknown version " + version);
      } else {
        if (Constants.VERSION.equals(version) || "6.0".equals(version))
          return new XmlParser(currentEngine.getContext().getModelContext()).parse(inputStream);
        else if (org.hl7.fhir.dstu3.model.Constants.VERSION.equals(version) || "3.0".equals(version))
          return VersionConvertorFactory_30_N.convertResource(new org.hl7.fhir.dstu3.formats.XmlParser().parse(inputStream));
        else if (org.hl7.fhir.dstu2016may.model.Constants.VERSION.equals(version) || "1.4".equals(version))
          return VersionConvertorFactory_14_N.convertResource(new org.hl7.fhir.dstu2016may.formats.XmlParser().parse(inputStream));
        else if (org.hl7.fhir.dstu2.model.Constants.VERSION.equals(version) || "1.0".equals(version))
          return VersionConvertorFactory_10_N.convertResource(new org.hl7.fhir.dstu2.formats.XmlParser().parse(inputStream));
        else if (org.hl7.fhir.r4.model.Constants.VERSION.equals(version) || "4.0".equals(version))
          return VersionConvertorFactory_40_N.convertResource(new org.hl7.fhir.r4.formats.XmlParser().parse(inputStream));
        else if (org.hl7.fhir.r4b.model.Constants.VERSION.equals(version) || "4.3".equals(version))
          return VersionConvertorFactory_43_N.convertResource(new org.hl7.fhir.r4b.formats.XmlParser().parse(inputStream));
        else if (org.hl7.fhir.r5.model.Constants.VERSION.equals(version) || "5.0".equals(version))
          return VersionConvertorFactory_50_N.convertResource(new org.hl7.fhir.r5.formats.XmlParser().parse(inputStream));
        else
          throw new FHIRException("unknown version " + version);
      }
    }
  }

  /**
   * Some messages quote the name of a file that the test harness itself wrote into the output
   * folder - the launch context resources, in particular. The output folder is different on every
   * machine, so cut it back to the bare file name before the outcome is compared (and before it is
   * written out for copying into outcomes/java), or the expected outcomes would only ever match on
   * the machine they were recorded on
   */
  private void stripOutputFolder(OperationOutcome oo) {
    String prefix = outputFolder + File.separator;
    for (OperationOutcomeIssueComponent iss : oo.getIssueList()) {
      if (iss.hasDetails() && iss.getDetails().hasText()) {
        iss.getDetails().setText(iss.getDetails().getText().replace(prefix, ""));
      }
    }
  }

  private String resolveLaunchContext(String ref) throws IOException {
    if (!TestingUtilities.findTestResource("validator", ref)) {
      return ref;
    }
    File f = ManagedFileAccess.file(Utilities.path(outputFolder, "launch-context-" + ref.replace("/", "-")));
    FileUtilities.bytesToFile(TestingUtilities.loadTestResourceBytes("validator", ref), f);
    return f.getAbsolutePath();
  }

  private UsageContext parseUsageContext(JsonElement json) {
    try {
      return (UsageContext) new JsonParser(currentEngine.getContext().getModelContext()).parseType(json.toString(), "UsageContext");
    } catch (Exception e) {
      throw new Error("Unable to parse the usage context " + json.toString() + ": " + e.getMessage(), e);
    }
  }

  private void checkOutcomes(List<ValidationMessage> errors, JsonObject focus, String mode, String profile, String name, List<String> suppress) throws IOException {
    errors.removeIf(vm -> vm.containsText(suppress));

    String expectedFileName = name.replace("/", "-") + "-" + mode + ".json";
    String expectedJavaRef = "java/" + expectedFileName;

    if (REVISING_TEST_CASES) {
      String fnSrc = Utilities.path("/Users/grahamegrieve/work/test-cases/validator/outcomes/java", expectedFileName);
      if (!new File(fnSrc).exists()) {
        JsonObject java = focus.getAsJsonObject("java");
        OperationOutcome goal = java.has("outcome") ? (OperationOutcome) new JsonParser(currentEngine.getContext().getModelContext()).parse(java.getAsJsonObject("outcome")) : new OperationOutcome();
        String jsonGoal = new JsonParser(currentEngine.getContext().getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeString(goal);
        FileUtilities.stringToFile(jsonGoal, fnSrc);
      }
      focus.remove("java");
      focus.addProperty("java", expectedJavaRef);
    }

    JsonElement javaRef = focus.get("java");
    if (javaRef == null || !javaRef.isJsonPrimitive() || !expectedJavaRef.equals(javaRef.getAsString())) {
      Assertions.fail("Manifest problem for test " + name + " (mode '" + mode + "'): the 'java' property is " +
          (javaRef == null ? "missing" : javaRef.toString()) + " but should be \"" + expectedJavaRef + "\"");
    }
    if (!TestingUtilities.findTestResource("validator", "outcomes", "java", expectedFileName)) {
      Assertions.fail("Manifest problem for test " + name + " (mode '" + mode + "'): the expected outcome file " + expectedJavaRef + " does not exist in the test cases");
    }
    byte[] testResourceBytes = TestingUtilities.loadTestResourceBytes("validator", "outcomes", "java", expectedFileName);
    OperationOutcome expected = (OperationOutcome) new JsonParser(currentEngine.getContext().getModelContext()).parse(testResourceBytes);
    OperationOutcome actual = content.has("ids-in-errors") ? OperationOutcomeUtilities.createOutcomeSimpleWithIds(errors) : OperationOutcomeUtilities.createOutcomeSimple(errors);
    actual.setText(null);
    actual.getIssueList().forEach(iss -> iss.removeExtension(ExtensionDefinitions.EXT_ISSUE_SLICE_INFO));
    stripOutputFolder(actual);

    String json = new JsonParser(currentEngine.getContext().getModelContext()).setOutputStyle(OutputStyle.PRETTY).composeString(actual);
    FileUtilities.stringToFile(json, Utilities.path(outputFolder, expectedFileName));

    List<String> fails = new ArrayList<>();

    Map<OperationOutcomeIssueComponent, OperationOutcomeIssueComponent> map = new HashMap<>();
    for (OperationOutcomeIssueComponent issGoal : expected.getIssueList()) {
      OperationOutcomeIssueComponent issActual = findMatchingIssue(actual, issGoal);
      if (issActual == null) {
        fails.add("Expected Issue missing: " + issGoal.toString());
      } else {
        map.put(issActual, issGoal);
        String ctxGoal = issGoal.getExtensionString(ExtensionDefinitions.EXT_ISSUE_ISSUE_CTXT);
        String ctxActual = issActual.getExtensionString(ExtensionDefinitions.EXT_ISSUE_ISSUE_CTXT);
        if (!Objects.equals(ctxGoal, ctxActual)) {
          fails.add("Issue context mismatch: expected " + ctxGoal + " but found " + ctxActual + " for " + issGoal.toString());
        }
      }
    }
    for (OperationOutcomeIssueComponent issActual : actual.getIssueList()) {
      if (PRINT_OUTPUT_TO_CONSOLE) {
        logOutput(issActual.toString());
        for (Extension ext : issActual.getExtensionsByUrl(ExtensionDefinitions.EXT_ISSUE_INNER_MESSAGE)) {
          logOutput(innerToString(ext));
        }
      }
      OperationOutcomeIssueComponent issGoal = map.get(issActual);
      if (issGoal == null) {
        fails.add("Unexpected Issue found: " + issActual.toString());
      }
    }
    if (expected.getIssueList().size() != actual.getIssueList().size() && fails.isEmpty()) {
      fails.add("Issue count mismatch (check for duplicate error messages)");
    }

    if (fails.size() > 0) {
      logOutput("");
      logOutput("========================================================");
      logOutput("Test: " + name);
      logOutput("");
      for (String s : fails) {
        logOutput(s);
      }
      logOutput("");
      logOutput("========================================================");
      logOutput("");
      logOutput(json);
      logOutput("");
      logOutput("========================================================");
      logOutput("");
      if (BUILD_NEW) {
        String manifestName = MANIFEST_OF_TEST.get(content);
        File newManifestFile = ManagedFileAccess.file(Utilities.path("[tmp]", "validator", manifestName.replace(".json", ".new.json")));
        if (!newManifestFile.getParentFile().exists()) {
          newManifestFile.getParentFile().mkdir();
        }
        JsonTrackingParser.write(MANIFESTS.get(manifestName), newManifestFile);
      }
      Assertions.fail("\r\n" + String.join("\r\n", fails));
    }
//    int ec = 0;
//    int wc = 0;
//    int hc = 0;
//    List<String> errLocs = new ArrayList<>();
//    for (ValidationMessage vm : errors) {
//      if (vm.getLevel() == IssueSeverity.FATAL || vm.getLevel() == IssueSeverity.ERROR) {
//        ec++;
//        if (PRINT_OUTPUT_TO_CONSOLE) {
//          logOutput(vm.getDisplay());
//        }
//        errLocs.add(vm.getLocation());
//      }
//      if (vm.getLevel() == IssueSeverity.WARNING) {
//        wc++;
//        if (PRINT_OUTPUT_TO_CONSOLE) {
//          logOutput(vm.getDisplay());
//        }
//      }
//      if (vm.getLevel() == IssueSeverity.INFORMATION) {
//        hc++;
//        if (PRINT_OUTPUT_TO_CONSOLE) {
//          logOutput(vm.getDisplay());
//        }
//      }
//    }
//    if (!TestingUtilities.getSharedWorkerContext(version).isNoTerminologyServer() || !focus.has("tx-dependent")) {
//      Assert.assertEquals("Test " + name + (profile == null ? "" : " profile: "+ profile) + ": Expected " + Integer.toString(java.get("errorCount").getAsInt()) + " errors, but found " + Integer.toString(ec) + ".", java.get("errorCount").getAsInt(), ec);
//      if (java.has("warningCount")) {
//        Assert.assertEquals( "Test " + name + (profile == null ? "" : " profile: "+ profile) + ": Expected " + Integer.toString(java.get("warningCount").getAsInt()) + " warnings, but found " + Integer.toString(wc) + ".", java.get("warningCount").getAsInt(), wc);
//      }
//      if (java.has("infoCount")) {
//        Assert.assertEquals( "Test " + name + (profile == null ? "" : " profile: "+ profile) + ": Expected " + Integer.toString(java.get("infoCount").getAsInt()) + " hints, but found " + Integer.toString(hc) + ".", java.get("infoCount").getAsInt(), hc);
//      }
//    }
//    if (java.has("error-locations")) {
//      JsonArray el = java.getAsJsonArray("error-locations");
//      Assert.assertEquals( "locations count is not correct", errLocs.size(), el.size());
//      for (int i = 0; i < errLocs.size(); i++) {
//        Assert.assertEquals("Location should be " + el.get(i).getAsString() + ", but was " + errLocs.get(i), errLocs.get(i), el.get(i).getAsString());
//      }
//    }

  }

  private String innerToString(Extension ext) {
    return "  - " + ext.getExtensionString("severity") + "/" + ext.getExtensionString("type") + " @ " + ext.getExtensionString("path") + ": " + ext.getExtensionString("message");
  }

  private void logOutput(String msg) {
    System.out.println(msg);
  }

  private OperationOutcomeIssueComponent findMatchingIssue(OperationOutcome oo, OperationOutcomeIssueComponent iss) {
    for (OperationOutcomeIssueComponent t : oo.getIssueList()) {
      if (
        (t.hasExpression() && iss.hasExpression() && t.getExpressionList().get(0).getValue().equals(iss.getExpressionList().get(0).getValue())
          || (!t.hasExpression() && !iss.hasExpression())) &&
          t.getCode() == iss.getCode() && t.getSeverity() == iss.getSeverity() &&
          (t.hasDiagnostics() ? t.getDiagnostics().equals(iss.getDiagnostics()) : !iss.hasDiagnostics()) &&
          (t.getExtensionString(ExtensionDefinitions.EXT_ISSUE_SERVER) != null ? t.getExtensionString(ExtensionDefinitions.EXT_ISSUE_SERVER).equals(iss.getExtensionString(ExtensionDefinitions.EXT_ISSUE_SERVER)) : iss.getExtensionString(ExtensionDefinitions.EXT_ISSUE_SERVER) == null) &&
          textMatches(t.getDetails().getText(), iss.getDetails().getText())) {
        return t;
      }
    }
    return null;
  }

  private boolean textMatches(String t1, String t2) {
    if (t1.endsWith("...")) {
      t2 = t2.substring(0, t1.length() - 3);
      t1 = t1.substring(0, t1.length() - 3);
    }
    if (t2.endsWith("...")) {
      t1 = t1.substring(0, t2.length() - 3);
      t2 = t2.substring(0, t2.length() - 3);
    }
    t1 = t1.trim();
    t2 = t2.trim();
    return t1.equals(t2);
  }

  private org.hl7.fhir.r4.model.Parameters makeExpProfile() {
    org.hl7.fhir.r4.model.Parameters ep = new org.hl7.fhir.r4.model.Parameters();
    ep.addParameter("profile-url", "http://hl7.org/fhir/ExpansionProfile/dc8fd4bc-091a-424a-8a3b-6198ef146891"); // change this to blow the cache
    // all defaults....
    return ep;
  }

  @Override
  public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
    return new ArrayList<Base>();
  }

  @Override
  public TypeDetails resolveConstantType(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
    return null;
  }

  @Override
  public boolean log(String argument, List<Base> focus) {
    return false;
  }

  @Override
  public FunctionDetails resolveFunction(FHIRPathEngine engine, String functionName) {
    return null;
  }

  @Override
  public TypeDetails checkFunction(FHIRPathEngine engine, Object appContext, String functionName, TypeDetails focus, List<TypeDetails> parameters) throws PathEngineException {
    return null;
  }

  @Override
  public List<Base> executeFunction(FHIRPathEngine engine, Object appContext, List<Base> focus, String functionName, List<List<Base>> parameters) {
    return null;
  }

  @Override
  public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier identifier, Base refContext) {
    if (url.equals("Patient/test"))
      return new Patient();
    return null;
  }

  @Override
  public Base findContainingResource(Object appContext, Base item) {
    return null;
  }

  @Override
  public Element fetch(IResourceValidator validator, Object appContext, String url) throws FHIRFormatError, DefinitionException, IOException, FHIRException {
    Element res = null;
    if (url.equals("Patient/test")) {
      res = new ObjectConverter(vCurr.getContext()).convert(new Patient());
    } else if (TestingUtilities.findTestResource("validator", url.replace("/", "-").toLowerCase() + ".json")) {
      res = Manager.makeParser(vCurr.getContext(), FhirFormat.JSON).parseSingle(TestingUtilities.loadTestResourceStream("validator", url.replace("/", "-").toLowerCase() + ".json"), null);
    } else if (TestingUtilities.findTestResource("validator", url.replace("/", "-").toLowerCase() + ".xml")) {
      res = Manager.makeParser(vCurr.getContext(), FhirFormat.XML).parseSingle(TestingUtilities.loadTestResourceStream("validator", url.replace("/", "-").toLowerCase() + ".xml"), null);
    }
    if (res == null && url.contains("/")) {
      String tail = url.substring(url.indexOf("/") + 1);
      if (TestingUtilities.findTestResource("validator", tail.replace("/", "-").toLowerCase() + ".json")) {
        res = Manager.makeParser(vCurr.getContext(), FhirFormat.JSON).parseSingle(TestingUtilities.loadTestResourceStream("validator", tail.replace("/", "-").toLowerCase() + ".json"), null);
      } else if (TestingUtilities.findTestResource("validator", tail.replace("/", "-").toLowerCase() + ".xml")) {
        res = Manager.makeParser(vCurr.getContext(), FhirFormat.XML).parseSingle(TestingUtilities.loadTestResourceStream("validator", tail.replace("/", "-").toLowerCase() + ".xml"), null);
      }
    }
    return res;
  }

  @Override
  public ReferenceValidationPolicy policyForReference(IResourceValidator validator, Object appContext, String path, String url, ReferenceDestinationType destinationType) {
    if (content.has("validateReference"))
      return ReferenceValidationPolicy.valueOf(content.get("validateReference").getAsString());
    else
      return ReferenceValidationPolicy.IGNORE;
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
    if (content.has("validateContains"))
      return ContainedReferenceValidationPolicy.valueOf(content.get("validateContains").getAsString());
    else
      return ContainedReferenceValidationPolicy.CHECK_VALID;
  }

  @Override
  public EnumSet<CodedContentValidationAction> policyForCodedContent(IResourceValidator validator, Object appContext,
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
  public boolean resolveURL(IResourceValidator validator, Object appContext, String path, String url, VersionResolutionRules rules, String type, boolean canonical, List<CanonicalType> targets) throws IOException, FHIRException {
    return !url.contains("example.org") && !url.startsWith("http://hl7.org/fhir/invalid");
  }

  @Override
  public IValidatorResourceFetcher setLocale(Locale locale) {
    //do nothing
    return null;
  }

  @Override
  public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, Base item, String url) throws FHIRException {
    InstanceValidator val = new InstanceValidator(vCurr.getContext(), null, null);
    List<ValidationMessage> valerrors = new ArrayList<ValidationMessage>();
    if (item instanceof Resource) {
      val.validate(new ValidationFrame(session, appContext, valerrors), (Resource) item, url);
      boolean ok = true;
      for (ValidationMessage v : valerrors)
        ok = ok && !v.getLevel().isError();
      return ok;
    }
    throw new NotImplementedException("Not done yet (IGPublisherHostServices.conformsToProfile), when item is element");
  }

  @Override
  public ValueSet resolveValueSet(FHIRPathEngine engine, Object appContext, String url) {
    return vCurr.getContext().fetchResource(ValueSet.class, url);
  }

  @Override
  public byte[] fetchRaw(IResourceValidator validator, String source) throws IOException {
    if (source.startsWith("https://example.com/")) {
      // example.com is a special case. Its failure message depends on the build machine's DNS/network to resolve it.
      // This can return different results on different systems, so we force a placeholder error here.
      throw new IOException("EXAMPLE_COM_PLACEHOLDER_ERROR");
    }
    HTTPResult res = ManagedWebAccess.get(Arrays.asList("web"), source);
    res.checkThrowException();
    return res.getContent();
  }

  @Override
  public CanonicalResource fetchCanonicalResource(IResourceValidator validator, Object appContext, String url) throws URISyntaxException {
    if (!this.fetchesCanonicals) {
      return null;
    } else if ("http://fhir.org/guides/onc/us-quality-core/StructureDefinition/us-quality-core-patient".equals(url)) {
      // don't depend on the build machine reaching fhir.org
      String filename = "StructureDefinition-us-quality-core-patient.xml";
      try {
        return (CanonicalResource) loadResource(filename, IOUtils.resourceToString("/" + filename, StandardCharsets.UTF_8));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    } else {
      return new CanonicalResourceClient(this.vCurr.getContext()).fetch(url);
    }
  }


  @Override
  public boolean fetchesCanonicalResource(IResourceValidator validator, String url) {
    return this.fetchesCanonicals;
  }

  @Override
  public org.hl7.fhir.utilities.json.model.JsonObject fetchJWKS(String address) throws JsonException, IOException {
    if ("https://test.fhir.org/icao/.well-known/jwks.json".equals(address)) {
      return org.hl7.fhir.utilities.json.parser.JsonParser.parseObject(TestingUtilities.loadTestResourceBytes("validator", "test.fhir.org-jwks.json"));
    } else if (address.startsWith("http://local.fhir.org:960/")) {
      // the SHC test cases point iss at a port nothing listens on. Don't depend on the build machine's DNS resolving
      // local.fhir.org (some CI resolvers won't return 127.0.0.1 for a public name) - fail the way the expected outcomes say
      throw new java.net.ConnectException("Connection refused");
    } else {
      return org.hl7.fhir.utilities.json.parser.JsonParser.parseObjectFromUrl(address);
    }
  }

  @Override
  public boolean paramIsType(String name, int index) {
    return false;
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
  public Set<ResourceVersionInformation> fetchCanonicalResourceVersions(IResourceValidator validator, Object appContext, String url) {
    return new HashSet<>();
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
    return "XXX";
  }

  @Override
  public InputStream fetchByPackage(String src) throws IOException {
    if (packageMap.containsKey(src)) {
      return TestingUtilities.loadTestResourceStream("validator", packageMap.get(src));
    } else {
      return null;
    }
  }

  @Override
  public boolean isSuppressMessageId(String path, String messageId, Object... theMessageArguments) {
    return false;
  }

  @Override
  public ReferenceValidationPolicy getReferencePolicy() {
    return ReferenceValidationPolicy.IGNORE;
  }

  @Override
  public Set<String> getCheckReferencesTo() {
    return Set.of();
  }

  public IValidationPolicyAdvisor getPolicyAdvisor() {
    return null;
  }

  public IValidationPolicyAdvisor setPolicyAdvisor(IValidationPolicyAdvisor policyAdvisor) {
    throw new Error("This policy advisor is the test advisor");
  }

  @Override
  public SpecialValidationAction policyForSpecialValidation(IResourceValidator validator, Object appContext,
                                                            SpecialValidationRule rule, String stackPath, Element resource, Element element) {
    return SpecialValidationAction.CHECK_RULE;
  }

}