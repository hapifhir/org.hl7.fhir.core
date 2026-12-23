package org.hl7.fhir.standalone.terminology.utilities;

import org.hl7.fhir.standalone.context.CacheTestUtils;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.terminology.CacheToken;
import org.hl7.fhir.services.terminology.ExpansionOptions;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.IniFile;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The local terminology cache used by many threads at once: the parts that had no lock - the server ids (and
 * servers.ini), and the value sets and code systems fetched from servers (and their externals files). Stress tests: each runs many threads into the same few lines at once, released together. Without the
 * locking, they fail most runs, not necessarily every run.
 *
 * And saving, which is done without the lock: what other threads do while a save is under way, which is held there by
 * an expansion that waits when it is written (see {@link SlowExpansion}), so these don't depend on timing
 */
class TerminologyCacheConcurrencyTests {

  private static final long WAIT = 30;
  private static final int THREADS = 16;

  @TempDir
  Path folder;
  private ExecutorService threads;

  @BeforeEach
  void setup() {
    threads = Executors.newFixedThreadPool(THREADS);
  }

  @AfterEach
  void teardown() {
    threads.shutdownNow();
  }

  private TerminologyCache cache() throws Exception {
    return new TerminologyCache(new Object(), folder.toString(), TestingUtilities.getSharedWorkerContext());
  }

