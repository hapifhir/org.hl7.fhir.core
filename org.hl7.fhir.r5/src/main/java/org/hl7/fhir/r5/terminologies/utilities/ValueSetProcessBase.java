package org.hl7.fhir.r5.terminologies.utilities;

import lombok.Getter;
import lombok.Setter;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.TerminologyServiceException;
import org.hl7.fhir.r5.context.BaseWorkerContext;
import org.hl7.fhir.r5.context.ContextUtilities;
import org.hl7.fhir.r5.context.IWorkerContext;
import org.hl7.fhir.r5.extensions.ExtensionDefinitions;
import org.hl7.fhir.r5.extensions.ExtensionUtilities;
import org.hl7.fhir.r5.model.BooleanType;
import org.hl7.fhir.r5.model.CanonicalResource;
import org.hl7.fhir.r5.model.CanonicalType;
import org.hl7.fhir.r5.model.CodeSystem;
import org.hl7.fhir.r5.model.DataType;
import org.hl7.fhir.r5.model.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.r5.model.Extension;
import org.hl7.fhir.r5.model.OperationOutcome.IssueType;
import org.hl7.fhir.r5.model.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.r5.model.Parameters;
import org.hl7.fhir.r5.model.Parameters.ParametersParameterComponent;
import org.hl7.fhir.r5.model.StringType;
import org.hl7.fhir.r5.model.UriType;
import org.hl7.fhir.r5.model.UrlType;
import org.hl7.fhir.r5.model.ValueSet;
import org.hl7.fhir.r5.model.ValueSet.ConceptSetComponent;
import org.hl7.fhir.r5.model.ValueSet.ValueSetExpansionComponent;
import org.hl7.fhir.r5.terminologies.expansion.OperationIsTooCostly;
import org.hl7.fhir.r5.terminologies.expansion.ValueSetExpansionOutcome;
import org.hl7.fhir.r5.terminologies.validation.VSCheckerException;
import org.hl7.fhir.r5.utils.DependencyStatus;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.regex.RegexTimeout;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;


public class ValueSetProcessBase {

  public class UnknownValueSetException extends FHIRException {

    protected UnknownValueSetException() {
      super();
    }

    protected UnknownValueSetException(String message, Throwable cause) {
      super(message, cause);
    }

    protected UnknownValueSetException(String message) {
      super(message);
    }

    protected UnknownValueSetException(Throwable cause) {
      super(cause);
    }
  }

  public static class TerminologyOperationDetails {

    private List<String> supplements;

    public TerminologyOperationDetails(List<String> supplements) {
      super();
      this.supplements = supplements;
    }

    public void seeSupplement(CodeSystem supp) {
      supplements.remove(supp.getUrl());
      supplements.remove(supp.getVersionedUrl());
    }
  }
  
  public enum OpIssueCode {
    NotInVS, ThisNotInVS, InvalidCode, Display, DisplayComment, NotFound, CodeRule, VSProcessing, InferFailed,
    StatusCheck, InvalidData, CodeComment, VersionError, CacheIdUnknown, TooCostly, NotSupported, BusinessRule;

    public String toCode() {
      switch (this) {
      case CacheIdUnknown: return "cache-id-unknown";
      case CodeRule: return "code-rule";
      case Display: return "invalid-display";
      case DisplayComment: return "display-comment";
      case InferFailed: return "cannot-infer";
      case InvalidCode: return "invalid-code";
      case NotFound: return "not-found";
        case NotInVS: return "not-in-vs";
      case InvalidData: return "invalid-data";
      case StatusCheck: return "status-check";
      case ThisNotInVS: return "this-code-not-in-vs";
      case VSProcessing: return "vs-invalid";
      case CodeComment: return "code-comment";
      case VersionError: return "version-error";
      case TooCostly: return "too-costly";
      case NotSupported: return "not-supported";
      case BusinessRule: return "business-rule";
      default:
        return "??";      
      }
    }
  }
  protected BaseWorkerContext context;
  private ContextUtilities cu;
  protected TerminologyOperationContext opContext;
  protected List<String> requiredSupplements = new ArrayList<>();
  protected List<String> usedSupplements = new ArrayList<>();
  protected List<String> allErrors = new ArrayList<>();
  // the supplements found with the url of a code system the operation looked up (see noteSupplementsWithCodeSystemUrl)
  protected Set<String> sameUrlSupplements = new LinkedHashSet<>();
  private Set<String> sameUrlSupplementsChecked = new LinkedHashSet<>();
  @Getter @Setter private CanonicalResource externalSource;

