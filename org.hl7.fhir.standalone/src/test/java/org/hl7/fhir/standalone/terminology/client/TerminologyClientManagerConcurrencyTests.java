package org.hl7.fhir.standalone.terminology.client;

import org.hl7.fhir.exceptions.TerminologyServiceException;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.services.client.ITerminologyClientFactoryN;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientManager.InternalLogEvent;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.ToolingClientLogger;
import org.hl7.fhir.utilities.json.JsonException;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The manager's server table under threads (see the class javadoc of {@link TerminologyClientManager}): a context is
 * made once per server, by the first thread that wants it, while the others wait for that one; a server that is slow
 * to start doesn't hold up requests for other servers; a failure to make one goes to everyone who waited for it, and
 * the next request tries again; and a routing error is logged once.
 * <p>
 * No network: the registry is faked by overriding fetchRegistryJson, and the clients are dynamic proxies. A server's
 * client can be made to block in getCapabilitiesStatement - which making its context calls - until a latch opens, so
 * a test can hold a context half made while other threads come and go.
 */
class TerminologyClientManagerConcurrencyTests {

  private static final String MAIN = "https://main.example.org/r4";
  private static final String SLOW = "https://slow.example.org/r4";
  private static final String FAST = "https://fast.example.org/r4";
  private static final String CS_SLOW = "https://example.org/cs/on-slow";
  private static final String CS_FAST = "https://example.org/cs/on-fast";
  private static final String CS_BROKEN = "https://example.org/cs/registry-fails";
  /** SLOW is a candidate for these, so it is asked whether it has them */
  private static final String CS_MAYBE = "https://example.org/cs/maybe";
  private static final int WAIT = 10;
  private static final int THREADS = 20;

  private ExecutorService pool;
  private final Map<String, AtomicInteger> made = new ConcurrentHashMap<>();
  private final Map<String, CountDownLatch> gates = new ConcurrentHashMap<>();
  private final Map<String, CountDownLatch> arrived = new ConcurrentHashMap<>();
  private final AtomicInteger failuresLeft = new AtomicInteger();
  /** the broken registry fails once this many are asking it, so that they all see it fail */
  private final CountDownLatch askedBrokenRegistry = new CountDownLatch(THREADS);

  @BeforeAll
  static void setupClass() {
    TerminologyClientContext.setAllowNonConformantServers(true);
  }

  @AfterAll
  static void tearDownClass() {
    TerminologyClientContext.setAllowNonConformantServers(false);
  }

  @BeforeEach
  void setup() {
    pool = Executors.newCachedThreadPool();
  }

  @AfterEach
  void tearDown() {
    for (CountDownLatch gate : gates.values()) {
      gate.countDown();
    }
    pool.shutdownNow();
  }

  private class TestManager extends TerminologyClientManager {
    TestManager() {
      super(TestingUtilities.getSharedWorkerContext().getModelContext(), new TestFactory(), quietLogger());
    }

    @Override
    protected JsonObject fetchRegistryJson(String request) throws IOException, JsonException {
      if (request.contains("registry-fails")) {
        askedBrokenRegistry.countDown();
        try {
          assertTrue(askedBrokenRegistry.await(WAIT, TimeUnit.SECONDS), "they don't all ask at once");
        } catch (InterruptedException e) {
          throw new IOException(e);
        }
        throw new IOException("the registry is down");
      }
      if (request.contains("maybe")) {
        return JsonParser.parseObject("{\"formatVersion\":\"1\",\"candidates\":[{\"url\":\"" + SLOW + "\"}]}");
      }
      String server = request.contains("on-slow") ? SLOW : request.contains("on-fast") ? FAST : MAIN;
      return JsonParser.parseObject("{\"formatVersion\":\"1\",\"authoritative\":[{\"url\":\"" + server + "\"}]}");
    }
  }

  private class TestFactory implements ITerminologyClientFactoryN {
    @Override
    public ITerminologyClientN makeClientN(IModelContext context, String id, String url, String userAgent, ToolingClientLogger logger) {
      return client(url);
    }

    @Override
    public String getVersion() {
      return "R4";
    }
  }

