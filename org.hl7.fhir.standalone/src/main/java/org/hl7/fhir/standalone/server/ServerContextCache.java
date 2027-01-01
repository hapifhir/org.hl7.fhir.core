package org.hl7.fhir.standalone.server;

import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.utilities.VersionUtilities;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * The worker contexts that a server has open. The services get their contexts from here, and never make or close one
 * themselves:
 *
 * <pre>
 * try (ServerContextCache.Lease lease = cache.acquire(base, List.of("hl7.fhir.us.core#6.1.0"), settings)) {
 *   ... lease.getContext() ...
 * }
 * </pre>
 *
 * Everyone who asks for the same packages and settings gets the same context, at the same time. So a service mustn't add
 * resources to it (its settings can't be changed). And it mustn't keep it after the lease is closed. If there's a context
 * with the packages but not the settings, the new one is copied from it, which is much quicker than starting again.
 *
 * <h2>What is kept</h2>
 * There's a limit to how many contexts there are, including the ones that are being made. When there are that many, the
 * one that's worth least is closed to make room for a new one. If they're all in use, whoever wants a new one waits for
 * one to be released, and if that takes too long, gets a BusyException. So a service shouldn't acquire a context while it
 * holds another: if enough threads did that, they would all be waiting for each other.
 *
 * Contexts are also closed when memory is short (see HeapMonitor): the ones that are worth least, a quarter of
 * them at a time, and the packages that no context is using any more are unloaded. What a context is worth is how often
 * it's used, where a use counts for half as much after each half life: so one that was popular once gives way in
 * the end to one that is in use now. A context that is leased is never closed: if there aren't enough others, the rest
 * are closed as their leases are.
 *
 * Memory is checked when a context is acquired or released, since that's when what is in use changes.
 *
 * If the packages weren't asked for by exact version (no version, a wildcard, current or dev), what that means
 * changes, so a context like that is only handed out for so long, and then a new one is made.
 *
 * <h2>Threads</h2>
 * Thread safe. Threads that ask for the same context while it's being made wait for it, and if it can't be made, they
 * all get the error. The next to ask after that tries again. Making one context doesn't hold up the use of others
 */
@Slf4j
public class ServerContextCache implements AutoCloseable {

  /** All the contexts there can be are in use, and none was released in time. Trying again later may work */
  public static class BusyException extends FHIRException {
    private static final long serialVersionUID = 1L;

    BusyException(String message) {
      super(message);
    }
  }

  private record Key(ServerBaseContext base, List<String> packages, ServerContextSettings settings) {
    boolean samePackages(Key other) {
      return base == other.base && packages.equals(other.packages);
    }
  }

  private class Entry {
    private final Key key;
    private final CompletableFuture<ServerWorkerContext> context = new CompletableFuture<>();
    private final long created; // or what it was copied from was
    private final boolean exact;
    // guarded by lock:
    private int leases;
    private double uses; // as at lastUsed: see usesAt()
    private long lastUsed;
    private boolean counted = true; // in open
    private boolean dropped; // it isn't in the cache any more, and is closed when the last lease is

    private Entry(Key key, long now, long created) {
      this.key = key;
      this.created = created;
      this.lastUsed = now;
      this.exact = key.packages.stream().allMatch(ServerContextCache::isExact);
    }

    private double usesAt(long now) {
      return uses * Math.pow(0.5, (double) (now - lastUsed) / halfLife);
    }

    private void use(long now) {
      uses = usesAt(now) + 1;
      lastUsed = now;
      leases++;
    }
  }

  /** The use of a context, until it's closed */
  public final class Lease implements AutoCloseable {
    private final Entry entry;
    private final ServerWorkerContext context;
    private final AtomicBoolean closed = new AtomicBoolean();

    private Lease(Entry entry, ServerWorkerContext context) {
      this.entry = entry;
      this.context = context;
    }

    public ServerWorkerContext getContext() {
      if (closed.get()) {
        throw new IllegalStateException("The lease on this context has been closed");
      }
      return context;
    }

    /** Closing it again does nothing */
    @Override
    public void close() {
      if (closed.compareAndSet(false, true)) {
        release(entry);
      }
    }
  }

  /**
   * A context that is open, for reporting
   *
   * @param packages what was asked for
   * @param settings what else was asked for
   * @param leases how many are using it now
   * @param uses how often it's used: what decides which is closed first
   */
  public record ContextStatus(String fhirVersion, List<String> packages, ServerContextSettings settings, int leases, double uses) {}

  private final int maxContexts;
  private final Duration maxWait;
  private final HeapMonitor monitor;
  private final long halfLife; // all times are in nanoseconds
  private final long inexactLifetime;
  private final LongSupplier clock;

  private final Object lock = new Object(); // guards what follows. Never held while a context is made or closed
  private final Map<Key, Entry> entries = new HashMap<>();
  private int open; // how many contexts there are, with the ones being made, and the dropped ones that are still leased
  private int owed; // how many more to close, when they can be
  private boolean closed;

  /**
   * @param maxContexts how many contexts there can be at once, for all the base contexts
   * @param maxWait how long to wait for one to be released when they're all in use
   * @param heapThreshold how much of the heap can still be in use after a garbage collection before contexts are
   *   closed: 0 to 1, e.g. 0.75
   * @param halfLife how long it takes for a use of a context to count for half as much
   * @param inexactLifetime how long to keep handing out a context that wasn't asked for by exact versions
   */
  public ServerContextCache(int maxContexts, Duration maxWait, double heapThreshold, Duration halfLife, Duration inexactLifetime) {
    this(maxContexts, maxWait, new HeapMonitor(heapThreshold), halfLife, inexactLifetime, System::nanoTime);
  }

  ServerContextCache(int maxContexts, Duration maxWait, HeapMonitor monitor, Duration halfLife, Duration inexactLifetime, LongSupplier clock) {
    if (halfLife.isZero() || halfLife.isNegative()) {
      throw new IllegalArgumentException("The half life has to be more than nothing");
    }
    if (maxContexts < 1) {
      throw new IllegalArgumentException("There has to be room for at least one context");
    }
    this.maxContexts = maxContexts;
    this.maxWait = maxWait;
    this.monitor = monitor;
    this.halfLife = halfLife.toNanos();
    this.inexactLifetime = inexactLifetime.toNanos();
    this.clock = clock;
  }

  /** With the settings of the base context */
  public Lease acquire(ServerBaseContext base, Collection<String> packages) throws IOException, FHIRException {
    return acquire(base, packages, ServerContextSettings.NONE);
  }

  /**
   * Gets a context to use, making it if there isn't one already. Close the lease when finished with it
   *
   * @param base the context to make it from, if it has to be made
   * @param packages the packages it's to have: id#version, or just id for the latest version. The order doesn't matter
   * @param settings what the request says about language and expansion parameters
   * @throws BusyException if there are as many contexts as there can be, and they all stay in use for too long
   */
  public Lease acquire(ServerBaseContext base, Collection<String> packages, ServerContextSettings settings) throws IOException, FHIRException {
    // in order, so that the context that's made doesn't depend on who asked for it first
    Key key = new Key(Objects.requireNonNull(base, "base"), List.copyOf(new TreeSet<>(packages)), Objects.requireNonNull(settings, "settings"));
    checkMemory();
    long start = System.nanoTime(); // not the clock: this is for waiting, which is in real time
    while (true) {
      Entry entry;
      Entry source = null; // what to copy
      boolean make = false;
      List<ServerWorkerContext> toClose = new ArrayList<>();
      synchronized (lock) {
        if (closed) {
          throw new IllegalStateException("The context cache has been closed");
        }
        long now = clock.getAsLong();
        entry = entries.get(key);
        if (entry != null && isOutOfDate(entry, now)) {
          drop(entry, toClose);
          entry = null;
        }
        if (entry == null && makeRoom(now, toClose)) {
          source = findSource(key, now);
          if (source != null) {
            source.leases++; // but it's not a use
          }
          entry = new Entry(key, now, source == null ? now : source.created);
          entries.put(key, entry);
          open++;
          make = true;
        }
        if (entry != null) {
          entry.use(now);
        } else if (toClose.isEmpty()) {
          waitForRoom(start);
        }
      }
      for (ServerWorkerContext c : toClose) {
        c.close();
      }
      if (entry != null) {
        return new Lease(entry, make ? make(entry, source) : waitFor(entry));
      }
    }
  }

  /** Holding lock */
  private boolean isOutOfDate(Entry entry, long now) {
    return !entry.exact && entry.context.isDone() && now - entry.created >= inexactLifetime;
  }

  /**
   * Holding lock
   *
   * @return whether there's room for another context. If there wasn't, the one that's worth least makes way
   */
  private boolean makeRoom(long now, List<ServerWorkerContext> toClose) {
    if (open >= maxContexts) {
      entries.values().stream().filter(e -> e.leases == 0).min(Comparator.comparingDouble(e -> e.usesAt(now)))
        .ifPresent(e -> drop(e, toClose));
    }
    return open < maxContexts;
  }

  /** Holding lock. @return one that has the same packages, if there is one */
  private Entry findSource(Key key, long now) {
    for (Entry e : entries.values()) {
      if (e.key.samePackages(key) && e.context.isDone() && !isOutOfDate(e, now)) {
        return e;
      }
    }
    return null;
  }

  /** Holding lock, which is let go of while waiting. Returns when it's worth looking again */
  private void waitForRoom(long start) throws FHIRException {
    long left = maxWait.toNanos() - (System.nanoTime() - start);
    if (left <= 0) {
      throw new BusyException("The server is busy: all " + maxContexts + " contexts are in use");
    }
    try {
      lock.wait(left / 1000000 + 1);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new FHIRException("Interrupted while waiting for a context to be released");
    }
  }

  private ServerWorkerContext make(Entry entry, Entry source) throws IOException, FHIRException {
    Throwable failure = null;
    try {
      ServerWorkerContext res = source == null ? entry.key.base.createWorkerContext(entry.key.packages, entry.key.settings)
        : source.context.join().copyWithSettings(entry.key.settings);
      entry.context.complete(res);
      return res;
    } catch (IOException | RuntimeException | Error e) {
      failure = e;
      throw e;
    } finally {
      if (failure != null) {
        synchronized (lock) {
          entries.remove(entry.key, entry);
          entry.dropped = true;
          noLongerOpen(entry); // there's nothing to close, whoever has asked for it
        }
        entry.context.completeExceptionally(failure);
      }
      if (source != null) {
        release(source);
      }
    }
  }

  private ServerWorkerContext waitFor(Entry entry) throws FHIRException {
    try {
      return entry.context.get();
    } catch (InterruptedException e) {
      release(entry); // the context is still made, for the others
      Thread.currentThread().interrupt();
      throw new FHIRException("Interrupted while waiting for a context to be made");
    } catch (ExecutionException e) {
      // not the same exception: it has another thread's stack trace
      throw new FHIRException("Unable to make a context with " + entry.key.packages + ": " + e.getCause().getMessage(), e.getCause());
    }
  }

  private void release(Entry entry) {
    ServerWorkerContext toClose = null;
    synchronized (lock) {
      entry.leases--;
      if (entry.leases == 0) {
        if (entry.dropped) {
          toClose = entry.context.getNow(null);
          noLongerOpen(entry);
        } else {
          lock.notifyAll(); // it can make way for another now
        }
      }
    }
    if (toClose != null) {
      toClose.close();
    }
    checkMemory();
  }

  /**
   * Takes an entry out of the cache. Holding lock
   *
   * @param toClose if nothing is using the context, it's added to this, to be closed when not holding lock. Otherwise
   *   it's closed when its last lease is
   */
  private void drop(Entry entry, List<ServerWorkerContext> toClose) {
    entries.remove(entry.key, entry);
    entry.dropped = true;
    if (entry.leases == 0) {
      toClose.add(entry.context.getNow(null));
      noLongerOpen(entry);
    }
  }

  /** Holding lock */
  private void noLongerOpen(Entry entry) {
    if (entry.counted) {
      entry.counted = false;
      open--;
      lock.notifyAll();
    }
  }

  private void checkMemory() {
    HeapMonitor.Reading reading = monitor.read();
    List<ServerWorkerContext> toClose = new ArrayList<>();
    Set<ServerPackageManager> managers = new HashSet<>();
    synchronized (lock) {
      if (reading == HeapMonitor.Reading.PRESSURE) {
        owed = (entries.size() + 3) / 4;
        // even if no context can be closed, there may be packages that aren't in use
        entries.keySet().forEach(k -> managers.add(k.base.getPackages()));
      } else if (reading == HeapMonitor.Reading.OK) {
        owed = 0;
      }
      if (owed > 0) {
        long now = clock.getAsLong();
        List<Entry> idle = new ArrayList<>(entries.values().stream().filter(e -> e.leases == 0).toList());
        idle.sort(Comparator.comparingDouble(e -> e.usesAt(now)));
        for (Entry e : idle.subList(0, Math.min(owed, idle.size()))) {
          log.info("Memory is short: closing the context for " + e.key.base.getFHIRVersion() + " with " + e.key.packages + " (" + e.key.settings + ")");
          drop(e, toClose);
          managers.add(e.key.base.getPackages());
          owed--;
        }
      }
    }
    for (ServerWorkerContext c : toClose) {
      c.close();
    }
    for (ServerPackageManager m : managers) {
      m.unloadUnused();
    }
  }

  private static boolean isExact(String id) {
    int i = id.indexOf('#');
    return i != -1 && VersionUtilities.isSemVer(id.substring(i + 1), false);
  }

  /**
   * @return the contexts that are open or being made, the most used first
   */
  public List<ContextStatus> getStatus() {
    synchronized (lock) {
      long now = clock.getAsLong();
      return entries.values().stream()
        .map(e -> new ContextStatus(e.key.base.getFHIRVersion(), e.key.packages, e.key.settings, e.leases, e.usesAt(now)))
        .sorted(Comparator.comparingDouble(ContextStatus::uses).reversed()).toList();
    }
  }

  /**
   * For when the server is shutting down. Closes the contexts that aren't leased now, and the others when their leases
   * are closed. No more are handed out. The base contexts can be closed once all of them have been
   */
  @Override
  public void close() {
    List<ServerWorkerContext> toClose = new ArrayList<>();
    synchronized (lock) {
      closed = true;
      lock.notifyAll(); // anyone who is waiting for room
      for (Entry e : new ArrayList<>(entries.values())) {
        drop(e, toClose);
      }
    }
    for (ServerWorkerContext c : toClose) {
      c.close();
    }
  }
}
