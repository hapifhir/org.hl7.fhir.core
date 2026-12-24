package org.hl7.fhir.standalone.terminology.client;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CanonicalType;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.IdType;
import org.hl7.fhir.model.core.OperationOutcome;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.utilities.http.HTTPHeader;
import org.hl7.fhir.utilities.http.ResponseHeaderWatch;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The rules of ServerCacheCoordinator, with several threads: a request that needs a resource another is uploading
 * waits for it; an upload that fails leaves the resource not held; a lost cache is replaced only once the requests in
 * flight are answered, and their answers are discarded; claims never deadlock; contexts attaching at once share one
 * cache. No HTTP: the client is a mock that issues cache ids, and each request's answer is released by the test.
 */
@Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD) // the coordinator has waits that nothing interrupts
class ServerCacheCoordinatorTests {

  private static final long WAIT = 10;
  /** long enough to be sure something isn't going to happen without being told to */
  private static final long NOT_YET = 300;

  private static final String X = "ValueSet http://example.org/ValueSet/x|1";
  private static final String Y = "ValueSet http://example.org/ValueSet/y|1";
  private static final String Z = "CodeSystem http://example.org/CodeSystem/z|1";

  private ExecutorService threads;
  private ITerminologyClientN client;
  private final AtomicReference<String> clientCacheId = new AtomicReference<>();
  private final AtomicInteger started = new AtomicInteger();
  /** when set, starting a cache waits for it */
  private volatile CountDownLatch startGate;

