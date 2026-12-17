package org.hl7.fhir.validation.service.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.gson.annotations.SerializedName;
import lombok.Getter;
import lombok.Setter;
import org.hl7.fhir.services.validation.BundleValidationRule;
import org.hl7.fhir.services.validation.constants.BestPracticeWarningLevel;
import org.hl7.fhir.services.validation.constants.IdStatus;
import org.hl7.fhir.validation.instance.ValidatorMaxMessages;
import org.hl7.fhir.validation.instance.ValidationTimeout;
import org.hl7.fhir.validation.ValidatorSettings;
import org.hl7.fhir.validation.service.utils.QuestionnaireMode;
import org.hl7.fhir.validation.service.utils.ValidationLevel;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class InstanceValidatorParameters {

  public InstanceValidatorParameters() {}

  public InstanceValidatorParameters(@Nonnull InstanceValidatorParameters instanceValidatorParameters) {
    this.assumeValidRestReferences = instanceValidatorParameters.assumeValidRestReferences;
    this.hintAboutNonMustSupport = instanceValidatorParameters.hintAboutNonMustSupport;
    this.htmlOutput = instanceValidatorParameters.htmlOutput;
    this.outputStyle = instanceValidatorParameters.outputStyle;
    this.extensions = new ArrayList<>(instanceValidatorParameters.extensions);
    this.usages = new ArrayList<>(instanceValidatorParameters.usages);
    this.launchContexts = new ArrayList<>(instanceValidatorParameters.launchContexts);
    this.wantInvariantsInMessages = instanceValidatorParameters.wantInvariantsInMessages;
    this.noInvariants = instanceValidatorParameters.noInvariants;
    this.questionnaireMode = instanceValidatorParameters.questionnaireMode;
    this.unknownCodeSystemsCauseErrors = instanceValidatorParameters.unknownCodeSystemsCauseErrors;
    this.level = instanceValidatorParameters.level;
    this.bestPracticeLevel = instanceValidatorParameters.bestPracticeLevel;
    this.forPublication = instanceValidatorParameters.forPublication;
    this.htmlInMarkdownCheck = instanceValidatorParameters.htmlInMarkdownCheck;
    this.noUnicodeBiDiControlChars = instanceValidatorParameters.noUnicodeBiDiControlChars;
    this.crumbTrails = instanceValidatorParameters.crumbTrails;
    this.showMessageIds = instanceValidatorParameters.showMessageIds;
    this.allowExampleUrls = instanceValidatorParameters.allowExampleUrls;
    this.showMessagesFromReferences = instanceValidatorParameters.showMessagesFromReferences;
    this.securityChecks = instanceValidatorParameters.securityChecks;
    this.noExperimentalContent = instanceValidatorParameters.noExperimentalContent;
    this.showTerminologyRouting = instanceValidatorParameters.showTerminologyRouting;
    this.expansionParameters = instanceValidatorParameters.expansionParameters;
    this.profiles = new ArrayList<>(instanceValidatorParameters.profiles);
    this.doImplicitFHIRPathStringConversion = instanceValidatorParameters.doImplicitFHIRPathStringConversion;
    this.fhirPathTypesCaseInsensitive = instanceValidatorParameters.fhirPathTypesCaseInsensitive;
    this.allowDoubleQuotesInFHIRPath = instanceValidatorParameters.allowDoubleQuotesInFHIRPath;
    this.bundleValidationRules = new ArrayList<>(instanceValidatorParameters.bundleValidationRules);
    this.jurisdiction = instanceValidatorParameters.jurisdiction;
    this.timeout = instanceValidatorParameters.timeout;
    this.resourceIdRule = instanceValidatorParameters.resourceIdRule;
    this.maxValidationMessages = instanceValidatorParameters.getMaxValidationMessages();
    this.codeSystemValidationSizeLimit = instanceValidatorParameters.codeSystemValidationSizeLimit;
    this.displayWarnings = instanceValidatorParameters.displayWarnings;
  }

  /**
   * When a reference that hasn't been resolved looks like a RESTful reference (e.g. Patient/123), take the resource
   * type from the URL as given, and check it against the allowed target types and profiles.
   * <p>
   * This does NOT stop the validator trying to resolve references, or reporting the ones it can't resolve
   * (REFERENCE_REF_CANTRESOLVE). Whether a reference has to exist is decided by the reference policy - the
   * IValidationPolicyAdvisor. The CLI (ValidationService) ignores external references unless -check-references is
   * used, but a ValidationEngine or InstanceValidator set up directly checks them all unless it is given a policy
   * advisor that says otherwise, e.g. new BasePolicyAdvisorForFullValidation(ReferenceValidationPolicy.IGNORE, null)
   * (see core#2666)
   */
  @JsonProperty("assumeValidRestReferences")
  @SerializedName("assumeValidRestReferences")
  private boolean assumeValidRestReferences = false;

  @SerializedName("assumeValidRestReferences")
  @JsonProperty("assumeValidRestReferences")
  public boolean isAssumeValidRestReferences() {
    return assumeValidRestReferences;
  }

  @SerializedName("assumeValidRestReferences")
  @JsonProperty("assumeValidRestReferences")
  public InstanceValidatorParameters setAssumeValidRestReferences(boolean assumeValidRestReferences) {
    this.assumeValidRestReferences = assumeValidRestReferences;
    return this;
  }

  @JsonProperty("hintAboutNonMustSupport")
  @SerializedName("hintAboutNonMustSupport")
  private boolean hintAboutNonMustSupport = false;

  @SerializedName("hintAboutNonMustSupport")
  @JsonProperty("hintAboutNonMustSupport")
  public boolean isHintAboutNonMustSupport() {
    return hintAboutNonMustSupport;
  }

  @SerializedName("hintAboutNonMustSupport")
  @JsonProperty("hintAboutNonMustSupport")
  public InstanceValidatorParameters setHintAboutNonMustSupport(boolean hintAboutNonMustSupport) {
    this.hintAboutNonMustSupport = hintAboutNonMustSupport;
    return this;
  }

  @JsonProperty("htmlOutput")
  @SerializedName("htmlOutput")
  private
  String htmlOutput = null;

  @SerializedName("htmlOutput")
  @JsonProperty("htmlOutput")
  public String getHtmlOutput() {
    return htmlOutput;
  }

  @SerializedName("htmlOutput")
  @JsonProperty("htmlOutput")
  public InstanceValidatorParameters setHtmlOutput(String htmlOutput) {
    this.htmlOutput = htmlOutput;
    return this;
  }

  @JsonProperty("outputStyle")
  @SerializedName("outputStyle")
  private
  String outputStyle = null;

  @SerializedName("outputStyle")
  @JsonProperty("outputStyle")
  public String getOutputStyle() {
    return outputStyle;
  }

  @SerializedName("outputStyle")
  @JsonProperty("outputStyle")
  public InstanceValidatorParameters setOutputStyle(String outputStyle) {
    this.outputStyle = outputStyle;
    return this;
  }

  @JsonProperty("extensions")
  @SerializedName("extensions")
  private List<String> extensions = new ArrayList<String>();

  @SerializedName("extensions")
  @JsonProperty("extensions")
  public List<String> getExtensions() {
    return extensions;
  }

  @SerializedName("extensions")
  @JsonProperty("extensions")
  public InstanceValidatorParameters setExtensions(List<String> extensions) {
    this.extensions = extensions;
    return this;
  }

  public InstanceValidatorParameters addExtension(String extension) {
    this.extensions.add(extension);
    return this;
  }

  /**
   * Use contexts that apply to this validation, each as a code=value pair - see
   * {@link org.hl7.fhir.validation.service.utils.UsageContextUtilities}. Held as written rather than
   * as UsageContext so that this object stays JSON round-trippable.
   */
  @JsonProperty("usages")
  @SerializedName("usages")
  private List<String> usages = new ArrayList<String>();

  @SerializedName("usages")
  @JsonProperty("usages")
  public List<String> getUsages() {
    return usages;
  }

  @SerializedName("usages")
  @JsonProperty("usages")
  public InstanceValidatorParameters setUsages(List<String> usages) {
    this.usages = usages;
    return this;
  }

  public InstanceValidatorParameters addUsage(String usage) {
    this.usages.add(usage);
    return this;
  }

  /**
   * Launch contexts to make available to Questionnaire processing, each as a name:reference pair -
   * see {@link org.hl7.fhir.validation.service.utils.LaunchContextUtilities}. Held as written, both
   * so that this object stays JSON round-trippable and because whether a reference resolves is
   * settled where it is used, not here.
   */
  @JsonProperty("launchContexts")
  @SerializedName("launchContexts")
  private List<String> launchContexts = new ArrayList<String>();

  @SerializedName("launchContexts")
  @JsonProperty("launchContexts")
  public List<String> getLaunchContexts() {
    return launchContexts;
  }

  @SerializedName("launchContexts")
  @JsonProperty("launchContexts")
  public InstanceValidatorParameters setLaunchContexts(List<String> launchContexts) {
    this.launchContexts = launchContexts;
    return this;
  }

  public InstanceValidatorParameters addLaunchContext(String launchContext) {
    this.launchContexts.add(launchContext);
    return this;
  }

  @JsonProperty("wantInvariantsInMessages")
  @SerializedName("wantInvariantsInMessages")
  private boolean wantInvariantsInMessages = false;

  @JsonProperty("enforceAggregationOutsideBundles")
  @SerializedName("enforceAggregationOutsideBundles")
  @Getter @Setter private Boolean enforceAggregationOutsideBundles = null;
  
  @SerializedName("wantInvariantsInMessages")
  @JsonProperty("wantInvariantsInMessages")
  public boolean isWantInvariantsInMessages() {
    return wantInvariantsInMessages;
  }

  @SerializedName("wantInvariantsInMessages")
  @JsonProperty("wantInvariantsInMessages")
  public InstanceValidatorParameters setWantInvariantsInMessages(boolean wantInvariantsInMessages) {
    this.wantInvariantsInMessages = wantInvariantsInMessages;
    return this;
  }

  @JsonProperty("noInvariants")
  @SerializedName("noInvariants")
  private boolean noInvariants = false;

  @SerializedName("noInvariants")
  @JsonProperty("noInvariants")
  public boolean isNoInvariants() {
    return noInvariants;
  }

  @SerializedName("noInvariants")
  @JsonProperty("noInvariants")
  public InstanceValidatorParameters setNoInvariants(boolean noInvariants) {
    this.noInvariants = noInvariants;
    return this;
  }

  @JsonProperty("questionnaire")
  @SerializedName("questionnaire")
  private QuestionnaireMode questionnaireMode = QuestionnaireMode.CHECK;

  @SerializedName("questionnaire")
  @JsonProperty("questionnaire")
  public QuestionnaireMode getQuestionnaireMode() {
    return questionnaireMode;
  }

  @SerializedName("questionnaire")
  @JsonProperty("questionnaire")
  public InstanceValidatorParameters setQuestionnaireMode(QuestionnaireMode questionnaireMode) {
    this.questionnaireMode = questionnaireMode;
    return this;
  }

  @JsonProperty("unknownCodeSystemsCauseErrors")
  @SerializedName("unknownCodeSystemsCauseErrors")
  private boolean unknownCodeSystemsCauseErrors;

  @JsonProperty("level")
  @SerializedName("level")
  private ValidationLevel level = ValidationLevel.HINTS;

  @JsonProperty("bestPracticeLevel")
  @SerializedName("bestPracticeLevel")
  private BestPracticeWarningLevel bestPracticeLevel = BestPracticeWarningLevel.Warning;

  @JsonProperty("forPublication")
  @SerializedName("forPublication")
  private boolean forPublication = false;

  @JsonProperty("htmlInMarkdownCheck")
  @SerializedName("htmlInMarkdownCheck")
  private HtmlInMarkdownCheck htmlInMarkdownCheck = HtmlInMarkdownCheck.WARNING;

  @JsonProperty("noUnicodeBiDiControlChars")
  @SerializedName("noUnicodeBiDiControlChars")
  private boolean noUnicodeBiDiControlChars = false;

  @JsonProperty("crumbTrails")
  @SerializedName("crumbTrails")
  private boolean crumbTrails = false;

  @JsonProperty("showMessageIds")
  @SerializedName("showMessageIds")
  private boolean showMessageIds = false;

  @JsonProperty("allowExampleUrls")
  @SerializedName("allowExampleUrls")
  private boolean allowExampleUrls = false;

  @JsonProperty("showMessagesFromReferences")
  @SerializedName("showMessagesFromReferences")
  private boolean showMessagesFromReferences = false;

  @JsonProperty("securityChecks")
  @SerializedName("securityChecks")
  private boolean securityChecks = false;

  @JsonProperty("noExperimentalContent")
  @SerializedName("noExperimentalContent")
  private boolean noExperimentalContent;

  /**
   * Whether a wrong display is a warning rather than an error, for this validation; null (the default) leaves it to the
   * ValidationEngine's own setting (-display-issues-are-warnings)
   */
  @JsonProperty("displayWarnings")
  @SerializedName("displayWarnings")
  private Boolean displayWarnings;

  @JsonProperty("showTerminologyRouting")
  @SerializedName("showTerminologyRouting")
  private boolean showTerminologyRouting = false;

  @JsonProperty("expansionParameters")
  @SerializedName("expansionParameters")
  private String expansionParameters;

  @JsonProperty("profiles")
  @SerializedName("profiles")
  private List<String> profiles = new ArrayList<String>();

  @SerializedName("displayWarnings")
  @JsonProperty("displayWarnings")
  public Boolean getDisplayWarnings() {
    return displayWarnings;
  }

  @SerializedName("displayWarnings")
  @JsonProperty("displayWarnings")
  public InstanceValidatorParameters setDisplayWarnings(Boolean displayWarnings) {
    this.displayWarnings = displayWarnings;
    return this;
  }

  @SerializedName("unknownCodeSystemsCauseErrors")
  @JsonProperty("unknownCodeSystemsCauseErrors")
  public boolean isUnknownCodeSystemsCauseErrors() {
    return unknownCodeSystemsCauseErrors;
  }

  @SerializedName("unknownCodeSystemsCauseErrors")
  @JsonProperty("unknownCodeSystemsCauseErrors")
  public InstanceValidatorParameters setUnknownCodeSystemsCauseErrors(boolean unknownCodeSystemsCauseErrors) {
    this.unknownCodeSystemsCauseErrors = unknownCodeSystemsCauseErrors;
    return this;
  }

  @SerializedName("level")
  @JsonProperty("level")
  public ValidationLevel getLevel() {
    return level;
  }

  @SerializedName("level")
  @JsonProperty("level")
  public InstanceValidatorParameters setLevel(ValidationLevel level) {
    this.level = level;
    return this;
  }

  @SerializedName("bestPracticeLevel")
  @JsonProperty("bestPracticeLevel")
  public BestPracticeWarningLevel getBestPracticeLevel() {
    return bestPracticeLevel;
  }

  @SerializedName("bestPracticeLevel")
  @JsonProperty("bestPracticeLevel")
  public InstanceValidatorParameters setBestPracticeLevel(BestPracticeWarningLevel bestPracticeLevel) {
    this.bestPracticeLevel = bestPracticeLevel;
    return this;
  }

  public boolean isForPublication() {
    return forPublication;
  }

  public InstanceValidatorParameters setForPublication(boolean forPublication) {
    this.forPublication = forPublication;
    return this;
  }

  @SerializedName("htmlInMarkdownCheck")
  @JsonProperty("htmlInMarkdownCheck")
  public HtmlInMarkdownCheck getHtmlInMarkdownCheck() {
    return htmlInMarkdownCheck;
  }

  @SerializedName("htmlInMarkdownCheck")
  @JsonProperty("htmlInMarkdownCheck")
  public InstanceValidatorParameters setHtmlInMarkdownCheck(HtmlInMarkdownCheck htmlInMarkdownCheck) {
    this.htmlInMarkdownCheck = htmlInMarkdownCheck;
    return this;
  }

  @SerializedName("noUnicodeBiDiControlChars")
  @JsonProperty("noUnicodeBiDiControlChars")
  public boolean isNoUnicodeBiDiControlChars() {
    return noUnicodeBiDiControlChars;
  }

  @SerializedName("noUnicodeBiDiControlChars")
  @JsonProperty("noUnicodeBiDiControlChars")
  public InstanceValidatorParameters setNoUnicodeBiDiControlChars(boolean noUnicodeBiDiControlChars) {
    this.noUnicodeBiDiControlChars = noUnicodeBiDiControlChars;
    return this;
  }

  public boolean isCrumbTrails() {
    return crumbTrails;
  }

  public InstanceValidatorParameters setCrumbTrails(boolean crumbTrails) {
    this.crumbTrails = crumbTrails;
    return this;
  }

  public boolean isShowMessageIds() {
    return showMessageIds;
  }

  public InstanceValidatorParameters setShowMessageIds(boolean showMessageIds) {
    this.showMessageIds = showMessageIds;
    return this;
  }

  public boolean isAllowExampleUrls() {
    return allowExampleUrls;
  }

  public InstanceValidatorParameters setAllowExampleUrls(boolean allowExampleUrls) {
    this.allowExampleUrls = allowExampleUrls;
    return this;
  }

  @SerializedName("showMessagesFromReferences")
  @JsonProperty("showMessagesFromReferences")
  public boolean isShowMessagesFromReferences() {
    return showMessagesFromReferences;
  }

  @SerializedName("showMessagesFromReferences")
  @JsonProperty("showMessagesFromReferences")
  public InstanceValidatorParameters setShowMessagesFromReferences(boolean showMessagesFromReferences) {
    this.showMessagesFromReferences = showMessagesFromReferences;
    return this;
  }

  @SerializedName("securityChecks")
  @JsonProperty("securityChecks")
  public boolean isSecurityChecks() {
    return securityChecks;
  }

  @SerializedName("securityChecks")
  @JsonProperty("securityChecks")
  public InstanceValidatorParameters setSecurityChecks(boolean securityChecks) {
    this.securityChecks = securityChecks;
    return this;
  }

  @SerializedName("noExperimentalContent")
  @JsonProperty("noExperimentalContent")
  public boolean isNoExperimentalContent() {
    return noExperimentalContent;
  }

  @SerializedName("noExperimentalContent")
  @JsonProperty("noExperimentalContent")
  public InstanceValidatorParameters setNoExperimentalContent(boolean noExperimentalContent) {
    this.noExperimentalContent = noExperimentalContent;
    return this;
  }

  public boolean isShowTerminologyRouting() {
    return showTerminologyRouting;
  }

  public InstanceValidatorParameters setShowTerminologyRouting(boolean showTerminologyRouting) {
    this.showTerminologyRouting = showTerminologyRouting;
    return this;
  }

  @SerializedName("expansionParameters")
  @JsonProperty("expansionParameters")
  public String getExpansionParameters() {
    return expansionParameters;
  }

  @SerializedName("expansionParameters")
  @JsonProperty("expansionParameters")
  public InstanceValidatorParameters setExpansionParameters(String expansionParameters) {
    this.expansionParameters = expansionParameters;
    return this;
  }

  @SerializedName("profiles")
  @JsonProperty("profiles")
  public List<String> getProfiles() {
    return profiles;
  }

  @SerializedName("profiles")
  @JsonProperty("profiles")
  public InstanceValidatorParameters setProfiles(List<String> profiles) {
    this.profiles = profiles;
    return this;
  }

  public InstanceValidatorParameters addProfile(String profile) {
    if (this.profiles == null) {
      this.profiles = new ArrayList<>();
    }
    this.profiles.add(profile);
    return this;
  }

  @JsonProperty("doImplicitFHIRPathStringConversion")
  @SerializedName("doImplicitFHIRPathStringConversion")
  private
  boolean doImplicitFHIRPathStringConversion = false;

  @JsonProperty("fhirPathTypesCaseInsensitive")
  @SerializedName("fhirPathTypesCaseInsensitive")
  private
  boolean fhirPathTypesCaseInsensitive = false;

  @SerializedName("doImplicitFHIRPathStringConversion")
  @JsonProperty("doImplicitFHIRPathStringConversion")
  public boolean isDoImplicitFHIRPathStringConversion() {
    return doImplicitFHIRPathStringConversion;
  }

  @SerializedName("fhirPathTypesCaseInsensitive")
  @JsonProperty("fhirPathTypesCaseInsensitive")
  public boolean isFhirPathTypesCaseInsensitive() {
    return fhirPathTypesCaseInsensitive;
  }

  @SerializedName("doImplicitFHIRPathStringConversion")
  @JsonProperty("doImplicitFHIRPathStringConversion")
  public InstanceValidatorParameters setDoImplicitFHIRPathStringConversion(boolean doImplicitFHIRPathStringConversion) {
    this.doImplicitFHIRPathStringConversion = doImplicitFHIRPathStringConversion;
    return this;
  }

  @SerializedName("fhirPathTypesCaseInsensitive")
  @JsonProperty("fhirPathTypesCaseInsensitive")
  public InstanceValidatorParameters setFhirPathTypesCaseInsensitive(boolean fhirPathTypesCaseInsensitive) {
    this.fhirPathTypesCaseInsensitive = fhirPathTypesCaseInsensitive;
    return this;
  }

  @JsonProperty("allowDoubleQuotesInFHIRPath")
  @SerializedName("allowDoubleQuotesInFHIRPath")
  private
  boolean allowDoubleQuotesInFHIRPath = false;

  @SerializedName("allowDoubleQuotesInFHIRPath")
  @JsonProperty("allowDoubleQuotesInFHIRPath")
  public boolean isAllowDoubleQuotesInFHIRPath() {
    return allowDoubleQuotesInFHIRPath;
  }

  @SerializedName("allowDoubleQuotesInFHIRPath")
  @JsonProperty("allowDoubleQuotesInFHIRPath")
  public InstanceValidatorParameters setAllowDoubleQuotesInFHIRPath(boolean allowDoubleQuotesInFHIRPath) {
    this.allowDoubleQuotesInFHIRPath = allowDoubleQuotesInFHIRPath;
    return this;
  }

  @Deprecated
  @JsonProperty("checkIPSCodes")
  @SerializedName("checkIPSCodes")
  private
  boolean checkIPSCodes;

  @Deprecated
  @SerializedName("checkIPSCodes")
  @JsonProperty("checkIPSCodes")
  public boolean isCheckIPSCodes() {
    return checkIPSCodes;
  }

  @Deprecated
  @SerializedName("checkIPSCodes")
  @JsonProperty("checkIPSCodes")
  public InstanceValidatorParameters setCheckIPSCodes(boolean checkIPSCodes) {
    this.checkIPSCodes = checkIPSCodes;
    return this;
  }
  @JsonProperty("bundleValidationRules")
  @SerializedName("bundleValidationRules")
  private
  List<BundleValidationRule> bundleValidationRules = new ArrayList<>();

  @SerializedName("bundleValidationRules")
  @JsonProperty("bundleValidationRules")
  public List<BundleValidationRule> getBundleValidationRules() {
    return bundleValidationRules;
  }

  @SerializedName("bundleValidationRules")
  @JsonProperty("bundleValidationRules")
  public InstanceValidatorParameters setBundleValidationRules(List<BundleValidationRule> bundleValidationRules) {
    this.bundleValidationRules = bundleValidationRules;
    return this;
  }

  public InstanceValidatorParameters addBundleValidationRule(BundleValidationRule bundleValidationRule) {
    this.bundleValidationRules.add(bundleValidationRule);
    return this;
  }

  @JsonProperty("jurisdiction")
  @SerializedName("jurisdiction")
  private
  String jurisdiction = org.hl7.fhir.r5.terminologies.JurisdictionUtilities.getJurisdictionFromLocale(java.util.Locale.getDefault().getCountry());

  @SerializedName("jurisdiction")
  @JsonProperty("jurisdiction")
  public String getJurisdiction() {
    return jurisdiction;
  }

  @SerializedName("jurisdiction")
  @JsonProperty("jurisdiction")
  public InstanceValidatorParameters setJurisdiction(String jurisdiction) {
    this.jurisdiction = jurisdiction;
    return this;
  }

  @JsonProperty("maxValidationMessages")
  @SerializedName("maxValidationMessages")
  private
  ValidatorMaxMessages maxValidationMessages = null;

  @SerializedName("maxValidationMessages")
  @JsonProperty("maxValidationMessages")
  public ValidatorMaxMessages getMaxValidationMessages() {
    return maxValidationMessages;
  }

  @SerializedName("maxValidationMessages")
  @JsonProperty("maxValidationMessages")
  public InstanceValidatorParameters setMaxValidationMessages(ValidatorMaxMessages maxValidationMessages) {
    this.maxValidationMessages = maxValidationMessages;
    return this;
  }

  @JsonProperty("codeSystemValidationSizeLimit")
  @SerializedName("codeSystemValidationSizeLimit")
  private int codeSystemValidationSizeLimit = ValidatorSettings.DEFAULT_CODESYSTEM_VALIDATION_SIZE_LIMIT;

  @SerializedName("codeSystemValidationSizeLimit")
  @JsonProperty("codeSystemValidationSizeLimit")
  public int getCodeSystemValidationSizeLimit() {
    return codeSystemValidationSizeLimit;
  }

  @SerializedName("codeSystemValidationSizeLimit")
  @JsonProperty("codeSystemValidationSizeLimit")
  public InstanceValidatorParameters setCodeSystemValidationSizeLimit(int codeSystemValidationSizeLimit) {
    this.codeSystemValidationSizeLimit = codeSystemValidationSizeLimit;
    return this;
  }

  @SerializedName("timeout")
  @JsonProperty("timeout")
  @Getter
  private ValidationTimeout timeout = null;

  @SerializedName("timeout")
  @JsonProperty("timeout")
  public InstanceValidatorParameters setTimeout(ValidationTimeout timeout) {
    this.timeout = timeout;
    return this;
  }

  /**
   * @deprecated checkDisplay never had any effect. It's accepted (and ignored) when parameters are read, so
   * existing clients don't break, but it is never written, and will be removed
   */
  @Deprecated
  @JsonProperty(value = "checkDisplay", access = JsonProperty.Access.WRITE_ONLY)
  public InstanceValidatorParameters setCheckDisplay(org.hl7.fhir.services.validation.constants.CheckDisplayOption checkDisplay) {
    return this;
  }

  @JsonProperty("resourceIdRule")
  @SerializedName("resourceIdRule")
  private IdStatus resourceIdRule = null;

  @SerializedName("resourceIdRule")
  @JsonProperty("resourceIdRule")
  public IdStatus getResourceIdRule() {
    return resourceIdRule;
  }

  @SerializedName("resourceIdRule")
  @JsonProperty("resourceIdRule")
  public InstanceValidatorParameters setResourceIdRule(IdStatus resourceIdRule) {
    this.resourceIdRule = resourceIdRule;
    return this;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (o == null || getClass() != o.getClass()) return false;
    InstanceValidatorParameters that = (InstanceValidatorParameters) o;
    return assumeValidRestReferences == that.assumeValidRestReferences
      && hintAboutNonMustSupport == that.hintAboutNonMustSupport
      && wantInvariantsInMessages == that.wantInvariantsInMessages
      && noInvariants == that.noInvariants
      && unknownCodeSystemsCauseErrors == that.unknownCodeSystemsCauseErrors
      && forPublication == that.forPublication
      && noUnicodeBiDiControlChars == that.noUnicodeBiDiControlChars
      && crumbTrails == that.crumbTrails
      && showMessageIds == that.showMessageIds
      && allowExampleUrls == that.allowExampleUrls
      && showMessagesFromReferences == that.showMessagesFromReferences
      && securityChecks == that.securityChecks
      && noExperimentalContent == that.noExperimentalContent
      && showTerminologyRouting == that.showTerminologyRouting
      && doImplicitFHIRPathStringConversion == that.doImplicitFHIRPathStringConversion
      && fhirPathTypesCaseInsensitive == that.fhirPathTypesCaseInsensitive
      && allowDoubleQuotesInFHIRPath == that.allowDoubleQuotesInFHIRPath
      && Objects.equals(htmlOutput, that.htmlOutput)
      && Objects.equals(outputStyle, that.outputStyle)
      && Objects.equals(extensions, that.extensions)
      && Objects.equals(usages, that.usages)
      && Objects.equals(launchContexts, that.launchContexts)
      && Objects.equals(questionnaireMode, that.questionnaireMode)
      && Objects.equals(level, that.level)
      && Objects.equals(bestPracticeLevel, that.bestPracticeLevel)
      && Objects.equals(htmlInMarkdownCheck, that.htmlInMarkdownCheck)
      && Objects.equals(expansionParameters, that.expansionParameters)
      && Objects.equals(profiles, that.profiles)
      && Objects.equals(bundleValidationRules, that.bundleValidationRules)
      && Objects.equals(jurisdiction, that.jurisdiction)
      && timeout == that.timeout
      && Objects.equals(resourceIdRule, that.resourceIdRule)
      && Objects.equals(maxValidationMessages, that.maxValidationMessages)
      && codeSystemValidationSizeLimit == that.codeSystemValidationSizeLimit
      && Objects.equals(displayWarnings, that.displayWarnings);
  }

  @Override
  public int hashCode() {
    return Objects.hash(assumeValidRestReferences, hintAboutNonMustSupport, htmlOutput, outputStyle, extensions, wantInvariantsInMessages, noInvariants, questionnaireMode, unknownCodeSystemsCauseErrors, level, bestPracticeLevel, forPublication, htmlInMarkdownCheck, noUnicodeBiDiControlChars, crumbTrails, showMessageIds, allowExampleUrls, showMessagesFromReferences, securityChecks, noExperimentalContent, showTerminologyRouting, expansionParameters, profiles, doImplicitFHIRPathStringConversion, fhirPathTypesCaseInsensitive, allowDoubleQuotesInFHIRPath, bundleValidationRules, jurisdiction, usages, launchContexts, timeout, resourceIdRule,maxValidationMessages, codeSystemValidationSizeLimit, displayWarnings);
  }

  @Override
  public String toString() {
    return "InstanceValidatorParameters{" +
      "assumeValidRestReferences=" + assumeValidRestReferences +
      ", hintAboutNonMustSupport=" + hintAboutNonMustSupport +
      ", htmlOutput='" + htmlOutput + '\'' +
      ", outputStyle='" + outputStyle + '\'' +
      ", extensions=" + extensions +
      ", usages=" + usages +
      ", launchContexts=" + launchContexts +
      ", wantInvariantsInMessages=" + wantInvariantsInMessages +
      ", noInvariants=" + noInvariants +
      ", questionnaireMode=" + questionnaireMode +
      ", unknownCodeSystemsCauseErrors=" + unknownCodeSystemsCauseErrors +
      ", level=" + level +
      ", bestPracticeLevel=" + bestPracticeLevel +
      ", forPublication=" + forPublication +
      ", htmlInMarkdownCheck=" + htmlInMarkdownCheck +
      ", noUnicodeBiDiControlChars=" + noUnicodeBiDiControlChars +
      ", crumbTrails=" + crumbTrails +
      ", showMessageIds=" + showMessageIds +
      ", allowExampleUrls=" + allowExampleUrls +
      ", showMessagesFromReferences=" + showMessagesFromReferences +
      ", securityChecks=" + securityChecks +
      ", noExperimentalContent=" + noExperimentalContent +
      ", showTerminologyRouting=" + showTerminologyRouting +
      ", expansionParameters='" + expansionParameters + '\'' +
      ", profiles=" + profiles +
      ", doImplicitFHIRPathStringConversion=" + doImplicitFHIRPathStringConversion +
      ", fhirPathTypesCaseInsensitive=" + fhirPathTypesCaseInsensitive +
      ", allowDoubleQuotesInFHIRPath=" + allowDoubleQuotesInFHIRPath +
      ", bundleValidationRules=" + bundleValidationRules +
      ", jurisdiction='" + jurisdiction + '\'' +
      ", timeout=" + timeout +
      ", resourceIdRule=" + resourceIdRule +
      ", maxValidationMessages=" + maxValidationMessages +
      ", codeSystemValidationSizeLimit=" + codeSystemValidationSizeLimit +
      ", displayWarnings=" + displayWarnings +
      '}';
  }
}
