package org.hl7.fhir.r5.terminologies.expansion;

import org.hl7.fhir.r5.model.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.r5.model.ValueSet;
import org.hl7.fhir.r5.terminologies.ValueSetUtilities;
import org.hl7.fhir.r5.terminologies.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.r5.terminologies.utilities.ValueSetProcessBase;

import java.util.ArrayList;
import java.util.List;


/**
 * Some value sets are just too big to expand. Instead of an expanded value set, 
 * you get back an interface that can test membership - usually on a server somewhere
 * <p>
 * <b>Results are shared, so don't change them.</b> The worker context caches expansions: every
 * request with the same parameters gets this same object (and its ValueSet) back, in any thread,
 * for the life of the context. Treat it as read-only - and that includes the generated getters that
 * create a missing element or list when it's read (e.g. getContains() on a concept with no
 * children): use has*() first. Two threads that do that at once each create one, and anything
 * added to the one that loses is lost. Don't put its parts into another resource either; to change
 * an expansion, or use its parts elsewhere, copy() it first.
 * 
 * @author Grahame
 */

public class ValueSetExpansionOutcome {
  private String msgId;
  private ValueSetProcessBase.OpIssueCode code;
  private ValueSet valueset;
  private String error;
  private TerminologyServiceErrorClass errorClass;
  private String txLink;
  private List<String> allErrors = new ArrayList<>();
  private boolean fromServer;
  private List<OperationOutcomeIssueComponent> issues;
  
  public ValueSetExpansionOutcome(ValueSet valueset) {
    super();
    this.valueset = valueset;
    this.error = null;
  }
  public ValueSetExpansionOutcome(ValueSet valueset, String error, TerminologyServiceErrorClass errorClass, boolean fromServer) {
    super();
    this.valueset = valueset;
    this.error = error;
    this.errorClass = errorClass;
    this.fromServer = fromServer;
    allErrors.add(error);
  }

  public ValueSetExpansionOutcome(String error, TerminologyServiceErrorClass errorClass, boolean fromServer) {
    this.valueset = null;
    this.error = error;
    this.errorClass = errorClass;
    this.fromServer = fromServer;
    allErrors.add(error);
  }
  public ValueSetExpansionOutcome(String error, TerminologyServiceErrorClass errorClass, List<String> errList, boolean fromServer) {
    this.valueset = null;
    this.error = error;
    this.errorClass = errorClass;
    this.fromServer = fromServer;
    if (errList != null) {
      this.allErrors.addAll(errList);
    }
    if (!allErrors.contains(error)) {
      allErrors.add(error);
    }
    if (errList != null && !errList.contains(error)) {
      errList.add(error);
    }
  }

  public ValueSetExpansionOutcome(String error, TerminologyServiceErrorClass errorClass, List<String> errList, boolean fromServer, String msgId, ValueSetProcessBase.OpIssueCode code) {
    this.valueset = null;
    this.error = error;
    this.errorClass = errorClass;
    this.fromServer = fromServer;
    if (errList != null) {
      this.allErrors.addAll(errList);
    }
    if (!allErrors.contains(error)) {
      allErrors.add(error);
    }
    if (errList != null && !errList.contains(error)) {
      errList.add(error);
    }
    this.msgId = msgId;
    this.code = code;
  }

  public ValueSetExpansionOutcome(String error, TerminologyServiceErrorClass errorClass, List<String> errList, List<OperationOutcomeIssueComponent> issueList) {
    this.valueset = null;
    this.error = error;
    this.errorClass = errorClass;
    if (errList != null) {
      this.allErrors.addAll(errList);
    }
    if (!allErrors.contains(error)) {
      allErrors.add(error);
    }
    if (errList != null && !errList.contains(error)) {
      errList.add(error);
    }
    this.issues = issueList;
  }
  
  public ValueSet getValueset() {
    return valueset;
  }
  public String getError() {
    return error;
  }
  public TerminologyServiceErrorClass getErrorClass() {
    return errorClass;
  }
  public String getTxLink() {
    return txLink;
  }
  public ValueSetExpansionOutcome setTxLink(String txLink) {
    this.txLink = txLink;
    return this;
  }
  public List<String> getAllErrors() {
    return allErrors;
  }
  
  public boolean isFromServer() {
    return fromServer;
  }
  public boolean isOk() {
    return (allErrors.isEmpty() || (allErrors.size() == 1 && allErrors.get(0) == null)) && error == null;
  }
  public int count() {
    if (valueset == null) {
      return 0; 
    }
    return ValueSetUtilities.countExpansion(valueset);
  }
  public List<OperationOutcomeIssueComponent> getIssues() {
    return issues;
  }

  public String getMsgId() {
    return msgId;
  }

  public ValueSetProcessBase.OpIssueCode getCode() {
    return code;
  }
}