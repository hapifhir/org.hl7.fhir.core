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
import java.util.Collections;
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

  private static ValidationEngine engine;
  private static SimpleWorkerContext context;
  private static InstanceValidator validator;
  private static ValidatorSettings settings;
  private static Fetcher fetcher;
  /** what's validated, by name (in order) */
  private static final Map<String, byte[]> CASES = new TreeMap<>();

  @BeforeAll
  static void setUp() throws Exception {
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
    validator = null;
    context = null;
    engine = null;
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

  private static List<String> validate(ValidatorSession session, byte[] content) {
    List<ValidationMessage> list = new ArrayList<>();
    validator.validate(new ValidationFrame(session, list), new ByteArrayInputStream(content), FhirFormat.JSON);
    return messages(list);
  }

  private static List<String> validate(ValidatorSession session, Element tree) {
    List<ValidationMessage> list = new ArrayList<>();
    validator.validate(new ValidationFrame(session, list), null, tree);
    return messages(list);
  }

  private interface Check {
    /** validates the named case, and returns a description of what's wrong with the outcome, or null */
    String run(String name) throws Exception;
  }

  /**
   * Every thread does every case, ROUNDS times. The first time, the threads all do the same case at the same moment
   * (they wait for each other before each one), which is when two of them are most likely to be doing the same
   * thing for the first time. After that each thread starts at a different case, so that different cases are being
   * validated at once
   */
  private static void onEveryThread(Check check) throws Exception {
    List<String> names = new ArrayList<>(CASES.keySet());
    Queue<String> problems = new ConcurrentLinkedQueue<>();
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
              try {
                String problem = check.run(name);
                if (problem != null) {
                  problems.add("thread " + offset + ", round " + round + ", " + name + ": " + problem);
                }
              } catch (Throwable e) {
                problems.add("thread " + offset + ", round " + round + ", " + name + ": threw " + e);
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
    if (!problems.isEmpty()) {
      StringBuilder b = new StringBuilder(problems.size() + " of " + (THREADS * ROUNDS * names.size()) + " validations were wrong:");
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

  // ---- the tests -------------------------------------------------------------------------------------

  /** each call has a session of its own: every thread gets exactly what one thread gets */
  @Test
  void aSessionForEachCall() throws Exception {
    Map<String, List<String>> expected = new ConcurrentHashMap<>();
    for (Map.Entry<String, byte[]> c : CASES.entrySet()) {
      expected.put(c.getKey(), validate(new ValidatorSession(settings), c.getValue()));
      // and it says the same thing again, before any threads are involved
      assertEquals(expected.get(c.getKey()), validate(new ValidatorSession(settings), c.getValue()), c.getKey() + ", the second time");
    }
    assertSomethingWasSaid(expected);

    onEveryThread(name -> difference(expected.get(name), validate(new ValidatorSession(settings), CASES.get(name))));
  }

  /**
   * every call shares one session. Some things are said once in a session (the warnings about the status of what's
   * used), so a call says what it always says, and may also say some of the once-only things - and each of those
   * is said by exactly one call, whichever thread gets there first
   */
  @Test
  void oneSessionForEveryCall() throws Exception {
    // from one thread: the first time through a session says the once-only things, and the second time doesn't
    ValidatorSession serial = new ValidatorSession(settings);
    Map<String, List<String>> first = new TreeMap<>();
    Map<String, List<String>> always = new ConcurrentHashMap<>();
    for (Map.Entry<String, byte[]> c : CASES.entrySet()) {
      first.put(c.getKey(), validate(serial, c.getValue()));
    }
    Set<String> onceOnly = new HashSet<>();
    for (Map.Entry<String, byte[]> c : CASES.entrySet()) {
      always.put(c.getKey(), validate(serial, c.getValue()));
      List<String> once = new ArrayList<>(first.get(c.getKey()));
      for (String s : always.get(c.getKey())) {
        once.remove(s);
      }
      onceOnly.addAll(once);
    }
    assertSomethingWasSaid(always);
    assertFalse(onceOnly.isEmpty(), "the cases include something that's only said once in a session");

    ValidatorSession shared = new ValidatorSession(settings);
    Queue<String> saidOnce = new ConcurrentLinkedQueue<>();
    onEveryThread(name -> {
      List<String> said = validate(shared, CASES.get(name));
      List<String> extra = new ArrayList<>(said);
      List<String> missing = new ArrayList<>(always.get(name));
      for (String s : always.get(name)) {
        extra.remove(s);
      }
      for (String s : said) {
        missing.remove(s);
      }
      List<String> unexpected = new ArrayList<>();
      for (String s : extra) {
        if (onceOnly.contains(s)) {
          saidOnce.add(s);
        } else {
          unexpected.add(s);
        }
      }
      return missing.isEmpty() && unexpected.isEmpty() ? null : "missing " + missing + ", not expected " + unexpected;
    });

    // each once-only thing was said exactly once in the shared session
    List<String> said = new ArrayList<>(saidOnce);
    Collections.sort(said);
    List<String> expectedOnce = new ArrayList<>(onceOnly);
    Collections.sort(expectedOnce);
    assertEquals(expectedOnce, said, "what's said once in a session");
  }

  /**
   * every thread validates the same element tree (as when a resource is parsed once and validated by several
   * calls): the tree is only read, apart from the validation information, which every call adds to
   */
  @Test
  void oneTreeForEveryThread() throws Exception {
    Map<String, Element> trees = new ConcurrentHashMap<>();
    Map<String, List<String>> expected = new ConcurrentHashMap<>();
    for (Map.Entry<String, byte[]> c : CASES.entrySet()) {
      Element tree = Manager.parseSingle(context, new ByteArrayInputStream(c.getValue()), FhirFormat.JSON);
      trees.put(c.getKey(), tree);
      expected.put(c.getKey(), validate(new ValidatorSession(settings), tree));
      assertEquals(expected.get(c.getKey()), validate(new ValidatorSession(settings), tree), c.getKey() + ", the second time");
    }
    assertSomethingWasSaid(expected);

    onEveryThread(name -> difference(expected.get(name), validate(new ValidatorSession(settings), trees.get(name))));
  }

  /** the profile that isn't in the context is fetched, and ends up in the context once, whoever asked for it */
  @Test
  void aFetchedProfileIsAddedOnce() throws Exception {
    onEveryThread(name -> {
      validate(new ValidatorSession(settings), CASES.get("(unknown meta.profile)"));
      return null;
    });
    assertTrue(fetcher.profileFetches.get() > 0, "the profile was asked for");
    org.hl7.fhir.model.core.StructureDefinition sd = context.fetchResource(org.hl7.fhir.model.core.StructureDefinition.class, UNKNOWN_PROFILE);
    assertTrue(sd != null && sd.hasSnapshot(), "the fetched profile is in the context, with a snapshot");
    int count = 0;
    for (org.hl7.fhir.model.core.StructureDefinition s : context.fetchResourcesByType(org.hl7.fhir.model.core.StructureDefinition.class)) {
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
  void aProfileIsFetchedOnceInASession() {
    int before = fetcher.profileFetches.get();
    validate(new ValidatorSession(settings), CASES.get("(unknown meta.profile)"));
    assertEquals(1, fetcher.profileFetches.get() - before, "a session of its own asks once");

    ValidatorSession session = new ValidatorSession(settings);
    before = fetcher.profileFetches.get();
    validate(session, CASES.get("(unknown meta.profile)"));
    validate(session, CASES.get("(unknown meta.profile)"));
    assertEquals(1, fetcher.profileFetches.get() - before, "two calls in one session ask once");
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
