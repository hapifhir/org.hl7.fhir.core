package org.hl7.fhir.standalone.terminology.validation;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.NoTerminologyServiceException;
import org.hl7.fhir.exceptions.TerminologyServiceException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionDesignationComponent;
import org.hl7.fhir.model.core.CodeSystem.ConceptPropertyComponent;
import org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode;
import org.hl7.fhir.model.core.Enumerations.FilterOperator;
import org.hl7.fhir.model.core.Enumerations.PublicationStatus;
import org.hl7.fhir.model.core.OperationOutcome.IssueType;
import org.hl7.fhir.model.core.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.core.ValueSet.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.CodeSystemUtilities;
import org.hl7.fhir.model.utilities.CodingUtilities;
import org.hl7.fhir.model.utilities.DependencyStatus;
import org.hl7.fhir.model.utilities.OperationOutcomeUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.utilities.ValueSetUtilities;
import org.hl7.fhir.model.utilities.VersionAlgorithm;
import org.hl7.fhir.services.elementmodel.LanguageUtils;
import org.hl7.fhir.services.terminology.*;
import org.hl7.fhir.standalone.context.BaseWorkerContext;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientManager;
import org.hl7.fhir.standalone.terminology.expansion.KnownProperties;
import org.hl7.fhir.standalone.terminology.expansion.PropertyFilter;
import org.hl7.fhir.standalone.terminology.providers.CodeSystemProvider;
import org.hl7.fhir.standalone.terminology.providers.SpecialCodeSystem;
import org.hl7.fhir.standalone.terminology.providers.URICodeSystem;
import org.hl7.fhir.standalone.terminology.utilities.StoredExpansionChecker;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyOperationContext;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyOperationContext.TerminologyServiceProtectionException;
import org.hl7.fhir.standalone.terminology.utilities.ValueSetProcessBase;
import org.hl7.fhir.utilities.i18n.AcceptLanguageHeader.LanguagePreference;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.i18n.LanguageTag;
import org.hl7.fhir.utilities.i18n.subtag.LanguageSubtagRegistry;
import org.hl7.fhir.utilities.regex.RegexTimeout;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.utilities.*;

import java.io.IOException;
import java.util.concurrent.TimeoutException;
import java.util.*;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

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


@Slf4j
public class ValueSetValidator extends ValueSetProcessBase {

  public static final String NO_TRY_THE_SERVER = "The local terminology server cannot handle this request";
  private static final boolean EXPAND_AFTER_VALIDATION_WHEN_INFERRING = false;
  private TerminologyServiceErrorClass unknownSystemError;

  public class StringWithCodes {
    private OpIssueCode code;
    private String message;
    private String messageId;
    protected StringWithCodes(OpIssueCode code, String message, String messageId) {
      super();
      this.code = code;
      this.message = message;
      this.messageId = messageId;
    }
    public OpIssueCode getCode() {
      return code;
    }
    public String getMessage() {
      return message;
    }
    public String getMessageId() {return messageId;}
  }

  private ValueSet valueset;
  private List<ConceptSetComponent> allIncludes; // see allIncludes()
  private Map<String, ValueSetValidator> inner = new HashMap<>();
  private ValidationOptions options;
  private ValidationContextCarrier localContext;
  private List<CodeSystem> localSystems = new ArrayList<>();
  protected Parameters expansionParameters;
  private TerminologyClientManager tcm;
  @Getter
  @Setter
  private Set<String> unknownSystems;
  // the version of the code system that the include being checked resolved to (see codeInValueSet)
  private String includeResolvedVersion;
  private Boolean expansionAnswers; // see expansionAnswers()
  private Set<String> unknownValueSets = new HashSet<>();
  @Setter
  @Getter
  private boolean throwToServer;
  // required supplements to code systems we have no full copy of, which the server applies when it checks their codes
  private Set<String> serverAppliedSupplements = new HashSet<>();
  // the supplements the value sets that import this one ask for (see getVs): they apply to this value set's code
  // systems too, since a value set's supplements go down to the value sets it imports, but this one doesn't have to
  // use them
  private List<String> inheritedSupplements = new ArrayList<>();
  // the supplements the value sets this one imports ask for, by code system (see supplementsInScope)
  private Map<String, List<String>> importedSupplements = new HashMap<>();
  private LanguageSubtagRegistry registry;
  private Set<String> checkedVersionCombinations = new HashSet<>();


  public ValueSetValidator(BaseWorkerContext context, TerminologyOperationContext opContext, ValidationOptions options, ValueSet source, Parameters expansionProfile, TerminologyClientManager tcm, LanguageSubtagRegistry registry) {
    super(context, opContext);
    this.valueset = source;
    // a copy, since checkValueSetOptions() sets the value set's language on it, which must not leak to the caller
    this.options = options.copy();
    this.expansionParameters = expansionProfile;
    this.tcm = tcm;
    this.registry = registry;
    analyseValueSet();
  }
  
  public ValueSetValidator(BaseWorkerContext context, TerminologyOperationContext opContext, ValidationOptions options, ValueSet source, ValidationContextCarrier ctxt, Parameters expansionProfile, TerminologyClientManager tcm, LanguageSubtagRegistry registry) {
    super(context, opContext);
    this.valueset = source;
    this.options = options.copy();
    this.options.setEnglishOk(true);
    this.localContext = ctxt;
    this.expansionParameters = expansionProfile;
    for (Parameters.ParametersParameterComponent pp : this.expansionParameters.getParameterList()) {
      if ("useSupplement".equals(pp.getName()) && pp.hasValue() && pp.getValue().primitiveValue() != null) {
        requiredSupplements.add(pp.getValue().primitiveValue());
      }
    }
    this.tcm = tcm;
    this.registry = registry;
    analyseValueSet();
  }

  private void analyseValueSet() {
    opContext.note("analyse");
    if (valueset != null) {
      opContext.note("vs = "+valueset.getVersionedUrl());
      // when the compose can't be used (there isn't one, it has a modifier extension, or a code system it includes
      // isn't available - see storedExpansionIsTheAnswer), membership is the stored expansion's: only if it was
      // made the way this request needs (StoredExpansionChecker). If it wasn't, there's no answer: the request is
      // refused. A modifier extension in a compose that isn't used doesn't matter
      boolean stored = storedExpansionIsTheAnswer(valueset, context.isNoTerminologyServer(), expansionParameters);
      checkValueSetModifiers(valueset, stored);
      if (stored) {
        StoredExpansionChecker.Problem problem = StoredExpansionChecker.problem(valueset,
          StoredExpansionChecker.Request.fromParameters(expansionParameters).setActiveOnly(options.isActiveOnly()), false, this::versionsMatch);
        if (problem != null) {
          throw failWithRequestIssue(IssueType.NOTSUPPORTED, OpIssueCode.VSProcessing, null, problem.getMsgId(), problem.params(StoredExpansionChecker.label(valueset)));
        }
      }
      expansionAnswers = stored; // what expansionAnswers() works out: if there's a problem, the request was refused
      opContext.seeContext(contextName(valueset));
      addOwnSupplements(valueset, requiredSupplements);

      if (!requiredSupplements.isEmpty()) {
        for (ConceptSetComponent inc : valueset.getCompose().getIncludeList()) {
          if (inc.hasSystem()) {
            checkCodeSystemResolves(inc);
          }
        }
        for (ConceptSetComponent inc : valueset.getCompose().getExcludeList()) {
          if (inc.hasSystem()) {
            checkCodeSystemResolves(inc);
          }
        }
      }
    } else {
      opContext.note("vs = null");
    }

    if (localContext != null) {
      if (valueset != null) {
        for (ConceptSetComponent i : valueset.getCompose().getIncludeList()) {
          analyseComponent(i, "inc"+i);
        }
        for (ConceptSetComponent i : valueset.getCompose().getExcludeList()) {
          analyseComponent(i, "exc"+i);
        }
      }
    }
    opContext.note("analysed");
  }

  private void checkCodeSystemResolves(ConceptSetComponent c) {
    CodeSystem csa = context.fetchCodeSystem(c.getSystem(), ExtensionUtilities.getVersionResolutionRules(c.getSystemElement()));
    VersionAlgorithm va = csa == null ? VersionAlgorithm.Unknown : VersionAlgorithm.fromType(csa.getVersionAlgorithm());
    ElementHolder vssrc = new ElementHolder();
    String version = determineVersion(c.getSystem(), c.getVersionElement(), va, vssrc);
    CodeSystem cs = resolveCodeSystem(c.getSystem(), version, vssrc.getElement(), valueset);
    if (cs == null || (cs.getContent() != CodeSystemContentMode.COMPLETE && cs.getContent() != CodeSystemContentMode.FRAGMENT)) {
      serverAppliedSupplements.addAll(supplementsFor(c.getSystem(), version));
    }
    if (cs == null) {
      // well, it doesn't really matter at this point. Mainly we're triggering the supplement analysis to happen 
      opContext.note("Unable to resolve "+c.getSystem()+"#"+version);
    } else {
      checkVersion(null, false, c.getSystem(), cs.getVersion(), va, null);
    }
  }

  private void analyseComponent(ConceptSetComponent i, String name) {
    opContext.deadCheck("analyse Component "+name);
    if (i.getSystemElement().hasExtension(ExtensionDefinitions.EXT_VALUESET_SYSTEM)) {
      String ref = i.getSystemElement().getExtensionString(ExtensionDefinitions.EXT_VALUESET_SYSTEM);
      if (ref.startsWith("#")) {
        String id = ref.substring(1);
        for (ValidationContextCarrier.ValidationContextResourceProxy t : localContext.getResources()) {
          CodeSystem cs = (CodeSystem) t.loadContainedResource(id, CodeSystem.class);
          if (cs != null) {
            localSystems.add(cs);
          }
        }
      } else {        
        throw new Error("Not done yet #2: "+ref);
      }
    }    
  }

  public ValidationResult validateCode(CodeableConcept code) throws FHIRException {
    return validateCode("CodeableConcept", code);
  }
  
