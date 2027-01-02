package org.hl7.fhir.standalone.terminology.client;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;
import org.hl7.fhir.model.core.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.utilities.OperationOutcomeUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.i18n.I18nBase;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;

import java.io.IOException;
import java.util.*;

/**
 * What a terminology server's answer means: the result of a $validate-code, whether a batch answer belongs to the
 * code it is matched with, and what class of error a failed $expand is. Moved here from BaseWorkerContext unchanged;
 * it reads responses, and doesn't send anything or use any cache.
 * <p>
 * It keeps no state of its own beyond the model context and the messages it is given, so it can be made whenever it
 * is needed.
 */
public class TxResultInterpreter {

  private final IModelContext modelContext;
  private final I18nBase i18n;

  /**
   * @param modelContext the model context the issues it makes belong to
   * @param i18n where its messages are formatted (the worker context, in its current locale)
   */
  public TxResultInterpreter(IModelContext modelContext, I18nBase i18n) {
    this.modelContext = modelContext;
    this.i18n = i18n;
  }

  /**
   * Did the $expand fail because the server couldn't be reached just then, rather than with an answer from it? That's
   * no response at all (a timeout or a network error), or a 408, 429, 502, 503 or 504. Those get SERVER_ERROR, which
   * TerminologyCache.store() keeps for this run only (#2524). See classifyExpansionFailure for how the other
   * failures are classed.
   */
  public static boolean isServerUnavailable(Throwable e) {
    boolean noResponse = false;
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof EFhirClientException && ((EFhirClientException) t).getCode() > 0) {
        // there was a response, so its status decides
        return Utilities.existsInList(((EFhirClientException) t).getCode(), 408, 429, 502, 503, 504);
      }
      if (t instanceof IOException) {
        noResponse = true;
      }
    }
    return noResponse;
  }

  /**
   * The error class of an $expand that threw instead of returning an expansion. Only an answer from the server about
   * the request is cached for later runs; the other classes are kept for this run only by TerminologyCache.store()
   * (see isTransientFailure there), so the request is made again next run:
   * <ul>
   *   <li>no response (a timeout or a network error), a 408, 429, 502, 503 or 504, or a server that lost its cache
   *   twice running: SERVER_ERROR</li>
   *   <li>the server couldn't be connected to, so the request wasn't made: SERVER_ERROR, whatever status it gave</li>
   *   <li>a 401, 403 or 407: NOSERVICE - we may not use the server (or the proxy to it), which says nothing about the
   *   value set</li>
   *   <li>a 500 or any other 5xx: INTERNAL_ERROR - the server failed rather than answering</li>
   *   <li>no response status and no OperationOutcome: INTERNAL_ERROR - the request failed on this side</li>
   * </ul>
   * Any other response is the server's answer: the class its OperationOutcome gives (SERVER_ERROR if the issue is
   * transient, lock-error, timeout or throttled - see OperationOutcomeUtilities.getTerminologyErrorClass), otherwise
   * UNKNOWN.
   */
  public static TerminologyServiceErrorClass classifyExpansionFailure(Throwable e) {
    if (TerminologyClientContext.isCacheGone(e) || isServerUnavailable(e)) {
      return TerminologyServiceErrorClass.SERVER_ERROR;
    }
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof TerminologyClientContext.ServerNotConnectedException) {
        return TerminologyServiceErrorClass.SERVER_ERROR;
      }
      if (t instanceof EFhirClientException) {
        EFhirClientException fe = (EFhirClientException) t;
        int code = fe.getCode();
        if (code == 401 || code == 403 || code == 407) {
          return TerminologyServiceErrorClass.NOSERVICE;
        }
        if (code >= 500) {
          return TerminologyServiceErrorClass.INTERNAL_ERROR;
        }
        if (fe.hasServerErrors()) {
          return OperationOutcomeUtilities.getTerminologyErrorClass(fe.getServerErrors().get(0));
        }
        if (code > 0) {
          return TerminologyServiceErrorClass.UNKNOWN;
        }
      }
    }
    return TerminologyServiceErrorClass.INTERNAL_ERROR;
  }

  /**
   * Batch results are matched to the requests by position, so a server that returns them in the wrong
   * order would silently give each code another code's answer - and that answer would then be cached
   * against the wrong code. Servers that support batch validation are tested to echo the system and code
   * of each item, so we check them, and refuse the whole batch rather than mis-attribute any of it.
   */
  public void checkBatchResultMatches(TerminologyClientContext tc, CodingValidationRequest requestAtIndex, Parameters result, int index) {
    String system = null;
    String code = null;
    for (ParametersParameterComponent parameter : result.getParameterList()) {
      if (parameter.hasValue()) {
        if ("system".equals(parameter.getName())) {
          system = parameter.getValue().primitiveValue();
        } else if ("code".equals(parameter.getName())) {
          code = parameter.getValue().primitiveValue();
        }
      }
    }
    Coding requestCoding = requestAtIndex.getCoding();
    // the system is only checked when we asked with one - with inferSystem, the server picks it
    boolean mismatch = (code != null && !code.equals(requestCoding.getCode()))
      || (system != null && requestCoding.hasSystem() && !system.equals(requestCoding.getSystem()));
    if (mismatch) {
      throw new FHIRException(i18n.formatMessage(I18nConstants.TX_SERVER_BATCH_RESPONSE_MISMATCH, tc.getAddress(), index,
        (system == null ? "" : system + "#") + code, requestCoding.getSystem() + "#" + requestCoding.getCode()));
    }
  }

  /**
   * The ValidationResult a $validate-code response says
   *
   * @param pOut the response
   * @param vs the url of the value set validated against, or null
   * @param server the address of the server that answered
   * @param txLink the id of the request in the tx log, or null
   */
  public ValidationResult processValidationResult(Parameters pOut, String vs, String server, String txLink) {
    boolean ok = false;
    String message = null;
    String display = null;
    String system = null;
    String code = null;
    String version = null;
    boolean inactive = false;
    String status = null;
    String diagnostics = null;
    List<OperationOutcomeIssueComponent> issues = new ArrayList<>();
    Set<String> unknownSystems = new HashSet<>();

    TerminologyServiceErrorClass err = TerminologyServiceErrorClass.UNKNOWN;
    for (ParametersParameterComponent p : pOut.getParameterList()) {
      if (p.hasValue()) {
        if (p.getName().equals("result")) {
          ok = ((BooleanType) p.getValue()).getValue().booleanValue();
        } else if (p.getName().equals("message")) {
          message = p.getValue().primitiveValue();
        } else if (p.getName().equals("display")) {
          display = p.getValue().primitiveValue();
        } else if (p.getName().equals("system")) {
          system = ((PrimitiveType<?>) p.getValue()).asStringValue();
        } else if (p.getName().equals("version")) {
          version = ((PrimitiveType<?>) p.getValue()).asStringValue();
        } else if (p.getName().equals("code")) {
          code = ((PrimitiveType<?>) p.getValue()).asStringValue();
        } else if (p.getName().equals("diagnostics")) {
          diagnostics = ((PrimitiveType<?>) p.getValue()).asStringValue();
        } else if (p.getName().equals("inactive")) {
          inactive = "true".equals(((PrimitiveType<?>) p.getValue()).asStringValue());
        } else if (p.getName().equals("status")) {
          status = ((PrimitiveType<?>) p.getValue()).asStringValue();
        } else if (p.getName().equals("x-caused-by-unknown-system")) {
          String unkSystem = ((PrimitiveType<?>) p.getValue()).asStringValue();
          if (unkSystem != null && unkSystem.contains("|")) {
            err = TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED_VERSION;
            system = unkSystem.substring(0, unkSystem.indexOf("|"));
            version = unkSystem.substring(unkSystem.indexOf("|") + 1);
          } else {
            err = TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED;
            unknownSystems.add(unkSystem);
          }
        } else if (p.getName().equals("x-unknown-system")) {
          unknownSystems.add(((PrimitiveType<?>) p.getValue()).asStringValue());
        } else if (p.getName().equals("warning-withdrawn")) {
          String msg = ((PrimitiveType<?>) p.getValue()).asStringValue();
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(modelContext, org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION, org.hl7.fhir.model.core.OperationOutcome.IssueType.BUSINESSRULE);
          iss.getDetails().setText(i18n.formatMessage(vs == null ? I18nConstants.MSG_WITHDRAWN : I18nConstants.MSG_WITHDRAWN_SRC, msg, vs, impliedType(msg)));
          issues.add(iss);
        } else if (p.getName().equals("warning-deprecated")) {
          String msg = ((PrimitiveType<?>) p.getValue()).asStringValue();
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(modelContext, org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION, org.hl7.fhir.model.core.OperationOutcome.IssueType.BUSINESSRULE);
          iss.getDetails().setText(i18n.formatMessage(vs == null ? I18nConstants.MSG_DEPRECATED : I18nConstants.MSG_DEPRECATED_SRC, msg, vs, impliedType(msg)));
          issues.add(iss);
        } else if (p.getName().equals("warning-retired")) {
          String msg = ((PrimitiveType<?>) p.getValue()).asStringValue();
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(modelContext, org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION, org.hl7.fhir.model.core.OperationOutcome.IssueType.BUSINESSRULE);
          iss.getDetails().setText(i18n.formatMessage(vs == null ? I18nConstants.MSG_RETIRED : I18nConstants.MSG_RETIRED_SRC, msg, vs, impliedType(msg)));
          issues.add(iss);
        } else if (p.getName().equals("warning-experimental")) {
          String msg = ((PrimitiveType<?>) p.getValue()).asStringValue();
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(modelContext, org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION, org.hl7.fhir.model.core.OperationOutcome.IssueType.BUSINESSRULE);
          iss.getDetails().setText(i18n.formatMessage(vs == null ? I18nConstants.MSG_EXPERIMENTAL : I18nConstants.MSG_EXPERIMENTAL_SRC, msg, vs, impliedType(msg)));
          issues.add(iss);
        } else if (p.getName().equals("warning-draft")) {
          String msg = ((PrimitiveType<?>) p.getValue()).asStringValue();
          OperationOutcomeIssueComponent iss = new OperationOutcomeIssueComponent(modelContext, org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.INFORMATION, org.hl7.fhir.model.core.OperationOutcome.IssueType.BUSINESSRULE);
          iss.getDetails().setText(i18n.formatMessage(vs == null ? I18nConstants.MSG_DRAFT : I18nConstants.MSG_DRAFT_SRC, msg, vs, impliedType(msg)));
          issues.add(iss);
        } else if (p.getName().equals("cause")) {
          try {
            IssueType it = IssueType.fromCode(((StringType) p.getValue()).getValue());
            if (it == IssueType.UNKNOWN) {
              err = TerminologyServiceErrorClass.UNKNOWN;
            } else if (it == IssueType.NOTFOUND) {
              err = TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED;
            } else if (it == IssueType.NOTSUPPORTED) {
              err = TerminologyServiceErrorClass.RESOURCE_UNSUPPORTED;
            } else {
              err = null;
            }
          } catch (FHIRException e) {
          }
        }
      } else if (p.hasResource()) {
        if (p.getName().equals("issues")) {
          OperationOutcome oo = (OperationOutcome) p.getResource();
          for (OperationOutcomeIssueComponent iss : oo.getIssueList()) {
            iss.addExtension(ExtensionDefinitions.EXT_ISSUE_SERVER, new UrlType(server));
            issues.add(iss);
          }
        } else {
          // nothing?
        }
      }
    }
    if (!ok && message == null) {
      // the server didn't return a message, but it did fail. Servers are allowed to convey the reason for
      // failure in the issues alone, so build a message from them: error issues if there are any, otherwise
      // whatever issues there are (better than reporting an anonymous failure)
      List<String> msgs = new ArrayList<>();
      for (OperationOutcomeIssueComponent iss : issues) {
        if ((iss.getSeverity() == org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.FATAL ||
          iss.getSeverity() == org.hl7.fhir.model.core.OperationOutcome.IssueSeverity.ERROR)
          && iss.getDetails().hasText() && !msgs.contains(iss.getDetails().getText())) {
          msgs.add(iss.getDetails().getText());
        }
      }
      if (msgs.isEmpty()) {
        for (OperationOutcomeIssueComponent iss : issues) {
          if (iss.getDetails().hasText() && !msgs.contains(iss.getDetails().getText())) {
            msgs.add(iss.getDetails().getText());
          }
        }
      }
      if (!msgs.isEmpty()) {
        Collections.sort(msgs);
        message = String.join("; ", msgs);
      }
    }
    ValidationResult res = null;
    if (!ok) {
      if (message == null) {
        message = "The server did not return an error message";
      }
      res = new ValidationResult(IssueSeverity.ERROR, message, err, null).setTxLink(txLink);
      if (code != null) {
        res.setDefinition(new ConceptDefinitionComponent().setDisplay(display).setCode(code));
        res.setDisplay(display);
      }
      if (system != null) {
        res.setSystem(system);
      }
      if (version != null) {
        res.setVersion(version);
      }
    } else if (message != null) {
      res = new ValidationResult(IssueSeverity.WARNING, message, system, version, new ConceptDefinitionComponent().setDisplay(display).setCode(code), display, null).setTxLink(txLink);
    } else if (display != null) {
      res = new ValidationResult(system, version, new ConceptDefinitionComponent().setDisplay(display).setCode(code), display).setTxLink(txLink);
    } else {
      res = new ValidationResult(system, version, new ConceptDefinitionComponent().setCode(code), null).setTxLink(txLink);
    }
    res.setIssues(issues);
    res.setStatus(inactive, status);
    res.setUnknownSystems(unknownSystems);
    res.setServer(server);
    res.setParameters(pOut);
    res.setDiagnostics(diagnostics);
    return res;
  }

  private Object impliedType(String msg) {
    if (msg.contains("/CodeSystem")) {
      return "CodeSystem";
    }
    if (msg.contains("/ValueSet")) {
      return "ValueSet";
    }
    return "item";
  }
}
