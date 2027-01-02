package org.hl7.fhir.validation.instance;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CanonicalResource;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.services.validation.IValidatorResourceFetcher;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.utilities.tests.BaseTestingUtilities;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.ValidationEngine;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.ValidatorSession;
import org.hl7.fhir.validation.ValidatorSettings;
import org.hl7.fhir.validation.tests.utilities.TestUtilities;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * One InstanceValidator, used from several threads at once, says the same things as it does from one thread.
 * <p>
 * This is the arrangement the validator is thread safe in (see BaseValidator.seal(), ValidatorSession and
 * ValidationFrame): a sealed context, a sealed validator on it, services that are thread safe, and a frame for each
 * call. The ValidationEngine is only used here to load the context - it isn't thread safe, and it isn't the
 * validator's fetcher. The fetcher is the one below, which is.
 * <p>
 * There's no terminology server, so that what the validator says doesn't depend on one.
 */
class InstanceValidatorConcurrencyTests {

  private static final int THREADS = 8;
  private static final int ROUNDS = 3;

  private static final String UNKNOWN_PROFILE = "http://example.org/fhir/StructureDefinition/concurrency-patient";
  private static final String FETCHED_PATIENT = "http://example.org/fhir/Patient/fetched";

  // a profile the context doesn't have, and the validator fetches: it has no snapshot, so the context generates one as it's added
  private static final String PROFILE = "{\"resourceType\":\"StructureDefinition\",\"id\":\"concurrency-patient\",\"url\":\"" + UNKNOWN_PROFILE + "\","
    + "\"name\":\"ConcurrencyPatient\",\"status\":\"active\",\"fhirVersion\":\"4.0.1\",\"kind\":\"resource\",\"abstract\":false,\"type\":\"Patient\","
    + "\"baseDefinition\":\"http://hl7.org/fhir/StructureDefinition/Patient\",\"derivation\":\"constraint\","
    + "\"differential\":{\"element\":[{\"id\":\"Patient.birthDate\",\"path\":\"Patient.birthDate\",\"min\":1}]}}";

  private static final String PATIENT_UNKNOWN_PROFILE = "{\"resourceType\":\"Patient\",\"id\":\"p-profile\",\"meta\":{\"profile\":[\"" + UNKNOWN_PROFILE + "\"]},"
    + "\"name\":[{\"family\":\"Smith\"}]}";

  // a reference to a contained resource (found), one to a contained resource that isn't there, and one that's fetched
  private static final String OBSERVATION_FRAGMENTS = "{\"resourceType\":\"Observation\",\"id\":\"o-fragment\","
    + "\"contained\":[{\"resourceType\":\"Patient\",\"id\":\"pat\",\"gender\":\"female\"}],"
    + "\"status\":\"final\",\"code\":{\"text\":\"a code\"},"
    + "\"subject\":{\"reference\":\"#pat\"},\"performer\":[{\"reference\":\"#missing\"},{\"reference\":\"" + FETCHED_PATIENT + "\"}]}";

  // an extension that is retired: using it gets a warning, once in a session
  private static final String RETIRED_EXTENSION = "http://example.org/fhir/StructureDefinition/concurrency-retired";
  private static final String EXTENSION = "{\"resourceType\":\"StructureDefinition\",\"id\":\"concurrency-retired\",\"url\":\"" + RETIRED_EXTENSION + "\","
    + "\"name\":\"ConcurrencyRetired\",\"status\":\"retired\",\"fhirVersion\":\"4.0.1\",\"kind\":\"complex-type\",\"abstract\":false,"
    + "\"context\":[{\"type\":\"element\",\"expression\":\"Patient\"}],\"type\":\"Extension\","
    + "\"baseDefinition\":\"http://hl7.org/fhir/StructureDefinition/Extension\",\"derivation\":\"constraint\","
    + "\"differential\":{\"element\":[{\"id\":\"Extension\",\"path\":\"Extension\",\"max\":\"1\"},"
    + "{\"id\":\"Extension.url\",\"path\":\"Extension.url\",\"fixedUri\":\"" + RETIRED_EXTENSION + "\"},"
    + "{\"id\":\"Extension.value[x]\",\"path\":\"Extension.value[x]\",\"min\":1,\"type\":[{\"code\":\"string\"}]}]}}";

