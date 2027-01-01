package org.hl7.fhir.standalone.server;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.Parameters;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.lang.management.MemoryUsage;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Which contexts the cache keeps, and when it closes them. The contexts are mocks: ServerContextTests has the real ones
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ServerContextCacheTests {

  private final AtomicLong now = new AtomicLong();
  private final AtomicLong heap = new AtomicLong(); // in use after the last collection, out of 1000
  private final AtomicInteger made = new AtomicInteger(); // including the ones that were copied
  private final AtomicInteger copied = new AtomicInteger();
  private ServerPackageManager packages;
  private ServerBaseContext base;
  private ServerContextCache cache;

  @BeforeEach
  void setUp() throws Exception {
    packages = mock(ServerPackageManager.class);
    base = mock(ServerBaseContext.class);
    when(base.getPackages()).thenReturn(packages);
    when(base.getFHIRVersion()).thenReturn("5.0.0");
    when(base.createWorkerContext(any(), any())).thenAnswer(i -> context());
    cache = cache(100, Duration.ZERO);
  }

  private ServerContextCache cache(int max, Duration wait) {
    return new ServerContextCache(max, wait, new HeapMonitor(0.75, () -> new MemoryUsage(0, heap.get(), 1000, 1000)),
      Duration.ofMinutes(10), Duration.ofHours(1), now::get);
  }

  private ServerWorkerContext context() throws Exception {
    made.incrementAndGet();
    ServerWorkerContext res = mock(ServerWorkerContext.class);
    AtomicBoolean closed = new AtomicBoolean();
    doAnswer(i -> {
      assertFalse(closed.getAndSet(true), "closed twice");
      return null;
    }).when(res).close();
    when(res.isClosed()).thenAnswer(i -> closed.get());
    when(res.copyWithSettings(any())).thenAnswer(i -> {
      assertFalse(closed.get(), "copied after it was closed");
      copied.incrementAndGet();
      return context();
    });
    return res;
  }

  private void pass(Duration time) {
    now.addAndGet(time.toNanos());
  }

  private ServerWorkerContext use(String id, int times) throws Exception {
    ServerWorkerContext res = null;
    for (int i = 0; i < times; i++) {
      try (ServerContextCache.Lease lease = cache.acquire(base, List.of(id))) {
        res = lease.getContext();
      }
    }
    return res;
  }

  private List<String> open() {
    return cache.getStatus().stream().map(s -> s.packages().get(0)).toList();
  }

  @Test
  void theSamePackagesGetTheSameContext() throws Exception {
    ServerContextCache.Lease l1 = cache.acquire(base, List.of("a.a#1.0.0", "b.b#1.0.0"));
    ServerContextCache.Lease l2 = cache.acquire(base, List.of("b.b#1.0.0", "a.a#1.0.0", "a.a#1.0.0"));
    assertSame(l1.getContext(), l2.getContext());
    assertNotSame(l1.getContext(), use("a.a#1.0.0", 1));
    assertEquals(2, made.get());
    assertEquals(2, cache.getStatus().get(0).leases());
    l1.close();
    l1.close(); // nothing happens
    assertEquals(1, cache.getStatus().get(0).leases());
    assertThrows(IllegalStateException.class, l1::getContext);
    assertFalse(l2.getContext().isClosed());
    l2.close();
  }

  @Test
  void theLeastUsedAreClosedWhenMemoryIsShort() throws Exception {
    ServerWorkerContext a = use("a.a#1.0.0", 5);
    ServerWorkerContext b = use("b.b#1.0.0", 1);
    ServerWorkerContext c = use("c.c#1.0.0", 3);
    ServerWorkerContext d = use("d.d#1.0.0", 2);
    assertEquals(List.of("a.a#1.0.0", "c.c#1.0.0", "d.d#1.0.0", "b.b#1.0.0"), open());
    verify(packages, never()).unloadUnused();

    heap.set(800);
    use("a.a#1.0.0", 1);
    assertTrue(b.isClosed());
    assertEquals(List.of("a.a#1.0.0", "c.c#1.0.0", "d.d#1.0.0"), open());
    verify(packages).unloadUnused();
    use("a.a#1.0.0", 3); // there hasn't been another collection, so it isn't known whether that was enough
    assertFalse(d.isClosed());
    heap.set(790); // it wasn't
    use("a.a#1.0.0", 1);
    assertTrue(d.isClosed());
    heap.set(700);
    use("a.a#1.0.0", 1);
    assertFalse(a.isClosed());
    assertFalse(c.isClosed());
    assertNotSame(b, use("b.b#1.0.0", 1)); // made again
  }

  @Test
  void whatWasPopularOnceGivesWayToWhatIsUsedNow() throws Exception {
    ServerWorkerContext a = use("a.a#1.0.0", 10);
    pass(Duration.ofMinutes(50)); // 5 half lives: 10 uses are worth 0.3
    ServerWorkerContext b = use("b.b#1.0.0", 1);
    heap.set(800);
    use("b.b#1.0.0", 1);
    assertTrue(a.isClosed());
    assertFalse(b.isClosed());
  }

  @Test
  void aContextInUseIsNotClosedUntilItIsReleased() throws Exception {
    ServerContextCache.Lease lease = cache.acquire(base, List.of("a.a#1.0.0"));
    ServerWorkerContext a = lease.getContext();
    heap.set(800);
    ServerContextCache.Lease again = cache.acquire(base, List.of("a.a#1.0.0"));
    lease.close();
    assertFalse(a.isClosed());
    again.close();
    assertTrue(a.isClosed());
    assertTrue(open().isEmpty());
  }

  @Test
  void whatIsOwedIsForgottenWhenThereIsMemoryAgain() throws Exception {
    ServerContextCache.Lease lease = cache.acquire(base, List.of("a.a#1.0.0"));
    ServerWorkerContext a = lease.getContext();
    heap.set(800);
    cache.acquire(base, List.of("a.a#1.0.0")).close();
    heap.set(500);
    lease.close();
    assertFalse(a.isClosed());
  }

  @Test
  void whatIsNotAskedForByExactVersionIsMadeAgainInTime() throws Exception {
    ServerWorkerContext exact = use("a.a#1.0.0", 1);
    for (String id : List.of("a.a", "a.a#1.0.x", "a.a#current", "a.a#dev")) {
      ServerWorkerContext first = use(id, 1);
      pass(Duration.ofMinutes(59));
      ServerContextCache.Lease lease = cache.acquire(base, List.of(id));
      assertSame(first, lease.getContext());
      pass(Duration.ofMinutes(2));
      ServerWorkerContext second = use(id, 1);
      assertNotSame(first, second, id);
      assertFalse(first.isClosed()); // it's still in use
      lease.close();
      assertTrue(first.isClosed());
      assertSame(second, use(id, 1));
    }
    assertSame(exact, use("a.a#1.0.0", 1));
  }

  @Test
  void aFailureIsNotKept() throws Exception {
    when(base.createWorkerContext(any(), any())).thenThrow(new IOException("no")).thenAnswer(i -> context());
    assertThrows(IOException.class, () -> use("a.a#1.0.0", 1));
    assertTrue(open().isEmpty());
    assertNotNull(use("a.a#1.0.0", 1));
  }

  @Test
  void threadsWaitForAContextThatIsBeingMade() throws Exception {
    for (boolean works : new boolean[] { true, false }) {
      made.set(0);
      CountDownLatch making = new CountDownLatch(1);
      CountDownLatch carryOn = new CountDownLatch(1);
      ServerBaseContext slow = mock(ServerBaseContext.class);
      when(slow.getPackages()).thenReturn(packages);
      when(slow.createWorkerContext(any(), any())).thenAnswer(i -> {
        making.countDown();
        carryOn.await();
        if (!works) {
          throw new FHIRException("no such package");
        }
        return context();
      });
      ExecutorService pool = Executors.newFixedThreadPool(4);
      try {
        List<Future<ServerContextCache.Lease>> results = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
          results.add(pool.submit(() -> cache.acquire(slow, List.of("a.a#1.0.0"))));
        }
        assertTrue(making.await(10, TimeUnit.SECONDS));
        // the others aren't held up
        assertNotNull(use("b.b#1.0.0", 1));
        while (cache.getStatus().stream().noneMatch(s -> s.leases() == 4)) {
          Thread.sleep(5);
        }
        carryOn.countDown();
        for (Future<ServerContextCache.Lease> f : results) {
          if (works) {
            assertSame(results.get(0).get().getContext(), f.get().getContext());
          } else {
            Exception e = assertThrows(Exception.class, f::get);
            assertTrue(e.getCause().getMessage().contains("no such package"));
          }
        }
        verify(slow).createWorkerContext(any(), any()); // once
        if (works) {
          // or the next time round, it's these leases that are counted, and it doesn't wait for the threads
          for (Future<ServerContextCache.Lease> f : results) {
            f.get().close();
          }
        }
      } finally {
        carryOn.countDown();
        pool.shutdownNow();
      }
    }
  }

  @Test
  void closingTheCacheClosesTheContextsAsTheyAreReleased() throws Exception {
    ServerWorkerContext a = use("a.a#1.0.0", 1);
    ServerContextCache.Lease lease = cache.acquire(base, List.of("b.b#1.0.0"));
    ServerWorkerContext b = lease.getContext();
    cache.close();
    assertTrue(a.isClosed());
    assertFalse(b.isClosed());
    assertThrows(IllegalStateException.class, () -> use("a.a#1.0.0", 1));
    lease.close();
    assertTrue(b.isClosed());
    cache.close();
  }

  @Test
  void noContextIsClosedWhileAThreadIsUsingIt() throws Exception {
    Collection<ServerWorkerContext> seen = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Future<?>> results = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
        int n = i;
        results.add(pool.submit(() -> {
          for (int j = 0; j < 300; j++) {
            heap.set(760 + (n * 31 + j) % 200); // always short, and always a new measurement
            try (ServerContextCache.Lease lease = cache.acquire(base, List.of("p.p" + (n + j) % 6 + "#1.0.0"))) {
              seen.add(lease.getContext());
              assertFalse(lease.getContext().isClosed());
              Thread.yield();
              assertFalse(lease.getContext().isClosed());
            }
          }
          return null;
        }));
      }
      for (Future<?> f : results) {
        f.get();
      }
    } finally {
      pool.shutdownNow();
    }
    cache.close();
    assertEquals(made.get(), seen.size());
    for (ServerWorkerContext c : seen) {
      assertTrue(c.isClosed());
    }
  }

  // ---- settings ---------------------------------------------------------------------------------------------------

  private static ServerContextSettings language(String tag) {
    return new ServerContextSettings(Locale.forLanguageTag(tag), null);
  }

  private ServerWorkerContext use(String id, ServerContextSettings settings) throws Exception {
    try (ServerContextCache.Lease lease = cache.acquire(base, List.of(id), settings)) {
      return lease.getContext();
    }
  }

  @Test
  void differentSettingsGetACopyOfAContextWithTheSamePackages() throws Exception {
    ServerWorkerContext german = use("a.a#1.0.0", language("de"));
    assertEquals(0, copied.get()); // there was nothing to copy
    ServerWorkerContext french = use("a.a#1.0.0", language("fr"));
    ServerWorkerContext plain = use("a.a#1.0.0", ServerContextSettings.NONE);
    assertEquals(2, copied.get());
    assertEquals(3, Set.of(german, french, plain).size());
    use("b.b#1.0.0", language("de"));
    assertEquals(2, copied.get());
    assertSame(german, use("a.a#1.0.0", language("de")));
    assertSame(plain, use("a.a#1.0.0", 1));
    assertEquals(4, made.get());
    assertTrue(cache.getStatus().stream().allMatch(s -> s.leases() == 0));
  }

  @Test
  void settingsAreTheSameIfTheirContentIs() {
    ServerContextSettings s1 = new ServerContextSettings(Locale.FRANCE, parameters("x"));
    assertEquals(s1, new ServerContextSettings(Locale.FRANCE, parameters("x")));
    assertEquals(s1.hashCode(), new ServerContextSettings(Locale.FRANCE, parameters("x")).hashCode());
    assertNotEquals(s1, new ServerContextSettings(Locale.FRANCE, parameters("y")));
    assertNotEquals(s1, new ServerContextSettings(Locale.FRENCH, parameters("x")));
    assertNotEquals(s1, new ServerContextSettings(Locale.FRANCE, null));
    assertEquals(ServerContextSettings.NONE, new ServerContextSettings(null, new Parameters()));
    Parameters p = parameters("x");
    ServerContextSettings s2 = new ServerContextSettings(Locale.FRANCE, p);
    p.addParameter("another", "one"); // it has its own copy
    assertEquals(s1, s2);
  }

  private static Parameters parameters(String value) {
    Parameters res = new Parameters();
    res.addParameter("name", value);
    return res;
  }

  @Test
  void aCopyIsAsOldAsWhatItWasCopiedFrom() throws Exception {
    use("a.a#current", 1);
    pass(Duration.ofMinutes(40));
    ServerWorkerContext german = use("a.a#current", language("de"));
    assertEquals(1, copied.get());
    pass(Duration.ofMinutes(25)); // it's 25 minutes old, but what's in it is 65 minutes old
    assertNotSame(german, use("a.a#current", language("de")));
    assertEquals(1, copied.get()); // the first one is out of date too, so that isn't copied
  }

  // ---- the limit --------------------------------------------------------------------------------------------------

  @Test
  void theLeastUsedMakesWayAtTheLimit() throws Exception {
    cache = cache(2, Duration.ZERO);
    ServerWorkerContext a = use("a.a#1.0.0", 3);
    ServerWorkerContext b = use("b.b#1.0.0", 1);
    ServerWorkerContext c = use("c.c#1.0.0", 1);
    assertFalse(a.isClosed());
    assertTrue(b.isClosed());
    use("a.a#1.0.0", language("de")); // these count too
    assertTrue(c.isClosed());
    assertFalse(a.isClosed());
    assertEquals(2, open().size());
  }

  @Test
  void aLimitOfOneIsEnough() throws Exception {
    cache = cache(1, Duration.ZERO);
    for (int i = 0; i < 3; i++) {
      use("a.a#1.0.0", language("de"));
      use("a.a#1.0.0", language("fr"));
      assertEquals(1, open().size());
    }
    assertEquals(6, made.get());
  }

  @Test
  void whenTheyAreAllInUseItSaysItIsBusy() throws Exception {
    cache = cache(1, Duration.ofMillis(50));
    ServerContextCache.Lease lease = cache.acquire(base, List.of("a.a#1.0.0"));
    assertThrows(ServerContextCache.BusyException.class, () -> use("b.b#1.0.0", 1));
    assertSame(lease.getContext(), use("a.a#1.0.0", 1)); // there's always room for another user of the same one
    lease.close();
    assertNotNull(use("b.b#1.0.0", 1));
  }

  @Test
  void aContextThatIsDroppedCountsUntilItIsReleased() throws Exception {
    cache = cache(1, Duration.ofMillis(20));
    ServerContextCache.Lease lease = cache.acquire(base, List.of("a.a#current"));
    pass(Duration.ofHours(2));
    assertThrows(ServerContextCache.BusyException.class, () -> use("a.a#current", 1));
    lease.close();
    assertNotNull(use("a.a#current", 1));
  }

  @Test
  void aFailureDoesNotTakeUpRoom() throws Exception {
    cache = cache(1, Duration.ZERO);
    when(base.createWorkerContext(any(), any())).thenThrow(new IOException("no")).thenThrow(new IOException("no")).thenAnswer(i -> context());
    assertThrows(IOException.class, () -> use("a.a#1.0.0", 1));
    assertThrows(IOException.class, () -> use("b.b#1.0.0", 1));
    assertNotNull(use("c.c#1.0.0", 1));
  }

  @Test
  void aThreadWaitsForRoom() throws Exception {
    cache = cache(1, Duration.ofSeconds(30));
    ServerContextCache.Lease lease = cache.acquire(base, List.of("a.a#1.0.0"));
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<ServerWorkerContext> next = pool.submit(() -> use("b.b#1.0.0", 1));
      assertThrows(java.util.concurrent.TimeoutException.class, () -> next.get(50, TimeUnit.MILLISECONDS));
      ServerWorkerContext a = lease.getContext();
      lease.close();
      assertNotNull(next.get(10, TimeUnit.SECONDS));
      assertTrue(a.isClosed());

      lease = cache.acquire(base, List.of("a.a#1.0.0"));
      Future<ServerWorkerContext> never = pool.submit(() -> use("b.b#1.0.0", 1));
      assertThrows(java.util.concurrent.TimeoutException.class, () -> never.get(50, TimeUnit.MILLISECONDS));
      cache.close(); // it doesn't go on waiting
      assertThrows(java.util.concurrent.ExecutionException.class, () -> never.get(10, TimeUnit.SECONDS));
      lease.close();
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void thereAreNeverMoreThanTheLimit() throws Exception {
    cache = cache(3, Duration.ofSeconds(30));
    AtomicInteger open = new AtomicInteger();
    AtomicInteger most = new AtomicInteger();
    when(base.createWorkerContext(any(), any())).thenAnswer(i -> counted(open, most));
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Future<?>> results = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
        int n = i;
        results.add(pool.submit(() -> {
          for (int j = 0; j < 200; j++) {
            try (ServerContextCache.Lease lease = cache.acquire(base, List.of("p.p" + (n + j) % 5 + "#1.0.0"), (n * j) % 3 == 0 ? language("de") : ServerContextSettings.NONE)) {
              assertFalse(lease.getContext().isClosed());
              Thread.yield();
              assertFalse(lease.getContext().isClosed());
            }
          }
          return null;
        }));
      }
      for (Future<?> f : results) {
        f.get();
      }
    } finally {
      pool.shutdownNow();
    }
    // one that makes way is closed just after the lock is let go of, so each thread can have one that's on its way out
    assertTrue(most.get() <= 3 + 8, "there were " + most.get());
    assertTrue(cache.getStatus().size() <= 3);
    cache.close();
    assertEquals(0, open.get());
  }

  private ServerWorkerContext counted(AtomicInteger open, AtomicInteger most) throws Exception {
    most.accumulateAndGet(open.incrementAndGet(), Math::max);
    ServerWorkerContext res = mock(ServerWorkerContext.class);
    AtomicBoolean closed = new AtomicBoolean();
    doAnswer(i -> {
      assertFalse(closed.getAndSet(true), "closed twice");
      open.decrementAndGet();
      return null;
    }).when(res).close();
    when(res.isClosed()).thenAnswer(i -> closed.get());
    when(res.copyWithSettings(any())).thenAnswer(i -> counted(open, most));
    return res;
  }

  @Test
  void theHeapMonitorReadsARealHeap() {
    HeapMonitor monitor = new HeapMonitor(0.99);
    System.gc();
    assertEquals(HeapMonitor.Reading.OK, monitor.read());
    assertThrows(IllegalArgumentException.class, () -> new HeapMonitor(75));
  }
}