  /** runs each task on its own thread, all released at once, and returns what they returned */
  private <T> List<T> together(List<Callable<T>> tasks) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    List<Future<T>> futures = new ArrayList<>();
    for (Callable<T> task : tasks) {
      futures.add(threads.submit(() -> {
        start.await();
        return task.call();
      }));
    }
    start.countDown();
    List<T> res = new ArrayList<>();
    for (Future<T> f : futures) {
      res.add(f.get(WAIT, TimeUnit.SECONDS));
    }
    return res;
  }

  /**
   * Server ids asked for from many threads at once: each address gets one id, whoever asks; no two addresses get the
   * same id (http and https of an address share a base, so one of them gets a number); servers.ini has them all
   */
  @Test
  void serverIdsAskedForFromManyThreads() throws Exception {
    TerminologyCache cache = cache();
    List<String> addresses = new ArrayList<>();
    for (int i = 0; i < 40; i++) {
      addresses.add("http://tx" + i + ".example.org/r4");
      addresses.add("https://tx" + i + ".example.org/r4");
    }
    List<Callable<Map<String, String>>> tasks = new ArrayList<>();
    for (int t = 0; t < THREADS; t++) {
      int offset = t;
      tasks.add(() -> {
        Map<String, String> ids = new HashMap<>();
        for (int i = 0; i < addresses.size(); i++) {
          String a = addresses.get((i + offset) % addresses.size());
          ids.put(a, cache.getServerId(a));
        }
        return ids;
      });
    }
    List<Map<String, String>> seen = together(tasks);

    Map<String, String> first = seen.get(0);
    for (Map<String, String> ids : seen) {
      assertEquals(first, ids, "every thread got the same id for each address");
    }
    assertEquals(addresses.size(), new HashSet<>(first.values()).size(), "no two addresses share an id: " + first);
    IniFile ini = new IniFile(Utilities.path(folder.toString(), "servers.ini"));
    for (Map.Entry<String, String> e : first.entrySet()) {
      assertEquals(e.getKey(), ini.getStringProperty("servers", e.getValue()), "servers.ini has " + e.getValue());
    }
  }

  private static ValueSet valueSet(int i) {
    ValueSet vs = new ValueSet();
    vs.setId("vs" + i);
    vs.setUrl("http://example.org/fhir/ValueSet/vs" + i);
    vs.setVersion("1");
    vs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    return vs;
  }

  /**
   * Value sets fetched from servers, cached from many threads at once: all of them are held, can be read back, and
   * are in vs-externals.json, so the next run (a new cache on the folder) has them all
   */
  @Test
  void valueSetsCachedFromManyThreads() throws Exception {
    TerminologyCache cache = cache();
    int each = 20;
    List<Callable<Boolean>> tasks = new ArrayList<>();
    for (int t = 0; t < THREADS; t++) {
      int base = t * each;
      tasks.add(() -> {
        for (int i = base; i < base + each; i++) {
          ValueSet vs = valueSet(i);
          cache.cacheValueSet(vs.getUrl(), new TerminologyCache.SourcedValueSet("http://tx.example.org/r4", vs));
          assertTrue(cache.hasValueSet(vs.getUrl()));
        }
        return true;
      });
    }
    together(tasks);

    TerminologyCache next = cache();
    for (int i = 0; i < THREADS * each; i++) {
      String url = valueSet(i).getUrl();
      assertTrue(cache.hasValueSet(url), url);
      assertNotNull(cache.getValueSet(url), url);
      assertTrue(next.hasValueSet(url), "the next run has " + url);
      assertEquals(url, next.getValueSet(url).getVs().getUrl());
    }
  }

  /**
   * The same in a memory-only cache, with more of them: none is lost (an unlocked HashMap that two threads put into
   * at once can lose one, and the externals were rebuilt by iterating it while others put)
   */
  @Test
  void valueSetsCachedFromManyThreadsInMemory() throws Exception {
    TerminologyCache cache = new TerminologyCache(new Object(), null, TestingUtilities.getSharedWorkerContext());
    int each = 300;
    List<Callable<Boolean>> tasks = new ArrayList<>();
    for (int t = 0; t < THREADS; t++) {
      int base = t * each;
      tasks.add(() -> {
        for (int i = base; i < base + each; i++) {
          ValueSet vs = valueSet(i);
          cache.cacheValueSet(vs.getUrl(), new TerminologyCache.SourcedValueSet("http://tx.example.org/r4", vs), i % 2 == 0);
        }
        return true;
      });
    }
    together(tasks);
    int missing = 0;
    for (int i = 0; i < THREADS * each; i++) {
      if (!cache.hasValueSet(valueSet(i).getUrl())) {
        missing++;
      }
    }
    assertEquals(0, missing, "value sets lost");
  }

  private static final String SYSTEM = "http://example.org/sys";

  /** an expansion that waits, the first time it is written to disk, until it is told to go on */
  private static class SlowExpansion extends ValueSetExpansionOutcome {
    private final CountDownLatch writing = new CountDownLatch(1);
    private final CountDownLatch goOn = new CountDownLatch(1);
    private final AtomicBoolean fail = new AtomicBoolean();

    private SlowExpansion(ValueSet vs) {
      super(vs);
    }

    /** only the code that writes it asks this */
    @Override
    public boolean isFromServer() {
      writing.countDown();
      try {
        assertTrue(goOn.await(WAIT, TimeUnit.SECONDS));
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
      if (fail.getAndSet(false)) {
        throw new AssertionError("the write fails");
      }
      return super.isFromServer();
    }
  }

  private static ValueSet valueSetFor(String system) {
    ValueSet vs = valueSet(0);
    vs.getCompose().addInclude().setSystem(system);
    return vs;
  }

  private static CacheToken expansionToken(TerminologyCache cache) {
    return cache.generateExpandToken(valueSetFor(SYSTEM), new ExpansionOptions());
  }

  private static CacheToken validationToken(TerminologyCache cache, String system, int i) {
    return cache.generateValidationToken(CacheTestUtils.validationOptions, new Coding(system, "code-" + i, null), new ValueSet(), new Parameters());
  }

  private static void store(TerminologyCache cache, String system, int i) {
    cache.cacheValidation(validationToken(cache, system, i), new ValidationResult(ValidationMessage.IssueSeverity.INFORMATION, "m" + i, null), true);
  }

  private boolean onDisk(String system, int i) throws Exception {
    TerminologyCache next = cache();
    return next.getValidation(validationToken(next, system, i)) != null;
  }

  private boolean expansionOnDisk() throws Exception {
    TerminologyCache next = cache();
    return next.getExpansion(expansionToken(next)) != null;
  }

  /** stores the expansion on another thread, which saves it (the first store does), and returns once it is being written */
  private Future<?> startSaving(TerminologyCache cache, SlowExpansion slow) throws Exception {
    Future<?> res = threads.submit(() -> cache.cacheExpansion(expansionToken(cache), slow, true));
    assertTrue(slow.writing.await(WAIT, TimeUnit.SECONDS));
    return res;
  }

  private void get(Future<?> f) throws Exception {
    f.get(WAIT, TimeUnit.SECONDS);
  }

  private void assertIsWaiting(Future<?> f) {
    assertThrows(TimeoutException.class, () -> f.get(200, TimeUnit.MILLISECONDS));
  }

  /**
   * While a cache is being written, other threads read from it, and store in it and in others, without waiting. What
   * they store in it is written by the next save
   */
  @Test
  void theCacheIsUsedWhileItIsSaved() throws Exception {
    TerminologyCache cache = cache();
    cache.setSaveDelayMs(0); // every store saves, if it can
    assertEquals(expansionToken(cache).getName(), validationToken(cache, SYSTEM, 1).getName(), "they are in the same file");
    SlowExpansion slow = new SlowExpansion(valueSetFor(SYSTEM));
    Future<?> saving = startSaving(cache, slow);

    get(threads.submit(() -> {
      assertSame(slow, cache.getExpansion(expansionToken(cache)));
      store(cache, SYSTEM, 1);
      assertNotNull(cache.getValidation(validationToken(cache, SYSTEM, 1)));
      store(cache, "http://example.org/other", 2);
    }));
    assertTrue(onDisk("http://example.org/other", 2), "another cache can be saved at the same time");
    assertFalse(saving.isDone());

    slow.goOn.countDown();
    get(saving);
    assertTrue(expansionOnDisk());
    assertFalse(onDisk(SYSTEM, 1), "it was stored after what is written was taken");
    cache.save();
    assertTrue(onDisk(SYSTEM, 1));
    assertTrue(expansionOnDisk());
  }

  /** save() returns when everything that was stored before it is on disk, so it waits for a save that is under way */
  @Test
  void savingWaitsForASaveThatIsUnderWay() throws Exception {
    TerminologyCache cache = cache();
    SlowExpansion slow = new SlowExpansion(valueSetFor(SYSTEM));
    Future<?> saving = startSaving(cache, slow);
    store(cache, SYSTEM, 1);
    Future<?> save = threads.submit(cache::save);
    assertIsWaiting(save);

    slow.goOn.countDown();
    get(save);
    assertTrue(onDisk(SYSTEM, 1));
    assertTrue(expansionOnDisk());
    get(saving);
  }

  /** a thread that holds the context's lock when it saves waits without it, so the save it waits for can finish */
  @Test
  void savingWithTheLockDoesNotDeadlock() throws Exception {
    Object lock = new Object();
    TerminologyCache cache = new TerminologyCache(lock, folder.toString(), TestingUtilities.getSharedWorkerContext());
    SlowExpansion slow = new SlowExpansion(valueSetFor(SYSTEM));
    Future<?> saving = startSaving(cache, slow);
    Future<?> save = threads.submit(() -> {
      synchronized (lock) {
        store(cache, SYSTEM, 1);
        cache.save();
      }
    });
    assertIsWaiting(save);
    slow.goOn.countDown();
    get(save);
    get(saving);
    assertTrue(onDisk(SYSTEM, 1));
  }

  /** answers removed while they are being written are in the file, but the next save takes them out */
  @Test
  void answersRemovedWhileTheyAreSavedDoNotComeBack() throws Exception {
    TerminologyCache cache = cache();
    SlowExpansion slow = new SlowExpansion(valueSetFor(SYSTEM));
    Future<?> saving = startSaving(cache, slow);
    cache.removeCS(SYSTEM);
    slow.goOn.countDown();
    get(saving);
    assertNull(cache.getExpansion(expansionToken(cache)));
    // without this, the save reads the file, and mustn't take them from it
    Files.delete(folder.resolve(expansionToken(cache).getName() + ".cache.nonce"));
    cache.save();
    assertNull(cache.getExpansion(expansionToken(cache)));
    assertFalse(expansionOnDisk());
  }

  /** unloading waits for a save that is under way, and saves what it missed; clearing does too, so no file comes back */
  @Test
  void unloadingAndClearingWaitForASaveThatIsUnderWay() throws Exception {
    TerminologyCache unloaded = cache();
    SlowExpansion slow = new SlowExpansion(valueSetFor(SYSTEM));
    startSaving(unloaded, slow);
    store(unloaded, SYSTEM, 1);
    Future<?> unload = threads.submit(unloaded::unload);
    assertIsWaiting(unload);
    slow.goOn.countDown();
    get(unload);
    assertTrue(expansionOnDisk());
    assertTrue(onDisk(SYSTEM, 1));

    TerminologyCache cleared = cache();
    SlowExpansion slow2 = new SlowExpansion(valueSetFor(SYSTEM));
    Future<?> saving = startSaving(cleared, slow2);
    Future<?> clear = threads.submit(() -> {
      cleared.clear();
      return true;
    });
    assertIsWaiting(clear);
    slow2.goOn.countDown();
    get(clear);
    get(saving);
    assertEquals(0, folder.toFile().list().length);
  }

  /** a write that fails, even with an Error, doesn't stop the next one, which writes what it didn't */
  @Test
  void aSaveThatFailsIsDoneAgain() throws Exception {
    TerminologyCache cache = cache();
    SlowExpansion slow = new SlowExpansion(valueSetFor(SYSTEM));
    slow.fail.set(true);
    slow.goOn.countDown();
    assertThrows(AssertionError.class, () -> cache.cacheExpansion(expansionToken(cache), slow, true));
    assertFalse(expansionOnDisk());
    get(threads.submit(cache::save));
    assertTrue(expansionOnDisk());
  }

  /** with deferred flush, what a save misses is written without anything else being done, though its flush came due during the save */
  @Test
  void whatASaveMissesIsFlushed() throws Exception {
    TerminologyCache cache = new TerminologyCache(new Object(), folder.toString(), TestingUtilities.getSharedWorkerContext(), true);
    cache.setSaveDelayMs(50);
    SlowExpansion slow = new SlowExpansion(valueSetFor(SYSTEM));
    Future<?> saving = startSaving(cache, slow);
    store(cache, SYSTEM, 1);
    awaitLaterFlush(); // so its own has come due, and left it to the save
    slow.goOn.countDown();
    get(saving);
    long end = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(WAIT);
    while (!onDisk(SYSTEM, 1) && System.currentTimeMillis() < end) {
      Thread.sleep(20);
    }
    assertTrue(onDisk(SYSTEM, 1));
  }

  /** one thread does all the flushes, in the order they come due: once this one is done, those scheduled before it have been */
  private void awaitLaterFlush() throws Exception {
    Path other = folder.resolve("other");
    Files.createDirectory(other);
    TerminologyCache cache = new TerminologyCache(new Object(), other.toString(), TestingUtilities.getSharedWorkerContext(), true);
    cache.setSaveDelayMs(50);
    store(cache, SYSTEM, 1); // written at once
    store(cache, SYSTEM, 2); // when it's flushed
    long end = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(WAIT);
    boolean flushed = false;
    while (!flushed && System.currentTimeMillis() < end) {
      Thread.sleep(20);
      TerminologyCache next = new TerminologyCache(new Object(), other.toString(), TestingUtilities.getSharedWorkerContext());
      flushed = next.getValidation(validationToken(next, SYSTEM, 2)) != null;
    }
    assertTrue(flushed);
  }

  /** many threads storing, each saving when it can, and sometimes merging with what is on disk: nothing is lost */
  @Test
  void savesFromManyThreadsLoseNothing() throws Exception {
    TerminologyCache cache = cache();
    cache.setSaveDelayMs(0);
    int each = 25;
    List<Callable<Boolean>> tasks = new ArrayList<>();
    for (int t = 0; t < THREADS; t++) {
      int base = t * each;
      tasks.add(() -> {
        for (int i = base; i < base + each; i++) {
          store(cache, i % 2 == 0 ? SYSTEM : "http://example.org/other", i);
          assertNotNull(cache.getValidation(validationToken(cache, i % 2 == 0 ? SYSTEM : "http://example.org/other", i)));
          if (i % 10 == 0) {
            Files.deleteIfExists(folder.resolve(validationToken(cache, SYSTEM, i).getName() + ".cache.nonce")); // so it merges
          }
        }
        return true;
      });
    }
    together(tasks);
    cache.save();
    TerminologyCache next = cache();
    for (int i = 0; i < THREADS * each; i++) {
      assertNotNull(next.getValidation(validationToken(next, i % 2 == 0 ? SYSTEM : "http://example.org/other", i)), "code-" + i);
    }
    assertTrue(Arrays.stream(folder.toFile().list()).noneMatch(n -> n.endsWith(".tmp")));
  }
}