  private static String patientWithRetiredExtension(String id) {
    return "{\"resourceType\":\"Patient\",\"id\":\"" + id + "\",\"extension\":[{\"url\":\"" + RETIRED_EXTENSION + "\",\"valueString\":\"x\"}],\"gender\":\"other\"}";
  }

  private static final String PATIENT_FETCHED = "{\"resourceType\":\"Patient\",\"id\":\"fetched\",\"gender\":\"male\"}";

  /** a thread safe fetcher: it keeps nothing but counts, and makes a new object for whatever it's asked for */
  private static class Fetcher implements IValidatorResourceFetcher {
    private final SimpleWorkerContext context;
    private final AtomicInteger profileFetches = new AtomicInteger();

    Fetcher(SimpleWorkerContext context) {
      this.context = context;
    }

    @Override
    public Element fetch(IResourceValidator validator, Object appContext, String url) throws FHIRException, IOException {
      if (FETCHED_PATIENT.equals(url)) {
        return Manager.parseSingle(context, new ByteArrayInputStream(PATIENT_FETCHED.getBytes(StandardCharsets.UTF_8)), FhirFormat.JSON);
      }
      return null;
    }

    @Override
    public boolean resolveURL(IResourceValidator validator, Object appContext, String path, String url, VersionResolutionRules rules, String type, boolean canonical, List<CanonicalType> targets) {
      return true;
    }

    @Override
    public byte[] fetchRaw(IResourceValidator validator, String url) throws IOException {
      throw new IOException("Not available in this test: " + url);
    }

    @Override
    public IValidatorResourceFetcher setLocale(Locale locale) {
      return this;
    }

    @Override
    public CanonicalResource fetchCanonicalResource(IResourceValidator validator, Object appContext, String url) throws URISyntaxException {
      if (UNKNOWN_PROFILE.equals(url)) {
        profileFetches.incrementAndGet();
        try {
          return (CanonicalResource) new JsonParser(context.getModelContext()).parse(PROFILE);
        } catch (IOException e) {
          throw new FHIRException(e);
        }
      }
      return null;
    }

    @Override
    public boolean fetchesCanonicalResource(IResourceValidator validator, String url) {
      return UNKNOWN_PROFILE.equals(url);
    }

    @Override
    public Set<ResourceVersionInformation> fetchCanonicalResourceVersions(IResourceValidator validator, Object appContext, String url) {
      return new HashSet<>();
    }
  }

  /**
   * A validator of its own, on a context of its own: nothing in it has been used until the test that makes it uses
   * it. So what is built the first time it's needed (the snapshot of the fetched profile, what the context and the
   * validator work out and keep) is built by the threads of that test, at the same time
   */
  private static class Env {
    private final ValidationEngine engine;
    private final SimpleWorkerContext context;
    private final InstanceValidator validator;
    private final ValidatorSettings settings;
    private final Fetcher fetcher;

    Env() throws Exception {
      engine = TestUtilities.getValidationEngineNoTxServer("hl7.fhir.r4.core#4.0.1", "4.0.1");
      settings = engine.getValidatorSettings();
      context = engine.getContext();
      context.cacheResource(new JsonParser(context.getModelContext()).parse(EXTENSION));
      if (!context.isSealed()) {
        context.seal();
      }
      fetcher = new Fetcher(context);
      validator = new InstanceValidator(context, null, null);
      validator.setFetcher(fetcher);
      validator.seal();
    }

    ValidatorSession session() {
      return new ValidatorSession(settings);
    }

    List<String> validate(ValidatorSession session, byte[] content) {
      List<ValidationMessage> list = new ArrayList<>();
      validator.validate(new ValidationFrame(session, list), new ByteArrayInputStream(content), FhirFormat.JSON);
      return messages(list);
    }

    List<String> validate(ValidatorSession session, Element tree) {
      List<ValidationMessage> list = new ArrayList<>();
      validator.validate(new ValidationFrame(session, list), null, tree);
      return messages(list);
    }

    Element parse(byte[] content) throws IOException {
      return Manager.parseSingle(context, new ByteArrayInputStream(content), FhirFormat.JSON);
    }
  }

  /**
   * Where what one thread says is taken from: only ever used from one thread, and never the context that the threads
   * of a test use. So what the threads say is compared with what a validator says that they had no part in getting
   * ready (and couldn't have damaged)
   */
  private static Env baseline;
  /** what's validated, by name (in order) */
  private static final Map<String, byte[]> CASES = new TreeMap<>();

