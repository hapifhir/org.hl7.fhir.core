package org.hl7.fhir.standalone.context;

import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The binaries of a context: they can be read from any thread, the names that are handed out are a copy that doesn't
 * change, and a folder of them can only be loaded while the context is being set up
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ContextBinariesTests {

  private SimpleWorkerContext context;

  @BeforeEach
  void setUp() throws Exception {
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
    context = new SimpleWorkerContext(TestingUtilities.getWorkerContext(pcm.loadPackage("hl7.fhir.r5.core", "5.0.0")));
  }

  private static Path folderWith(Path dir, String... names) throws Exception {
    for (String n : names) {
      Files.write(dir.resolve(n), ("content of " + n).getBytes(StandardCharsets.UTF_8));
    }
    return dir;
  }

  @Test
  void aFolderOfBinariesIsLoadedAndRead(@TempDir Path dir) throws Exception {
    assertFalse(context.hasBinaryKey("test-binary-1.txt"));
    assertNull(context.getBinaryForKey("test-binary-1.txt"));
    context.loadBinariesFromFolder(folderWith(dir, "test-binary-1.txt", "test-binary-2.txt").toString());
    assertTrue(context.hasBinaryKey("test-binary-1.txt"));
    assertTrue(context.getBinaryKeysAsSet().contains("test-binary-2.txt"));
    assertEquals("content of test-binary-1.txt", new String(context.getBinaryForKey("test-binary-1.txt"), StandardCharsets.UTF_8));
    // a copy of the context has them too
    SimpleWorkerContext copy = new SimpleWorkerContext(context);
    assertEquals("content of test-binary-2.txt", new String(copy.getBinaryForKey("test-binary-2.txt"), StandardCharsets.UTF_8));
  }

  @Test
  void theNamesHandedOutAreACopyThatDoesNotChange(@TempDir Path dir) throws Exception {
    Set<String> before = context.getBinaryKeysAsSet();
    int size = before.size();
    assertThrows(UnsupportedOperationException.class, () -> before.add("other"));
    assertThrows(UnsupportedOperationException.class, () -> before.clear());
    context.loadBinariesFromFolder(folderWith(dir, "test-binary-3.txt").toString());
    assertEquals(size, before.size());
    assertFalse(before.contains("test-binary-3.txt"));
    assertEquals(size + 1, context.getBinaryKeysAsSet().size());
  }

  @Test
  void aFolderCannotBeLoadedOnceTheContextIsSealed(@TempDir Path dir) throws Exception {
    context.loadBinariesFromFolder(folderWith(dir, "test-binary-4.txt").toString());
    context.seal();
    Path other = Files.createDirectory(dir.resolve("more"));
    folderWith(other, "test-binary-5.txt");
    assertThrows(IllegalStateException.class, () -> context.loadBinariesFromFolder(other.toString()));
    assertFalse(context.hasBinaryKey("test-binary-5.txt"));
    // what was loaded before is still there to read
    assertEquals("content of test-binary-4.txt", new String(context.getBinaryForKey("test-binary-4.txt"), StandardCharsets.UTF_8));
    assertTrue(context.getBinaryKeysAsSet().contains("test-binary-4.txt"));
  }

  @Test
  void binariesAreReadWhileTheyAreBeingAdded(@TempDir Path dir) throws Exception {
    int threads = 6;
    List<Path> folders = new ArrayList<>();
    for (int i = 0; i < 40; i++) {
      Path f = Files.createDirectory(dir.resolve("f" + i));
      folders.add(folderWith(f, "concurrent-" + i + "-a.txt", "concurrent-" + i + "-b.txt"));
    }
    context.loadBinariesFromFolder(folderWith(Files.createDirectory(dir.resolve("first")), "always.txt").toString());
    ExecutorService pool = Executors.newFixedThreadPool(threads + 1);
    try {
      CyclicBarrier start = new CyclicBarrier(threads + 1);
      List<Future<?>> readers = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        readers.add(pool.submit(() -> {
          start.await();
          for (int i = 0; i < 2000; i++) {
            assertTrue(context.hasBinaryKey("always.txt"));
            assertEquals("content of always.txt", new String(context.getBinaryForKey("always.txt"), StandardCharsets.UTF_8));
            for (String k : context.getBinaryKeysAsSet()) { // would throw if the set changed while it's walked
              assertNotNull(k);
            }
          }
          return null;
        }));
      }
      Future<?> writer = pool.submit(() -> {
        start.await();
        for (Path f : folders) {
          context.loadBinariesFromFolder(f.toString());
        }
        return null;
      });
      writer.get(50, TimeUnit.SECONDS);
      for (Future<?> f : readers) {
        f.get(50, TimeUnit.SECONDS);
      }
    } finally {
      pool.shutdownNow();
    }
    assertTrue(context.hasBinaryKey("concurrent-39-b.txt"));
  }
}
