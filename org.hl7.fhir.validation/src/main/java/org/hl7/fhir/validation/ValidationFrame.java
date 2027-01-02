package org.hl7.fhir.validation;

import lombok.Getter;
import lombok.Setter;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.ElementDefinition.ConstraintSeverity;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.ValidatedFragment;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.FHIRPathEngineSettings;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.FHIRPathEvaluationFrame;
import org.hl7.fhir.services.validation.AttachmentContent;
import org.hl7.fhir.services.validation.IValidationFrame;
import org.hl7.fhir.services.validation.ResourceValidationTracker;
import org.hl7.fhir.utilities.regex.RegexChecker;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.validation.BaseValidator.TrackedLocationRelatedMessage;
import org.hl7.fhir.validation.ai.CodeAndTextValidationRequest;
import org.hl7.fhir.validation.instance.utils.Base64Util;
import org.hl7.fhir.validation.instance.utils.MessagePositionIndexes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Everything that belongs to one call to the validator. Every public validate() method on the
 * InstanceValidator takes a frame, and the validator itself keeps nothing about the call.
 * <p>
 * The application puts into the frame:
 * <ul>
 *   <li>the {@link ValidatorSession session} the call belongs to, which has the
 *       {@link ValidatorSettings settings} the call is validated with</li>
 *   <li>the list the validator adds its messages to</li>
 *   <li>optionally, an application context object that is passed back in callbacks</li>
 *   <li>optionally, what the validator can't know about the content: {@link #setExample(boolean)},
 *       {@link #setNoCheckAggregation(boolean)}</li>
 * </ul>
 * and reads from it when the call returns:
 * <ul>
 *   <li>the messages (the same list it passed in)</li>
 *   <li>{@link #getSignposts() what was validated against which profile}</li>
 *   <li>{@link #getValidatedContent() what was parsed}, if the validator was given a stream</li>
 *   <li>where the time went: {@link #reportTimes()}, {@link #getTimeTracker()}</li>
 * </ul>
 * <pre>
 *   ValidatorSettings settings = new ValidatorSettings();
 *   ValidatorSession session = new ValidatorSession(settings);   // once for a set of calls that belong together
 *   ...
 *   List&lt;ValidationMessage&gt; messages = new ArrayList&lt;&gt;();
 *   ValidationFrame frame = new ValidationFrame(session, messages);
 *   validator.validate(frame, stream, FhirFormat.JSON);
 * </pre>
 * <b>Lifetime.</b> A frame is for one call only: create a new one for every call to validate().
 * Reusing a frame is not supported. The validator keeps the record of the call on the frame
 * (the messages, what it parsed, and results it caches against the frame's executionId), so a
 * second call with the same frame would mix its results with those of the first.
 * <p>
 * <b>Threads.</b> A frame is used by one thread: the one that makes the call.
 * <p>
 * The first part of this class is for applications that call the validator. The second part,
 * under "Validator internals", is the validator's own working state for the call. It is public
 * because the validator is spread across several packages; applications should leave it alone.
 */
public class ValidationFrame implements IValidationFrame {

  // ------------------------------------------------------------------------------------------
  // For applications: what goes into a call
  // ------------------------------------------------------------------------------------------

  /**
   * What is shared between the calls that belong together: what has been reported once, and what
   * has been fetched and validated. The application makes the session, passes it to each of those
   * calls, and closes it when they are done. An application with nothing to share passes a new
   * session to each call. Never null
   */
  @Getter
  private final ValidatorSession session;

  /** the status warnings this call has given (see firstStatusWarning) */
  private final java.util.Set<String> statusWarnings = java.util.concurrent.ConcurrentHashMap.newKeySet();

  /**
   * Whether a status warning (a dependency on a deprecated definition, etc) is to be given now: the first time in
   * the session, or - if the settings say status warnings aren't once per session - the first time in this call.
   * Either way the session is told, so it knows every one that was found
   */
  public boolean firstStatusWarning(String key) {
    boolean firstInSession = session.getStatusWarnings().add(key);
    boolean firstInCall = statusWarnings.add(key);
    return getSettings().isStatusWarningsOncePerSession() ? firstInSession : firstInCall;
  }

  /**
   * The settings this call is validated with: the settings of the session. The validator reads every setting from
   * here. Don't change them while the call is running. (The terminology options and the FHIRPath settings are
   * copies, made from them when first needed: see getTxOptions and newFHIRPathFrame.) Never null
   */
  public ValidatorSettings getSettings() {
    return session.getSettings();
  }

  /**
   * Whatever the application wants passed back to it when the validator calls the host services,
   * fetcher or policy advisor during this call. The validator doesn't look at it. Can be null.
   * <p>
   * This is what every callback is passed as its appContext. The callbacks to the policy advisor and the fetcher
   * are also passed this frame (as an IValidationFrame), so an implementation that needs the settings or the
   * session of the call it's being asked about can get them from it
   */
  @Getter
  private final Object appContext;

  /**
   * The list the validator adds the messages of this call to. This is the list the application
   * passed to the constructor, so it reads the outcome from its own list.
   * <p>
   * Note: when the validator parses a stream, the messages of each fragment found in it are on
   * {@link #getValidatedContent()}, as well as in this list
   */
  @Getter
  private final List<ValidationMessage> errors;

  private final List<ValidationMessage> signposts = new ArrayList<>();

  /**
   * The record of what this call validated against which profile: a signpost for each element (by its path, in
   * {@link ValidationMessage#getLocation()}) and profile, in the order the validator got to them. Read it when the
   * call returns.
   * <p>
   * A signpost is a record of what was checked, not a finding, so every one is here whatever the level of messages
   * the settings ask for - which is how an application knows that content with no messages was actually validated,
   * and against what. (The signposts are also in the list of messages, as information messages, when those are
   * being reported.) Each signpost is here once
   */
  public List<ValidationMessage> getSignposts() {
    return signposts;
  }

  /**
   * For the validator: record a signpost, unless the same one has already been recorded in this call. Returns the
   * one that is in the record
   */
  public ValidationMessage addSignpost(ValidationMessage signpost) {
    // looked up by where it is and what it says, so that this doesn't read the whole record for every signpost
    List<ValidationMessage> candidates = signpostsByPlace.computeIfAbsent(signpost.getLocation()+"\n"+signpost.getMessage(), k -> new ArrayList<>(1));
    for (ValidationMessage vm : candidates) {
      if (vm.preciseMatch(signpost)) {
        return vm;
      }
    }
    candidates.add(signpost);
    signposts.add(signpost);
    return signpost;
  }

  private final Map<String, List<ValidationMessage>> signpostsByPlace = new HashMap<>();

  private final Map<Element, Set<ElementDefinition>> rootsValidated = new IdentityHashMap<>();

  /**
   * For the validator: note that this call is validating the element against the root of a profile (CDA templates,
   * which an element names in its templateId, and which can name each other).
   *
   * @return true if this is the first time in this call, false if the call has already validated the element
   *   against that definition (or is in the middle of it). Both are matched by identity
   */
  public boolean startValidatingRoot(Element element, ElementDefinition definition) {
    return rootsValidated.computeIfAbsent(element, k -> Collections.newSetFromMap(new IdentityHashMap<>())).add(definition);
  }

  /**
   * @param session the session this call belongs to, which has the settings to validate with. Required
   * @param errors the list the validator adds its messages to. Required: every use of the validator reports through it
   */
  public ValidationFrame(ValidatorSession session, List<ValidationMessage> errors) {
    this(session, null, errors);
  }

  /**
   * @param session the session this call belongs to, which has the settings to validate with. Required
   * @param appContext passed back to the application in callbacks made during this call. Can be null
   * @param errors the list the validator adds its messages to. Required: every use of the validator reports through it
   */
  public ValidationFrame(ValidatorSession session, Object appContext, List<ValidationMessage> errors) {
    if (session == null) {
      throw new Error("A ValidationFrame must have a session");
    }
    if (errors == null) {
      throw new Error("A ValidationFrame must have a list for the validator to add its messages to");
    }
    this.session = session;
    this.appContext = appContext;
    this.errors = errors;
  }

  /**
   * True if the resource being validated is an example (e.g. an example in an IG).
   * Some checks on HL7 published content don't apply to examples. Default is false
   */
  @Getter
  private boolean example;

  /**
   * Set before the call. See {@link #isExample()}
   * <p>
   * The terminology options and the FHIRPath settings carry it, so if they have been made already, they're made
   * again: new copies, not changes to the old ones, which may already have been handed out (and the terminology
   * options are part of the terminology cache key)
   *
   * @return this, so that it can be chained to the constructor
   */
  public ValidationFrame setExample(boolean example) {
    if (this.example != example) {
      this.example = example;
      txOptions = null;
      if (fhirPathSettings != null) {
        fhirPathSettings = withCallSettings(fhirPathEngine);
      }
    }
    return this;
  }

  /** see getTxOptions: made when first needed */
  private ValidationOptions txOptions;

  /**
   * The options for the terminology operations this call does: a copy of the settings, made the first time it's
   * needed, with what this call knows about the content that the settings don't (isExample). Use this, not the
   * settings, as the options for terminology operations. setExample replaces it with a new copy
   */
  public ValidationOptions getTxOptions() {
    if (txOptions == null) {
      txOptions = getSettings().copy();
      txOptions.setExample(example);
    }
    return txOptions;
  }

  /**
   * True if the validator shouldn't check the aggregation mode of the references in the
   * resource being validated against what the profile allows. Default is false
   */
  @Getter
  private boolean noCheckAggregation;

  /**
   * Set before the call. See {@link #isNoCheckAggregation()}
   *
   * @return this, so that it can be chained to the constructor
   */
  public ValidationFrame setNoCheckAggregation(boolean noCheckAggregation) {
    this.noCheckAggregation = noCheckAggregation;
    return this;
  }

  // ------------------------------------------------------------------------------------------
  // For applications: what comes out of a call
  // ------------------------------------------------------------------------------------------

  /**
   * What the validator parsed, when it was given a stream to validate: one entry per
   * fragment found in the stream, each with its own messages. Null if nothing was parsed
   * (e.g. the application passed a resource or an Element it had already parsed).
   * <p>
   * The validator sets this; applications only read it
   */
  @Getter @Setter
  private List<ValidatedFragment> validatedContent;

  /**
   * How long this call spent on what (in nanoseconds). Covers this call only: an application
   * that wants a total across calls adds them up itself.
   * <p>
   * The validator also uses it to enforce the timeout from the settings
   */
  @Getter
  private final ValidationTimeTracker timeTracker = new ValidationTimeTracker();

  /** where the time of this call went, as text for a log (ms) */
  public String reportTimes() {
    return String.format("Times (ms): overall = %d, tx = %d, sd = %d, load = %d, fpe = %d, spec = %d, ai = %d",
      timeTracker.getOverall() / 1000000, timeTracker.getTxTime() / 1000000, timeTracker.getSdTime() / 1000000,
      timeTracker.getLoadTime() / 1000000, timeTracker.getFpeTime() / 1000000, timeTracker.getSpecTime() / 1000000, timeTracker.getAiTime() / 1000000);
  }

  /** overall:terminology:the rest, for this call (ms) */
  public String reportTimesShort() {
    return String.format("%d:%d:%d",
      timeTracker.getOverall() / 1000000, timeTracker.getTxTime() / 1000000,
      (timeTracker.getOverall() - timeTracker.getTxTime()) / 1000000);
  }

  /** the time this call took, less the time spent on terminology (ms) */
  public long timeNoTX() {
    return (timeTracker.getOverall() - timeTracker.getTxTime()) / 1000000;
  }

  /**
   * how long it is since the frame was created (ms). Unlike the time tracker, this is wall clock
   * time, and includes whatever the application did between creating the frame and making the call
   */
  public long fullTimeMS() {
    return System.currentTimeMillis()-start;
  }

  /**
   * Identifies this frame, and so this call. The validator uses it to tell whether results it
   * has cached on an element came from this call or an earlier one. Applications don't need it,
   * but it's unique and stable for the call, so it can be used to correlate logs
   */
  @Getter
  private final String executionId = UUID.randomUUID().toString();

  // ------------------------------------------------------------------------------------------
  // Validator internals: the working state of the call. Not for applications
  // ------------------------------------------------------------------------------------------

  // when the frame was created
  private final long start = System.currentTimeMillis();
  // when time() was last called
  private long timeMarker = start;

  /**
   * for debug logging: how long it is since this was last called (or since the frame
   * was created, for the first call), as " [n]ms"
   */
  public String time() {
    long t = System.currentTimeMillis();
    String s = " "+(t - timeMarker)+"ms";
    timeMarker = t;
    return s;
  }

  /**
   * the profiles being validated, innermost last. See pushValidationContext
   */
  private final List<String> validationContexts = new ArrayList<>();

  /**
   * note that a profile is now being validated. Every message raised until the matching
   * popValidationContext carries its url. Always pair this with popValidationContext in a finally
   *
   * @param url the versioned url of the profile. Can be null
   */
  public void pushValidationContext(String url) {
    validationContexts.add(url);
  }

  public void popValidationContext() {
    validationContexts.remove(validationContexts.size() - 1);
  }

  /**
   * @return the versioned url of the innermost profile being validated, or null if none is
   */
  public String getValidationContext() {
    return validationContexts.isEmpty() ? null : validationContexts.get(validationContexts.size() - 1);
  }

  /** where each message of this call is, so that a message can replace a less severe one at the same position */
  @Getter
  private final MessagePositionIndexes messagePositionIndexes = new MessagePositionIndexes();

  /**
   * warnings raised against a location that the validator may withdraw later in this call,
   * when it finds a required binding for the same element
   */
  @Getter
  private final List<TrackedLocationRelatedMessage> trackedMessages = new ArrayList<>();

  // what the policy advisor said to check for the coded content that is being checked now. Null: everything
  private java.util.EnumSet<org.hl7.fhir.services.validation.IValidationPolicyAdvisor.CodedContentValidationAction> codedPolicy;

  public java.util.EnumSet<org.hl7.fhir.services.validation.IValidationPolicyAdvisor.CodedContentValidationAction> getCodedPolicy() {
    return codedPolicy;
  }

  // resources that were validated against their type because the profiles the caller asked for were not checked
  private final Set<Object> validatedAgainstTypeOnly = Collections.newSetFromMap(new IdentityHashMap<>());

  /** @return true the first time this is called for the resource */
  public boolean noteValidatedAgainstTypeOnly(Object resource) {
    return validatedAgainstTypeOnly.add(resource);
  }

  // the definition of the element whose coded content is being checked now
  private org.hl7.fhir.model.core.ElementDefinition codedDefinition;

  public org.hl7.fhir.model.core.ElementDefinition getCodedDefinition() {
    return codedDefinition;
  }

  public void setCodedDefinition(org.hl7.fhir.model.core.ElementDefinition codedDefinition) {
    this.codedDefinition = codedDefinition;
  }

  public void setCodedPolicy(java.util.EnumSet<org.hl7.fhir.services.validation.IValidationPolicyAdvisor.CodedContentValidationAction> codedPolicy) {
    this.codedPolicy = codedPolicy;
  }

  /**
   * what the check of a code with no binding said (as the base definition of Extension checks the value of an
   * extension). It is withdrawn when a binding checks the same element: the binding decides which version of
   * the code system the code and its display are checked against
   */
  @Getter
  private final List<TrackedLocationRelatedMessage> unboundCodeMessages = new ArrayList<>();

  /**
   * the elements whose code a binding has checked, so that a check with no binding doesn't check them again
   */
  @Getter
  private final Set<Object> elementsCheckedByBinding = Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * the tracked messages that have been withdrawn. They are taken out of the errors at the end of the call
   */
  @Getter
  private final List<ValidationMessage> messagesToRemove = new ArrayList<>();

  /**
   * the contentReference validations that are in progress, so that a reference chain that
   * comes back to where it started is recognised as a cycle
   */
  @Getter
  private final Set<ContentReferenceValidation> activeContentReferenceValidations = new HashSet<>();

  public record ContentReferenceValidation(Element element, StructureDefinition profile, ElementDefinition definition) { }

  /** an invariant by what it checks: its expression can differ between profiles that share its key */
  public record ExecutedInvariant(String expression, ConstraintSeverity severity) { }

  /**
   * the invariants already executed on each element in this call, and the messages they produced, so that an element
   * that is validated against several profiles has each invariant executed once. The elements are matched by identity
   */
  private final Map<Element, Map<ExecutedInvariant, List<ValidationMessage>>> executedInvariants = new IdentityHashMap<>();

  public Map<ExecutedInvariant, List<ValidationMessage>> getExecutedInvariants(Element element) {
    return executedInvariants.computeIfAbsent(element, e -> new HashMap<>());
  }

  /**
   * the code and text pairs found in this call that the AI service is asked to check once
   * the rest of the validation is done
   */
  @Getter
  private final List<CodeAndTextValidationRequest> textsToCheck = new ArrayList<>();

  /**
   * keys of the pairs already in textsToCheck, so that each pair is only queued once
   */
  @Getter
  private final Set<Integer> textsToCheckKeys = new HashSet<>();

  /**
   * how many of textsToCheck have been sent to the AI service already. A call that validates several fragments
   * checks the texts after each one: only the ones the fragment added are sent
   */
  @Getter @Setter
  private int textsChecked;

  /**
   * checks the regexes found in content in this call (see BaseValidator.checkRegex). It limits how much work the
   * validator does on them: once that's used up, the rest of the regexes in the call aren't checked
   */
  @Getter
  private final RegexChecker regexChecker = new RegexChecker();

  /**
   * what the validator found for each resource it has validated in this call, by profile, so that a resource is
   * validated against a given profile once in the call (a resource that many others refer to, say). The resources
   * are matched by identity.
   * <p>
   * This is for one call, and must not be kept in the session: what is recorded is the outcome of validating the
   * content against the profile, without the checks that are specific to the type of resource (which are done when
   * the resource is what the call is validating, not when it's the target of a reference). A record kept from an
   * earlier call would stand in for a full validation of the resource in a later one
   */
  @Getter
  private final Map<Element, ResourceValidationTracker> resourceTrackers = new HashMap<>();

  /**
   * The base64Binary elements whose content has been checked in this call, and what is wrong with it (null if it is
   * valid base64). The same element is validated once per profile, and the content can be very large, so it's checked
   * once, but what was found is reported every time
   */
  @Getter
  private final Map<Element, Base64Util.Base64Issue> base64Checks = new IdentityHashMap<>();

  /**
   * The elements in base64Checks that have white space in their content
   */
  @Getter
  private final Set<Element> base64WithWhitespace = Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * The contained resources whose id has been checked for duplicates in this call. This one is not about cost: the
   * check records the id, so doing it again for the next profile would find the resource to be a duplicate of itself
   */
  @Getter
  private final Set<Element> containedIdsChecked = Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * The references for which a problem resolving them in their Bundle has been reported in this call, so that it's
   * reported once however many times the reference is resolved
   */
  @Getter
  private final Set<Element> bundleErrorsNoted = Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * What checking a narrative produced, so that it can be replayed instead of repeated - see
   * InstanceValidator.checkXhtml()
   */
  public static class XhtmlValidationOutcome {
    private final String path;
    @Getter
    private final boolean ok;
    @Getter
    private final List<ValidationMessage> messages;
    @Getter
    private final Set<String> internalRefs;

    public XhtmlValidationOutcome(String path, boolean ok, List<ValidationMessage> messages, Set<String> internalRefs) {
      this.path = path;
      this.ok = ok;
      this.messages = List.copyOf(messages);
      this.internalRefs = Set.copyOf(internalRefs);
    }

    public boolean isFor(String path) {
      return this.path.equals(path);
    }
  }

  /**
   * The outcome of checking each narrative (xhtml element) that has been checked in this call - the last one, where
   * the same narrative has been checked at more than one path
   */
  @Getter
  private final Map<Element, XhtmlValidationOutcome> xhtmlOutcomes = new IdentityHashMap<>();

  /**
   * What the validator found about the content of each attachment it has checked in this call, where that came
   * from the element itself: Attachment.data, or a url that isn't fetched. (What comes from fetching a url is kept
   * in the session, by url)
   */
  @Getter
  private final Map<Element, AttachmentContent> attachmentContents = new IdentityHashMap<>();

  /**
   * For the hint about elements that aren't must-support (ValidatorSettings.isHintAboutNonMustSupport()), which can
   * only be given once the content has been validated against all of its profiles: the elements that one of the
   * profiles in this call says are must-support, the ones validated against a profile that doesn't use must-support
   * at all, and the ones that a profile gives a fixed value or a pattern. Only filled in when the hint is wanted
   */
  @Getter
  private final Set<Element> mustSupportElements = Collections.newSetFromMap(new IdentityHashMap<>());
  @Getter
  private final Set<Element> mustSupportNotUsedElements = Collections.newSetFromMap(new IdentityHashMap<>());
  @Getter
  private final Set<Element> fixedValueElements = Collections.newSetFromMap(new IdentityHashMap<>());

  private final Map<Element, Set<String>> internalReferences = new IdentityHashMap<>();

  /**
   * The internal references (#id) that this call has found in the resource (or contained resource) so far, which
   * is how the validator knows afterwards whether a contained resource is referred to by anything. The set is made
   * the first time it's asked for; add to it
   */
  public Set<String> getInternalReferences(Element resource) {
    return internalReferences.computeIfAbsent(resource, k -> new HashSet<>());
  }

  /**
   * The internal references found in the resource in this call, or null if the resource hasn't been validated in
   * this call (see {@link #getInternalReferences(Element)})
   */
  public Set<String> findInternalReferences(Element resource) {
    return internalReferences.get(resource);
  }

  /** the engine the FHIRPath settings were made from, and the settings for this call (see newFHIRPathFrame): made when first needed */
  private FHIRPathEngine fhirPathEngine;
  private FHIRPathEngineSettings fhirPathSettings;

  /**
   * A new FHIRPath frame for one use of the engine in this call: the engine's settings, with this call's FHIRPath
   * settings (double quotes, implicit string conversion, case-insensitive type names) and this call's settings as the
   * terminology options. The validator never uses an engine without a frame, so the engine's own settings are never
   * changed, and two calls on the same validator can have different settings.
   * <p>
   * A new frame each time, so each evaluation has its own type warnings and trace log - unless it's inside another
   * one (an invariant that uses conformsTo(), say), when it uses the outer one's frame (see
   * ValidationContext.getFHIRPathFrame), and so adds to its trace log.
   * <p>
   * A call is on one validator, so there is one engine: the validator's. The settings are made from it the first time
   * and kept, so another engine is an error rather than being given settings that weren't made from it. An engine a
   * validator makes for itself uses newFHIRPathFrameForOwnEngine
   */
  public FHIRPathEvaluationFrame newFHIRPathFrame(FHIRPathEngine engine) {
    if (fhirPathSettings == null) {
      fhirPathEngine = engine;
      fhirPathSettings = withCallSettings(engine);
    } else if (engine != fhirPathEngine) {
      throw new IllegalStateException("A validation call's FHIRPath frames must all be for the validator's engine");
    }
    return new FHIRPathEvaluationFrame(fhirPathSettings);
  }

  /**
   * A new FHIRPath frame for an engine a validator made for itself, rather than the validator's engine (the
   * ViewDefinitionValidator's, which has the SQL on FHIR host services): that engine's settings, with this call's
   * FHIRPath settings, as newFHIRPathFrame. The settings are made each time, not kept
   */
  public FHIRPathEvaluationFrame newFHIRPathFrameForOwnEngine(FHIRPathEngine engine) {
    return new FHIRPathEvaluationFrame(withCallSettings(engine));
  }

  /** a copy of the engine's settings, with this call's FHIRPath settings and this call's settings as the terminology options */
  private FHIRPathEngineSettings withCallSettings(FHIRPathEngine engine) {
    FHIRPathEngineSettings fps = engine.getSettings().copy();
    fps.setAllowDoubleQuotes(getSettings().isAllowDoubleQuotesInFHIRPath());
    fps.setDoImplicitStringConversion(getSettings().isDoImplicitFHIRPathStringConversion());
    fps.setFhirPathTypesCaseInsensitive(getSettings().isFhirPathTypesCaseInsensitive());
    fps.setTerminologyServiceOptions(getTxOptions());
    return fps;
  }

}
