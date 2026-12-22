package org.hl7.fhir.utilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The terminology logs (the IG publisher publishes the HTML one as qa-tx.html): whatever authenticates a request or a
 * session is masked, in the request and the response, and the HTML log escapes what it's given. A logger is shared
 * by all the threads using a client: ids are unique, an entry is a request with its own response, and
 * getLastId() is the calling thread's last request
 */
class ClientLoggerTests {

  private static final int THREADS = 16;
  private static final int REQUESTS = 50;
  private static final String HTML_ENTRY = "<hr/><a name=\"l";
  private static final String TEXT_ENTRY = "\r\n--- ";

  @TempDir
  Path dir;

  /** the loggers a test made: closed after it, or (on Windows) its files can't be deleted */
  private final List<BaseClientLogger> loggers = new ArrayList<>();

  private <T extends BaseClientLogger> T keep(T logger) {
    loggers.add(logger);
    return logger;
  }

  @AfterEach
  void closeLoggers() {
    for (BaseClientLogger logger : loggers) {
      logger.close();
    }
  }

  private static final List<String> REQUEST = List.of("Accept: application/fhir+json", "Authorization: Bearer s3cret-req",
      "Api-Key: s3cret-key", "Cookie: sid=s3cret-cookie");
  private static final List<String> RESPONSE = List.of("Content-Type: application/fhir+json",
      "Set-Cookie: sid=s3cret-set; HttpOnly", "WWW-Authenticate: Bearer realm=\"tx\"");

  @Test
  void theHtmlLogMasksSecretsAndEscapes() throws IOException {
    Path fn = dir.resolve("log.html");
    HTMLClientLogger logger = keep(new HTMLClientLogger(fn.toString()));
    String id = logger.logRequest("GET", "http://tx.example.org/r4/ValueSet?url=<x>&a=b", REQUEST, null);
    logger.logResponse(id, "200 <OK>", RESPONSE, null, 0);
    String log = read(fn);
    assertFalse(log.contains("s3cret"), log);
    assertTrue(log.contains("Authorization: xxxxxxxxxxxxxxxx"), log);
    assertTrue(log.contains("Set-Cookie: xxxxxxxxxxxxxxxx"), log);
    assertTrue(log.contains("Accept: application/fhir+json"), log);
    assertTrue(log.contains("WWW-Authenticate: Bearer realm="), log);
    // the request line and the outcome are escaped, like everything else
    assertFalse(log.contains("<x>"), log);
    assertFalse(log.contains("<OK>"), log);
    assertTrue(log.contains("url=&lt;x&gt;&amp;a=b"), log);
  }

  @Test
  void theTextLogMasksSecrets() throws IOException {
    Path fn = dir.resolve("log.txt");
    TextClientLogger logger = keep(new TextClientLogger(fn.toString()));
    String id = logger.logRequest("GET", "http://tx.example.org/r4/ValueSet?url=<x>&a=b", REQUEST, null);
    logger.logResponse(id, "200 OK", RESPONSE, null, 0);
    String log = read(fn);
    assertFalse(log.contains("s3cret"), log);
    assertTrue(log.contains("Cookie: xxxxxxxxxxxxxxxx"), log);
    assertTrue(log.contains("Set-Cookie: xxxxxxxxxxxxxxxx"), log);
    // a text log isn't escaped
    assertTrue(log.contains("url=<x>&a=b"), log);
    assertTrue(log.contains("WWW-Authenticate: Bearer realm=\"tx\""), log);
  }

  @Test
  void noHeadersIsFine() throws IOException {
    HTMLClientLogger logger = keep(new HTMLClientLogger(dir.resolve("log2.html").toString()));
    assertDoesNotThrow(() -> {
      String id = logger.logRequest("GET", "http://tx.example.org/r4/metadata", null, null);
      logger.logResponse(id, "200 OK", null, null, 0);
    });
  }