  protected ValueSetProcessBase(BaseWorkerContext context, TerminologyOperationContext opContext) {
    super();
    this.context = context;
    this.opContext = opContext;
  }

  public static class AlternateCodesProcessingRules {
    private boolean all;
    private List<String> uses = new ArrayList<>();
    
    public AlternateCodesProcessingRules(boolean b) {
      all = b;
    }

    private void seeParameter(DataType value) {
      if (value != null) {
        if (value instanceof BooleanType) {
          all = ((BooleanType) value).booleanValue();
          uses.clear();
        } else if (value.isPrimitive()) {
          String s = value.primitiveValue();
          if (!Utilities.noString(s)) {
            uses.add(s);
          }
        }
      }
    }

    public void seeParameters(Parameters pp) {
      for (ParametersParameterComponent p : pp.getParameter()) {
        String name = p.getName();
        if ("includeAlternateCodes".equals(name)) {
          DataType value = p.getValue();
          seeParameter(value);
        }
      }
    }

    public void seeValueSet(ValueSet vs) {
      if (vs != null) {
        for (Extension ext : vs.getCompose().getExtension()) {
          if (Utilities.existsInList(ext.getUrl(), ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, ExtensionDefinitions.EXT_VS_EXP_PARAM_OLD)) {
            String name = ext.getExtensionString("name");
            Extension value = ext.getExtensionByUrl("value");
            if ("includeAlternateCodes".equals(name) && value != null && value.hasValue()) {
              seeParameter(value.getValue());
            }
          }
        }
      }
    }

    public boolean passes(List<Extension> extensions) {
      if (all) {
        return true;
      }

      for (Extension ext : extensions) {
        if (ExtensionDefinitions.EXT_CS_ALTERNATE_USE.equals(ext.getUrl())) {
          if (ext.hasValueCoding() && Utilities.existsInList(ext.getValueCoding().getCode(), uses)) {
            return true;
          }
        }
      }
      return false;
    }
  }

  protected List<OperationOutcomeIssueComponent> makeIssue(IssueSeverity level, IssueType type, String location, String message, OpIssueCode code, String server, String msgId) {
    OperationOutcomeIssueComponent result = new OperationOutcomeIssueComponent();
    switch (level) {
    case ERROR:
      result.setSeverity(org.hl7.fhir.r5.model.OperationOutcome.IssueSeverity.ERROR);
      break;
    case FATAL:
      result.setSeverity(org.hl7.fhir.r5.model.OperationOutcome.IssueSeverity.FATAL);
      break;
    case INFORMATION:
      result.setSeverity(org.hl7.fhir.r5.model.OperationOutcome.IssueSeverity.INFORMATION);
      break;
    case WARNING:
      result.setSeverity(org.hl7.fhir.r5.model.OperationOutcome.IssueSeverity.WARNING);
      break;
    }
    result.setCode(type);
    if (location != null) {
      result.addExpression(location);
    }
    result.getDetails().setText(message);
    if (code != null) {
      result.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", code.toCode(), null);
    }
    if (server != null) {
      result.addExtension(ExtensionDefinitions.EXT_ISSUE_SERVER, new UrlType(server));
    }
    if (msgId != null) {      
      result.addExtension(ExtensionDefinitions.EXT_ISSUE_MSG_ID, new StringType(msgId));
    }
    ArrayList<OperationOutcomeIssueComponent> list = new ArrayList<>();
    list.add(result);
    return list;
  }
  
  /**
   * Whether the resource comes from a package whose draft resources aren't to be reported as draft
   * (ValidationOptions.suppressedDraftPackages). Only validation has the options that say so
   */
  protected boolean isDraftSuppressed(CanonicalResource resource) {
    return false;
  }