  @BeforeEach
  void setup() throws IOException {
    threads = Executors.newCachedThreadPool();
    client = mock(ITerminologyClientN.class);
    when(client.getAddress()).thenReturn("http://tx.example.org/r6");
    when(client.setCacheId(any())).thenAnswer(inv -> {
      clientCacheId.set(inv.getArgument(0));
      return client;
    });
    when(client.getCacheId()).thenAnswer(inv -> clientCacheId.get());
    when(client.cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any())).thenAnswer(inv -> {
      CountDownLatch gate = startGate;
      if (gate != null) {
        assertTrue(gate.await(WAIT, TimeUnit.SECONDS));
      }
      Parameters p = new Parameters();
      p.addParameter().setName("cache-id").setValue(new IdType("c" + started.incrementAndGet()));
      return p;
    });
  }

  @AfterEach
  void teardown() {
    threads.shutdownNow();
  }

  /** the coordinator of a client with a cache (c1) */
  private ServerCacheCoordinator active() {
    ServerCacheCoordinator co = ServerCacheCoordinator.forClient(client);
    assertTrue(co.attach(client, true, null, null));
    assertEquals("c1", co.getCacheId());
    return co;
  }

  private static EFhirClientException cacheGone() {
    OperationOutcome oo = new OperationOutcome();
    oo.addIssue().setSeverity(OperationOutcome.IssueSeverity.ERROR).setCode(OperationOutcome.IssueType.NOTFOUND).getDetails()
      .addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "cache-id-unknown", null);
    return new EFhirClientException(404, "The cache was dropped", oo);
  }

  /** the server's refusal of a resource its cache holds already */
  private static EFhirClientException resendRefused() {
    OperationOutcome oo = new OperationOutcome();
    oo.addIssue().setSeverity(OperationOutcome.IssueSeverity.ERROR).setCode(OperationOutcome.IssueType.TOOCOSTLY)
      .addExtension("http://hl7.org/fhir/StructureDefinition/operationoutcome-message-id", new StringType("CACHE_RESOURCE_RESENT"));
    return new EFhirClientException(422, "Already there", oo);
  }

  /** what the server says its cache holds, when asked */
  private static Parameters holding(String... keys) {
    Parameters p = new Parameters();
    p.addParameter("valid", true);
    for (String key : keys) {
      Parameters.ParametersParameterComponent r = p.addParameter().setName("resource");
      r.addPart().setName("type").setValue(new CodeType(key.substring(0, key.indexOf(" "))));
      r.addPart().setName("url").setValue(new CanonicalType(key.substring(key.indexOf(" ") + 1)));
    }
    return p;
  }

  private void serverSays(Parameters holding) throws IOException {
    when(client.cacheControl(eq(ITerminologyClientN.CacheControlMode.LIST_CACHE), any())).thenReturn(holding);
  }

  /**
   * A request the test drives: it needs some resources, records what each attempt sent (the attempt, the cache id the
   * client had, what went by reference), says when it is sent, and answers when the test releases it
   */
  private class Step implements ServerCacheCoordinator.Request<String> {
    private final String name;
    private final Set<String> needs;
    private Set<String> refersTo = Set.of();
    /** the answer to each attempt: a String, or a RuntimeException or Error to throw */
    private final Map<Integer, Object> answers = new HashMap<>();
    /** what the server says in X-Cache-Added in its answer to each attempt (none if not given) */
    private final Map<Integer, String> added = new HashMap<>();
    private final List<String> sent = Collections.synchronizedList(new ArrayList<>());
    private final CountDownLatch isSent = new CountDownLatch(1);
    private final CountDownLatch release;
    private int attempt;

    Step(String name, boolean held, String... needs) {
      this.name = name;
      this.needs = Set.of(needs);
      this.release = new CountDownLatch(held ? 1 : 0);
    }

    /** what the request sends nothing of, but wants to know whether the server holds */
    Step refersTo(String... keys) {
      refersTo = Set.of(keys);
      return this;
    }

    Step answer(int attempt, Object answer) {
      answers.put(attempt, answer);
      return this;
    }

    /** the server's X-Cache-Added in its answer to the attempt */
    Step added(int attempt, String value) {
      added.put(attempt, value);
      return this;
    }

    @Override
    public Collection<String> prepare(int attempt) {
      this.attempt = attempt;
      return needs;
    }

    @Override
    public Collection<String> refersTo() {
      return refersTo;
    }

    @Override
    public String send(Set<String> byReference) {
      sent.add(attempt + ":" + clientCacheId.get() + ":" + new java.util.TreeSet<>(byReference));
      isSent.countDown();
      try {
        assertTrue(release.await(WAIT, TimeUnit.SECONDS), name + " was never released");
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
      // as the HTTP layer reports the answer (ManagedFhirWebAccessor.httpCall), for a request with the cache id
      if (added.containsKey(attempt)) {
        ResponseHeaderWatch.answered(List.of(new HTTPHeader("X-Cache-Id", String.valueOf(clientCacheId.get()))),
          List.of(new HTTPHeader("X-Cache-Added", added.get(attempt))));
      }
      Object a = answers.getOrDefault(attempt, name + attempt);
      if (a instanceof RuntimeException) {
        throw (RuntimeException) a;
      }
      if (a instanceof Error) {
        throw (Error) a;
      }
      return (String) a;
    }

    boolean sentWithin(long ms) throws InterruptedException {
      return isSent.await(ms, TimeUnit.MILLISECONDS);
    }
  }

  private Future<String> run(ServerCacheCoordinator co, Step step) {
    return threads.submit(() -> co.execute(client, step, null));
  }

  private static <T> T get(Future<T> f) throws Exception {
    return f.get(WAIT, TimeUnit.SECONDS);
  }

  /** wait until the session is in state s (a signal, not a guess at timing) */
  private static void awaitState(ServerCacheCoordinator co, ServerCacheCoordinator.SessionState s) throws InterruptedException {
    long end = System.currentTimeMillis() + WAIT * 1000;
    while (co.getState() != s) {
      if (System.currentTimeMillis() > end) {
        fail("the session never became " + s);
      }
      Thread.sleep(5);
    }
  }

  /** a logger that throws from logMessage (if message) or from logDebugMessage (if debug) */
  private static ILoggingService throwingLogger(boolean message, boolean debug) {
    return new ILoggingService() {
      @Override
      public void logMessage(String msg) {
        if (message) {
          throw new IllegalStateException("the logger failed");
        }
      }

      @Override
      public void logDebugMessage(LogCategory category, String msg) {
        if (debug) {
          throw new IllegalStateException("the logger failed");
        }
      }
    };
  }

  // ---- telling the client managers -----------------------------------------------------------------------------------

  @Test
  void listenersAreToldOnceWhenTheCacheIsLost_andNotWhenItIsEnded() throws Exception {
    ServerCacheCoordinator co = active();
    AtomicInteger told = new AtomicInteger();
    ServerCacheCoordinator.LostCacheListener listener = () -> {
      assertEquals("c2", co.getCacheId(), "the new cache is ready");
      told.incrementAndGet();
    };
    co.addListener(listener);
    co.addListener(listener);
    assertEquals("a0", get(run(co, new Step("a", false, X))));
    assertEquals(0, told.get());

    assertEquals("b1", get(run(co, new Step("b", false, Y).answer(0, cacheGone()))));
    assertEquals(1, told.get());
    co.end(client);
    assertEquals(1, told.get());
  }

  /** the server dropped the cache because this client put too much in it, which says nothing about how the server is */
  @Test
  void listenersAreNotToldWhenTheCacheWasTooBig() throws Exception {
    ServerCacheCoordinator co = active();
    AtomicInteger told = new AtomicInteger();
    ServerCacheCoordinator.LostCacheListener listener = told::incrementAndGet;
    co.addListener(listener);
    EFhirClientException tooBig = cacheGone();
    tooBig.getServerErrors().get(0).getIssueList().get(0)
      .addExtension("http://hl7.org/fhir/StructureDefinition/operationoutcome-message-id", new StringType("CACHE_ID_DISCARDED_TOO_BIG"));

    assertEquals("a1", get(run(co, new Step("a", false, X).answer(0, tooBig))));
    assertEquals("c2", co.getCacheId(), "it is replaced all the same");
    assertEquals(0, told.get());
  }

  // ---- a client that throws, or has an id already -------------------------------------------------------------------

  /** nobody is left waiting for a cache that isn't going to start */
  @Test
  void aClientThatWillNotTakeTheNewIdLeavesTheSessionWithoutACache() throws Exception {
    ServerCacheCoordinator co = active();
    doThrow(new IllegalStateException("no")).when(client).setCacheId(any());
    Step loser = new Step("loser", false, X).answer(0, cacheGone());
    assertThrows(ExecutionException.class, () -> get(run(co, loser)));

    assertEquals(ServerCacheCoordinator.SessionState.NONE, co.getState());
    assertEquals("next0", get(run(co, new Step("next", false, X))));
  }

  @Test
  void anIdTheClientHasAlreadyIsAdopted() {
    clientCacheId.set("given");
    ServerCacheCoordinator co = ServerCacheCoordinator.forClient(client);
    assertFalse(co.attach(client, true, null, null), "nothing was started");
    assertEquals("given", co.getCacheId());
  }

  @Test
  void anIdThatHasBeenEndedIsNotAdopted() {
    ServerCacheCoordinator co = active();
    co.end(client);
    assertTrue(co.attach(client, true, null, null), "a new one is started");
    assertEquals("c2", co.getCacheId());
  }

  // ---- a re-send the server refuses ---------------------------------------------------------------------------------

  @Test
  void aRefusedResendAsksWhatTheCacheHolds_andGoesAgainWithThatByReference() throws Exception {
    ServerCacheCoordinator co = active();
    serverSays(holding(X, Z));
    Step s = new Step("s", false, X, Y).added(0, "false").answer(0, resendRefused());
    assertEquals("s1", get(run(co, s)));
    assertEquals(List.of("0:c1:[]", "1:c1:[" + X + "]"), s.sent, "x is there; y isn't, and is sent in full");
    assertTrue(co.isHeld(X));
    assertTrue(co.isHeld(Y));
    assertEquals(1, started.get(), "the same cache");

    Step next = new Step("next", false, X, Y);
    assertEquals("next0", get(run(co, next)));
    assertEquals(List.of("0:c1:[" + X + ", " + Y + "]"), next.sent);
    verify(client, times(1)).cacheControl(eq(ITerminologyClientN.CacheControlMode.LIST_CACHE), any());
  }

  @Test
  void aRequestThatNeedsTheRefusedResourceWaitsForTheServerToSayWhatItHolds() throws Exception {
    ServerCacheCoordinator co = active();
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch answer = new CountDownLatch(1);
    when(client.cacheControl(eq(ITerminologyClientN.CacheControlMode.LIST_CACHE), any())).thenAnswer(inv -> {
      asked.countDown();
      assertTrue(answer.await(WAIT, TimeUnit.SECONDS));
      return holding(X);
    });
    Step refused = new Step("refused", false, X).answer(0, resendRefused());
    Future<String> first = run(co, refused);
    assertTrue(asked.await(WAIT, TimeUnit.SECONDS));
    Step second = new Step("second", false, X);
    Future<String> waiting = run(co, second);
    assertFalse(second.sentWithin(NOT_YET));

    answer.countDown();
    assertEquals("refused1", get(first));
    assertEquals("second0", get(waiting));
    assertEquals(List.of("0:c1:[" + X + "]"), second.sent);
  }

  @Test
  void aResendRefusedTwiceGoesToTheCaller() throws Exception {
    ServerCacheCoordinator co = active();
    serverSays(holding());
    Step s = new Step("s", false, X).answer(0, resendRefused()).answer(1, resendRefused());
    Exception e = assertThrows(ExecutionException.class, () -> get(run(co, s)));
    assertTrue(TerminologyClientContext.isResendRefused(e.getCause()));
    assertEquals(2, s.sent.size());
    assertFalse(co.isHeld(X));
    assertEquals("next0", get(run(co, new Step("next", false, X))), "the claim was given back");
  }

  @Test
  void theRefusalGoesToTheCallerIfTheServerCannotSayWhatItHolds() throws Exception {
    ServerCacheCoordinator co = active();
    when(client.cacheControl(eq(ITerminologyClientN.CacheControlMode.LIST_CACHE), any())).thenThrow(new IOException("timed out"));
    Step s = new Step("s", false, X).answer(0, resendRefused());
    Exception e = assertThrows(ExecutionException.class, () -> get(run(co, s)));
    assertTrue(TerminologyClientContext.isResendRefused(e.getCause()));
    assertEquals(1, s.sent.size());
    assertEquals("next0", get(run(co, new Step("next", false, X))), "the claim was given back");
  }

  @Test
  void anErrorAskingWhatTheCacheHoldsGivesTheClaimsBack() throws Exception {
    ServerCacheCoordinator co = active();
    when(client.cacheControl(eq(ITerminologyClientN.CacheControlMode.LIST_CACHE), any())).thenThrow(new OutOfMemoryError("test"));
    Step s = new Step("s", false, X).answer(0, resendRefused());
    Exception e = assertThrows(ExecutionException.class, () -> get(run(co, s)));
    assertTrue(e.getCause() instanceof OutOfMemoryError);
    assertEquals("next0", get(run(co, new Step("next", false, X))));
  }

  /** the cache goes between the refusal and the question: the request then finds it gone, and a new one is started */
  @Test
  void aCacheLostAfterTheRefusalIsReplaced() throws Exception {
    ServerCacheCoordinator co = active();
    Parameters gone = new Parameters();
    gone.addParameter("valid", false);
    serverSays(gone);
    Step s = new Step("s", false, X).answer(0, resendRefused()).answer(1, cacheGone());
    assertEquals("s2", get(run(co, s)));
    assertEquals(List.of("0:c1:[]", "1:c1:[]", "2:c2:[]"), s.sent);
    assertTrue(co.isHeld(X));
  }

  // ---- rule 2: a resource being uploaded --------------------------------------------------------------------------

  /**
   * A thread waiting to be admitted can be interrupted (a validator's thread pool being stopped): its request fails,
   * with the thread's interrupt status kept, having claimed and sent nothing, and the request it waited for is not
   * affected
   */
  @Test
  void aRequestWaitingToBeAdmittedCanBeInterrupted() throws Exception {
    ServerCacheCoordinator co = active();
    Step upload = new Step("upload", true, X);
    Future<String> first = run(co, upload);
    assertTrue(upload.sentWithin(WAIT * 1000));

    Step second = new Step("second", false, X);
    AtomicReference<Throwable> failed = new AtomicReference<>();
    AtomicBoolean interrupted = new AtomicBoolean();
    Thread t = new Thread(() -> {
      try {
        co.execute(client, second, null);
      } catch (Throwable e) {
        failed.set(e);
        interrupted.set(Thread.currentThread().isInterrupted());
      }
    });
    t.start();
    assertFalse(second.sentWithin(NOT_YET), "waiting for the upload of x");
    t.interrupt();
    t.join(WAIT * 1000);
    assertFalse(t.isAlive(), "the interrupt ends the wait");
    assertTrue(failed.get() instanceof FHIRException, String.valueOf(failed.get()));
    assertTrue(interrupted.get(), "the thread's interrupt status is kept");
    assertTrue(second.sent.isEmpty());

    upload.release.countDown();
    assertEquals("upload0", get(first));
    assertTrue(co.isHeld(X));
  }

  @Test
  void aRequestThatNeedsAResourceBeingUploadedWaits_andThenRefersToIt() throws Exception {
    ServerCacheCoordinator co = active();
    Step upload = new Step("upload", true, X, Y);
    Future<String> first = run(co, upload);
    assertTrue(upload.sentWithin(WAIT * 1000));

    Step second = new Step("second", false, X);
    Future<String> waiting = run(co, second);
    assertFalse(second.sentWithin(NOT_YET), "not sent while x is being uploaded: it isn't known yet whether the server will have it");
    Step other = new Step("other", false, Z);
    assertEquals("other0", get(run(co, other)), "a request that needs nothing being uploaded isn't held up");

    upload.release.countDown();
    assertEquals("upload0", get(first));
    assertEquals("second0", get(waiting));
    assertEquals(List.of("0:c1:[]"), upload.sent);
    assertEquals(List.of("0:c1:[" + X + "]"), second.sent, "the server has it now: by reference");
    assertTrue(co.isHeld(X));
    assertTrue(co.isHeld(Y));
  }

  @Test
  void anUploadThatFails5xxLeavesTheResourceNotHeld_andTheWaitingRequestSendsIt() throws Exception {
    ServerCacheCoordinator co = active();
    Step upload = new Step("upload", true, X).answer(0, new EFhirClientException(500, "server error", (OperationOutcome) null));
    Future<String> first = run(co, upload);
    assertTrue(upload.sentWithin(WAIT * 1000));
    Step second = new Step("second", false, X);
    Future<String> waiting = run(co, second);
    assertFalse(second.sentWithin(NOT_YET));

    upload.release.countDown();
    Exception e = assertThrows(Exception.class, () -> get(first));
    assertTrue(e.getCause() instanceof EFhirClientException, "the error goes to the caller");
    assertEquals("second0", get(waiting));
    assertEquals(List.of("0:c1:[]"), second.sent, "x isn't known to be on the server: sent in full");
    assertTrue(co.isHeld(X), "and held once that is answered");
  }

  /**
   * The server added what the request sent, and then failed the operation (X-Cache-Added: true on a 4xx). So the
   * request waiting for the upload refers to it, rather than sending it again (a re-send the server may refuse)
   */
  @Test
  void anUploadAddedButFailed_leavesTheResourceHeld_andTheWaitingRequestRefersToIt() throws Exception {
    ServerCacheCoordinator co = active();
    Step upload = new Step("upload", true, X).added(0, "true")
      .answer(0, new EFhirClientException(422, "unknown code system", (OperationOutcome) null));
    Future<String> first = run(co, upload);
    assertTrue(upload.sentWithin(WAIT * 1000));
    Step second = new Step("second", false, X);
    Future<String> waiting = run(co, second);
    assertFalse(second.sentWithin(NOT_YET));

    upload.release.countDown();
    Exception e = assertThrows(ExecutionException.class, () -> get(first));
    assertTrue(e.getCause() instanceof EFhirClientException, "the error goes to the caller");
    assertEquals("second0", get(waiting));
    assertEquals(List.of("0:c1:[" + X + "]"), second.sent, "the server has x: by reference");
  }

  /**
   * The server refused the request without adding anything (a 422 for a resource sent again, or a request too big
   * for any cache: X-Cache-Added: false). The request waiting for the upload sends it in full
   */
  @Test
  void anUploadRefusedWithoutAdding_leavesTheResourceNotHeld_andTheWaitingRequestSendsIt() throws Exception {
    ServerCacheCoordinator co = active();
    Step upload = new Step("upload", true, X, Y).added(0, "false")
      .answer(0, new EFhirClientException(422, "too costly", (OperationOutcome) null));
    Future<String> first = run(co, upload);
    assertTrue(upload.sentWithin(WAIT * 1000));
    Step second = new Step("second", false, Y);
    Future<String> waiting = run(co, second);
    assertFalse(second.sentWithin(NOT_YET));

    upload.release.countDown();
    Exception e = assertThrows(ExecutionException.class, () -> get(first));
    assertTrue(e.getCause() instanceof EFhirClientException, "the error goes to the caller");
    assertEquals("second0", get(waiting));
    assertEquals(List.of("0:c1:[]"), second.sent, "y isn't on the server: sent in full");
    assertFalse(co.isHeld(X), "x was never added");
    assertTrue(co.isHeld(Y), "y is, once the second request is answered");
  }

  /**
   * An error with no X-Cache-Added (a proxy's 4xx, or a server from before it): whether the server took the request
   * in isn't known, so what it sent isn't held, and goes in full next time
   */
  @Test
  void anUploadAnswered4xxWithoutXCacheAdded_leavesTheResourceNotHeld() throws Exception {
    ServerCacheCoordinator co = active();
    Step upload = new Step("upload", false, X).answer(0, new EFhirClientException(413, "too large", (OperationOutcome) null));
    assertThrows(ExecutionException.class, () -> get(run(co, upload)));
    assertFalse(co.isHeld(X));
    Step next = new Step("next", false, X);
    assertEquals("next0", get(run(co, next)));
    assertEquals(List.of("0:c1:[]"), next.sent, "sent in full");
  }

  /** An answer that says it added nothing (a sealed cache): what the request sent isn't held */
  @Test
  void anAnswerThatAddedNothing_leavesTheResourceNotHeld() throws Exception {
    ServerCacheCoordinator co = active();
    Step upload = new Step("upload", false, X).added(0, "false");
    assertEquals("upload0", get(run(co, upload)));
    assertFalse(co.isHeld(X));
  }

  /** A 5xx after the server added what the request sent: it says so, and the resource is held */
  @Test
  void anUploadAddedBeforeA5xx_leavesTheResourceHeld() throws Exception {
    ServerCacheCoordinator co = active();
    Step upload = new Step("upload", false, X).added(0, "true")
      .answer(0, new EFhirClientException(500, "server error", (OperationOutcome) null));
    assertThrows(ExecutionException.class, () -> get(run(co, upload)));
    assertTrue(co.isHeld(X));
  }

  @Test
  void anErrorThatIsNotAnAnswerGivesTheClaimsBack() throws Exception {
    ServerCacheCoordinator co = active();
    Step broken = new Step("broken", false, X).answer(0, new AssertionError("not an answer"));
    Exception e = assertThrows(Exception.class, () -> get(run(co, broken)));
    assertTrue(e.getCause() instanceof AssertionError);
    Step next = new Step("next", false, X);
    assertEquals("next0", get(run(co, next)), "nobody waits for x for ever");
    assertEquals(List.of("0:c1:[]"), next.sent);
  }

  /**
   * Requests that need the same resources in different orders, many at once: none waits for ever (claims are all or
   * nothing), and each resource is uploaded once - every later request refers to it
   */
  @Test
  void claimsInAnyOrderNeverDeadlock_andEachResourceIsUploadedOnce() throws Exception {
    ServerCacheCoordinator co = active();
    String[][] orders = {{X, Y}, {Y, X}, {Y, Z}, {Z, X}, {X, Y, Z}, {Z, Y, X}};
    List<Step> steps = new ArrayList<>();
    List<Future<String>> results = new ArrayList<>();
    CountDownLatch start = new CountDownLatch(1);
    for (int i = 0; i < 60; i++) {
      Step s = new Step("s" + i, true, orders[i % orders.length]);
      steps.add(s);
      results.add(threads.submit(() -> {
        start.await();
        return co.execute(client, s, null);
      }));
    }
    start.countDown();
    // those that got in first are held, with the resources they claimed, while the others arrive
    long end = System.currentTimeMillis() + WAIT * 1000;
    while (steps.stream().allMatch(s -> s.sent.isEmpty()) && System.currentTimeMillis() < end) {
      Thread.sleep(5);
    }
    Thread.sleep(NOT_YET);
    assertTrue(steps.stream().anyMatch(s -> s.sent.isEmpty()), "some are waiting for a resource that is being uploaded");
    for (Step s : steps) {
      s.release.countDown();
    }
    for (Future<String> f : results) {
      get(f);
    }
    Map<String, Integer> uploads = new HashMap<>();
    for (Step s : steps) {
      assertEquals(1, s.sent.size());
      for (String key : s.needs) {
        if (!s.sent.get(0).contains(key)) {
          uploads.merge(key, 1, Integer::sum);
        }
      }
    }
    assertEquals(Map.of(X, 1, Y, 1, Z, 1), uploads);
  }

  // ---- rules 1 and 3: a lost cache --------------------------------------------------------------------------------

  /**
   * The server loses the cache while three requests are in flight. No new request goes out until the cache is
   * replaced; the cache is replaced only once the three are answered. Their answers stand - the server gave them with
   * the cache they were sent with - except where a request found the cache gone too: that one is made again under the
   * new cache, sending in full what it had referred to. An error stands too: a request the server answered with a
   * 5xx isn't sent again (rule 3)
   */
  @Test
  void aLostCacheIsReplacedOnceTheRequestsInFlightAreAnswered_andOnlyThoseThatFoundItGoneGoAgain() throws Exception {
    ServerCacheCoordinator co = active();
    get(run(co, new Step("load", false, X, Y)));
    assertTrue(co.isHeld(X));
    assertTrue(co.isHeld(Y));

    Step a = new Step("a", true, X);
    Step b = new Step("b", true).answer(0, new EFhirClientException(500, "Server Error"));
    Step c = new Step("c", true, X).answer(0, cacheGone());
    Future<String> fa = run(co, a);
    Future<String> fb = run(co, b);
    Future<String> fc = run(co, c);
    assertTrue(a.sentWithin(WAIT * 1000));
    assertTrue(b.sentWithin(WAIT * 1000));
    assertTrue(c.sentWithin(WAIT * 1000));

    Step loser = new Step("loser", false, Y).answer(0, cacheGone());
    Future<String> fl = run(co, loser);
    // the loser has found the cache gone, and waits for a, b and c before it replaces it
    awaitState(co, ServerCacheCoordinator.SessionState.STARTING);
    assertEquals(1, started.get(), "no new cache while a, b and c are in flight with the old one");
    Step late = new Step("late", false, Z);
    Future<String> fLate = run(co, late);
    assertFalse(late.sentWithin(NOT_YET), "and no new request goes out");

    a.release.countDown();
    b.release.countDown();
    c.release.countDown();
    assertEquals("loser1", get(fl));
    assertEquals("a0", get(fa), "a's answer was given with the cache it was sent with, which the server still had");
    Exception e = assertThrows(Exception.class, () -> get(fb));
    assertEquals(500, ((EFhirClientException) e.getCause()).getCode(), "b's error goes to the caller");
    assertEquals("c1", get(fc), "c found the cache gone too: made again under the new cache");
    assertEquals("late0", get(fLate));

    assertEquals(2, started.get(), "one new cache, though two requests found the old one gone");
    assertEquals("c2", co.getCacheId());
    assertEquals(List.of("0:c1:[" + X + "]"), a.sent);
    assertEquals(List.of("0:c1:[]"), b.sent, "sent once");
    assertEquals(List.of("0:c1:[" + X + "]", "1:c2:[]"), c.sent);
    assertEquals(List.of("0:c1:[" + Y + "]", "1:c2:[]"), loser.sent);
    assertEquals(List.of("0:c2:[]"), late.sent);
  }

  @Test
  void aCacheLostAgainGoesToTheCaller() throws Exception {
    ServerCacheCoordinator co = active();
    Step s = new Step("s", false).answer(0, cacheGone()).answer(1, cacheGone());
    Exception e = assertThrows(Exception.class, () -> get(run(co, s)));
    assertTrue(TerminologyClientContext.isCacheGone(e.getCause()));
    assertEquals(1 + ServerCacheCoordinator.MAX_SESSION_RETRIES, s.sent.size());
    assertEquals(2, started.get(), "a new cache the first time; the second time, the next request finds out");
  }

  /** a resource a request only refers to: it is told whether the server has it, and nothing is claimed or recorded */
  @Test
  void aResourceARequestOnlyRefersToIsNeverClaimedOrRecorded() throws Exception {
    ServerCacheCoordinator co = active();
    Step s = new Step("s", false).refersTo(X);
    get(run(co, s));
    assertFalse(co.isHeld(X), "it wasn't sent");
    get(run(co, new Step("u", false, X)));
    assertTrue(co.isHeld(X));
    get(run(co, s));
    assertEquals(List.of("0:c1:[]", "0:c1:[" + X + "]"), s.sent);
  }

  @Test
  void withNoCacheEverythingGoesInFullAndNothingIsRecorded() throws Exception {
    ServerCacheCoordinator co = ServerCacheCoordinator.forClient(client);
    assertFalse(co.attach(client, false, null, null));
    Step s = new Step("s", false, X);
    get(run(co, s));
    get(run(co, s));
    assertEquals(List.of("0:null:[]", "0:null:[]"), s.sent);
    assertFalse(co.isHeld(X));
    assertEquals(0, started.get());
  }

  // ---- a cache that can't be started is tried again ------------------------------------------------------------------

  /** the first tries to start a cache fail, this many */
  private void startsFail(int count) throws IOException {
    AtomicInteger tries = new AtomicInteger();
    when(client.cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any())).thenAnswer(inv -> {
      if (tries.incrementAndGet() <= count) {
        throw new EFhirClientException(503, "busy");
      }
      Parameters p = new Parameters();
      p.addParameter().setName("cache-id").setValue(new IdType("c" + started.incrementAndGet()));
      return p;
    });
  }

  private void verifyStarts(int count) throws IOException {
    verify(client, times(count)).cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any());
  }

  @Test
  void aCacheThatCouldNotBeStartedIsTriedAgainUntilItStarts() throws Exception {
    startsFail(3);
    ServerCacheCoordinator co = ServerCacheCoordinator.forClient(client);
    ILoggingService logger = mock(ILoggingService.class);
    assertTrue(co.attach(client, true, null, logger), "it isn't there yet, but the caller ends it");
    Step s = new Step("s", false, X);
    co.execute(client, s, logger);
    verifyStarts(1); // not again so soon

    co.setStartRetryMs(0);
    co.execute(client, s, logger);
    co.execute(client, s, logger);
    co.execute(client, s, logger);
    co.execute(client, s, logger);
    assertEquals(List.of("0:null:[]", "0:null:[]", "0:null:[]", "0:c1:[]", "0:c1:[" + X + "]"), s.sent);
    verifyStarts(4); // and no more once there is one
    verify(logger, times(1)).logMessage(contains("Unable to start"));
    verify(logger, times(1)).logMessage(contains("Started a terminology cache"));

    co.end(client);
    verify(client).cacheControl(eq(ITerminologyClientN.CacheControlMode.END_CACHE), any());
  }

  @Test
  void aCacheThatCouldNotBeReplacedIsTriedAgain() throws Exception {
    ServerCacheCoordinator co = active();
    startsFail(1);
    Step lost = new Step("lost", false, X).answer(0, cacheGone());
    assertEquals("lost1", get(run(co, lost)));
    assertEquals(List.of("0:c1:[]", "1:null:[]"), lost.sent);

    co.setStartRetryMs(0);
    Step next = new Step("next", false, X);
    assertEquals("next0", get(run(co, next)));
    assertEquals(List.of("0:c2:[]"), next.sent, "the new cache has nothing in it");
  }

  /** the one that failed to start a cache doesn't end the one that another context started since */
  @Test
  void theCacheIsEndedByTheLastContextThatTriedToStartIt() throws Exception {
    startsFail(1);
    ServerCacheCoordinator co = ServerCacheCoordinator.forClient(client);
    assertTrue(co.attach(client, true, null, null));
    assertTrue(co.attach(client, true, null, null));
    assertEquals("c1", co.getCacheId());
    co.end(client);
    assertEquals("c1", co.getCacheId());
    co.end(client);
    assertNull(co.getCacheId());
  }

  @Test
  void aCacheThatNoOneWantsAnyMoreIsNotTriedAgain() throws Exception {
    startsFail(1);
    ServerCacheCoordinator co = ServerCacheCoordinator.forClient(client);
    co.setStartRetryMs(0);
    assertTrue(co.attach(client, true, null, null));
    co.end(client);
    get(run(co, new Step("s", false, X)));
    verifyStarts(1);
  }

  // ---- attaching ------------------------------------------------------------------------------------------------

  @Test
  void contextsAttachingAtOnceShareOneCache() throws Exception {
    ServerCacheCoordinator co = ServerCacheCoordinator.forClient(client);
    startGate = new CountDownLatch(1);
    Future<Boolean> first = threads.submit(() -> co.attach(client, true, null, null));
    Future<Boolean> second = threads.submit(() -> co.attach(client, true, null, null));
    awaitState(co, ServerCacheCoordinator.SessionState.STARTING);
    Step s = new Step("s", false);
    Future<String> request = run(co, s);
    assertFalse(s.sentWithin(NOT_YET), "no request while the cache is being started");
    startGate.countDown();

    assertTrue(get(first) ^ get(second), "one of them started the cache, and the other uses it");
    get(request);
    assertEquals(1, started.get());
    assertEquals(List.of("0:c1:[]"), s.sent);
    verify(client, times(1)).cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any());
  }

  @Test
  void endingTheCacheTakesItOffTheClient() throws Exception {
    ServerCacheCoordinator co = active();
    get(run(co, new Step("load", false, X)));
    co.end(client);
    verify(client).cacheControl(eq(ITerminologyClientN.CacheControlMode.END_CACHE), any());
    assertFalse(co.isActive());
    assertFalse(co.isHeld(X));
    Step after = new Step("after", false, X);
    get(run(co, after));
    assertEquals(List.of("0:null:[]"), after.sent, "no cache: in full, without a cache id");
  }

  // ---- starting and ending a cache with requests in flight ---------------------------------------------------------

  /**
   * Ending the cache waits for the requests in flight, which finish with it and whose answers stand; new requests wait,
   * and then go without a cache. The client's id doesn't change while a request is between its decision and its answer
   */
  @Test
  void endingTheCacheWaitsForTheRequestsInFlight_andTheirAnswersStand() throws Exception {
    ServerCacheCoordinator co = active();
    Step inFlight = new Step("inFlight", true, X);
    Future<String> first = run(co, inFlight);
    assertTrue(inFlight.sentWithin(WAIT * 1000));

    Future<?> ending = threads.submit(() -> co.end(client));
    awaitState(co, ServerCacheCoordinator.SessionState.STARTING);
    Step later = new Step("later", false, Y);
    Future<String> waiting = run(co, later);
    assertFalse(later.sentWithin(NOT_YET), "a new request waits while the cache is being ended");
    verify(client, never()).cacheControl(eq(ITerminologyClientN.CacheControlMode.END_CACHE), any());
    assertEquals("c1", clientCacheId.get(), "the id stays on the client while a request is in flight");

    inFlight.release.countDown();
    assertEquals("inFlight0", get(first), "its answer stands");
    get(ending);
    assertEquals(List.of("0:c1:[]"), inFlight.sent, "sent once");
    verify(client).cacheControl(eq(ITerminologyClientN.CacheControlMode.END_CACHE), any());
    assertEquals("later0", get(waiting));
    assertEquals(List.of("0:null:[]"), later.sent, "after the end: without a cache");
    assertNull(clientCacheId.get());
    assertEquals(ServerCacheCoordinator.SessionState.NONE, co.getState());
  }

  /** a request in flight that finds its cache gone while it is being ended goes again, without one: no new cache */
  @Test
  void aRequestThatFindsItsCacheGoneWhileItIsEndedGoesAgainWithoutOne() throws Exception {
    ServerCacheCoordinator co = active();
    Step inFlight = new Step("inFlight", true, X).answer(0, cacheGone());
    Future<String> first = run(co, inFlight);
    assertTrue(inFlight.sentWithin(WAIT * 1000));
    Future<?> ending = threads.submit(() -> co.end(client));
    awaitState(co, ServerCacheCoordinator.SessionState.STARTING);

    inFlight.release.countDown();
    assertEquals("inFlight1", get(first));
    get(ending);
    assertEquals(List.of("0:c1:[]", "1:null:[]"), inFlight.sent);
    assertEquals(1, started.get(), "no new cache");
  }

  /**
   * Starting a cache when there is none waits for the requests going without one, so that none of them puts its
   * resources into the new cache without them being recorded. Their answers stand
   */
  @Test
  void startingACacheWaitsForTheRequestsGoingWithoutOne() throws Exception {
    ServerCacheCoordinator co = ServerCacheCoordinator.forClient(client);
    assertFalse(co.attach(client, false, null, null), "no cache");
    Step inFlight = new Step("inFlight", true, X);
    Future<String> first = run(co, inFlight);
    assertTrue(inFlight.sentWithin(WAIT * 1000));

    Future<Boolean> attaching = threads.submit(() -> co.attach(client, true, null, null));
    awaitState(co, ServerCacheCoordinator.SessionState.STARTING);
    assertEquals(0, started.get(), "not started while a request is going without a cache");
    assertNull(clientCacheId.get());

    inFlight.release.countDown();
    assertEquals("inFlight0", get(first), "its answer stands");
    assertTrue(get(attaching));
    assertEquals("c1", clientCacheId.get());
    assertEquals(List.of("0:null:[]"), inFlight.sent);
    assertFalse(co.isHeld(X), "it went without a cache, so the cache doesn't have it");
  }

  // ---- whatever goes wrong, the session leaves STARTING, and claims are given back ---------------------------------

  /** a logger that fails while the cache is replaced doesn't leave the session STARTING (every thread would wait) */
  @Test
  void aLoggerThatFailsDuringARestartDoesNotLeaveTheSessionStarting() throws Exception {
    ServerCacheCoordinator co = active();
    Step lost = new Step("lost", false, X).answer(0, cacheGone());
    Future<String> f = threads.submit(() -> co.execute(client, lost, throwingLogger(true, false)));
    ExecutionException e = assertThrows(ExecutionException.class, () -> get(f));
    assertTrue(e.getCause() instanceof IllegalStateException, e.getCause().toString());
    assertEquals(ServerCacheCoordinator.SessionState.ACTIVE, co.getState());
    assertEquals("c2", co.getCacheId());
    assertEquals("after0", get(run(co, new Step("after", false, X))));
  }

  /** an Error while a new cache is being started leaves the session without a cache, not STARTING */
  @Test
  void anErrorStartingANewCacheLeavesTheSessionWithoutOne() throws Exception {
    ServerCacheCoordinator co = active();
    when(client.cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any())).thenThrow(new OutOfMemoryError("test"));
    Step lost = new Step("lost", false, X).answer(0, cacheGone());
    ExecutionException e = assertThrows(ExecutionException.class, () -> get(run(co, lost)));
    assertTrue(e.getCause() instanceof OutOfMemoryError, e.getCause().toString());
    assertEquals(ServerCacheCoordinator.SessionState.NONE, co.getState());
    Step after = new Step("after", false, X);
    assertEquals("after0", get(run(co, after)));
    assertEquals(List.of("0:null:[]"), after.sent);
  }

  /**
   * A failure after a request is admitted (here, the logger's) still gives its claims back: otherwise a request that
   * needs the same resource waits for ever
   */
  @Test
  void aFailureAfterAdmissionGivesTheClaimsBack() throws Exception {
    ServerCacheCoordinator co = active();
    Step failing = new Step("failing", false, X);
    Future<String> f = threads.submit(() -> co.execute(client, failing, throwingLogger(false, true)));
    assertThrows(ExecutionException.class, () -> get(f));
    assertTrue(failing.sent.isEmpty(), "it failed before it was sent");
    Step after = new Step("after", false, X);
    assertEquals("after0", get(run(co, after)), "not held up by the failed request's claim");
    assertEquals(List.of("0:c1:[]"), after.sent);
  }
}
