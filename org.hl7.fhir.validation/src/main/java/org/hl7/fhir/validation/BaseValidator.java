package org.hl7.fhir.validation;


import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.NameValuePair;
import org.apache.http.client.utils.URLEncodedUtils;
import org.hl7.fhir.convertors.factory.*;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.DependencyStatus;
import org.hl7.fhir.model.utilities.ImplicitValueSets;
import org.hl7.fhir.model.utilities.JurisdictionUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.context.ContextUtilities;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.JsonParser;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.services.validation.IValidatorResourceFetcher;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.services.xver.XVerExtensionManager.XVerExtensionStatus;
import org.hl7.fhir.services.xver.XVerExtensionManagerFactory;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.regex.RegexChecker;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationMessage.Source;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.hl7.fhir.utilities.*;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.instance.advisor.BasePolicyAdvisorForFullValidation;
import org.hl7.fhir.validation.instance.utils.BundleIndex;
import org.hl7.fhir.validation.instance.utils.IndexedElement;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.service.utils.ValidationLevel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import java.util.*;
import javax.annotation.Nullable;

import static org.apache.commons.lang3.StringUtils.isBlank;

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

public class BaseValidator {

  /*
   * Open issues from the threading refactor (sorting the validator's fields into validation infrastructure, settings,
   * session and instance). Remove each entry when it is resolved.
   *
   * - Parsed FHIRPath expressions are cached on the definitions they come from (invariants, slicing discriminators,
   *   extension contexts: InstanceValidator.parseExpression and checkInvariant), and the definitions are shared by
   *   every call. allowDoubleQuotesInFHIRPath is a setting of the call and changes what parses, so whichever call
   *   parses an expression first decides for all of them. The cache key should include the setting, or the parse be
   *   checked against the call's settings.
   * - Todo: the validator's engine without a frame. Every use of the engine inside a call to validate() passes a
   *   FHIRPath frame from the ValidationFrame (ValidationFrame.newFHIRPathFrame, ValidationContext.getFHIRPathFrame),
   *   so the engine's own settings are never changed. But InstanceValidator.getFHIRPathEngine() hands the engine to
   *   code outside a call, which uses the methods without a frame, and so the engine's settings rather than any
   *   call's: ValidationEngine (evaluateFhirPath, checkFhirPath, the matchetype comparisons), ValidatorUtils
   *   .messagesToOutcome (from Scanner), MatchetypeValidator and ScoringEngine (given the engine when they're made),
   *   and the IG publisher (PublisherIGLoader, PublisherGenerator, ProfileTestCaseExecutor). That's safe as long as
   *   nothing changes the engine's settings once validation has started, but they should move to frames too.
   * - ViewDefinitionValidator (VersionEvaluationContext) and ProfileValidator make engines of their own, and use them
   *   without frames, with the engine's settings. They should make frames as the InstanceValidator does, with the
   *   call's settings (ProfileValidator has a field of its own for allowDoubleQuotes - see the defects below).
   * - InstanceValidator additional resources (additionalResourcesTried, additionalResourceNames,
   *   additionalResourcesWarned): the registry of approved additional resources is read from the network the first
   *   time it is needed, and the result kept on the validator. Nothing guards that: two threads can both read it, and
   *   one can see the "tried" flag set before the names are stored. additionalResourcesWarned makes the "could not
   *   read the registry" warning appear once for the life of the validator, also unguarded.
   * - InstanceValidator.igProfileSelector: created when first needed, without a guard, and
   *   ImplementationGuideProfileSelector keeps its caches (closures, igProfiles, constraints, allProfiles) in plain
   *   IdentityHashMaps and a lazily filled list. Not safe for more than one thread.
   * - Caches on shared objects that a call to validate() writes to, in plain collections with no guard:
   *   - ContextUtilities.oidCache, allStructuresList, canonicalResourceNames, concreteResourceNames (BaseValidator.cu,
   *     one for the validator; canonicalResourceTypes is already a ConcurrentHashMap).
   *   - ValidationEngine.resolvedUrls, and StandAloneValidatorFetcher.urlList, pidList, pidMap and knownFiles: the
   *     engine and the fetcher are shared by every call that uses them.
   *   - ValidatorSettings.certificates: CertificateScanner adds the certificate files it reads from the certificate
   *     folders to the settings' map as it looks for a key (BundleValidator), and a settings object can be shared
   *     by calls (the IG publisher has one for the build).
   * - Marks for one call kept on the Elements: InstanceValidator records on an Element that this call has already
   *   done something to it, as user data keyed by the frame's execution id (or the session id): the base64 check
   *   (VALIDATION_FLAG_BASE64), the xhtml outcome (XhtmlValidationOutcome), the contained id check
   *   (validator_contained_Id), the invariants already executed (EXECUTION_ID), and the attachment content
   *   (AttachmentContent, by session). An Element can be in more than one call at once - one from a shared session's
   *   fetch cache, say - and then two calls overwrite each other's marks: each can redo work, and repeat messages
   *   the mark was there to give once. Only a problem with concurrent calls. The marks belong in the
   *   frame (by Element identity), not on the Element.
   *
   * To check (raised in the review of the refactor):
   * - Bundle entries validated first as a reference target: if entry B is validated as the target of a reference from
   *   entry A, the tracker's cached result makes InstanceValidator.startInner return early when B's own entry is
   *   validated, and checkSpecials never runs for it. Looks like it predates the refactor. Is it intended?
   * - StructureDefinitionValidator: checkOnTypes is now given the outer valContext, not a context whose appContext is
   *   the invariant element. Does any fetcher or policy advisor depend on the old appContext?
   * - BasePolicyAdvisorForFullValidation.getImpliedProfilesForResource now uses the resource's context, not the
   *   validator's. The two differ in cross-version validation: which one is right?
   * - DateTimeUtil.applyDatePrecision (utilities) maps precision 10 to the date only, and throws for 12. If FHIRPath
   *   defines 10 and 12 as hour and minute, lowBoundary(10) and lowBoundary(12) are wrong. Predates the refactor (it
   *   is next to a fix in it).
   * - Needs fixing: InstanceValidator.checkNarrative checks the types of a narrative link's selector expression with
   *   fpe.check(), which hands back no type warnings, so they are never reported. Only an exception (as an invalid
   *   selector) is. It should use checkOnTypes with a warnings list, and report them, as the StructureDefinition
   *   invariants do
   * - FHIRPathEngineSettings.copy() shares the terminologyServiceOptions (a ValidationOptions) between the settings
   *   and every frame made from them, which is only safe if nobody changes it. ValidationOptions has withX methods
   *   that copy it, but also setX methods (setLanguages, setGuessSystem, setActiveOnly and others, and the Lombok
   *   setter for externalSource) that change it in place, so a change made through the engine's settings can reach a
   *   frame that's in use on another thread. Either copy() copies the options, or ValidationOptions becomes immutable
   * - ProfileUtilities.propertyCache (a HashMap) and sortedPropertyCache (an IdentityHashMap) aren't thread safe.
   *   The element model parsers read and fill them (through getCachedPropertyList and getCachedSortedPropertyList,
   *   from Property.getChildProperties and the XML parser), and the validator shares its ProfileUtilities, so two
   *   threads parsing at once can corrupt them. They should be concurrent maps, filled with get then putIfAbsent, as
   *   childMapCache now is. (ContextUtilities.oidCache, a HashMap, has the same problem)
   * - The generated model getters create what they return when it isn't there: getX() an empty element (with
   *   Configuration's default, status 0, auto-create), getXList() an empty list, and getXFirstRep() adds an element
   *   to an empty list (e.g. ProfileUtilities.getChildMap calls sd.getSnapshot().getElementFirstRep(), which adds an
   *   element to a StructureDefinition that has no snapshot). There's no lock on any of that, and the fields aren't
   *   volatile, so two threads reading a resource that isn't frozen can each store their own object, and one can lose
   *   what was added to the other. Once an object is frozen the getters don't write at all: getX() and getXFirstRep()
   *   return a detached, frozen, empty element, and getXList() an empty list it doesn't store, which refuses changes
   *   like the object does. The rule is that anything shared between threads is frozen first (see the class
   *   documentation of Base). The validator doesn't freeze the resources it shares yet, so it has to before it runs
   *   on more than one thread; using hasX() first avoids the writes, but doesn't replace freezing.
   * - The element model (org.hl7.fhir.services.elementmodel.Element) needs a review for whether a tree can be read by
   *   more than one thread at once. It is not and never will be thread safe for writes, and it can't be frozen
   *   (freeze() throws), so nothing enforces that a shared tree is only read. Known so far:
   *   - Reads that write: getChildList() and getComments() create the list when there isn't one. NamedItemList's
   *     by-name index is also built when it's first needed, but is published safely.
   *   - The validator writes to the Elements it validates: addMessage, markValidation, addSliceDefinition, setIndex,
   *     setInstanceId, setParentForValidator, countDescendents (which stores the counts), and the user data (see
   *     "Marks for one call kept on the Elements" above). So two threads validating parts of one tree, or validating
   *     a tree that another call is reading, are not just reading it.
   * - StructureDefinition.getBaseDefinitions() (from the generator's configuration/StructureDefinition.java template)
   *   builds its list the first time it's read and keeps it in a plain field, with no synchronisation, so two threads
   *   reading a shared StructureDefinition can each build it, or one can see the other's list half built. The list
   *   is also never rebuilt if the definition is changed later. Its users (SnapshotGenerationPreProcessor) are on the
   *   future list anyway
   *
   * To be decided:
   * - appContext in callbacks: five of the calls the InstanceValidator makes to the policy advisor and the fetcher
   *   pass the validator's own ValidationContext as appContext, not the object the application put in the frame
   *   (valContext.getAppContext()): policyForReference (two of its three calls; the third, in the reference
   *   validation itself, passes the application's object), resolveURL, policyForCodedContent and policyForContained.
   *   That predates the refactor. It contradicts the frame's documentation, and it hands the frame (and so the
   *   settings and the session) to the application - but once calls run on more than one thread, that may be the
   *   only way an implementation of those interfaces can find the frame and the session of the call it is being
   *   asked about, and it's likely to need them. Left as it is; see ValidationFrame.getAppContext().
   *
   * Defects found and left as they were:
   * - allowDoubleQuotesInFHIRPath: ProfileValidator keeps a field of its own for this, apart from the settings.
   * - InstanceValidator.checkInvariant builds the failure message from the trace log, then appends
   *   " (log: " + msg + ")" to msg itself, so the trace (and the invariant, if isWantInvariantInMessage) appears twice.
   */

  public final static String URI_REGEX_XVER = "((http|https):\\/\\/([A-Za-z0-9\\\\\\.\\:\\%\\$\\-_]*\\/)*?)?($$)\\/[A-Za-z0-9\\-\\.]{1,64}(\\/_history\\/[A-Za-z0-9\\-\\.]{1,64})?";

