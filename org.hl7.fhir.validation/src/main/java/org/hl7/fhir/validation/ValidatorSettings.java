package org.hl7.fhir.validation;

import lombok.Getter;
import lombok.Setter;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.UsageContext;
import org.hl7.fhir.model.utilities.CodeSystemUtilities;
import org.hl7.fhir.services.validation.BundleValidationRule;
import org.hl7.fhir.services.validation.constants.BestPracticeWarningLevel;
import org.hl7.fhir.services.validation.constants.IdStatus;
import org.hl7.fhir.utilities.npm.RegistryAnswerCache;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.validation.instance.InstanceValidator.MatchetypeStatus;
import org.hl7.fhir.validation.instance.ValidationTimeout;
import org.hl7.fhir.validation.instance.ValidatorMaxMessages;
import org.hl7.fhir.validation.instance.utils.DigitalSignatureSupport;
import org.hl7.fhir.validation.service.model.HtmlInMarkdownCheck;
import org.hl7.fhir.validation.service.model.InstanceValidatorParameters;
import org.hl7.fhir.validation.service.utils.LaunchContextUtilities;
import org.hl7.fhir.validation.service.utils.QuestionnaireMode;
import org.hl7.fhir.validation.service.utils.UsageContextUtilities;
import org.hl7.fhir.validation.service.utils.ValidationLevel;

import java.util.*;

public class ValidatorSettings extends ValidationOptions {

  /**
   * Default value for codeSystemValidationSizeLimit.
   */
  public static final int DEFAULT_CODESYSTEM_VALIDATION_SIZE_LIMIT = 1000;

  private ValidationLevel level = ValidationLevel.HINTS; // @configuration
  private Coding jurisdiction; // @configuration
  /** whether example.org / acme.com URLs are acceptable in references, extension URLs and the like */
  private boolean allowExamplesInReferences; // @configuration
  private boolean forPublication; // @configuration
  private boolean debug; // @configuration
  private boolean warnOnDraftOrExperimental; // @configuration 
  private boolean statusWarningsOncePerSession = true; // @configuration
  private BestPracticeWarningLevel bpWarnings = BestPracticeWarningLevel.Warning; // @configuration
  private List<UsageContext> usageContexts = new ArrayList<UsageContext>(); // @configuration
  /**
   * Launch contexts the caller supplied, by the name a Questionnaire declares for them, each held as
   * the reference it was given as - a file name or a URL. See the -launch-context parameter.
   */
  private Map<String, String> launchContexts = new HashMap<String, String>(); // @configuration
  /** see InstanceValidatorParameters.assumeValidRestReferences: this does not turn off checking that references resolve */
  private boolean assumeValidRestReferences;
  /**
   * The certificate files to check signatures against, by file name, and the folders to look in for more. Both are
   * filled when the settings are set up, before any call uses them, and only read after that: a settings object can be
   * shared by calls on different threads, and these are plain collections. The validator doesn't add to them. It
   * looks for the certificate for each key id once in a session, and remembers what it found there (see
   * ValidatorSession.getCertificatesByKid), so a change to these after a session has started using them may not be seen
   */
  private Map<String, byte[]> certificates = new HashMap<>();
  private List<String> certificateFolders = new ArrayList<>();
  private String minVersion;
  private String maxVersion;
  private boolean useNewXVersionPackages;
  @Getter @Setter private Boolean enforceAggregationOutsideBundles;

  /**
   * The maximum number of codes that will be checked against a code system for a single ValueSet
   * include, ConceptMap group, or CodeSystem supplement. Where a resource carries more codes than
   * this, none of them are checked and a hint is issued instead - checking them costs a server
   * round trip each, which is too expensive to do without the author asking for it.
   * <p>
   * 0 means no limit.
   */
  @Getter @Setter private int codeSystemValidationSizeLimit = DEFAULT_CODESYSTEM_VALIDATION_SIZE_LIMIT; // @configuration

