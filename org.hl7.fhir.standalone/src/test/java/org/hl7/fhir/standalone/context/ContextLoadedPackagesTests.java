package org.hl7.fhir.standalone.context;

import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The list of loaded packages that a context hands out is a copy that can't be changed, and what a context otherwise
 * makes on first use is there once it's sealed, the same for every thread
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ContextLoadedPackagesTests {

  private SimpleWorkerContext context;

  @BeforeEach
  void setUp() throws Exception {
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
    context = new SimpleWorkerContext(TestingUtilities.getWorkerContext(pcm.loadPackage("hl7.fhir.r5.core", "5.0.0")));
  }

  @Test
  void theLoadedPackagesHandedOutCannotBeChanged() {
    List<String> loaded = context.getLoadedPackages();
    assertFalse(loaded.isEmpty());
    assertThrows(UnsupportedOperationException.class, () -> loaded.add("other.package#1.0.0"));
    assertThrows(UnsupportedOperationException.class, () -> loaded.clear());
    assertFalse(context.hasPackage("other.package#1.0.0"));
    assertFalse(context.hasPackage("other.package", null));
    for (String p : loaded) {
      assertTrue(context.hasPackage(p));
      assertTrue(context.hasPackage(p.substring(0, p.indexOf("#")), null));
      assertTrue(context.hasPackage(p.substring(0, p.indexOf("#")), p.substring(p.indexOf("#") + 1)));
    }
    assertEquals(loaded, context.getLoadedPackages());
  }

  @Test
  void aCopyOfTheContextHasTheLoadedPackages() throws Exception {
    assertEquals(context.getLoadedPackages(), new SimpleWorkerContext(context).getLoadedPackages());
  }

  // what's in the test package isn't wanted (and it's too old to read): only that the package is loaded
  private int load(NpmPackage npm) throws Exception {
    return context.loadFromPackageInt(npm, null, java.util.Set.of("NoSuchType"), false);
  }

  @Test
  void aThreadThatWantsAPackageThatIsBeingLoadedWaitsForIt() throws Exception {
    NpmPackage npm = NpmPackage.fromPackage(TestingUtilities.loadTestResourceStream("npm", "test.format.new.tgz"));
    String id = npm.id() + "#" + npm.version();
    CountDownLatch loading = new CountDownLatch(1);
    CountDownLatch carryOn = new CountDownLatch(1);
    AtomicInteger loads = new AtomicInteger();
    AtomicBoolean loadedForTheLoader = new AtomicBoolean();
    // the tracker is told while the package is being loaded: it holds the loading thread there
    context.setPackageTracker((pid, version) -> {
      loads.incrementAndGet();
      loadedForTheLoader.set(context.getLoadedPackages().contains(id) && context.hasPackage(id));
      loading.countDown();
      try {
        carryOn.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    });
    context.seal();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<Integer> first = pool.submit(() -> load(npm));
      assertTrue(loading.await(30, TimeUnit.SECONDS));
      // to the thread that is loading it, it's loaded, as it always was. To anyone else, not yet
      assertTrue(loadedForTheLoader.get());
      assertFalse(context.getLoadedPackages().contains(id));
      assertFalse(context.hasPackage(id));
      Future<Integer> second = pool.submit(() -> load(npm));
      assertThrows(TimeoutException.class, () -> second.get(500, TimeUnit.MILLISECONDS));
      carryOn.countDown();
      first.get(30, TimeUnit.SECONDS);
      // the one that waited has nothing to do, and finds the package there
      assertEquals(0, second.get(30, TimeUnit.SECONDS));
      assertEquals(1, loads.get());
      assertTrue(context.getLoadedPackages().contains(id));
      assertTrue(context.hasPackage(id));
      assertEquals(0, load(npm));
    } finally {
      carryOn.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  void aPackageThatFailsToLoadStillCountsAsLoaded() throws Exception {
    NpmPackage npm = NpmPackage.fromPackage(TestingUtilities.loadTestResourceStream("npm", "test.format.new.tgz"));
    String id = npm.id() + "#" + npm.version();
    context.setPackageTracker((pid, version) -> {
      throw new IllegalStateException("no");
    });
    assertThrows(IllegalStateException.class, () -> load(npm));
    // no one is left waiting for it, and it isn't loaded a second time
    assertTrue(context.hasPackage(id));
    assertEquals(0, load(npm));
    assertFalse(context.markPackageLoaded(id));
    assertTrue(context.markPackageLoaded("other.package#1.0.0"));
    assertTrue(context.hasPackage("other.package#1.0.0"));
  }

  @Test
  void everyThreadGetsTheSameCrossVersionManagerOnceSealed() throws Exception {
    context.seal();
    int threads = 8;
    CyclicBarrier start = new CyclicBarrier(threads);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<XVerExtensionManager>> results = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        results.add(pool.submit(() -> {
          start.await();
          return context.getXVer();
        }));
      }
      XVerExtensionManager first = results.get(0).get();
      assertNotNull(first);
      for (Future<XVerExtensionManager> f : results) {
        assertSame(first, f.get());
      }
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void theLocaleCannotBeChangedOnceSealed() throws Exception {
    context.setLocale(Locale.GERMAN);
    context.setLocale(Locale.FRENCH); // any number of times before it's sealed
    context.seal();
    context.setLocale(Locale.FRENCH); // what it already is: nothing happens
    assertEquals(Locale.FRENCH, context.getLocale());
    assertThrows(IllegalStateException.class, () -> context.setLocale(Locale.GERMAN));
    assertThrows(IllegalStateException.class, () -> context.setLocale(null));
    assertEquals(Locale.FRENCH, context.getLocale());
    // a copy isn't sealed, and has its own locale
    SimpleWorkerContext copy = new SimpleWorkerContext(context);
    copy.setLocale(Locale.GERMAN);
    assertEquals(Locale.GERMAN, copy.getLocale());
    assertEquals(Locale.FRENCH, context.getLocale());
  }

  @Test
  void theConfigurationCannotBeChangedOnceSealed() throws Exception {
    // any of it, any number of times, while the context is being set up
    context.setAllowLoadingDuplicates(true);
    context.setExpandCodesLimit(500);
    context.setCachingAllowed(false);
    context.setCachingAllowed(true);
    context.setForPublication(true);
    context.setProgress(false);
    context.setAllowLazyLoading(true);
    context.setLogger(context.getLogger());
    context.setUcumService(context.getUcumService());
    context.seal();
    assertThrows(IllegalStateException.class, () -> context.setAllowLoadingDuplicates(false));
    assertThrows(IllegalStateException.class, () -> context.setExpandCodesLimit(10));
    assertThrows(IllegalStateException.class, () -> context.setCachingAllowed(false));
    assertThrows(IllegalStateException.class, () -> context.setForPublication(false));
    assertThrows(IllegalStateException.class, () -> context.setCanRunWithoutTerminology(true));
    assertThrows(IllegalStateException.class, () -> context.setTlogging(false));
    assertThrows(IllegalStateException.class, () -> context.setName("other"));
    assertThrows(IllegalStateException.class, () -> context.setLogger(context.getLogger()));
    assertThrows(IllegalStateException.class, () -> context.setUcumService(null));
    assertThrows(IllegalStateException.class, () -> context.setLocator(null));
    assertThrows(IllegalStateException.class, () -> context.setPackageTracker(null));
    assertThrows(IllegalStateException.class, () -> context.setProgress(true));
    assertThrows(IllegalStateException.class, () -> context.setClock(null));
    assertThrows(IllegalStateException.class, () -> context.setCanNoTS(true));
    assertThrows(IllegalStateException.class, () -> context.setPackageManager(null));
    assertThrows(IllegalStateException.class, () -> context.setAllowLazyLoading(false));
    assertThrows(IllegalStateException.class, () -> context.setLoaderFactory(null));
    assertThrows(IllegalStateException.class, () -> context.setValidatorFactory(null));
    assertThrows(IllegalStateException.class, () -> context.initTxCache((String) null));
    // nothing was changed
    assertTrue(context.isAllowLoadingDuplicates());
    assertTrue(context.isCachingAllowed());
    assertTrue(context.isForPublication());
    // a copy isn't sealed, and is configured on its own
    SimpleWorkerContext copy = new SimpleWorkerContext(context);
    copy.setAllowLoadingDuplicates(false);
    assertFalse(copy.isAllowLoadingDuplicates());
    assertTrue(context.isAllowLoadingDuplicates());
  }

  @Test
  void theMessagesAreLoadedWhenSealed() throws Exception {
    context.setLocale(Locale.GERMAN);
    context.seal();
    int threads = 8;
    CyclicBarrier start = new CyclicBarrier(threads);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<String>> results = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        results.add(pool.submit(() -> {
          start.await();
          return context.formatMessagePlural(2, org.hl7.fhir.utilities.i18n.I18nConstants.QUESTIONNAIRE_QR_ITEM_BADOPTION_CS, "a", "b");
        }));
      }
      String first = results.get(0).get();
      assertNotNull(first);
      for (Future<String> f : results) {
        assertEquals(first, f.get());
      }
    } finally {
      pool.shutdownNow();
    }
  }
}
