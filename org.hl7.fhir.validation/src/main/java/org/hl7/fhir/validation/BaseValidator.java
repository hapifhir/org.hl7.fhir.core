package org.hl7.fhir.validation;


import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.apache.commons.lang3.StringUtils;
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
import org.hl7.fhir.model.utilities.ValueSetUtilities;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.conformance.profile.SnapshotGenerator;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.FragmentIndex.FragmentMatch;
import org.hl7.fhir.services.elementmodel.FragmentIndex.FragmentMatchKind;
import org.hl7.fhir.services.elementmodel.JsonParser;
import org.hl7.fhir.services.fhirpath.ExpressionNode;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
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
import org.hl7.fhir.utilities.*;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.instance.advisor.BasePolicyAdvisorForFullValidation;
import org.hl7.fhir.validation.instance.utils.BundleIndex;
import org.hl7.fhir.validation.instance.utils.IndexedElement;
import org.hl7.fhir.validation.instance.utils.NodeStack;
import org.hl7.fhir.validation.service.utils.ValidationLevel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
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
   * To check (raised in the review of the refactor):
   * - DateTimeUtil.applyDatePrecision (utilities) maps precision 10 to the date only, and throws for 12. If FHIRPath
   *   defines 10 and 12 as hour and minute, lowBoundary(10) and lowBoundary(12) are wrong. Predates the refactor (it
   *   is next to a fix in it).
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
  private volatile boolean sealed;


  public BaseValidator(IWorkerContext context, @Nullable XVerExtensionManager xverManager) {
    super();
    this.context = context;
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

  protected boolean doingWarnings(ValidationFrame frame) {
    return doingLevel(frame, IssueSeverity.WARNING);
  }

  private boolean doingHints(ValidationFrame frame) {
    return doingLevel(frame, IssueSeverity.INFORMATION);
  }

  protected String urlRegex;
  // urlRegex, compiled once: it's checked for every bundle entry and reference
  protected Pattern urlPattern;

  /** the messages that say that a code is not in a value set, or that this couldn't be confirmed */
  private static final Set<String> VS_CHECK_MESSAGES = Set.of(
      I18nConstants.TERMINOLOGY_TX_CONFIRM_1_CC, I18nConstants.TERMINOLOGY_TX_CONFIRM_2_CC, I18nConstants.TERMINOLOGY_TX_CONFIRM_3_CC,
      I18nConstants.TERMINOLOGY_TX_CONFIRM_4a, I18nConstants.TERMINOLOGY_TX_CONFIRM_5, I18nConstants.TERMINOLOGY_TX_CONFIRM_6,
      I18nConstants.TERMINOLOGY_TX_NOVALID_1_CC, I18nConstants.TERMINOLOGY_TX_NOVALID_2_CC, I18nConstants.TERMINOLOGY_TX_NOVALID_3_CC,
      I18nConstants.TERMINOLOGY_TX_NOVALID_4, I18nConstants.TERMINOLOGY_TX_NOVALID_5, I18nConstants.TERMINOLOGY_TX_NOVALID_6,
      I18nConstants.TERMINOLOGY_TX_NOVALID_7, I18nConstants.TERMINOLOGY_TX_NOVALID_8, I18nConstants.TERMINOLOGY_TX_NOVALID_9,
      I18nConstants.TERMINOLOGY_TX_NOVALID_10, I18nConstants.TERMINOLOGY_TX_NOVALID_11, I18nConstants.TERMINOLOGY_TX_NOVALID_12,
      I18nConstants.TERMINOLOGY_TX_NOVALID_13, I18nConstants.TERMINOLOGY_TX_NOVALID_14, I18nConstants.TERMINOLOGY_TX_NOVALID_15,
      I18nConstants.TERMINOLOGY_TX_NOVALID_16, I18nConstants.TERMINOLOGY_TX_NOVALID_17, I18nConstants.TERMINOLOGY_TX_NOVALID_18);

  /**
   * Whether the policy advisor said not to make the check that this terminology message reports, for the coded
   * content that is being checked now (see IValidationPolicyAdvisor.policyForCodedContent). A check that isn't made
   * has passed
   */
  protected boolean notCheckedForCodedContent(ValidationFrame frame, String messageId) {
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> policy = frame.getCodedPolicy();
    if (policy == null || messageId == null) {
      return false;
    }
    if (VS_CHECK_MESSAGES.contains(messageId)) {
      // the code is not in the value set (or that couldn't be confirmed)
      return !policy.contains(IValidationPolicyAdvisor.CodedContentValidationAction.VSCheck);
    }
    if (messageId.startsWith("UNKNOWN_CODESYSTEM")) {
      return !policy.contains(IValidationPolicyAdvisor.CodedContentValidationAction.NotFound);
    }
    return false;
  }

  /** as notCheckedForCodedContent, for an issue that the terminology service returned, by its tx-issue-type */
  protected boolean notCheckedForCodedContent(ValidationFrame frame, OperationOutcome.OperationOutcomeIssueComponent issue) {
    EnumSet<IValidationPolicyAdvisor.CodedContentValidationAction> policy = frame.getCodedPolicy();
    if (policy == null || !issue.hasDetails()) {
      return false;
    }
    for (Coding c : issue.getDetails().getCodingList()) {
      if ("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type".equals(c.getSystem()) && c.hasCode()) {
        IValidationPolicyAdvisor.CodedContentValidationAction action = null;
        switch (c.getCode()) {
        case "not-in-vs": action = IValidationPolicyAdvisor.CodedContentValidationAction.VSCheck; break;
        case "this-code-not-in-vs": action = IValidationPolicyAdvisor.CodedContentValidationAction.VSCheckThisCode; break;
        case "not-found": action = IValidationPolicyAdvisor.CodedContentValidationAction.NotFound; break;
        case "invalid-code": action = IValidationPolicyAdvisor.CodedContentValidationAction.InvalidCode; break;
        case "invalid-display":
        case "display-comment": action = IValidationPolicyAdvisor.CodedContentValidationAction.InvalidDisplay; break;
        case "cannot-infer": action = IValidationPolicyAdvisor.CodedContentValidationAction.CannotInfer; break;
        case "code-rule": action = IValidationPolicyAdvisor.CodedContentValidationAction.CodeRule; break;
        case "vs-invalid": action = IValidationPolicyAdvisor.CodedContentValidationAction.VSInvalid; break;
        case "status-check": action = IValidationPolicyAdvisor.CodedContentValidationAction.StatusCheck; break;
        default: break; // anything else is always reported
        }
        if (action != null && !policy.contains(action)) {
          return true;
        }
      }
    }
    return false;
  }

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

  /**
   * Record that an element is being validated against a profile. The signpost always goes in the frame's record of
   * what was validated (ValidationFrame.getSignposts()), and it's also reported as an information message, if those
   * are being reported
   */
  public ValidationMessage signpost(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, IssueType type, int line, int col, String path, String theMessage, Object... theMessageArguments) {
    String message = context.formatMessage(theMessage, theMessageArguments);
    ValidationMessage signpost = addValidationMessage(frame, errors, ruleDate, type, line, col, path, message, IssueSeverity.INFORMATION, theMessage).setSignpost(true);
    frame.addSignpost(signpost);
    return signpost;
  }

  protected boolean txHint(ValidationFrame frame, List<ValidationMessage> errors, String ruleDate, String txLink, String diagnostics, IssueType type, int line, int col, String path, boolean thePass, String theMessage, Object... theMessageArguments) {
    if (!thePass && notCheckedForCodedContent(frame, theMessage)) {
      return true;
    }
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
    if (!thePass && doingErrors(frame) && !isSuppressedValidationMessage(path, invId, theMessageArguments)) {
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
    if (!thePass && notCheckedForCodedContent(frame, theMessage)) {
      return true;
    }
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
    return warning(frame, errors, "2025-07-07", IssueType.NOTSUPPORTED, stack, batchOk, I18nConstants.VALUESET_TXVER_BATCH_NOT_SUPPORTED,
      txInfo.getTestVersion() == null ? "Not Known" : txInfo.getTestVersion(), system, txInfo.getServer());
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
    if (!thePass && notCheckedForCodedContent(frame, msg)) {
      return true;
    }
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
    if (issue.hasExpression() && issue.getExpressionList().get(0).getValue() != null && issue.getExpressionList().get(0).getValue().contains(".")) {
      path = path + dropHead(issue.getExpressionList().get(0).getValue());
    }
    // a server can leave out code or severity (though they're required); that's not a reason to fail
    IssueType code = issue.getCode() == null ? IssueType.UNKNOWN : IssueType.fromCode(issue.getCode().toCode());
    IssueSeverity severity = issue.getSeverity() == null ? IssueSeverity.ERROR : IssueSeverity.fromCode(issue.getSeverity().toCode());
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

  /**
   * The longest text of a decimal in an instance that is parsed as it is. The time it takes to parse a decimal goes up
   * with the square of the number of digits (seconds for a million of them), and an instance can have any number of them.
   * Longer text is worked on as text (see decimalPlaces and compareDecimal)
   */
  private static final int MAX_DECIMAL_TEXT = 1000;

  /**
   * The number of decimal places that the value of a decimal has: 1.50 has 2, and 1.5e1 (which is 15) has none
   */
  protected int decimalPlaces(String v) {
    if (Utilities.noString(v)) {
      return 0;
    }
    try {
      if (v.length() > MAX_DECIMAL_TEXT) {
        // the same answer, from the text: the digits after the decimal point, less the exponent
        int exp = indexOfExponent(v);
        int dot = v.lastIndexOf('.', exp);
        long places = (dot < 0 ? 0 : exp - dot - 1) - readExponent(v, exp);
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, places));
      }
      return Math.max(0, new java.math.BigDecimal(v).scale());
    } catch (NumberFormatException e) {
      return v.contains(".") ? v.length() - v.lastIndexOf(".") - 1 : 0;
    }
  }

  /**
   * Compares the value of a decimal from an instance, given as text, with a limit: less than 0, 0, or more than 0 as the
   * value is less than, the same as, or more than the limit.
   *
   * Text that is longer than MAX_DECIMAL_TEXT isn't parsed as it is. It is compared by its first MAX_DECIMAL_TEXT
   * significant digits, and if that says it is the same as the limit, by whether any of the digits left out is not 0:
   * that is the same answer as comparing all of it
   *
   * @throws NumberFormatException if the text is not a decimal
   */
  protected int compareDecimal(String value, java.math.BigDecimal limit) {
    if (value.length() <= MAX_DECIMAL_TEXT) {
      return new java.math.BigDecimal(value).compareTo(limit);
    }
    boolean negative = value.startsWith("-");
    int start = negative || value.startsWith("+") ? 1 : 0;
    int exp = indexOfExponent(value);
    StringBuilder digits = new StringBuilder(); // the first significant digits
    long pointShift = 0; // how many of the digits from the first significant one are before the decimal point (less than 0: zeros after it) 
    boolean seenPoint = false;
    boolean droppedNonZero = false;
    for (int i = start; i < exp; i++) {
      char ch = value.charAt(i);
      if (ch == '.') {
        if (seenPoint) {
          throw new NumberFormatException("Two decimal points");
        }
        seenPoint = true;
      } else if (ch < '0' || ch > '9') {
        throw new NumberFormatException("Not a digit: " + ch);
      } else if (digits.length() == 0 && ch == '0') {
        if (seenPoint) {
          pointShift--;
        }
      } else if (digits.length() < MAX_DECIMAL_TEXT) {
        digits.append(ch);
        if (!seenPoint) {
          pointShift++;
        }
      } else {
        if (!seenPoint) {
          pointShift++;
        }
        if (ch != '0') {
          droppedNonZero = true;
        }
      }
    }
    if (digits.length() == 0) {
      return java.math.BigDecimal.ZERO.compareTo(limit);
    }
    // the value is 0.[digits] x 10^(pointShift + exponent)
    long scale = digits.length() - pointShift - readExponent(value, exp);
    int c;
    if (scale > Integer.MAX_VALUE) {
      c = java.math.BigDecimal.ZERO.compareTo(limit); // too small to be anything but next to 0
      if (c == 0) {
        c = negative ? -1 : 1;
      }
      return c;
    } else if (scale < Integer.MIN_VALUE) {
      return negative ? -1 : 1; // too large to be anything but beyond the limit
    }
    java.math.BigDecimal v = new java.math.BigDecimal(new java.math.BigInteger(digits.toString()), (int) scale);
    c = (negative ? v.negate() : v).compareTo(limit);
    if (c == 0 && droppedNonZero) {
      c = negative ? -1 : 1;
    }
    return c;
  }

  /** where the exponent of a decimal starts in its text (the e or E), or the length of the text if it has none */
  private int indexOfExponent(String v) {
    for (int i = 0; i < v.length(); i++) {
      char ch = v.charAt(i);
      if (ch == 'e' || ch == 'E') {
        return i;
      }
    }
    return v.length();
  }

  /**
   * the exponent of a decimal, that starts at exp in its text (see indexOfExponent). 0 if it has none
   *
   * @throws NumberFormatException if it's not a whole number, or it's beyond anything that a decimal could have
   */
  private long readExponent(String v, int exp) {
    if (exp >= v.length()) {
      return 0;
    }
    String s = v.substring(exp + 1);
    if (s.length() > MAX_DECIMAL_TEXT) {
      throw new NumberFormatException("The exponent is too long");
    }
    long value = Long.parseLong(s);
    if (value > Integer.MAX_VALUE || value < Integer.MIN_VALUE) {
      throw new NumberFormatException("The exponent is out of range");
    }
    return value;
  }

  /**
   * The value of a numeric extension (integer, decimal etc). null if the element doesn't have the extension, or the
   * extension has no value (only an id or extensions, which is legal), or the value isn't a number, or it's a number
   * with so many digits or such an exponent (1e1000000000) that it's no use as a limit: intValue() and longValue() say
   * that is 0, and how long they take to say so depends on the version of java
   */
  protected java.math.BigDecimal readNumberExtension(org.hl7.fhir.model.core.Element e, String url) {
    String s = ExtensionUtilities.readStringExtension(e, url);
    if (s == null) {
      return null;
    }
    try {
      java.math.BigDecimal value = new java.math.BigDecimal(s.trim());
      return FHIRPathEngine.isNormalSizeDecimal(value) ? value : null;
    } catch (NumberFormatException ex) {
      return null;
    }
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
    if (!thePass && notCheckedForCodedContent(frame, msg)) {
      return true;
    }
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
          if (c.getId() != null && c.getId().equals(reference.substring(1)) && (c instanceof ValueSet))
            return (ValueSet) c;
        }
        return null;
      } else {
        reference = ValueSetUtilities.pinValueSet(reference, context.getExpansionParameters());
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
    if (up.length >= 2 && rp.length >= 1 && context.getResourceNames().contains(up[up.length - 2]) && context.getResourceNames().contains(rp[0])) {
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

  protected Base resolveInBundle(ValidationFrame frame, String url, Element bnd) {
    if (bnd == null)
      return null;
    if (bnd.fhirType().equals(BUNDLE)) {
      // the first entry (in bundle order) that matches by fullUrl or by Type/id
      BundleIndex index = BundleIndex.forBundle(frame.getSession(), bnd);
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
    BundleIndex index = BundleIndex.forBundle(frame.getSession(), bundle);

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
          ok = context.typeServices().isCanonicalResource(tt);
        }
        if (!ok && stack != null && !frame.getBundleErrorsNoted().contains(source)) {
          frame.getBundleErrorsNoted().add(source);
          hintOrError(frame, !isWarning, errors, NO_RULE_DATE, IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND, ref, name);
        }
        return null;
      } else if (el.size() == 1) {
        if (fragment != null && stack != null) { // no stack: resolving only, nothing is reported (and there's nowhere to report it)
          int i = countFragmentMatches(frame, el.get(0), fragment); // todo (GDG Sept 2026): should this pass in NodeStack?
          if (i == 0) {
            frame.getBundleErrorsNoted().add(source);
            hintOrError(frame, isNLLink, errors, NO_RULE_DATE, IssueType.NOTFOUND, stack, false, I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND_FRAGMENT, ref, fragment, name);
          } else if (i > 1) {
            frame.getBundleErrorsNoted().add(source);
            rule(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, I18nConstants.BUNDLE_BUNDLE_ENTRY_FOUND_MULTIPLE_FRAGMENT, i, ref, fragment, name);
          }
        }
        return el.get(0);
      } else {
        if (stack != null && !frame.getBundleErrorsNoted().contains(source)) {
          frame.getBundleErrorsNoted().add(source);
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
          if (stack != null && !frame.getBundleErrorsNoted().contains(source)) {
            frame.getBundleErrorsNoted().add(source);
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
                } else if (stack != null && !frame.getBundleErrorsNoted().contains(source)) {
                  frame.getBundleErrorsNoted().add(source);
                  if (u == null) {
                    rulePlural(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, el.size(), I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND_CANNOT, ref, name, CommaSeparatedStringBuilder.join(",", Utilities.sorted(tl)), fullUrl);
                  } else {
                    rulePlural(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, el.size(), I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND_APPARENT, ref, name, u, CommaSeparatedStringBuilder.join(",", Utilities.sorted(tl)));
                  }
                }
              } else if (stack != null && !frame.getBundleErrorsNoted().contains(source)) {
                if (ALLOW_TRANSIENT_BASE_REFERENCES && isTransientUrl(fullUrl) && el.size() == 1 && isTransientUrl(el.get(0).getNamedChildValue(FULL_URL, false))) {
                  return el.get(0);
                }
                frame.getBundleErrorsNoted().add(source);
                if (u == null) {
                  rulePlural(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, el.size(), I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND_CANNOT, ref, name, CommaSeparatedStringBuilder.join(",", Utilities.sorted(tl)), fullUrl);
                } else {
                  rulePlural(frame, errors, "2023-11-15", IssueType.INVALID, stack, false, el.size(), I18nConstants.BUNDLE_BUNDLE_ENTRY_NOTFOUND_APPARENT, ref, name, u, CommaSeparatedStringBuilder.join(",", Utilities.sorted(tl)));
                }
              }
            } else {
              if (stack != null && !frame.getBundleErrorsNoted().contains(source)) {
                frame.getBundleErrorsNoted().add(source);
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
    if (element.isResource()) {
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
    if (element.isResource()) {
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
    if (count == 0 && element.isResource()) {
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
    Element p = element.getParent();
    if (p != null) {
      Element b = p.getParent();
      if (b != null && b.fhirType().equals("Bundle")) {
        return b;
      }
    }
    return null;
  }

  /**
   * Everywhere the fragment could resolve to inside the element, in document order. The list can't be modified.
   * The index this reads from is kept in the session (see ValidatorSession.getFragmentIndex)
   */
  protected List<FragmentMatch> findFragmentMatches(ValidationFrame frame, Element element, String fragment) {
    return frame.getSession().getFragmentIndex(element).find(fragment);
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
    if (p.length < 2) {
      return null; // not a [type]/[id] reference (e.g. urn:uuid:...), so there's no type to find in it
    }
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
      rule(frame, errors, NO_RULE_DATE, IssueType.REQUIRED, -1, -1, path, Utilities.existsInList(type, "batch", "transaction", "batch-response", "transaction-response") || path.startsWith("Bundle.signature"), I18nConstants.BUNDLE_BUNDLE_FULLURL_MISSING);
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

    BundleIndex index = BundleIndex.forBundle(frame.getSession(), bundle);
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

    // the query is checked as it is written, not decoded: an = or an & that is part of a value has to be escaped
    // (%3D, %26), and then it is not one that separates anything
    int count = 0;
    int start = 0;
    while (start <= query.length()) {
      int end = query.indexOf('&', start);
      if (end == -1) {
        end = query.length();
      }
      String pair = query.substring(start, end);
      start = end + 1;
      if (pair.isEmpty()) {
        continue;
      }
      int eq = pair.indexOf('=');
      if (eq == -1) {
        return false; // a name with no value
      }
      // (the name is decoded - given%3Aexact is given:exact. The value is not: see above)
      String name;
      try {
        name = Utilities.URLDecode(pair.substring(0, eq));
      } catch (Exception e) {
        return false; // not a valid escape
      }
      if (!SEARCH_URL_PARAM_NAME.matcher(name).matches()) {
        return false;
      }
      if (!SEARCH_URL_PARAM_VALUE.matcher(pair.substring(eq + 1)).matches()) {
        return false;
      }
      count++;
    }
    return count > 0;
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

  /**
   * The definition of a cross-version extension, which the validator makes when one is first asked for, and adds to
   * the context. Two calls that meet the same extension at the same time may both make it; only one of them is added
   * (see addToContext), and both get that one
   */
  private StructureDefinition makeXverDefn(String url) {
    StructureDefinition existing = context.fetchResource(StructureDefinition.class, url);
    if (existing != null) {
      return existing;
    }
    StructureDefinition defn = xverDefn(url);
    SnapshotGenerator.generate(context, defn);
    return addToContext(defn);
  }

  /**
   * Adds a definition that was fetched during a call to the context, unless the context has one for its (versioned)
   * url already, and returns the one the context has: this one, or the one that was there first.
   *
   * The lock is the context, not this validator, because it's the context that mustn't be given the same definition
   * twice (it throws, unless it allows duplicates), and more than one validator can be using a context. The context
   * doesn't use itself as a lock (it has its own, inside), so this only makes validators wait for each other.
   *
   * The slow part is done before the lock is taken: a sealed context needs a snapshot on what it's given, and
   * generating one can mean asking a terminology server. Two threads may both do that, for the same definition (each
   * with an object of its own: see below for when they have the same object); it is only the adding that they take
   * turns at
   */
  protected StructureDefinition addToContext(StructureDefinition sd) {
    StructureDefinition known = context.fetchResource(StructureDefinition.class, sd.getVersionedUrl());
    if (known != null) {
      return known;
    }
    if (context.isSealed()) {
      // One thread at a time for this definition: it may be an object that other threads have too (what a session
      // keeps from the fetcher is used by every call in the session), and two of them generating its snapshot at the
      // same time leave it with one that is wrong. Threads that have objects of their own don't wait for each other
      synchronized (sd) {
        if (!sd.hasSnapshot()) {
          try {
            SnapshotGenerator.generate(context, sd);
          } catch (Exception e) {
            // the context tries again when it's added, and says so if it can't
          }
        }
      }
    }
    synchronized (context) {
      StructureDefinition existing = context.fetchResource(StructureDefinition.class, sd.getVersionedUrl());
      if (existing != null) {
        return existing;
      }
      context.getManager().cacheResource(sd);
      return sd;
    }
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
          return makeXverDefn(url);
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
          return makeXverDefn(url);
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
        case R4B:
          org.hl7.fhir.r4b.model.Resource r4b = new org.hl7.fhir.r4b.formats.JsonParser().parse(json);
          rN = org.hl7.fhir.convertors.factory.VersionConvertorFactory_43_N.convertResource(r4b);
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
      if (!Utilities.noString(start) && !isThisOrLaterVersion(start, ver)) {
        return false;
      }
    }
    if (ext.hasExtension(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END)) {
      String end = ext.getExtensionString(ExtensionDefinitions.EXT_FHIRVERSION_SPECIFIC_USE_END);
      if (!Utilities.noString(end) && !isThisOrLaterVersion(ver, end)) {
        return false;
      }
    }
    return true;
  }

  /**
   * VersionUtilities.isThisOrLater() to the minor version, for the versions in a version-specific-use extension. A value
   * there that is not a version is not a limit (it's an error in the extension, where the extension is validated)
   */
  private boolean isThisOrLaterVersion(String criteria, String candidate) {
    try {
      return VersionUtilities.isThisOrLater(criteria, candidate, VersionUtilities.VersionPrecision.MINOR);
    } catch (FHIRException e) {
      return true;
    }
  }

  /**
   * VersionUtilities.compareVersions() for the versions in a version-specific-use extension: 0 if one of them is not
   * a version, so that it is not a limit (it's an error in the extension, where the extension is validated)
   */
  protected int compareVersionsForSpecificUse(String ver1, String ver2) {
    try {
      return VersionUtilities.compareVersions(ver1, ver2);
    } catch (FHIRException e) {
      return 0;
    }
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
        // (the first time in the session - for whichever thread gets there first - or in this call: see firstStatusWarning)
        if (frame.firstStatusWarning(vurl+":DEPRECATED")) {
          Extension ext = ex.getExtensionByUrl(ExtensionDefinitions.EXT_STANDARDS_STATUS);
          ext = ext == null || !ext.hasValue() ? null : ext.getValue().getExtensionByUrl(ExtensionDefinitions.EXT_STANDARDS_STATUS_REASON);
          String note = ext == null || !ext.hasValue() ? null : MarkDownProcessor.markdownToPlainText(ext.getValue().primitiveValue());

          hint(frame, errors, "2023-08-10", IssueType.BUSINESSRULE, element.line(), element.col(), path, false,
            Utilities.noString(note) ? I18nConstants.MSG_DEPENDS_ON_DEPRECATED : I18nConstants.MSG_DEPENDS_ON_DEPRECATED_NOTE, type, vurl, note);
        }
        break;
      case WITHDRAWN:
        if (frame.firstStatusWarning(vurl+":WITHDRAWN")) {
          hint(frame, errors, "2023-08-10", IssueType.BUSINESSRULE, element.line(), element.col(), path, false, I18nConstants.MSG_DEPENDS_ON_WITHDRAWN, type, vurl);
        }
        break;
      case RETIRED:
        if (frame.firstStatusWarning(vurl+":RETIRED")) {
          hint(frame, errors, "2023-08-10", IssueType.BUSINESSRULE, element.line(), element.col(), path, false, I18nConstants.MSG_DEPENDS_ON_RETIRED, type, vurl);
        }
        break;
      case DRAFT:
        if (frame.getSettings().isWarnOnDraftOrExperimental() && !DependencyStatus.isDraftSuppressed(ex, frame.getSettings()) && frame.firstStatusWarning(vurl+":Draft")) {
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
      if (frame.firstStatusWarning(vurl+":Experimental")) {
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
    checkNotSealed("policy advisor");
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
    checkNotSealed("cross-version extension manager");
    xverManager = value;
  }

  /**
   * Seals the validator: the end of setting it up. The services it uses (the fetcher, the policy advisor, the profile
   * usage tracker, the signature services, the cross-version extension manager) are settled while it's being set up,
   * on one thread. Once it's sealed their setters throw, so they can't change under a call that is running, and every
   * thread that validates sees the same ones.
   *
   * Whoever owns the validator decides when, and whether: nothing insists on it. Seal it before calling validate() from
   * more than one thread, and before those threads are started. Sealing doesn't make the services thread safe - they
   * are called from every thread that validates, and have to look after that themselves.
   *
   * The context has to be sealed first (it has a seal() of its own, which is what makes what it holds safe to read
   * from more than one thread). A sealed validator on a context that isn't sealed would only look ready for that, so
   * this throws if the context isn't sealed.
   *
   * There's no unsealing. Sealing a sealed validator does nothing. The settings are not part of this: they belong to
   * the session (see ValidatorSession).
   *
   * @throws IllegalStateException if the validator's context has not been sealed
   */
  public void seal() {
    if (sealed) {
      return;
    }
    if (!context.isSealed()) {
      throw new IllegalStateException("The validator can't be sealed, because its context isn't sealed: seal the context first");
    }
    sealed = true;
  }

  /** whether this validator - or the one it is working for - has been sealed (see seal()) */
  public boolean isSealed() {
    return sealed || (parent != null && parent.isSealed());
  }

  /** the setters for the things that are settled when the validator is set up call this, and throw once it's sealed */
  protected void checkNotSealed(String what) {
    if (isSealed()) {
      throw new IllegalStateException("The validator is sealed, and its services can't be changed (" + what + ")");
    }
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
          return determineId(path.substring(0, path.lastIndexOf(".")), element.getParent());
        } else {
          return null;
        }
    }
  }

}