  /**
   * Whether the content being validated is an example, which can use experimental content without that being
   * reported (ValidationOptions.example). Only validation has the options that say so
   */
  protected boolean isExample() {
    return false;
  }

  /**
   * Only experimental content can depend on experimental content - though that doesn't matter when what depends on
   * it is deprecated, withdrawn or retired
   */
  private boolean experimentalCanDependOn(CanonicalResource source, DependencyStatus sourceStatus) {
    return source.getExperimental() || sourceStatus.isEnded();
  }

  /**
   * Reports that source depends on a resource whose status it shouldn't depend on (see DependencyStatus.canDependOn), at most
   * one issue for a resource: deprecated, withdrawn or retired first, then experimental, then draft.
   *
   * When the resource is the one in use itself (resource == source: the value set being validated against), what
   * depends on it is whatever is using it (externalSource), if that is known. A value set that is deprecated,
   * withdrawn or retired is reported unless that says otherwise; one that is draft or experimental is not reported.
   *
   * When it isn't known what depends on the resource at all, everything is reported
   */
  public void checkCanonical(List<OperationOutcomeIssueComponent> issues, String path, CanonicalResource resource, CanonicalResource source) {
    if (resource == null) {
      return;
    }
    boolean self = source == resource;
    CanonicalResource dependent = self || source == null ? this.externalSource : source;
    DependencyStatus status = DependencyStatus.of(resource);
    DependencyStatus dependentStatus = dependent == null ? null : DependencyStatus.of(dependent);
    boolean statusOk = dependentStatus == null ? status == DependencyStatus.ACTIVE : dependentStatus.canDependOn(status);

    if (status == DependencyStatus.DEPRECATED) {
      if (!statusOk) {
        addToIssues(issues, makeStatusIssue(path, "deprecated", I18nConstants.MSG_DEPRECATED, resource));
      }
    } else if (status == DependencyStatus.WITHDRAWN) {
      if (!statusOk) {
        addToIssues(issues, makeStatusIssue(path, "withdrawn", I18nConstants.MSG_WITHDRAWN, resource));
      }
    } else if (status == DependencyStatus.RETIRED) {
      if (!statusOk) {
        addToIssues(issues, makeStatusIssue(path, "retired", I18nConstants.MSG_RETIRED, resource));
      }
    } else if (self) {
      // nothing is said about a draft or experimental value set that is the one in use
    } else if (dependent != null) {
      if (resource.getExperimental() && !isExample() && !experimentalCanDependOn(dependent, dependentStatus)) {
        addToIssues(issues, makeStatusIssue(path, "experimental", I18nConstants.MSG_EXPERIMENTAL, resource));
      } else if (!statusOk && !isDraftSuppressed(resource)) {
        addToIssues(issues, makeStatusIssue(path, "draft", I18nConstants.MSG_DRAFT_SRC_STATUS, resource, dependent));
      }
    } else {
      if (resource.getExperimental() && !isExample()) {
        addToIssues(issues, makeStatusIssue(path, "experimental", I18nConstants.MSG_EXPERIMENTAL, resource));
      } else if (status == DependencyStatus.DRAFT && !isDraftSuppressed(resource)) {
        addToIssues(issues, makeStatusIssue(path, "draft", I18nConstants.MSG_DRAFT, resource));
      }
    }
  }

  private List<OperationOutcomeIssueComponent> makeStatusIssue(String path, String id, String msg, CanonicalResource resource) {
    List<OperationOutcomeIssueComponent> iss = makeIssue(IssueSeverity.INFORMATION, IssueType.BUSINESSRULE, null,
      context.formatMessage(msg, resource.getVersionedUrl(), null, resource.fhirType()), OpIssueCode.StatusCheck, null, msg);

    // this is a testing hack - see TerminologyServiceTests
    iss.get(0).setUserData(UserDataNames.tx_status_msg_name, "warning-"+id);
    iss.get(0).setUserData(UserDataNames.tx_status_msg_value, new UriType(resource.getVersionedUrl()));
    ExtensionUtilities.setStringExtension(iss.get(0), ExtensionDefinitions.EXT_ISSUE_MSG_ID, msg);
    
    return iss;
  }

