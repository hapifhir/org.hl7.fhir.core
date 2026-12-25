package org.hl7.fhir.standalone.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.services.context.CanonicalResourceProxy;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The manager used from several threads at once. Nothing here depends on timing to pass: threads are lined up with
 * latches and barriers, and the timeouts are only there so that a deadlock fails the test instead of hanging the build.
 * The tests that race threads against each other are repeated, because a race doesn't show every time - passing here
 * makes a fault unlikely, it doesn't prove there isn't one
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class CanonicalResourceManagerConcurrencyTests {

  private static final int THREADS = 8;
  private static final String BASE = "http://example.org/CodeSystem/";

  private static CodeSystem cs(String id, String url, String version) {
    CodeSystem cs = new CodeSystem();
    cs.setId(id);
    cs.setUrl(url);
    cs.setVersion(version);
    return cs;
  }

  /** runs the tasks at the same moment, each in its own thread, and reports the first failure of any of them */
  private static void race(List<Callable<Void>> tasks) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
    try {
      CyclicBarrier start = new CyclicBarrier(tasks.size());
      List<Future<Void>> futures = new ArrayList<>();
      for (Callable<Void> task : tasks) {
        futures.add(pool.submit(() -> {
          start.await(30, TimeUnit.SECONDS);
          return task.call();
        }));
      }
      for (Future<Void> f : futures) {
        f.get(50, TimeUnit.SECONDS);
      }
    } finally {
      pool.shutdownNow();
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(30, TimeUnit.SECONDS)) {
        throw new IllegalStateException("gave up waiting");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  @RepeatedTest(20)
  void aResourceIsLoadedOnceHoweverManyThreadsAskForIt() throws Exception {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    m.seal();
    CodeSystem cs = cs("a1", BASE + "a", "1.0.0");
    ManagerTestProxy proxy = new ManagerTestProxy(cs);
    m.register(proxy, null);
    Queue<CodeSystem> results = new ConcurrentLinkedQueue<>();
    List<Callable<Void>> tasks = new ArrayList<>();
    for (int i = 0; i < THREADS; i++) {
      boolean byVersion = i % 2 == 0;
      tasks.add(() -> {
        results.add(byVersion ? m.get(BASE + "a", "1.0.0") : m.get(BASE + "a"));
        return null;
      });
    }
    race(tasks);
    assertEquals(1, proxy.loads.get());
    assertEquals(THREADS, results.size());
    for (CodeSystem r : results) {
      assertSame(cs, r);
      assertTrue(r.isFrozen());
    }
  }

  @Test
  void loadingAResourceDoesNotHoldUpTheRestOfTheManager() throws Exception {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    CountDownLatch loading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CodeSystem slow = cs("slow", BASE + "slow", "1.0.0");
    m.register(new ManagerTestProxy(slow, () -> {
      loading.countDown();
      await(release);
      return slow;
    }), null);
    m.see(cs("b1", BASE + "b", "1.0.0"), null);

    ExecutorService pool = Executors.newFixedThreadPool(3);
    try {
      Future<CodeSystem> loader = pool.submit(() -> m.get(BASE + "slow"));
      await(loading);
      // the loader is parked in the middle of loading. Everything else carries on, including asking about that resource
      Future<Void> others = pool.submit(() -> {
        assertNotNull(m.get(BASE + "b"));
        assertTrue(m.has(BASE + "slow"));
        assertTrue(m.exists(BASE + "slow", "1.0.0"));
        assertEquals(2, m.size());
        assertEquals(2, m.entries().size());
        assertFalse(m.keys().isEmpty());
        assertEquals(1, m.getForUrl(BASE + "b").size());
        m.see(cs("c1", BASE + "c", "1.0.0"), null);
        assertTrue(m.register(new ManagerTestProxy(cs("d1", BASE + "d", "1.0.0")), null));
        assertNotNull(m.get(BASE + "d"));
        m.drop("c1");
        return null;
      });
      others.get(20, TimeUnit.SECONDS);
      assertFalse(loader.isDone());
      // sealing does wait for the load, because it promises that everything is frozen when it returns - but it doesn't
      // hold everyone else up while it waits
      Future<?> sealer = pool.submit(() -> m.seal());
      while (!m.isSealed()) {
        Thread.onSpinWait();
      }
      CodeSystem added = cs("e1", BASE + "e", "1.0.0");
      m.see(added, null);
      assertSame(added, m.get(BASE + "e"));
      assertTrue(added.isFrozen());
      assertFalse(sealer.isDone());
      assertFalse(loader.isDone());
      release.countDown();
      CodeSystem loaded = loader.get(20, TimeUnit.SECONDS);
      sealer.get(20, TimeUnit.SECONDS);
      assertSame(slow, loaded);
      // it was sealed while this was loading, so it came out frozen
      assertTrue(loaded.isFrozen());
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
    assertEquals(List.of(), m.checkIntegrity());
  }

  @RepeatedTest(10)
  void readersSeeAConsistentManagerWhileItIsBeingChanged() throws Exception {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    m.seal();
    final int versions = 150;
    CodeSystem stable = cs("stable", BASE + "stable", "1.0.0");
    m.see(stable, null);
    m.see(cs("g0", BASE + "growing", "1.0.0"), null);
    AtomicBoolean done = new AtomicBoolean();
    List<Callable<Void>> tasks = new ArrayList<>();
    // one writer: ever higher versions of one url, by turns given and as a proxy, and resources that come and go
    tasks.add(() -> {
      try {
        for (int i = 1; i <= versions; i++) {
          CodeSystem next = cs("g" + i, BASE + "growing", "1.0." + i);
          if (i % 2 == 0) {
            m.see(next, null);
          } else {
            m.register(new ManagerTestProxy(next), null);
          }
          m.see(cs("t" + i, BASE + "temp" + (i % 5), "1.0.0"), null);
          if (i > 3) {
            m.drop("t" + (i - 3));
          }
        }
      } finally {
        done.set(true);
      }
      return null;
    });
    for (int t = 0; t < THREADS - 1; t++) {
      tasks.add(() -> {
        int last = 0;
        do {
          // the latest version never goes backwards, and what was there stays there
          CodeSystem latest = m.get(BASE + "growing");
          assertNotNull(latest);
          assertTrue(latest.isFrozen());
          int patch = Integer.parseInt(latest.getVersion().substring(4));
          assertTrue(patch >= last, "the latest version went from 1.0." + last + " to " + latest.getVersion());
          last = patch;
          assertSame(stable, m.get(BASE + "stable"));
          assertSame(stable, m.get(BASE + "stable", "1.0"));
          assertTrue(m.exists(BASE + "growing", "1.0.0"));
          // the lists are whole: in order, nothing missing from the front, everything frozen
          List<CodeSystem> list = m.getForUrl(BASE + "growing");
          assertTrue(list.size() >= last + 1, "getForUrl has " + list.size() + " after seeing 1.0." + last);
          for (int i = 0; i < list.size(); i++) {
            assertEquals("1.0." + i, list.get(i).getVersion());
            assertTrue(list.get(i).isFrozen());
          }
          for (CodeSystem cs : m.getList()) {
            assertTrue(cs.isFrozen());
          }
          for (CanonicalResourceManager<CodeSystem>.CachedCanonicalResource<CodeSystem> e : m.entries()) {
            assertNotNull(e.getUrl());
          }
          m.keys();
          m.getVersionList(BASE + "temp1");
        } while (!done.get());
        return null;
      });
    }
    race(tasks);
    assertEquals("1.0." + versions, m.get(BASE + "growing").getVersion());
    assertEquals(List.of(), m.checkIntegrity());
  }

  @RepeatedTest(10)
  void aBatchAppearsAllAtOnce() throws Exception {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    final int batches = 60;
    final int size = 7;
    AtomicBoolean done = new AtomicBoolean();
    List<Callable<Void>> tasks = new ArrayList<>();
    tasks.add(() -> {
      try {
        for (int b = 0; b < batches; b++) {
          List<CanonicalResourceProxy> proxies = new ArrayList<>();
          List<CodeSystem> given = new ArrayList<>();
          for (int i = 0; i < size; i++) {
            CodeSystem cs = cs("b" + b + "-" + i, BASE + "batch" + b + "/" + i, "1.0.0");
            if (b % 2 == 0) {
              proxies.add(new ManagerTestProxy(cs));
            } else {
              given.add(cs);
            }
          }
          if (b % 2 == 0) {
            assertEquals(size, m.registerAll(proxies, null).size());
          } else {
            m.seeAll(given, null);
          }
        }
      } finally {
        done.set(true);
      }
      return null;
    });
    for (int t = 0; t < THREADS - 1; t++) {
      tasks.add(() -> {
        do {
          assertEquals(0, m.size() % size, "part of a batch was visible");
          for (int b = 0; b < batches; b++) {
            // once any of a batch is there, all of it is
            if (m.exists(BASE + "batch" + b + "/" + (size - 1))) {
              for (int i = 0; i < size; i++) {
                assertTrue(m.exists(BASE + "batch" + b + "/" + i), "batch " + b + " was there without " + i);
              }
            }
          }
        } while (!done.get());
        return null;
      });
    }
    race(tasks);
    assertEquals(batches * size, m.size());
    assertEquals(List.of(), m.checkIntegrity());
  }

  @RepeatedTest(10)
  void writersInSeveralThreadsLeaveWhatOneThreadWould() throws Exception {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    final int each = 120;
    List<Callable<Void>> tasks = new ArrayList<>();
    for (int t = 0; t < THREADS; t++) {
      int thread = t;
      tasks.add(() -> {
        for (int i = 0; i < each; i++) {
          // its own urls, a version of a url they all add to, and one resource every thread adds
          m.see(cs("own" + thread + "-" + i, BASE + "own" + thread + "/" + i, "1.0.0"), null);
          CodeSystem shared = cs("shared" + thread + "-" + i, BASE + "shared", (thread + 1) + "." + i + ".0");
          if (i % 2 == 0) {
            m.see(shared, null);
          } else {
            m.register(new ManagerTestProxy(shared), null);
          }
          m.see(cs("same", BASE + "same", "1.0.0"), null);
          m.see(cs("gone" + thread + "-" + i, BASE + "gone" + thread, "1.0." + i), null);
          m.drop("gone" + thread + "-" + i);
        }
        return null;
      });
    }
    race(tasks);
    assertEquals(List.of(), m.checkIntegrity());
    assertEquals(THREADS * each * 2 + 1, m.size());
    assertEquals(THREADS + "." + (each - 1) + ".0", m.get(BASE + "shared").getVersion());
    assertEquals(THREADS * each, m.getForUrl(BASE + "shared").size());
    assertEquals(1, m.getForUrl(BASE + "same").size());
    for (int t = 0; t < THREADS; t++) {
      assertNull(m.get(BASE + "gone" + t));
      assertEquals("1." + (each - 1) + ".0", m.get(BASE + "shared", "1." + (each - 1)).getVersion());
      for (int i = 0; i < each; i++) {
        assertNotNull(m.get(BASE + "own" + t + "/" + i));
      }
    }
  }

  @RepeatedTest(50)
  void whatIsBeingLoadedWhileTheManagerIsSealedComesOutFrozen() throws Exception {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    final int count = 40;
    for (int i = 0; i < count; i++) {
      m.register(new ManagerTestProxy(cs("a" + i, BASE + "a" + i, "1.0.0")), null);
    }
    Queue<CodeSystem> afterSeal = new ConcurrentLinkedQueue<>();
    AtomicBoolean sealed = new AtomicBoolean();
    List<Callable<Void>> tasks = new ArrayList<>();
    for (int t = 0; t < THREADS - 1; t++) {
      int thread = t;
      tasks.add(() -> {
        for (int i = 0; i < count; i++) {
          boolean wasSealed = sealed.get();
          CodeSystem cs = m.get(BASE + "a" + ((i + thread * 5) % count));
          if (wasSealed) {
            afterSeal.add(cs); // asked for after seal() had returned
          }
        }
        return null;
      });
    }
    tasks.add(() -> {
      m.seal();
      sealed.set(true);
      return null;
    });
    race(tasks);
    for (CodeSystem cs : afterSeal) {
      assertTrue(cs.isFrozen(), cs.getId() + " was handed out unfrozen after seal() returned");
    }
    // and once it's all over, everything is frozen, whenever it was loaded
    for (CodeSystem cs : m.getList()) {
      assertTrue(cs.isFrozen());
    }
  }

  @Test
  void aLoaderMayLookUpAnotherResource() throws Exception {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    CodeSystem a = cs("a1", BASE + "a", "1.0.0");
    CodeSystem b = cs("b1", BASE + "b", "1.0.0");
    m.register(new ManagerTestProxy(b), null);
    // loading a needs b, which is itself loaded on demand - while another thread keeps changing the manager
    m.register(new ManagerTestProxy(a, () -> {
      a.setTitle(m.get(BASE + "b").getId());
      return a;
    }), null);
    AtomicBoolean done = new AtomicBoolean();
    List<Callable<Void>> tasks = new ArrayList<>();
    tasks.add(() -> {
      try {
        for (int i = 0; i < 200; i++) {
          assertEquals("b1", m.get(BASE + "a").getTitle());
        }
      } finally {
        done.set(true);
      }
      return null;
    });
    tasks.add(() -> {
      int i = 0;
      do {
        m.see(cs("w" + i, BASE + "w" + (i % 10), "1.0." + i), null);
        i++;
      } while (!done.get());
      return null;
    });
    race(tasks);
  }

  @Test
  void aLoaderThatFailsInOneThreadDoesNotStopAnother() throws Exception {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    CodeSystem a = cs("a1", BASE + "a", "1.0.0");
    AtomicBoolean fail = new AtomicBoolean(true);
    m.register(new ManagerTestProxy(a, () -> {
      if (fail.get()) {
        throw new FHIRException("can't read it");
      }
      return a;
    }), null);
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try {
      Future<?> failed = pool.submit(() -> assertThrows(FHIRException.class, () -> m.get(BASE + "a")));
      failed.get(20, TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }
    // nothing was left locked by the thread that failed
    m.see(cs("b1", BASE + "b", "1.0.0"), null);
    fail.set(false);
    assertSame(a, m.get(BASE + "a"));
  }

  @RepeatedTest(10)
  void unloadingWhileOthersReadIsSafe() throws Exception {
    CanonicalResourceManager<CodeSystem> m = new CanonicalResourceManager<>(false);
    m.seal();
    final int count = 40;
    for (int i = 0; i < count; i++) {
      m.register(new ManagerTestProxy(cs("a" + i, BASE + "a" + i, "1.0.0")), null);
    }
    List<Callable<Void>> tasks = new ArrayList<>();
    tasks.add(() -> {
      m.unload();
      return null;
    });
    for (int t = 0; t < THREADS - 1; t++) {
      tasks.add(() -> {
        // a reader either gets a resource whole, or finds that it has gone: nothing in between
        for (int round = 0; round < 20; round++) {
          for (int i = 0; i < count; i++) {
            CodeSystem cs = m.get(BASE + "a" + i);
            if (cs != null) {
              assertEquals("a" + i, cs.getId());
              assertTrue(cs.isFrozen());
            }
          }
          for (CodeSystem cs : m.getList()) {
            assertTrue(cs.isFrozen());
          }
        }
        return null;
      });
    }
    race(tasks);
    assertEquals(0, m.size());
    assertNull(m.get(BASE + "a0"));
    assertEquals(List.of(), m.checkIntegrity());
  }
}