  @Test
  void noFileMeansNoIds() throws IOException {
    HTMLClientLogger logger = new HTMLClientLogger(null);
    String id = logger.logRequest("GET", "http://tx.example.org/r4/metadata", null, null);
    assertNull(id);
    assertNull(logger.getLastId());
    assertDoesNotThrow(() -> logger.logResponse(id, "200 OK", null, null, 0));
  }

  @Test
  void aRequestIsWrittenWithItsOwnResponse() throws Exception {
    Path fn = dir.resolve("order.html");
    HTMLClientLogger logger = keep(new HTMLClientLogger(fn.toString()));
    String first = logger.logRequest("GET", "http://tx.example.org/first", null, null);
    // (on another thread: a thread makes one request at a time)
    ExecutorService other = Executors.newSingleThreadExecutor();
    String second;
    try {
      second = other.submit(() -> logger.logRequest("GET", "http://tx.example.org/second", null, null)).get();
    } finally {
      other.shutdownNow();
    }
    assertEquals("1", first);
    assertEquals("2", second);
    assertEquals("", read(fn), "nothing is written until a request has an outcome");

    logger.logResponse(second, "200 second-done", null, null, 0);
    String log = read(fn);
    assertTrue(log.contains("/second"), log);
    assertFalse(log.contains("/first"), log);

    logger.logFailure(first, "SocketTimeoutException: first-failed", 1000);
    log = read(fn);
    // in the order they finished, each request directly followed by its own outcome
    assertInOrder(log, "name=\"l2\"", "/second", "second-done", "name=\"l1\"", "/first", "No Response", "first-failed");
  }

  @Test
  void aRequestWithNoOutcomeIsWrittenAtTheThreadsNextRequest() throws Exception {
    Path fn = dir.resolve("orphan.html");
    HTMLClientLogger logger = keep(new HTMLClientLogger(fn.toString()));
    logger.logRequest("GET", "http://tx.example.org/lost", null, null);
    // another thread's request that is waiting isn't this thread's business
    ExecutorService other = Executors.newSingleThreadExecutor();
    try {
      other.submit(() -> logger.logRequest("GET", "http://tx.example.org/theirs", null, null)).get();
    } finally {
      other.shutdownNow();
    }
    assertEquals("", read(fn), "nothing is written until a request is over");

    String next = logger.logRequest("GET", "http://tx.example.org/next", null, null);
    String log = read(fn);
    assertInOrder(log, "name=\"l1\"", "/lost", "No outcome was recorded");
    assertFalse(log.contains("/theirs"), log);
    assertFalse(log.contains("/next"), log);

    logger.logResponse(next, "200 next-done", null, null, 0);
    assertInOrder(read(fn), "/lost", "No outcome was recorded", "name=\"l3\"", "/next", "next-done");
  }

  @Test
  void theLastIdIsPerThread() throws Exception {
    HTMLClientLogger logger = keep(new HTMLClientLogger(dir.resolve("perthread.html").toString()));
    String mine = logger.logRequest("GET", "http://tx.example.org/mine", null, null);
    ExecutorService other = Executors.newSingleThreadExecutor();
    try {
      // another thread hasn't made a request: it has no last id, and clearing it doesn't touch this thread's
      assertNull(other.submit(logger::getLastId).get());
      String theirs = other.submit(() -> logger.logRequest("GET", "http://tx.example.org/theirs", null, null)).get();
      assertEquals(mine, logger.getLastId());
      assertEquals(theirs, other.submit(logger::getLastId).get());
      other.submit(logger::clearLastId).get();
      assertNull(other.submit(logger::getLastId).get());
      assertEquals(mine, logger.getLastId());
    } finally {
      other.shutdownNow();
    }
    logger.clearLastId();
    assertNull(logger.getLastId());
  }

  @Test
  void theHtmlLogIsThreadSafe() throws Exception {
    Path fn = dir.resolve("threads.html");
    checkThreadSafe(keep(new HTMLClientLogger(fn.toString())), fn, HTML_ENTRY, "\"");
  }

