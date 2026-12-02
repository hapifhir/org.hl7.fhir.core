package org.hl7.fhir.services.validation;

import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.utilities.UUIDUtilities;

import java.util.HashMap;
import java.util.Map;

/**
 * Used by the validation infrastructure to cache internal infrastructure that
 * will be cast away when the session is closed by the application
 */

public class ValidatorSession {

  public static final String VIEW_DEFINITION_CONTEXT = "VIEW_DEFINITION_CONTEXT";
  public static final String MESSAGE_POSITION_INDEXES = "MESSAGE_POSITION_INDEXES";
  
  private Map<String, Object> objects = new HashMap<>();
  protected String sessionId;
  private Map<String, IWorkerContext> otherVersions;
  
  public ValidatorSession() {
    super();
    sessionId = UUIDUtilities.makeUuidLC();
  }

  public String getSessionId() {
    return sessionId;
  }

  public Map<String, Object> getObjects() {
    return objects;
  }

  public void close() {
    objects.clear();
  }

  public Map<String, IWorkerContext> getOtherVersions() {
    if (otherVersions == null) {
      otherVersions = new HashMap<String, IWorkerContext>();
    }
    return otherVersions;
  }
  
  
}
