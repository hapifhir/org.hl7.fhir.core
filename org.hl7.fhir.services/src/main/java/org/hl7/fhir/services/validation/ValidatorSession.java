package org.hl7.fhir.services.validation;

import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.FragmentIndex;
import org.hl7.fhir.utilities.UUIDUtilities;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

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
 *   <li>Every resource that has been validated or fetched stays in memory until the session is closed</li>
 *   <li>The session tracks status warnings so that applications do not get informed that some particular
 *       resource is draft more than once in a session</li>
 * </ul>
 * An application that wants none of this - every call starting from nothing, as the validator once
 * did - passes a new session to each call. One that validates a set of resources that refer to each
 * other (an IG build) shares one, and closes it when the set is done.
 * <p>
 * <b>When not to share a session.</b> The validator trusts what is in the session. Do not reuse
 * a session where the IWorkerContext content changes, or the settings change, or the content
 * being validated changes: a reference that was resolved earlier in the session resolves to the
 * same content. (What the validator found when it validated a resource is not kept from one call to
 * the next: every call validates what it is given, in full.)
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
   * Releases what the session has cached: the resources it has seen and fetched. Call it when the
   * calls that share the session are done.
   * <p>
   * The record of which status warnings have been reported is kept, so a session that is used
   * again after close() still reports each of those once
   */
  public void close() {
    objects.clear();
    fetchCache.clear();
    canonicalLookups.clear();
    fragmentIndexes.clear();
    attachmentContents.clear();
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
   * What the fetcher returned for each profile url the validator has asked it for in this session
   * (the profiles that resources claim in meta.profile), including the ones it could not get, so
   * that the fetcher is asked for a given url once
   */
  public Map<String, CanonicalResourceLookupResult> getCanonicalLookups() {
    return canonicalLookups;
  }

  private final Map<String, AttachmentContent> attachmentContents = new ConcurrentHashMap<>();

  /**
   * What the validator found when it fetched the content of an attachment (Attachment.url), by url, including the
   * ones it could not get, so that a url is fetched once in the session. Only urls that are fetched from outside
   * (http:, https:, file:) are here: the others (cid:, urn:uuid:, relative references) mean different things in
   * different places, and are not fetched anyway.
   * <p>
   * This is a concurrent map, and what's in it can't be changed. Fill it with putIfAbsent, after fetching: two
   * threads that want the same url at the same time may both fetch it
   */
  public Map<String, AttachmentContent> getAttachmentContents() {
    return attachmentContents;
  }

  private final Map<Element, FragmentIndex> fragmentIndexes = Collections.synchronizedMap(new IdentityHashMap<>());

  /**
   * What a fragment reference (#id) can resolve to inside the element (a resource, or a Bundle). The index is
   * built the first time it's asked for and kept for the session, whichever call or profile asks for it: it only
   * depends on the content of the element, and that doesn't change during a session (see the class documentation).
   * The elements are matched by identity.
   * <p>
   * This can be called from more than one thread at once. Two threads that ask for the same element at the same
   * time may both build the index; they both get the same one back
   */
  public FragmentIndex getFragmentIndex(Element element) {
    FragmentIndex index = fragmentIndexes.get(element);
    if (index == null) {
      index = new FragmentIndex(element);
      FragmentIndex existing = fragmentIndexes.putIfAbsent(element, index);
      if (existing != null) {
        index = existing;
      }
    }
    return index;
  }

}
