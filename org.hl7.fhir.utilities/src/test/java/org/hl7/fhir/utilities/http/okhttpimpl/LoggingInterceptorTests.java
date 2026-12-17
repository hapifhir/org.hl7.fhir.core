package org.hl7.fhir.utilities.http.okhttpimpl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nonnull;

import org.hl7.fhir.utilities.HTMLClientLogger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

/**
 * One logger, used by many threads making requests at the same time, with responses that come back out of order:
 * every log entry is a request with the response to that request, and the id a thread reads after its call
 * (which is what ends up as the link from a validation message to the terminology log) is the id of its own entry
 */
class LoggingInterceptorTests {

  private static final int THREADS = 8;
  private static final int REQUESTS = 12;
  private static final String ENTRY = "<hr/><a name=\"l";

  @TempDir
  Path dir;

  @Test
  void concurrentRequestsAreLoggedWithTheirOwnResponses() throws Exception {
    Path fn = dir.resolve("tx.html");
    HTMLClientLogger logger = new HTMLClientLogger(fn.toString());
    OkHttpClient client = new OkHttpClient.Builder().addInterceptor(new LoggingInterceptor(logger)).build();
    ExecutorService pool = Executors.newFixedThreadPool(THREADS);
    try (MockWebServer server = new MockWebServer()) {
      server.setDispatcher(new Dispatcher() {
        @Nonnull
        @Override
        public MockResponse dispatch(@Nonnull RecordedRequest request) {
          String name = request.getRequestUrl().queryParameter("name");
          // the first requests of each thread are the slowest, so responses arrive out of order
          int delay = 40 - 3 * Integer.parseInt(name.substring(name.indexOf('-') + 1, name.length() - 1));
          return new MockResponse().setBody("answer-" + name).setBodyDelay(Math.max(delay, 0), TimeUnit.MILLISECONDS);
        }
      });
      server.start();

      CyclicBarrier start = new CyclicBarrier(THREADS);
      List<Future<Map<String, String>>> futures = new ArrayList<>();
      for (int t = 0; t < THREADS; t++) {
        final int thread = t;
        Callable<Map<String, String>> task = () -> {
          Map<String, String> ids = new HashMap<>();
          start.await(30, TimeUnit.SECONDS);
          for (int i = 0; i < REQUESTS; i++) {
            String name = "r" + thread + "-" + i + ";";
            logger.clearLastId();
            Request request = new Request.Builder().url(server.url("/r4/ValueSet/$expand").newBuilder().addQueryParameter("name", name).build()).build();
            try (Response response = client.newCall(request).execute()) {
              assertEquals("answer-" + name, response.body().string());
            }
            ids.put(name, logger.getLastId());
          }
          return ids;
        };
        futures.add(pool.submit(task));
      }
      Map<String, String> ids = new HashMap<>();
      for (Future<Map<String, String>> f : futures) {
        ids.putAll(f.get(120, TimeUnit.SECONDS));
      }
      assertEquals(THREADS * REQUESTS, ids.size());

      String log = new String(Files.readAllBytes(fn), StandardCharsets.UTF_8);
      int entries = 0;
      for (int from = log.indexOf(ENTRY); from >= 0;) {
        int next = log.indexOf(ENTRY, from + ENTRY.length());
        String entry = log.substring(from + ENTRY.length(), next < 0 ? log.length() : next);
        String id = entry.substring(0, entry.indexOf('"'));
        // the ; in the name is %3B in the URL
        String name = entry.substring(entry.indexOf("name=r") + "name=".length(), entry.indexOf("%3B")) + ";";
        assertTrue(entry.contains("answer-" + name), entry);
        assertEquals(entry.indexOf("answer-"), entry.lastIndexOf("answer-"), entry);
        assertEquals(ids.get(name), id, "the id the thread saw for " + name + " is the id of its entry");
        entries++;
        from = next;
      }
      assertEquals(THREADS * REQUESTS, entries);
    } finally {
      pool.shutdownNow();
      // or (on Windows) the log can't be deleted with the temporary folder
      logger.close();
    }
  }
}
