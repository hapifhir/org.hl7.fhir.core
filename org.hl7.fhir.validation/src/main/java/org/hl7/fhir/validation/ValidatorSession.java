package org.hl7.fhir.validation;

import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.FragmentIndex;
import org.hl7.fhir.services.validation.AttachmentContent;
import org.hl7.fhir.services.validation.CanonicalResourceLookupResult;
import org.hl7.fhir.utilities.UUIDUtilities;
import org.hl7.fhir.validation.instance.utils.BundleIndex;
import org.hl7.fhir.validation.instance.utils.CertificateScanner.CertificateResult;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the validator remembers between the calls that belong together, so that it doesn't do the
 * same work, or report the same thing, once per call: which definitions it has already warned
 * about, the resources it has seen and fetched, and what it found when it validated them.
 * <p>
 * The session also holds the {@link ValidatorSettings settings} that those calls are validated with.
 * <p>
 * The application owns the session:
 * <ul>
 *   <li>it creates one, with the settings, for a set of calls that belong together (e.g. all the
 *       resources of an IG build, or the files of one command line run)</li>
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
 * a session where the IWorkerContext content changes, there are duplicate resources (by type/id),
 * or the content being validated changes: a reference that was resolved earlier in the session resolves to the
 * same content. (What the validator found when it validated a resource is not kept from one call to
 * the next: every call validates what it is given, in full.)
 * <p>
 * <b>Changing the settings.</b> Nothing the session remembers depends on the settings, and each call
 * reads them as it runs, so the settings of a session can be changed between calls. They must not be
 * changed while a call in the session is running (the call would be validated with a mix of the old and
 * the new), and so they must not be changed at all once more than one thread is using the session,
 * since nothing says when another thread's call is running. The settings are not synchronised.
 * <p>
 * <b>Threads.</b> The session is thread safe: any number of threads can validate with the same session at
 * the same time, and that is how they share what the session remembers. Three things to know:
 * <ul>
 *   <li>Work that the session saves isn't always saved when two threads need the same thing at the same
 *       moment: both may fetch the same reference, or build the same index. They end up with the same
 *       answer, and it's kept once. The exception is a status warning, which is given exactly once in the
 *       session however many threads get to it.</li>
 *   <li>What comes out of the session is shared. In particular a resource from the fetch cache is the same
 *       element tree for every thread that resolves a reference to it; the validator only reads it (apart
 *       from the validation information it records on it, which is thread safe - see Base.getValidationInfo).</li>
 *   <li>The settings are not synchronised: see "Changing the settings" above.</li>
 * </ul>
 * The fetcher, policy advisor and other services that the application gives the validator are called from
 * every thread that is validating, whichever session it uses; making those safe is the application's job.
 * <p>
 * The first part of this class is for applications. The second part, under "Validator internals",
 * is what the validator keeps in the session; applications should leave it alone.
 */

public class ValidatorSession {

  // ------------------------------------------------------------------------------------------
  // For applications
  // ------------------------------------------------------------------------------------------

  protected String sessionId;
  private final ValidatorSettings settings;
  private final Set<String> statusWarnings = ConcurrentHashMap.newKeySet();

  /**
   * A session with the default settings
   */
  public ValidatorSession() {
    this(new ValidatorSettings());
  }

  /**
   * @param settings the settings that every call in this session is validated with. Required. They are not
   *   copied, and the same settings can be given to more than one session
   */
  public ValidatorSession(ValidatorSettings settings) {
    super();
    if (settings == null) {
      throw new Error("A ValidatorSession must have settings");
    }
    this.settings = settings;
    sessionId = UUIDUtilities.makeUuidLC();
  }