  public ValidationResult validateCode(String path, CodeableConcept code) throws FHIRException {
    opContext.deadCheck("validate "+code.toString());
    checkValueSetOptions();

    // first, we validate the codings themselves
    ValidationProcessInfo info = new ValidationProcessInfo();
    
    if (throwToServer) {
      checkValueSetLoad(info);
    }

    CodeableConcept vcc = new CodeableConcept();
    List<ValidationResult> resList = new ArrayList<>();
    Map<Integer, List<OperationOutcomeIssueComponent>> unresolvedSystemIssues = new HashMap<>();
    Set<Integer> matchedCodings = new HashSet<>();
    // each coding's own result, by index, so that the status (inactive) of the coding that is
    // returned can be reported - and only that coding's: an inactive coding that is not the
    // one returned gets its warning, but does not make the returned code inactive
    Map<Integer, ValidationResult> codingResults = new HashMap<>();
    int foundIndex = -1;
    // set when a server couldn't say whether a coding is valid, or in the value set: unless another coding is, the
    // answer isn't known
    String serverFailure = null;
    
    if (!options.isMembershipOnly()) {
      int i = 0;
      for (Coding c : code.getCodingList()) {
        if (!c.hasSystem()) {
          // the mark only stops the message being given twice (the coding is validated again for a max value set, say):
          // a coding with no system is never validated as if it had one
          if (!c.hasUserData(UserDataNames.tx_val_sys_error)) {
            c.setUserData(UserDataNames.tx_val_sys_error, true);
            // see the note in validateCode(String, Coding): no system and no code is one problem
            String noneMsgId = c.hasCode() ? I18nConstants.CODING_HAS_NO_SYSTEM__CANNOT_VALIDATE : I18nConstants.CODING_HAS_NO_SYSTEM_OR_CODE__CANNOT_VALIDATE;
            String invalidDataMsg = context.formatMessage(noneMsgId);
            info.addIssue(makeIssue(IssueSeverity.WARNING, IssueType.INVALID, path+".coding["+i+"]",
              invalidDataMsg, OpIssueCode.InvalidData, null, noneMsgId));
          }
        } else {
          checkExpansion(c);
          checkInclude(c);
          String workingVersion = valueset == null ? c.getVersion() : getCodeSystemVersionFromValueSet(c.getSystem(), c.getVersion(), c.getCode(), c.getDisplay());
          CodeSystem csa = context.fetchCodeSystem(c.getSystem(), VersionResolutionRules.defaultRule());
          VersionAlgorithm va = csa == null ? VersionAlgorithm.Unknown : VersionAlgorithm.fromType(csa.getVersionAlgorithm());
          ElementHolder vssrc = new ElementHolder();
          String version = determineVersion(c.getSystem(), c.getVersionElement(), va, vssrc);
          // codes of some code systems are left to a terminology server (SNOMED CT, LOINC and others: what is loaded
          // for them is a placeholder, and its version is not a version of the code system). With no server, such a
          // coding is not checked, and that is all that is said about it
          boolean needsServer = context.isNoTerminologyServer() && c.hasCode() && ValueSetUtilities.isServerSide(c.getSystem());
          CodeSystem cs = needsServer ? null : resolveCodeSystem(c.getSystem(), version != null ? version : workingVersion, vssrc.getElement(), valueset);

          ValidationResult res = null;
          if (cs != null) {
            // a coding whose code system version fails the check is a problem with that coding: the
            // other codings are still validated
            checkVersion(path+".coding["+i+"]", versionStated(va, cs.getVersion(), valueset == null ? null : workingVersion, c.getVersion()), c.getSystem(), cs.getVersion(), va, info.getIssues());
          }
          if (!isLocallyValidatable(cs)) {
            if (!c.hasCode() && (cs != null || !isSystemAnotherResource(c.getSystem()))) {
              // there is no code to look up, so whether the code system is known is beside the point:
              // report the missing code rather than asking (a server) about the code system. A system
              // that is really a ValueSet (or some other resource) is reported as such below
              if (cs != null) {
                checkCanonical(info.getIssues(), path, cs, valueset);
                checkVersionNeeded(info.getIssues(), path+".coding["+i+"]", c, cs);
              }
              res = noCodeProvided(path+".coding["+i+"]", cs == null ? c.getSystem() : cs.getUrl(), cs == null ? c.getVersion() : cs.getVersion());
            } else if (cs == null && expansionAnswers() && !isSystemAnotherResource(c.getSystem())) {
              // the code system isn't available, but the value set's expansion says what's in it, as for a
              // Coding (#2664): a code in the expansion is taken at face value; one that isn't, isn't in the
              // value set (codeInValueSet, below)
              if (checkExpansion(c)) {
                res = new ValidationResult(c.getSystem(), version != null ? version : workingVersion, new ConceptDefinitionComponent().setCode(c.getCode()).setDisplay(c.getDisplay()), c.getDisplay());
                vcc.addCoding(new Coding().setCode(c.getCode()).setVersion(res.getVersion()).setSystem(c.getSystem()).setDisplay(c.getDisplay()));
              } else {
                res = new ValidationResult(c.getSystem(), version != null ? version : workingVersion, null, null);
              }
            } else if (context.isNoTerminologyServer()) {
              if (needsServer) {
                String msg = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_NEEDS_SERVER, c.getSystem());
                unknownSystems.add(c.getSystem());
                res = new ValidationResult(IssueSeverity.ERROR, msg,
                  makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, path+".coding["+i+"].system", msg, OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM_NEEDS_SERVER)).setUnknownSystems(unknownSystems);
              } else if (cs != null) {
                // the code system is known, but what is here has no codes to check against (not-present, say).
                // That is not a code system that could not be found
                String msg = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_NO_CONTENT, cs.getVersionedUrl(), cs.getContent().toCode());
                unknownSystems.add(c.getSystem());
                res = new ValidationResult(IssueSeverity.ERROR, msg,
                  makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, path+".coding["+i+"].system", msg, OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM_NO_CONTENT)).setUnknownSystems(unknownSystems);
              } else if (c.hasVersion()) {
                String msg = getUnknownCodeSystemMessage(c.getSystem(), c.getVersion());
                res = new ValidationResult(IssueSeverity.ERROR, msg,
                  makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, path+".coding["+i+"].system", msg, OpIssueCode.NotFound, null, getUnknownCodeSystemMessageId(c.getSystem(), c.getVersion()))).setUnknownSystems(unknownSystems);
                // the version the coding names isn't known, so the code is looked for in the version that is used
                // in its place (the one the value set uses, or the latest), as it is for a Coding, and as a
                // terminology server does. If that version doesn't have the code, that is said as well
                CodeSystem fallback = c.hasCode() ? resolveCodeSystem(c.getSystem(), workingVersion == null || workingVersion.equals(c.getVersion()) ? null : workingVersion, null, valueset) : null;
                if (fallback != null && fallback.getContent() == CodeSystemContentMode.COMPLETE && !fallback.hasUserData(UserDataNames.tx_cs_special)
                    && findCodeInConcept(fallback.getConceptList(), c.getCode(), fallback.getCaseSensitive()) == null && CodeSystemUtilities.findReservedCodeConcept(fallback, c.getCode()) == null) {
                  String msgId = fallback.hasVersion() ? I18nConstants.UNKNOWN_CODE_IN_VERSION : I18nConstants.UNKNOWN_CODE_IN;
                  String cmsg = fallback.hasVersion() ? context.formatMessage(msgId, c.getCode(), fallback.getUrl(), fallback.getVersion()) : context.formatMessage(msgId, c.getCode(), fallback.getUrl());
                  res.getIssues().addAll(makeIssue(IssueSeverity.ERROR, IssueType.CODEINVALID, path+".coding["+i+"].code", cmsg, OpIssueCode.InvalidCode, null, msgId));
                }
              } else if (version == null){
                String msg = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM, c.getSystem(), c.getVersion());
                unknownSystems.add(c.getSystem());
                res = new ValidationResult(IssueSeverity.ERROR, msg,
                  makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, path+".coding["+i+"].system", msg, OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM)).setUnknownSystems(unknownSystems);
              } else {
                Set<String> versions = resolveCodeSystemVersions(c.getSystem());
                String msg;
                if (!versions.isEmpty()) {
                  msg = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_VERSION, c.getSystem(), version, presentVersionList(versions));
                } else {
                  msg = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_VERSION_NONE, c.getSystem(), version);
                }
                unknownSystems.add(c.getSystem()+"|"+version);
                res = new ValidationResult(IssueSeverity.ERROR, msg,
                  makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, path+".coding["+i+"].system", msg, OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM_VERSION)).setUnknownSystems(unknownSystems);

              }
              // a coding that couldn't be checked - its code system could not be found, has no codes here, or
              // is left to a server - doesn't make a CodeableConcept invalid when another coding is in the value set
              unresolvedSystemIssues.put(i, res.getIssues());
            } else {
              res = context.validateCode(options.withNoClient(), c, null);
              if (res.getErrorClass() == TerminologyServiceErrorClass.SERVER_ERROR) {
                serverFailure = res.getMessage();
              }
              if (res.isOk()) {
                vcc.addCoding(new Coding().setCode(res.getCode()).setVersion(res.getVersion()).setSystem(res.getSystem()).setDisplay(res.getDisplay()));
              }
              for (OperationOutcomeIssueComponent iss : res.getIssues()) {
                if (iss.getSeverity() == org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR && iss.getDetails().hasCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "not-found")) {
                  iss.setSeverity(org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.WARNING);
                  res.setSeverity(IssueSeverity.WARNING);
                }
                iss.resetPath("Coding", path+".coding["+i+"]");
              }
              if (res.isInactive()) {
                String status = res.getStatus();
                if (status == null) {
                  status = "inactive";
                }
                String msg = context.formatMessage(I18nConstants.INACTIVE_CONCEPT_FOUND, status, c.getCode());
                res.getIssues().addAll(makeIssue(IssueSeverity.WARNING, IssueType.BUSINESSRULE, path, msg, OpIssueCode.CodeComment, res.getServer(), I18nConstants.INACTIVE_CONCEPT_FOUND));
                res.mineIssues(res.getIssues());
              }
            }
          } else if (cs.getContent() == CodeSystemContentMode.SUPPLEMENT || cs.hasSupplements()) {
            String msg = context.formatMessage(I18nConstants.CODESYSTEM_CS_NO_SUPPLEMENT, cs.getVersionedUrl());
            res = new ValidationResult(IssueSeverity.ERROR, msg,
              makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, path+".coding["+i+"].system", msg, OpIssueCode.InvalidData, null, I18nConstants.CODESYSTEM_CS_NO_SUPPLEMENT));
          } else {
            c.setUserData(UserDataNames.TX_ASSOCIATED_CODESYSTEM, cs);

            checkCanonical(info.getIssues(), path, cs, valueset);
            checkVersionNeeded(info.getIssues(), path+".coding["+i+"]", c, cs);
            res = validateCode(path+".coding["+i+"]", c, cs, vcc, info);
          }
          info.getIssues().addAll(res.getIssues());
          if (res != null) {
            resList.add(res);
            codingResults.put(i, res);
            if (!res.isOk() && !res.messageIsInIssues()) {
              // no message ids here
              if (res.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED) {
                info.getIssues().addAll(makeIssue(IssueSeverity.WARNING, IssueType.NOTFOUND, path+".coding["+i+"]", res.getMessage(), OpIssueCode.NotFound, res.getServer(), null));
              } else if (res.getErrorClass() == TerminologyServiceErrorClass.SERVER_ERROR) {
                // the coding couldn't be checked, which doesn't make it invalid
                info.getIssues().addAll(makeIssue(IssueSeverity.WARNING, IssueType.EXCEPTION, path+".coding["+i+"]", res.getMessage(), OpIssueCode.VSProcessing, res.getServer(), null));
              } else {
                info.getIssues().addAll(makeIssue(res.getSeverity(), IssueType.CODEINVALID, path+".coding["+i+"]", res.getMessage(), OpIssueCode.InvalidCode, res.getServer(), null));
              }
            }
          } 
        }
        i++;
      }
    }
    Coding foundCoding = null;
    String msg = null;
    Boolean result = false;
    if (valueset != null) {
      CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ");
      List<String> cpath = new ArrayList<>();
      
      int i = 0;
      for (Coding c : code.getCodingList()) {
        String cs = (c.getSystem() == null ? "'" : "'"+c.getSystem()+(c.hasVersion() ? "|"+c.getVersion() : ""))+"#"+c.getCode()+(c.hasDisplay() ? " ('"+c.getDisplay()+"')" : "")+"'";
        String cs2 = c.getSystem()+(c.hasVersion() ? "|"+c.getVersion() : "");
        cpath.add(path+".coding["+i+"]");
        b.append(cs2);
        // a coding with no code has nothing to look up, so the value set has nothing to say
        // about it. The missing code is already reported against the coding, and "not in the
        // value set" on top of that is a second complaint about the same absence
        Boolean ok;
        try {
          // (nor is a coding with no system in a value set: a code on its own has no defined meaning, even if it
          // looks like one of the codes the value set lists)
          ok = c.hasCode() && c.hasSystem() ? codeInValueSet(path+".coding["+i+"]", c.getSystem(), c.getVersion(), c.getVersion(), c.getCode(), c.getDisplay(), info) : Boolean.FALSE;
        } catch (ServerCheckFailedException e) {
          serverFailure = e.getMessage();
          ok = null;
        }
        if (ok == null && result != null && result == false) {
          result = null;
        } else if (ok != null && ok) {
          result = true;
          matchedCodings.add(i);
          // Report the FIRST matching coding, not the last: when a CodeableConcept
          // has several valid codings, the code/system/version/display echoed back
          // are those of the earliest coding that validated. vcc still accumulates
          // every valid coding below; only foundCoding is locked to the first.
          if (foundCoding == null) {
            foundCoding = c.copy(Base.COPY_NOTHING);
            foundIndex = i;
            foundCoding.setVersion(info.getFoundVersion());
          }
          if (!options.isMembershipOnly()) {
            vcc.addCoding().setSystem(c.getSystem()).setVersion(info.getFoundVersion()).setCode(c.getCode());
          }
        }
        if (ok == null || !ok) {
          vcc.removeCoding(c.getSystem(), c.getVersion(), c.getCode());          
        }
        if (ok != null && !ok && c.hasCode()) {
          msg = context.formatMessage(I18nConstants.NONE_OF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_ONE, null, valueset.getVersionedUrl(), cs);
          info.getIssues().addAll(makeIssue(IssueSeverity.INFORMATION, IssueType.CODEINVALID, path+".coding["+i+"].code", msg, OpIssueCode.ThisNotInVS, null, I18nConstants.NONE_OF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_ONE));
        }
        i++;
      }
      if (result == null) {
//        String msgid = null;
//        if (!unknownValueSets.isEmpty()) {
//          msgid = I18nConstants.UNABLE_TO_CHECK_IF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_VS;
//          msg = context.formatMessage(msgid, valueset.getVersionedUrl(), CommaSeparatedStringBuilder.join(", ", unknownValueSets));
//        } else {
//          msgid = I18nConstants.UNABLE_TO_CHECK_IF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_CS;
//          msg = context.formatMessage(msgid, valueset.getVersionedUrl(), b.toString());
//        }
//        info.getIssues().addAll(makeIssue(IssueSeverity.WARNING, unknownSystems.isEmpty() && unknownValueSets.isEmpty() ? IssueType.CODEINVALID : IssueType.NOTFOUND, null, msg, OpIssueCode.VSProcessing, null, msgid));
      } else if (!result) {
        // to match Ontoserver
        OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(null, org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR, org.hl7.fhir.model.core.OperationOutcome.IssueType.CODEINVALID);
        iss.getDetails().setText(context.formatMessage(I18nConstants.TX_GENERAL_CC_ERROR_MESSAGE, valueset.getVersionedUrl()));
        iss.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", OpIssueCode.NotInVS.toCode(), null);
        iss.addExtension(ExtensionDefinitions.EXT_ISSUE_MSG_ID, new StringType(I18nConstants.TX_GENERAL_CC_ERROR_MESSAGE));
        info.getIssues().add(iss);

//        msg = context.formatMessagePlural(code.getCoding().size(), I18nConstants.NONE_OF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_, valueset.getVersionedUrl(), b.toString());
//        info.getIssues().addAll(makeIssue(IssueSeverity.ERROR, IssueType.CODEINVALID, code.getCoding().size() == 1 ? path+".coding[0].code" : path, msg));
      }
    }

    if (vcc.hasCoding() && code.hasText()) {
      vcc.setText(code.getText());
    }
    // A required binding on a CodeableConcept is satisfied when ANY coding is in the value
    // set, so a coding whose code system could not be resolved must not veto a membership
    // that another coding has confirmed. It is still reported, as a warning (see #2272).
    // This is only about combining the codings: asked about that coding on its own, the
    // answer is still an error, which is what the terminology servers return.
    // With no value set (CodeSystem $validate-code), it's the same for a coding that is valid in its
    // own code system: the CodeableConcept is valid by that coding, whatever order the codings are in
    Set<Integer> validCodings = valueset != null ? matchedCodings : validCodings(codingResults);
    if (serverFailure != null && validCodings.isEmpty()) {
      return new ValidationResult(IssueSeverity.ERROR, serverFailure,
        makeIssue(IssueSeverity.ERROR, IssueType.EXCEPTION, path, serverFailure, OpIssueCode.VSProcessing, null, null)).setErrorClass(TerminologyServiceErrorClass.SERVER_ERROR);
    }
    for (Integer idx : unresolvedSystemIssues.keySet()) {
      // ... but only for a coding OTHER than the one that matched: an unresolvable system or
      // version on the coding that satisfied membership is still that coding's own error.
      if (!validCodings.isEmpty() && !validCodings.contains(idx)) {
        Coding uc = code.getCodingList().get(idx);
        // and it gets its own message: the one used when nothing could be validated says "the code
        // cannot be validated", which reads here as though the whole CodeableConcept had failed.
        String msg1 = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_CODING_NOT_CHECKED,
            uc.getSystem()+(uc.hasVersion() ? "|"+uc.getVersion() : ""));
        for (OperationOutcomeIssueComponent iss : unresolvedSystemIssues.get(idx)) {
          if (iss.getSeverity() == org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR) {
            iss.setSeverity(org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.WARNING);
            // with no value set, the message stays "could not be found": the other one says
            // another coding is in the value set, and there isn't one. And a message that says the code
            // system is known, but can't be used here, stays as it is
            String issId = iss.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID);
            // ... and so does one that says the code is not in the version that was used in place of the one the
            // coding names: it's about the code, and the text for a code system that could not be found would lose that
            if (valueset != null && !I18nConstants.UNKNOWN_CODESYSTEM_NO_CONTENT.equals(issId) && !I18nConstants.UNKNOWN_CODESYSTEM_NEEDS_SERVER.equals(issId)
                && !I18nConstants.UNKNOWN_CODE_IN_VERSION.equals(issId) && !I18nConstants.UNKNOWN_CODE_IN.equals(issId)) {
              iss.getDetails().setText(msg1);
              iss.removeExtension(ExtensionDefinitions.EXT_ISSUE_MSG_ID);
              iss.addExtension(ExtensionDefinitions.EXT_ISSUE_MSG_ID, new StringType(I18nConstants.UNKNOWN_CODESYSTEM_CODING_NOT_CHECKED));
            }
          }
        }
      }
    }

    if (!checkRequiredSupplements(info)) {
      return new ValidationResult(IssueSeverity.ERROR, info.getIssues().get(info.getIssues().size()-1).getDetails().getText(), info.getIssues());
    } else if (info.hasErrors()) {
      ValidationResult res = new ValidationResult(IssueSeverity.ERROR, invalidDataMessage(info.getIssues()), info.getIssues());
      if (foundCoding != null) {
        ConceptDefinitionComponent cd = new ConceptDefinitionComponent(null, foundCoding.getCode());
        cd.setDisplay(lookupDisplay(foundCoding));
        res.setDefinition(cd);
        res.setSystem(foundCoding.getSystem());
        res.setVersion(foundCoding.hasVersion() ? foundCoding.getVersion() : foundCoding.hasUserData(UserDataNames.TX_ASSOCIATED_CODESYSTEM) ? ((CodeSystem) foundCoding.getUserData(UserDataNames.TX_ASSOCIATED_CODESYSTEM)).getVersion() : null);
        res.setDisplay(cd.getDisplay());
      } else if (info.getFoundVersion() != null && !"CodeableConcept".equals(path)) {
        res.setVersion(info.getFoundVersion());
      }
      if (info.getErr() != null) {
        res.setErrorClass(info.getErr());
      } else if (unknownSystemError != null && !saysCodeIsUnknown(info.getIssues())) {
        res.setErrorClass(unknownSystemError);
      } else if (valueset == null && failedOnlyOnUnknownSystems(codingResults, unresolvedSystemIssues)) {
        // CodeSystem $validate-code where no coding could be checked because none of their code
        // systems is known: the unknown systems are why the result is false (x-caused-by-unknown-system)
        res.setErrorClass(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED);
      }
      res.setUnknownSystems(unknownSystems);
      res.addCodeableConcept(vcc);
      return setFoundStatus(res, codingResults, foundIndex);
    } else if (result == null) {
      return new ValidationResult(IssueSeverity.WARNING, null, info.getIssues());
    } else if (foundCoding == null && valueset != null) {
      return new ValidationResult(IssueSeverity.WARNING, null, info.getIssues()).addCodeableConcept(vcc);
    } else if (info.getIssues().size() > 0) {
      if (foundCoding == null) {
        IssueSeverity lvl = IssueSeverity.INFORMATION; 
        for (OperationOutcomeIssueComponent iss : info.getIssues()) {
          lvl = IssueSeverity.max(lvl, OperationOutcomeUtilities.convert(iss.getSeverity()));
        }
        if (valueset == null && vcc.hasCoding()) {
          // no value set (CodeSystem $validate-code), so there's no value set membership to find the
          // code: it's the coding that validated against its code system, the same as when there are
          // no issues (below). The issues are warnings or less (errors are handled above)
          Coding fc = vcc.getCodingFirstRep();
          ConceptDefinitionComponent cd = new ConceptDefinitionComponent(null, fc.getCode());
          cd.setDisplay(fc.getDisplay());
          return setFoundStatus(new ValidationResult(lvl, info.summaryList(), fc.getSystem(), getVersion(fc), cd, fc.getDisplay(), info.getIssues()).addCodeableConcept(vcc), codingResults, firstValidCoding(codingResults));
        }
        return new ValidationResult(lvl, null, info.getIssues());
      } else {
        String disp = lookupDisplay(foundCoding);
        ConceptDefinitionComponent cd = new ConceptDefinitionComponent(null, foundCoding.getCode());
        cd.setDisplay(disp);
        return setFoundStatus(new ValidationResult(IssueSeverity.WARNING, info.summaryList(), foundCoding.getSystem(), getVersion(foundCoding), cd, disp, info.getIssues()).addCodeableConcept(vcc), codingResults, foundIndex);
      }
    } else if (!result) {
      if (valueset != null) {
        throw new Error("This should never happen: no result but is value set");
      } else if (vcc.hasCoding()) {
        return new ValidationResult(vcc.getCodingFirstRep().getSystem(), getVersion(vcc.getCodingFirstRep()), new ConceptDefinitionComponent(null, vcc.getCodingFirstRep().getCode()).setDisplay(vcc.getCodingFirstRep().getDisplay()), vcc.getCodingFirstRep().getDisplay()).addCodeableConcept(vcc);
      } else {
        throw new Error("This should never happen: no result, no value set, no coding");
      }
    } else if (foundCoding != null) {
      ConceptDefinitionComponent cd = new ConceptDefinitionComponent(null, foundCoding.getCode());
      cd.setDisplay(lookupDisplay(foundCoding));
      return setFoundStatus(new ValidationResult(foundCoding.getSystem(), getVersion(foundCoding), cd, getPreferredDisplay(cd, null)).addCodeableConcept(vcc), codingResults, foundIndex);
    } else {
      throw new Error("This should never happen - ther response from the server could not be understood");
    }
  }

  /**
   * The inactive / status output parameters describe the code being returned, so on a
   * CodeableConcept they come from the result of the coding that was returned (the first that
   * validated), not from whichever coding happened to be inactive
   */
  /**
   * The indexes of the codings that are valid in their code system
   */
  private Set<Integer> validCodings(Map<Integer, ValidationResult> codingResults) {
    Set<Integer> res = new HashSet<>();
    for (Map.Entry<Integer, ValidationResult> e : codingResults.entrySet()) {
      if (e.getValue() != null && e.getValue().isOk()) {
        res.add(e.getKey());
      }
    }
    return res;
  }

  /** whether the issues say that a code is not a code of its code system (an error) */
  private boolean saysCodeIsUnknown(List<OperationOutcomeIssueComponent> issues) {
    for (OperationOutcomeIssueComponent iss : issues) {
      if (iss.getSeverity() == OperationOutcome.IssueSeverity.ERROR && iss.getDetails().hasCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", OpIssueCode.InvalidCode.toCode())) {
        return true;
      }
    }
    return false;
  }

  /**
   * true if there are codings whose code system could not be found, and every coding that isn't
   * valid is one of them: nothing failed except that the code systems aren't known
   */
  private boolean failedOnlyOnUnknownSystems(Map<Integer, ValidationResult> codingResults, Map<Integer, List<OperationOutcomeIssueComponent>> unresolvedSystemIssues) {
    if (unresolvedSystemIssues.isEmpty()) {
      return false;
    }
    for (Map.Entry<Integer, ValidationResult> e : codingResults.entrySet()) {
      if (e.getValue() != null && !e.getValue().isOk() && !unresolvedSystemIssues.containsKey(e.getKey())) {
        return false;
      }
    }
    return true;
  }

  /**
   * The index of the first coding that validated, or -1 if none did
   */
  private int firstValidCoding(Map<Integer, ValidationResult> codingResults) {
    int res = -1;
    for (Map.Entry<Integer, ValidationResult> e : codingResults.entrySet()) {
      if (e.getValue() != null && e.getValue().isOk() && (res == -1 || e.getKey() < res)) {
        res = e.getKey();
      }
    }
    return res;
  }

  private ValidationResult setFoundStatus(ValidationResult res, Map<Integer, ValidationResult> codingResults, int foundIndex) {
    ValidationResult fr = codingResults.get(foundIndex);
    if (fr != null && fr.isInactive()) {
      res.setStatus(true, fr.getStatus());
    }
    return res;
  }

  /**
   * The messages for the codings that could not even be looked at - no system, no code. They are
   * warnings, and ValidationResult's issue mining drops warnings as soon as there is an error to
   * report, but they are the reason the CodeableConcept did not validate, so they belong in the
   * message either way
   */
  private String invalidDataMessage(List<OperationOutcomeIssueComponent> issues) {
    List<String> msgs = new ArrayList<>();
    for (OperationOutcomeIssueComponent iss : issues) {
      if (iss.getSeverity() == org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.WARNING && iss.hasDetails()
          && iss.getDetails().hasCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", OpIssueCode.InvalidData.toCode())) {
        msgs.add(iss.getDetails().getText());
      }
    }
    return msgs.isEmpty() ? null : CommaSeparatedStringBuilder.join("; ", msgs);
  }

  private String getUnknownCodeSystemMessage(String system, String version) {
    Set<String> set = resolveCodeSystemVersions(system);
    String msg;
    if (set.isEmpty()) {
      msg = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_VERSION_NONE, system, version);
      unknownSystems.add(system);
    } else {
      msg = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_VERSION, system, version, presentVersionList(set));
      unknownSystemError = TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED;
      unknownSystems.add(system + "|" + version);
    }
    return msg;
  }

  private String getUnknownCodeSystemMessageId(String system, String version) {
    Set<String> set = resolveCodeSystemVersions(system);
    if (set.isEmpty()) {
      return I18nConstants.UNKNOWN_CODESYSTEM_VERSION_NONE;
    } else {
      return I18nConstants.UNKNOWN_CODESYSTEM_VERSION;
    }
  }

  private void checkValueSetLoad(ValidationProcessInfo info) {
    int serverCount = getServerLoad(info);
    // There's a trade off here: if we're going to hit the server inside the components, then
    // the amount of value set collateral we send is limited, but we pay the price of hitting 
    // the server multiple times. If, on the other hand, we give up on that, and hit the server 
    // directly, we have to send value set collateral (though we cache at the higher level)
    //
    // the cutoff value is chosen experimentally
    if (serverCount > 2) {
      throw new VSCheckerException("This value set is better processed on the server for performance reasons", null, true);
    }
  }

  private int getServerLoad(ValidationProcessInfo info) {
    int serverCount = 0;
    if (valueset != null) {
      for (ConceptSetComponent inc : valueset.getCompose().getIncludeList()) {
        serverCount = serverCount + checkValueSetLoad(inc, info);
      }
      for (ConceptSetComponent inc : valueset.getCompose().getExcludeList()) {
        serverCount = serverCount + checkValueSetLoad(inc, info);
      }
    }
    return serverCount;
  }
  
  private int checkValueSetLoad(ConceptSetComponent inc, ValidationProcessInfo info) {
    int serverCount = 0;
    for (UriType uri : inc.getValueSetList()) {
      String url = ValueSetUtilities.pinValueSet(uri.getValue(), expansionParameters);
      ValueSetValidator vsv = getVs(url, uri, info);
      serverCount += vsv.getServerLoad(info);
    }
    if (inc.hasSystem()) {
      CodeSystem cs = resolveCodeSystem(inc.getSystem(), inc.getVersion(), inc, valueset);
      if (cs == null || (cs.getContent() != CodeSystemContentMode.COMPLETE && cs.getContent() != CodeSystemContentMode.FRAGMENT)) {
        serverCount++;
      }
    }
    return serverCount;
  }

  private boolean checkRequiredSupplements(ValidationProcessInfo info) {
    // this asks whether each required supplement is available, not whether it's relevant to the code being checked. A
    // loaded supplement to an included code system is available whether or not that code system is loaded or a server
    // may be asked, so the ones for code systems that aren't loaded (or are only stubs) count here. A missing code
    // system is reported when a code from it is checked
    for (String s : serverAppliedSupplements) {
      seeUsedSupplement(s);
    }
    List<String> missingSupplements = checkForMissingSupplements();
    if (!missingSupplements.isEmpty()) {
      if (throwToServer && anySupplementOnlyOnServer(missingSupplements)) {
        // we don't have the supplement, but the ecosystem knows a server that does, so this has to be done
        // there. The routing takes the value set's required supplements into account, so it goes to a server
        // that knows them (e.g. the Infoway fr-CA supplement to v3 ActCode is on the Canadian server, not
        // tx.fhir.org). A supplement no one has is reported here, as before
        throw new FHIRException(NO_TRY_THE_SERVER);
      }
      String msg = context.formatMessagePlural(missingSupplements.size(), I18nConstants.VALUESET_SUPPLEMENT_MISSING, CommaSeparatedStringBuilder.build(missingSupplements));
      throw new TerminologyServiceProtectionException(msg, TerminologyServiceErrorClass.BUSINESS_RULE, IssueType.NOTFOUND, I18nConstants.VALUESET_SUPPLEMENT_MISSING, OpIssueCode.NotFound);
    }
    return missingSupplements.isEmpty();
  }


  private boolean valueSetDependsOn(String system, String version) {
    for (ConceptSetComponent inc : valueset.getCompose().getIncludeList()) {
      if (system.equals(inc.getSystem()) && (version == null || inc.getVersion() == null || version.equals(inc.getVersion()))) {
        return true;
      }
    }
    return false;
  }

  private String getVersion(Coding c) {
    if (c.hasVersion()) {
      return c.getVersion();
    } else if (c.hasUserData(UserDataNames.TX_ASSOCIATED_CODESYSTEM)) {
      return ((CodeSystem) c.getUserData(UserDataNames.TX_ASSOCIATED_CODESYSTEM)).getVersion();
    } else {
      return null;
    }
  }

  private String lookupDisplay(Coding c) {
    CodeSystem cs = resolveCodeSystem(c.getSystem(), c.getVersion(), null, valueset);
    if (cs != null) {
      ConceptDefinitionComponent cd = CodeSystemUtilities.findCode(cs.getConceptList(), c.getCode());
      if (cd != null) {
        return getPreferredDisplay(cd, cs); 
      }
    }
    return null;
  }

  /**
   * The supplements a value set asks for itself: with the valueset-supplement extension, and with useSupplement in a
   * valueset-expansion-parameter on its compose (as the expander reads it)
   */
  private static void addOwnSupplements(ValueSet vs, List<String> list) {
    for (Extension s : vs.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
      if (s.hasValue() && s.getValue().primitiveValue() != null && !list.contains(s.getValue().primitiveValue())) {
        list.add(s.getValue().primitiveValue());
      }
    }
    if (vs.hasCompose()) {
      for (Extension ext : vs.getCompose().getExtensionsByUrl(ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, ExtensionDefinitions.EXT_VS_EXP_PARAM_OLD)) {
        Extension value = ext.getExtensionByUrl("value");
        if ("useSupplement".equals(ext.getExtensionString("name")) && value != null && value.hasValue() && value.getValue().primitiveValue() != null
            && !list.contains(value.getValue().primitiveValue())) {
          list.add(value.getValue().primitiveValue());
        }
      }
    }
  }

  /**
   * The supplements that apply to a code system here: the value set's own (and the request's), and those of the value
   * sets that import this one. Where the value set doesn't include the code system itself, so that its codes are only
   * reached through the value sets it imports, the supplements those value sets ask for apply too: they apply to their
   * codes, as $expand shows them. A value set's supplements go down to the value sets it imports, and not up to the
   * value set that imports it, or across to that one's own includes (tx-ecosystem supplement-scope suite)
   */
  private List<String> supplementsInScope(String system) {
    List<String> imported = valueset == null || system == null ? null : importedSupplements.get(system);
    if (imported == null && valueset != null && system != null) {
      imported = new ArrayList<>();
      if (!includesSystem(valueset, system)) {
        collectImportedSupplements(valueset, imported, new HashSet<>());
      }
      importedSupplements.put(system, imported);
    }
    if (inheritedSupplements.isEmpty() && (imported == null || imported.isEmpty())) {
      return requiredSupplements;
    }
    List<String> res = new ArrayList<>(requiredSupplements);
    addAllDistinct(res, inheritedSupplements);
    addAllDistinct(res, imported);
    return res;
  }

  private static boolean includesSystem(ValueSet vs, String system) {
    for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
      if (system.equals(inc.getSystem())) {
        return true;
      }
    }
    return false;
  }

  private void collectImportedSupplements(ValueSet vs, List<String> list, Set<ValueSet> visited) {
    if (!visited.add(vs)) {
      return;
    }
    for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
      for (CanonicalType uri : inc.getValueSetList()) {
        // looked up here, not through getVs: that reports one that can't be found, when the code is checked against it.
        // As in collectIncludes, an import is resolved from the value set that makes it
        ValueSet ivs = context.findTxResource(ValueSet.class, ValueSetUtilities.pinValueSet(uri.getValue(), expansionParameters),
          ExtensionUtilities.getVersionResolutionRules(uri), null, vs);
        if (ivs != null) {
          addOwnSupplements(ivs, list);
          collectImportedSupplements(ivs, list, visited);
        }
      }
    }
  }

  public CodeSystem resolveCodeSystem(String system, String version, Element ctxt, Resource source) {
    checkNoSupplementWithCodeSystemUrl(system);
    List<String> supplements = supplementsInScope(system);
    for (CodeSystem t : localSystems) {
      if (t.getUrl().equals(system) && versionsMatch(version, t.getVersion())) {
        checkCodeSystemModifiers(t);
        return t;
      }
    }
    VersionResolutionRules rules = ExtensionUtilities.getVersionResolutionRules(ctxt);
    CodeSystem cs;
    try {
      cs = context.fetchSupplementedCodeSystem(system, rules, version, supplements, source);
    } catch (TerminologyServiceProtectionException e) {
      if (!I18nConstants.CODESYSTEM_CS_NO_SUPPLEMENT.equals(e.getMsgId())) {
        throw e;
      }
      // the system is a supplement's url. That's reported on the coding by whoever asked for this (they check
      // that what they get isn't a supplement), so they get the supplement itself
      cs = context.fetchResource(CodeSystem.class, system, rules, version, source);
    }
    if (cs == null) {
      cs = findSpecialCodeSystem(system, version);
    }
    if (cs == null) {
      // fetchResource, not findTxResource: CodeSystem content is never pulled from servers
      // to compute answers locally - see the limitations of use on IWorkerContext.findTxResource
      cs = context.fetchResource(CodeSystem.class, system, rules, version, source);
    }
    if (cs != null) {
      if (cs.hasUserData("supplements.installed")) {
        String[] installedSupplements = cs.getUserString("supplements.installed").split("\\,");
        for (String s : installedSupplements) {
          seeUsedSupplement(s);
        }
      }
    }

    // cs may be null - the code system could not be resolved. There is then nothing to
    // merge supplements into, and no cs.getUrl() to compare them against (see #2540)
    if (cs != null && !supplements.isEmpty()) {
      List<CodeSystem> additionalSupplements = new ArrayList<>();
      for (String s : supplements) {
        CodeSystem scs = context.fetchResource(CodeSystem.class, s, VersionResolutionRules.defaultRule());
        // a versioned CodeSystem.supplements (url|version) has to match too, and a supplement that
        // fetchSupplementedCodeSystem already merged must not be merged again (which would also
        // replace the record of what has been merged with only these ones)
        if (scs != null && CodeSystemUtilities.supplementApplies(scs, cs) && !CodeSystemUtilities.isSupplementMerged(cs, scs)) {
          additionalSupplements.add(scs);
        }
      }
      if (!additionalSupplements.isEmpty()) {
        cs = CodeSystemUtilities.mergeSupplements(cs, additionalSupplements);
      }
    }
    checkCodeSystemModifiers(cs);
    return cs;
  }

  // an unversioned supplement applies to every version, a versioned one only to that version - the same rule
  // as CanonicalResourceManager.getSupplements(url, version)
  private boolean anySupplementOnlyOnServer(List<String> supplements) {
    if (tcm == null) {
      return false;
    }
    for (String s : supplements) {
      if (tcm.isKnownToEcosystem(s) && context.fetchResource(CodeSystem.class, s, VersionResolutionRules.defaultRule()) == null) {
        return true;
      }
    }
    return false;
  }

  private List<String> supplementsFor(String system, String version) {
    List<String> res = new ArrayList<>();
    for (String s : requiredSupplements) {
      CodeSystem scs = context.fetchResource(CodeSystem.class, s, VersionResolutionRules.defaultRule());
      if (scs != null && Utilities.existsInList(scs.getSupplements(), system, CanonicalType.urlWithVersion(system, version))) {
        res.add(s);
      }
    }
    return res;
  }

  public Set<String> resolveCodeSystemVersions(String system) {
    Set<String> res = new HashSet<>();
    for (CodeSystem t : localSystems) {
      if (t.getUrl().equals(system) && t.hasVersion()) {
        res.add(t.getVersion());
      }
    }
    for (CodeSystem cs : context.fetchResourceVersions(CodeSystem.class, system)) {
      if (cs.hasVersion() && !cs.hasSupplements()) {
        res.add(cs.getVersion());
      }
    }
    return res;
  }

  private boolean versionsMatch(String versionTest, String versionActual) {
    return versionTest == null || versionActual == null || VersionUtilities.versionMatches(versionTest, versionActual);
  }

  public ValidationResult validateCode(Coding code) throws FHIRException {
    return validateCode("Coding", code); 
  }
  
  public ValidationResult validateCode(String path, Coding code) throws FHIRException {
    opContext.deadCheck("validate "+code.toString());
    checkValueSetOptions();
    
    String warningMessage = null;
    // when the code system is unknown, and the coding asks for a version of it (that the value set doesn't fix)
    String unknownVersionMessage = null;
    // first, we validate the concept itself

    ValidationResult res = null;
    boolean inExpansion = false;
    boolean inInclude = false;
    List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
    ValidationProcessInfo info = new ValidationProcessInfo(issues);
    checkCanonical(issues, path, valueset, valueset);

    String system = code.getSystem();
    if (!options.isMembershipOnly()) {
      if (system == null && !code.hasDisplay() && options.isGuessSystem()) { // dealing with just a plain code (enum)
        List<StringWithCodes> problems = new ArrayList<>();
        SystemWithVersion systemAndVersion = systemForCodeInValueSet(code.getCode(), problems);
        if (systemAndVersion == null) {
          if (problems.size() == 0) {
            throw new Error("Unable to resolve systems but no reason why"); // this is an error in the java code
          } else if (problems.size() == 1) {
            String msg = context.formatMessagePlural(1, I18nConstants.NONE_OF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_, valueset.getVersionedUrl(), "'" + code.toString() + "'");
            issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.CODEINVALID, "code", msg, OpIssueCode.NotInVS, null, I18nConstants.NONE_OF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_ONE));
            issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, "code", problems.get(0).getMessage(), problems.get(0).getCode(), null, problems.get(0).getMessageId()));
            return new ValidationResult(IssueSeverity.ERROR, problems.get(0).getMessage(), msg, issues);
          } else {
            CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder("; ");
            for (StringWithCodes s : problems) {
              b.append(s.getMessage());
            }
            ValidationResult vr = new ValidationResult(IssueSeverity.ERROR, b.toString(), null);
            for (StringWithCodes s : problems) {
              vr.getIssues().addAll(makeIssue(IssueSeverity.ERROR, IssueType.UNKNOWN, path, s.getMessage(), s.getCode(), vr.getServer(), s.getMessageId()));
            }
            return vr;
          }
        }
        if (!code.hasSystem()) {
          if (systemAndVersion != null) {
            system = systemAndVersion.system();
            code.setSystem(systemAndVersion.system());
            code.setVersion(systemAndVersion.version());
          } else if (options.isGuessSystem() && system == null && Utilities.isAbsoluteUrl(code.getCode())) {
            system = "urn:ietf:rfc:3986"; // this arises when using URIs bound to value sets
          }
        }
      }
      if (!code.hasSystem()) {
        // a coding with no system and no code at all (a display on its own, say) gets one message
        // about the pair of them, not one about the system and another about the code: there is
        // nothing there to validate, and saying so twice does not make it clearer
        String noneMsgId = code.hasCode() ? I18nConstants.CODING_HAS_NO_SYSTEM__CANNOT_VALIDATE : I18nConstants.CODING_HAS_NO_SYSTEM_OR_CODE__CANNOT_VALIDATE;
        res = new ValidationResult(IssueSeverity.WARNING, context.formatMessage(noneMsgId), null);
        if (!code.hasUserData(UserDataNames.tx_val_sys_error)) {
          code.setUserData(UserDataNames.tx_val_sys_error, true);
          res.getIssues().addAll(makeIssue(IssueSeverity.WARNING, IssueType.INVALID, path, context.formatMessage(noneMsgId), OpIssueCode.InvalidData, null, noneMsgId));
          res.mineIssues(res.getIssues());
        }
      } else {
        if (!Utilities.isAbsoluteUrl(system)) {
          String msg = context.formatMessage(I18nConstants.TERMINOLOGY_TX_SYSTEM_RELATIVE);
          issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.INVALID, path+".system", msg, OpIssueCode.InvalidData, null, I18nConstants.TERMINOLOGY_TX_SYSTEM_RELATIVE));
        }
        inExpansion = checkExpansion(code);
        inInclude = checkInclude(code);
        String workingVersion = valueset == null ? code.getVersion() : getCodeSystemVersionFromValueSet(system, code.getVersion(), code.getCode(), code.getDisplay());
        CodeSystem csa = context.fetchCodeSystem(system, VersionResolutionRules.defaultRule()); // get the latest
        VersionAlgorithm va = csa == null ? VersionAlgorithm.Unknown : VersionAlgorithm.fromType(csa.getVersionAlgorithm());
        String wv = determineVersion(path, system, null, workingVersion, code.getVersion(), issues, va);
        // the code system has to be resolved against the package of the value set that referenced it,
        // not against the master definitions: a value set from (say) hl7.fhir.uv.extensions.r3 means that
        // package's code system, and resolving the two from different packages produces spurious status
        // issues in checkCanonical below (e.g. a draft R3 core code system under a non-draft value set)
        CodeSystem cs = resolveCodeSystem(system, wv, null, valueset);
        if (!code.hasCode() && !isLocallyValidatable(cs) && (cs != null || !isSystemAnotherResource(system))) {
          // as for a CodeableConcept: with no code there is nothing to look up, so report the missing
          // code rather than an unknown code system (and don't go to the server to find out). A system
          // that is really a ValueSet (or some other resource) is reported as such below
          if (cs != null) {
            checkCanonical(issues, path, cs, valueset);
            checkVersionNeeded(issues, path, code, cs);
          }
          ValidationResult ncp = noCodeProvided(path, cs == null ? system : cs.getUrl(), cs == null ? code.getVersion() : cs.getVersion());
          ncp.setIssues(issues); // keeps any issues already found (e.g. a relative system), then this one
          return ncp;
        }
        if (cs == null) {
          OpIssueCode oic = OpIssueCode.NotFound;
          IssueType itype = IssueType.NOTFOUND;
          ValueSet vs = context.fetchResource(ValueSet.class, system, VersionResolutionRules.defaultRule());
          String msgid = null;
          if (vs != null) {
            msgid = I18nConstants.TERMINOLOGY_TX_SYSTEM_VALUESET2;
            warningMessage = context.formatMessage(I18nConstants.TERMINOLOGY_TX_SYSTEM_VALUESET2, system);  
            oic = OpIssueCode.InvalidData;
            itype = IssueType.INVALID;
          } else {
            Resource resX = context.fetchResource(Resource.class, system, VersionResolutionRules.defaultRule());
            if (resX != null && !"CodeSystem".equals(resX.fhirType())) {
              msgid = I18nConstants.TERMINOLOGY_TX_SYSTEM_OTHER_RESOURCE;
              warningMessage = context.formatMessage(I18nConstants.TERMINOLOGY_TX_SYSTEM_OTHER_RESOURCE, system, resX.fhirType());
              oic = OpIssueCode.InvalidData;
              itype = IssueType.INVALID;
            } else if (wv == null) {
              msgid = I18nConstants.UNKNOWN_CODESYSTEM;
              warningMessage = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM, system);
              if (!expansionAnswers()) {
                unknownSystems.add(system);
                if (code.hasVersion()) {
                  // the coding asks for a version of it too (that the value set doesn't fix): there's no such version either
                  unknownVersionMessage = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_VERSION_NONE, system, code.getVersion());
                }
              }
            } else {
              msgid = getUnknownCodeSystemMessageId(system, wv);
              warningMessage = getUnknownCodeSystemMessage(system, wv);
            }
          }
          String listedAs = oic == OpIssueCode.NotFound && !expansionAnswers() ? listedInAnotherCase(system, code.getCode()) : null;
          if (listedAs != null) {
            // the value set lists the code in another case: whether it's the same code depends on the code system
            msgid = I18nConstants.UNKNOWN_CODESYSTEM_CASE;
            warningMessage = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_CASE, wv == null ? system : system+"|"+wv, code.getCode(), listedAs, valueset.getVersionedUrl());
          }
          if (oic == OpIssueCode.NotFound && expansionAnswers()) {
            // the code system isn't available, but the value set's expansion says what's in it: the code is in the
            // value set if it's in the expansion (taken at face value, below), and not if it isn't (#2664)
          } else if (!inExpansion) {
            // (an expansion that doesn't answer - see expansionAnswers() - plays no part)
            issues.addAll(makeIssue(IssueSeverity.ERROR, itype, path+".system", warningMessage, oic, null, msgid));
            res = new ValidationResult(IssueSeverity.WARNING, warningMessage, issues);              
            if (code.hasVersion()) {
              res.setVersion(code.getVersion()); // the version asked for, though it can't be found
            }
            if (valueset == null) {
              throw new VSCheckerException(warningMessage, issues, TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED);
            } else {
              //              String msg = context.formatMessagePlural(1, I18nConstants.NONE_OF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_, valueset.getUrl(), code.toString());
              //              issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.INVALID, path, msg));
              // we don't do this yet
              // throw new VSCheckerException(warningMessage, issues); 
            }
          }
        } else {
          checkCanonical(issues, path, cs, valueset);
          checkVersionNeeded(issues, path, code, cs);
        }
        if (cs != null && (cs.hasSupplements() || cs.getContent() == CodeSystemContentMode.SUPPLEMENT)) {
          String msg = context.formatMessage(I18nConstants.CODESYSTEM_CS_NO_SUPPLEMENT, cs.getVersionedUrl());
          return new ValidationResult(IssueSeverity.ERROR, msg, makeIssue(IssueSeverity.ERROR, IssueType.INVALID, path+".system", msg, OpIssueCode.InvalidData, null, I18nConstants.CODESYSTEM_CS_NO_SUPPLEMENT));
        }
        if (cs!=null && cs.getContent() != CodeSystemContentMode.COMPLETE) {
          warningMessage = "Resolved system "+system+(cs.hasVersion() ? " (v"+cs.getVersion()+")" : "")+", but the definition ";
          switch (cs.getContent()) {
          case EXAMPLE:
            warningMessage = warningMessage +"only has example content";
            break;
          case FRAGMENT:
            warningMessage = warningMessage + "is only a fragment";
            break;
          case NOTPRESENT:
            warningMessage = warningMessage + "doesn't include any codes";
            break;
          case SUPPLEMENT:
            warningMessage = warningMessage + " is for a supplement to "+cs.getSupplements();
            break;
          default:
            break;
          }
          warningMessage = warningMessage + ", so the code has not been validated";
          if (cs.getContent() == CodeSystemContentMode.NOTPRESENT) {
            throw new VSCheckerException(warningMessage, null, TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED);
          }
          if (!options.isCheckCodeSystemExampleContent() && !inExpansion && cs.getContent() != CodeSystemContentMode.FRAGMENT) { // we're going to give it a go if it's a fragment
            throw new VSCheckerException(warningMessage, null, true);
          }
        }

        if (cs != null /*&& (cs.getContent() == CodeSystemContentMode.COMPLETE || cs.getContent() == CodeSystemContentMode.FRAGMENT)*/) {
          if (!(cs.getContent() == CodeSystemContentMode.COMPLETE || cs.getContent() == CodeSystemContentMode.FRAGMENT ||
              (options.isCheckCodeSystemExampleContent() && cs.getContent() == CodeSystemContentMode.EXAMPLE))) {
            if (inInclude) {
              ConceptReferenceComponent cc = findInInclude(code);
              if (cc != null) {
                // we'll take it on faith
                String disp = getPreferredDisplay(cc);
                res = new ValidationResult(system, cs.getVersion(), new ConceptDefinitionComponent().setCode(cc.getCode()).setDisplay(disp), disp);
                res.addMessage("Resolved system "+system+", but the definition is not complete, so assuming value set include is correct");
                return res;
              }
            }
            // we can't validate that here. 
            throw new FHIRException("Unable to evaluate based on code system with status = "+cs.getContent().toCode());
          }
          res = validateCode(path, code, cs, null, info);
          res.setIssues(issues);
        } else if (cs == null && inExpansion && expansionAnswers()) {
          for (ValueSetExpansionParameterComponent p : valueset.getExpansion().getParameterList()) {
            if ("used-supplement".equals(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null) {
              seeUsedSupplement(p.getValue().primitiveValue());
            }
          }
          // we just take the value set as face value then
          res = new ValidationResult(system, wv, new ConceptDefinitionComponent().setCode(code.getCode()).setDisplay(code.getDisplay()), code.getDisplay());
          if (!preferServerSide(system)) {
            res.addMessage("Code System unknown, so assuming value set expansion is correct ("+warningMessage+")");
          }
        } else if (cs == null && expansionAnswers()) {
          // not in the expansion, so not in the value set: codeInValueSet() says so, below
        } else {
          // well, we didn't find a code system - try the expansion? 
          // disabled waiting for discussion
          if (throwToServer) {
            throw new FHIRException(NO_TRY_THE_SERVER);
          }
        }
      }
    } else {
      inExpansion = checkExpansion(code);
      inInclude = checkInclude(code);
    }
    String valueSetImpliedVersion = valueset == null ? code.getVersion() : getCodeSystemVersionFromValueSet(system, code.getVersion(), code.getCode(), code.getDisplay());
    CodeSystem csa = context.fetchCodeSystem(system, VersionResolutionRules.defaultRule()); // get the latest
    VersionAlgorithm va = csa == null ? VersionAlgorithm.Unknown : VersionAlgorithm.fromType(csa.getVersionAlgorithm());
    String wv = determineVersion(path, system, null, valueSetImpliedVersion, code.getVersion(), issues, va);
    if (!checkRequiredSupplements(info)) {
      return new ValidationResult(IssueSeverity.ERROR, issues.get(issues.size()-1).getDetails().getText(), issues);
    }

    
    // then, if we have a value set, we check it's in the value set - but only if there is a code
    // to check. With no code there is nothing to look for, and the missing code has been reported
    if (valueset != null && code.hasCode()) {
      if ((res==null || res.isOk())) {
        Boolean ok = codeInValueSet(path, system, wv, code.getVersion(), code.getCode(), code.getDisplay(), info);
        if (ok == null || !ok) {
          if (res == null) {
            res = new ValidationResult((IssueSeverity) null, null, info.getIssues());
          } else {
            res.mineIssues(info.getIssues());
          }
          if (info.getErr() != null) {
            res.setErrorClass(info.getErr());
          }
          if (ok == null) {
            String m = null;
            String msgid = null;
            if (!unknownSystems.isEmpty()) {
//              msgid = I18nConstants.UNABLE_TO_CHECK_IF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_CS;
//              m = context.formatMessage(I18nConstants.UNABLE_TO_CHECK_IF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_CS, valueset.getVersionedUrl(), CommaSeparatedStringBuilder.join(",", unknownSystems));
            } else if (!unknownValueSets.isEmpty()) {
//              msgid = I18nConstants.UNABLE_TO_CHECK_IF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_VS;
//              res.addMessage(info.getIssues().get(0).getDetails().getText());
//              m = context.formatMessage(I18nConstants.UNABLE_TO_CHECK_IF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_VS, valueset.getVersionedUrl(), CommaSeparatedStringBuilder.join(",", unknownValueSets));
            } else {
              // not sure why we'd get to here?
//              msgid = I18nConstants.UNABLE_TO_CHECK_IF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_;
//              m = context.formatMessage(I18nConstants.UNABLE_TO_CHECK_IF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_, valueset.getVersionedUrl());
            }
            if (m != null) {
              res.addMessage(m);
              res.getIssues().addAll(makeIssue(IssueSeverity.WARNING, IssueType.NOTFOUND, null, m, OpIssueCode.VSProcessing, null, msgid));
              res.mineIssues(res.getIssues());
              res.setUnknownSystems(unknownSystems);
              res.setSeverity(IssueSeverity.ERROR); // back patching for display logic issue
              res.setErrorClass(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED);
            }
          } else if (excludedAsInactive(info) || inInclude || !inExpansion) {
            // an inactive code that the value set lists (or that its expansion has) is not in it when
            // inactive codes are excluded (activeOnly, or compose.inactive = false): not in the value
            // set, as for any other way of including it
            String msg = context.formatMessagePlural(1, I18nConstants.NONE_OF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_, valueset.hasUrl() ?
              valueset.getVersionedUrl() : "(unidentified)", "'" + code.toString() + "'");
            res.addMessage(msg).setSeverity(IssueSeverity.ERROR);
            res.getIssues().addAll(makeIssue(IssueSeverity.ERROR, IssueType.CODEINVALID, path + ".code", msg, OpIssueCode.NotInVS, null, I18nConstants.NONE_OF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_ONE));
            addInvalidValueSetIssues(res, system, code.getCode());
            res.mineIssues(res.getIssues());
            res.setUnknownSystems(unknownSystems);
          } else if (warningMessage!=null) {
            String msg = context.formatMessage(I18nConstants.CODE_FOUND_IN_EXPANSION_HOWEVER_, warningMessage);
            res = new ValidationResult(IssueSeverity.WARNING, msg, makeIssue(IssueSeverity.WARNING, IssueType.EXCEPTION, path, msg, OpIssueCode.VSProcessing, null, I18nConstants.CODE_FOUND_IN_EXPANSION_HOWEVER_));
          } else if (inExpansion) {
            res.setMessage("Code found in expansion, however: " + res.getMessage());
            res.getIssues().addAll(makeIssue(IssueSeverity.WARNING, IssueType.EXCEPTION, path, res.getMessage(), OpIssueCode.VSProcessing, null, null)); // no message id?
            res.mineIssues(res.getIssues());
          }
        } else if (res == null) {
          res = new ValidationResult(system, wv, null, null);
        }
      } else if ((res != null && !res.isOk())) {
        // the code isn't in the code system (the version of it that was used). But an include of a code system, or
        // a version of it, that isn't known might have it: then whether it's in the value set can't be said, and
        // that's what is reported, not that it isn't in the value set
        ValidationProcessInfo vsInfo = new ValidationProcessInfo();
        // (unknownSystems is shared with the other codings of the request, so what it already holds says nothing
        // about this coding: only what this check finds counts)
        Set<String> unknownBefore = unknownSystems == null ? new HashSet<>() : new HashSet<>(unknownSystems);
        Boolean ok = codeInValueSet(path, system, wv, code.getVersion(), code.getCode(), code.getDisplay(), vsInfo);
        if (ok == null && (vsInfo.getErr() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED || (unknownSystems != null && !unknownBefore.containsAll(unknownSystems)))) {
          for (OperationOutcomeIssueComponent iss : vsInfo.getIssues()) {
            if (!hasIssue(res.getIssues(), iss.getDetails().getText())) {
              res.getIssues().add(iss);
              if (iss.getSeverity() == OperationOutcome.IssueSeverity.ERROR) {
                res.addMessage(iss.getDetails().getText());
              }
            }
          }
          res.setErrorClass(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED);
          res.mineIssues(res.getIssues());
        } else {
          // an include that lists codes of a version that isn't known doesn't have the code: the version is
          // still reported, though it's not why the code isn't in the value set
          for (OperationOutcomeIssueComponent iss : vsInfo.getIssues()) {
            if (I18nConstants.UNKNOWN_CODESYSTEM_VERSION.equals(iss.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID)) && !hasIssue(res.getIssues(), iss.getDetails().getText())) {
              res.getIssues().add(iss);
              res.addMessage(iss.getDetails().getText());
            }
          }
          String msg = context.formatMessagePlural(1, I18nConstants.NONE_OF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_, valueset.getVersionedUrl(), "'"+code.toString()+"'");
          res.addMessage(msg);
          res.getIssues().addAll(makeIssue(IssueSeverity.ERROR, IssueType.CODEINVALID, path+".code", msg, OpIssueCode.NotInVS, null, I18nConstants.NONE_OF_THE_PROVIDED_CODES_ARE_IN_THE_VALUE_SET_ONE));
          addInvalidValueSetIssues(res, system, code.getCode());
          res.mineIssues(res.getIssues());
        }
      }
    }
    if (res != null && res.isOk()) { // check that there aren't issues that should make it fail anyway
      List<String> msgs = new ArrayList<>();
      for (OperationOutcomeIssueComponent issue : issues) {
        if (issue.getSeverity() == OperationOutcome.IssueSeverity.ERROR) {
          msgs.add(issue.getDetails().getText());
        }
      }
      if (!msgs.isEmpty()) {
        if (res.getMessage() == null) {
          msgs.add(0, res.getMessage());
        }
        res.setSeverity(IssueSeverity.ERROR);
        res.setMessage(CommaSeparatedStringBuilder.join("; ", msgs));
      } else {
        boolean warning = false;
        for (OperationOutcomeIssueComponent issue : issues) {
          if (issue.getSeverity() != OperationOutcome.IssueSeverity.ERROR && Utilities.existsInList(issue.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID), "INACTIVE_CONCEPT_FOUND", I18nConstants.CODESYSTEM_VERSION_NEEDED)) {
            msgs.add(issue.getDetails().getText());
            warning = warning || issue.getSeverity() == OperationOutcome.IssueSeverity.WARNING;
          }
        }
        if (!msgs.isEmpty()) {
          res.setMessage(CommaSeparatedStringBuilder.join("; ", msgs));
          // the message comes from these issues, so the result has their severity (#2872)
          IssueSeverity sev = warning ? IssueSeverity.WARNING : IssueSeverity.INFORMATION;
          if (res.getSeverity() == null || res.getSeverity().ordinal() > sev.ordinal()) {
            res.setSeverity(sev);
          }
        }
      }
    }
    if (res != null && unknownSystems != null) {
      res.setUnknownSystems(unknownSystems);
      // (a code that is unknown in the version that was used is why the result is false, not the unknown version)
      if (unknownSystemError != null && !saysCodeIsUnknown(res.getIssues())) {
        res.setErrorClass(unknownSystemError);
      } else if (unknownSystemError != null && res.getErrorClass() == unknownSystemError) {
        res.setErrorClass(null);
      }
    }
    if (res != null && unknownVersionMessage != null) {
      res.addMessage(unknownVersionMessage);
    }

    return res;
  }

  /**
   * The code isn't in the value set: if the value set is invalid in a way that may be why - it names
   * a code that its (complete) code system doesn't have, either listed or as the value of a concept
   * filter - say so too. The value set can't be expanded (see ValueSetExpander), and the internal
   * terminology server treats that as an error.
   *
   * This is not a check of the whole value set: it looks at what could have made this code fail,
   * so what it costs doesn't depend on how many codes the value set lists. So:
   * - only the includes for the code's system (no system: any include). An include for another
   *   code system couldn't have matched, whatever is wrong with it
   * - of the codes an include lists, only the code itself: another listed code that isn't in the
   *   code system is not why this one failed
   * - every filter of those includes: a filter on a code that isn't in the code system matches
   *   nothing, which may be why
   *
   * @param system the system of the code that failed (may be null)
   * @param code the code that failed
   */
  private void addInvalidValueSetIssues(ValidationResult res, String system, String code) {
    if (valueset == null || !valueset.hasCompose() || code == null) {
      return;
    }
    for (ConceptSetComponent inc : valueset.getCompose().getIncludeList()) {
      opContext.deadCheck("addInvalidValueSetIssues");
      if (!inc.hasSystem() || (system != null && !system.equals(inc.getSystem()))) {
        continue;
      }
      CodeSystem cs = resolveCodeSystem(inc.getSystem(), inc.getVersion(), inc, valueset);
      if (cs == null || cs.getContent() != CodeSystemContentMode.COMPLETE) {
        continue;
      }
      List<String> reasons = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      for (ConceptReferenceComponent c : inc.getConceptList()) {
        boolean same = cs.getCaseSensitive() ? code.equals(c.getCode()) : code.equalsIgnoreCase(c.getCode());
        if (!same || !seen.add(c.getCode())) {
          continue;
        }
        if (CodeSystemUtilities.findCode(cs.getConceptList(), c.getCode()) == null && CodeSystemUtilities.findReservedCodeConcept(cs, c.getCode()) == null
            && findCodeAnyCase(cs, c.getCode()) == null) {
          reasons.add(context.formatMessage(I18nConstants.VALUESET_INVALID_INCLUDE_UNKNOWN_CODE, c.getCode(), cs.getVersionedUrl()));
        }
      }
      for (ConceptSetFilterComponent f : inc.getFilterList()) {
        if (f.hasValue() && Utilities.existsInList(f.getProperty(), "concept", "code") && f.getOp() != null
            && Utilities.existsInList(f.getOp().toCode(), "=", "is-a", "is-not-a", "descendent-of", "child-of", "descendent-leaf", "generalizes")
            && CodeSystemUtilities.findCode(cs.getConceptList(), f.getValue()) == null && findCodeAnyCase(cs, f.getValue()) == null) {
          reasons.add(context.formatMessage(I18nConstants.VALUESET_INVALID_FILTER_UNKNOWN_CODE, f.getProperty(), f.getOp().toCode(), f.getValue(), cs.getVersionedUrl()));
        }
      }
      for (String reason : reasons) {
        String m = context.formatMessage(I18nConstants.VALUESET_INVALID_FOR_VALIDATION, valueset.getVersionedUrl(), reason);
        res.addMessage(m);
        res.getIssues().addAll(makeIssue(IssueSeverity.ERROR, IssueType.INVALID, null, m, OpIssueCode.VSProcessing, null, I18nConstants.VALUESET_INVALID_FOR_VALIDATION));
      }
    }
  }

  private String getCodeSystemVersionFromValueSet(String system, String version, String code, String display) {
    if (valueset == null) {
      return null;
    }
    if (expansionAnswers() && code != null) {
      // the expansion is the value set: the version of the code system is the one it has the code from
      ValueSetExpansionContainsComponent found = findInExpansion(system, code, valueset.getExpansion().getContainsList());
      if (found != null && found.hasVersion() && (version == null || version.equals(found.getVersion()))) {
        return found.getVersion();
      }
    }
    // the includes of the value sets it imports count too: a version one of them names is a version the value set uses
    List<ConceptSetComponent> includes = allIncludes();
    if (version != null) {
      for (ConceptSetComponent inc : includes) {
        if (version.equals(inc.getVersion())) {
          return version;
        }
      }
    }

    String v = null;
    boolean anyVersion = false;
    List<ConceptSetComponent> list = new ArrayList<>();
    for (ConceptSetComponent inc : includes) {
      if (inc.hasSystem() && inc.getSystem().equals(system) && !inc.hasVersion()) {
        anyVersion = true;
      }
      if (inc.hasSystem() && inc.getSystem().equals(system) && inc.hasVersion()) {
        if (v == null || VersionUtilities.isThisOrLater(v, inc.getVersion(), VersionUtilities.VersionPrecision.PATCH)) {
          v = inc.getVersion();
        }
        boolean ok = false;
        CodeSystem cs = context.fetchCodeSystem(system, VersionResolutionRules.defaultRule(), inc.getVersion());
        if (cs != null && code != null) {
          ConceptDefinitionComponent cd = cs.getDefinitionByCode(code);
          if (cd != null) {
            ok = display == null || display.equals(cd.getDisplay()) || hasDesignationValue(cd, display);
          }
        }
        if (ok) {
          if (inc.hasConcept()) {
            ok = false;
            for (ConceptReferenceComponent c : inc.getConceptList()) {
              if (code.equals(c.getCode())) {
                ok = true;
                break;
              }
            }
          }
        }
        if (ok) {
          list.add(inc);
        }
      }
    }
    if (list.isEmpty()) {
      // none of the versions the value set names has the code. If it also includes the code system
      // without a version (any version), that include may: no version is implied, and the includes
      // decide between them (they're a union)
      return anyVersion ? null : v;
    } else {
      if (list.size() > 1) {
        list.sort((a, b) -> -VersionUtilities.compareVersionsGeneral(a.getVersion(), b.getVersion()));
      }
      return list.get(0).getVersion();
    }
  }
  /**
   * The includes of the value set and of all the value sets it imports, directly or not. Worked out once: the
   * value set and the expansion parameters are fixed for the life of the validator, and a value set with many
   * imports is asked about every code
   */
  private List<ConceptSetComponent> allIncludes() {
    if (allIncludes == null) {
      List<ConceptSetComponent> includes = new ArrayList<>();
      collectIncludes(valueset, includes, new HashSet<>());
      allIncludes = includes;
    }
    return allIncludes;
  }

  private void collectIncludes(ValueSet vs, List<ConceptSetComponent> includes, Set<ValueSet> visited) {
    if (vs == null || !visited.add(vs)) {
      return;
    }
    for (ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
      includes.add(inc);
      // the imported value sets are looked up here, not through getVs: that reports one that can't be found, when the
      // code is checked against it. As there, an import is resolved from the value set that makes it
      for (UriType uri : inc.getValueSetList()) {
        collectIncludes(context.findTxResource(ValueSet.class, ValueSetUtilities.pinValueSet(uri.getValue(), expansionParameters),
          ExtensionUtilities.getVersionResolutionRules(uri), null, vs), includes, visited);
      }
    }
  }



  private boolean hasDesignationValue(ConceptDefinitionComponent cd, String display) {
    for (ConceptDefinitionDesignationComponent d : cd.getDesignationList()) {
      if (display.equals(d.getValue())) {
        return true;
      }
    }
    return false;
  }

  private void checkValueSetOptions() {
    if (valueset != null) {
      for (Extension ext : valueset.getCompose().getExtensionsByUrl(ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, ExtensionDefinitions.EXT_VS_EXP_PARAM_OLD)) {
        var name = ext.getExtensionString("name");
        var value = ext.getExtensionByUrl("value") == null ? null : ext.getExtensionByUrl("value").getValue();
        if ("displayLanguage".equals(name) && value != null && value.primitiveValue() != null) {
          options.setLanguages(value.primitiveValue());
        }
      }
      if (!options.hasLanguages() && valueset.hasLanguage()) {
        options.addLanguage(valueset.getLanguage());
      }
    }

    if (options.getLanguages() != null) {
      for (LanguagePreference t : options.getLanguages().getLangs()) {
        try {
          LanguageTag tag = new LanguageTag(registry, t.getLang());
        } catch (Exception e) {
          throw new TerminologyServiceProtectionException(context.formatMessage(I18nConstants.INVALID_DISPLAY_NAME,
            options.getLanguages().getSource()), TerminologyServiceErrorClass.PROCESSING, IssueType.PROCESSING, I18nConstants.INVALID_DISPLAY_NAME, OpIssueCode.Display, e.getMessage());
        }
      }
    }
  }

  private static final Set<String> SERVER_SIDE_LIST = new HashSet<>(Arrays.asList("http://fdasis.nlm.nih.gov", "http://hl7.org/fhir/sid/ndc", "http://loinc.org", "http://snomed.info/sct", "http://unitsofmeasure.org", 
      "http://unstats.un.org/unsd/methods/m49/m49.htm", "http://varnomen.hgvs.org", "http://www.nlm.nih.gov/research/umls/rxnorm", "https://www.usps.com/",
      "urn:ietf:bcp:13","urn:ietf:bcp:47","urn:ietf:rfc:3986", "urn:iso:std:iso:3166","urn:iso:std:iso:4217", "urn:oid:1.2.36.1.2001.1005.17"));
  
  private boolean preferServerSide(String system) {
    if (SERVER_SIDE_LIST.contains(system)) {
      return true;
    }
    
    try {
      if (tcm.supportsSystem(system)) {
        return true;
      }
    } catch (IOException e) {
      e.printStackTrace();
    }
  
    return false;    
  }

  private boolean excludedAsInactive(ValidationProcessInfo info) {
    for (OperationOutcomeIssueComponent issue : info.getIssues()) {
      if (I18nConstants.STATUS_CODE_WARNING_CODE.equals(issue.getExtensionString(ExtensionDefinitions.EXT_ISSUE_MSG_ID))) {
        return true;
      }
    }
    return false;
  }

  private boolean checkInclude(Coding code) {
    if (valueset == null || code.getSystem() == null || code.getCode() == null || expansionAnswers()) {
      // (when the stored expansion is the answer, the compose plays no part)
      return false;
    }
    for (ConceptSetComponent inc : valueset.getCompose().getExcludeList()) {
      if (inc.hasSystem() && inc.getSystem().equals(code.getSystem())) {
        for (ConceptReferenceComponent cc : inc.getConceptList()) {
          if (cc.hasCode() && cc.getCode().equals(code.getCode())) {
            return false;
          }
        }
      }
    }
    for (ConceptSetComponent inc : valueset.getCompose().getIncludeList()) {
      if (inc.hasSystem() && inc.getSystem().equals(code.getSystem())) {
        for (ConceptReferenceComponent cc : inc.getConceptList()) {
          if (cc.hasCode() && cc.getCode().equals(code.getCode())) {
            return true;
          }
        }
      }
    }
    return false;
  }

  private ConceptReferenceComponent findInInclude(Coding code) {
    if (valueset == null || code.getSystem() == null || code.getCode() == null) {
      return null;
    }
    for (ConceptSetComponent inc : valueset.getCompose().getIncludeList()) {
      if (inc.hasSystem() && inc.getSystem().equals(code.getSystem())) {
        for (ConceptReferenceComponent cc : inc.getConceptList()) {
          if (cc.hasCode() && cc.getCode().equals(code.getCode())) {
            return cc;
          }
        }
      }
    }
    return null;
  }

  private CodeSystem findSpecialCodeSystem(String system, String version) {
    if ("urn:ietf:rfc:3986".equals(system)) {
      CodeSystem cs = new CodeSystem();
      cs.setUrl(system);
      cs.setUserData(UserDataNames.tx_cs_special, new URICodeSystem());
      cs.setContent(CodeSystemContentMode.COMPLETE);
      return cs; 
    }
    if (Utilities.isAbsoluteUrl(system)) {
      StructureDefinition sd = context.fetchResource(StructureDefinition.class, system, VersionResolutionRules.defaultRule(), version, null);
      if (sd != null) {
        return CodeSystemUtilities.convertSD(sd);
      }
    }
    return null;
  }

  private ValidationResult findCodeInExpansion(Coding code) {
    if (valueset==null || !valueset.hasExpansion())
      return null;
    return findCodeInExpansion(code, valueset.getExpansion().getContainsList());
  }

  private ValidationResult findCodeInExpansion(Coding code, List<ValueSetExpansionContainsComponent> contains) {
    for (ValueSetExpansionContainsComponent containsComponent: contains) {
      opContext.deadCheck("findCodeInExpansion");
      if (containsComponent.getSystem() != null && containsComponent.getCode() != null && containsComponent.getSystem().equals(code.getSystem()) && containsComponent.getCode().equals(code.getCode())) {
        ConceptDefinitionComponent ccd = new ConceptDefinitionComponent();
        ccd.setCode(containsComponent.getCode());
        ccd.setDisplay(containsComponent.getDisplay());
        ValidationResult res = new ValidationResult(code.getSystem(), code.hasVersion() ? code.getVersion() : containsComponent.getVersion(), ccd, getPreferredDisplay(ccd, null));
        return res;
      }
      if (containsComponent.hasContains()) {
        ValidationResult res = findCodeInExpansion(code, containsComponent.getContainsList());
        if (res != null) {
          return res;
        }
      }
    }
    return null;
  }

  private ValueSetExpansionContainsComponent findInExpansion(String system, String code, List<ValueSetExpansionContainsComponent> contains) {
    for (ValueSetExpansionContainsComponent c : contains) {
      if (c.hasSystem() && c.hasCode() && c.getSystem().equals(system) && c.getCode().equals(code)) {
        return c;
      }
      ValueSetExpansionContainsComponent t = findInExpansion(system, code, c.getContainsList());
      if (t != null) {
        return t;
      }
    }
    return null;
  }

  /**
   * Whether membership comes from the value set's stored expansion (#2664): only when the compose can't be used
   * (storedExpansionIsTheAnswer), and the expansion was made the way this request needs (StoredExpansionChecker)
   */
  private boolean expansionAnswers() {
    if (valueset == null || !valueset.hasExpansion()) {
      return false;
    }
    if (expansionAnswers == null) {
      // the compose overrides the expansion: the expansion is only used when the compose can't be
      expansionAnswers = storedExpansionIsTheAnswer(valueset, context.isNoTerminologyServer(), expansionParameters) && StoredExpansionChecker.problem(valueset,
        StoredExpansionChecker.Request.fromParameters(expansionParameters).setActiveOnly(options.isActiveOnly()), false, this::versionsMatch) == null;
    }
    return expansionAnswers;
  }

  private boolean checkExpansion(Coding code) {
    if (!expansionAnswers()) {
      return false;
    }
    return checkExpansion(code, valueset.getExpansion().getContainsList());
  }

  private boolean checkExpansion(Coding code, List<ValueSetExpansionContainsComponent> contains) {
    for (ValueSetExpansionContainsComponent containsComponent: contains) {
      opContext.deadCheck("checkExpansion: "+code.toString());
      if (containsComponent.hasSystem() && containsComponent.hasCode() && containsComponent.getSystem().equals(code.getSystem()) && containsComponent.getCode().equals(code.getCode())) {
        return true;
      }
      if (containsComponent.hasContains() && checkExpansion(code, containsComponent.getContainsList())) {
        return true;
      }
    }
    return false;
  }

  private static boolean isLocallyValidatable(CodeSystem cs) {
    return cs != null && (cs.getContent() == CodeSystemContentMode.COMPLETE || cs.getContent() == CodeSystemContentMode.SUPPLEMENT || cs.getContent() == CodeSystemContentMode.FRAGMENT);
  }

  private boolean isSystemAnotherResource(String system) {
    if (context.fetchResource(ValueSet.class, system, VersionResolutionRules.defaultRule()) != null) {
      return true;
    }
    Resource res = context.fetchResource(Resource.class, system, VersionResolutionRules.defaultRule());
    return res != null && !"CodeSystem".equals(res.fhirType());
  }

  private ValidationResult noCodeProvided(String path, String system, String version) {
    String msgid = version == null ? I18nConstants.NO_CODE_PROVIDED : I18nConstants.NO_CODE_PROVIDED_VERSION;
    String msg = context.formatMessage(msgid, system, version);
    return new ValidationResult(IssueSeverity.WARNING, msg, makeIssue(IssueSeverity.WARNING, IssueType.INVALID, path, msg, OpIssueCode.InvalidData, null, msgid));
  }

  private ValidationResult validateCode(String path, Coding code, CodeSystem cs, CodeableConcept vcc, ValidationProcessInfo info) {
    if (code.getCode() == null) {
      return noCodeProvided(path, cs.getUrl(), cs.getVersion());
    }
    ConceptDefinitionComponent cc = cs.hasUserData(UserDataNames.tx_cs_special) ? ((SpecialCodeSystem) cs.getUserData(UserDataNames.tx_cs_special)).findConcept(code) : findCodeInConcept(cs.getConceptList(), code.getCode(), cs.getCaseSensitive());
    if (cc == null) {
      cc = findSpecialConcept(code, cs);
    }
    if (cc == null && !cs.hasUserData(UserDataNames.tx_cs_special)) {
      // a code in a code space the code system reserves for users to define their own codes is valid,
      // whether or not an extension-codes supplement defines it
      cc = CodeSystemUtilities.findReservedCodeConcept(cs, code.getCode());
    }
    if (cc == null) {
      if (cs.getContent() == CodeSystemContentMode.FRAGMENT) {
        // a code system with no version: no version in the message
        String fragId = cs.hasVersion() ? I18nConstants.UNKNOWN_CODE_IN_FRAGMENT : I18nConstants.UNKNOWN_CODE_IN_FRAGMENT_NO_VERSION;
        String msg = cs.hasVersion() ? context.formatMessage(fragId, code.getCode(), cs.getUrl(), cs.getVersion()) : context.formatMessage(fragId, code.getCode(), cs.getUrl());
        List<OperationOutcomeIssueComponent> issues = makeIssue(IssueSeverity.WARNING, IssueType.CODEINVALID, path + ".code", msg, OpIssueCode.InvalidCode, null, fragId);
        issues.get(0).setUserData(UserDataNames.IGNORE_ISSUE_MESSAGE, true);
        return new ValidationResult(IssueSeverity.WARNING, null, issues).setVersion(cs.getVersion());
      } else {
        // not every code system states a version, and UNKNOWN_CODE_IN_VERSION renders a missing
        // one as the literal text version 'null'
        String msgId = cs.hasVersion() ? I18nConstants.UNKNOWN_CODE_IN_VERSION : I18nConstants.UNKNOWN_CODE_IN;
        String msg = cs.hasVersion() ? context.formatMessage(msgId, code.getCode(), cs.getUrl(), cs.getVersion()) : context.formatMessage(msgId, code.getCode(), cs.getUrl());
        return new ValidationResult(IssueSeverity.ERROR, null, makeIssue(IssueSeverity.ERROR, IssueType.CODEINVALID, path + ".code", msg, OpIssueCode.InvalidCode, null, msgId));
      }
    } else {
      if (!cc.getCode().equals(code.getCode())) {
        String msg = context.formatMessage(I18nConstants.CODE_CASE_DIFFERENCE, code.getCode(), cc.getCode(), cs.getVersionedUrl());
        info.addIssue(makeIssue(IssueSeverity.INFORMATION, IssueType.BUSINESSRULE, path + ".code", msg, OpIssueCode.CodeRule, null, I18nConstants.CODE_CASE_DIFFERENCE));
      }
    }
    Coding vc = new Coding().setCode(cc.getCode()).setSystem(cs.getUrl()).setVersion(cs.getVersion()).setDisplay(getPreferredDisplay(cc, cs));
    if (vcc != null) {
      vcc.addCoding(vc);
    }

    boolean inactive = (CodeSystemUtilities.isInactive(cs, cc));
    String status = CodeSystemUtilities.getStatus(cs, cc);
    boolean abstractCode = CodeSystemUtilities.isNotSelectable(cs, cc);

    if (abstractCode && options.isNoAbstract()) {
      String msg = context.formatMessage(I18nConstants.ABSTRACT_CODE_NOT_ALLOWED, cs.getUrl(), code.getCode());
      return new ValidationResult(IssueSeverity.ERROR, null, makeIssue(IssueSeverity.ERROR, IssueType.BUSINESSRULE, path + ".code", msg,
        OpIssueCode.CodeRule, null, I18nConstants.ABSTRACT_CODE_NOT_ALLOWED)).setVersion(cs.getVersion()).setDefinition(cc);
    }
    String statusMessage = null;
    if (inactive) {
      String messageId = I18nConstants.INACTIVE_CONCEPT_FOUND;
      String statusId1 = "inactive";
      String statusId2 = "";
      if ("retired".equals(status)) {
        messageId = I18nConstants.INACTIVE_CONCEPT_FOUND_ADD;
        statusId1 = status;
        statusId2 = "inactive";
      }
      statusMessage = context.formatMessage(messageId, statusId1, cc.getCode(), statusId2);
      info.addIssue(makeIssue(IssueSeverity.WARNING, IssueType.BUSINESSRULE, path, statusMessage, OpIssueCode.CodeComment, null, I18nConstants.INACTIVE_CONCEPT_FOUND));
    } else if (status != null && "deprecated".equals(status.toLowerCase())) {
      statusMessage = context.formatMessage(I18nConstants.DEPRECATED_CONCEPT_FOUND, status == null ? "inactive" : status, cc.getCode());
      info.addIssue(makeIssue(IssueSeverity.WARNING, IssueType.BUSINESSRULE, path, statusMessage, OpIssueCode.CodeComment, null, I18nConstants.DEPRECATED_CONCEPT_FOUND));
    }
    boolean isDefaultLang = false;
    boolean ws = false;     
    if (code.getDisplay() == null) {
      if (statusMessage == null) {
        return new ValidationResult(code.getSystem(), cs.getVersion(), cc, vc.getDisplay()).setStatus(inactive, status);
      } else {
        return new ValidationResult(IssueSeverity.WARNING, statusMessage, code.getSystem(), cs.getVersion(), cc, vc.getDisplay(), null).setStatus(inactive, status);
      }
    }
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ", " or ");
    if (cc.hasDisplay() && isOkLanguage(cs.getLanguage())) {
      b.append("'"+cc.getDisplay()+"'"+(cs.hasLanguage() ? " ("+cs.getLanguage()+")" : ""));
      if (code.getDisplay().equalsIgnoreCase(cc.getDisplay())) {
        return new ValidationResult(code.getSystem(), cs.getVersion(), cc, getPreferredDisplay(cc, cs)).setStatus(inactive, status);
      } else if (Utilities.normalize(code.getDisplay()).equals(Utilities.normalize(cc.getDisplay()))) {
        ws = true;
      }
    } else if (cc.hasDisplay() && code.getDisplay().equalsIgnoreCase(cc.getDisplay())) {
      isDefaultLang = true;
    }
    
    for (ConceptDefinitionDesignationComponent ds : cc.getDesignationList()) {
      opContext.deadCheck("validateCode1 "+ds.toString());
      if (!isOkLanguage(ds.getLanguage()) && (!ds.hasLanguage() || ds.getLanguage().equals(cs.getLanguage()))
          && code.getDisplay().equalsIgnoreCase(ds.getValue())) {
        // the display matches a designation in the code system's default language; that's
        // acceptable if there are no displays in the requested language(s) (b.count() == 0)
        // (see tests validation-simple-*-good-language-none)
        isDefaultLang = true;
      }
      if (isOkLanguage(ds.getLanguage())) {
        b.append("'"+ds.getValue()+"'"+(ds.hasLanguage() ? " ("+ds.getLanguage()+")" : ""));
        if (code.getDisplay().equalsIgnoreCase(ds.getValue())) {
          if (ds.hasExtension("http://hl7.org/fhir/StructureDefinition/structuredefinition-standards-status")) {
            String dstatus = ds.getExtensionString("http://hl7.org/fhir/StructureDefinition/structuredefinition-standards-status");
            List<String> ok = new ArrayList<>();
            ok.add(cc.getDisplay());
            for (ConceptDefinitionDesignationComponent ds1 : cc.getDesignationList()) {
              if (isOkLanguage(ds1.getLanguage()) && !ds1.hasExtension("http://hl7.org/fhir/StructureDefinition/structuredefinition-standards-status")) {
                ok.add(ds1.getValue());
              }
            }
            Collections.sort(ok);
            String msg = context.formatMessagePlural(ok.size(), I18nConstants.INACTIVE_DISPLAY_FOUND, code.getDisplay(), cc.getCode(), CommaSeparatedStringBuilder.join(", ", ok), dstatus);
            // The display is a real designation, but no longer a current one. Whether that is an
            // error or merely a warning is the same question as for a display that is not found at
            // all, so it follows lenient-display-validation in the same way - see dispWarning() /
            // dispWarningStatus(). Hardcoding WARNING here ignored the caller's choice, and the
            // plain success result below meant the code validated even in strict mode.
            return new ValidationResult(dispWarningStatus(), msg, code.getSystem(), cs.getVersion(), cc, getPreferredDisplay(cc, cs),
                makeIssue(dispWarning(), IssueType.INVALID, path+".display", msg, OpIssueCode.DisplayComment, null, I18nConstants.INACTIVE_DISPLAY_FOUND)).setStatus(inactive, status);
          }
          return new ValidationResult(code.getSystem(),cs.getVersion(),  cc, getPreferredDisplay(cc, cs)).setStatus(inactive, status);
        }
        if (Utilities.normalize(code.getDisplay()).equalsIgnoreCase(Utilities.normalize(ds.getValue()))) {
          ws = true;
        }
      }
    }
    // also check to see if the value set has another display
    if (options.isUseValueSetDisplays()) {
      ConceptReferencePair vs = findValueSetRef(code.getSystem(), code.getCode());
      if (vs != null && (vs.getCc().hasDisplay() ||vs.getCc().hasDesignation())) {
        if (vs.getCc().hasDisplay() && isOkLanguage(vs.getValueset().getLanguage())) {
          b.append("'"+vs.getCc().getDisplay()+"'");
          if (code.getDisplay().equalsIgnoreCase(vs.getCc().getDisplay())) {
            return new ValidationResult(code.getSystem(), cs.getVersion(), cc, getPreferredDisplay(cc, cs)).setStatus(inactive, status);
          }
        }
        for (ConceptReferenceDesignationComponent ds : vs.getCc().getDesignationList()) {
          opContext.deadCheck("validateCode2 "+ds.toString());
          if (isOkLanguage(ds.getLanguage())) {
            b.append("'"+ds.getValue()+"'");
            if (code.getDisplay().equalsIgnoreCase(ds.getValue())) {
              return new ValidationResult(code.getSystem(), cs.getVersion(), cc, getPreferredDisplay(cc, cs)).setStatus(inactive, status);
            }
          }
        }
      }
    }
    // a code in a reserved code space: its default display is a placeholder, so another display is only
    // noted; a display from an extension-codes supplement that is not global is not the only correct one,
    // so another display is a warning. One from a global supplement is as if the code system defined it
    String reservedDisplay = cc.getUserString(CodeSystemUtilities.UD_RESERVED_CODE_DISPLAY);
    if (b.count() > 0 && CodeSystemUtilities.DISPLAY_DEFAULT.equals(reservedDisplay)) {
      String msgId = I18nConstants.DISPLAY_NAME_NOT_FIXED_USE_SUPPLEMENT;
      String msg = context.formatMessagePlural(b.count(), msgId, code.getSystem(), code.getCode(), b.toString(), code.getDisplay(), options.langSummary());
      return new ValidationResult(IssueSeverity.INFORMATION, msg, code.getSystem(), cs.getVersion(), cc, getPreferredDisplay(cc, cs), makeIssue(IssueSeverity.INFORMATION, IssueType.INVALID, path+".display", msg, OpIssueCode.Display, null, msgId)).setStatus(inactive, status);
    } else if (b.count() > 0 && CodeSystemUtilities.DISPLAY_REFERENCED.equals(reservedDisplay)) {
      String msgId = ws ? I18nConstants.DISPLAY_NAME_WS_FOR__SHOULD_BE_ONE_OF__INSTEAD_OF : I18nConstants.DISPLAY_NAME_FOR__SHOULD_BE_ONE_OF__INSTEAD_OF;
      String msg = context.formatMessagePlural(b.count(), msgId, code.getSystem(), code.getCode(), b.toString(), code.getDisplay(), options.langSummary());
      return new ValidationResult(IssueSeverity.WARNING, msg, code.getSystem(), cs.getVersion(), cc, getPreferredDisplay(cc, cs), makeIssue(IssueSeverity.WARNING, IssueType.INVALID, path+".display", msg, OpIssueCode.Display, null, msgId)).setStatus(inactive, status);
    }
    if (b.count() > 0) {
      // a code with no display, only other designations (a synonym, say): say that there's no known display,
      // and what it does have
      String msgId = !hasAnyDisplay(cc) ? I18nConstants.NO_KNOWN_DISPLAY : ws ? I18nConstants.DISPLAY_NAME_WS_FOR__SHOULD_BE_ONE_OF__INSTEAD_OF : I18nConstants.DISPLAY_NAME_FOR__SHOULD_BE_ONE_OF__INSTEAD_OF;
      String msg = context.formatMessagePlural(b.count(), msgId, code.getSystem(), code.getCode(), b.toString(), code.getDisplay(), options.langSummary());
      return new ValidationResult(dispWarningStatus(), msg, code.getSystem(), cs.getVersion(), cc, getPreferredDisplay(cc, cs), makeIssue(dispWarning(), IssueType.INVALID, path+".display", msg, OpIssueCode.Display, null, msgId)).setStatus(inactive, status);
    } else if (isDefaultLang) {
      // we didn't find any valid displays because there aren't any, so the default language is acceptable, but we'll still add a hint about that
//      boolean none = options.getLanguages().getLangs().size() == 1 && !hasLanguage(cs, options.getLanguages().getLangs().get(0));
//      if (none) {
        String msgid = I18nConstants.NO_VALID_DISPLAY_FOUND_NONE_FOR_LANG_OK;
        String msg = context.formatMessage(msgid, "", code.getSystem(), code.getCode(), options.langSummary(), code.getDisplay());
        String n = msg;
        return new ValidationResult(IssueSeverity.INFORMATION, n, code.getSystem(), cs.getVersion(), cc, getPreferredDisplay(cc, cs), makeIssue(IssueSeverity.INFORMATION, IssueType.INVALID, path + ".display", msg, OpIssueCode.Display, null, msgid)).setStatus(inactive, status);
//
//      } else {
//        String msgid = I18nConstants.NO_VALID_DISPLAY_FOUND_NONE_FOR_LANG_OK;
//        String msg = context.formatMessage(msgid, code.getSystem(), code.getCode(), code.getDisplay(), options.langSummary(), code.getDisplay());
//        String n = null;
//        return new ValidationResult(IssueSeverity.INFORMATION, n, code.getSystem(), cs.getVersion(), cc, getPreferredDisplay(cc, cs), makeIssue(IssueSeverity.INFORMATION, IssueType.INVALID, path + ".display", msg, OpIssueCode.Display, null, msgid)).setStatus(inactive, status);
//      }
    } else if (vc.getDisplay() == null) {
      // no display and no designation at all: the display is none of the displays of the code
      String msg = context.formatMessage(I18nConstants.NO_KNOWN_DISPLAY_NONE, code.getDisplay(), code.getSystem(), code.getCode());
      return new ValidationResult(dispWarningStatus(), msg, code.getSystem(), cs.getVersion(), cc, cc.getDisplay(), makeIssue(dispWarning(), IssueType.INVALID, path+".display", msg, OpIssueCode.Display, null, I18nConstants.NO_KNOWN_DISPLAY_NONE)).setStatus(inactive, status);
    } else if (!code.getDisplay().equals(vc.getDisplay())) {
      String msg = context.formatMessage(I18nConstants.NO_VALID_DISPLAY_FOUND_NONE_FOR_LANG_ERR, code.getDisplay(), code.getSystem(), code.getCode(), options.langSummary(), vc.getDisplay());
      return new ValidationResult(IssueSeverity.ERROR, msg, code.getSystem(), cs.getVersion(), cc, cc.getDisplay(), makeIssue(dispWarning(), IssueType.INVALID, path+".display", msg, OpIssueCode.Display, null, I18nConstants.NO_VALID_DISPLAY_FOUND_NONE_FOR_LANG_ERR)).setStatus(inactive, status).setErrorIsDisplayIssue(true);
    } else {
      String msg = context.formatMessagePlural(options.getLanguages().getLangs().size(), I18nConstants.NO_VALID_DISPLAY_FOUND, code.getSystem(), code.getCode(), code.getDisplay(), options.langSummary());
      return new ValidationResult(IssueSeverity.WARNING, msg, code.getSystem(), cs.getVersion(), cc, cc.getDisplay(), makeIssue(IssueSeverity.WARNING, IssueType.INVALID, path+".display", msg, OpIssueCode.Display, null, I18nConstants.NO_VALID_DISPLAY_FOUND)).setStatus(inactive, status);
    }
  }

  private boolean hasLanguage(CodeSystem cs, LanguagePreference languagePreference) {
    String lang = languagePreference.getLang();
    if (lang == null) {
      return false;
    }
    for (ConceptDefinitionComponent cc : cs.getConceptList()) {
      boolean hl = hasLanguage(cs, cc, lang);
      if (hl) {
        return true;
      }
    }
    return false;
  }

  private boolean hasLanguage(CodeSystem cs, ConceptDefinitionComponent cc, String lang) {
    if (lang.equals(cs.getLanguage()) && cc.hasDisplay()) {
      return true;
    }
    for (ConceptDefinitionDesignationComponent d : cc.getDesignationList()) {
      if (lang.equals(d.getLanguage())) {
        return true;
      }
    }
    for (ConceptDefinitionComponent cc1 : cc.getConceptList()) {
      boolean hl = hasLanguage(cs, cc1, lang);
      if (hl) {
        return true;
      }
    }
    return false;
  }

  private ConceptDefinitionComponent findSpecialConcept(Coding c, CodeSystem cs) {
    // handling weird special cases in v2 code systems 
    if ("http://terminology.hl7.org/CodeSystem/v2-0203".equals(cs.getUrl())) {
      String code = c.getCode();
      if (code != null && code.startsWith("NN") && code.length() > 3) {
        ConceptDefinitionComponent cd = findCountryCode(code.substring(2));
        if (cd != null) {
          return new ConceptDefinitionComponent(null, code).setDisplay("National Identifier for "+cd.getDisplay());
        }
      }      
    }
//    0396: HL7nnnn, IBTnnnn, ISOnnnn, X12Dennnn, 99zzz
//    0335: PRNxxx
    return null;
  }

  
  private ConceptDefinitionComponent findCountryCode(String code) {
    ValidationResult vr = context.validateCode(new ValidationOptions(FhirPublication.R5), "urn:iso:std:iso:3166", null, code, null);
    return vr == null || !vr.isOk() ? null : new ConceptDefinitionComponent(null, code).setDisplay(vr.getDisplay()).setDefinition(vr.getDefinition());
  }

  /**
   * Whether the concept has a display: its own, or a designation that is a display - one with no use, or
   * whose use is designation-usage#display, hl7TermMaintInfra#preferredForLanguage or SNOMED CT's
   * preferred term. A synonym is not
   */
  private boolean hasAnyDisplay(ConceptDefinitionComponent cc) {
    if (cc.hasDisplay()) {
      return true;
    }
    for (ConceptDefinitionDesignationComponent d : cc.getDesignationList()) {
      if (!d.hasUse()
          || ("http://terminology.hl7.org/CodeSystem/designation-usage".equals(d.getUse().getSystem()) && "display".equals(d.getUse().getCode()))
          || ("http://terminology.hl7.org/CodeSystem/hl7TermMaintInfra".equals(d.getUse().getSystem()) && "preferredForLanguage".equals(d.getUse().getCode()))
          || ("http://snomed.info/sct".equals(d.getUse().getSystem()) && "900000000000548007".equals(d.getUse().getCode()))) {
        return true;
      }
    }
    return false;
  }

  private IssueSeverity dispWarning() {
    return options.isDisplayWarningMode() ? IssueSeverity.WARNING : IssueSeverity.ERROR; 
  }
  
  private IssueSeverity dispWarningStatus() {
    return options.isDisplayWarningMode() ? IssueSeverity.WARNING : IssueSeverity.INFORMATION; // information -> error later
  }

  private boolean isOkLanguage(String language) {
    if (!options.hasLanguages()) {
      return true;
    }
    if (LanguageUtils.langsMatch(options.getLanguages(), language)) {
      return true;
    }
    if (language == null && (options.langSummary().contains("en") || options.langSummary().contains("en-US") || options.isEnglishOk())) {
      return true;
    }
    return false;
  }

  private ConceptReferencePair findValueSetRef(String system, String code) {
    if (valueset == null)
      return null;
    // if it has an expansion
    for (ValueSetExpansionContainsComponent exp : valueset.getExpansion().getContainsList()) {
      opContext.deadCheck("findValueSetRef "+exp.toString());
      if (system.equals(exp.getSystem()) && code.equals(exp.getCode())) {
        ConceptReferenceComponent cc = new ConceptReferenceComponent();
        cc.setDisplay(exp.getDisplay());
        cc.setDesignationList(exp.getDesignationList());
        return new ConceptReferencePair(valueset, cc);
      }
    }
    for (ConceptSetComponent inc : valueset.getCompose().getIncludeList()) {
      if (system.equals(inc.getSystem())) {
        for (ConceptReferenceComponent cc : inc.getConceptList()) {
          if ((cc.getCode() != null && cc.getCode().equals(code))) {
            return new ConceptReferencePair(valueset, cc);
          }
        }
      }
      for (CanonicalType url : inc.getValueSetList()) {
        ConceptReferencePair cc = getVs(ValueSetUtilities.pinValueSet(url.asStringValue(), expansionParameters), url,null).findValueSetRef(system, code);
        if (cc != null) {
          return cc;
        }
      }
    }
    return null;
  }

  /*
   * Check that all system values within an expansion correspond to the specified system value
   */
  private boolean checkSystem(List<ValueSetExpansionContainsComponent> containsList, String system) {
    for (ValueSetExpansionContainsComponent contains : containsList) {
      if (!contains.getSystem().equals(system) || (contains.hasContains() && !checkSystem(contains.getContainsList(), system))) {
        return false;
      }
    }
    return true;
  }

  private ConceptDefinitionComponent findCodeInConcept(ConceptDefinitionComponent concept, String code, boolean caseSensitive) {
    return findCodeInConcept(concept, code, caseSensitive, Collections.newSetFromMap(new IdentityHashMap<ConceptDefinitionComponent, Boolean>()));
  }

  // visited: the concepts that have been looked at in this search. A concept with several parents is reached once for
  // each of them (so without this the work doubles with each level of such concepts), and there's nothing new under it
  private ConceptDefinitionComponent findCodeInConcept(ConceptDefinitionComponent concept, String code, boolean caseSensitive, Set<ConceptDefinitionComponent> visited) {
    if (!visited.add(concept)) {
      return null;
    }
    opContext.deadCheck("findCodeInConcept: "+code.toString()+", "+concept.toString());
    if (code.equals(concept.getCode()) || (!caseSensitive && code.equalsIgnoreCase(concept.getCode()))) {
      return concept;
    }
    ConceptDefinitionComponent cc = findCodeInConcept(concept.getConceptList(), code, caseSensitive, visited);
    if (cc != null) {
      return cc;
    }
    if (concept.hasUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK)) {
      List<ConceptDefinitionComponent> children = (List<ConceptDefinitionComponent>) concept.getUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK);
      for (ConceptDefinitionComponent c : children) {
        cc = findCodeInConcept(c, code, caseSensitive, visited);
        if (cc != null) {
          return cc;
        }
      }
    }
    return null;
  }
  
  private ConceptDefinitionComponent findCodeInConcept(List<ConceptDefinitionComponent> concept, String code, boolean caseSensitive) {
    return findCodeInConcept(concept, code, caseSensitive, Collections.newSetFromMap(new IdentityHashMap<ConceptDefinitionComponent, Boolean>()));
  }

  private ConceptDefinitionComponent findCodeInConcept(List<ConceptDefinitionComponent> concept, String code, boolean caseSensitive, Set<ConceptDefinitionComponent> visited) {
    if (code == null) {
      return null;
    }
    for (ConceptDefinitionComponent cc : concept) {
      if (code.equals(cc.getCode()) || (!caseSensitive && (code.equalsIgnoreCase(cc.getCode())))) {
        return cc;
      }
      ConceptDefinitionComponent c = findCodeInConcept(cc, code, caseSensitive, visited);
      if (c != null) {
        return c;
      }
    }
    return null;
  }


  public record SystemWithVersion(String system, String version) implements Comparable<SystemWithVersion>{

    @Override
    public int compareTo(SystemWithVersion o) {
      int res = this.system.compareTo(o.system);
      if (res == 0 && version != null) {
        res = this.version.compareTo(o.version);
      }
      return res;
    }
  }
  
  private SystemWithVersion systemForCodeInValueSet(String code, List<StringWithCodes> problems) {
    Set<SystemWithVersion> sys = new HashSet<>();
    if (!scanForCodeInValueSet(code, sys, problems)) {
      return null;
    }
    if (sys.size() == 0) {
      problems.add(new StringWithCodes(OpIssueCode.InferFailed, context.formatMessage(I18nConstants.UNABLE_TO_INFER_CODESYSTEM, code, valueset.getVersionedUrl()), I18nConstants.UNABLE_TO_INFER_CODESYSTEM));
      return null;
    } else if (sys.size() > 1) {
      Set<String> systems = new HashSet<>();
      for (SystemWithVersion sp : sys) {
        systems.add(sp.system()+(sp.version() == null ? "" : "|"+sp.version()));
      }
      String slist = CommaSeparatedStringBuilder.join(",", Utilities.sorted(systems));
      problems.add(new StringWithCodes(OpIssueCode.InferFailed, context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_SYSTEM__VALUE_SET_HAS_MULTIPLE_MATCHES, code, valueset.getVersionedUrl(), slist), I18nConstants.UNABLE_TO_RESOLVE_SYSTEM__VALUE_SET_HAS_MULTIPLE_MATCHES));
      return null;
    } else {
      return sys.iterator().next();
    }
  }
  
  private boolean scanForCodeInValueSet(String code, Set<SystemWithVersion> sys, List<StringWithCodes> problems) {
    if (valueset.hasCompose() && expansionAnswers()) {
      // a code system the compose includes isn't available, but the expansion says what's in the value set
      // (#2664): the system is the one the expansion has for the code
      return checkSystems(valueset.getExpansion().getContainsList(), code, sys, problems);
    } else if (valueset.hasCompose()) {
      //  ignore excludes - they can't make any difference
      if (!valueset.getCompose().hasInclude() && !valueset.getExpansion().hasContains()) {
        problems.add(new StringWithCodes(OpIssueCode.InferFailed, context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_SYSTEM__VALUE_SET_HAS_NO_INCLUDES_OR_EXPANSION, code, valueset.getVersionedUrl()), I18nConstants.UNABLE_TO_RESOLVE_SYSTEM__VALUE_SET_HAS_NO_INCLUDES_OR_EXPANSION));
      }

      int i = 0;
      for (ConceptSetComponent vsi : valueset.getCompose().getIncludeList()) {
        opContext.deadCheck("scanForCodeInValueSet: "+code.toString());
        if (scanForCodeInValueSetInclude(code, sys, problems, i, vsi)) {
          return true;
        }
        i++;
      }
    } else if (valueset.hasExpansion()) {
      // Retrieve a list of all systems associated with this code in the expansion
      if (!checkSystems(valueset.getExpansion().getContainsList(), code, sys, problems)) {
        return false;
      }
    }
    return true;
  }

  /**
   * The value set used to check a code against a single include needs a url, and the terminology cache uses that url
   * in the key for the result. So it has to be the same every time for the same include: a random one means every run
   * is a cache miss, and adds another entry to the cache. So it's a name based UUID made from the content of the include
   */
  private String dummyValueSetUrl(ConceptSetComponent vsi) {
    String uuid = vsi.getUserString(UserDataNames.CACHED_UUID);
    if (uuid == null) {
      ValueSet vs = new ValueSet();
      vs.getCompose().addInclude(vsi);
      String src;
      try {
        src = new org.hl7.fhir.model.core.formats.JsonParser(context.getModelContext()).composeString(vs);
      } catch (Exception e) {
        src = null;
      }
      uuid = src == null ? UUIDUtilities.makeUuidUrn() : "urn:uuid:" + UUID.nameUUIDFromBytes(src.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      vsi.setUserData(UserDataNames.CACHED_UUID, uuid);
    }
    return uuid;
  }

  private boolean scanForCodeInValueSetInclude(String code, Set<SystemWithVersion> sys, List<StringWithCodes> problems, int i, ConceptSetComponent vsi) {
    if (vsi.hasValueSet()) {
      for (CanonicalType u : vsi.getValueSetList()) {
        if (!checkForCodeInValueSet(code, ValueSetUtilities.pinValueSet(u.getValue(), expansionParameters), u, sys, problems)) {
          return false;
        }
      }
    } else if (!vsi.hasSystem()) { 
      problems.add(new StringWithCodes(OpIssueCode.InferFailed, context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_SYSTEM__VALUE_SET_HAS_INCLUDE_WITH_NO_SYSTEM, code, valueset.getVersionedUrl(), i), I18nConstants.UNABLE_TO_RESOLVE_SYSTEM__VALUE_SET_HAS_INCLUDE_WITH_NO_SYSTEM));
      return false;
    }
    if (vsi.hasSystem()) {
      checkSystemKnownForInference(code, vsi);
      if (vsi.hasFilter()) {
        ValueSet vsDummy = new ValueSet();
        String uuid = dummyValueSetUrl(vsi);
        vsDummy.setVersion("1");
        vsDummy.setUrl(uuid);
        vsDummy.setStatus(PublicationStatus.ACTIVE);
        vsDummy.getCompose().addInclude(vsi);
        Coding c = new Coding().setCode(code).setSystem(vsi.getSystem());
        ValidationResult vr = context.validateCode(options.withGuessSystem(false), c, vsDummy);
        checkServerAnswered(vr);
        if (vr.isOk()) {
          sys.add(new SystemWithVersion(vsi.getSystem(), vsi.getVersion()));
        } else {
          // problems.add(new StringWithCode(OpIssueCode.InferFailed, context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_SYSTEM__VALUE_SET_HAS_INCLUDE_WITH_FILTER, code, valueset.getVersionedUrl(), i, vsi.getSystem(), filterSummary(vsi))));
          return false;
        }
      }
      CodeSystemProvider csp = CodeSystemProvider.factory(vsi.getSystem());
      if (csp != null) {
        Boolean ok = csp.checkCode(code);
        if (ok == null) {
          problems.add(new StringWithCodes(OpIssueCode.InferFailed, context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_SYSTEM_SYSTEM_IS_INDETERMINATE, code, valueset.getVersionedUrl(), vsi.getSystem()), I18nConstants.UNABLE_TO_RESOLVE_SYSTEM_SYSTEM_IS_INDETERMINATE));
          sys.add(new SystemWithVersion(vsi.getSystem(), vsi.getVersion()));
        } else if (ok) {
          sys.add(new SystemWithVersion(vsi.getSystem(), vsi.getVersion()));
        }
      } else {
        CodeSystem cs = resolveCodeSystem(vsi.getSystem(), vsi.getVersion(), vsi, valueset);
        if (cs != null && cs.getContent() == CodeSystemContentMode.COMPLETE) {
          if (vsi.hasConcept()) {
            for (ConceptReferenceComponent cc : vsi.getConceptList()) {
              boolean match = cs.getCaseSensitive() ? (cc.getCode() != null && cc.getCode().equals(code)) : (cc.getCode() != null && cc.getCode().equalsIgnoreCase(code));
              if (match) {
                sys.add(new SystemWithVersion(vsi.getSystem(), vsi.getVersion()));
              }
            }
          } else {
            ConceptDefinitionComponent cc = findCodeInConcept(cs.getConceptList(), code, cs.getCaseSensitive());
            if (cc != null) {
              sys.add(new SystemWithVersion(vsi.getSystem(), vsi.getVersion()));
            }
          }
        } else if (vsi.hasConcept()) {
          for (ConceptReferenceComponent cc : vsi.getConceptList()) {
            boolean match = (cc.getCode() != null && cc.getCode().equals(code));
            if (match) {
              sys.add(new SystemWithVersion(vsi.getSystem(), vsi.getVersion()));
            }
          }
        } else if (!VersionUtilities.isR6Plus(context.getFHIRVersion()) && Utilities.existsInList(code, "xml", "json", "ttl") && "urn:ietf:bcp:13".equals(vsi.getSystem())) {
          sys.add(new SystemWithVersion(vsi.getSystem(), vsi.getVersion()));
          return true;
        } else {
          ValueSet vsDummy = new ValueSet();
          String uuid = dummyValueSetUrl(vsi);
          vsDummy.setVersion("1");
          vsDummy.setUrl(uuid);
          vsDummy.setStatus(PublicationStatus.ACTIVE);
          vsDummy.getCompose().addInclude(vsi);
          ValidationResult vr = context.validateCode(options.withNoClient(), code, vsDummy);
          checkServerAnswered(vr);
          if (vr.isOk()) {
            sys.add(new SystemWithVersion(vsi.getSystem(), vsi.getVersion()));
          } else if (vr.isNoService()) {
            throw new TerminologyServiceException(TerminologyServiceException.NO_SERVICE_CODE);
          } else if (EXPAND_AFTER_VALIDATION_WHEN_INFERRING) {
            // this code is marked for removal as of 27-02-2026 - remove if no one misses it. (why on earth would it ever do anything but cause problems?)
            // ok, we'll try to expand this one then
            ValueSetExpansionOutcome vse = context.expandVS(new TerminologyOperationDetails(requiredSupplements), vsi, false, false);
            if (vse.isOk()) {
              if (!checkSystems(vse.getValueset().getExpansion().getContainsList(), code, sys, problems)) {
                return false;
              }
            } else {
              problems.add(new StringWithCodes(OpIssueCode.NotFound, context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_SYSTEM__VALUE_SET_HAS_INCLUDE_WITH_UNKNOWN_SYSTEM, code, valueset.getVersionedUrl(), i, vsi.getSystem(), vse.getAllErrors().toString()), I18nConstants.UNABLE_TO_RESOLVE_SYSTEM__VALUE_SET_HAS_INCLUDE_WITH_UNKNOWN_SYSTEM));
              return false;
            }
          } else {
            return false;
          }
        }
      }
    }
    return false;
  }

  /**
   * The system can only be inferred from all of the value set: if an include names a code system that isn't known,
   * the code might be in it, so the request can't be answered (an error, not a validation result)
   */
  private void checkSystemKnownForInference(String code, ConceptSetComponent vsi) {
    if (context.isNoTerminologyServer() && CodeSystemProvider.factory(vsi.getSystem()) == null && !"urn:ietf:bcp:13".equals(vsi.getSystem())
        && resolveCodeSystem(vsi.getSystem(), vsi.getVersion(), vsi, valueset) == null) {
      String url = vsi.hasVersion() ? vsi.getSystem() + "|" + vsi.getVersion() : vsi.getSystem();
      String msg = context.formatMessage(I18nConstants.UNABLE_TO_INFER_CODESYSTEM_UNKNOWN_SYSTEM, code, valueset.getVersionedUrl(), url);
      throw new VSCheckerException(msg, makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, null, msg, OpIssueCode.NotFound, null,
        I18nConstants.UNABLE_TO_INFER_CODESYSTEM_UNKNOWN_SYSTEM), TerminologyServiceErrorClass.INTERNAL_ERROR);
    }
  }

  private String filterSummary(ConceptSetComponent vsi) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (ConceptSetFilterComponent f : vsi.getFilterList()) {
      b.append(f.getProperty()+f.getOp().toCode()+f.getValue());
    }
    return b.toString();
  }

  private boolean checkForCodeInValueSet(String code, String uri, Element ctxt, Set<SystemWithVersion> sys, List<StringWithCodes> problems) {
    ValueSetValidator vs = getVs(uri, ctxt, null);
    return vs.scanForCodeInValueSet(code, sys, problems);
  }

  /*
   * Recursively go through all codes in the expansion and for any coding that matches the specified code, add the system for that coding
   * to the passed list. 
   */
  private boolean checkSystems(List<ValueSetExpansionContainsComponent> contains, String code, Set<SystemWithVersion> systems, List<StringWithCodes> problems) {
    for (ValueSetExpansionContainsComponent c: contains) {
      opContext.deadCheck("checkSystems "+code.toString());
      if (c.getCode() != null && c.getCode().equals(code)) {
        systems.add(new SystemWithVersion(c.getSystem(), c.getVersion()));
      }
      if (c.hasContains())
        checkSystems(c.getContainsList(), code, systems, problems);
    }
    return true;
  }
  
  public Boolean codeInValueSet(String path, String system, String version, String instanceVersion, String code, String display, ValidationProcessInfo info) throws FHIRException {
    if (valueset == null) {
      return null;
    }
    opContext.deadCheck("codeInValueSet: "+system+"#"+code);
    checkCanonical(info.getIssues(), path, valueset, valueset);
    Boolean result = false;
    String vspath = "ValueSet.compose";
      
    if (expansionAnswers()) {
      ValueSetExpansionContainsComponent found = findInExpansion(system, code, valueset.getExpansion().getContainsList());
      // activeOnly: an inactive code isn't in the value set as expanded with activeOnly
      if (found != null && found.getInactive() && (options.isActiveOnly() || (valueset.getCompose().hasInactive() && !valueset.getCompose().getInactive()))) {
        info.addIssue(makeIssue(IssueSeverity.ERROR, IssueType.BUSINESSRULE, path+".code", context.formatMessage(I18nConstants.STATUS_CODE_WARNING_CODE, "not active", code), OpIssueCode.CodeRule, null, I18nConstants.STATUS_CODE_WARNING_CODE));
        return false;
      }
      return found != null;
    } else if (valueset.hasCompose()) {
      String determinedVersion = null;
      if (instanceVersion == null) {
        // if we don't have a fixed version, and we have more than one possible version, we have to pick the version
        // now, by looking to see which version we can find the value in, starting from the most revent.
        List<ConceptSetComponent> includes = new ArrayList<>();
        for (ConceptSetComponent inc : valueset.getCompose().getIncludeList()) {
          if (inc.hasSystem() && inc.getSystem().equals(system)) {
            includes.add(inc);
          }
        }
        Set<String> versionSet = new HashSet<>();
        for (ConceptSetComponent inc : includes) {
          if (inc.hasVersion()) {
            versionSet.add(inc.getVersion());
          }
        }
        if (versionSet.size() > 0) {
          determinedVersion = pickApplicableVersion(versionSet, system, code, display);
        }
      }

      int i = 0;
      int c = 0;
      String foundVersion = null;
      // what an include that can't be checked (its code system, or that version of it, isn't known) reports is
      // held back: it's only why the code can't be found if no other include has it
      List<OperationOutcomeIssueComponent> uncheckedIncludeIssues = new ArrayList<>();
      Set<String> uncheckedIncludeSystems = new HashSet<>();
      for (ConceptSetComponent vsi : valueset.getCompose().getIncludeList()) {
        // an include with no version is any version of the code system, so it's considered whatever version was picked
        if ((determinedVersion == null || !vsi.hasVersion() || determinedVersion.equals(vsi.getVersion())) && shouldUseThisVersion(vsi, vsi.getSystem(), version)) {
          int issueCount = info.getIssues().size();
          Set<String> unknownBefore = unknownSystems == null ? null : new HashSet<>(unknownSystems);
          includeResolvedVersion = null;
          Boolean ok = inComponent(path, vsi, i, system, version, instanceVersion, code, display,valueset.getCompose().getIncludeList().size() == 1, info, vspath + ".include[" + c + "]", info.getIssues(), false);
          i++;
          c++;
          if (ok == null) {
            List<OperationOutcomeIssueComponent> added = info.getIssues().subList(issueCount, info.getIssues().size());
            uncheckedIncludeIssues.addAll(added);
            added.clear();
            if (unknownBefore != null) {
              for (String us : unknownSystems) {
                if (!unknownBefore.contains(us)) {
                  uncheckedIncludeSystems.add(us);
                }
              }
            }
          }
          if (ok == null && result != null && result == false) {
            result = null;
          } else if (ok != null && ok) {
            result = true;
            // the version the code was found in, if that's known: the version of the code system the include
            // resolved to (which is what the expansion keys its exclusions by), or else the include's, or the coding's
            foundVersion = includeResolvedVersion != null ? includeResolvedVersion : vsi.hasVersion() ? vsi.getVersion() : instanceVersion;
            break;
          }
        }
       }
      i = valueset.getCompose().getIncludeList().size();
      c = 0;
      for (ConceptSetComponent vsi : valueset.getCompose().getExcludeList()) {
        // as for an include: an exclude with no version is any version of the code system, so it applies whatever version was picked
        if ((determinedVersion == null || !vsi.hasVersion() || determinedVersion.equals(vsi.getVersion())) && excludeAppliesToVersion(vsi, foundVersion)) {
          Boolean nok = inComponent(path, vsi, i, system, version, instanceVersion, code, display,valueset.getCompose().getExcludeList().size() == 1, info, vspath + ".exclude[" + c + "]", info.getIssues(), true);
          i++;
          c++;
          if (nok == null && result != null && result == false) {
            result = null;
          } else if (nok != null && nok) {
            result = false;
          }
        }
      }
      if (result == null || !result) {
        info.getIssues().addAll(uncheckedIncludeIssues);
      } else if (unknownSystems != null) {
        // an include has the code: the unknown code systems of the includes that couldn't be checked didn't decide anything
        unknownSystems.removeAll(uncheckedIncludeSystems);
      }
    } 

    return result;
  }

  /**
   * Whether an exclude that names a version of a code system applies to a code found in another version of it - as
   * the expansion has it (ValueSetExpander: exclusions are keyed by version, unless versionsMatch), so that a code the
   * expansion lists is in the value set:
   * - an exclude with no version applies to every version
   * - an exclude with a version applies to that version only
   * - unless versionsMatch is true: in the request, or in the expansion parameters the value set declares, or (when neither says) because the includes and excludes
   *   are all of one code system, all with versions, and no exclude's version is included - such an exclude would do
   *   nothing, so it applies to every version (ValueSetExpander.checkForExclusionVersionSpecialCase)
   *
   * @param exc the exclude
   * @param foundVersion the version the code was found in (by an include), if that's known
   */
  private boolean excludeAppliesToVersion(ConceptSetComponent exc, String foundVersion) {
    if (!exc.hasVersion() || foundVersion == null || foundVersion.equals(exc.getVersion())) {
      return true;
    }
    // the exclude may name the version less exactly than the code system has it (1.0 for 1.0.0)
    CodeSystem cs = exc.hasSystem() ? context.fetchCodeSystem(exc.getSystem(), VersionResolutionRules.defaultRule(), exc.getVersion(), valueset) : null;
    if (cs != null && foundVersion.equals(cs.getVersion())) {
      return true;
    }
    return excludesIgnoreVersion();
  }

  private boolean excludesIgnoreVersion() {
    for (Parameters.ParametersParameterComponent p : expansionParameters.getParameterList()) {
      if ("versionsMatch".equals(p.getName()) && p.hasValue()) {
        return "true".equals(p.getValue().primitiveValue());
      }
    }
    // the value set can say so itself: the expansion parameters it declares are defaults for the request (as
    // ValueSetExpander.mergeComposeParameters has it), so that what's in the value set is what its expansion lists
    for (Extension ext : valueset.getCompose().getExtensionsByUrl(ExtensionDefinitions.EXT_VS_EXP_PARAM_NEW, ExtensionDefinitions.EXT_VS_EXP_PARAM_OLD)) {
      Extension value = ext.getExtensionByUrl("value");
      if ("versionsMatch".equals(ext.getExtensionString("name")) && value != null && value.hasValue()) {
        return "true".equals(value.getValue().primitiveValue());
      }
    }
    List<ConceptSetComponent> includes = valueset.getCompose().getIncludeList();
    List<ConceptSetComponent> excludes = valueset.getCompose().getExcludeList();
    if (includes.isEmpty() || excludes.isEmpty()) {
      return false;
    }
    String system = includes.get(0).getSystem();
    if (system == null) {
      return false;
    }
    for (ConceptSetComponent inc : includes) {
      if (!system.equals(inc.getSystem()) || !inc.hasVersion()) {
        return false;
      }
    }
    for (ConceptSetComponent exc : excludes) {
      if (!system.equals(exc.getSystem()) || !exc.hasVersion()) {
        return false;
      }
      for (ConceptSetComponent inc : includes) {
        if (exc.getVersion().equals(inc.getVersion())) {
          return false;
        }
      }
    }
    return true;
  }

  private boolean shouldUseThisVersion(ConceptSetComponent vsi, String system, String version) {
    // an include with no system (one that only imports value sets) plays no part in choosing a code
    // system version - the imported value sets choose their own - so it is always used
    if (version == null || system == null || version.equals(vsi.getVersion())) {
      return true;
    }
    return !hasMatchForVersion(valueset.getCompose().getIncludeList(), system, version);
  }

  private boolean hasMatchForVersion(List<ConceptSetComponent> includes, String system, String version) {
    for (ConceptSetComponent inc : includes) {
      if (system.equals(inc.getSystem()) && version.equals(inc.getVersion())) {
        return true;
      }
    }
    return false;
  }

  private String determineVersion(String path, @Nonnull String system, Element sysContext, String versionVS, String versionCoding, List<OperationOutcomeIssueComponent> issues, VersionAlgorithm va) {
    Resource source = valueset;

    // phase 1: get correct system version
    ElementHolder vssrc = new ElementHolder();
    String result = determineVersion(system, versionVS == null ? null : new CodeType(versionVS), va, vssrc);

    if (!Utilities.noString(versionCoding)) {
      // phase 3: figure out the correct code system version
      // if versionCoding is more detailed than result, then we use that instead
      if (versionIsMoreDetailed(va, result, versionCoding)) {
        result = versionCoding;
        source = null;
      }
      String key = system+"^"+result+"^"+versionVS+"^"+versionCoding;
      if (!checkedVersionCombinations.contains(key)) {
        checkedVersionCombinations.add(key);

        // phase 4: is the determined version compatible?
        CodeSystem cs = context.fetchResource(CodeSystem.class, system, ExtensionUtilities.getVersionResolutionRules(sysContext), result, source);
        if (cs != null) {
          checkVersion(path, versionStated(va, cs.getVersion(), versionVS, versionCoding), system, cs.getVersion(), va, issues);
        }
        if (cs != null && !(versionCoding.equals(cs.getVersion()) || versionIsMoreDetailed(va, versionCoding, cs.getVersion()))) {
          if (result == null) {
            if (cs.getVersion() != null || cs.getVersionNeeded()) { // if thre's no version in the codesystem. we don't make an issue about this
              issues.addAll(makeIssue(cs.getVersionNeeded() ? IssueSeverity.ERROR : IssueSeverity.WARNING, IssueType.INVALID, Utilities.noString(path) ? "version" : path + "." + "version",
                context.formatMessage(I18nConstants.VALUESET_VALUE_MISMATCH_DEFAULT, system, cs.getVersion(), notNull(versionVS), notNull(versionCoding)), OpIssueCode.VSProcessing, null, I18nConstants.VALUESET_VALUE_MISMATCH_DEFAULT));
            }
          } else if (!result.equals(versionVS)) {
            issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.INVALID, Utilities.noString(path) ? "version" : path + "." + "version",
              context.formatMessage(I18nConstants.VALUESET_VALUE_MISMATCH_CHANGED, system, result, notNull(versionVS), notNull(versionCoding)), OpIssueCode.VSProcessing, null, I18nConstants.VALUESET_VALUE_MISMATCH_CHANGED));
          } else if (!notNull(versionVS).equals(notNull(versionCoding))) {
            issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.INVALID, Utilities.noString(path) ? "version" : path + "." + "version",
              context.formatMessage(I18nConstants.VALUESET_VALUE_MISMATCH, system, notNull(versionVS), notNull(versionCoding)), OpIssueCode.VSProcessing, null, I18nConstants.VALUESET_VALUE_MISMATCH));
          }
          CodeSystem cs2 = context.fetchCodeSystem(system, VersionResolutionRules.defaultRule(), versionCoding, source);
          if (cs2 == null) {
            List<CodeSystem> list = context.fetchResourceVersions(CodeSystem.class, system);
            Set<String> versions = new HashSet<>();
            for (CodeSystem c : list) {
              versions.add(c.getVersion());
            }
            if (!unknownSystems.contains(system + '|' + versionCoding)) {
              unknownSystemError = TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED;
              unknownSystems.add(system + '|' + versionCoding);
              if (!versions.isEmpty()) {
                issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, Utilities.noString(path) ? "version" : path + "." + "system",
                  context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_VERSION, system, versionCoding, presentVersionList(versions)), OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM_VERSION));
              } else {
                issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, Utilities.noString(path) ? "version" : path + "." + "system",
                  context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM, system, versionCoding), OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM));

              }
            }
          }
        } else if (cs == null && result != null && !versionCoding.equals(result)) {
          issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.INVALID, Utilities.noString(path) ? "version" : path + "." + "version",
            context.formatMessage(I18nConstants.VALUESET_VALUE_MISMATCH, system, result, versionCoding), OpIssueCode.VSProcessing, null, I18nConstants.VALUESET_VALUE_MISMATCH));
        }
      }
    }
    return result;
  }

  private Object notNull(String s) {
    return s == null ? "" : s;
  }

  private boolean versionIsMoreDetailed(VersionAlgorithm va, String criteria, String candidate) {
    if (candidate == null) {
      return false;
    }
    if (criteria == null) {
      return false; // cannot be more detailed than nothing.
    }
    if (va == VersionAlgorithm.Unknown) {
      va = VersionAlgorithm.guessFormat(candidate);
    }
    switch (va) {
      case SemVer:
        return  VersionUtilities.isSemVerWithWildcards(criteria) && VersionUtilities.isSemVer(candidate, true) && VersionUtilities.versionMatches(criteria, candidate);
      default:
        return candidate.startsWith(criteria);
    }
  }

  private String determineVersion(@Nonnull String system, @Nullable Element version, VersionAlgorithm va, ElementHolder vssrc) {
    String result = version == null ? null : version.primitiveValue();
    if (result != null) {
      vssrc.setElement(version);
    }
    List<Parameters.ParametersParameterComponent> rules = new ArrayList<>();
    for (Parameters.ParametersParameterComponent p : expansionParameters.getParameterList()) {
      if ("force-system-version".equalsIgnoreCase(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null && p.getValue().primitiveValue().startsWith(system+"|")) {
        rules.add(p);
      }
      if ("system-version".equalsIgnoreCase(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null && p.getValue().primitiveValue().startsWith(system+"|")) {
        rules.add(p);
      }
    }
    boolean b = false;
    for (Parameters.ParametersParameterComponent t : rules) {
      if ("force-system-version".equals(t.getName())) {
        String tv = t.getValue().primitiveValue().substring(system.length() + 1);
        if (!b) {
          result = tv;
          b = true;
          vssrc.setElement(t.getValue());
        } else if (!tv.equals(result)) {
          throw failWithRequestIssue(IssueType.EXCEPTION, OpIssueCode.VersionError, null, I18nConstants.SYSTEM_VERSION_MULTIPLE_OVERRIDE, system, result, tv);
        }
      }
    }
    if (Utilities.noString(result)) {
      b = false;
      for (Parameters.ParametersParameterComponent t : rules) {
        if ("system-version".equals(t.getName())) {
          String tv = t.getValue().primitiveValue().substring(system.length() + 1);
          if (!b) {
            result = tv;
            b = true;
            vssrc.setElement(t.getValue());
          } else if (!tv.equals(result)) {
            throw failWithRequestIssue(IssueType.EXCEPTION, OpIssueCode.VersionError, null, I18nConstants.SYSTEM_VERSION_MULTIPLE_DEFAULT, system, result, tv);
          }
        }
      }
    }
    // check-system-version never influences which version of the code system is used: the version
    // is chosen as if it weren't there, and checkVersion then fails if it doesn't match (community
    // decision, Dec 2026: Zulip, Terminology Service Test Cases, 'check-system-version semantics')
    if (result == null && valueset != null && system != null) {
      Set<String> impliedVersions = new HashSet<>();
      Set<Element> impliedElements = new HashSet<>();
      boolean anyVersion = false;
      for (ConceptSetComponent inc : valueset.getCompose().getIncludeList()) {
        if (system.equals(inc.getSystem()) && inc.hasVersion()) {
          impliedVersions.add(inc.getVersion());
          impliedElements.add(inc);
        } else if (system.equals(inc.getSystem())) {
          anyVersion = true;
        }
      }
      // an include of the code system with no version is any version of it, so one version named
      // by another include doesn't imply the version
      if (impliedVersions.size() == 1 && !anyVersion) {
        result = impliedVersions.iterator().next();
        vssrc.setElement(impliedElements.iterator().next());
      }
      if (impliedElements.isEmpty()) { // now we're just trying to find a relevant source for rules tracking
        for (ConceptSetComponent inc : valueset.getCompose().getIncludeList()) {
          if (system.equals(inc.getSystem())) {
            vssrc.setElement(inc);
          }
        }
      }
    }
    return result;
  }

  /**
   * versionNeeded = true means that a version must be specified whenever the code system is referenced.
   * This is a check on the coding itself: a version pinned by the value set or by the parameters is
   * specific to that context, and doesn't travel with the coding, so it makes no difference here
   */
  private void checkVersionNeeded(List<OperationOutcomeIssueComponent> issues, String path, Coding code, CodeSystem cs) {
    if (cs.getVersionNeeded() && !code.hasVersion()) {
      String msg = context.formatMessage(I18nConstants.CODESYSTEM_VERSION_NEEDED, cs.getUrl());
      issues.addAll(makeIssue(IssueSeverity.WARNING, IssueType.BUSINESSRULE, Utilities.noString(path) ? "version" : path + ".version", msg, OpIssueCode.InvalidData, null, I18nConstants.CODESYSTEM_VERSION_NEEDED));
    }
  }

  /**
   * Whether the code system version used is one the request states - the value set pins the version,
   * or it's the version the coding has. When it is, a check-system-version failure is located at that
   * version; when the version is the default (nothing stated one), there's nothing to point at
   */
  private boolean versionStated(VersionAlgorithm va, String csVersion, String versionVS, String versionCoding) {
    if (!Utilities.noString(versionVS)) {
      return true;
    }
    // compared as the rest of this class compares versions: a code system version needn't be semver
    // (v3-MaritalStatus|2018-08-12), and VersionUtilities.versionMatches throws on one that isn't
    return !Utilities.noString(versionCoding) && csVersion != null && (versionCoding.equals(csVersion) || versionIsMoreDetailed(va, versionCoding, csVersion));
  }

  private void checkVersion(String path, boolean located, @Nonnull String system, @Nonnull String version, VersionAlgorithm va, List<OperationOutcomeIssueComponent> issues) {
    List<Parameters.ParametersParameterComponent> rules = new ArrayList<>();
    for (Parameters.ParametersParameterComponent p : expansionParameters.getParameterList()) {
      if ("check-system-version".equalsIgnoreCase(p.getName()) && p.hasValue() && p.getValue().primitiveValue() != null && p.getValue().primitiveValue().startsWith(system+"|")) {
        rules.add(p);
      }
    }
    for (Parameters.ParametersParameterComponent t : rules) {
      String tv = t.getValue().primitiveValue().substring(system.length() + 1);
      if (!versionsMatch(system, version, tv)) {
        if (issues == null) {
          throw failWithIssue(IssueType.EXCEPTION, OpIssueCode.VersionError, null, I18nConstants.VALUESET_VERSION_CHECK, system, version, tv);
        } else {
          String msg = context.formatMessage(I18nConstants.VALUESET_VERSION_CHECK, system, version, tv);
          if (!hasIssue(issues, msg)) {
             issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.EXCEPTION, !located ? null : Utilities.noString(path) ? "version" : path + "." + "version", msg, OpIssueCode.VersionError, null, I18nConstants.VALUESET_VERSION_CHECK));
          }
        }
      }
    }
  }

  private boolean hasIssue(List<OperationOutcomeIssueComponent> issues, String msg) {
    for (OperationOutcomeIssueComponent t : issues) {
      if (msg.equals(t.getDetails().getText())) {
        return true;
      }
    }
    return false;
  }

  /** part of a check was sent to a server, and the server couldn't answer, so the whole check can't be answered */
  private static class ServerCheckFailedException extends TerminologyServiceException {
    private static final long serialVersionUID = 1L;

    private ServerCheckFailedException(String message) {
      super(message);
    }
  }

  /** a server that couldn't answer hasn't said that the code isn't valid */
  private static void checkServerAnswered(ValidationResult res) {
    if (res.getErrorClass() == TerminologyServiceErrorClass.SERVER_ERROR) {
      throw new ServerCheckFailedException(res.getMessage());
    }
  }

  /** What an include that only lists codes says about a code, when its code system isn't known */
  private enum ListedCode { YES, OTHER_CASE, NO, UNKNOWN }

  /**
   * Whether a code is one of those an include lists, for an include whose code system isn't known. Only for an
   * include that lists its codes and has no filters: for any other, the code system decides what is in it
   * (UNKNOWN). OTHER_CASE: the include lists the code in another case - whether they are the same code depends on
   * whether the code system is case sensitive, which isn't known
   */
  private ListedCode listedWithoutCodeSystem(ConceptSetComponent vsi, String code) {
    if (code == null || !vsi.hasConcept() || vsi.hasFilter()) {
      return ListedCode.UNKNOWN;
    }
    ListedCode res = ListedCode.NO;
    for (ConceptReferenceComponent cc : vsi.getConceptList()) {
      if (code.equals(cc.getCode())) {
        return ListedCode.YES;
      } else if (code.equalsIgnoreCase(cc.getCode())) {
        res = ListedCode.OTHER_CASE;
      }
    }
    return res;
  }

  /**
   * The code as the value set lists it in another case, if it only lists the code in another case, in includes
   * for the system that only list codes. Otherwise null
   */
  private String listedInAnotherCase(String system, String code) {
    if (valueset == null || system == null || code == null) {
      return null;
    }
    String res = null;
    for (ConceptSetComponent vsi : valueset.getCompose().getIncludeList()) {
      if (system.equals(vsi.getSystem()) && vsi.hasConcept() && !vsi.hasFilter()) {
        for (ConceptReferenceComponent cc : vsi.getConceptList()) {
          if (code.equals(cc.getCode())) {
            return null;
          } else if (res == null && code.equalsIgnoreCase(cc.getCode())) {
            res = cc.getCode();
          }
        }
      }
    }
    return res;
  }

  private Boolean inComponent(String path, ConceptSetComponent vsi, int vsiIndex, String system, String version, String instanceVersion, String code, String display, boolean only, ValidationProcessInfo info,
                              String vspath, List<OperationOutcomeIssueComponent> issues, boolean excluding) throws FHIRException {
    opContext.deadCheck("inComponent "+vsiIndex);
    boolean ok = true;
    
    if (vsi.hasValueSet()) {
      if (isValueSetUnionImports()) {
        ok = false;
        for (UriType uri : vsi.getValueSetList()) {
          if (inImport(path, ValueSetUtilities.pinValueSet(uri.getValue(), expansionParameters), system, uri, version, instanceVersion, code, display, info)) {
            return true;
          }
        }
      } else {
        Boolean bok = inImport(path, ValueSetUtilities.pinValueSet(vsi.getValueSetList().get(0).getValue(), expansionParameters), system, vsi.getValueSetList().get(0), version, instanceVersion, code, display, info);
        if (bok == null) {
          return bok;
        }
        ok = bok;
        for (int i = 1; i < vsi.getValueSetList().size(); i++) {
          UriType uri = vsi.getValueSetList().get(i);
          ok = ok && inImport(path, ValueSetUtilities.pinValueSet(uri.getValue(), expansionParameters), system, uri, version, instanceVersion, code, display, info);
        }
      }
    }

    if (!vsi.hasSystem() || !ok) {
      return ok;
    }
    
    if (only && system == null) {
      // whether we know the system or not, we'll accept the stated codes at face value
      for (ConceptReferenceComponent cc : vsi.getConceptList()) {
        if ((cc.getCode() != null && cc.getCode().equals(code))) {
          return true;
        }
      }
    }

    if (system == null || !system.equals(vsi.getSystem()))
      return false;
    if (context.isNoTerminologyServer() && ValueSetUtilities.isServerSide(system)) {
      // the code system is left to a terminology server, and there is none. A code that an include doesn't list
      // isn't in it; anything else can't be said (and what is loaded for the code system is not looked at)
      if (listedWithoutCodeSystem(vsi, code) == ListedCode.NO) {
        return false;
      }
      info.setErr(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED);
      if (unknownSystems != null) {
        unknownSystems.add(system);
      }
      return null;
    }
    // ok, we need the code system
    CodeSystem csa = context.fetchCodeSystem(system, VersionResolutionRules.defaultRule()); //
    VersionAlgorithm va = csa == null ? VersionAlgorithm.Unknown : VersionAlgorithm.fromType(csa.getVersionAlgorithm());
    String actualVersion = determineVersion(path, system, vsi, vsi.getVersion(), instanceVersion, issues, va);
    CodeSystem cs = resolveCodeSystem(system, actualVersion, null, valueset);
    if (!excluding && cs != null && cs.hasVersion()) {
      includeResolvedVersion = cs.getVersion();
    }
    if (cs == null || (cs.getContent() != CodeSystemContentMode.COMPLETE && cs.getContent() != CodeSystemContentMode.FRAGMENT)) {
      if (throwToServer && listedWithoutCodeSystem(vsi, code) == ListedCode.NO) {
        // the include only lists codes, and the code isn't one of them in any case: it isn't in the include,
        // whatever the code system has, so there's nothing to ask a server
        return false;
      } else if (throwToServer) {
        // make up a transient value set with
        ValueSet vs = new ValueSet();
        vs.setStatus(PublicationStatus.ACTIVE);
        vs.setUrl(valueset.getUrl()+"--"+vsiIndex);
        vs.setVersion(valueset.getVersion());
        vs.getCompose().addInclude(vsi);
        // the server does this check, so the value set it gets has to require the supplements - there's no local
        // code system (or only a stub) to merge them into
        for (String s : supplementsFor(system, actualVersion)) {
          vs.addExtension(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED, new CanonicalType(s));
          seeUsedSupplement(s);
        }
        opContext.deadCheck("hit server "+vs.getVersionedUrl());
        ValidationResult res = context.validateCode(options.withNoClient(), new Coding(system, code, null), vs);
        checkServerAnswered(res);
        if (res.getErrorClass() == TerminologyServiceErrorClass.UNKNOWN || res.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED || res.getErrorClass() == TerminologyServiceErrorClass.RESOURCE_UNSUPPORTED) {
          if (info != null && res.getErrorClass() == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED) {
            // server didn't know the code system either - we'll take it face value
            if (!info.hasNotFound(system)) {
              String msg = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM, system);
              info.addIssue(makeIssue(IssueSeverity.WARNING, IssueType.UNKNOWN, path, msg, OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM));
              for (ConceptReferenceComponent cc : vsi.getConceptList()) {
                if ((cc.getCode() != null && cc.getCode().equals(code))) {
                  opContext.deadCheck("server true");
                  return true;
                }
              }
            }
            info.setErr(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED);
            opContext.deadCheck("server codesystem unsupported");
            return null;
          }
          opContext.deadCheck("server not found");
          return false;
        }
        if (res.getErrorClass() == TerminologyServiceErrorClass.NOSERVICE) {
          opContext.deadCheck("server no server");
          throw new NoTerminologyServiceException();
        }
        return res.isOk();
      } else {
        // whether the code is in the include can't be said without the code system - unless the include only lists
        // codes, and the code isn't one of them: then it isn't in it, whatever the code system would say. The code
        // system is still reported as unknown, but that is not why the code isn't in the include
        boolean notListed = listedWithoutCodeSystem(vsi, code) == ListedCode.NO;
        if (!notListed) {
          info.setErr(TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED);
        }
        if (unknownSystems != null) {
          if (actualVersion == null) {
            unknownSystems.add(system);
          } else {
             unknownSystems.add(system+"|"+actualVersion);
          }
        }
        // (a code system that is here, but with no codes to check against, is not an unknown version)
        Set<String> versions = cs != null ? new HashSet<>() : resolveCodeSystemVersions(system);
        if (!versions.isEmpty()) {
          String msg = context.formatMessage(I18nConstants.UNKNOWN_CODESYSTEM_VERSION, system, actualVersion, presentVersionList(versions));
          if (!hasIssue(issues, msg)) {
            issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, Utilities.noString(path) ? "version" : path + "." + "system", msg, OpIssueCode.NotFound, null, I18nConstants.UNKNOWN_CODESYSTEM_VERSION));
          }
        }
        return notListed ? false : null;
      }
    } else {
      info.setFoundVersion(cs.getVersion());
      checkVersion(path, versionStated(va, cs.getVersion(), vsi.getVersion(), instanceVersion), vsi.getSystem(), cs.getVersion(), va, issues);
      checkCanonical(info.getIssues(), path, cs, valueset);
      // filters, the listed concepts and the inactive check use the code as the code system has it: in a
      // code system that isn't case sensitive the code may be written in another case
      String csCode = codeSystemForm(cs, code);
      if ((valueset.getCompose().hasInactive() && !valueset.getCompose().getInactive()) || options.isActiveOnly()) {
        if (!excluding && CodeSystemUtilities.isInactive(cs, csCode)) {
          info.addIssue(makeIssue(IssueSeverity.ERROR, IssueType.BUSINESSRULE, path+".code", context.formatMessage(I18nConstants.STATUS_CODE_WARNING_CODE, "not active", code), OpIssueCode.CodeRule, null, I18nConstants.STATUS_CODE_WARNING_CODE));
          return false;
        }
      }
      // a fragment doesn't have all of the code system. A list of codes decides whatever the code system has: a
      // code that is listed is in the include (or the exclude), and one that isn't is not. But what a filter selects
      // depends on all of the code system: a fragment can show that the filter selects a code, not that it doesn't.
      // And an include of all of the code system has the codes the fragment lacks. In those two cases the code is
      // not reported as outside the value set
      boolean fragment = cs.getContent() == CodeSystemContentMode.FRAGMENT;
      if (vsi.hasFilter()) {
        ok = true;
        int i = 0;
        for (ConceptSetFilterComponent f : vsi.getFilterList()) {
          if (!codeInFilter(cs, vspath+".filter["+i+"]", system, f, csCode)) {
            if (fragment && !excluding && !vsi.hasConcept()) {
              if (!options.isMembershipOnly()) {
                String msg = context.formatMessage(I18nConstants.VALUESET_FILTER_FRAGMENT, code, filterText(vsi), cs.getUrl());
                info.addIssue(makeIssue(IssueSeverity.WARNING, IssueType.INFORMATIONAL, path+".code", msg, OpIssueCode.CodeComment, null, I18nConstants.VALUESET_FILTER_FRAGMENT));
              }
              return true;
            }
            return false;
          }
          i++;
        }
      }

      List<ConceptDefinitionComponent> list = cs.getConceptList();
      ok = validateCodeInConceptList(code, cs, list, excluding) || isReservedCodeMember(cs, vsi, code);
      if (!ok && fragment && !vsi.hasFilter() && (vsi.hasConcept() || !excluding)) {
        // not in the fragment: a list still decides, and all of the code system might have it
        ok = true;
      }
      if (ok && vsi.hasConcept()) {
        for (ConceptReferenceComponent cc : vsi.getConceptList()) {
          if (cc.getCode() != null && (cc.getCode().equals(code) || cc.getCode().equals(csCode) || (!cs.getCaseSensitive() && cc.getCode().equalsIgnoreCase(code)))) {
            String sstatus = cc.getExtensionString(ExtensionDefinitions.EXT_STANDARDS_STATUS);
            if (!excluding && Utilities.existsInList(sstatus, "withdrawn", "deprecated")) {
              String msg = context.formatMessage(I18nConstants.CONCEPT_DEPRECATED_IN_VALUESET, cs.getUrl(), cc.getCode(), sstatus, valueset.getVersionedUrl());
              info.addIssue(makeIssue(IssueSeverity.WARNING, IssueType.BUSINESSRULE, path+".code", msg, OpIssueCode.CodeComment, null, I18nConstants.CONCEPT_DEPRECATED_IN_VALUESET));
            } else if (!excluding && cc.hasExtension(ExtensionDefinitions.EXT_VALUESET_DEPRECATED)) {
              String msg = context.formatMessage(I18nConstants.CONCEPT_DEPRECATED_IN_VALUESET, cs.getUrl(), cc.getCode(), "deprecated", valueset.getVersionedUrl());
              info.addIssue(makeIssue(IssueSeverity.WARNING, IssueType.BUSINESSRULE, path+".code", msg, OpIssueCode.CodeComment, null, I18nConstants.CONCEPT_DEPRECATED_IN_VALUESET));
            }
            return true;
          }
        }
        return false;
      } else {
        return ok || (fragment && !excluding && !vsi.hasFilter() && !vsi.hasConcept());
      }
    }
  }

  /** the filters of an include, as text for a message */
  private String filterText(ConceptSetComponent vsi) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(",");
    for (ConceptSetFilterComponent f : vsi.getFilterList()) {
      b.append(f.getProperty()+" "+(f.hasOp() ? f.getOp().toCode() : "")+" "+f.getValue());
    }
    return b.toString();
  }

  protected boolean isValueSetUnionImports() {
    PackageInformation p = (PackageInformation) valueset.getSourcePackage();
    if (p != null) {
      return p.getDate().before(new GregorianCalendar(2022, Calendar.MARCH, 31).getTime());
    } else {
      return false;
    }
  }

  /**
   * A code in a code space the code system reserves for users to define their own codes
   * (codesystem-reservedCodeSpace) isn't one of its concepts, but it is a member of an include of all of the
   * code system (which is why the expansion of one is marked unclosed), and of an include that lists it (the
   * expansion lists it). A filter never selects one: reserved codes have no hierarchy or properties, and the
   * expander doesn't include them either.
   */
  private boolean isReservedCodeMember(CodeSystem cs, ConceptSetComponent vsi, String code) {
    return !vsi.hasFilter() && !cs.hasUserData(UserDataNames.tx_cs_special) && CodeSystemUtilities.isInReservedCodeSpace(cs, code);
  }

  private boolean codeInFilter(CodeSystem cs, String path, String system, ConceptSetFilterComponent f, String code) throws FHIRException {
    String v = f.getValue();
    if (v == null) {
      List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
      issues.addAll(makeIssue(IssueSeverity.ERROR, IssueType.INVALID, path, context.formatMessage(I18nConstants.UNABLE_TO_HANDLE_SYSTEM_FILTER_WITH_NO_VALUE,
        cs.getUrl(), f.getProperty(), f.getOp().toCode()), OpIssueCode.VSProcessing, null, I18nConstants.UNABLE_TO_HANDLE_SYSTEM_FILTER_WITH_NO_VALUE));
      throw new VSCheckerException(context.formatMessage(I18nConstants.UNABLE_TO_HANDLE_SYSTEM_FILTER_WITH_NO_VALUE, cs.getUrl(), f.getProperty(), f.getOp().toCode()), issues, TerminologyServiceErrorClass.INTERNAL_ERROR);
      
    }
    checkFilterRegex(f, path);
    if ("concept".equals(f.getProperty()))
      return codeInConceptFilter(cs, f, code);
    else if ("code".equals(f.getProperty()) && (f.getOp() == FilterOperator.ISA || f.getOp() == FilterOperator.ISNOTA || f.getOp() == FilterOperator.DESCENDENTOF || f.getOp() == FilterOperator.CHILDOF || f.getOp() == FilterOperator.GENERALIZES))
      // the hierarchy filters work on the code itself, so 'code' is taken to mean 'concept' - as the expander does
      return codeInConceptFilter(cs, f, code);
    else if ("code".equals(f.getProperty()) && f.getOp() == FilterOperator.REGEX)
      return codeInRegexFilter(cs, f, code);
    else if ("code".equals(f.getProperty()) && f.getOp() == FilterOperator.EQUAL)
      return codeInCodeEquals(cs, f, code);
    else if ("code".equals(f.getProperty()) && f.getOp() == FilterOperator.IN)
      return codeInList(cs, f, code);
    else if ("code".equals(f.getProperty()) && f.getOp() == FilterOperator.NOTIN)
      return !codeInList(cs, f, code);
    else if (KnownProperties.isKnownProperty(cs, f.getProperty())) {
      // notSelectable, status, inactive, deprecated have their built-in meaning, whether or not
      // the code system declares them (see KnownProperties) - checked first, as the expander does
      return codeInKnownPropertyFilter(cs, f, code);
    } else if (CodeSystemUtilities.isDefinedProperty(cs, f.getProperty()) || CodeSystemUtilities.redefinesStandardProperty(cs, f.getProperty())) {
      // (a standard property code the code system declares with a uri of its own is its own property)
      return codeInPropertyFilter(cs, f, code);
    } else {
      log.error("todo: handle filters with property = "+f.getProperty()+" "+f.getOp().toCode());
      throw new FHIRException(context.formatMessage(I18nConstants.UNABLE_TO_HANDLE_SYSTEM__FILTER_WITH_PROPERTY__, cs.getUrl(), f.getProperty(), f.getOp().toCode()));
    }
  }

  private boolean codeInPropertyFilter(CodeSystem cs, ConceptSetFilterComponent f, String code) {
    switch (f.getOp()) {
    case EQUAL:
      if (f.getValue() == null) {
        return false;
      }
      // a concept can have more than one value for a property: any of them can match
      for (DataType d : propertyValues(cs, code, f.getProperty())) {
        if (d instanceof Coding ? CodingUtilities.filterEquals((Coding) d, f.getValue()) : f.getValue().equals(d.primitiveValue())) {
          return true;
        }
      }
      return false;
    case EXISTS: 
      return PropertyFilter.existsFilterMatches(f.getValue(), !propertyValues(cs, code, f.getProperty()).isEmpty());
    case REGEX:
      if (f.getValue() == null) {
        return false;
      }
      for (DataType d : propertyValues(cs, code, f.getProperty())) {
        if (d instanceof Coding ? CodingUtilities.filterMatches((Coding) d, f.getValue()) : d.primitiveValue() != null && regexMatchSafe(d.primitiveValue(), f.getValue())) {
          return true;
        }
      }
      return false;
    case IN:
      if (f.getValue() == null) {
        return false;
      }
      return propertyValueListed(cs, code, f);
    case NOTIN:
      if (f.getValue() == null) {
        return true;
      }
      return !propertyValueListed(cs, code, f);
    default:
      log.error("todo: handle property filters with op = "+f.getOp());
      throw new FHIRException(context.formatMessage(I18nConstants.UNABLE_TO_HANDLE_SYSTEM__PROPERTY_FILTER_WITH_OP__, cs.getUrl(), f.getOp()));
    }
  }
  
  /** The values a concept has for a property (by the code of the property, or as the code system names it). No nulls */
  private List<DataType> propertyValues(CodeSystem cs, String code, String property) {
    List<DataType> res = new ArrayList<>();
    ConceptDefinitionComponent def = CodeSystemUtilities.getCode(cs, code);
    if (def != null) {
      CodeSystem.PropertyComponent defn = CodeSystemUtilities.getPropertyDefinition(cs, property);
      for (ConceptPropertyComponent cp : CodeSystemUtilities.getPropertyValues(def, defn != null ? defn.getCode() : property)) {
        if (cp.hasValue()) {
          res.add(cp.getValue());
        }
      }
    }
    return res;
  }

  /** in / not-in: whether one of the values the concept has for the property is one of the (comma separated) values of the filter */
  private boolean propertyValueListed(CodeSystem cs, String code, ConceptSetFilterComponent f) {
    String[] values = f.getValue().split("\\,");
    for (DataType d : propertyValues(cs, code, f.getProperty())) {
      String v = d.primitiveValue();
      for (String value : values) {
        if (v != null && v.equals(value.trim())) {
          return true;
        }
      }
    }
    return false;
  }

  private boolean codeInKnownPropertyFilter(CodeSystem cs, ConceptSetFilterComponent f, String code) {
    if (!KnownProperties.isSupportedOperation(f.getOp())) {
      log.error("todo: handle known property filters with op = "+f.getOp());
      throw new FHIRException(context.formatMessage(I18nConstants.UNABLE_TO_HANDLE_SYSTEM__PROPERTY_FILTER_WITH_OP__, cs.getUrl(), f.getOp()));
    }
    ConceptDefinitionComponent def = CodeSystemUtilities.findCode(cs.getConceptList(), code);
    return def != null && KnownProperties.selects(f, KnownProperties.getValue(cs, def, f.getProperty()));
  }

  private boolean codeInRegexFilter(CodeSystem cs, ConceptSetFilterComponent f, String code) {
    return regexMatchSafe(code, f.getValue());
  }
  private boolean regexMatchSafe(String value, String regex) {
    try {
      boolean matched = RegexTimeout.matches(value, regex);
      return matched;
    } catch (TimeoutException e) {
      throw new FHIRException(context.formatMessage(I18nConstants.REGEX_MATCH_TIMED_OUT, regex));
    }
  }

  private boolean codeInConceptFilter(CodeSystem cs, ConceptSetFilterComponent f, String code) throws FHIRException {
    switch (f.getOp()) {
    case ISA: return codeInConceptIsAFilter(cs, f, code, false);
    case EQUAL:
      return codeInCodeEquals(cs, f, code);
    case GENERALIZES:
      return codeGeneralizes(cs, f, code);
    case ISNOTA:
      // a filter on a code the code system doesn't have selects nothing, as is-a on it does - not every code (the
      // value set is invalid: see addInvalidValueSetIssues)
      if (f.getValue() == null || findCodeInConcept(cs.getConceptList(), f.getValue(), cs.getCaseSensitive()) == null) {
        return false;
      }
      return !codeInConceptIsAFilter(cs, f, code, false);
    case DESCENDENTOF: return codeInConceptIsAFilter(cs, f, code, true); 
    case CHILDOF: return codeInConceptChildOfFilter(cs, f, code);
    case IN: return codeInList(cs, f, code);
    case NOTIN: return !codeInList(cs, f, code);
    default:
      log.error("todo: handle concept filters with op = "+f.getOp());
      throw new FHIRException(context.formatMessage(I18nConstants.UNABLE_TO_HANDLE_SYSTEM__CONCEPT_FILTER_WITH_OP__, cs.getUrl(), f.getOp()));
    }
  }

  // concept in / code in: the code is one of the listed codes (comma separated). The listed codes are taken as the
  // code system has them: in a code system that isn't case sensitive they may be written in another case
  private boolean codeInList(CodeSystem cs, ConceptSetFilterComponent f, String code) {
    if (f.getValue() == null || code == null) {
      return false;
    }
    String[] listed = f.getValue().split("\\,");
    for (String v : listed) {
      if (code.equals(codeSystemForm(cs, v.trim()))) {
        return true;
      }
    }
    return false;
  }

  private boolean codeInCodeEquals(CodeSystem cs, ConceptSetFilterComponent f, String code) throws FHIRException {
    // code = X and concept = X select the code X, written as the code system has it
    return f.getValue() != null && code != null && code.equals(codeSystemForm(cs, f.getValue()));
  }

  /** generalizes: the code of the filter, and the codes above it */
  private boolean codeGeneralizes(CodeSystem cs, ConceptSetFilterComponent f, String code) {
    if (f.getValue() == null || code == null) {
      return false;
    }
    ConceptDefinitionComponent cc = findCodeInConcept(cs.getConceptList(), code, cs.getCaseSensitive());
    return cc != null && findCodeInConcept(cc, f.getValue(), cs.getCaseSensitive()) != null;
  }

  /**
   * child-of: the direct children of the filter value, and only those - not the value itself, and
   * not its grandchildren (which is what makes it different from descendent-of). The expansion
   * does the same thing by passing a depth limit of 0 to addCodeAndDescendents.
   */
  private boolean codeInConceptChildOfFilter(CodeSystem cs, ConceptSetFilterComponent f, String code) {
    ConceptDefinitionComponent cc = findCodeInConcept(cs.getConceptList(), f.getValue(), cs.getCaseSensitive());
    if (cc == null) {
      return false;
    }
    for (ConceptDefinitionComponent child : childrenOf(cc)) {
      if (codeMatches(cs, child, code)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The direct children of a concept, from both sources the hierarchy can come from: nested
   * concepts, and the cross-links built from the #parent property by crossLinkCodeSystem().
   */
  @SuppressWarnings("unchecked")
  private List<ConceptDefinitionComponent> childrenOf(ConceptDefinitionComponent cc) {
    List<ConceptDefinitionComponent> res = new ArrayList<>(cc.getConceptList());
    if (cc.hasUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK)) {
      res.addAll((List<ConceptDefinitionComponent>) cc.getUserData(CodeSystemUtilities.USER_DATA_CROSS_LINK));
    }
    return res;
  }

  private boolean codeMatches(CodeSystem cs, ConceptDefinitionComponent cd, String code) {
    return code.equals(cd.getCode()) || (!cs.getCaseSensitive() && code.equalsIgnoreCase(cd.getCode()));
  }

  private boolean codeInConceptIsAFilter(CodeSystem cs, ConceptSetFilterComponent f, String code, boolean excludeRoot) {
    if (!excludeRoot && code.equals(f.getValue())) {
      return true;
    }
    ConceptDefinitionComponent cc = findCodeInConcept(cs.getConceptList(), f.getValue(), cs.getCaseSensitive());
    if (cc == null) {
      return false;
    }
    ConceptDefinitionComponent cc2 = findCodeInConcept(cc, code, cs.getCaseSensitive());
    // the root itself (is-a) may be written in another case than the filter has it
    return cc2 != null && (cc2 != cc || !excludeRoot);
  }

  public boolean validateCodeInConceptList(String code, CodeSystem def, List<ConceptDefinitionComponent> list, boolean excluding) {
    opContext.deadCheck("validateCodeInConceptList");
    if (def.hasUserData(UserDataNames.tx_cs_special)) {
      return ((SpecialCodeSystem) def.getUserData(UserDataNames.tx_cs_special)).findConcept(new Coding().setCode(code)) != null; 
    } else if (def.getCaseSensitive()) {
      for (ConceptDefinitionComponent cc : list) {
        if ((cc.getCode() != null && cc.getCode().equals(code))) { 
          return true;
        }
        if (cc.hasConcept() && validateCodeInConceptList(code, def, cc.getConceptList(), excluding)) {
          return true;
        }
      }
    } else {
      for (ConceptDefinitionComponent cc : list) {
        if (cc.getCode() != null && cc.getCode().equalsIgnoreCase(code)) {
          return true;
        }
        if (cc.hasConcept() && validateCodeInConceptList(code, def, cc.getConceptList(), excluding)) {
          return true;
        }
      }
    }
    return false;
  }

  private ValueSetValidator getVs(String url, Element ctxt, ValidationProcessInfo info) {
    if (inner.containsKey(url)) {
      return inner.get(url);
    }
    ValueSet vs = context.findTxResource(ValueSet.class, url, ExtensionUtilities.getVersionResolutionRules(ctxt), null, valueset);
    if (vs == null && info != null) {
      unknownValueSets.add(url);
      info.addIssue(makeIssue(IssueSeverity.ERROR, IssueType.NOTFOUND, null, context.formatMessage(I18nConstants.UNABLE_TO_RESOLVE_VALUE_SET_, url), OpIssueCode.NotFound, null, I18nConstants.UNABLE_TO_RESOLVE_VALUE_SET_));
    }
    ValueSetValidator vsc = new ValueSetValidator(context, opContext.copy(), options, vs, localContext, expansionParameters, tcm, registry);
    vsc.setThrowToServer(throwToServer);
    // this value set's supplements, and those it got from the value sets that import it, apply to the one it imports
    addAllDistinct(vsc.inheritedSupplements, requiredSupplements);
    addAllDistinct(vsc.inheritedSupplements, inheritedSupplements);
    inner.put(url, vsc);
    return vsc;
  }
  
  private Boolean inImport(String path, String uri, String system, Element ctxt, String version, String instanceVersion, String code, String display, ValidationProcessInfo info) throws FHIRException {
    ValueSetValidator vs = getVs(uri, ctxt, info);
    if (vs == null) {
      return false;
    } else {
      // the imported value set's unknown code systems are this one's: they're what its answer was caused by
      vs.setUnknownSystems(unknownSystems);
      Boolean ok = vs.codeInValueSet(path, system, version, instanceVersion, code, display, info);
      return ok;
    }
  }


  private String getPreferredDisplay(ConceptReferenceComponent cc) {
    if (!options.hasLanguages()) {
      return cc.getDisplay();
    }
    if (LanguageUtils.langsMatch(options.getLanguages(), valueset.getLanguage())) {
      return cc.getDisplay();
    }
    // if there's no language, we default to accepting the displays as (US) English
    if (valueset.getLanguage() == null && (options.langSummary().contains("en") || options.langSummary().contains("en-US"))) {
      return cc.getDisplay();
    }
    for (ConceptReferenceDesignationComponent d : cc.getDesignationList()) {
      if (!d.hasUse() && LanguageUtils.langsMatch(options.getLanguages(), d.getLanguage())) {
        return d.getValue();
      }
    }
    for (ConceptReferenceDesignationComponent d : cc.getDesignationList()) {
      if (LanguageUtils.langsMatch(options.getLanguages(), d.getLanguage())) {
        return d.getValue();
      }
    }
    return cc.getDisplay();
  }


  private String getPreferredDisplay(ConceptDefinitionComponent cc, CodeSystem cs) {
    if (!options.hasLanguages()) {
      return cc.getDisplay();
    }
    if (cs != null && LanguageUtils.langsMatch(options.getLanguages(), cs.getLanguage())) {
      return cc.getDisplay();
    }
    // if there's no language, we default to accepting the displays as (US) English
    if ((cs == null || cs.getLanguage() == null) && (options.langSummary().contains("en") || options.langSummary().contains("en-US"))) {
      return cc.getDisplay();
    }
    for (ConceptDefinitionDesignationComponent d : cc.getDesignationList()) {
      if (!d.hasUse() && LanguageUtils.langsMatch(options.getLanguages(), d.getLanguage())) {
        return d.getValue();
      }
    }
    for (ConceptDefinitionDesignationComponent d : cc.getDesignationList()) {
      if (LanguageUtils.langsMatch(options.getLanguages(), d.getLanguage())) {
        return d.getValue();
      }
    }
    return cc.getDisplay();
  }

  private static class ElementHolder {
    @Getter @Setter private Element element;
  }

  private String pickApplicableVersion(Set<String> vset, String system, String code, String display) throws FHIRException {
    List<String> found = new ArrayList<>();
    for (String v : vset) {
      CodeSystem cs = resolveCodeSystem(system, v, null, null);
      if (cs != null) {
        ConceptDefinitionComponent cd = cs.getDefinitionByCode(code);
        if (cd != null) {
          if (display == null || displayIsOk(cs, cd, display)) {
            found.add(v);
          }
        }
      }
    }
    // if it was found in all of them, we don't do anything
    if (found.size() == vset.size()) {
      return null;
    }
    if (!found.isEmpty()) {
      found.sort((a, b) -> -VersionUtilities.compareVersionsGeneral(a, b));
      return found.get(0);
    } else {
      // well, none of them, we'll go with the latest
      List<String> sorted = new ArrayList<>(vset);
      sorted.sort((a, b) -> -VersionUtilities.compareVersionsGeneral(a, b));
      return sorted.get(0);
    }
  }

  private boolean displayIsOk(CodeSystem cs, ConceptDefinitionComponent cd, String display) {
    if (display.equals(cd.getDisplay())) {
      return true;
    }
    for (ConceptDefinitionDesignationComponent d : cd.getDesignationList()) {
      if (display.equals(d.getValue())) {
        return true;
      }
    }
    return false;
  }

  @Override
  protected boolean isDraftSuppressed(CanonicalResource resource) {
    return DependencyStatus.isDraftSuppressed(resource, options);
  }

  @Override
  protected boolean isExample() {
    return options != null && options.isExample();
  }

}