  private List<OperationOutcomeIssueComponent> makeStatusIssue(String path, String id, String msg, CanonicalResource resource, CanonicalResource source) {
    List<OperationOutcomeIssueComponent> iss = makeIssue(IssueSeverity.INFORMATION, IssueType.BUSINESSRULE, null,
      context.formatMessage(msg, resource.getVersionedUrl(), source.getVersionedUrl(), resource.fhirType(), source.hasStatus() ? source.getStatus().toCode() : "(no status)", source.fhirType()), OpIssueCode.StatusCheck, null, msg);

    // this is a testing hack - see TerminologyServiceTests
    iss.get(0).setUserData(UserDataNames.tx_status_msg_name, "warning-"+id);
    iss.get(0).setUserData(UserDataNames.tx_status_msg_value, new UriType(resource.getVersionedUrl()));
    ExtensionUtilities.setStringExtension(iss.get(0), ExtensionDefinitions.EXT_ISSUE_MSG_ID, msg);

    return iss;
  }
  
  private void addToIssues(List<OperationOutcomeIssueComponent> issues, List<OperationOutcomeIssueComponent> toAdd) {
    for (OperationOutcomeIssueComponent t : toAdd) {
      boolean found = false;
      for (OperationOutcomeIssueComponent i : issues) {
        if (i.getSeverity() == t.getSeverity() && i.getCode() == t.getCode() && i.getDetails().getText().equals(t.getDetails().getText())) { // ignore location
          found = true;
        }
      }
      if (!found) {
        issues.add(t);
      }
    }    
  }

  /**
   * As checkCanonical for issues, for an expansion: the value set being expanded (source) depends on resource, and
   * what is found goes in the expansion's parameters. The value set being expanded itself (resource == source) is
   * reported if it is deprecated, withdrawn or retired
   */
  public void checkCanonical(ValueSetExpansionComponent params, CanonicalResource resource, ValueSet source) {
    if (resource == null) {
      return;
    }
    boolean self = source == resource;
    DependencyStatus status = DependencyStatus.of(resource);
    DependencyStatus sourceStatus = self ? null : DependencyStatus.of(source);
    boolean statusOk = sourceStatus == null ? status == DependencyStatus.ACTIVE : sourceStatus.canDependOn(status);
    String name = null;
    if (status == DependencyStatus.DEPRECATED) {
      name = statusOk ? null : "warning-deprecated";
    } else if (status == DependencyStatus.WITHDRAWN) {
      name = statusOk ? null : "warning-withdrawn";
    } else if (status == DependencyStatus.RETIRED) {
      name = statusOk ? null : "warning-retired";
    } else if (self) {
      // nothing is said about a draft or experimental value set that is the one being expanded
    } else if (resource.getExperimental() && !experimentalCanDependOn(source, sourceStatus)) {
      name = "warning-experimental";
    } else if (!statusOk) {
      name = "warning-draft";
    }
    if (name != null && !params.hasParameterValue(name, resource.getVersionedUrl())) {
      params.addParameter(name, new UriType(resource.getVersionedUrl()));
    }
  }

  public TerminologyOperationContext getOpContext() {
    return opContext;
  }

                         
  public ContextUtilities getCu() {
    if (cu == null) {
      cu = new ContextUtilities(context);
    }
    return cu;
  }

  protected boolean versionsMatch(@Nonnull String system, @Nonnull String candidate, @Nonnull String criteria) {
    if (system == null || candidate == null || criteria == null) {
      return false;
    }
    CodeSystem cs = context.fetchCodeSystem(system, IWorkerContext.VersionResolutionRules.defaultRule());
    VersionAlgorithm va = cs == null ? VersionAlgorithm.Unknown : VersionAlgorithm.fromType(cs.getVersionAlgorithm());
    if (va == VersionAlgorithm.Unknown) {
      va = VersionAlgorithm.guessFormat(candidate);
    }
    switch (va) {
      case Unknown: return candidate.startsWith(criteria);
      case SemVer: return VersionUtilities.isSemVer(candidate, true) ? VersionUtilities.versionMatches(criteria, candidate) : false;
      case Integer: return candidate.equals(criteria);
      case Alpha: return candidate.startsWith(criteria);
      case Date:return candidate.startsWith(criteria);
      case Natural: return candidate.startsWith(criteria);
      default: return candidate.startsWith(criteria);
    }
  }

