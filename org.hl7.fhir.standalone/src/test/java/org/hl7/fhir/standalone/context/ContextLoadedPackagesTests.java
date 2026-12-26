package org.hl7.fhir.standalone.context;

import org.hl7.fhir.services.xver.XVerExtensionManager;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
}