  @BeforeAll
  static void setUp() throws Exception {
    baseline = new Env();
    for (String file : new String[] {"bundle-good.json", "bundle-duplicate-id.json", "patient-duplicate.json", "patient-lang1.json",
        "patient-id-bad-1.json", "structuremap-import-no-value.json", "Measure-IGCohort.json"}) {
      CASES.put(file, BaseTestingUtilities.loadTestResource("validator", file).getBytes(StandardCharsets.UTF_8));
    }
    CASES.put("(unknown meta.profile)", PATIENT_UNKNOWN_PROFILE.getBytes(StandardCharsets.UTF_8));
    CASES.put("(fragment references)", OBSERVATION_FRAGMENTS.getBytes(StandardCharsets.UTF_8));
    CASES.put("(retired extension 1)", patientWithRetiredExtension("p-retired-1").getBytes(StandardCharsets.UTF_8));
    CASES.put("(retired extension 2)", patientWithRetiredExtension("p-retired-2").getBytes(StandardCharsets.UTF_8));
  }

  @AfterAll
  static void tearDown() {
    baseline = null;
  }

  // ---- how a validation is run, and what's compared -------------------------------------------------

  /** what a validation said, in a form that can be compared: every message, sorted */
  private static List<String> messages(List<ValidationMessage> list) {
    List<String> res = new ArrayList<>();
    for (ValidationMessage vm : list) {
      res.add(vm.getLevel() + " | " + vm.getType() + " | " + vm.getLocation() + " | " + vm.getLine() + ":" + vm.getCol() + " | " + vm.getMessage());
    }
    Collections.sort(res);
    return res;
  }

  private interface Validation {
    /** validates the named case, and returns what was said */
    List<String> run(String name) throws Exception;
  }

  /** what one validation on a thread said */
  private static class Said {
    private final String where;
    private final String name;
    private final List<String> messages;

    Said(String where, String name, List<String> messages) {
      this.where = where;
      this.name = name;
      this.messages = messages;
    }
  }

  /**
   * Every thread does every case, ROUNDS times. The first time, the threads all do the same case at the same moment
   * (they wait for each other before each one), which is when two of them are most likely to be doing the same
   * thing for the first time. After that each thread starts at a different case, so that different cases are being
   * validated at once.
   *
   * @return what every validation said. A validation that threw is a failure of the test
   */
  private static List<Said> onEveryThread(Validation validation) throws Exception {
    List<String> names = new ArrayList<>(CASES.keySet());
    Queue<String> problems = new ConcurrentLinkedQueue<>();
    Queue<Said> said = new ConcurrentLinkedQueue<>();
    CyclicBarrier start = new CyclicBarrier(THREADS);
    List<Thread> threads = new ArrayList<>();
    for (int t = 0; t < THREADS; t++) {
      final int offset = t;
      Thread thread = new Thread(() -> {
        try {
          for (int round = 0; round < ROUNDS; round++) {
            for (int i = 0; i < names.size(); i++) {
              String name = names.get(round == 0 ? i : (i + offset) % names.size());
              if (round == 0) {
                start.await(120, TimeUnit.SECONDS);
              }
              String where = "thread " + offset + ", round " + round + ", " + name;
              try {
                said.add(new Said(where, name, validation.run(name)));
              } catch (Throwable e) {
                problems.add(where + ": threw " + e);
              }
            }
          }
        } catch (Throwable e) {
          problems.add("thread " + offset + ": " + e);
        }
      }, "validation-" + t);
      threads.add(thread);
      thread.start();
    }
    for (Thread thread : threads) {
      thread.join(TimeUnit.MINUTES.toMillis(10));
      assertFalse(thread.isAlive(), "a validation thread didn't finish");
    }
    failIfAny(problems, THREADS * ROUNDS * names.size());
    assertEquals(THREADS * ROUNDS * names.size(), said.size(), "every validation said something, or nothing");
    return new ArrayList<>(said);
  }

  private static void failIfAny(Collection<String> problems, int of) {
    if (!problems.isEmpty()) {
      StringBuilder b = new StringBuilder(problems.size() + " of " + of + " validations were wrong:");
      int shown = 0;
      for (String p : problems) {
        b.append("\n").append(p);
        if (++shown == 5) {
          break;
        }
      }
      fail(b.toString());
    }
  }

