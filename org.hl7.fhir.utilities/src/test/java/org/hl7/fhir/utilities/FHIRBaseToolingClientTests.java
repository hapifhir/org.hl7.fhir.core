package org.hl7.fhir.utilities;

import org.hl7.fhir.utilities.http.HTTPHeader;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the FHIR clients of all versions share: the headers of a request, the cache id (the one thing that changes
 * while a client is in use), and freezing a client's configuration once it is shared between threads
 */
class FHIRBaseToolingClientTests {

  private static final int THREADS = 8;
  private static final int REQUESTS = 20000;

  private static List<HTTPHeader> headers(String set) {
    return List.of(new HTTPHeader("X-One", set), new HTTPHeader("X-Two", set), new HTTPHeader("X-Three", set));
  }

  private static String value(List<HTTPHeader> headers, String name) {
    String found = null;
    for (HTTPHeader h : headers) {
      if (name.equalsIgnoreCase(h.getName())) {
        assertNull(found, "more than one " + name + " header");
        found = h.getValue();
      }
    }
    return found;
  }

  @Test
  void aRequestHasTheClientHeadersAndWhatTheClientAdds() {
    FHIRBaseToolingClient client = new FHIRBaseToolingClient();
    client.setClientHeaders(headers("a"));
    client.setUserAgent("fhir/test");
    client.setAcceptLanguage("fr");
    client.setContentLanguage("de");
    client.setRequestIdProvider(() -> "req-1");
    client.setCacheId("cache-1");

    List<HTTPHeader> withBody = client.generateHeaders(true);
    assertEquals("a", value(withBody, "X-One"));
    assertEquals("a", value(withBody, "X-Three"));
    assertEquals("fhir/test", value(withBody, "User-Agent"));
    assertEquals("fr", value(withBody, "Accept-Language"));
    assertEquals("de", value(withBody, "Content-Language"));
    assertEquals("req-1", value(withBody, "X-Request-Id"));
    assertEquals("cache-1", value(withBody, "X-Cache-Id"));

    assertNull(value(client.generateHeaders(false), "Content-Language"), "no body, no Content-Language");
  }

  @Test
  void theCacheIdIsNotAClientHeader() {
    FHIRBaseToolingClient client = new FHIRBaseToolingClient();
    client.setClientHeaders(headers("a"));
    assertNull(value(client.generateHeaders(false), "X-Cache-Id"));

    client.setCacheId("cache-1");
    assertEquals("cache-1", value(client.generateHeaders(false), "X-Cache-Id"));
    assertEquals(3, client.getClientHeaders().size(), "the client headers are as they were");

    client.setCacheId("cache-2");
    assertEquals("cache-2", value(client.generateHeaders(false), "X-Cache-Id"));

    client.setCacheId(null);
    assertNull(value(client.generateHeaders(false), "X-Cache-Id"));
    assertEquals(3 , client.generateHeaders(false).size());
  }

  @Test
  void aCacheIdReplacesOneGivenAsAClientHeader() {
    FHIRBaseToolingClient client = new FHIRBaseToolingClient();
    client.setClientHeaders(List.of(new HTTPHeader("x-cache-id", "from-header"), new HTTPHeader("X-One", "a")));
    // a cache id given as a client header is never sent: only the one from setCacheId is
    assertNull(value(client.generateHeaders(false), "X-Cache-Id"));
    client.setCacheId("cache-1");
    // value() fails if there are two
    assertEquals("cache-1", value(client.generateHeaders(false), "X-Cache-Id"));
    assertEquals("a", value(client.generateHeaders(false), "X-One"));
  }

  @Test
  void theClientHeadersAreACopy() {
    FHIRBaseToolingClient client = new FHIRBaseToolingClient();
    List<HTTPHeader> mine = new ArrayList<>(headers("a"));
    client.setClientHeaders(mine);
    mine.clear();
    assertEquals(3, client.getClientHeaders().size());
    assertThrows(UnsupportedOperationException.class, () -> client.getClientHeaders().clear());
    client.setClientHeaders(null);
    assertTrue(client.getClientHeaders().isEmpty());
  }