  /**
   * The concept a code names in a code system that isn't case sensitive, whatever the case the code
   * is written in (or null: the code system is case sensitive, or has no such code). A value set may
   * list a code, or name it in a filter, in another case than the code system has it, and a code
   * may be validated in another case: they are the same code (see the case suite in the tx ecosystem
   * tests, and FHIRsmith #434)
   */
  protected CodeSystem.ConceptDefinitionComponent findCodeAnyCase(CodeSystem cs, String code) {
    if (cs == null || code == null || cs.getCaseSensitive()) {
      return null;
    }
    return findCodeAnyCase(cs.getConcept(), code);
  }

  private CodeSystem.ConceptDefinitionComponent findCodeAnyCase(List<CodeSystem.ConceptDefinitionComponent> list, String code) {
    for (CodeSystem.ConceptDefinitionComponent cd : list) {
      if (code.equalsIgnoreCase(cd.getCode())) {
        return cd;
      }
      CodeSystem.ConceptDefinitionComponent res = findCodeAnyCase(cd.getConcept(), code);
      if (res != null) {
        return res;
      }
    }
    return null;
  }

  /**
   * The code as the code system has it, if the code system isn't case sensitive and has it in
   * another case; otherwise the code as given
   */
  protected String codeSystemForm(CodeSystem cs, String code) {
    CodeSystem.ConceptDefinitionComponent cd = findCodeAnyCase(cs, code);
    return cd == null ? code : cd.getCode();
  }

  protected FHIRException failWithIssue(IssueType type, OpIssueCode code, String path, String msgId, Object... params) {
    String msg = context.formatMessage(msgId, params);
    List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
    issues.addAll(makeIssue(IssueSeverity.ERROR, type, path, msg,  code, null, msgId));
    throw new VSCheckerException(msg, issues, TerminologyServiceErrorClass.PROCESSING);
  }

  /**
   * As failWithIssue, but for an error in the request itself (e.g. two different versions given
   * for the same code system): the operation fails as a whole - a server returns a 4xx with an
   * OperationOutcome - rather than reporting the code as not valid
   */
  protected FHIRException failWithRequestIssue(IssueType type, OpIssueCode code, String path, String msgId, Object... params) {
    String msg = context.formatMessage(msgId, params);
    List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
    issues.addAll(makeIssue(IssueSeverity.ERROR, type, path, msg,  code, null, msgId));
    throw new VSCheckerException(msg, issues, TerminologyServiceErrorClass.INTERNAL_ERROR);
  }

  /**
   * A regex filter whose value isn't a valid regex: the value set can't be expanded, and whether a
   * code is in it can't be decided. That's an error in the request - a server returns a 4xx with an
   * OperationOutcome - whatever the filter is on (the code, a property the code system defines, or
   * a built-in property), rather than the filter matching nothing. FHIRsmith does the same
   * (compileFilterRegex in tx/cs/cs-api.js)
   */
  protected void checkFilterRegex(ValueSet.ConceptSetFilterComponent fc, String path) {
    if (fc.getOp() == org.hl7.fhir.r5.model.Enumerations.FilterOperator.REGEX && fc.getValue() != null) {
      String error = RegexTimeout.syntaxError(fc.getValue());
      if (error != null) {
        throw failWithRequestIssue(IssueType.INVALID, OpIssueCode.VSProcessing, path, I18nConstants.INVALID_REGEX, fc.getValue(), error);
      }
    }
  }

  /**
   * A value set with implicit rules that aren't understood, or a modifier extension anywhere in it, can't be used:
   * the request is refused (a 4xx), with an issue that says where they are (see ModifierExtensionFinder)
   */
  protected void checkValueSetModifiers(ValueSet vs) {
    checkValueSetModifiers(vs, false);
  }