  /**
   * The settings that the calls in this session are validated with. The validator reads every setting from here
   * (through the frame). They can be changed between calls, but never while a call in this session is running,
   * and not at all once more than one thread is using the session (see the class documentation). Never null
   */
  public ValidatorSettings getSettings() {
    return settings;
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
    bundleIndexes.clear();
    bundlesResolved.clear();
    bundleResolutions.clear();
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
   * again (e.g. the IG publisher's -rapido mode) adds what that validation reported, so it isn't reported a second time.
   * <p>
   * It's a concurrent set. To report something once, report it if add() returns true - not by asking contains()
   * first, which lets two threads both report it
   */
  public Set<String> getStatusWarnings() {
    return statusWarnings;
  }

  // ------------------------------------------------------------------------------------------
  // Validator internals: what the validator keeps in the session. Not for applications
  // ------------------------------------------------------------------------------------------

  /** prefix of the keys in {@link #getObjects()} under which the ViewDefinition validator keeps its context for each FHIR version */
  public static final String VIEW_DEFINITION_CONTEXT = "VIEW_DEFINITION_CONTEXT";

  // synchronized maps, not concurrent ones: the fetch cache holds null for a reference that couldn't be resolved,
  // and a key can be null too (a profile with no url)
  private final Map<String, Object> objects = Collections.synchronizedMap(new HashMap<>());
  private final Map<String, Element> fetchCache = Collections.synchronizedMap(new HashMap<>());
  private final Map<String, CanonicalResourceLookupResult> canonicalLookups = Collections.synchronizedMap(new HashMap<>());

  /**
   * Whatever else a part of the validator wants to keep for the session, by a key it chooses
   * (see {@link #VIEW_DEFINITION_CONTEXT}). A synchronized map: add with putIfAbsent, and use what it
   * returns if that isn't null, so that every thread ends up with the same object. Whatever is kept here
   * is used by every thread that shares the session, so it has to be safe for that
   */
  public Map<String, Object> getObjects() {
    return objects;
  }

  /**
   * The resources the validator has seen in this session, by reference (Type/id, or the url they were
   * fetched from): the resources that were validated, and the ones it fetched to resolve references.
   * A reference to one of these is resolved from here, without asking the fetcher again. A reference that the
   * fetcher couldn't resolve can be here with null, so that it isn't asked again.
   * <p>
   * A synchronized map. Two threads that need the same reference at the same time may both ask the fetcher, and
   * the one that finishes last is the one that's kept. The element trees in here are shared by every thread
   * that resolves a reference to them, so they are only to be read
   */
  public Map<String, Element> getFetchCache() {
    return fetchCache;
  }

  /**
   * What the fetcher returned for each profile url the validator has asked it for in this session
   * (the profiles that resources claim in meta.profile), including the ones it could not get, so
   * that the fetcher is asked for a given url once (or once per thread, if several threads ask for it at the
   * same time - they all end up with the same profile, the one in the context). A synchronized map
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

  private final Map<Object, Object> sourceVersionElements = Collections.synchronizedMap(new IdentityHashMap<>());

  /**
   * The fixed values and patterns of profiles that were written in another version of FHIR, as they were in that version 
   * (see org.hl7.fhir.utilities.SourceVersionValue), parsed with the context of this session: by the SourceVersionValue 
   * (matched by identity), the element, or Boolean.FALSE for one that couldn't be parsed. They are parsed once in a session.
   * What is kept with the profile is shared by every session that has the profile, so nothing that belongs to a context is 
   * kept there. This is not content, and forgetContent() leaves it
   */
  public Map<Object, Object> getSourceVersionElements() {
    return sourceVersionElements;
  }

  private final Map<Element, CompletableFuture<BundleIndex>> bundleIndexes = Collections.synchronizedMap(new IdentityHashMap<>());

  /**
   * The index of the entries of each Bundle the validator has seen in this session, by Bundle (matched by identity).
   * Like the fragment index, it only depends on the content of the bundle, which doesn't change during a session.
   * Use {@link BundleIndex#forBundle(ValidatorSession, Element)}, not this: what's here is the future that the
   * index is built behind, and it's added while holding the lock on this map (it's a synchronized map)
   */
  public Map<Element, CompletableFuture<BundleIndex>> getBundleIndexes() {
    return bundleIndexes;
  }

  private final Set<Element> bundlesResolved = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
  private final Map<Element, Element> bundleResolutions = Collections.synchronizedMap(new IdentityHashMap<>());

  /**
   * The Bundles whose references have been resolved within the bundle in this session (see
   * {@link #getBundleResolutions()}). A Bundle is only added here once all of its resolutions are in
   * getBundleResolutions(), so a thread that finds it here can rely on them
   */
  public Set<Element> getBundlesResolved() {
    return bundlesResolved;
  }

  /**
   * For each Reference in a Bundle that resolves to the resource of another entry of the bundle (or of a bundle that
   * contains it): that resource, by the Reference element (matched by identity). The validator works these out for
   * a whole Bundle when it first sees it, and resolve() in FHIRPath reads them
   */
  public Map<Element, Element> getBundleResolutions() {
    return bundleResolutions;
  }

  /**
   * the semantic tags of SNOMED CT that a terminology server has given (SnomedCTChecker), by edition ("" for all
   * editions). They are fetched once in a session, and kept when the session is closed: they are not about the
   * resources that were validated. An empty set: the server has none to give
   */
  private final Map<String, Set<String>> sctSemanticTags = new ConcurrentHashMap<>();

  /**
   * The semantic tags of SNOMED CT for an edition ("" for all editions), fetched with the supplier the first
   * time they are asked for in this session. Never null
   */
  public Set<String> getSctSemanticTags(String edition, java.util.function.Supplier<Set<String>> fetch) {
    return sctSemanticTags.computeIfAbsent(edition == null ? "" : edition, k -> {
      Set<String> tags = fetch.get();
      return tags == null ? Collections.emptySet() : tags;
    });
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

  private final Map<String, Optional<CertificateResult>> certificatesByKid = new ConcurrentHashMap<>();

  /**
   * The certificate found for each key id (kid) that a signature has named in this session - or that none was
   * found - so that the certificates and certificate folders in the settings are searched once for each key id,
   * not once for each signature. This is why the certificates in the settings aren't to change once the session
   * is in use. A concurrent map: fill it with putIfAbsent, after searching
   */
  public Map<String, Optional<CertificateResult>> getCertificatesByKid() {
    return certificatesByKid;
  }

  /**
   * Forget what the session has kept about the content it has validated: the resources seen and fetched, the
   * content of attachments, and the indexes of Bundles and of fragment references. What it knows about profiles,
   * and the status warnings, stay.
   * <p>
   * The indexes are kept by element, so a session that is never told to forget holds on to every Bundle, and
   * every resource in which a fragment reference was looked up, for as long as it lasts - and an index is wrong
   * if the element is changed and then validated again. An application that keeps a session and validates content
   * that comes and goes (or that changes) calls this between calls. Not while a call is running in the session
   */
  public void forgetContent() {
    fetchCache.clear();
    attachmentContents.clear();
    bundleIndexes.clear();
    bundlesResolved.clear();
    bundleResolutions.clear();
    fragmentIndexes.clear();
  }

}