  /**
   * Whether a patient notes section (LOINC 51855-5, titled "Patient's Comments") in a document's Composition is left
   * out of what the signatures on the document sign, so that the patient can add notes without breaking them. This
   * is a proposal for discussion, not part of the FHIR specification, so it is off unless the application turns it on.
   * When it is off, the section is signed like the rest of the document
   */
  @Getter @Setter private boolean signaturesIgnorePatientComments; // @configuration

  // settings that used to be fields on InstanceValidator / BaseValidator. The validator's own getters and setters delegate here
  @Getter @Setter private boolean anyExtensionsAllowed; // @configuration
  @Getter @Setter private boolean errorForUnknownProfiles; // @configuration
  @Getter @Setter private boolean noInvariantChecks; // @configuration
  @Getter @Setter private boolean wantInvariantInMessage; // @configuration
  @Getter @Setter private boolean hintAboutNonMustSupport; // @configuration
  @Getter @Setter private boolean showMessagesFromReferences; // @configuration
  @Getter @Setter private boolean wantCheckSnapshotUnchanged; // @configuration
  @Getter @Setter private boolean noUnicodeBiDiControlChars; // @configuration
  @Getter @Setter private HtmlInMarkdownCheck htmlInMarkdownCheck; // @configuration
  @Getter @Setter private boolean allowComments; // @configuration
  @Getter @Setter private boolean allowDoubleQuotesInFHIRPath; // @configuration
  @Getter @Setter private IdStatus resourceIdRule; // @configuration
  @Getter @Setter private boolean allowXsiLocation; // @configuration
  /** used during the build process to keep the overall volume of messages down */
  @Getter @Setter private boolean suppressLoincSnomedMessages; // @configuration
  /** validation time out; null means no time out */
  @Getter @Setter private ValidationTimeout timeout; // @configuration
  @Getter @Setter private boolean noBindingMsgSuppressed; // @configuration
  @Getter @Setter private boolean noExtensibleWarnings; // @configuration
  @Getter @Setter private boolean noTerminologyChecks; // @configuration
  @Getter @Setter private boolean securityChecks; // @configuration
  /**
   * When true, the content at a file: url in what's validated (Attachment.url) is not read from this machine's
   * disk. For when what's validated comes from somewhere that must not learn about files here (a server on the network)
   */
  @Getter @Setter private boolean noLocalFileContent; // @configuration
  @Getter @Setter private QuestionnaireMode questionnaireMode; // @configuration
  @Getter @Setter private boolean logProgress; // @configuration
  @Getter @Setter private boolean testMode; // @configuration
  @Getter @Setter private boolean unknownCodeSystemsCauseErrors; // @configuration
  @Getter @Setter private boolean noExperimentalContent; // @configuration
  @Getter @Setter private String aiService; // @configuration
  @Getter @Setter private MatchetypeStatus matchetypeStatus = MatchetypeStatus.Disallowed; // @configuration

  /**
   * The language the validation is carried out in (the CLI's -language): the working language of a resource
   * until the resource itself says otherwise (Resource.language), which is the language the displays of its
   * codes are checked in. Null if none is specified.
   * <p>
   * This is not the same thing as the languages of these settings (setLanguages() / withLanguage()), which
   * go on every terminology request. Setting this doesn't add to them: a terminology request for a resource
   * is made in the working language of the resource, and this is only what that starts as
   */
  @Getter @Setter private String validationLanguage; // @configuration
  /**
   * FHIRPath engine settings. The validator's one FHIRPath engine is shared by every call: each call to
   * validate() sets these on the engine as it starts (see the open issues in BaseValidator)
   */
  @Getter @Setter private boolean doImplicitFHIRPathStringConversion; // @configuration
  /** FHIR type names in FHIRPath is, as and ofType match whatever their case. Strongly discouraged - other FHIRPath engines won't do this */
  @Getter @Setter private boolean fhirPathTypesCaseInsensitive; // @configuration
  @Getter @Setter private boolean crumbTrails; // @configuration
  /** the most messages a validation may produce before it is stopped; null means no limit */
  @Getter @Setter private ValidatorMaxMessages maxMessages; // @configuration
  /** the folder the AI code/text checks (see aiService) cache their answers in */
  @Getter @Setter private String cacheFolder; // @configuration
  /** extensions with a URL that starts with one of these are allowed even though their definition is not known */
  @Getter private List<String> extensionDomains = new ArrayList<String>(); // @configuration
  @Getter private List<BundleValidationRule> bundleValidationRules = new ArrayList<>(); // @configuration
  /** when set, a Bundle entry whose fullUrl is the canonical URL of its resource must have a fullUrl of [serverBase]/[type]/[id] */
  @Getter @Setter private String serverBase; // @configuration