  private static String difference(List<String> expected, List<String> actual) {
    if (expected.equals(actual)) {
      return null;
    }
    List<String> missing = new ArrayList<>(expected);
    for (String s : actual) {
      missing.remove(s);
    }
    List<String> extra = new ArrayList<>(actual);
    for (String s : expected) {
      extra.remove(s);
    }
    return "missing " + missing + ", not expected " + extra;
  }

  /** every validation on a thread said exactly what one thread says */
  private static void assertSaidTheSame(Map<String, List<String>> expected, List<Said> said) {
    List<String> problems = new ArrayList<>();
    for (Said s : said) {
      String problem = difference(expected.get(s.name), s.messages);
      if (problem != null) {
        problems.add(s.where + ": " + problem);
      }
    }
    failIfAny(problems, said.size());
  }

  // ---- the tests -------------------------------------------------------------------------------------
  //
  // In each of them the threads go first, on a validator and a context that nothing has used. What they are compared
  // with is worked out on another context (the baseline), by one thread.

  /** each call has a session of its own: every thread gets exactly what one thread gets */
  @Test
  void aSessionForEachCall() throws Exception {
    Env env = new Env();
    List<Said> said = onEveryThread(name -> env.validate(env.session(), CASES.get(name)));

    Map<String, List<String>> expected = new TreeMap<>();
    for (Map.Entry<String, byte[]> c : CASES.entrySet()) {
      expected.put(c.getKey(), baseline.validate(baseline.session(), c.getValue()));
      // and one thread says the same thing again
      assertEquals(expected.get(c.getKey()), baseline.validate(baseline.session(), c.getValue()), c.getKey() + ", the second time");
    }
    assertSomethingWasSaid(expected);
    assertSaidTheSame(expected, said);
  }

  /**
   * every call shares one session. Some things are said once in a session (the warnings about the status of what's
   * used), so a call says what it always says, and may also say some of the once-only things - and each of those
   * is said by exactly one call, whichever thread gets there first
   */
  @Test
  void oneSessionForEveryCall() throws Exception {
    Env env = new Env();
    ValidatorSession shared = env.session();
    List<Said> said = onEveryThread(name -> env.validate(shared, CASES.get(name)));

    // from one thread: the first time through a session says the once-only things, and the second time doesn't
    ValidatorSession serial = baseline.session();
    Map<String, List<String>> first = new TreeMap<>();
    Map<String, List<String>> always = new TreeMap<>();
    for (Map.Entry<String, byte[]> c : CASES.entrySet()) {
      first.put(c.getKey(), baseline.validate(serial, c.getValue()));
    }
    Set<String> onceOnly = new HashSet<>();
    for (Map.Entry<String, byte[]> c : CASES.entrySet()) {
      always.put(c.getKey(), baseline.validate(serial, c.getValue()));
      List<String> once = new ArrayList<>(first.get(c.getKey()));
      for (String s : always.get(c.getKey())) {
        once.remove(s);
      }
      onceOnly.addAll(once);
    }
    assertSomethingWasSaid(always);
    assertFalse(onceOnly.isEmpty(), "the cases include something that's only said once in a session");

    List<String> problems = new ArrayList<>();
    List<String> saidOnce = new ArrayList<>();
    for (Said s : said) {
      List<String> extra = new ArrayList<>(s.messages);
      List<String> missing = new ArrayList<>(always.get(s.name));
      for (String m : always.get(s.name)) {
        extra.remove(m);
      }
      for (String m : s.messages) {
        missing.remove(m);
      }
      List<String> unexpected = new ArrayList<>();
      for (String m : extra) {
        if (onceOnly.contains(m)) {
          saidOnce.add(m);
        } else {
          unexpected.add(m);
        }
      }
      if (!missing.isEmpty() || !unexpected.isEmpty()) {
        problems.add(s.where + ": missing " + missing + ", not expected " + unexpected);
      }
    }
    failIfAny(problems, said.size());

    // each once-only thing was said exactly once in the shared session
    Collections.sort(saidOnce);
    List<String> expectedOnce = new ArrayList<>(onceOnly);
    Collections.sort(expectedOnce);
    assertEquals(expectedOnce, saidOnce, "what's said once in a session");
  }