  /**
   * As checkValueSetModifiers(ValueSet), but when the compose isn't used (the stored expansion is the answer - see
   * storedExpansionIsTheAnswer - or the value set is an expansion already made), a modifier extension in the
   * compose doesn't matter: only one elsewhere does
   */
  protected void checkValueSetModifiers(ValueSet vs, boolean composeNotUsed) {
    if (vs != null) {
      // implicit rules apply to all of it, whether the compose is used or not
      String rules = ModifierExtensionFinder.unknownImplicitRules(vs);
      if (rules != null) {
        throw failWithRequestIssue(IssueType.BUSINESSRULE, OpIssueCode.VSProcessing, "ValueSet.implicitRules", I18nConstants.VALUESET_IMPLICIT_RULES_UNKNOWN, vs.getVersionedUrl(), rules);
      }
      ModifierExtensionFinder.Found f = ModifierExtensionFinder.find(vs);
      if (f != null && composeNotUsed && vs.hasCompose()) {
        // (rare: a copy without the compose, to look at the rest)
        ValueSet rest = vs.copy();
        rest.setCompose(null);
        f = ModifierExtensionFinder.find(rest);
      }
      if (f != null) {
        throw failWithRequestIssue(IssueType.BUSINESSRULE, OpIssueCode.VSProcessing, f.getPath(), I18nConstants.VALUESET_MODIFIER_EXTENSION_UNKNOWN, vs.getVersionedUrl(), f.getPath(), f.getUrls());
      }
    }
  }

  /** Whether the value set's compose has a modifier extension in it (none are understood, so the compose can't be used) */
  protected boolean composeHasModifier(ValueSet vs) {
    if (!vs.hasCompose() || ModifierExtensionFinder.find(vs) == null) {
      return false;
    }
    ValueSet compose = new ValueSet();
    compose.setCompose(vs.getCompose());
    return ModifierExtensionFinder.find(compose) != null;
  }

  /** adds each of the items that isn't in the list already, in order */
  protected static <T> void addAllDistinct(List<T> list, java.util.Collection<? extends T> items) {
    for (T item : items) {
      if (!list.contains(item)) {
        list.add(item);
      }
    }
  }

  /**
   * Whether a value set's stored expansion (ValueSet.expansion) is what the value set has in it - for expanding it,
   * and for checking a code is in it. The compose overrides the stored expansion: a stored expansion may have been
   * made from other code system versions, or just be wrong, and there's no telling without expanding the compose.
   * So it's used only when the compose can't be: there isn't one, it has a modifier extension (none are
   * understood), or a code system it includes, or a value set it imports, isn't available (not here, and there's no terminology server to ask)
   * (#2664). Whether it can answer a particular request is then StoredExpansionChecker's question
   *
   * @param expParams the parameters of the request (for the versions of imported value sets they pin). Can be null
   */
  protected boolean storedExpansionIsTheAnswer(ValueSet vs, boolean noServer, Parameters expParams) {
    if (!vs.hasExpansion()) {
      return false;
    }
    if (!vs.hasCompose() || composeHasModifier(vs)) {
      return true;
    }
    List<ConceptSetComponent> all = new ArrayList<>(vs.getCompose().getInclude());
    all.addAll(vs.getCompose().getExclude());
    for (ConceptSetComponent inc : all) {
      if (inc.hasSystem()) {
        CodeSystem cs = context.fetchCodeSystem(inc.getSystem(), ExtensionUtilities.getVersionResolutionRules(inc), inc.getVersion());
        boolean local = cs != null && (cs.getContent() == CodeSystemContentMode.COMPLETE || cs.getContent() == CodeSystemContentMode.FRAGMENT);
        if (!local && noServer) {
          return true;
        }
      }
      if (noServer) {
        // the same goes for a value set it imports
        for (CanonicalType uri : inc.getValueSet()) {
          // (the version of it the request's default-valueset-version picks, as everywhere else an import is followed)
          String url = expParams == null ? getCu().pinValueSet(uri.getValue()) : getCu().pinValueSet(uri.getValue(), expParams);
          if (context.findTxResource(ValueSet.class, url, ExtensionUtilities.getVersionResolutionRules(uri), null, vs) == null) {
            return true;
          }
        }
      }
    }
    return false;
  }