  @Getter private Set<String> jwtHeaderList = buildJadesHeaders();

  /**
   * What the package registries answer when an ImplementationGuide's dependencies are checked. A host that
   * validates the same IG again (a watch session, a server) sets one cache here for as long as answers can be
   * reused; if it is null, answers are kept only while one ImplementationGuide is validated.
   */
  @Getter @Setter private RegistryAnswerCache registryAnswerCache;


  public ValidationLevel getLevel() {
    return level;
  }
  public void setLevel(ValidationLevel level) {
    this.level = level;
  }
  public Coding getJurisdiction() {
    return jurisdiction;
  }
  public void setJurisdiction(Coding jurisdiction) {
    this.jurisdiction = jurisdiction;
  }
  public boolean isAllowExamplesInReferences() {
    return allowExamplesInReferences;
  }
  public void setAllowExamplesInReferences(boolean allowExamplesInReferences) {
    this.allowExamplesInReferences = allowExamplesInReferences;
  }
  public boolean isAssumeValidRestReferences() {
    return assumeValidRestReferences;
  }
  public void setAssumeValidRestReferences(boolean assumeValidRestReferences) {
    this.assumeValidRestReferences = assumeValidRestReferences;
  }
  public boolean isForPublication() {
    return forPublication;
  }
  public void setForPublication(boolean forPublication) {
    this.forPublication = forPublication;
    if (forPublication) {
      warnOnDraftOrExperimental = true;
    }
  }
  public boolean isDebug() {
    return debug;
  }
  public void setDebug(boolean debug) {
    this.debug = debug;
  }
  public boolean isWarnOnDraftOrExperimental() {
    return warnOnDraftOrExperimental;
  }
  public void setWarnOnDraftOrExperimental(boolean warnOnDraftOrExperimental) {
    this.warnOnDraftOrExperimental = warnOnDraftOrExperimental;
  }
  /**
   * Whether a dependency on a deprecated, withdrawn, retired, draft or experimental definition is reported once in
   * the session (the default: whichever call finds it first says so, and no other call does), or once in every call
   * that finds it. Once per call means that what's said about a resource doesn't depend on what was validated before
   * it - or, when calls run on several threads at once, on which of them got there first
   */
  public boolean isStatusWarningsOncePerSession() {
    return statusWarningsOncePerSession;
  }
  public void setStatusWarningsOncePerSession(boolean statusWarningsOncePerSession) {
    this.statusWarningsOncePerSession = statusWarningsOncePerSession;
  }
  public BestPracticeWarningLevel getBpWarnings() {
    return bpWarnings;
  }
  public void setBpWarnings(BestPracticeWarningLevel value) {
    if (value == null) {
      bpWarnings = BestPracticeWarningLevel.Warning;   
    } else {
      bpWarnings = value;
    }
  }

  public List<UsageContext> getUsageContexts() {
    return usageContexts;
  }
  public Map<String, String> getLaunchContexts() {
    return launchContexts;
  }
  public Map<String, byte[]> getCertificates() {
    return certificates;
  }
  public void setCertificates(Map<String, byte[]> certificates) {
    this.certificates = certificates;
  }
  public List<String> getCertificateFolders() {
    return certificateFolders;
  }
  public void setCertificateFolders(List<String> certificateFolders) {
    this.certificateFolders = certificateFolders;
  }

  public String getMinVersion() {
    return minVersion;
  }

  public String getMaxVersion() {
    return maxVersion;
  }

  public void setMinVersion(String minVersion) {
    this.minVersion =  minVersion;
  }

  public void setMaxVersion(String maxVersion) {
    this.maxVersion =  maxVersion;
  }