  /** a client for address: making a context for it counts, may block, and may fail (see the class javadoc) */
  private ITerminologyClientN client(String address) {
    return (ITerminologyClientN) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { ITerminologyClientN.class }, (proxy, method, args) -> {
      switch (method.getName()) {
      case "getAddress":
        return address;
      case "getUserAgent":
        return "fhir-core-tests";
      case "getCapabilitiesStatement":
        made.computeIfAbsent(address, k -> new AtomicInteger()).incrementAndGet();
        CountDownLatch here = arrived.get(address);
        if (here != null) {
          here.countDown();
        }
        CountDownLatch gate = gates.get(address);
        if (gate != null && !gate.await(WAIT, TimeUnit.SECONDS)) {
          throw new IllegalStateException("the gate was never opened");
        }
        if (failuresLeft.getAndDecrement() > 0) {
          throw new IOException(address + " is down");
        }
        return new CapabilityStatement();
      case "getCapabilitiesStatementQuick":
        return new CapabilityStatement();
      case "getTerminologyCapabilities":
        return new TerminologyCapabilities();
      case "toString":
        return "fake client: " + address;
      case "equals":
        return proxy == args[0];
      case "hashCode":
        return System.identityHashCode(proxy);
      default:
        Class<?> rt = method.getReturnType();
        if (rt == boolean.class) {
          return false;
        }
        if (rt == int.class) {
          return 0;
        }
        if (rt == long.class) {
          return 0L;
        }
        return null;
      }
    });
  }

  private static ILoggingService quietLogger() {
    return new ILoggingService() {
      @Override
      public void logMessage(String message) {
      }

      @Override
      public void logDebugMessage(LogCategory category, String message) {
      }
    };
  }

  private TestManager manager() throws IOException {
    TestManager mgr = new TestManager();
    mgr.setMasterClient(client(MAIN), "http://main.example.org/tx-reg");
    return mgr;
  }

  private Future<TerminologyClientContext> route(TerminologyClientManager mgr, String system) {
    return pool.submit(() -> mgr.chooseServer(null, Set.of(system), false));
  }

  private static <T> T get(Future<T> f) throws Exception {
    return f.get(WAIT, TimeUnit.SECONDS);
  }

  /** route, noting the thread that does it, so the test can see when it is waiting for a context another is making */
  private Future<TerminologyClientContext> route(TerminologyClientManager mgr, String system, List<Thread> running) {
    return pool.submit(() -> {
      running.add(Thread.currentThread());
      return mgr.chooseServer(null, Set.of(system), false);
    });
  }

  /** wait until n of these threads are waiting for a context that another thread is making (its placeholder) */
  private static void awaitWaitingForPlaceholder(List<Thread> running, int n) throws InterruptedException {
    long end = System.currentTimeMillis() + WAIT * 1000;
    while (true) {
      int waiting = 0;
      synchronized (running) {
        for (Thread t : running) {
          for (StackTraceElement e : t.getStackTrace()) {
            if (e.getClassName().equals(FutureTask.class.getName()) && e.getMethodName().equals("awaitDone")) {
              waiting++;
              break;
            }
          }
        }
      }
      if (waiting >= n) {
        return;
      }
      if (System.currentTimeMillis() > end) {
        fail("only " + waiting + " of " + n + " threads came to wait for the context");
      }
      Thread.sleep(5);
    }
  }

  /**
   * The first thread that needs a server makes its context; the others that need it meanwhile wait, and get the same
   * one. Before, each made its own: as many capability reads and caches on the server as there were threads, and all
   * but one context lost from the table
   */
  @Test
  void threadsThatNeedANewServerAtOnceMakeOneContext_andAllGetIt() throws Exception {
    TestManager mgr = manager();
    gates.put(SLOW, new CountDownLatch(1));
    arrived.put(SLOW, new CountDownLatch(1));
    List<Future<TerminologyClientContext>> routed = new ArrayList<>();
    List<Thread> running = Collections.synchronizedList(new ArrayList<>());
    for (int i = 0; i < 20; i++) {
      routed.add(route(mgr, CS_SLOW, running));
    }
    assertTrue(arrived.get(SLOW).await(WAIT, TimeUnit.SECONDS), "one thread is making the context");
    awaitWaitingForPlaceholder(running, 19);
    for (Future<TerminologyClientContext> f : routed) {
      assertFalse(f.isDone(), "the others wait for it");
    }
    gates.get(SLOW).countDown();
    TerminologyClientContext first = get(routed.get(0));
    for (Future<TerminologyClientContext> f : routed) {
      assertSame(first, get(f));
    }
    assertEquals(1, made.get(SLOW).get(), "one context made");
    assertEquals(2, mgr.getServerList().size(), "the master and the slow server");
    assertSame(first, mgr.getServerMap().get(SLOW));
    assertEquals(20, first.getUseCounts().get(CS_SLOW).getValidates(), "every use counted");
  }

  /** a server that is slow to start holds up only the requests that need it */
  @Test
  void aServerThatIsSlowToStartDoesNotHoldUpRequestsForAnother() throws Exception {
    TestManager mgr = manager();
    gates.put(SLOW, new CountDownLatch(1));
    arrived.put(SLOW, new CountDownLatch(1));
    Future<TerminologyClientContext> slow = route(mgr, CS_SLOW);
    assertTrue(arrived.get(SLOW).await(WAIT, TimeUnit.SECONDS));

    Future<TerminologyClientContext> fast = route(mgr, CS_FAST);
    // the slow server's gate is still closed: if the fast one waited for it, this would time out
    assertEquals(FAST, get(fast).getAddress(), "the fast server is made while the slow one is still starting");
    assertFalse(slow.isDone());

    gates.get(SLOW).countDown();
    assertEquals(SLOW, get(slow).getAddress());
    assertEquals(3, mgr.getServerList().size());
  }

  /**
   * If making a context fails, everyone who waited for it gets the failure, nothing is left in the table, and the
   * next request tries again
   */
  @Test
  void aServerThatFailsToStartFailsEveryoneWaiting_andIsTriedAgainNextTime() throws Exception {
    TestManager mgr = manager();
    gates.put(SLOW, new CountDownLatch(1));
    arrived.put(SLOW, new CountDownLatch(1));
    failuresLeft.set(1);
    List<Future<TerminologyClientContext>> routed = new ArrayList<>();
    List<Thread> running = Collections.synchronizedList(new ArrayList<>());
    for (int i = 0; i < 5; i++) {
      routed.add(route(mgr, CS_SLOW, running));
    }
    assertTrue(arrived.get(SLOW).await(WAIT, TimeUnit.SECONDS));
    // only those already waiting share the failure: one that comes later finds nothing, and makes it again
    awaitWaitingForPlaceholder(running, 4);
    gates.get(SLOW).countDown();
    for (Future<TerminologyClientContext> f : routed) {
      try {
        get(f);
        fail("the failure goes to everyone who waited");
      } catch (ExecutionException e) {
        assertTrue(e.getCause() instanceof TerminologyServiceException, e.getCause().toString());
        assertTrue(e.getCause().getMessage().contains(SLOW), e.getCause().getMessage());
      }
    }
    assertEquals(1, made.get(SLOW).get(), "made once, for all of them");
    assertEquals(1, mgr.getServerList().size(), "nothing left in the table");

    assertEquals(SLOW, get(route(mgr, CS_SLOW)).getAddress());
    assertEquals(2, made.get(SLOW).get(), "tried again");
    assertEquals(2, mgr.getServerList().size());
  }

  /**
   * However many threads were waiting for a candidate server, a failure to reach it is one failure: it isn't taken for
   * a server that keeps failing, which isn't asked again for a while
   */
  @Test
  void aFailureThatManyThreadsWaitedForIsCountedOnce() throws Exception {
    TestManager mgr = manager();
    gates.put(SLOW, new CountDownLatch(1));
    arrived.put(SLOW, new CountDownLatch(1));
    failuresLeft.set(1);
    List<Future<TerminologyClientContext>> routed = new ArrayList<>();
    List<Thread> running = Collections.synchronizedList(new ArrayList<>());
    for (int i = 0; i < 6; i++) {
      routed.add(route(mgr, CS_MAYBE, running));
    }
    assertTrue(arrived.get(SLOW).await(WAIT, TimeUnit.SECONDS));
    awaitWaitingForPlaceholder(running, 5);
    gates.get(SLOW).countDown();
    for (Future<TerminologyClientContext> f : routed) {
      ExecutionException e = assertThrows(ExecutionException.class, () -> get(f));
      assertTrue(e.getCause() instanceof TerminologyClientManager.CandidateServerUnavailableException, e.getCause().toString());
      assertFalse(e.getCause().getMessage().contains("not being asked again"), e.getCause().getMessage());
    }

    assertThrows(ExecutionException.class, () -> get(route(mgr, CS_MAYBE))); // it has no such code system, or can't say
    assertEquals(2, made.get(SLOW).get(), "it was asked again");
  }

  /** a routing error seen by many threads at once is logged once */
  @Test
  void aRoutingErrorSeenByManyThreadsIsLoggedOnce() throws Exception {
    TestManager mgr = manager();
    List<Future<TerminologyClientContext>> routed = new ArrayList<>();
    for (int i = 0; i < THREADS; i++) {
      routed.add(route(mgr, CS_BROKEN));
    }
    for (Future<TerminologyClientContext> f : routed) {
      assertEquals(MAIN, get(f).getAddress(), "falls back to the master");
    }
    int count = 0;
    synchronized (mgr.getInternalLog()) {
      for (InternalLogEvent e : mgr.getInternalLog()) {
        if (e.isError() && e.getMessage().contains(CS_BROKEN)) {
          count++;
        }
      }
    }
    assertEquals(1, count);
  }

  /** a context made after the manager was shut down isn't left running */
  @Test
  void aContextFinishedAfterShutdownIsShutDownToo() throws Exception {
    TestManager mgr = manager();
    gates.put(SLOW, new CountDownLatch(1));
    arrived.put(SLOW, new CountDownLatch(1));
    Future<TerminologyClientContext> slow = route(mgr, CS_SLOW);
    assertTrue(arrived.get(SLOW).await(WAIT, TimeUnit.SECONDS));
    mgr.shutdown();
    gates.get(SLOW).countDown();
    TerminologyClientContext tc = get(slow);
    assertTrue(tc.isShutdown());
    assertEquals(1, mgr.getServerList().size(), "not added to the table");
  }
}
