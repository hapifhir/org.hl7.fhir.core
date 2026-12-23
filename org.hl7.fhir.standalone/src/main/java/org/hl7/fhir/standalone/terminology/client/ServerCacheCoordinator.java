package org.hl7.fhir.standalone.terminology.client;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.utilities.http.ResponseHeaderWatch;
import org.hl7.fhir.utilities.logging.ILoggingService;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The coordination point for one terminology server cache: every request that goes to the server through a
 * {@link TerminologyClientContext} goes through here, from whatever thread, so that what a request assumes about the
 * server's cache is still true when it is sent, and what is recorded about the cache afterwards is what the server
 * actually did.
 *
 * <h2>Why</h2>
 *
 * A server that supports {@code $cache-control} keeps, for a client, the resources the client has sent it (its
 * tx-resources, and an operation's own value set) in a cache named by a cache id that goes with every request. Once
 * the server holds a resource, a request can refer to it instead of sending it again - for a large value set or code
 * system that is most of the request. But a reference is only right if the server really does hold the resource, in
 * the cache the request goes with. If it doesn't, the answer is "value set not found": a wrong answer, not a failure,
 * and the worker context stores it in its local terminology cache, where it outlives the server's cache.
 * <p>
 * A client is shared by every thread that uses the worker context, and threads run through a request's steps (decide
 * what goes by reference, send, record what the server now holds) side by side. Without a coordination point:
 * <ul>
 * <li>a resource recorded as held when the request that uploads it is built, not when it is answered, is sent by
 * reference by a second thread while the first is still uploading it - and if that request overtakes the upload, or
 * the upload fails, the server doesn't have it;</li>
 * <li>a resource recorded only once the answer comes is uploaded by two threads at once, and the second upload is a
 * re-send the server may refuse (FHIRsmith refuses a resource it holds with more than {@code cacheResendMaxConcepts}
 * concepts);</li>
 * <li>a cache the server has lost (it restarted, the cache expired or grew too big) is replaced by one thread while
 * another is between deciding on its references and sending them: its request goes out under the new cache id, which
 * holds none of what it refers to.</li>
 * </ul>
 *
 * <h2>The rules</h2>
 *
 * A request may be sent unless
 * <ol>
 * <li><b>the session is being started</b> (the first cache, or a new one after the server lost the old one) - it
 * waits;</li>
 * <li><b>another request is uploading a resource this one needs</b> - until that request is answered, it isn't known
 * whether the server has the resource, so this one waits.</li>
 * </ol>
 * and an answer may be used unless
 * <ol start="3">
 * <li><b>the cache was replaced since the request was admitted, and the request found it gone too</b> - it is made
 * again, from the start, against the new cache. Any other answer, or error, stands: the server gave it with the cache
 * the request was sent with, which it still had. Sending it again would repeat a request the server answered (a
 * timeout, a 5xx), and a request that found nothing amiss would fail once the cache had gone twice.</li>
 * </ol>
 * The decision on what a request sends in full and what by reference, and the record of what the server holds, are
 * made only here, under this coordinator's lock.
 *
 * <h2>State</h2>
 *
 * <pre>
 * session    NONE (no server cache)  |  STARTING  |  ACTIVE (cacheId)       plus a generation, +1 each time it changes
 * holdings   resource key (url|version) -&gt; PRESENT  |  IN_FLIGHT (the ticket uploading it)
 *            (no entry: not on the server, as far as is known)
 * in flight  per generation: how many admitted requests haven't been answered
 * </pre>
 *
 * <h2>A request, step by step</h2>
 *
 * See {@link #execute}. For each attempt:
 * <ol>
 * <li><b>prepare</b> (no lock): the request is built from scratch, with every resource it depends on in full - and
 * marked as one the server might hold whenever the context uses a cache, even while one is being started: the decision
 * is made at admission, when the cache is known -
 * says which of them the server might hold ({@link Request#prepare}). Building reads the worker context (fetching
 * resources and supplements), and that can take the worker context's own locks, so it is never done under this one:
 * taking the two locks in both orders would deadlock.</li>
 * <li><b>admit</b> (lock): wait while the session is STARTING. Then for each resource the request names: PRESENT
 * goes by reference; no entry is claimed for this request (IN_FLIGHT) and goes in full; IN_FLIGHT for another
 * request is a conflict. On a conflict the request gives back every claim it just made and waits until something is
 * settled, then decides again. <b>All or nothing</b>: claiming one resource at a time would let a request that holds
 * X and waits for Y meet one that holds Y and waits for X. The request gets a ticket: its generation, its claims, and
 * what goes by reference.</li>
 * <li><b>send</b> (no lock): the request takes out what goes by reference ({@link Request#send}) and sends.</li>
 * <li><b>complete</b> (lock): the ticket's in-flight count is given back, and then
 * <ul>
 * <li>if the generation has changed since the ticket was issued (another request found the cache gone, and it is
 * being replaced), the ticket's claims went with the holdings. If this request found the cache gone too, it is made
 * again (rule 3); otherwise its answer or error goes to the caller;</li>
 * <li>the claims: the server says in the X-Cache-Added response header whether the request added what it sent to
 * the cache (see "Knowing what a request added" on the tools IG's terminology-caching page), whatever the status of
 * the answer. {@code true}: the claims become PRESENT - an operation that failed after the server added them (an
 * unknown code system, a value set it can't expand) still leaves them in the cache, and sending them again would be
 * a re-send, which the server may refuse. {@code false}: the claims are dropped - the server refused the request (a
 * 422 for a resource sent again, or a request too big for any cache), the cache is sealed, or it's gone. No header
 * (a server from before X-Cache-Added, or an answer from a proxy, or no answer at all): the claims become PRESENT
 * for an answer, and are dropped for an error - whether the server took the request in isn't known, and a reference
 * to something it doesn't have is a wrong answer, where sending it again is at worst refused;</li>
 * <li>an answer goes to the caller;</li>
 * <li>"sent again" (FHIRsmith's 422 {@code CACHE_RESOURCE_RESENT}, see {@link TerminologyClientContext#isResendRefused}):
 * the server has something the request sent, though it isn't recorded here. See "A refused re-send" below;</li>
 * <li>"cache gone" (tx-issue-type cache-id-unknown, see {@link TerminologyClientContext#isCacheGone}): the cache is
 * restarted (below) and the request made again;</li>
 * <li>any other error goes to the caller.</li>
 * </ul>
 * Every thread waiting on the lock is woken.</li>
 * </ol>
 *
 * <h2>A refused re-send</h2>
 *
 * When a request that uploads something gets no answer (a timeout, a lost connection, a proxy's 502), it isn't known
 * whether the server took it in, and its claims are dropped. If the server did, the next request that needs the
 * resource sends it again. A server that takes it again (FHIRsmith does, up to {@code cacheResendMaxConcepts} concepts)
 * answers, and nothing is wrong. One that refuses it would refuse every later request that needs it, for as long as the
 * cache lasts. So on a refusal, before the request's claims are settled, the server is asked what the cache holds
 * ({@code $cache-control?mode=list}), outside the lock: the claims it has become PRESENT, the others are dropped, and
 * the request is made again, with what the server has by reference. This is done once for a request. If the server can't
 * say, or refuses it again, the refusal goes to the caller.
 * <p>
 * The server is asked when it refuses, and not as soon as an answer is lost, because only then is the answer certain:
 * after a timeout, it may still be working on the request, and list what it adds a moment later as not there. And a
 * server that has just failed to answer isn't asked something else while other requests wait for the claims.
 *
 * <h2>A restart</h2>
 *
 * The thread whose current request found the cache gone sets the session STARTING, moves to a new generation and
 * forgets everything the server held, so no new request is admitted. It waits until every request of the old
 * generation has been answered (those that found the cache gone too wait to be admitted again: rule 3), takes the
 * cache id off the client, starts a new cache ({@code $cache-control}, outside the lock: STARTING keeps everyone out)
 * and gives the client the new id. If no new cache can be started, the session is NONE and requests go without one,
 * everything in full. Then the client managers that use the client are told ({@link LostCacheListener}): a server that
 * has lost its cache has restarted, or some time has passed, so they forget the failures they remember, and ask again.
 * <p>
 * <b>If a cache can't be started</b>, when a context attaches or after one was lost, it is tried again before the first
 * request made {@link #START_RETRY_MS} or more after the last try, for as long as it takes. Meanwhile requests go
 * without one.
 * <p>
 * <b>Starting and ending</b> work the same way. {@link #attach} starting (or adopting) a cache when there is none, and
 * {@link #end} ending one, set the session STARTING, so no new request is admitted, and wait until every request in
 * flight has been answered before the client's id changes. Those answers stand: they were made with the cache (or the
 * lack of one) they were admitted to. A request in flight that finds the cache gone while it is being ended goes
 * again, once the session is out of STARTING.
 * <p>
 * So the client's cache id only changes while no request is between its decision and its answer, and the client API
 * needs no per-request cache id. And the session never stays STARTING: whatever goes wrong while a cache is started or
 * ended (an {@code Error}, a logger that throws), the session ends ACTIVE or NONE.
 * <p>
 * A request is made again at most {@link #MAX_SESSION_RETRIES} time(s) because its cache went: if the cache goes
 * again, the error goes to the caller, and the cache is left as it is until the next request finds it gone. An answer is never stored by the worker context unless it came back from here,
 * so a discarded answer can't reach the local terminology cache.
 *
 * <h2>Scope</h2>
 *
 * One coordinator per client instance ({@link #forClient}): a server cache belongs to a client, and several
 * {@link TerminologyClientContext}s can share one client (the IG publisher's version comparators wrap the master
 * client in contexts of their own, and {@code TerminologyClientManager.copy} shares contexts between managers). They
 * all share the client's coordinator, and with it one cache id and one record of what the server holds. The contexts
 * keep the rest: capabilities, use counts and routing.
 *
 * <h2>Not done here</h2>
 *
 * <ul>
 * <li>Two threads asking the same question that neither has asked before both go to the server: duplicate work, not
 * a wrong answer. Collapsing them (one asks, the other waits for the answer in the local cache) is a later step.</li>
 * <li>Creating contexts for a server, and the manager's own tables, are the manager's business.</li>
 * <li>A value set sent by url (because the options say so) gets a {@code valueSetVersion} if the server holds it,
 * and that is read when the request is built, not decided here: after a restart in between, the server may not have
 * that version. It's a hint the server checks.</li>
 * </ul>
 *
 * <h2>Locking</h2>
 *
 * One {@link ReentrantLock} guards all the state. It is held only for the bookkeeping: never while a request is built
 * or sent, and never while calling the worker context, a logger, or anything else outside this class (the client's
 * {@code setCacheId} excepted: it only sets a field). Waits are uninterruptible: everything waited for ends when a
 * request is answered or fails, and the client's timeouts bound that.
 */
public final class ServerCacheCoordinator {

  /**
   * How many times a request is made again because the server lost its cache (or another thread found it lost, rule
   * 3) before the error goes to the caller
   */
  public static final int MAX_SESSION_RETRIES = 1;

  /** How long after a cache couldn't be started it is tried again (when the next request is made) */
  public static final long START_RETRY_MS = 60 * 1000L;

  /** Whether there is a server cache, and whether requests may use it */
  public enum SessionState {
    /** no server cache: it isn't supported, isn't wanted, couldn't be started (yet), or was ended. Requests send everything */
    NONE,
    /** a cache is being started: no request is admitted until it is ACTIVE (or NONE) */
    STARTING,
    /** a cache is in use: requests carry its id, and may refer to what it holds */
    ACTIVE
  }

  /**
   * A request that can be built and sent more than once: once for each attempt (see {@link #execute}). Its two steps
   * are called on the same thread, in order, outside the coordinator's lock; the coordinator decides between them.
   *
   * @param <T> what the server's answer is turned into
   */
  public interface Request<T> {
    /**
     * Build the request from scratch, as if the server held nothing: every resource it depends on in full. Called
     * again for each attempt, so it must start from the caller's inputs each time, not from what an earlier attempt
     * left.
     *
     * @param attempt 0 the first time; more when the request is made again (rule 3, or a restart)
     * @return the keys ({@link TerminologyClientContext#cacheKey}) of the resources the request sends in full that the
     * server might hold instead. Empty for a request that refers to nothing
     */
    Collection<String> prepare(int attempt);

    /**
     * Called after each {@link #prepare}.
     *
     * @return the keys of the resources that the request sends nothing of, but says more about if the server holds them
     * (the version of a value set it names by url). They are never claimed, and never recorded: the request only
     * learns, with everything else that is decided for it, whether the server holds them. Empty by default
     */
    default Collection<String> refersTo() {
      return Collections.emptySet();
    }

    /**
     * Send the request built by the last {@link #prepare}.
     *
     * @param byReference the keys of the resources the server holds: the request leaves them out (or names them, for
     *                    an operation's own value set). Everything else it sends in full. A subset of what prepare
     *                    and refersTo returned
     * @return the server's answer. An exception is the server's error (or the client's)
     */
    T send(Set<String> byReference);
  }

  /**
   * Told when the server has lost the cache, and it has been replaced (see {@link #addListener}). Not told when the server
   * dropped it because this client put too much in it
   */
  public interface LostCacheListener {
    /** called on the thread whose request found the cache gone, before the request is made again, and outside any lock */
    void serverCacheLost();
  }

  /** A request admitted, and not yet answered */
  private static final class Ticket {
    private final long generation;
    /** the cache the request goes with, or null */
    private final String cacheId;
    /** what this request uploads: IN_FLIGHT for it until it is answered */
    private final Set<String> claims;
    /** what this request refers to by reference */
    private final Set<String> byReference;

    private Ticket(long generation, String cacheId, Set<String> claims, Set<String> byReference) {
      this.generation = generation;
      this.cacheId = cacheId;
      this.claims = claims;
      this.byReference = byReference;
    }
  }

  /** What became of an answer in {@link #complete} */
  private enum Outcome {
    /** the answer goes to the caller */
    ACCEPTED,
    /** the error goes to the caller */
    FAILED,
    /** the request is made again: the cache it was decided against is gone */
    AGAIN
  }

  /** the holdings value for a resource the server has: any other value is the ticket uploading it */
  private static final Ticket PRESENT = new Ticket(-1, null, Collections.emptySet(), Collections.emptySet());

  /**
   * the coordinators, by client instance. Weak keys: a coordinator lives as long as its client. Clients don't
   * override equals, so this is by identity. A coordinator doesn't hold its client (it is passed in to the calls that
   * need it), or the key would never be released
   */
  private static final Map<ITerminologyClientN, ServerCacheCoordinator> COORDINATORS = Collections.synchronizedMap(new WeakHashMap<>());

  private final ReentrantLock lock = new ReentrantLock();
  /** signalled whenever the session, the holdings or the in-flight counts change */
  private final Condition changed = lock.newCondition();

  // all guarded by lock; state and cacheId are volatile too, so they can be read without it
  private volatile SessionState state = SessionState.NONE;
  private volatile String cacheId;
  /** whether the current cache was started here, rather than adopted from a cache id the client was given */
  private boolean started;
  /** the contexts that end the cache when they are done: it is ended when the last of them is (see {@link #attach}) */
  private int owners;
  /** whether the last try to start a cache failed, so that it is tried again */
  private boolean startFailed;
  /** when it did (System.nanoTime) */
  private long startFailedAt;
  private long startRetryMs = START_RETRY_MS;
  private long generation;
  private final Map<String, Ticket> holdings = new HashMap<>();
  private final Map<Long, Integer> inFlight = new HashMap<>();

  /** guarded by itself. Weak, since a client can outlive the managers that use it */
  private final Set<LostCacheListener> listeners = Collections.newSetFromMap(new WeakHashMap<>());

  private ServerCacheCoordinator() {
  }

  /**
   * The coordinator for a client instance: made the first time it is asked for, then shared by every context that
   * uses the client.
   */
  public static ServerCacheCoordinator forClient(ITerminologyClientN client) {
    return COORDINATORS.computeIfAbsent(client, c -> new ServerCacheCoordinator());
  }

  /**
   * Have the listener told whenever the server loses the cache. Adding it again does nothing. It is held weakly: it is
   * told for as long as something else keeps it
   */
  public void addListener(LostCacheListener listener) {
    synchronized (listeners) {
      listeners.add(listener);
    }
  }

  // ---- the session ----------------------------------------------------------------------------------------------

  /**
   * A context starts using this coordinator's client. If there is a cache already (another context on the client
   * started it), the context uses it. If not, and the client was given a cache id (by whoever made it),
   * that cache is adopted: it isn't this coordinator's to end. Otherwise, if the context may use a cache, one is started.
   * Another context attaching at the same time waits for that, and then uses the same cache.
   *
   * @param client     the client (the coordinator's own)
   * @param useCache   whether the context may use a server cache: the server supports $cache-control, and caching is
   *                   on. If not, nothing is started
   * @param givenId    a cache id the client was given as a client header by whoever made it, or null. (One it was given
   *                   with setCacheId is found here)
   * @param logger     where a failure to start a cache is reported (outside the lock), or null
   * @return true if this call started the cache, or tried to (it is tried again later): the caller ends it (see
   *         {@link #end})
   */
  public boolean attach(ITerminologyClientN client, boolean useCache, String givenId, ILoggingService logger) {
    lock.lock();
    try {
      awaitNotStarting();
      if (state == SessionState.ACTIVE || !useCache) {
        return false;
      }
      if (givenId == null) {
        // read here, under the lock: when a cache is ended or lost, the id is taken off the client under it too, so this
        // is only ever one that whoever made the client gave it
        givenId = client.getCacheId();
      }
      // There's no cache (none started yet, or it was ended, or it couldn't be started): requests may be on their way
      // without one. Keep new ones out, and let those finish before the client gets an id, so that none of them puts
      // its resources into the cache without them being recorded
      setState(SessionState.STARTING);
      awaitNoneInFlight();
      if (givenId != null) {
        cacheId = givenId;
        started = false;
        startFailed = false;
        if (client.getCacheId() == null) {
          // it was given as a client header, which isn't sent (see FHIRBaseToolingClient.generateHeaders)
          client.setCacheId(givenId);
        }
        setState(SessionState.ACTIVE);
        return false;
      }
      owners++;
    } catch (RuntimeException | Error e) {
      setState(SessionState.NONE);
      throw e;
    } finally {
      lock.unlock();
    }
    startNewCache(client, logger, false);
    return true;
  }

  /**
   * If a cache couldn't be started, and it is time to try again, try. Called before a request is admitted, by a thread
   * that has none in flight. Other requests wait, as they do for any start: one try, once a minute, and only while there
   * are requests to make
   */
  private void retryFailedStart(ITerminologyClientN client, ILoggingService logger) {
    lock.lock();
    try {
      if (!startFailed || state != SessionState.NONE || System.nanoTime() - startFailedAt < startRetryMs * 1000000) {
        return;
      }
      setState(SessionState.STARTING);
      awaitNoneInFlight();
    } finally {
      lock.unlock();
    }
    startNewCache(client, logger, true);
  }

  /** for tests: how long after a cache couldn't be started it is tried again */
  void setStartRetryMs(long ms) {
    lock.lock();
    try {
      startRetryMs = ms;
    } finally {
      lock.unlock();
    }
  }

  /**
   * End the cache, when the context that started it (or every one that tried to) is done with it ({@code $cache-control?mode=end}, best effort:
   * the server times caches out anyway). A cache adopted from a given id is left alone. Requests already admitted
   * are answered first, with the cache; new ones wait, and then go without one.
   */
  public void end(ITerminologyClientN client) {
    lock.lock();
    try {
      awaitNotStarting();
      if (owners > 0 && --owners > 0) {
        return;
      }
      startFailed = false; // no one wants it now
      if (state != SessionState.ACTIVE || !started) {
        return;
      }
      setState(SessionState.STARTING); // keeps requests out while the client's id is taken off
      // the requests in flight finish with the cache they were admitted to
      awaitNoneInFlight();
      newGeneration();
    } finally {
      lock.unlock();
    }
    try {
      client.cacheControl(ITerminologyClientN.CacheControlMode.END_CACHE, null);
    } catch (Exception e) {
      // best effort
    } finally {
      lock.lock();
      try {
        // the client last: whatever it does, the session doesn't stay STARTING
        noCache();
        client.setCacheId(null);
      } finally {
        lock.unlock();
      }
    }
  }

  public SessionState getState() {
    return state;
  }

  /** whether requests use a server cache now */
  public boolean isActive() {
    return state == SessionState.ACTIVE;
  }

  /** the id of the cache in use, or null */
  public String getCacheId() {
    return state == SessionState.ACTIVE ? cacheId : null;
  }

  /**
   * Whether the server holds the resource with this key, as far as is known now. A snapshot, for reporting and tests:
   * a request must not decide on it (that is {@link #execute}'s job, under the lock)
   */
  public boolean isHeld(String key) {
    lock.lock();
    try {
      return state == SessionState.ACTIVE && holdings.get(key) == PRESENT;
    } finally {
      lock.unlock();
    }
  }

  // ---- a request ------------------------------------------------------------------------------------------------

  /**
   * Make a request, following the rules above: prepare, admit, send, complete, as many times as rule 3 and restarts
   * need (at most {@link #MAX_SESSION_RETRIES} more).
   *
   * @param client  the client the request is sent with: the coordinator's own
   * @param request the request
   * @param logger  where a restart is reported, and the decisions logged (debug), or null
   * @return the answer, accepted
   * @throws RuntimeException the server's error (or the client's), once the coordinator has done with it
   */
  public <T> T execute(ITerminologyClientN client, Request<T> request, ILoggingService logger) {
    retryFailedStart(client, logger);
    int again = 0;
    boolean asked = false;
    for (int attempt = 0; ; attempt++) {
      Collection<String> needs = request.prepare(attempt);
      Ticket ticket = admit(needs, request.refersTo());
      T answer = null;
      RuntimeException error = null;
      Boolean added;
      boolean mayRetry = again < MAX_SESSION_RETRIES;
      // what the server says about the cache in its answer (X-Cache-Added), reported by the HTTP layer on this thread
      try (ResponseHeaderWatch watch = ResponseHeaderWatch.open(TerminologyClientContext.CACHE_ID_HEADER, ticket.cacheId, TerminologyClientContext.CACHE_ADDED_HEADER)) {
        try {
          // from here on, complete() must be reached, or the ticket's claims and its in-flight count are never given
          // back, and everyone waiting for them waits for ever
          logDecision(ticket, logger);
          answer = request.send(ticket.byReference);
        } catch (RuntimeException e) {
          error = e;
        } catch (Error e) {
          // not an answer: give the claims back, so no one waits for them for ever
          complete(client, ticket, e, Boolean.FALSE, null, false, logger);
          throw e;
        }
        added = cacheAdded(watch);
      }
      Set<String> held = null;
      if (error != null && !asked && !ticket.claims.isEmpty() && TerminologyClientContext.isResendRefused(error)) {
        asked = true; // once: if it is refused again, that's the caller's error
        try {
          // the ticket is still in flight, so this is the cache the request was sent with, and no one else sends what
          // it claims meanwhile
          held = askWhatIsHeld(client);
        } catch (Error e) {
          complete(client, ticket, e, Boolean.FALSE, null, false, logger);
          throw e;
        }
      }
      Outcome outcome = complete(client, ticket, error, added, held, mayRetry, logger);
      if (outcome == Outcome.ACCEPTED) {
        return answer;
      }
      if (outcome == Outcome.FAILED) {
        throw error;
      }
      if (held != null) {
        continue; // the cache isn't lost: this doesn't count towards MAX_SESSION_RETRIES
      }
      again++; // (once it may not retry, complete() doesn't answer AGAIN: "cache gone" is the caller's error)
    }
  }

  /** rules 1 and 2: wait while the session starts, and for any resource another request is uploading */
  private Ticket admit(Collection<String> needs, Collection<String> refersTo) {
    lock.lock();
    try {
      while (true) {
        while (state == SessionState.STARTING) {
          awaitToBeAdmitted();
        }
        if (state != SessionState.ACTIVE || (needs.isEmpty() && refersTo.isEmpty())) {
          // no cache, or nothing to decide: everything goes as it was built
          return issue(Collections.emptySet(), Collections.emptySet());
        }
        boolean conflict = false;
        for (String key : needs) {
          Ticket holder = holdings.get(key);
          if (holder != null && holder != PRESENT) {
            conflict = true;
            break;
          }
        }
        if (conflict) {
          // nothing has been claimed yet, so there is nothing to give back: wait until something is settled, then
          // look again (all or nothing)
          awaitToBeAdmitted();
          continue;
        }
        Set<String> claims = new LinkedHashSet<>();
        Set<String> byReference = new LinkedHashSet<>();
        for (String key : needs) {
          if (holdings.get(key) == PRESENT) {
            byReference.add(key);
          } else {
            claims.add(key);
          }
        }
        for (String key : refersTo) {
          // only what is there now: one on its way is nothing to wait for, since the request doesn't send it
          if (holdings.get(key) == PRESENT) {
            byReference.add(key);
          }
        }
        Ticket ticket = issue(claims, byReference);
        for (String key : claims) {
          holdings.put(key, ticket);
        }
        return ticket;
      }
    } finally {
      lock.unlock();
    }
  }

  /**
   * Wait, before admission, for something to change. Lock held, and nothing claimed. Interruptible, so that a thread
   * pool can be stopped while its threads wait to send (an interrupted request fails, with the thread's interrupt
   * status set). There's no time limit: what it waits for - a request in flight, a cache being started - ends when the
   * server answers or the HTTP timeout passes.
   * <p>
   * The other waits aren't interruptible: they are made with the session STARTING, and leaving one would leave every
   * other request waiting for ever. They too only wait for requests in flight, which the HTTP timeout ends
   */
  private void awaitToBeAdmitted() {
    try {
      changed.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new FHIRException("Interrupted while waiting to send a request to the terminology server");
    }
  }

  /** a ticket in the current generation, counted in flight. Lock held */
  private Ticket issue(Set<String> claims, Set<String> byReference) {
    Ticket ticket = new Ticket(generation, cacheId, claims, byReference);
    inFlight.merge(generation, 1, Integer::sum);
    return ticket;
  }

  /**
   * The request's answer (error null) or error is in: give back its in-flight count, and decide what happens to the
   * answer (rule 3), to its claims, and - for "cache gone" - to the session.
   *
   * @param added    what the server said in X-Cache-Added: whether the request added what it sent to the cache. null
   *                 if it didn't say
   * @param held     what the server says the cache holds, if it refused the request because it sent something the cache
   *                 has already, and was asked. Otherwise null
   * @param mayRetry whether the request may be made again. If not, "cache gone" is the caller's error, and the cache
   *                 isn't replaced now: the next request finds it gone, and replaces it then
   */
  private Outcome complete(ITerminologyClientN client, Ticket ticket, Throwable error, Boolean added, Set<String> held, boolean mayRetry, ILoggingService logger) {
    String lost = null;
    lock.lock();
    try {
      inFlight.merge(ticket.generation, -1, Integer::sum);
      if (inFlight.get(ticket.generation) <= 0) {
        inFlight.remove(ticket.generation);
      }
      changed.signalAll();
      if (held != null) {
        // refused, for sending something the cache has: nothing was done. Record what it has, and go again, with that
        // by reference (or, if the cache was replaced or lost meanwhile, as the session then is)
        for (String key : ticket.claims) {
          if (holdings.get(key) == ticket && held.contains(key)) {
            holdings.put(key, PRESENT);
          }
        }
        dropClaims(ticket);
        return Outcome.AGAIN;
      }
      if (ticket.generation != generation) {
        // the cache this request was sent with has been replaced since: its claims went with the holdings when the
        // generation changed. Rule 3: if it found the cache gone too, it goes again, with the new one. Otherwise the
        // server answered it with the cache it was sent with, and that stands - a timeout or a 5xx isn't sent again
        if (error != null && mayRetry && TerminologyClientContext.isCacheGone(error)) {
          return Outcome.AGAIN;
        }
        return error == null ? Outcome.ACCEPTED : Outcome.FAILED;
      }
      // the server said whether it added what the request sent; if it didn't say, an answer means it did
      if (added != null ? added : error == null) {
        for (String key : ticket.claims) {
          if (holdings.get(key) == ticket) {
            holdings.put(key, PRESENT);
          }
        }
      } else {
        dropClaims(ticket);
      }
      if (error == null) {
        return Outcome.ACCEPTED;
      }
      boolean gone = TerminologyClientContext.isCacheGone(error);
      if (gone && mayRetry && state == SessionState.STARTING) {
        // the cache is being ended (see end()): wait for that, and go again
        return Outcome.AGAIN;
      }
      if (state != SessionState.ACTIVE || !mayRetry || !gone) {
        return Outcome.FAILED;
      }
      lost = cacheId;
      setState(SessionState.STARTING);
      newGeneration();
      while (inFlight.containsKey(ticket.generation)) {
        changed.awaitUninterruptibly();
      }
      try {
        client.setCacheId(null);
      } catch (RuntimeException | Error e) {
        noCache(); // or everyone would wait for ever for the new one
        throw e;
      }
    } finally {
      lock.unlock();
    }
    try {
      if (logger != null) {
        logger.logMessage("Terminology server " + client.getAddress() + " no longer has the cache " + lost + " (" + error.getMessage() + "); starting a new cache, and sending the request again");
      }
    } finally {
      // the session is STARTING: whatever happened, a cache is started (or not), so the session leaves it
      startNewCache(client, logger, false);
    }
    if (TerminologyClientContext.isCacheTooBig(error)) {
      // this client's doing: it says nothing about the server, or how it has been
      return Outcome.AGAIN;
    }
    // not under the lock, and with the session started again: they take locks of their own
    List<LostCacheListener> tell;
    synchronized (listeners) {
      tell = new ArrayList<>(listeners);
    }
    for (LostCacheListener listener : tell) {
      listener.serverCacheLost();
    }
    return Outcome.AGAIN;
  }

  /**
   * What the server said in X-Cache-Added, in its answer to the request: TRUE, it added what the request sent to the
   * cache; FALSE, it added none of it; null, it didn't say - no answer came, or the answer had no X-Cache-Added (from
   * a server from before it, or from a proxy), or one that isn't true or false
   */
  static Boolean cacheAdded(ResponseHeaderWatch watch) {
    String value = watch.isAnswered() ? watch.getValue() : null;
    if (value == null) {
      return null;
    }
    value = value.trim();
    if ("true".equalsIgnoreCase(value)) {
      return Boolean.TRUE;
    }
    if ("false".equalsIgnoreCase(value)) {
      return Boolean.FALSE;
    }
    return null;
  }

  /**
   * {@code $cache-control?mode=list}: the keys of what the client's cache holds (none, if the server no longer has the
   * cache), or null if the server didn't say. Not under the lock: it's a request to the server
   */
  private static Set<String> askWhatIsHeld(ITerminologyClientN client) {
    try {
      Parameters res = client.cacheControl(ITerminologyClientN.CacheControlMode.LIST_CACHE, null);
      if (res == null || !res.hasParameter("valid")) {
        return null; // it doesn't support this
      }
      Set<String> held = new HashSet<>();
      for (Parameters.ParametersParameterComponent p : res.getParameterList()) {
        if ("resource".equals(p.getName())) {
          String type = null;
          String url = null;
          for (Parameters.ParametersParameterComponent part : p.getPartList()) {
            if ("type".equals(part.getName()) && part.hasValue()) {
              type = part.getValue().primitiveValue();
            } else if ("url".equals(part.getName()) && part.hasValue()) {
              url = part.getValue().primitiveValue();
            }
          }
          if (type != null && url != null) {
            held.add(TerminologyClientContext.cacheKey(type, url));
          }
        }
      }
      return held;
    } catch (Exception e) {
      return null; // the refusal is what the caller needs to know about
    }
  }

  /** the ticket's claims are not on the server (as far as is known). Lock held */
  private void dropClaims(Ticket ticket) {
    for (String key : ticket.claims) {
      if (holdings.get(key) == ticket) {
        holdings.remove(key);
      }
    }
  }

  /** a new generation, which holds nothing: every ticket issued before it is stale (rule 3). Lock held */
  private void newGeneration() {
    generation++;
    holdings.clear();
    changed.signalAll();
  }

  /** there is no cache, and none is being started. Lock held */
  private void noCache() {
    cacheId = null;
    started = false;
    setState(SessionState.NONE);
  }

  /** Lock held */
  private void setState(SessionState s) {
    state = s;
    changed.signalAll();
  }

  /**
   * Wait until no request is between its admission and its answer. Lock held, with the session STARTING, so that none
   * is admitted meanwhile
   */
  private void awaitNoneInFlight() {
    while (!inFlight.isEmpty()) {
      changed.awaitUninterruptibly();
    }
  }

  /** Lock held */
  private void awaitNotStarting() {
    while (state == SessionState.STARTING) {
      changed.awaitUninterruptibly();
    }
  }

  /**
   * Start a cache on the server, with the session STARTING (so that no one else uses the client meanwhile), and make
   * the session ACTIVE with it, or NONE if it couldn't be started. Not under the lock: it's a request to the server.
   * <p>
   * The cache asked for is <i>unsealed</i>: resources are added to it as they are first sent, so it has to be allowed
   * to grow after it is made. The protocol default is sealed, so sealed=false is asked for explicitly. The body is R5
   * Parameters; the R3/R4 clients convert it down before sending.
   *
   * @param retry whether this follows a try that failed: if it fails too, that isn't news
   */
  private void startNewCache(ITerminologyClientN client, ILoggingService logger, boolean retry) {
    String id = null;
    try {
      id = requestNewCache(client, logger, retry);
    } finally {
      // always: the session must not stay STARTING, whatever went wrong (an Error, a logger that throws)
      lock.lock();
      try {
        // first, so that this is how it stays if the client throws
        noCache();
        startFailed = id == null;
        startFailedAt = System.nanoTime();
        if (id != null) {
          // (with none, the client has none: it never had one, or a restart took the old one off)
          client.setCacheId(id);
          cacheId = id;
          started = true;
          setState(SessionState.ACTIVE);
        }
      } finally {
        lock.unlock();
      }
    }
  }

  /** {@code $cache-control?mode=start}: the new cache's id, or null. Not under the lock */
  private String requestNewCache(ITerminologyClientN client, ILoggingService logger, boolean retry) {
    String id = null;
    try {
      Parameters body = new Parameters();
      body.addParameter("sealed", false);
      Parameters res = client.cacheControl(ITerminologyClientN.CacheControlMode.START_CACHE, body);
      id = (res != null && res.hasParameter("cache-id")) ? res.getParameterValue("cache-id").primitiveValue() : null;
      if (id != null && id.isEmpty()) {
        id = null;
      }
      if (id == null) {
        logStartFailed(logger, retry, "Terminology server " + client.getAddress() + " advertised $cache-control but $cache-control?mode=start returned no cache-id; " + UNTIL_IT_STARTS);
      } else if (retry && logger != null) {
        logger.logMessage("Started a terminology cache on " + client.getAddress());
      }
    } catch (Exception e) {
      logStartFailed(logger, retry, "Unable to start a terminology cache on " + client.getAddress() + " via $cache-control (" + e.getMessage() + "); " + UNTIL_IT_STARTS);
    }
    return id;
  }

  private static final String UNTIL_IT_STARTS = "requests go without one, and it will be tried again each minute";

  /** once: when it's tried again and fails again, only the debug log says so */
  private static void logStartFailed(ILoggingService logger, boolean retry, String message) {
    if (logger != null) {
      if (retry) {
        logger.logDebugMessage(ILoggingService.LogCategory.CONTEXT, message);
      } else {
        logger.logMessage(message);
      }
    }
  }

  private static void logDecision(Ticket ticket, ILoggingService logger) {
    if (logger != null && !(ticket.claims.isEmpty() && ticket.byReference.isEmpty())) {
      logger.logDebugMessage(ILoggingService.LogCategory.CONTEXT, "tx request: sent in full " + ticket.claims + ", by reference " + ticket.byReference);
    }
  }
}