  public boolean isUseNewXVersionPackages() {
    return useNewXVersionPackages;
  }

  public void setUseNewXVersionPackages(boolean useNewXVersionPackages) {
    this.useNewXVersionPackages = useNewXVersionPackages;
  }

  private static Set<String> buildJadesHeaders() {
    Set<String> stringSet = new HashSet<>();
    // see https://github.com/hapifhir/org.hl7.fhir.core/issues/2209
    stringSet.add(DigitalSignatureSupport.JWT_HEADER_SRCMS);
    stringSet.add(DigitalSignatureSupport.JWT_HEADER_IAT);
    stringSet.add(DigitalSignatureSupport.JWT_HEADER_ALG);
    stringSet.add(DigitalSignatureSupport.JWT_HEADER_TYP);
    stringSet.add(DigitalSignatureSupport.JWT_HEADER_X5C);
    stringSet.add(DigitalSignatureSupport.JWT_HEADER_SIGD);
    stringSet.add(DigitalSignatureSupport.JWT_HEADER_VER); // custom for Eeva Turkka
    return stringSet;
  }


  /**
   * takes every setting that the parameters carry. What the settings had for those before is replaced, not added to,
   * so it gives the same result on a settings object that has been used before as on a new one
   */
  public void initializeFromParameters(InstanceValidatorParameters parameters) {
    setHintAboutNonMustSupport(parameters.isHintAboutNonMustSupport());
    setAnyExtensionsAllowed(false);
    getExtensionDomains().clear();
    for (String extension : parameters.getExtensions()) {
      if ("any".equals(extension)) {
        setAnyExtensionsAllowed(true);
      } else {
        getExtensionDomains().add(extension);
      }
    }
    setNoInvariantChecks(parameters.isNoInvariants());
    setWantInvariantInMessage(parameters.isWantInvariantsInMessages());

    setAssumeValidRestReferences(parameters.isAssumeValidRestReferences());
    setSecurityChecks(parameters.isSecurityChecks());
    setCrumbTrails(parameters.isCrumbTrails());
    setEnforceAggregationOutsideBundles(parameters.getEnforceAggregationOutsideBundles());

    setForPublication(parameters.isForPublication());
    setAllowExamplesInReferences(parameters.isAllowExampleUrls());

    setShowMessagesFromReferences(parameters.isShowMessagesFromReferences());

    getBundleValidationRules().clear();
    getBundleValidationRules().addAll(parameters.getBundleValidationRules());
    setQuestionnaireMode(parameters.getQuestionnaireMode());
    setLevel(parameters.getLevel());
    setHtmlInMarkdownCheck(parameters.getHtmlInMarkdownCheck());
    setBpWarnings(parameters.getBestPracticeLevel());
    setAllowDoubleQuotesInFHIRPath(parameters.isAllowDoubleQuotesInFHIRPath());
    setNoUnicodeBiDiControlChars(parameters.isNoUnicodeBiDiControlChars());
    setDoImplicitFHIRPathStringConversion(parameters.isDoImplicitFHIRPathStringConversion());
    setFhirPathTypesCaseInsensitive(parameters.isFhirPathTypesCaseInsensitive());
    setJurisdiction(CodeSystemUtilities.readCoding(parameters.getJurisdiction()));
    getUsageContexts().clear(); // should be empty - the settings are fresh - but this method is public
    for (String usage : parameters.getUsages()) {
      getUsageContexts().add(UsageContextUtilities.parseUsageContext(usage));
    }
    getLaunchContexts().clear();
    for (String launchContext : parameters.getLaunchContexts()) {
      LaunchContextUtilities.addLaunchContext(getLaunchContexts(), launchContext);
    }

    setUnknownCodeSystemsCauseErrors(parameters.isUnknownCodeSystemsCauseErrors());
    setNoExperimentalContent(parameters.isNoExperimentalContent());
    setCodeSystemValidationSizeLimit(parameters.getCodeSystemValidationSizeLimit());
    setMaxMessages(parameters.getMaxValidationMessages());
    setTimeout(parameters.getTimeout());

    setResourceIdRule(parameters.getResourceIdRule());
  }
}
