package org.hl7.fhir.services.validation;

import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.utilities.UUIDUtilities;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What the validator remembers between the calls that belong together, so that it doesn't do the
 * same work, or report the same thing, once per call: which definitions it has already warned
 * about, the resources it has seen and fetched, and what it found when it validated them.
 * <p>
 * The application owns the session:
 * <ul>
 *   <li>it creates one for a set of calls that belong together (e.g. all the resources of an IG
 *       build, or the files of one command line run)</li>
 *   <li>it passes it to each of those calls, in the ValidationFrame</li>
 *   <li>it calls {@link #close()} when they are done</li>
 * </ul>
 * An application with nothing to share between calls passes a new session to each call.
 * <p>
 * <b>What sharing a session means.</b> How long a session lives is how long the validator remembers,
 * and that is the application's decision:
 * <ul>
 *   <li>A reference that has been resolved through the fetcher is not fetched again, and that includes
 *       one that could not be resolved: a lookup that found nothing keeps finding nothing for the life
 *       of the session, without the fetcher being asked again. (Before the session existed, the
 *       validator forgot these at the start of every call.)</li>
 *   <li>What was found when a resource was validated against a profile is kept, and used if the same
 *       resource is validated against that profile again</li>
 *   <li>Every resource that has been validated or fetched stays in memory until the session is closed</li>
 * </ul>
 * An application that wants none of this - every call starting from nothing, as the validator once
 * did - passes a new session to each call. One that validates a set of resources that refer to each
 * other (an IG build) shares one, and closes it when the set is done.
 * <p>
 * <b>When not to share a session.</b> The validator trusts what is in the session. Do not reuse
 * a session where the IWorkerContext content changes, or the settings change, or the content
 * being validated changes: a resource that was validated against a profile earlier in the session
 * is not validated against it again.
 * <p>
 * <b>Threads.</b> The session is not thread safe - one session per thread. (This may be reviewed in the future)
 * <p>
 * The first part of this class is for applications. The second part, under "Validator internals",
 * is what the validator keeps in the session; applications should leave it alone.
 */

public class ValidatorSession {

  // ------------------------------------------------------------------------------------------
  // For applications
  // ------------------------------------------------------------------------------------------

  protected String sessionId;
  private final Set<String> statusWarnings = new HashSet<>();

  public ValidatorSession() {
    super();
    sessionId = UUIDUtilities.makeUuidLC();
  }

  /**
   * Releases what the session has cached: the resources it has seen and fetched, and what was
   * found when they were validated. Call it when the calls that share the session are done.
   * <p>
   * The record of which status warnings have been reported is kept, so a session that is used
   * again after close() still reports each of those once
   */
  public void close() {
    objects.clear();
    fetchCache.clear();
    resourceTrackers.clear();
    canonicalLookups.clear();
  }

  /**
   * Identifies this session. Unique, and the same for the life of the session
   */
  public String getSessionId() {
    return sessionId;
  }

  /**
   * The definitions (url:STATUS - DEPRECATED, WITHDRAWN, RETIRED, Experimental, Draft) whose status has already
   * been reported in this session, so that each is reported only once.
   * <p>
   * This is the live set, not a copy: a caller that reuses the outcome of an earlier validation instead of validating
   * again (e.g. the IG publisher's -rapido mode) adds what that validation reported, so it isn't reported a second time
   */
  public Set<String> getStatusWarnings() {
    return statusWarnings;
  }

  // ------------------------------------------------------------------------------------------
  // Validator internals: what the validator keeps in the session. Not for applications
  // ------------------------------------------------------------------------------------------

  /** prefix of the keys in {@link #getObjects()} under which the ViewDefinition validator keeps its context for each FHIR version */
  public static final String VIEW_DEFINITION_CONTEXT = "VIEW_DEFINITION_CONTEXT";

  private final Map<String, Object> objects = new HashMap<>();
  private final Map<String, Element> fetchCache = new HashMap<>();
  private final Map<Element, ResourceValidationTracker> resourceTrackers = new HashMap<>();
  private final Map<String, CanonicalResourceLookupResult> canonicalLookups = new HashMap<>();

  /**
   * Whatever else a part of the validator wants to keep for the session, by a key it chooses
   * (see {@link #VIEW_DEFINITION_CONTEXT})
   */
  public Map<String, Object> getObjects() {
    return objects;
  }

  /**
   * The resources the validator has seen in this session, by reference (Type/id, or the url they were
   * fetched from): the resources that were validated, and the ones it fetched to resolve references.
   * A reference to one of these is resolved from here, without asking the fetcher again
   */
  public Map<String, Element> getFetchCache() {
    return fetchCache;
  }

  /**
   * What the validator found for each resource it has validated in this session, by profile, so that
   * a resource is validated against a given profile once. The resources are matched by identity
   */
  public Map<Element, ResourceValidationTracker> getResourceTrackers() {
    return resourceTrackers;
  }

  /**
   * What the fetcher returned for each profile url the validator has asked it for in this session
   * (the profiles that resources claim in meta.profile), including the ones it could not get, so
   * that the fetcher is asked for a given url once
   */
  public Map<String, CanonicalResourceLookupResult> getCanonicalLookups() {
    return canonicalLookups;
  }

}