  /**
   * As checkValueSetModifiers, for a code system: each supplement merged into it is checked as itself (the
   * issue names the supplement, and the path is in the supplement), and then the code system.
   *
   * A supplement has the case sensitivity of the code system it supplements. It needn't state caseSensitive, but
   * one that does, and says something else, can't be used: the request is refused in the same way
   */
  @SuppressWarnings("unchecked")
  protected void checkCodeSystemModifiers(CodeSystem cs) {
    if (cs == null) {
      return;
    }
    CodeSystem base = cs.hasUserData(UserDataNames.CS_SUPPLEMENT_BASE) ? (CodeSystem) cs.getUserData(UserDataNames.CS_SUPPLEMENT_BASE) : cs;
    if (cs.hasUserData(UserDataNames.CS_SUPPLEMENT_LIST)) {
      for (CodeSystem supplement : (List<CodeSystem>) cs.getUserData(UserDataNames.CS_SUPPLEMENT_LIST)) {
        checkOneCodeSystemModifiers(supplement);
        if (supplement.hasCaseSensitive() && supplement.getCaseSensitive() != base.getCaseSensitive()) {
          throw failWithRequestIssue(IssueType.INVALID, OpIssueCode.InvalidData, "CodeSystem.caseSensitive", I18nConstants.CODESYSTEM_CS_SUPP_CASE_SENSITIVE,
              supplement.getVersionedUrl(), String.valueOf(supplement.getCaseSensitive()), base.getVersionedUrl(), String.valueOf(base.getCaseSensitive()));
        }
      }
    }
    // a code system with supplements merged in is a new copy each time (CodeSystemUtilities.mergeSupplements):
    // look at the code system it was made from, and the supplements, each of which caches what was found in it.
    // What the merge adds comes from the supplements, so the copy has nothing in it that they don't
    checkOneCodeSystemModifiers(base);
  }

  private void checkOneCodeSystemModifiers(CodeSystem cs) {
    String rules = ModifierExtensionFinder.unknownImplicitRules(cs);
    if (rules != null) {
      throw failWithRequestIssue(IssueType.BUSINESSRULE, null, "CodeSystem.implicitRules", I18nConstants.CODESYSTEM_IMPLICIT_RULES_UNKNOWN, cs.getVersionedUrl(), rules);
    }
    ModifierExtensionFinder.Found f = ModifierExtensionFinder.find(cs);
    if (f != null) {
      throw failWithRequestIssue(IssueType.BUSINESSRULE, null, f.getPath(), I18nConstants.CODESYSTEM_MODIFIER_EXTENSION_UNKNOWN, cs.getVersionedUrl(), f.getPath(), f.getUrls());
    }
  }

  protected FHIRException fail(String msgId, Object... params) {
    String msg = context.formatMessage(msgId, params);
    allErrors.add(msg);
    return new FHIRException(msg);
  }

  protected ValueSetProcessBase.UnknownValueSetException failWithUnknownVSException(String msgId, boolean check, Object... params) {
    String msg = context.formatMessage(msgId, params);
    allErrors.add(msg);
    return new ValueSetProcessBase.UnknownValueSetException(msg);
  }

  protected OperationIsTooCostly failAsTooCostly(String msg) {
    allErrors.add(msg);
    return new OperationIsTooCostly(msg);
  }

  protected TerminologyServiceException createTerminologyServiceException(String msg) {
    allErrors.add(msg);
    return new TerminologyServiceException(msg);
  }

  protected TerminologyServiceException createTerminologyServiceException(String msg, ValueSetExpansionOutcome outcome) {
    allErrors.add(msg);
    return new TerminologyServiceException(msg).setOutcome(outcome);
  }

  public Collection<? extends String> getAllErrors() {
    return allErrors;
  }

  protected AlternateCodesProcessingRules altCodeParams = new AlternateCodesProcessingRules(false);
  protected AlternateCodesProcessingRules allAltCodes = new AlternateCodesProcessingRules(true);

