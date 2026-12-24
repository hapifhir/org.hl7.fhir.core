package org.hl7.fhir.services.terminology;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.OperationOutcome.OperationOutcomeIssueComponent;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.utilities.ValueSetUtilities;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;


/**
 * Some value sets are just too big to expand. Instead of an expanded value set, 
 * you get back an interface that can test membership - usually on a server somewhere
 * <p>
 * <b>Results are shared, so they can't be changed.</b> The worker context caches expansions: every
 * request with the same parameters gets this same object (and its ValueSet) back, in any thread,
 * for the life of the context. So it is frozen when it is cached (see {@link #freeze}), and changing
 * it, or the ValueSet, throws an IllegalStateException. Reading it is safe in any thread. User data
 * can still be set on the ValueSet. To change an expansion, or use its parts in another resource,
 * copy() it first.
 * 
 * @author Grahame
 */

public class ValueSetExpansionOutcome {
  private String msgId;
  private OpIssueCode code;
  private ValueSet valueset;
  private String error;
  private TerminologyServiceErrorClass errorClass;
  private String txLink;
  private List<String> allErrors = new ArrayList<>();
  private boolean fromServer;
  private List<OperationOutcomeIssueComponent> issues;
  private boolean frozen;
  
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

  public ValueSetExpansionOutcome(String error, TerminologyServiceErrorClass errorClass, List<String> errList, boolean fromServer, String msgId, OpIssueCode code) {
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
    if (frozen) {
      throw new IllegalStateException("This ValueSetExpansionOutcome is frozen and cannot be changed");
    }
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

  public OpIssueCode getCode() {
    return code;
  }

  public boolean isFrozen() {
    return frozen;
  }

  /**
   * Freeze this outcome, its ValueSet and its issues (see {@link Base#freeze()}), so that it can be shared between
   * threads: none of them can be changed after this, and the lists are unmodifiable
   *
   * @param modelContext given to the ValueSet, and to any issue, that has no model context, since they can't be given
   *                     one once they are frozen, and can't be written without one
   */
  public void freeze(IModelContext modelContext) {
    if (frozen) {
      return;
    }
    freeze(valueset, modelContext);
    if (issues != null) {
      for (OperationOutcomeIssueComponent issue : issues) {
        freeze(issue, modelContext);
      }
      issues = Collections.unmodifiableList(new ArrayList<>(issues));
    }
    allErrors = Collections.unmodifiableList(new ArrayList<>(allErrors));
    frozen = true;
  }

  private static void freeze(Base b, IModelContext modelContext) {
    if (b != null) {
      if (b.getModelContext() == null) {
        b.setModelContext(modelContext);
      }
      b.freeze();
    }
  }
}