  /**
   * These regexs test FHIR search parameters. They expect the formats:
   * [paramName]=[paramValue]
   * [paramName]=[paramValue]&[paramName]=[paramValue]
   * etc...
   */
  // First char: underscore or letter. Subsequent chars: underscore, letter, digit, ., :, or -.
  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "simple character class, possessive quantifier, safe")
  private static final Pattern SEARCH_URL_PARAM_NAME = Pattern.compile("[_a-zA-Z][_a-zA-Z0-9.:-]*+");
  // Any character except = and &, zero or more times.
  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "negated character class, possessive quantifier, safe")
  private static final Pattern SEARCH_URL_PARAM_VALUE = Pattern.compile("[^=&]*+");


  public static final boolean ALLOW_TRANSIENT_BASE_REFERENCES = false;

  public static class BooleanHolder {
    private boolean value = true;

    public BooleanHolder() {
      super();
      this.value = true;
    }
    public BooleanHolder(boolean value) {
      super();
      this.value = value;
    }
    public void fail() {
      value = false;
    }
    public boolean ok() {
      return value;
    }
    public void see(boolean ok) {
      value = value && ok;
    }
    public void set(boolean value) {
      this.value = value;
    }
  }

  public static class TrackedLocationRelatedMessage {
    private Object location;
    private ValidationMessage vmsg;
    public TrackedLocationRelatedMessage(Object location, ValidationMessage vmsg) {
      super();
      this.location = location;
      this.vmsg = vmsg;
    }
    public Object getLocation() {
      return location;
    }
    public ValidationMessage getVmsg() {
      return vmsg;
    }
  }

  public static final String NO_RULE_DATE = ValidationMessage.NO_RULE_DATE;

  protected final String META = "meta";
  protected final String ENTRY = "entry";
  protected final String LINK = "link";
  protected final String DOCUMENT = "document";
  protected final String RESOURCE = "resource";
  protected final String MESSAGE = "message";
  protected final String SEARCHSET = "searchset";
  protected final String ID = "id";
  protected final String FULL_URL = "fullUrl";
  protected final String PATH_ARG = ":0";
  protected final String TYPE = "type";
  protected final String BUNDLE = "Bundle";
  protected final String LAST_UPDATED = "lastUpdated";
  protected final String VERSION_ID = "versionId";

  protected BaseValidator parent; // code
  protected IWorkerContext context; // code
  protected XVerExtensionManager xverManager; // code
  protected IValidatorResourceFetcher fetcher; // code
  protected IValidationPolicyAdvisor policyAdvisor; // code

  protected ContextUtilities cu; // code

  public BaseValidator(IWorkerContext context, @Nullable XVerExtensionManager xverManager) {
    super();
    this.context = context;
    cu = new ContextUtilities(context);
    if (xverManager == null) {
      this.xverManager = XVerExtensionManagerFactory.createExtensionManager(context);
    } else {
      this.xverManager = xverManager;
    }
    policyAdvisor = new BasePolicyAdvisorForFullValidation(ReferenceValidationPolicy.CHECK_VALID, null);
    urlRegex = URI_REGEX_XVER.replace("$$", CommaSeparatedStringBuilder.join("|", context.getResourceNames()));
    urlPattern = compileUrlRegex(urlRegex);
  }

  @SuppressFBWarnings(value = "REGEX_EXPLICIT_PATTERN_USAGE", justification = "Regex sourced from URI_REGEX_XVER template; constructed at initialization from known resource names")
  private static Pattern compileUrlRegex(String regex) {
    return Pattern.compile(regex);
  }

  /**
   * The validator to name in the calls to the fetcher and the policy advisor (their first parameter): this
   * validator if it is one that applications use (it implements IResourceValidator, as the InstanceValidator
   * does), otherwise the validator this one is working for. Null if there isn't one
   */
  protected IResourceValidator resourceValidator() {
    if (this instanceof IResourceValidator) {
      return (IResourceValidator) this;
    }
    return parent != null ? parent.resourceValidator() : null;
  }

  /**
   * What the messages this validator raises say they come from (ValidationMessage.Source says which value is for
   * what). It is what kind of validator this is, not a setting: a validator that isn't part of instance validation
   * overrides this. A validator that works for another one (the type validators) says what its parent says
   */
  protected Source messageSource() {
    return parent != null ? parent.messageSource() : Source.InstanceValidator;
  }

  public BaseValidator(BaseValidator parent) {
    super();
    this.parent = parent;
    this.context = parent.context;
    this.cu = parent.cu;
    this.xverManager = parent.xverManager;
    this.urlRegex = parent.urlRegex;
    this.urlPattern = parent.urlPattern;
    this.fetcher = parent.fetcher;
    this.policyAdvisor = parent.policyAdvisor;
  }

  private boolean doingLevel(ValidationFrame frame, IssueSeverity error) {
    return ValidationLevel.includes(frame.getSettings().getLevel(), error);
  }

  private boolean doingErrors(ValidationFrame frame) {
    return doingLevel(frame, IssueSeverity.ERROR);
  }

  private boolean doingWarnings(ValidationFrame frame) {
    return doingLevel(frame, IssueSeverity.WARNING);
  }

  private boolean doingHints(ValidationFrame frame) {
    return doingLevel(frame, IssueSeverity.INFORMATION);
  }

  protected String urlRegex;
  // urlRegex, compiled once: it's checked for every bundle entry and reference
  protected Pattern urlPattern;

  protected boolean isSuppressedValidationMessage(String path, String theMessage, Object... theMessageArguments) {
    if (policyAdvisor == null) {
      return false;
    } else {
      return policyAdvisor.isSuppressMessageId(path, theMessage, theMessageArguments);
    }
  }

  protected boolean fail(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String msg = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, msg, IssueSeverity.FATAL, theMessage);
    }
    return thePass;
  }

  //TODO: i18n
  protected boolean grammarWord(String w) {
    return w.equals("and") || w.equals("or") || w.equals("a") || w.equals("the") || w.equals("for") || w.equals("this") || w.equals("that") || w.equals("of");
  }

  /**
   * Test a rule and add a {@link IssueSeverity#INFORMATION} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean hint(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String msg) {
    if (!thePass && doingHints(frame) && !isSuppressedValidationMessage(path, msg)) {
      String message = context.formatMessage(msg);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, message, IssueSeverity.INFORMATION, msg);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#INFORMATION} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean hintInv(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String msg, String invId, String msgId) {
    if (!thePass && doingHints(frame) && !isSuppressedValidationMessage(path, invId)) {
      String message = context.formatMessage(msg);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, message, IssueSeverity.INFORMATION, msg).setInvId(invId).setMessageId(msgId);
    }
    return thePass;
  }

  protected boolean hint(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, NodeStack stack, boolean thePass, String msg, Object... theMessageArguments) {
    return hint(frame, errors, ruleDate, type, stack.line(), stack.col(), stack.getLiteralPath(),  thePass, msg, theMessageArguments);
  }

  protected boolean slicingHint(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, boolean isCritical, String msg, String html, List<ValidationMessage> info) {
    if (!thePass && doingHints(frame)) {
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, msg, IssueSeverity.INFORMATION, null)
        .setMessageId(I18nConstants.DETAILS_FOR__MATCHING_AGAINST_PROFILE_).setSlicingHint(true).setSliceHtml(html, info).setCriticalSignpost(isCritical);
    }
    return thePass;
  }
  /**
   * Test a rule and add a {@link IssueSeverity#INFORMATION} validation message if the validation fails. And mark it as a slicing hint for later recovery if appropriate
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean slicingHint(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, boolean isCritical, String msg, String html, List<ValidationMessage> info, String id) {
    if (!thePass && doingHints(frame)) {
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, msg, IssueSeverity.INFORMATION, id)
        .setMessageId(I18nConstants.DETAILS_FOR__MATCHING_AGAINST_PROFILE_).setSlicingHint(true).setSliceHtml(html, info).setCriticalSignpost(isCritical);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#INFORMATION} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean hint(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingHints(frame) && !isSuppressedValidationMessage(path, theMessage)) {
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, message, IssueSeverity.INFORMATION, theMessage);
    }
    return thePass;
  }

  protected boolean hintPlural(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, int num, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingHints(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String message = context.formatMessagePlural(num, theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, message, IssueSeverity.INFORMATION, theMessage);
    }
    return thePass;
  }

  public ValidationMessage signpost(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, String theMessage, Object... theMessageArguments) {
    String message = context.formatMessage(theMessage, theMessageArguments);
    return addValidationMessage(frame, errors, ruleDate, type, line, col, path, message, IssueSeverity.INFORMATION, theMessage).setSignpost(true);
  }

  protected boolean txHint(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, String txLink, String diagnostics, IssueType type, int line, int col, String path, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingHints(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, message, IssueSeverity.INFORMATION, Source.TerminologyEngine, theMessage).setTxLink(txLink).setDiagnostics(diagnostics);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#INFORMATION} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean hint(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, List<String> pathParts, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingHints(frame) && !isSuppressedValidationMessage(CommaSeparatedStringBuilder.join(".", pathParts), theMessage)) {
      String path = toPath(pathParts);
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, IssueSeverity.INFORMATION, theMessage);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#INFORMATION} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean hint(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingHints(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, IssueSeverity.INFORMATION, theMessage);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#ERROR} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean rule(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, message, IssueSeverity.ERROR, theMessage);
    }
    return thePass;
  }

  protected boolean ruleInv(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String theMessage, String invId, String msgId, Object... theMessageArguments) {
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, message, IssueSeverity.ERROR, invId).setInvId(invId).setMessageId(msgId);
    }
    return thePass;
  }

  protected boolean rule(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, NodeStack stack, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(stack.getLiteralPath(), theMessage)) {
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, stack.line(), stack.col(), stack.getLiteralPath(), message, IssueSeverity.ERROR, theMessage);
    }
    return thePass;
  }

  protected boolean rulePlural(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, NodeStack node, boolean thePass, int num, String theMessage, Object... theMessageArguments) {
    return rulePlural(frame, errors, ruleDate, type, node.line(), node.col(), node.getLiteralPath(), thePass, num, theMessage, theMessageArguments);
  }

  protected boolean rulePlural(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, int num, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String message = context.formatMessagePlural(num, theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, message, IssueSeverity.ERROR, theMessage);
    }
    return thePass;
  }

  protected boolean txRule(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, String txLink, String diagnostics, IssueType type, int line, int col, String path, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String message = context.formatMessage(theMessage, theMessageArguments);
      ValidationMessage vm = new ValidationMessage(Source.TerminologyEngine, type, line, col, path, message, IssueSeverity.ERROR).setMessageId(idForMessage(theMessage, message));
      vm.setRuleDate(ruleDate);
      noteContext(frame, vm);
      errors.add(vm.setTxLink(txLink).setDiagnostics(diagnostics));
    }
    return thePass;
  }

  private String idForMessage(String theMessage, String message) {
    return theMessage.equals(message) ? null : theMessage;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#ERROR} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean rule(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, List<String> pathParts, boolean thePass, String msg) {
    if (!thePass && doingErrors(frame)) {
      String path = toPath(pathParts);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, msg, IssueSeverity.ERROR, null);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#ERROR} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean rule(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, List<String> pathParts, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(CommaSeparatedStringBuilder.join(".", pathParts), theMessage)) {
      String path = toPath(pathParts);
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, IssueSeverity.ERROR, theMessage);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#ERROR} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */


  protected boolean rule(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, IssueSeverity.ERROR, theMessage);
    }
    return thePass;
  }

  protected boolean rulePlural(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, int num, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String message = context.formatMessagePlural(num, theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, IssueSeverity.ERROR, theMessage);
    }
    return thePass;
  }

  public boolean rule(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, Source source, IssueType type, String path, boolean thePass, String msg) {
    if (!thePass && doingErrors(frame)) {
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, msg, IssueSeverity.ERROR, source, null);
    }
    return thePass;
  }

  protected boolean rule(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, List<ValidationMessage> details, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(path, theMessage, theMessageArguments)) {
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, IssueSeverity.ERROR, theMessage).setSliceInfo(details);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#ERROR} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean ruleHtml(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, String msg, String html) {
    if (!thePass && doingErrors(frame)) {
      msg = context.formatMessage(msg);
      html = context.formatMessage(html);
      addValidationMessage(frame, errors, ruleDate, type, path, msg, html, IssueSeverity.ERROR, null);
    }
    return thePass;
  }

  protected String splitByCamelCase(String s) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (Character.isUpperCase(c) && !(i == 0 || Character.isUpperCase(s.charAt(i-1))))
        b.append(' ');
      b.append(c);
    }
    return b.toString();
  }

  protected String stripPunctuation(String s, boolean numbers) {
    StringBuilder b = new StringBuilder();
    for (char c : s.toCharArray()) {
      int t = Character.getType(c);
      if (t == Character.UPPERCASE_LETTER || t == Character.LOWERCASE_LETTER || t == Character.TITLECASE_LETTER || t == Character.MODIFIER_LETTER || t == Character.OTHER_LETTER || (t == Character.DECIMAL_DIGIT_NUMBER && numbers) || (t == Character.LETTER_NUMBER && numbers) || c == ' ')
        b.append(c);
    }
    return b.toString();
  }

  private String toPath(List<String> pathParts) {
    if (pathParts == null || pathParts.isEmpty()) {
      return "";
    }
    return "//" + StringUtils.join(pathParts, '/');
  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean warning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String msg, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String nmsg = context.formatMessage(msg, theMessageArguments);
      IssueSeverity severity = IssueSeverity.WARNING;
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, nmsg, severity, msg);
    }
    return thePass;

  }

  protected boolean warning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, String id, boolean thePass, String msg, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String nmsg = context.formatMessage(msg, theMessageArguments);
      IssueSeverity severity = IssueSeverity.WARNING;
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, nmsg, severity, id);
    }
    return thePass;

  }

  protected boolean warningInv(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String msg, String invId, String msgId, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, invId, theMessageArguments)) {
      String nmsg = context.formatMessage(msg, theMessageArguments);
      IssueSeverity severity = IssueSeverity.WARNING;
      String id = idForMessage(msg, nmsg);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, nmsg, severity, id).setMessageId(msgId).setInvId(invId);
    }
    return thePass;

  }

  protected boolean warning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, NodeStack stack, boolean thePass, String msg, Object... theMessageArguments) {
    return warning(frame, errors, ruleDate, type, stack, null, thePass, msg, theMessageArguments);
  }

  protected boolean warning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, NodeStack stack, String id, boolean thePass, String msg, Object... theMessageArguments) {
    return warning(frame, errors, ruleDate, type, stack.line(), stack.col(), stack.getLiteralPath(), id, thePass, msg, theMessageArguments);
  }

  /** how many of the features of a regex that aren't portable are listed in its message */
  private static final int MAX_REGEX_FEATURES_LISTED = 5;

  /**
   * Checks a regex from content - the regex extension, or the pattern of a FHIRPath matches(), matchesFull() or
   * replaceMatches() - for features other regex engines reject, ignore or read differently (FHIRPath prescribes no
   * dialect, and recommends PCRE), and for patterns that can backtrack catastrophically (some engines treat them as
   * malicious content). Both are warnings: the check for backtracking is an approximation, and the regex is still a
   * valid one. Where that check can't decide, because it depends on which characters a Unicode property matches,
   * that's information. There is one message for a regex, with everything that was found. See RegexChecker.
   *
   * The work done on the regexes of one call to the validator is limited (the frame's RegexChecker), so that content built to be
   * expensive to check can't take much time: once it's used up, a warning says that the regexes from there on
   * aren't checked. Real content doesn't get near the limit
   */
  protected void checkRegex(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, String regex) {
    String malicious = null;
    String notChecked = null;
    List<String> notPortable = new ArrayList<>();
    for (RegexChecker.RegexIssue issue : frame.getRegexChecker().check(regex)) {
      String feature = context.formatMessage(issue.getFeatureId(), issue.getFeatureArgs());
      if (issue.getKind() == RegexChecker.Kind.MALICIOUS) {
        malicious = feature;
      } else if (issue.getKind() == RegexChecker.Kind.NOT_CHECKED) {
        notChecked = feature;
      } else {
        notPortable.add(context.formatMessage(I18nConstants.REGEX_FEATURE_ENGINES, feature, context.formatMessage(issue.getEnginesId())));
      }
    }
    // one message for the regex, whatever was found: the features that aren't portable are a list in it
    String features = null;
    if (!notPortable.isEmpty()) {
      features = String.join("; ", notPortable.subList(0, Math.min(notPortable.size(), MAX_REGEX_FEATURES_LISTED)));
      if (notPortable.size() > MAX_REGEX_FEATURES_LISTED) {
        features = context.formatMessage(I18nConstants.REGEX_FEATURES_MORE, features, notPortable.size() - MAX_REGEX_FEATURES_LISTED);
      }
    }
    if (malicious != null && features != null) {
      warning(frame, errors, "2026-12-12", IssueType.SECURITY, stack, false, I18nConstants.REGEX_MALICIOUS_NOT_PORTABLE, regex, malicious, features);
    } else if (malicious != null) {
      warning(frame, errors, "2026-12-12", IssueType.SECURITY, stack, false, I18nConstants.REGEX_MALICIOUS, regex, malicious);
    } else if (features != null && notChecked != null) {
      warning(frame, errors, "2026-12-16", IssueType.BUSINESSRULE, stack, false, I18nConstants.REGEX_NOT_CHECKED_NOT_PORTABLE, regex, notChecked, features);
    } else if (features != null) {
      warning(frame, errors, "2026-12-12", IssueType.BUSINESSRULE, stack, false, I18nConstants.REGEX_NOT_PORTABLE, regex, features);
    } else if (notChecked != null) {
      hint(frame, errors, "2026-12-16", IssueType.INFORMATIONAL, stack, false, I18nConstants.REGEX_NOT_CHECKED, regex, notChecked);
    }
    if (frame.getRegexChecker().takeExhaustedNotice()) {
      warning(frame, errors, "2026-12-15", IssueType.TOOCOSTLY, stack, false, I18nConstants.REGEX_CHECKS_STOPPED);
    }
  }

  /**
   * Checks the regexes in a FHIRPath expression (checkRegex): the patterns of matches(), matchesFull() and
   * replaceMatches() that are string literals (a pattern that is worked out when the expression runs can't be checked)
   */
  protected void checkFHIRPathRegexes(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, ExpressionNode expression) {
    // walked with a list of nodes still to look at, not by recursion: the parser limits how deeply an expression nests
    // (FHIRPathEngine.MAX_PARSE_DEPTH) and how many operators it chains (MAX_OPERATOR_CHAIN), but a recursive walk goes
    // a frame deeper for each operator of each chain, and there can be a full chain at every level of nesting
    Deque<ExpressionNode> todo = new ArrayDeque<>();
    if (expression != null) {
      todo.push(expression);
    }
    while (!todo.isEmpty()) {
      ExpressionNode node = todo.pop();
      if (node.getKind() == ExpressionNode.Kind.Function && (node.getFunction() == ExpressionNode.Function.Matches
          || node.getFunction() == ExpressionNode.Function.MatchesFull || node.getFunction() == ExpressionNode.Function.ReplaceMatches)
          && node.getParameters() != null && !node.getParameters().isEmpty()) {
        ExpressionNode p = node.getParameters().get(0);
        if (p.getKind() == ExpressionNode.Kind.Constant && p.getConstant() != null && "string".equals(p.getConstant().fhirType())
            && p.getInner() == null && p.getOpNext() == null) {
          checkRegex(frame, errors, stack, p.getConstant().primitiveValue());
        }
      }
      // pushed in reverse, so that the regexes are reported in the order they appear in the expression
      if (node.getOpNext() != null) {
        todo.push(node.getOpNext());
      }
      if (node.getGroup() != null) {
        todo.push(node.getGroup());
      }
      if (node.getInner() != null) {
        todo.push(node.getInner());
      }
      if (node.getParameters() != null) {
        for (int i = node.getParameters().size() - 1; i >= 0; i--) {
          if (node.getParameters().get(i) != null) {
            todo.push(node.getParameters().get(i));
          }
        }
      }
    }
  }

  /**
   * Whether codes from a code system can be validated as a batch, by the server that getTxSupportInfo found for it; if
   * they can't, a warning says why, at stack. There may be no server at all: there's no terminology service (none was
   * configured, or the validator stopped using it when it couldn't be reached), or no server is known to support the code
   * system. Otherwise the server has to support batch validation
   *
   * @param system the code system, as the message names it (url, or url|version)
   */
  protected boolean checkTxBatchSupport(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, org.hl7.fhir.services.terminology.SystemSupportInformation txInfo, String system) {
    if (txInfo.getServer() == null) {
      warning(frame, errors, "2026-11-22", IssueType.NOTSUPPORTED, stack, false, context.isNoTerminologyServer()
        ? I18nConstants.VALUESET_TXVER_BATCH_NO_SERVICE : I18nConstants.VALUESET_TXVER_BATCH_NO_SERVER, system);
      return false;
    }
    boolean batchOk = txInfo.getTestVersion() != null && VersionUtilities.isThisOrLater(org.hl7.fhir.standalone.terminology.client.TerminologyClientContext.TX_BATCH_VERSION,
      txInfo.getTestVersion(), VersionUtilities.VersionPrecision.MINOR);
    if (!warning(frame, errors, "2025-07-07", IssueType.NOTSUPPORTED, stack, batchOk, I18nConstants.VALUESET_TXVER_BATCH_NOT_SUPPORTED,
      txInfo.getTestVersion() == null ? "Not Known" : txInfo.getTestVersion(), system, txInfo.getServer())) {
      return false;
    }
    return serverCanBatch(frame, errors, stack, txInfo.getServer(), system);
  }

  /** Whether the server hasn't said, in this run, that it can't do $batch-validate-code; if it has, a warning at stack */
  protected boolean serverCanBatch(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, String server, String system) {
    String unsupported = context.getTerminologyClientManager() == null ? null : context.getTerminologyClientManager().getBatchUnsupported(server);
    return warning(frame, errors, "2026-12-21", IssueType.NOTSUPPORTED, stack, unsupported == null, I18nConstants.VALUESET_TXVER_BATCH_UNSUPPORTED,
      system, server, unsupported);
  }

  /**
   * The codes the terminology service couldn't answer for (there's no service, or the request failed) haven't been
   * checked, which isn't the same as their being invalid. They're collected here, with the codes not sent after a
   * failure, and reported once for each reason (see report)
   */
  public static class NotChecked {
    private final Map<String, Integer> failed = new LinkedHashMap<>(); // the server's message, with how many codes got it
    private final Set<String> noService = new LinkedHashSet<>(); // the code systems there was no service for
    private String lastFailure; // the message of the failure that stopped the codes being sent

    /** @return true if vr is an answer: there was a service, and the request didn't fail */
    public boolean add(ValidationResult vr, String system) {
      if (vr != null && vr.getErrorClass() == TerminologyServiceErrorClass.NOSERVICE) {
        noService.add(system);
        return false;
      } else if (isNotChecked(vr)) {
        lastFailure = vr.getMessage() == null ? "?" : vr.getMessage();
        failed.merge(lastFailure, 1, Integer::sum);
        return false;
      }
      return true;
    }

    /** codes that weren't sent: they're counted with the failure that stopped them being sent, if there was one */
    public void notSent(int count) {
      if (lastFailure != null && count > 0) {
        failed.merge(lastFailure, count, Integer::sum);
      }
    }
  }

  /** an error at stack for each reason codes in nc weren't checked, as when the batch request threw */
  protected void report(ValidationFrame frame, List<ValidationMessage> errors, NodeStack stack, NotChecked nc) {
    for (String system : nc.noService) {
      rule(frame, errors, "2026-12-21", IssueType.EXCEPTION, stack, false, I18nConstants.VALUESET_TXVER_BATCH_NO_SERVICE, system);
    }
    for (Map.Entry<String, Integer> e : nc.failed.entrySet()) {
      rulePlural(frame, errors, "2026-12-21", IssueType.EXCEPTION, stack, false, e.getValue(), I18nConstants.TERMINOLOGY_TX_BATCH_NOT_CHECKED, e.getKey());
    }
  }

  /** @return the requests in the batch that were answered; the others are added to nc */
  protected static <T extends CodingValidationRequest> List<T> answeredInBatch(List<T> batch, NotChecked nc) {
    List<T> answered = new ArrayList<>();
    for (T cv : batch) {
      if (nc.add(cv.getResult(), cv.getCoding().getSystem())) {
        answered.add(cv);
      }
    }
    return answered;
  }

  /**
   * Whether the terminology service couldn't give an answer: there's no service, or the request failed. A failed
   * request is a SERVER_ERROR; an INTERNAL_ERROR is a local check's error (e.g. a filter with no value), which is an
   * answer
   */
  protected static boolean isNotChecked(ValidationResult vr) {
    return vr != null && (vr.getErrorClass() == TerminologyServiceErrorClass.SERVER_ERROR || vr.getErrorClass() == TerminologyServiceErrorClass.NOSERVICE);
  }

  protected static boolean anyNotChecked(List<? extends CodingValidationRequest> batch) {
    for (CodingValidationRequest cv : batch) {
      if (isNotChecked(cv.getResult())) {
        return true;
      }
    }
    return false;
  }

  protected boolean warningPlural(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, NodeStack stack, boolean thePass, int num, String msg, Object... theMessageArguments) {
    return warningPlural(frame, errors, ruleDate, type, stack.line(), stack.col(), stack.getLiteralPath(), thePass, num, msg, theMessageArguments);
  }

  protected boolean hintPlural(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, NodeStack stack, boolean thePass, int num, String msg, Object... theMessageArguments) {
    return hintPlural(frame, errors, ruleDate, type, stack.line(), stack.col(), stack.getLiteralPath(), thePass, num, msg, theMessageArguments);
  }

  protected boolean warningPlural(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, int num, String msg, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String nmsg = context.formatMessagePlural(num, msg, theMessageArguments);
      IssueSeverity severity = IssueSeverity.WARNING;
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, nmsg, severity, msg);
    }
    return thePass;

  }

  protected ValidationMessage addValidationMessage(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, String msg, IssueSeverity theSeverity, String id) {
    return addValidationMessage(frame, errors, ruleDate, type, line, col, path, msg, theSeverity, messageSource(), id);
  }

  protected ValidationMessage addValidationMessage(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, String msg, IssueSeverity theSeverity, Source theSource, String id) {
    ValidationMessage validationMessage = new ValidationMessage(theSource, type, line, col, path, msg, theSeverity).setMessageId(id);
    validationMessage.setRuleDate(ruleDate);
    if (doingLevel(frame, theSeverity) && !hasMessage(errors, validationMessage)) {
      noteContext(frame, validationMessage);
      errors.add(validationMessage);
    }
    return validationMessage;
  }

  protected boolean hasMessage(List<ValidationMessage> errors, ValidationMessage newMsg) {
    for (ValidationMessage m : errors) {
      if (m.preciseMatch(newMsg)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean txWarning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, String txLink, String diagnostics, IssueType type, int line, int col, String path, boolean thePass, String msg, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String nmsg = context.formatMessage(msg, theMessageArguments);
      ValidationMessage vmsg = new ValidationMessage(Source.TerminologyEngine, type, line, col, path, nmsg, IssueSeverity.WARNING).setTxLink(txLink).setMessageId(idForMessage(msg, nmsg)).setDiagnostics(diagnostics);
      vmsg.setRuleDate(ruleDate);
      noteContext(frame, vmsg);
      errors.add(vmsg);
    }
    return thePass;

  }

  /**
   */
  protected ValidationMessage buildValidationMessage(String txLink, String diagnostics, int line, int col, String path, OperationOutcomeIssueComponent issue) {
    if (issue.hasExpression() && issue.getExpressionList().get(0).getValue().contains(".")) {
      path = path + dropHead(issue.getExpressionList().get(0).getValue());
    }
    IssueType code = IssueType.fromCode(issue.getCode().toCode());
    IssueSeverity severity = IssueSeverity.fromCode(issue.getSeverity().toCode());
    ValidationMessage validationMessage = new ValidationMessage(Source.TerminologyEngine, code, line, col, path, issue.getDetails().getText(), severity).setTxLink(txLink).setDiagnostics(diagnostics);
    if (issue.getExtensionString(ExtensionDefinitions.EXT_ISSUE_SERVER) != null) {
      validationMessage.setServer(issue.getExtensionString(ExtensionDefinitions.EXT_ISSUE_SERVER).replace(FhirSettings.getTxFhirLocal(), "https://tx-dev.fhir.org"));
    }
    if (issue.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID) != null) {
      validationMessage.setMessageId(issue.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID));
    }
    if (issue.getExtensionString(ExtensionDefinitions.EXT_ISSUE_ISSUE_CTXT) != null) {
      validationMessage.setValidationContext(issue.getExtensionString(ExtensionDefinitions.EXT_ISSUE_ISSUE_CTXT));
    }
    if (issue.hasDiagnostics()) {
      validationMessage.setDiagnostics(issue.getDiagnostics());
    }
    return validationMessage;
  }

  private String dropHead(String value) {
    return value.contains(".") ? value.substring(value.indexOf(".")) : "";
  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails. Also, keep track of it later in case we want to remove it if we find a required binding for this element later
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean txWarningForLaterRemoval(ValidationFrame frame, Object location, List<ValidationMessage> errors, String ruleDate, String txLink, String diagnostics, IssueType type, int line, int col, String path, boolean thePass, String msg, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String nmsg = context.formatMessage(msg, theMessageArguments);
      ValidationMessage vmsg = new ValidationMessage(Source.TerminologyEngine, type, line, col, path, nmsg, IssueSeverity.WARNING).setTxLink(txLink).setDiagnostics(diagnostics).setMessageId(msg);
      vmsg.setRuleDate(ruleDate);
      noteContext(frame, vmsg);
      errors.add(vmsg);
      frame.getTrackedMessages().add(new TrackedLocationRelatedMessage(location, vmsg));
    }
    return thePass;

  }

  protected void removeTrackedMessagesForLocation(ValidationFrame frame, List<ValidationMessage> errors, Object location, String path) {
    List<TrackedLocationRelatedMessage> messages = new ArrayList<>();
    for (TrackedLocationRelatedMessage m : frame.getTrackedMessages()) {
      if (m.getLocation() == location) {
        messages.add(m);
        frame.getMessagesToRemove().add(m.getVmsg());
      }
    }
    frame.getTrackedMessages().removeAll(messages);
  }

  protected boolean warningOrError(ValidationFrame frame, boolean isError, List<ValidationMessage> errors, String ruleDate, IssueType type, NodeStack stack, boolean thePass, String msg, Object... theMessageArguments) {
    return warningOrError(frame, isError, errors, ruleDate, type, stack.line(), stack.col(), stack.getLiteralPath(), thePass, msg, theMessageArguments);
  }

  protected boolean warningOrError(ValidationFrame frame, boolean isError, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String msg, Object... theMessageArguments) {
    if (!thePass && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String nmsg = context.formatMessage(msg, theMessageArguments);
      IssueSeverity lvl = isError ? IssueSeverity.ERROR : IssueSeverity.WARNING;
      if (doingLevel(frame, lvl)) {
        addValidationMessage(frame, errors, ruleDate, type, line, col, path, nmsg, lvl, msg);
      }
    }
    return thePass;

  }

  protected boolean hintOrError(ValidationFrame frame, boolean isError, List<ValidationMessage> errors, String ruleDate, IssueType type, NodeStack stack, boolean thePass, String msg, Object... theMessageArguments) {
    return hintOrError(frame, isError, errors, ruleDate, type, stack.line(), stack.col(), stack.getLiteralPath(), thePass, msg, theMessageArguments);
  }

  protected boolean hintOrError(ValidationFrame frame, boolean isError, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String msg, Object... theMessageArguments) {
    if (!thePass && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String nmsg = context.formatMessage(msg, theMessageArguments);
      IssueSeverity lvl = isError ? IssueSeverity.ERROR : IssueSeverity.INFORMATION;
      if (doingLevel(frame, lvl)) {
        addValidationMessage(frame, errors, ruleDate, type, line, col, path, nmsg, lvl, msg);
      }
    }
    return thePass;

  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean warning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, List<String> pathParts, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(CommaSeparatedStringBuilder.join(".", pathParts), theMessage)) {
      String path = toPath(pathParts);
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, IssueSeverity.WARNING, theMessage);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean warning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, String msg, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String message = context.formatMessage(msg, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, IssueSeverity.WARNING, msg);
    }
    return thePass;
  }

  protected boolean warning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, List<ValidationMessage> details, String msg, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String message = context.formatMessage(msg, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, IssueSeverity.WARNING, msg).setSliceInfo(details);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean warningOrHint(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, boolean warning, String msg, Object... theMessageArguments) {
    if (!thePass && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String message = context.formatMessage(msg, theMessageArguments);
      IssueSeverity lvl = warning ? IssueSeverity.WARNING : IssueSeverity.INFORMATION;
      if  (doingLevel(frame, lvl)) {
        addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, lvl, null);
      }
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean warningHtml(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, String msg, String html) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg)) {
      addValidationMessage(frame, errors, ruleDate, type, path, msg, html, IssueSeverity.WARNING, null);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean warningHtml(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, String msg, String html, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String nmsg = context.formatMessage(msg, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, path, nmsg, html, IssueSeverity.WARNING, msg);
    }
    return thePass;
  }

  //---------
  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean suppressedwarning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, boolean thePass, String msg, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String nmsg = context.formatMessage(msg, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, line, col, path, nmsg, IssueSeverity.INFORMATION, msg);
    }
    return thePass;

  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean suppressedwarning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, List<String> pathParts, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(CommaSeparatedStringBuilder.join(".", pathParts), theMessage)) {
      String path = toPath(pathParts);
      String message = context.formatMessage(theMessage, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, message, IssueSeverity.INFORMATION, theMessage);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean suppressedwarning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, String msg) {
    if (!thePass && doingWarnings(frame)) {
      addValidationMessage(frame, errors, ruleDate, type, -1, -1, path, msg, IssueSeverity.INFORMATION, null);
    }
    return thePass;
  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean suppressedwarning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, String msg, String html) {
    if (!thePass && doingWarnings(frame)) {
      IssueSeverity severity = IssueSeverity.INFORMATION;
      addValidationMessage(frame, errors, ruleDate, type, path, msg, html, severity, null);
    }
    return thePass;
  }

  protected void addValidationMessage(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, String msg, String html, IssueSeverity theSeverity, String id) {
    ValidationMessage vm = new ValidationMessage(messageSource(), type, -1, -1, path, msg, html, theSeverity);
    vm.setRuleDate(ruleDate);
    if (doingLevel(frame, theSeverity)) {
      noteContext(frame, vm);
      errors.add(vm.setMessageId(id));
    }
  }

  protected void noteContext(ValidationFrame frame, ValidationMessage vm) {
    String validationContext = frame.getValidationContext();
    if (validationContext != null) {
      vm.setValidationContext(validationContext);
    }
  }

  /**
   * Test a rule and add a {@link IssueSeverity#WARNING} validation message if the validation fails
   *
   * @param thePass
   *          Set this parameter to <code>false</code> if the validation does not pass
   * @return Returns <code>thePass</code> (in other words, returns <code>true</code> if the rule did not fail validation)
   */
  protected boolean suppressedwarning(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, String path, boolean thePass, String msg, String html, Object... theMessageArguments) {
    if (!thePass && doingWarnings(frame) && !isSuppressedValidationMessage(path, msg, theMessageArguments)) {
      String nmsg = context.formatMessage(msg, theMessageArguments);
      addValidationMessage(frame, errors, ruleDate, type, path, nmsg, html, IssueSeverity.INFORMATION, msg);
    }
    return thePass;
  }


  protected ValueSet resolveBindingReference(ValidationFrame frame, DomainResource ctxt, String reference, org.hl7.fhir.model.core.Element refCtxt, String uri, Resource src) {
    if (reference != null) {
      if (reference.equals("http://www.rfc-editor.org/bcp/bcp13.txt")) {
        reference = "http://hl7.org/fhir/ValueSet/mimetypes";
      }
      if (reference.startsWith("#")) {
        for (Resource c : ctxt.getContained()) {
          if (c.getId().equals(reference.substring(1)) && (c instanceof ValueSet))
            return (ValueSet) c;
        }
        return null;
      } else {
        reference = cu.pinValueSet(reference);
        long t = System.nanoTime();
        ValueSet fr = context.findTxResource(ValueSet.class, reference, ExtensionUtilities.getVersionResolutionRules(refCtxt), null, src);
        if (fr == null) {
          if (!Utilities.isAbsoluteUrl(reference)) {
            reference = resolve(uri, reference);
            fr = context.findTxResource(ValueSet.class, reference, ExtensionUtilities.getVersionResolutionRules(refCtxt), null, src);
          }
        }
        if (fr == null) {
          fr = new ImplicitValueSets(context.getExpansionParameters()).generateImplicitValueSet(reference);
        }

        frame.getTimeTracker().tx(t, "vs "+uri);
        return fr;
      }
    } else
      return null;
  }


  private String resolve(String uri, String ref) {
    if (isBlank(uri)) {
      return ref;
    }
    String[] up = uri.split("\\/");
    String[] rp = ref.split("\\/");
    if (context.getResourceNames().contains(up[up.length - 2]) && context.getResourceNames().contains(rp[0])) {
      StringBuilder b = new StringBuilder();
      for (int i = 0; i < up.length - 2; i++) {
        b.append(up[i]);
        b.append("/");
      }
      b.append(ref);
      return b.toString();
    } else
      return ref;
  }

  protected String describeReference(String reference) {
    if (reference == null)
      return "null";
    return reference;
  }

  protected Base resolveInBundle(String url, Element bnd) {
    if (bnd == null)
      return null;
    if (bnd.fhirType().equals(BUNDLE)) {
      // the first entry (in bundle order) that matches by fullUrl or by Type/id
      BundleIndex index = BundleIndex.forBundle(bnd);
      Element byUrl = firstWithResource(index.getByFullUrl(url));
      Element byId = firstWithResource(index.getByTypeAndId(url));
      Element entry = byUrl == null ? byId : byId == null ? byUrl : index.getEntryIndex(byId) < index.getEntryIndex(byUrl) ? byId : byUrl;
      return entry == null ? null : entry.getNamedChild(RESOURCE, false);
    }
    return null;
  }

  private Element firstWithResource(List<Element> entries) {
    if (entries != null) {
      for (Element entry : entries) {
        if (entry.hasChild(RESOURCE, false)) {
          return entry;
        }
      }
    }
    return null;
  }

  protected Element resolveInBundle(ValidationFrame frame, Element bundle, String ref, String fullUrl, String type, String id, NodeStack stack, List<ValidationMessage> errors, String name, Element source, boolean isWarning, boolean isNLLink) {
    BundleIndex index = BundleIndex.forBundle(bundle);

    String fragment = null;
    if (ref != null && ref.contains("#")) {
      fragment = ref.substring(ref.indexOf("#")+1);
      ref = ref.substring(0, ref.indexOf("#"));
    }

    if (Utilities.isAbsoluteUrl(ref)) {
      // if the reference is absolute, then you resolve by fullUrl. No other thinking is required.
      List<Element> el = index.getByFullUrl(ref);
      if (el == null) {
        // if this something we complain about?
        // not if it's in a package, or it looks like a restful URL and it's one of the canonical resource types
        boolean ok = context.hasResource(Resource.class, ref);
        boolean refMatchesUrl = urlPattern.matcher(ref).matches();
        if (!ok && refMatchesUrl) {
          String tt = extractResourceType(ref);
          ok = cu.isCanonicalResource(tt);
        }
        if (!ok && stack != null && !frame.getExecutionId().equals(source.getUserString(UserDataNames.validation_bundle_error))) {
          source.setUserData(UserDataNames.validation_bundle_error, frame.getExecutionId());
          hintOrError(frame, !isWarning, errors, NO_RULE_DATE, IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND, ref, name);
        }
        return null;
      } else if (el.size() == 1) {
        if (fragment != null) {
          int i = countFragmentMatches(frame, el.get(0), fragment); // todo (GDG Sept 2026): should this pass in NodeStack?
          if (i == 0) {
            source.setUserData(UserDataNames.validation_bundle_error, frame.getExecutionId());
            hintOrError(frame, isNLLink, errors, NO_RULE_DATE, IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND_FRAGMENT, ref, fragment, name);
          } else if (i > 1) {
            source.setUserData(UserDataNames.validation_bundle_error, frame.getExecutionId());
            rule(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_BUNDLE_ENTRY_FOUND_MULTIPLE_FRAGMENT, i, ref, fragment, name);
          }
        }
        return el.get(0);
      } else {
        if (stack != null && !frame.getExecutionId().equals(source.getUserString(UserDataNames.validation_bundle_error))) {
          source.setUserData(UserDataNames.validation_bundle_error, frame.getExecutionId());
          rule(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_BUNDLE_ENTRY_FOUND_MULTIPLE, el.size(), ref, name);
        }
        return null;
      }
    } else {
      // split into base, type, and id
      String u = null;
      boolean fullUrlMatchesUrl = fullUrl != null && urlPattern.matcher(fullUrl).matches();
      if (fullUrlMatchesUrl && fullUrl.endsWith(type + "/" + id)) {
        u = fullUrl.substring(0, fullUrl.length() - (type + "/" + id).length()) + ref;
      }
      // if the source entry doesn't have a RESTful fullUrl, there's no defined way to resolve a relative reference (see "Resolving references in Bundles")
      List<Element> el = u == null ? null : index.getByFullUrl(u);
      if (el != null && el.size() > 0) {
        if (el.size() == 1) {
          return el.get(0);
        } else {
          if (stack != null && !frame.getExecutionId().equals(source.getUserString(UserDataNames.validation_bundle_error))) {
            source.setUserData(UserDataNames.validation_bundle_error, frame.getExecutionId());
            rule(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_BUNDLE_ENTRY_FOUND_MULTIPLE, el.size(), ref, name);
          }
          return null;
        }
      } else {
        String[] parts = ref.split("\\/");
        if (parts.length >= 2) {
          String t = parts[0];
          if (context.getResourceNamesAsSet().contains(t)) {
            String i = parts[1];
            el = index.getByTypeAndId(t+"/"+i);
            if (el != null) {
              Set<String> tl = new HashSet<>();
              for (Element e : el) {
                String fu = e.getNamedChildValue(FULL_URL, false);
                tl.add(fu == null ? "<missing>" : fu);
              }
              if (!VersionUtilities.isR4Plus(context.getFHIRVersion())) {
                if (el.size() == 1) {
                  return el.get(0);
                } else if (stack != null && !frame.getExecutionId().equals(source.getUserString(UserDataNames.validation_bundle_error))) {
                  source.setUserData(UserDataNames.validation_bundle_error, frame.getExecutionId());
                  if (u == null) {
                    rulePlural(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, el.size(), I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND_CANNOT, ref, name, CommaSeparatedStringBuilder.join(",", Utilities.sorted(tl)), fullUrl);
                  } else {
                    rulePlural(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, el.size(), I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND_APPARENT, ref, name, u, CommaSeparatedStringBuilder.join(",", Utilities.sorted(tl)));
                  }
                }
              } else if (stack != null && !frame.getExecutionId().equals(source.getUserString(UserDataNames.validation_bundle_error))) {
                if (ALLOW_TRANSIENT_BASE_REFERENCES && isTransientUrl(fullUrl) && el.size() == 1 && isTransientUrl(el.get(0).getNamedChildValue(FULL_URL, false))) {
                  return el.get(0);
                }
                source.setUserData(UserDataNames.validation_bundle_error, frame.getExecutionId());
                if (u == null) {
                  rulePlural(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, el.size(), I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND_CANNOT, ref, name, CommaSeparatedStringBuilder.join(",", Utilities.sorted(tl)), fullUrl);
                } else {
                  rulePlural(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, el.size(), I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND_APPARENT, ref, name, u, CommaSeparatedStringBuilder.join(",", Utilities.sorted(tl)));
                }
              }
            } else {
              if (stack != null && !frame.getExecutionId().equals(source.getUserString(UserDataNames.validation_bundle_error))) {
                source.setUserData(UserDataNames.validation_bundle_error, frame.getExecutionId());
                hintOrError(frame, !isWarning, errors, NO_RULE_DATE, IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND, ref, name);
              }
            }
          }
        }
        return null;
      }
    }
  }

  private boolean isTransientUrl(String fullUrl) {
    return Utilities.startsWithInList(fullUrl, "urn:", "cid:");
  }

  protected List<Element> getUrlMatches(Element element, String url, NodeStack stack) {
    List<Element> result = new ArrayList<>();
    if (element.isResource() && element.hasParentForValidator()) {
      Element bnd = getElementBundle(element);
      if (bnd != null) {
        // in this case, we look into the parent - if there is one - and if it's a bundle, we look at the entries (but not in them)
        for (Element be : bnd.getChildrenByName("entry")) {
          if (be.hasChild("resource")) {
            String t = be.getNamedChild("resource").fhirType()+"/"+be.getNamedChild("resource").getIdBase();
            if (url.equals(t)) {
              result.add(be.getNamedChild("resource"));
            } else {
              t = be.getNamedChildValue("fullUrl");
              if (url.equals(t)) {
                result.add(be.getNamedChild("resource"));
              }
            }
          }
        }
      }
    }
    return result;
  }

  protected List<Element> getFragmentMatches(ValidationFrame frame, Element element, String fragment, NodeStack stack) {
    List<Element> result = getFragmentMatches(frame, element, fragment);
    if (element.isResource() && element.hasParentForValidator()) {
      Element bnd = getElementBundle(element);
      if (bnd != null) {
        // in this case, we look into the parent - if there is one - and if it's a bundle, we look at the entries (but not in them)
        for (Element be : bnd.getChildrenByName("entry")) {
          if (be.hasChild("resource")) {
            String id = be.getNamedChild("resource").getIdBase();
            if (fragment.equals(id)) {
              result.add(be.getNamedChild("resource"));
            }
          }
        }
      }
    }
    return result;
  }

  protected int countFragmentMatches(ValidationFrame frame, Element element, String fragment, NodeStack stack) {
    int count = countFragmentMatches(frame, element, fragment);
    if (count == 0 && element.isResource() && element.hasParentForValidator()) {
      Element bnd = getElementBundle(element);
      if (bnd != null) {
        // in this case, we look into the parent - if there is one - and if it's a bundle, we look at the entries (but not in them)
        for (Element be : bnd.getChildrenByName("entry")) {
          if (be.hasChild("resource")) {
            String id = be.getNamedChild("resource").getIdBase();
            if (fragment.equals(id)) {
              count++;
            }
          }
        }
      }
    }
    return count;
  }

  private Element getElementBundle(Element element) {
    Element p = element.getParentForValidator();
    if (p != null) {
      Element b = p.getParentForValidator();
      if (b != null && b.fhirType().equals("Bundle")) {
        return b;
      }
    }
    return null;
  }

  /**
   * The kinds of thing a fragment reference (#id) can find. They're not all counted by all the callers - a 
   * narrative anchor name is a legitimate target for a link in the narrative, but not for a Reference
   */
  protected enum FragmentMatchKind { ELEMENT_ID, XHTML_ID, XHTML_NAME }

  /**
   * One place a fragment reference matched: what kind of match it is, where it is (a path relative to the 
   * element the index was built for) and, for an id on an element, the element itself
   */
  protected static class FragmentMatch {
    private final FragmentMatchKind kind;
    private final String path;
    private final Element element;

    protected FragmentMatch(FragmentMatchKind kind, String path, Element element) {
      this.kind = kind;
      this.path = path;
      this.element = element;
    }

    public FragmentMatchKind getKind() {
      return kind;
    }

    public String getPath() {
      return path;
    }

    public Element getElement() {
      return element;
    }
  }

  /**
   * Everywhere the fragment could resolve to inside the element, in document order. The returned list belongs 
   * to the index - don't modify it.
   * <p>
   * This is asked once per reference, and a resource (or worse, a bundle) can hold a great many references, so 
   * rather than walk the tree looking for one fragment at a time, we walk it once and index every id and 
   * narrative anchor in it by name. The index hangs off the element for the session, since what it describes 
   * doesn't change while the element is being validated
   */
  @SuppressWarnings("unchecked")
  protected List<FragmentMatch> findFragmentMatches(ValidationFrame frame, Element element, String fragment) {
    Map<String, List<FragmentMatch>> index = null;
    if (frame.getExecutionId().equals(element.getUserString(UserDataNames.VALIDATION_FRAGMENT_INDEX_ID))) {
      index = (Map<String, List<FragmentMatch>>) element.getUserData(UserDataNames.VALIDATION_FRAGMENT_INDEX);
    }
    if (index == null) {
      index = new HashMap<String, List<FragmentMatch>>();
      indexFragments(index, element, "");
      element.setUserData(UserDataNames.VALIDATION_FRAGMENT_INDEX, index);
      element.setUserData(UserDataNames.VALIDATION_FRAGMENT_INDEX_ID, frame.getExecutionId());
    }
    List<FragmentMatch> res = index.get(fragment);
    if (res == null) {
      // as a browser looks for it: as written, and then percent-decoded (generated hrefs are escaped, so #a%20b is
      // the anchor "a b")
      String decoded = Utilities.percentDecode(fragment);
      if (!decoded.equals(fragment)) {
        res = index.get(decoded);
      }
    }
    return res == null ? new ArrayList<FragmentMatch>() : res;
  }

  private void indexFragments(Map<String, List<FragmentMatch>> index, Element element, String path) {
    if (element.getIdBase() != null) {
      addFragmentMatch(index, element.getIdBase(), new FragmentMatch(FragmentMatchKind.ELEMENT_ID, path+"/id", element));
    }
    if (element.getXhtml() != null) {
      indexXhtmlFragments(index, element.getXhtml(), path+"/");
    }
    if (element.hasChildren()) {
      for (Element child : element.getChildList()) {
        indexFragments(index, child, path+"/"+child.getName());
      }
    }
  }

  private void indexXhtmlFragments(Map<String, List<FragmentMatch>> index, XhtmlNode x, String path) {
    if (x.getNodeType() == NodeType.Element) {
      if (x.getAttribute("id") != null) {
        addFragmentMatch(index, x.getAttribute("id"), new FragmentMatch(FragmentMatchKind.XHTML_ID, path+"@id", null));
      }
      if ("a".equals(x.getName()) && x.getAttribute("name") != null) {
        addFragmentMatch(index, x.getAttribute("name"), new FragmentMatch(FragmentMatchKind.XHTML_NAME, path+"@name", null));
      }
      if (x.hasChildren()) {
        for (int i = 0; i < x.getChildNodes().size(); i++) {
          XhtmlNode child = x.getChildNodes().get(i);
          String cn = child.getPathName();
          int total = x.countByPathName(child);
          int ndx = x.indexByPathName(child);
          indexXhtmlFragments(index, child, path + cn + (total > 1 ? "[" + ndx + "]" : "") + "/");
        }
      }
    }
  }

  private void addFragmentMatch(Map<String, List<FragmentMatch>> index, String fragment, FragmentMatch match) {
    List<FragmentMatch> list = index.get(fragment);
    if (list == null) {
      list = new ArrayList<FragmentMatch>();
      index.put(fragment, list);
    }
    list.add(match);
  }

  protected List<Element> getFragmentMatches(ValidationFrame frame, Element element, String fragment) {
    List<Element> result = new ArrayList<>();
    for (FragmentMatch match : findFragmentMatches(frame, element, fragment)) {
      if (match.getKind() == FragmentMatchKind.ELEMENT_ID) {
        result.add(match.getElement());
      }
    }
    return result;
  }

  protected int countFragmentMatches(ValidationFrame frame, Element element, String fragment) {
    int count = 0;
    for (FragmentMatch match : findFragmentMatches(frame, element, fragment)) {
      // an anchor name is not an id, and this counts ids
      if (match.getKind() != FragmentMatchKind.XHTML_NAME) {
        count++;
      }
    }
    return count;
  }

  protected String extractResourceType(String ref) {
    String[] p = ref.split("\\/");
    return p[p.length -2];
  }

  protected IndexedElement getFromBundle(ValidationFrame frame, Element bundle, String ref, String fullUrl, List<ValidationMessage> errors, String path, String type, boolean isTransaction, BooleanHolder bh) {
    String targetUrl;
    String version = "";
    String resourceType = null;
    if (ref.startsWith("http:") || ref.startsWith("urn:") || Utilities.isAbsoluteUrl(ref)) {
      // We've got an absolute reference, no need to calculate
      if (ref.contains("/_history/")) {
        targetUrl = ref.substring(0, ref.indexOf("/_history/"));
        version = ref.substring(ref.indexOf("/_history/") + 10);
      } else
        targetUrl = ref;

    } else if (fullUrl == null) {
      //This isn't a problem for signatures - if it's a signature, we won't have a resolution for a relative reference.  For anything else, this is an error
      // but this rule doesn't apply for batches or transactions
      rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, -1, -1, path, Utilities.existsInList(type, "batch-response", "transaction-response") || path.startsWith("Bundle.signature"), I18nConstants.BUNDLE_BUNDLE_FULLURL_MISSING);
      return null;

    } else if (StringUtils.countMatches(ref, '/') != 1 && StringUtils.countMatches(ref, '/') != 3) {
      if (isTransaction) {
        rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, -1, -1, path, isSearchUrl(context, ref), I18nConstants.REFERENCE_REF_FORMAT1, ref);
      } else {
        rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, -1, -1, path, false, I18nConstants.REFERENCE_REF_FORMAT2, ref);
      }
      return null;

    } else {
      boolean fullUrlIsRestful = urlPattern.matcher(fullUrl).matches();
      if (!fullUrlIsRestful) {
        // the bundle resolution rules only define how to resolve a relative reference against a RESTful fullUrl (or, in a
        // batch/transaction, against the base of the server it is sent to, which we don't know). So it can't be resolved here
        hint(frame, errors, "2025-04-08", IssueType.INFORMATIONAL, -1, -1, path, false, I18nConstants.REFERENCE_REF_REL_UNSOLVEABLE, ref);
        targetUrl = null;
      } else {
        String base = "";
        String[] parts = fullUrl.split("/");
        for (int i = 0; i < parts.length - 2; i++) {
          base = base + parts[i] + "/";
        }

        if (ref.contains("/_history/")) {
          version = ref.substring(ref.indexOf("/_history/") + 10);
          String[] refBaseParts = ref.substring(0, ref.indexOf("/_history/")).split("/");
          resourceType = refBaseParts[0];
          targetUrl = base + resourceType + "/" + refBaseParts[1];
        } else {
          targetUrl = base + ref;
        }
      }
    }

    BundleIndex index = BundleIndex.forBundle(bundle);
    Element match = null;
    Element matchEntry = null;
    List<Element> candidates = targetUrl == null ? null : index.getByFullUrl(version.isEmpty() ? targetUrl : targetUrl + "/_history/" + version);
    if (candidates != null) {
      for (Element we : candidates) {
        Element r = we.getNamedChild(RESOURCE, false);
        if (r != null) {
          rule(frame, errors, NO_RULE_DATE, IssueType.FORBIDDEN, -1, -1, path, match == null, I18nConstants.BUNDLE_BUNDLE_MULTIPLEMATCHES, ref);
          match = r;
          matchEntry = we;
        }
      }
    }
    if (match == null && targetUrl != null && !version.isEmpty()) {
      // nothing with that version. If there's entries with the right fullUrl but no versionId, tell the user
      List<Element> unversioned = index.getByFullUrl(targetUrl);
      if (unversioned != null) {
        for (Element we : unversioned) {
          Element r = we.getNamedChild(RESOURCE, false);
          if (r != null) {
            Element meta = r.getNamedChild(META, false);
            warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, -1, -1, path, meta != null && meta.getNamedChildValue(VERSION_ID, false) != null, I18nConstants.BUNDLE_BUNDLE_FULLURL_NEEDVERSION, targetUrl);
          }
        }
      }
    }

    if (match != null && resourceType != null)
      bh.see(rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, -1, -1, path, match.getType().equals(resourceType), I18nConstants.REFERENCE_REF_RESOURCETYPE, ref, match.getType()));
    if (match == null) {
      warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, -1, -1, path, !ref.startsWith("urn"), I18nConstants.BUNDLE_BUNDLE_NOT_LOCAL, ref);
      if (!Utilities.isAbsoluteUrl(ref)) {
        String[] p = ref.split("\\/");
        List<Element> ml = null;
        if (p.length >= 2 && context.getResourceNamesAsSet().contains(p[0]) && Utilities.isValidId(p[1])) {
          ml = index.getByTypeAndId(p[0] + "/" + p[1]);
        }
        if (ml != null) {
          if (ml.size() > 1) {
            warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, -1, -1, path, false, I18nConstants.BUNDLE_POSSSIBLE_MATCHES, ref, targetUrl == null ? ref : targetUrl);
          }
          for (Element e : ml) {
            String fu = e.getChildValue(FULL_URL);
            int i = index.getEntryIndex(e);
            if (targetUrl == null) {
              warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, -1, -1, path, false, I18nConstants.BUNDLE_BUNDLE_POSSIBLE_MATCH_NOT_RESTFUL, i, ref, fullUrl);
            } else if (fu == null) {
              warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, -1, -1, path, false, I18nConstants.BUNDLE_BUNDLE_POSSIBLE_MATCH_NO_FU, i, ref, targetUrl);
            } else {
              warning(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, -1, -1, path, false, I18nConstants.BUNDLE_BUNDLE_POSSIBLE_MATCH_WRONG_FU, i, ref, fu, targetUrl);
            }
          }
        }
      }
    }
    return match == null ? null : new IndexedElement(index.getEntryIndex(matchEntry), match, matchEntry);
  }

  /**
   * Determines whether a string is a valid search URL. A valid search URL takes
   * the forms:
   * [resourceType]?[paramName]=[paramValue]
   * [resourceType]?[paramName]=[paramValue]&[paramName]=[paramValue]
   * [resourceType]?[paramName]=[paramValue]&[paramName]=[paramValue]&....
   */
  public static boolean isSearchUrl(IWorkerContext context, String ref) {
    int questionMarkIndex = ref.indexOf("?");
    if (questionMarkIndex == -1) {
      return false;
    }

    String resourceType = ref.substring(0, questionMarkIndex);
    String query = ref.substring(questionMarkIndex + 1);
    if (!context.getResourceNamesAsSet().contains(resourceType)) {
      return false;
    }

    List<NameValuePair> nameValuePairs = URLEncodedUtils.parse(query, StandardCharsets.UTF_8);
    if (nameValuePairs.isEmpty()) {
      return false;
    }

    for (NameValuePair nameValuePair : nameValuePairs) {
      if (nameValuePair.getName() == null) {
        return false;
      }
      boolean nameIsValid = SEARCH_URL_PARAM_NAME.matcher(nameValuePair.getName()).matches();
      if (!nameIsValid) {
        return false;
      }
      if (nameValuePair.getValue() == null) {
        return false;
      }
      boolean valueIsValid = SEARCH_URL_PARAM_VALUE.matcher(nameValuePair.getValue()).matches();
      if (!valueIsValid) {
        return false;
      }
    }
    return true;
  }

  public XVerExtensionStatus xverStatus(String url) {
    return xverManager.status(url);
  }

  public boolean isXverUrl(String url) {
    return xverManager.matchingUrl(url);
  }

  public StructureDefinition xverDefn(String url) {
    return xverManager.getDefinition(url);
  }

  public String xverVersion(String url) {
    return xverManager.getVersion(url);
  }

  public String xverElementId(String url) {
    return xverManager.getElementId(url);
  }

  public StructureDefinition getXverExt(ValidationFrame frame, StructureDefinition profile, List<ValidationMessage> errors, String url) {
    if (isXverUrl(url)) {
      switch (xverStatus(url)) {
        case BadVersion:
          rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, profile.getId(), false, I18nConstants.EXTENSION_EXT_VERSION_INVALID, url, xverVersion(url));
          return null;
        case Unknown:
          rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, profile.getId(), false, I18nConstants.EXTENSION_EXT_VERSION_INVALIDID, url, xverElementId(url));
          return null;
        case Invalid:
          rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, profile.getId(), false, I18nConstants.EXTENSION_EXT_VERSION_NOCHANGE, url, xverElementId(url));
          return null;
        case NotAllowed:
          rule(frame, errors, NO_RULE_DATE, IssueType.BUSINESSRULE, profile.getId(), false, I18nConstants.EXTENSION_EXT_VERSION_NOTALLOWED, url, xverElementId(url));
          return null;
        case Valid:
          StructureDefinition defn = xverDefn(url);
          new ContextUtilities(context).generateSnapshot(defn);
          context.getManager().cacheResource(defn);
          return defn;
        default:
          rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, profile.getId(), false, I18nConstants.EXTENSION_EXT_VERSION_INTERNAL, url);
          return null;
      }
    } else {
      return null;
    }
  }

  public StructureDefinition getXverExt(ValidationFrame frame, List<ValidationMessage> errors, String path, Element element, String url, BooleanHolder errored) {
    if (isXverUrl(url)) {
      switch (xverStatus(url)) {
        case BadVersion:
          rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", false, I18nConstants.EXTENSION_EXT_VERSION_INVALID, url, xverVersion(url));
          errored.set(true);
          break;
        case Unknown:
          rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", false, I18nConstants.EXTENSION_EXT_VERSION_INVALIDID, url, xverElementId(url));
          errored.set(true);
          break;
        case Invalid:
          rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", false, I18nConstants.EXTENSION_EXT_VERSION_NOCHANGE, url, xverElementId(url));
          errored.set(true);
          break;
        case NotAllowed:
          rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", false, I18nConstants.EXTENSION_EXT_VERSION_NOTALLOWED, url, xverElementId(url));
          errored.set(true);
          break;
        case Valid:
          StructureDefinition ex = xverDefn(url);
          new ContextUtilities(context).generateSnapshot(ex);
          context.getManager().cacheResource(ex);
          return ex;
        default:
          rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, element.line(), element.col(), path + "[url='" + url + "']", false, I18nConstants.EXTENSION_EXT_VERSION_INTERNAL, url);
          errored.set(true);
          break;
      }
    }
    return null;
  }



  public Resource loadContainedResource(ValidationFrame frame, List<ValidationMessage> errors, String path, Element resource, String id, Class<? extends Resource> class1) throws FHIRException {
    for (Element contained : resource.getChildren("contained")) {
      if (contained.getIdBase().equals(id)) {
        return loadFoundResource(frame, errors, path, contained, class1);
      }
    }
    return null;
  }

  protected Resource loadFoundResource(ValidationFrame frame, List<ValidationMessage> errors, String path, Element resource, Class<? extends Resource> class1) throws FHIRException {
    try {
      FhirPublication v = FhirPublication.fromCode(context.getFHIRVersion());
      ByteArrayOutputStream bs = new ByteArrayOutputStream();
      new JsonParser(context).compose(resource, bs, OutputStyle.NORMAL, resource.getIdBase());
      byte[] json = bs.toByteArray();
      Resource rN = null;
      switch (v) {
        case DSTU1:
          rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, resource.line(), resource.col(), path, false, I18nConstants.UNSUPPORTED_VERSION_R1, resource.getIdBase());
          return null; // this can't happen
        case DSTU2:
          org.hl7.fhir.dstu2.model.Resource r2 = new org.hl7.fhir.dstu2.formats.JsonParser().parse(json);
          rN = VersionConvertorFactory_10_N.convertResource(r2);
          break;
        case DSTU2016May:
          org.hl7.fhir.dstu2016may.model.Resource r2a = new org.hl7.fhir.dstu2016may.formats.JsonParser().parse(json);
          rN = VersionConvertorFactory_14_N.convertResource(r2a);
          break;
        case STU3:
          org.hl7.fhir.dstu3.model.Resource r3 = new org.hl7.fhir.dstu3.formats.JsonParser().parse(json);
          rN = VersionConvertorFactory_30_N.convertResource(r3);
          break;
        case R4:
          org.hl7.fhir.r4.model.Resource r4 = new org.hl7.fhir.r4.formats.JsonParser().parse(json);
          rN = VersionConvertorFactory_40_N.convertResource(r4);
          break;
        case R5:
          org.hl7.fhir.r5.model.Resource r5 = new org.hl7.fhir.r5.formats.JsonParser().parse(json);
          rN = VersionConvertorFactory_50_N.convertResource(r5);
          break;
        case R6:
          org.hl7.fhir.model.core.Resource r6 = new org.hl7.fhir.model.core.formats.JsonParser(context.getModelContext()).parse(json);
          rN = r6;
          break;
        default:
          return null; // this can't happen
      }
      if (class1.isInstance(rN))
        return (Resource) rN;
      else {
        rule(frame, errors, NO_RULE_DATE, IssueType.INVALID, resource.line(), resource.col(), path, false, I18nConstants.REFERENCE_REF_WRONGTARGET_LOAD, resource.getIdBase(), class1.toString(), rN.fhirType());
        return null;
      }

    } catch (IOException e) {
      throw new FHIRException(e);
    }
  }

  /**
   * whether an element (a search parameter base, a target profile...) applies to the FHIR version
   * being validated, according to the version-specific-use extension on it (absent = all versions).
   * Start and end are each optional and inclusive, and are compared at major.minor
   */
  protected boolean isForThisVersion(Element e) {
    Element ext = e.getExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE);
    if (ext == null) {
      return true;
    }
    String ver = context.getFHIRVersion();
    if (ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START)) {
      String start = ext.getExtensionString(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_START);
      if (!Utilities.noString(start) && !VersionUtilities.isThisOrLater(start, ver, VersionUtilities.VersionPrecision.MINOR)) {
        return false;
      }
    }
    if (ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END)) {
      String end = ext.getExtensionString(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END);
      if (!Utilities.noString(end) && !VersionUtilities.isThisOrLater(ver, end, VersionUtilities.VersionPrecision.MINOR)) {
        return false;
      }
    }
    return true;
  }

  protected boolean isHL7(Element cr) {
    String url = cr.getChildValue("url");
    return url != null && url.contains("hl7");
  }

  protected boolean isHL7Org(Element cr) {
    String url = cr.getChildValue("url");
    return url != null && url.startsWith("http://hl7.org/fhir/");
  }

  protected boolean isHL7Core(Element cr) {
    String url = cr.getChildValue("url");
    if ("CodeSystem".equals(cr.fhirType())) {
      if (("http://hl7.org/fhir/"+cr.getIdBase()).equals(url)) {
        return true;
      }
    }
    return url != null && url.startsWith("http://hl7.org/fhir/"+cr.fhirType());
  }

  protected boolean isExampleUrl(String url) {
    return
      Utilities.containsInList(url, "example.org/", "acme.com/", "acme.org/", "example.com/", "example.net/") ||
        Utilities.endsWithInList(url, "example.org", "acme.com", "acme.org", "example.com", "example.net") ||
        url.startsWith("urn:oid:1.3.6.1.4.1.32473.") || url.startsWith("urn:oid:2.999.");
  }

  /**
   * Whether content with the status source has can depend on content with the status target has, without comment
   * (DependencyStatus.canDependOn). When it isn't known what depends on it (no source), it is taken to be active
   * content, but draft content is not reported (there is nothing to compare its status with)
   */
  private boolean statusCanDependOn(DependencyStatus source, DependencyStatus target) {
    if (source == null) {
      return target == DependencyStatus.ACTIVE || target == DependencyStatus.DRAFT;
    }
    return source.canDependOn(target);
  }


  /**
   * Reports (as a hint, once per session for each definition) that source depends on a definition (ex) that it
   * shouldn't, given the status of each - see statusCanDependOn. Separately, only experimental content can depend on
   * experimental content, though that doesn't matter when what depends on it is deprecated, withdrawn or retired.
   *
   * Draft and experimental definitions are only reported when the settings ask for that (warnOnDraftOrExperimental,
   * which validating for publication turns on)
   */
  protected boolean checkDefinitionStatus(ValidationFrame frame, List<ValidationMessage> errors, Element element, String path, StructureDefinition ex, CanonicalResource source, String type) {
    boolean ok = true;
    String vurl = ex.getVersionedUrl();

    DependencyStatus targetStatus = DependencyStatus.of(ex);
    DependencyStatus sourceStatus = source == null ? null : DependencyStatus.of(source);

    if (!statusCanDependOn(sourceStatus, targetStatus)) {
      switch (targetStatus) {
      case DEPRECATED:
        if (!frame.getSession().getStatusWarnings().contains(vurl+":DEPRECATED")) {
          Extension ext = ex.getExtensionByUrl(ExtensionDefinitions.EXT_STANDARDS_STATUS);
          ext = ext == null || !ext.hasValue() ? null : ext.getValue().getExtensionByUrl(ExtensionDefinitions.EXT_STANDARDS_STATUS_REASON);
          String note = ext == null || !ext.hasValue() ? null : MarkDownProcessor.markdownToPlainText(ext.getValue().primitiveValue());

          frame.getSession().getStatusWarnings().add(vurl+":DEPRECATED");
          hint(frame, errors, "2023-08-10", IssueType.BUSINESSRULE, element.line(), element.col(), path, false,
            Utilities.noString(note) ? I18nConstants.MSG_DEPENDS_ON_DEPRECATED : I18nConstants.MSG_DEPENDS_ON_DEPRECATED_NOTE, type, vurl, note);
        }
        break;
      case WITHDRAWN:
        if (!frame.getSession().getStatusWarnings().contains(vurl+":WITHDRAWN")) {
          frame.getSession().getStatusWarnings().add(vurl+":WITHDRAWN");
          hint(frame, errors, "2023-08-10", IssueType.BUSINESSRULE, element.line(), element.col(), path, false, I18nConstants.MSG_DEPENDS_ON_WITHDRAWN, type, vurl);
        }
        break;
      case RETIRED:
        if (!frame.getSession().getStatusWarnings().contains(vurl+":RETIRED")) {
          frame.getSession().getStatusWarnings().add(vurl+":RETIRED");
          hint(frame, errors, "2023-08-10", IssueType.BUSINESSRULE, element.line(), element.col(), path, false, I18nConstants.MSG_DEPENDS_ON_RETIRED, type, vurl);
        }
        break;
      case DRAFT:
        if (frame.getSettings().isWarnOnDraftOrExperimental() && !DependencyStatus.isDraftSuppressed(ex, frame.getSettings()) && !frame.getSession().getStatusWarnings().contains(vurl+":Draft")) {
          frame.getSession().getStatusWarnings().add(vurl+":Draft");
          hint(frame, errors, "2023-08-10", IssueType.BUSINESSRULE, element.line(), element.col(), path, false, I18nConstants.MSG_DEPENDS_ON_DRAFT, type, vurl);
        }
        break;
      default:
        break;
      }
    }
    // an example can use experimental content
    if (frame.getSettings().isWarnOnDraftOrExperimental() && !frame.isExample() && source != null && ex.getExperimental() && !source.getExperimental()
        && !sourceStatus.isEnded()) {
      if (!frame.getSession().getStatusWarnings().contains(vurl+":Experimental")) {
        frame.getSession().getStatusWarnings().add(vurl+":Experimental");
        hint(frame, errors, "2023-08-10", IssueType.BUSINESSRULE, element.line(), element.col(), path, false, I18nConstants.MSG_DEPENDS_ON_EXPERIMENTAL, type, vurl);
      }
    }
    return ok;
  }


  protected boolean bpCheck(ValidationFrame frame, List<ValidationMessage> errors, IssueType invalid, int line, int col, String literalPath, boolean test, String message, Object... theMessageArguments) {
    if (frame.getSettings().getBpWarnings() != null) {
      switch (frame.getSettings().getBpWarnings()) {
        case Error:
          rule(frame, errors, NO_RULE_DATE, invalid, line, col, literalPath, test, message, theMessageArguments);
          return test;
        case Warning:
          warning(frame, errors, NO_RULE_DATE, invalid, line, col, literalPath, test, message, theMessageArguments);
          return true;
        case Hint:
          hint(frame, errors, NO_RULE_DATE, invalid, line, col, literalPath, test, message, theMessageArguments);
          return true;
        default: // do nothing
          break;
      }
    }
    return true;
  }


  protected boolean isKnownUsage(ValidationFrame frame, UsageContext usage) {
    for (UsageContext t : frame.getSettings().getUsageContexts()) {
      if (usagesMatch(usage, t)) {
        return true;
      }
    }
    return isJurisdictionUsage(frame, usage);
  }

  private static final String USAGE_CONTEXT_TYPE = "http://terminology.hl7.org/CodeSystem/usage-context-type";

  /**
   * The jurisdiction the caller validates in (-jurisdiction) is a use context too: usage-context-type#jurisdiction,
   * with the value a code from urn:iso:std:iso:3166 or the UN M49 code system (see ValueSet/jurisdiction).
   * It matches when any coding in the usage's value has the same system and code as the declared jurisdiction.
   */
  private boolean isJurisdictionUsage(ValidationFrame frame, UsageContext usage) {
    Coding j = frame.getSettings().getJurisdiction();
    if (j == null || !j.hasSystem() || !j.hasCode() || !JurisdictionUtilities.isJurisdiction(j.getSystem())) {
      return false;
    }
    if (!usage.hasCode() || !USAGE_CONTEXT_TYPE.equals(usage.getCode().getSystem()) || !"jurisdiction".equals(usage.getCode().getCode())) {
      return false;
    }
    if (!usage.hasValueCodeableConcept()) {
      return false;
    }
    for (Coding c : usage.getValueCodeableConcept().getCodingList()) {
      if (j.getSystem().equals(c.getSystem()) && j.getCode().equals(c.getCode())) {
        return true;
      }
    }
    return false;
  }

  private boolean usagesMatch(UsageContext usage, UsageContext t) {
    if (usage.hasCode() && t.hasCode() && usage.hasValue() && t.hasValue()) {
      boolean codeMatches = usage.getCode().matches(t.getCode());
      if (codeMatches) {
        if (usage.getValue().fhirType().equals(t.getValue().fhirType())) {
          switch (usage.getValue().fhirType()) {
          case "CodeableConcept": 
            for (Coding uc : usage.getValueCodeableConcept().getCodingList()) {
              for (Coding tc : t.getValueCodeableConcept().getCodingList()) {
                boolean codingMatches = uc.matches(tc);
                if (codingMatches) {
                  return true;
                }
              }
            }
            case "Quantity":
              return false; // for now
            case "Range":
              return false; // for now
            case "Reference":
              return false; // for now
          }
        }
      }
    }
    return false;
  }

  public IValidationPolicyAdvisor getPolicyAdvisor() {
    return policyAdvisor;
  }

  public void setPolicyAdvisor(IValidationPolicyAdvisor advisor) {
    if (advisor == null) {
      throw new Error("Cannot set advisor to null");
    }
    this.policyAdvisor = advisor;
  }


  protected InstanceValidator validator() {
    if (this instanceof InstanceValidator) {
      return (InstanceValidator) this;
    } else {
      return (InstanceValidator) parent;
    }
  }

  // testing only, and transient
  public void setXverManager(XVerExtensionManager value) {
    xverManager = value;
  }


  protected String determineId(String path, Element element) {
    if (element == null) {
      return null;
    }
    if (path.endsWith("]")) {
      path = path.substring(0, path.lastIndexOf("["));
    }
    switch (path) {
      case "StructureDefinition.snapshot.element": return element.getNamedChildValue("id", "path");
      case "StructureDefinition.differential.element": return element.getNamedChildValue("id", "path");
      case "SearchParameter": return element.getNamedChildValue("code");
      default:
        if (path.contains(".")) {
          return determineId(path.substring(0, path.lastIndexOf(".")), element.getParentForValidator());
        } else {
          return null;
        }
    }
  }

}