  @Test
  void theTextLogIsThreadSafe() throws Exception {
    Path fn = dir.resolve("threads.txt");
    checkThreadSafe(keep(new TextClientLogger(fn.toString())), fn, TEXT_ENTRY, " ");
  }

  /**
   * Many threads log requests and responses through one logger at the same time. Each request and response carries
   * the name of the thread's request (rN-M;) in its body
   *
   * @param entryStart what an entry in the file starts with (the id follows directly)
   * @param idEnd what follows the id
   */
  private void checkThreadSafe(ToolingClientLogger logger, Path fn, String entryStart, String idEnd) throws Exception {
    CyclicBarrier start = new CyclicBarrier(THREADS);
    ExecutorService pool = Executors.newFixedThreadPool(THREADS);
    List<Future<List<String>>> futures = new ArrayList<>();
    try {
      for (int t = 0; t < THREADS; t++) {
        final int thread = t;
        Callable<List<String>> task = () -> {
          List<String> ids = new ArrayList<>();
          start.await(30, TimeUnit.SECONDS);
          for (int i = 0; i < REQUESTS; i++) {
            String name = "r" + thread + "-" + i + ";";
            String id = logger.logRequest("POST", "http://tx.example.org/r4/$validate-code", REQUEST, ("request " + name).getBytes(StandardCharsets.UTF_8));
            Thread.yield(); // the request is "in flight": let the other threads in
            assertEquals(id, logger.getLastId(), "the last id is this thread's request");
            if (i % 10 == 9) {
              logger.logFailure(id, "failure " + name, 1);
            } else {
              logger.logResponse(id, "200", RESPONSE, ("response " + name).getBytes(StandardCharsets.UTF_8), 1);
            }
            ids.add(id + "=" + name);
          }
          return ids;
        };
        futures.add(pool.submit(task));
      }
      Set<String> ids = new HashSet<>();
      Set<String> expected = new HashSet<>();
      for (Future<List<String>> f : futures) {
        for (String s : f.get(60, TimeUnit.SECONDS)) {
          assertTrue(ids.add(s.substring(0, s.indexOf('='))), "duplicate id in " + s);
          expected.add(s);
        }
      }
      assertEquals(THREADS * REQUESTS, ids.size());

      // every entry in the file is one request with its own id, followed by the outcome of that same request
      String log = read(fn);
      Set<String> found = new HashSet<>();
      int from = log.indexOf(entryStart);
      assertEquals(0, from, "the log starts with an entry");
      while (from >= 0) {
        int next = log.indexOf(entryStart, from + entryStart.length());
        String entry = log.substring(from + entryStart.length(), next < 0 ? log.length() : next);
        String id = entry.substring(0, entry.indexOf(idEnd));
        String name = entry.substring(entry.indexOf("request r") + "request ".length(), entry.indexOf(';') + 1);
        assertEquals(1, count(entry, "request r"), entry);
        assertEquals(1, count(entry, "response r") + count(entry, "failure r"), entry);
        assertTrue(entry.contains("response " + name) || entry.contains("failure " + name), entry);
        assertTrue(entry.indexOf("request " + name) < Math.max(entry.indexOf("response " + name), entry.indexOf("failure " + name)), entry);
        assertTrue(found.add(id + "=" + name), "entry found twice: " + id);
        from = next;
      }
      assertEquals(expected, found);
    } finally {
      pool.shutdownNow();
    }
  }

  private static int count(String s, String what) {
    int n = 0;
    for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + what.length())) {
      n++;
    }
    return n;
  }

  private static void assertInOrder(String log, String... parts) {
    int at = 0;
    for (String part : parts) {
      int i = log.indexOf(part, at);
      assertTrue(i >= 0, "'" + part + "' not found in order in " + log);
      at = i + part.length();
    }
  }

  private static String read(Path fn) throws IOException {
    return new String(Files.readAllBytes(fn), StandardCharsets.UTF_8);
  }
}