  @Test
  void aFrozenClientCantBeReconfigured() {
    FHIRBaseToolingClient client = new FHIRBaseToolingClient();
    client.setClientHeaders(headers("a"));
    client.setAcceptLanguage("fr");
    assertFalse(client.isFrozen());
    client.freeze();
    assertTrue(client.isFrozen());

    assertThrows(IllegalStateException.class, () -> client.setClientHeaders(headers("b")));
    assertThrows(IllegalStateException.class, () -> client.setAcceptLanguage("en"));
    assertThrows(IllegalStateException.class, () -> client.setContentLanguage("en"));
    assertThrows(IllegalStateException.class, () -> client.setRequestIdProvider(() -> "x"));
    assertThrows(IllegalStateException.class, () -> client.setTimeoutNormal(1));
    assertThrows(IllegalStateException.class, () -> client.setTimeoutOperation(1));
    assertThrows(IllegalStateException.class, () -> client.setTimeoutEntry(1));
    assertThrows(IllegalStateException.class, () -> client.setTimeoutLong(1));
    assertThrows(IllegalStateException.class, () -> client.setTimeoutExpand(1));

    // nothing changed
    List<HTTPHeader> headers = client.generateHeaders(true);
    assertEquals("a", value(headers, "X-One"));
    assertEquals("fr", value(headers, "Accept-Language"));
    assertNull(value(headers, "Content-Language"));
    assertEquals(3000, client.getTimeoutNormal());
  }

  @Test
  void whatAFrozenClientStillAccepts() {
    FHIRBaseToolingClient client = new FHIRBaseToolingClient();
    client.freeze();
    assertDoesNotThrow(() -> client.setCacheId("cache-1"));
    assertDoesNotThrow(() -> client.setUserAgent("fhir/other"));
    assertDoesNotThrow(() -> client.setTimeoutFactor(2));
    List<HTTPHeader> headers = client.generateHeaders(false);
    assertEquals("cache-1", value(headers, "X-Cache-Id"));
    assertEquals("fhir/other", value(headers, "User-Agent"));
    assertEquals(6000, client.getTimeoutNormal());
  }

  @Test
  void usesAreCountedAcrossThreads() throws Exception {
    FHIRBaseToolingClient client = new FHIRBaseToolingClient();
    ExecutorService pool = Executors.newFixedThreadPool(THREADS);
    try {
      CyclicBarrier start = new CyclicBarrier(THREADS);
      List<Future<Void>> futures = new ArrayList<>();
      for (int t = 0; t < THREADS; t++) {
        Callable<Void> task = () -> {
          start.await(30, TimeUnit.SECONDS);
          for (int i = 0; i < REQUESTS; i++) {
            client.recordUse();
          }
          return null;
        };
        futures.add(pool.submit(task));
      }
      for (Future<Void> f : futures) {
        f.get(60, TimeUnit.SECONDS);
      }
      assertEquals(THREADS * REQUESTS, client.getUseCount());
    } finally {
      pool.shutdownNow();
    }
  }

  /**
   * Threads build the headers for their requests while the cache id is replaced over and over (as when a server keeps
   * losing its cache), and - on a client that isn't frozen - the client headers are replaced too. Every request has
   * one complete set of client headers, never a mix and never none, and exactly one cache id, which is one that was set
   */
  @Test
  void requestsSeeCompleteHeadersWhileTheyChange() throws Exception {
    FHIRBaseToolingClient client = new FHIRBaseToolingClient();
    client.setClientHeaders(headers("a"));
    client.setCacheId("cache-0");
    AtomicBoolean done = new AtomicBoolean();
    ExecutorService pool = Executors.newFixedThreadPool(THREADS + 1);
    try {
      CyclicBarrier start = new CyclicBarrier(THREADS + 1);
      Future<Void> changer = pool.submit(() -> {
        start.await(30, TimeUnit.SECONDS);
        for (int i = 1; !done.get(); i++) {
          client.setCacheId("cache-" + i);
          client.setClientHeaders(headers(i % 2 == 0 ? "a" : "b"));
        }
        return null;
      });
      List<Future<Void>> futures = new ArrayList<>();
      for (int t = 0; t < THREADS; t++) {
        Callable<Void> task = () -> {
          start.await(30, TimeUnit.SECONDS);
          for (int i = 0; i < REQUESTS; i++) {
            List<HTTPHeader> headers = client.generateHeaders(true);
            assertEquals(4, headers.size(), headers.toString());
            String set = value(headers, "X-One");
            assertTrue("a".equals(set) || "b".equals(set), headers.toString());
            assertEquals(set, value(headers, "X-Two"), headers.toString());
            assertEquals(set, value(headers, "X-Three"), headers.toString());
            assertTrue(value(headers, "X-Cache-Id").startsWith("cache-"), headers.toString());
          }
          return null;
        };
        futures.add(pool.submit(task));
      }
      try {
        for (Future<Void> f : futures) {
          f.get(120, TimeUnit.SECONDS);
        }
      } finally {
        done.set(true);
      }
      changer.get(30, TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }
  }
}