  /**
   * every thread validates the same element tree (as when a resource is parsed once and validated by several
   * calls): the tree is only read, apart from the validation information, which every call adds to
   */
  @Test
  void oneTreeForEveryThread() throws Exception {
    Env env = new Env();
    // the trees are parsed by this thread, before the others start: that is all the context has been used for
    Map<String, Element> trees = new ConcurrentHashMap<>();
    for (Map.Entry<String, byte[]> c : CASES.entrySet()) {
      trees.put(c.getKey(), env.parse(c.getValue()));
    }
    List<Said> said = onEveryThread(name -> env.validate(env.session(), trees.get(name)));

    Map<String, List<String>> expected = new TreeMap<>();
    for (Map.Entry<String, byte[]> c : CASES.entrySet()) {
      Element tree = baseline.parse(c.getValue());
      expected.put(c.getKey(), baseline.validate(baseline.session(), tree));
      assertEquals(expected.get(c.getKey()), baseline.validate(baseline.session(), tree), c.getKey() + ", the second time");
    }
    assertSomethingWasSaid(expected);
    assertSaidTheSame(expected, said);
  }

  /** the profile that isn't in the context is fetched, and ends up in the context once, whoever asked for it */
  @Test
  void aFetchedProfileIsAddedOnce() throws Exception {
    // a context of its own: the profile is not in it, and nothing has asked for it
    Env env = new Env();
    assertEquals(0, env.fetcher.profileFetches.get());
    assertFalse(env.context.hasResource(org.hl7.fhir.model.core.StructureDefinition.class, UNKNOWN_PROFILE), "the profile is not in the context to start with");

    onEveryThread(name -> env.validate(env.session(), CASES.get("(unknown meta.profile)")));

    assertTrue(env.fetcher.profileFetches.get() > 0, "the profile was asked for");
    org.hl7.fhir.model.core.StructureDefinition sd = env.context.fetchResource(org.hl7.fhir.model.core.StructureDefinition.class, UNKNOWN_PROFILE);
    assertTrue(sd != null && sd.hasSnapshot(), "the fetched profile is in the context, with a snapshot");
    int count = 0;
    for (org.hl7.fhir.model.core.StructureDefinition s : env.context.fetchResourcesByType(org.hl7.fhir.model.core.StructureDefinition.class)) {
      if (UNKNOWN_PROFILE.equals(s.getUrl())) {
        count++;
      }
    }
    assertEquals(1, count, "the fetched profile is in the context once");
  }

  /**
   * a profile is asked for once in a session - not once for meta.profile and again for the canonical reference that
   * meta.profile also is - and not again by a later call that uses the session
   */
  @Test
  void aProfileIsFetchedOnceInASession() throws Exception {
    Env env = new Env();
    env.validate(env.session(), CASES.get("(unknown meta.profile)"));
    assertEquals(1, env.fetcher.profileFetches.get(), "a session of its own asks once");

    ValidatorSession session = env.session();
    int before = env.fetcher.profileFetches.get();
    env.validate(session, CASES.get("(unknown meta.profile)"));
    env.validate(session, CASES.get("(unknown meta.profile)"));
    assertEquals(1, env.fetcher.profileFetches.get() - before, "two calls in one session ask once");
  }

  /** another thread stores a fetched resource just after this one looked for it and didn't find it: it's still resolved */
  @Test
  void aReferenceFetchedByAnotherThreadMeanwhileIsResolved() throws Exception {
    byte[] content = CASES.get("(fragment references)");
    Element fetchedByOtherThread = baseline.parse(PATIENT_FETCHED.getBytes(StandardCharsets.UTF_8));
    Map<String, Element> fetchCache = new HashMap<>() {
      @Override
      public Element get(Object key) {
        Element found = super.get(key);
        if (FETCHED_PATIENT.equals(key)) {
          putIfAbsent(FETCHED_PATIENT, fetchedByOtherThread);
        }
        return found;
      }
    };
    ValidatorSession session = new ValidatorSession(baseline.settings) {
      @Override
      public Map<String, Element> getFetchCache() {
        return fetchCache;
      }
    };

    assertEquals(baseline.validate(baseline.session(), content), baseline.validate(session, content));
    assertTrue(fetchCache.containsKey(FETCHED_PATIENT), "the reference was looked for in the fetch cache");
  }

  /** a check on the test itself: the cases are meant to give the validator something to say */
  private static void assertSomethingWasSaid(Map<String, List<String>> outcomes) {
    int total = 0;
    for (List<String> list : outcomes.values()) {
      total = total + list.size();
    }
    assertTrue(total > CASES.size(), "the cases produce messages: " + total);
  }
}