  protected String presentVersionList(Collection<String> versions) {
    List<String> list = Utilities.sorted(versions);
    switch (list.size()) {
      case 0:
        return "";
      case 1:
        return list.get(0);
      case 2:
        return list.get(0) + " or " + list.get(1);
      default:
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < list.size() - 1; i++) {
          if (i > 0) {
            b.append(", ");
          }
          b.append(list.get(i));
        }
        b.append(" or ");
        b.append(list.get(list.size() - 1));
        return b.toString();
    }
  }


  /**
   * A supplement needs a canonical url of its own. One with the url of the code system it
   * supplements claims, with url|version, to be a version of that code system - which it isn't.
   * Such supplements are found in published packages, so they aren't rejected, but whenever an
   * operation looks up the code system they have the url of, it says so (see sameUrlSupplementIssues),
   * and their version is not treated as a version of the code system
   */
  public static boolean isSupplementWithCodeSystemUrl(CodeSystem cs) {
    if (cs == null || !cs.hasUrl() || !cs.hasSupplements()) {
      return false;
    }
    String supplements = cs.getSupplements();
    int i = supplements.indexOf('|');
    if (i > -1) {
      supplements = supplements.substring(0, i);
    }
    return supplements.equals(cs.getUrl());
  }

  /**
   * Note any supplements that have the url of the code system the operation is looking up
   * (see isSupplementWithCodeSystemUrl)
   */
  protected void noteSupplementsWithCodeSystemUrl(String url) {
    if (url == null) {
      return;
    }
    int i = url.indexOf('|'); // a system may come with a version (url|version)
    if (i > -1) {
      url = url.substring(0, i);
    }
    if (!sameUrlSupplementsChecked.add(url)) {
      return;
    }
    for (CodeSystem cs : context.fetchResourceVersions(CodeSystem.class, url)) {
      if (isSupplementWithCodeSystemUrl(cs)) {
        sameUrlSupplements.add(cs.getVersionedUrl());
      }
    }
  }

  /**
   * The warnings for the supplements noted by noteSupplementsWithCodeSystemUrl
   */
  protected List<OperationOutcomeIssueComponent> sameUrlSupplementIssues() {
    List<OperationOutcomeIssueComponent> res = new ArrayList<>();
    for (String vurl : sameUrlSupplements) {
      res.addAll(makeIssue(IssueSeverity.WARNING, IssueType.INVALID, null, context.formatMessage(I18nConstants.CODESYSTEM_CS_SUPP_SAME_URL, vurl), OpIssueCode.VersionError, null, I18nConstants.CODESYSTEM_CS_SUPP_SAME_URL));
    }
    return res;
  }

  /**
   * Add the warnings for the supplements noted by noteSupplementsWithCodeSystemUrl to the issues
   * (once - they may already be there)
   */
  protected void addSameUrlSupplementIssues(List<OperationOutcomeIssueComponent> issues) {
    for (OperationOutcomeIssueComponent iss : sameUrlSupplementIssues()) {
      boolean found = false;
      for (OperationOutcomeIssueComponent t : issues) {
        if (iss.getDetails().getText().equals(t.getDetails().getText())) {
          found = true;
        }
      }
      if (!found) {
        issues.add(iss);
      }
    }
  }

  protected void seeUsedSupplement(String s) {
    usedSupplements.add(s);
    if (s.contains("|")) {
      usedSupplements.add(s.substring(0, s.indexOf("|")));
    }
  }

  protected List<String> checkForMissingSupplements() {
    List<String> list = new ArrayList<>();
    for (String s : requiredSupplements) {
      if (!usedSupplements.contains(s)) {
        list.add(s);
      }
    }
    return list;
  }


  /**
   * The name a value set is known by in the circularity check, and so in its error message. A
   * contained value set is given a made-up urn:uuid: url when it is resolved, which means nothing
   * to the user, so it is named after its container instead: [container url]#[id]
   */
  protected String contextName(CanonicalResource vs) {
    Object container = vs.getUserData(UserDataNames.CONTAINER_RESOURCE);
    if (container instanceof CanonicalResource && ((CanonicalResource) container).hasUrl() && vs.hasId()) {
      return ((CanonicalResource) container).getUrl() + "#" + vs.getIdBase();
    }
    return vs.getVersionedUrl();
  }
}
