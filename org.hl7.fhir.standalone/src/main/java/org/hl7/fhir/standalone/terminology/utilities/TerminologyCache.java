package org.hl7.fhir.standalone.terminology.utilities;

/*
  Copyright (c) 2011+, HL7, Inc.
  All rights reserved.

  Redistribution and use in source and binary forms, with or without modification, 
  are permitted provided that the following conditions are met:

 * Redistributions of source code must retain the above copyright notice, this 
     list of conditions and the following disclaimer.
 * Redistributions in binary form must reproduce the above copyright notice, 
     this list of conditions and the following disclaimer in the documentation 
     and/or other materials provided with the distribution.
 * Neither the name of HL7 nor the names of its contributors may be used to 
     endorse or promote products derived from this software without specific 
     prior written permission.

  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND 
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED 
  WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. 
  IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, 
  INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT 
  NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR 
  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, 
  WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) 
  ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE 
  POSSIBILITY OF SUCH DAMAGE.

 */


import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.core.formats.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.TerminologyServiceErrorClass;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.terminology.*;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.json.model.JsonNull;
import org.hl7.fhir.utilities.json.model.JsonProperty;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.utilities.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.*;
import javax.annotation.Nullable;

/**
 * This implements a two level cache. 
 *  - a temporary cache for remembering previous local operations
 *  - a persistent cache for remembering tx server operations
 *  
 * the cache is a series of pairs: a map, and a list. the map is the loaded cache, the list is the persistent cache, carefully maintained in order for version control consistency
 *
 * <h2>Where the cache lives</h2>
 *
 * <p>A cache is either memory only, or kept in a folder, and which it is is decided when it
 * is created. A null folder (or the legacy "n/a") means memory only: nothing is read from disk,
 * nothing is written, and whatever the cache learned is gone when it is. <b>There is no
 * implicit default folder.</b> Up to 2026-09 a null folder quietly meant
 * {@code [tmp]/default-tx-cache}, so every worker context - including the throwaway one each
 * context creates before its real cache is set - read and registered that folder, tests
 * depended on whatever an earlier run had left in it, and one folder was shared by every FHIR
 * version.
 *
 * <p>A caller that wants the old shared location asks for it explicitly with
 * {@link #defaultFolder(String)}, which is now per FHIR version ({@code [tmp]/default-tx-cache/r4}
 * etc). The validator CLI does this when it isn't given {@code -txCache}.
 *
 * <p>A folder backed cache writes coalesced saves (see {@link #SAVE_DELAY_MS}); entries
 * waiting out the window are written by {@link #save()}, {@link #unload()}, the next store past
 * the window, or the shutdown hook - or by a background thread, if the cache was created with
 * deferred flush (see {@link #deferredFlush}). Otherwise, a cache that is dropped without being
 * saved loses them.
 *
 * <h2>Threads</h2>
 *
 * <p>A worker context's terminology operations run on many threads at once, and they all use its one cache. Everything
 * this class holds in memory is read and changed under {@code lock} (the context's lock): the named caches and what
 * their entries depend on, the server ids, and the value sets and code systems fetched from servers. The files that
 * record the last two - servers.ini and the externals files - are written from a copy taken under the lock; the
 * externals files outside it, in the order the copies were taken, so an older copy never overwrites a newer one. The
 * capability statement caches have their own lock (see {@link CommonsTerminologyCapabilitiesCache}).
 *
 * <p>What is handed out is safe to read in any thread, because it can't be changed. Expansions, and the capability
 * statements, are frozen (see {@link Base#freeze()}) as they are cached or read from disk, and every caller gets the
 * same one: {@link #cacheExpansion} freezes what it is given, so that the caller that worked it out can't change it
 * either. To change one, copy() it. The properties from a $lookup are unmodifiable. A validation result is not shared:
 * what is held is frozen, and each caller gets a copy that it can change. The same goes for the fetched value sets and
 * code systems - a new copy each time, which the context freezes when it registers it.
 *
 * <p>What is not for concurrent use, by the worker context's threading model: creating the cache, {@link #clear()},
 * and {@link #unload()}. Unloading is terminal - the whole terminology subsystem is being shut down (the IG publisher
 * does it to reclaim memory; a server would only do it as it closes): a copy of the context that shares this cache
 * can't use it afterwards.
 *
 * <p>A named cache is written to disk outside the lock, so a save doesn't hold up the other threads. The thread that
 * saves it claims it under the lock ({@link NamedCache#saving}), so only one thread writes a file at a time; reads the
 * file, if another process has changed it; takes the entries to write, and merges in what it read, under the lock; and
 * then writes them. An entry doesn't change once it is held, so it can be written without the lock. What is stored or
 * removed meanwhile is for the next save. A store never waits for a save that another thread is doing, but
 * {@link #save()}, {@link #clear()} and {@link #unload()} do. That wait is on the lock itself, not on a second one, so
 * it can't deadlock with a thread that holds the lock.
 *
 * @author graha
 *
 */

@Slf4j
public class TerminologyCache {

  // writes the properties of a $lookup result into the cache files - without escaping <, >, = and ', so they stay readable
  private static final Gson PROPERTIES_GSON = new GsonBuilder().disableHtmlEscaping().create();

  public static class SourcedCodeSystem {
    private String server;
    private CodeSystem cs;
    
    public SourcedCodeSystem(String server, CodeSystem cs) {
      super();
      this.server = server;
      this.cs = cs;
    }
    public String getServer() {
      return server;
    }
    public CodeSystem getCs() {
      return cs;
    } 
  }


  public static class SourcedCodeSystemEntry {
    private String server;
    private String filename;
    /** the code system itself, if it isn't in a file: the cache has no folder, or this isn't to be saved */
    private CodeSystem resource;
    
    public SourcedCodeSystemEntry(String server, String filename) {
      super();
      this.server = server;
      this.filename = filename;
    }
    public String getServer() {
      return server;
    }
    public String getFilename() {
      return filename;
    }    
  }

  
  public static class SourcedValueSet {
    private String server;
    private ValueSet vs;
    
    public SourcedValueSet(String server, ValueSet vs) {
      super();
      this.server = server;
      this.vs = vs;
    }
    public String getServer() {
      return server;
    }
    public ValueSet getVs() {
      return vs;
    } 
  }

  public static class SourcedValueSetEntry {
    private String server;
    private String filename;
    /** the value set itself, if it isn't in a file: the cache has no folder, or this isn't to be saved */
    private ValueSet resource;
    
    public SourcedValueSetEntry(String server, String filename) {
      super();
      this.server = server;
      this.filename = filename;
    }
    public String getServer() {
      return server;
    }
    public String getFilename() {
      return filename;
    }    
  }

  public static final boolean TRANSIENT = false;
  public static final boolean PERMANENT = true;
  private static final String NAME_FOR_NO_SYSTEM = "all-systems";
  private static final String ENTRY_MARKER = "-------------------------------------------------------------------------------------";
  private static final String BREAK = "####";
  private static final String CACHE_FILE_EXTENSION = ".cache";
  /**
   * Extension of the partner file that carries a cache file's nonce: {@code foo.cache} is
   * accompanied by {@code foo.cache.nonce}. The nonce is a fresh random value written on every
   * save, used to detect that someone else has rewritten the cache since we last read or wrote
   * it.
   *
   * <p>It lives beside the cache rather than in a header line inside it because cache folders
   * are routinely kept in version control - core's own test txCache, IG repositories, the
   * auto-builder's cache repo - and a value that changes on every save would turn every run
   * into a diff of every file. This file is local bookkeeping only: deleting it costs one
   * extra merge and nothing else, and a repository holding a cache folder should ignore
   * {@code *.cache.nonce}. Where one does get committed it still costs nothing, because only a
   * cache that is being rewritten gets a new nonce: the partner file never changes on its own.
   *
   * <p>Deliberately does not end in {@link #CACHE_FILE_EXTENSION}, so {@link #load()} does not
   * mistake it for a cache.
   */
  private static final String NONCE_FILE_EXTENSION = ".cache.nonce";

  /**
   * Suffix for the scratch file a save writes into before swapping it over the real one.
   * Deliberately does not end in {@link #CACHE_FILE_EXTENSION}, so {@link #load()} skips
   * any that a hard kill left behind.
   */
  private static final String TEMP_FILE_EXTENSION = ".tmp";
  private static final String CAPABILITY_STATEMENT_TITLE = ".capabilityStatement";
  private static final String TERMINOLOGY_CAPABILITIES_TITLE = ".terminologyCapabilities";
  private static final String FIXED_CACHE_VERSION = "5"; // last change: expansions are cached by their expansion parameters (count etc.)

  /**
   * Minimum interval between persistent saves of a single NamedCache. Writes within this
   * window are coalesced: the in-memory cache is updated immediately, and the entry is
   * flushed to disk on the first subsequent write past the window, or by an explicit
   * {@link #save()} call.
   *
   * <p>Five minutes, which is long enough that this is no longer the main way anything
   * reaches disk. Callers are expected to {@link #save()} when a unit of work finishes - the
   * validator at the end of a command, the IG publisher after validation and again at the end
   * of a build - and this window is the backstop for the long stretches in between, plus a
   * bound on how much is at risk if the process dies. A shutdown hook catches the ordinary
   * interruptions; see {@link #ensureShutdownHook}.
   */
  private static final long SAVE_DELAY_MS = 300000;

  /**
   * How long a JVM shutdown waits for pending cache entries to be written before giving up.
   */
  private static final long SHUTDOWN_SAVE_TIMEOUT_MS = 10000;

  /**
   * Whether this cache writes out entries left waiting by the {@link #SAVE_DELAY_MS} window by
   * itself, once the window closes. Decided when the cache is created, and fixed for its life.
   *
   * <p>By default it doesn't: entries that miss the window are only written by the next store
   * past the deadline, an explicit {@link #save()} or {@link #unload()}, or the shutdown hook -
   * and the shutdown hook only sees caches that are still reachable. A cache that is dropped
   * without being saved loses whatever it was holding. That is the caller's responsibility.
   *
   * <p>With deferred flush, a store that isn't written straight away schedules a write for the
   * end of the window on a shared background thread. The scheduled write holds the cache until
   * it runs, so a dropped cache is written out at most {@link #SAVE_DELAY_MS} later (or at JVM
   * shutdown, whichever comes first) and then released.
   */
  private final boolean deferredFlush;

  /**
   * The save window for this cache: {@link #SAVE_DELAY_MS}, except in tests.
   */
  private long saveDelayMs = SAVE_DELAY_MS;

  /** How long a failure to get an answer from a server is remembered, before it is asked again: see isExpired */
  public static final long FAILURE_MEMORY_MS = 10 * 60 * 1000;
  private volatile long failureMemoryMs = FAILURE_MEMORY_MS;

  /**
   * Runs deferred flushes for every cache that asked for them. One daemon thread, created on
   * first use, so that caches which don't use deferred flush never start a thread.
   */
  private static ScheduledExecutorService deferredFlusher;

  /**
   * Every cache that has a folder, so a shutdown can flush them all. Held weakly, so a cache
   * that is simply dropped without {@link #unload()} being called does not leak; synchronized,
   * because the shutdown thread walks it while the rest of the program may still be creating
   * caches.
   */
  private static final Set<TerminologyCache> liveCaches =
      Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<TerminologyCache, Boolean>()));

  /** Guarded by {@link #liveCaches}. */
  private static boolean shutdownHookAdded = false;

  /**
   * Upper bound on the number of persistent entries kept in a single NamedCache, both in
   * memory and (after the next save) on disk. Without a bound, these caches accumulate
   * entries without limit as validation/expansion results pile up over a long run - and
   * across runs, since they persist - until reloading them exhausts the heap. When the
   * limit is exceeded the oldest entries are evicted (FIFO), which both caps memory and
   * lets an already-oversized file shrink to the cap on its next save. Tune as needed;
   * entries are large (~12KB+ on disk, several times that parsed).
   */
  private static int maxEntriesPerCache = 5000;

  public static int getMaxEntriesPerCache() {
    return maxEntriesPerCache;
  }

  public static void setMaxEntriesPerCache(int value) {
    maxEntriesPerCache = value;
  }


  private SystemNameKeyGenerator systemNameKeyGenerator = new SystemNameKeyGenerator();

  public static class SubsumesResult {
    
    private Boolean result;

    protected SubsumesResult(Boolean result) {
      super();
      this.result = result;
    }

    public Boolean getResult() {
      return result;
    }
    
  }
  
  /**
   * what a server said about some of a concept's properties ($lookup with property=): their
   * values, or null if the code isn't known
   */
  public static class PropertiesResult {

    private final Map<String, List<String>> properties;

    protected PropertiesResult(Map<String, List<String>> properties) {
      super();
      this.properties = unmodifiable(properties);
    }

    /** unmodifiable: every caller that asks gets this one */
    public Map<String, List<String>> getProperties() {
      return properties;
    }

    /** an unmodifiable copy, lists and all. null for null */
    public static Map<String, List<String>> unmodifiable(Map<String, List<String>> properties) {
      if (properties == null) {
        return null;
      }
      Map<String, List<String>> res = new HashMap<>();
      for (Map.Entry<String, List<String>> e : properties.entrySet()) {
        res.put(e.getKey(), Collections.unmodifiableList(new ArrayList<>(e.getValue())));
      }
      return Collections.unmodifiableMap(res);
    }

  }

  protected SystemNameKeyGenerator getSystemNameKeyGenerator() {
    return systemNameKeyGenerator;
  }
  public class SystemNameKeyGenerator {
    public static final String SNOMED_SCT_CODESYSTEM_URL = "http://snomed.info/sct";
    public static final String RXNORM_CODESYSTEM_URL = "http://www.nlm.nih.gov/research/umls/rxnorm";
    public static final String LOINC_CODESYSTEM_URL = "http://loinc.org";
    public static final String UCUM_CODESYSTEM_URL = "http://unitsofmeasure.org";

    public static final String HL7_TERMINOLOGY_CODESYSTEM_BASE_URL = "http://terminology.hl7.org/CodeSystem/";
    public static final String HL7_SID_CODESYSTEM_BASE_URL = "http://hl7.org/fhir/sid/";
    public static final String HL7_FHIR_CODESYSTEM_BASE_URL = "http://hl7.org/fhir/";

    public static final String ISO_CODESYSTEM_URN = "urn:iso:std:iso:";
    public static final String LANG_CODESYSTEM_URN = "urn:ietf:bcp:47";
    public static final String MIMETYPES_CODESYSTEM_URN = "urn:ietf:bcp:13";

    public static final String _11073_CODESYSTEM_URN = "urn:iso:std:iso:11073:10101";
    public static final String DICOM_CODESYSTEM_URL = "http://dicom.nema.org/resources/ontology/DCM";

    public String getNameForSystem(String system) {
      final int lastPipe = system.lastIndexOf('|');
      final String systemBaseName = lastPipe == -1 ? system : system.substring(0,lastPipe);
      String systemVersion = lastPipe == -1 ? null : system.substring(lastPipe + 1);

      if (systemVersion != null) {
        if (systemVersion.startsWith("http://snomed.info/sct/")) {
          systemVersion = systemVersion.substring(23);
        }
        systemVersion = systemVersion.replace(":", "").replace("/", "").replace("\\", "").replace("?", "").replace("$", "").replace("*", "").replace("#", "").replace("%", "");
      }
      if (systemBaseName.equals(SNOMED_SCT_CODESYSTEM_URL))
        return getVersionedSystem("snomed", systemVersion);
      if (systemBaseName.equals(RXNORM_CODESYSTEM_URL))
        return getVersionedSystem("rxnorm", systemVersion);
      if (systemBaseName.equals(LOINC_CODESYSTEM_URL))
        return getVersionedSystem("loinc", systemVersion);
      if (systemBaseName.equals(UCUM_CODESYSTEM_URL))
        return getVersionedSystem("ucum", systemVersion);
      if (systemBaseName.startsWith(HL7_SID_CODESYSTEM_BASE_URL))
        return getVersionedSystem(normalizeBaseURL(HL7_SID_CODESYSTEM_BASE_URL, systemBaseName), systemVersion);
      if (systemBaseName.equals(_11073_CODESYSTEM_URN))
        return getVersionedSystem("11073", systemVersion);
      if (systemBaseName.startsWith(ISO_CODESYSTEM_URN))
        return getVersionedSystem("iso"+systemBaseName.substring(ISO_CODESYSTEM_URN.length()).replace(":", ""), systemVersion);
      if (systemBaseName.startsWith(HL7_TERMINOLOGY_CODESYSTEM_BASE_URL))
        return getVersionedSystem(normalizeBaseURL(HL7_TERMINOLOGY_CODESYSTEM_BASE_URL, systemBaseName), systemVersion);
      if (systemBaseName.startsWith(HL7_FHIR_CODESYSTEM_BASE_URL))
        return getVersionedSystem(normalizeBaseURL(HL7_FHIR_CODESYSTEM_BASE_URL, systemBaseName), systemVersion);
      if (systemBaseName.equals(LANG_CODESYSTEM_URN))
        return getVersionedSystem("lang", systemVersion);
      if (systemBaseName.equals(MIMETYPES_CODESYSTEM_URN))
        return getVersionedSystem("mimetypes", systemVersion);
      if (systemBaseName.equals(DICOM_CODESYSTEM_URL))
        return getVersionedSystem("dicom", systemVersion);
      return getVersionedSystem(systemBaseName.replace("/", "_").replace(":", "_").replace("?", "X").replace("#", "X"), systemVersion);
    }

    public String normalizeBaseURL(String baseUrl, String fullUrl) {
      return fullUrl.substring(baseUrl.length()).replace("/", "");
    }

    public String getVersionedSystem(String baseSystem, String version) {
      if (version != null) {
        return baseSystem + "_" + version;
      }
      return baseSystem;
    }
  }


  private class CacheEntry {
    private String request;
    private boolean persistent;
    /** System.nanoTime() when it was stored, for one stored in this run: a failure is only remembered for so long */
    private long storedAt;
    private ValidationResult v;
    private ValueSetExpansionOutcome e;
    private SubsumesResult s;
    private PropertiesResult p;
    /** what the answer depended on when it was stored; null for an entry written before these were kept, which is used as before */
    private Dependency[] dependencies;
    /** where it is held, so that a change to what it depends on can take it out */
    private NamedCache owner;
    private String key;
    /** read from another process's cache file: what it depends on is as that process saw it, so it is kept but not used */
    private boolean foreign;
  }

  /**
   * Something an answer depended on: a request as the {@link DependencyResolver} reads it, the url it is about, and
   * the state it had when the answer was stored
   */
  private static final class Dependency {
    private final String request;
    private final String url;
    private final String state;

    private Dependency(String request, String url, String state) {
      this.request = request;
      this.url = url;
      this.state = state;
    }
  }

  private static final Dependency[] NO_DEPENDENCIES = new Dependency[0];

  /** the state of a request that names nothing that is loaded */
  public static final String ABSENT = "-";
  /** the state of a request that names something loaded that says nothing about the answer, such as a not-present code system */
  public static final String NO_CONTENT = "~";
  /**
   * the state of a request whose resource could not be loaded. An answer stored with it is kept while it still can't
   * be, and dropped once it can; one stored with content is dropped when it can't be loaded
   */
  public static final String FAILED = "!";
  /**
   * the start of the state of a resource the context fetched from a terminology server when an answer needed it. An
   * answer stored when it wasn't there still holds once it has been fetched, since the server had it all along
   */
  public static final String FETCHED = "@";

  /**
   * Gives the current state of something a cached answer depended on (a ValueSet it imports, a CodeSystem or
   * supplement it draws on), so that the cache can tell whether the answer still holds. A request is
   * "{kind} {url}" or "{kind} {url}|{version}", and the state is a digest of what it names, or {@link #ABSENT},
   * {@link #NO_CONTENT} or {@link #FAILED}.
   *
   * The cache asks only when the context loads, changes or drops a resource with a url that some answer depends on
   * (see {@link TerminologyCache#invalidate}) or drops it, and drops the answers
   * that were stored with a different state. A dependency that is absent isn't taken as changed, since the context may
   * not have loaded it yet: an answer that depended on something deleted between runs is kept, as before. So is one
   * that depends on something loaded before the context was given the cache (see setDependencyResolver)
   */
  public interface DependencyResolver {
    String stateOf(String request);
  }

  private static String dependencyUrl(String request) {
    int i = request.indexOf(' ');
    String ref = i < 0 ? request : request.substring(i + 1);
    int v = ref.indexOf('|');
    return v < 0 ? ref : ref.substring(0, v);
  }

  private class NamedCache {
    private final String name;
    private Set<CacheEntry> list = new LinkedHashSet<CacheEntry>(); // persistent entries, in insertion order
    private Map<String, CacheEntry> map = new HashMap<String, CacheEntry>();
    /** True when {@link #list} has persistent entries that haven't yet been flushed to disk. */
    private boolean dirty = false;
    /** Wall-clock time of the last on-disk save for this cache (0 = never saved this session). */
    private long lastSaveAt = 0;
    /** The deferred flush waiting to write this cache out, if there is one (see {@link TerminologyCache#deferredFlush}). */
    private ScheduledFuture<?> pendingFlush;
    /**
     * The nonce of the copy of this cache we last read or wrote, as recorded in the partner
     * file described by {@link #NONCE_FILE_EXTENSION}. Null when we have never touched the
     * file, or when writing the nonce failed. If the partner file no longer carries this
     * value, another process has rewritten the cache and we must merge before saving over the
     * top - see {@link #mergeWithDiskCache}.
     */
    private String nonce = null;
    /**
     * True from when the entries are removed (see {@link TerminologyCache#removeCS}) until that has been saved. The
     * removed entries may still be in the file, and a merge must not bring them back: one that says what it depends on
     * comes back as foreign, and so isn't used, but nothing would ever stop the use of one that doesn't
     */
    private boolean cleared = false;
    /**
     * True while a thread is writing this cache out, which it does without the lock. Only that thread touches the file,
     * and nonce, until it is false again; whoever needs it to have finished waits on the lock (see
     * {@link TerminologyCache#awaitSave})
     */
    private boolean saving = false;

    protected NamedCache(String name) {
      this.name = name;
    }
  }


  private IWorkerContext context;
  private final Object lock;
  private final String folder;
  @Getter private int requestCount;
  @Getter private int hitCount;
  @Getter private int networkCount;
  /** Set by {@link #unload()}; once true the cache rejects all reads and writes. */
  private boolean unloaded = false;

  private final static long CAPABILITY_CACHE_EXPIRATION_HOURS = 24;
  private final static long CAPABILITY_CACHE_EXPIRATION_MILLISECONDS = CAPABILITY_CACHE_EXPIRATION_HOURS * 60 * 60 * 1000;
  private final long capabilityCacheExpirationMilliseconds;
  private final TerminologyCapabilitiesCache<CapabilityStatement> capabilityStatementCache;
  private final TerminologyCapabilitiesCache<TerminologyCapabilities> terminologyCapabilitiesCache;
  private Map<String, NamedCache> caches = new HashMap<String, NamedCache>();
  private DependencyResolver dependencyResolver;
  /** the url (without a version) of each dependency, to the entries held that depend on it */
  private final Map<String, Set<CacheEntry>> dependents = new HashMap<>();
  /** how many reasons for dropping entries are named in the log */
  private static final int MAX_DROP_REASONS = 5;
  /** counts the loads, changes and drops of dependencies, with the count at the last one for each url */
  private long dependencyChanges;
  private final Map<String, Long> dependencyChangedAt = new HashMap<>();
  /** how many entries were dropped because of what they depend on, by reason (e.g. [url] changed): see droppedMessage */
  private final Map<String, Integer> droppedEntries = new LinkedHashMap<>();
  /** the request and state strings of the entries' dependencies, each kept once */
  private final Map<String, String> dependencyStrings = new ConcurrentHashMap<>();
  /** see contentDigest; weak, so a resource that is dropped from the context isn't kept */
  private final Map<Resource, String> contentDigests = Collections.synchronizedMap(new WeakHashMap<>());

  // Memoised pretty-JSON of the expansion Parameters used in every validation /
  // subsumes cache key. The Parameters are effectively constant for a whole run
  // (they only change when the context replaces them), but their JSON was being
  // recomposed on every validateCode call - including the ones that go on to hit
  // the cache. We key the memo on object identity: callers pass the context's
  // stable master Parameters, so a hit is the common case; when the context
  // swaps in a new Parameters instance the identity changes and we recompose
  // once. Held in a single AtomicReference so concurrent readers never see a
  // params/json pair torn apart (a benign recompute race is the worst case).
  // The produced string is byte-identical to the old inline composeString, so
  // existing on-disk .cache keys remain valid.
  private final AtomicReference<ExpParamsJson> expParamsJsonCache = new AtomicReference<>();

  private static final class ExpParamsJson {
    final Parameters params;
    final String json;
    ExpParamsJson(Parameters params, String json) {
      this.params = params;
      this.json = json;
    }
  }

  private Map<String, SourcedValueSetEntry> vsCache = new HashMap<>();
  private Map<String, SourcedCodeSystemEntry> csCache = new HashMap<>();
  // entries in vsCache / csCache that came from a failed lookup: used for this run, but not
  // written to vs-externals.json / cs-externals.json, so the next run asks again
  private Map<String, Long> vsTransient = new HashMap<>(); // with System.nanoTime() then
  private Map<String, Long> csTransient = new HashMap<>();
  private Map<String, String> serverMap = new HashMap<>();
  /** the externals files are written one at a time, each from a copy numbered when it was taken (see writeExternals) */
  private final Object externalsWriteLock = new Object();
  private long externalsCopies;
  private final Map<String, Long> externalsWritten = new HashMap<>();

  @Getter @Setter private static boolean noCaching;
  @Getter @Setter private static boolean cacheErrors;

  /**
   * The shared, per FHIR version cache folder under the temp directory:
   * {@code [tmp]/default-tx-cache/rX}, where X is 2, 3, 4, 5 or 6 (R4B shares r4). This is where
   * the validator keeps its cache when it isn't told where to. Nothing uses it unless it's asked
   * for - see the class documentation.
   *
   * @param fhirVersion any version string for the release (e.g. 4.0.1, 4.0, 5.0.0-ballot)
   */
  public static String defaultFolder(String fhirVersion) throws IOException {
    return Utilities.path("[tmp]", "default-tx-cache", "r"+releaseNumber(fhirVersion));
  }

  private static String releaseNumber(String fhirVersion) {
    if (fhirVersion == null) {
      throw new FHIRException("A FHIR version is required to choose the default terminology cache folder");
    }
    if (VersionUtilities.isR2Ver(fhirVersion) || VersionUtilities.isR2BVer(fhirVersion)) {
      return "2";
    } else if (VersionUtilities.isR3Ver(fhirVersion)) {
      return "3";
    } else if (VersionUtilities.isR4Ver(fhirVersion) || VersionUtilities.isR4BVer(fhirVersion)) {
      return "4";
    } else if (VersionUtilities.isR5Ver(fhirVersion)) {
      return "5";
    } else if (VersionUtilities.isR6Ver(fhirVersion)) {
      return "6";
    } else {
      throw new FHIRException("Unknown FHIR version '"+fhirVersion+"' choosing the default terminology cache folder");
    }
  }

  /**
   * @param lock the object the cache synchronizes on (normally the worker context's lock)
   * @param folder where the persistent entries are kept, or null (or the legacy "n/a") for a
   *   memory only cache. There is no implicit default folder: see the class documentation, and
   *   {@link #defaultFolder(String)} for the shared per-version one.
   * @param capabilityCacheExpirationMilliseconds how long server capability statements are kept
   */
  public TerminologyCache(Object lock, String folder, Long capabilityCacheExpirationMilliseconds, IWorkerContext context) throws FileNotFoundException, IOException, FHIRException {
    this(lock, folder, capabilityCacheExpirationMilliseconds, context, false);
  }

  /**
   * @param lock the object the cache synchronizes on (normally the worker context's lock)
   * @param folder where the persistent entries are kept, or null (or the legacy "n/a") for a
   *   memory only cache. There is no implicit default folder: see the class documentation, and
   *   {@link #defaultFolder(String)} for the shared per-version one.
   * @param capabilityCacheExpirationMilliseconds how long server capability statements are kept
   * @param deferredFlush whether entries waiting out the save window are written by a
   *   background thread when it closes, rather than only by the next store, an explicit save,
   *   or the shutdown hook. See {@link #deferredFlush}.
   */
  public TerminologyCache(Object lock, String folder, Long capabilityCacheExpirationMilliseconds, IWorkerContext context, boolean deferredFlush) throws FileNotFoundException, IOException, FHIRException {
    super();
   this.lock = lock;
   this.deferredFlush = deferredFlush;
   this.context = context;
   this.capabilityCacheExpirationMilliseconds = capabilityCacheExpirationMilliseconds;
   capabilityStatementCache = new CommonsTerminologyCapabilitiesCache<>(capabilityCacheExpirationMilliseconds, TimeUnit.MILLISECONDS);
   terminologyCapabilitiesCache = new CommonsTerminologyCapabilitiesCache<>(capabilityCacheExpirationMilliseconds, TimeUnit.MILLISECONDS);
    if ("n/a".equals(folder)) {
      // the legacy way of asking for a memory only cache; null now means the same thing
      folder = null;
    }
    this.folder = folder;
    requestCount = 0;
    hitCount = 0;
    networkCount = 0;

    if (folder != null) {
      File f = ManagedFileAccess.file(folder);
      if (!f.exists()) {
        FileUtilities.createDirectory(folder);
      }
      if (!f.exists()) {
        throw new IOException("Unable to create terminology cache at "+folder);
      }
      checkVersion();
      load();
      liveCaches.add(this);
      ensureShutdownHook();
    }
  }

  // use lock from the context
  /**
   * @param lock the object the cache synchronizes on (normally the worker context's lock)
   * @param folder where the persistent entries are kept, or null (or the legacy "n/a") for a
   *   memory only cache. There is no implicit default folder: see the class documentation, and
   *   {@link #defaultFolder(String)} for the shared per-version one.
   */
  public TerminologyCache(Object lock, String folder, IWorkerContext context) throws IOException, FHIRException {
    this(lock, folder, CAPABILITY_CACHE_EXPIRATION_MILLISECONDS, context);
  }

  /**
   * @param lock the object the cache synchronizes on (normally the worker context's lock)
   * @param folder where the persistent entries are kept, or null (or the legacy "n/a") for a
   *   memory only cache. There is no implicit default folder: see the class documentation, and
   *   {@link #defaultFolder(String)} for the shared per-version one.
   * @param deferredFlush see {@link #deferredFlush}
   */
  public TerminologyCache(Object lock, String folder, IWorkerContext context, boolean deferredFlush) throws IOException, FHIRException {
    this(lock, folder, CAPABILITY_CACHE_EXPIRATION_MILLISECONDS, context, deferredFlush);
  }

  private void checkVersion() throws IOException {
    File verFile = ManagedFileAccess.file(Utilities.path(folder, "version.ctl"));
    if (verFile.exists()) {
      String ver = FileUtilities.fileToString(verFile);
      if (!ver.equals(FIXED_CACHE_VERSION)) {
        log.info("Terminology Cache Version has changed from "+ver+" to "+FIXED_CACHE_VERSION+", so clearing txCache");
        clear();
      }
      FileUtilities.stringToFile(FIXED_CACHE_VERSION, verFile);
    } else {
      FileUtilities.stringToFile(FIXED_CACHE_VERSION, verFile);
    }
  }

  /**
   * The id of a server in this cache: made the first time it is asked for, and recorded in servers.ini. Under the
   * lock, file and all: two threads asking for two servers at once could otherwise make the same id for both, or each
   * write servers.ini without the other's. It happens once for each server
   */
  public String getServerId(String address) throws IOException  {
    synchronized (lock) {
      if (serverMap.containsKey(address)) {
        return serverMap.get(address);
      }
      String base = serverIdBase(address);
      String id = base;
      int i = 1;
      while (serverMap.containsValue(id)) {
        i++;
        id = base + i;
      }
      serverMap.put(address, id);
      if (folder != null) {
        IniFile ini = new IniFile(Utilities.path(folder, "servers.ini"));
        ini.setStringProperty("servers", id, address, null);
        ini.save();
      }
      return id;
    }
  }

  /**
   * Derive the base server id from an address: strip the leading http(s):// scheme (always a
   * prefix, so startsWith/substring is faster and safer than replacing every occurrence), then
   * turn the remaining path separators into dots.
   */
  private String serverIdBase(String address) {
    String s = address;
    if (s.startsWith("http://")) {
      s = s.substring("http://".length());
    } else if (s.startsWith("https://")) {
      s = s.substring("https://".length());
    }
    return s.replace("/", ".");
  }
  
  /**
   * Arrange for pending entries to be written when the JVM goes down.
   *
   * <p>Saves are coalesced into {@value #SAVE_DELAY_MS}ms windows, so a run that is interrupted
   * - Ctrl-C on a long IG build, a CI job that hits its time limit - would otherwise discard
   * terminology work that has already been paid for. {@link #unload()} saves, but nothing
   * guarantees it is ever reached.
   *
   * <p>The writing happens on a separate thread that the hook waits a bounded time for, because
   * {@link #save()} takes the context lock: if another thread holds it as the JVM starts to shut
   * down, doing this inline would hang the exit instead of merely losing a cache entry. Timing
   * out leaves us exactly where we would have been without a hook, and a partial flush is safe
   * because each file is swapped into place atomically.
   */
  private static void ensureShutdownHook() {
    synchronized (liveCaches) {
      if (shutdownHookAdded) {
        return;
      }
      shutdownHookAdded = true;
    }
    try {
      Runtime.getRuntime().addShutdownHook(new Thread(() -> {
        Thread saver = new Thread(TerminologyCache::saveAll, "terminology-cache-shutdown-save");
        saver.setDaemon(true);
        saver.start();
        try {
          saver.join(SHUTDOWN_SAVE_TIMEOUT_MS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }, "terminology-cache-shutdown"));
    } catch (IllegalStateException e) {
      // shutdown is already under way; there is nothing left to register with
    }
  }

  private static void saveAll() {
    List<TerminologyCache> caches;
    synchronized (liveCaches) {
      caches = new ArrayList<TerminologyCache>(liveCaches);
    }
    for (TerminologyCache cache : caches) {
      try {
        cache.save();
      } catch (Throwable t) {
        // Throwable, not Exception, and deliberately: the most likely way to get here is a
        // JVM going down under memory pressure, where writing a large cache throws
        // OutOfMemoryError. That must not stop the smaller caches from being written. We are
        // on the way out and there is nothing left to protect, so there is nowhere useful for
        // this to go either.
      }
    }
  }

  /**
   * Save what is pending and empty the cache. Terminal: the terminology subsystem is being shut down, and nothing may
   * use the cache - or a context that shares it - afterwards (see Threads, above)
   */
  public void unload() {
    synchronized (lock) {
      if (!droppedEntries.isEmpty()) {
        log.info(droppedMessage());
      }
    }
    // not useable after this is called. All of it happens under the lock, once any save that is under way has finished:
    // a deferred flush that has already started can't be cancelled, only kept waiting for the lock, and it must not
    // get in between the save below and unloaded being set - by the time it gets the lock, it
    // finds the cache unloaded and does nothing. The save below is under the lock too, since nothing else is to use it.
    synchronized (lock) {
      awaitSaves();
      // No deferred flush is needed once we're done - even a write that fails in save() is
      // abandoned, since this cache is finished - so cancel them before saving.
      for (NamedCache nc : caches.values()) {
        cancelFlush(nc);
      }
      // flush any pending writes so we don't lose entries that were waiting out the
      // SAVE_DELAY_MS coalescing window
      save();
      liveCaches.remove(this);
      caches.clear();
      vsCache.clear();
      csCache.clear();
      vsTransient.clear();
      csTransient.clear();
      dependents.clear();
      unloaded = true;
    }
  }

  public void clear() throws IOException {
    synchronized (lock) {
      awaitSaves(); // or it would put back a file that is deleted here
      for (NamedCache nc : caches.values()) {
        cancelFlush(nc);
      }
      if (folder != null) {
        deleteCacheFiles();
      }
      caches.clear();
      vsCache.clear();
      csCache.clear();
      vsTransient.clear();
      csTransient.clear();
      dependents.clear();
    }
  }
  
  /**
   * Deletes the files the cache keeps in its folder, and nothing else: the folder is chosen by the user (e.g. in an
   * IG, or by -tx-cache), so other things may be kept in it, and it mustn't be emptied
   */
  private void deleteCacheFiles() throws IOException {
    String[] names = ManagedFileAccess.file(folder).list();
    if (names == null) {
      return;
    }
    for (String fn : names) {
      if (isCacheFile(fn)) {
        java.nio.file.Path p = ManagedFileAccess.file(Utilities.path(folder, fn)).toPath();
        if (!java.nio.file.Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
          java.nio.file.Files.deleteIfExists(p);
        }
      }
    }
  }

  /** whether a file in the folder is one the cache writes */
  static boolean isCacheFile(String fn) {
    return fn.endsWith(CACHE_FILE_EXTENSION) || fn.endsWith(NONCE_FILE_EXTENSION)
        || (fn.endsWith(TEMP_FILE_EXTENSION) && fn.contains(CACHE_FILE_EXTENSION+"."))
        || Utilities.existsInList(fn, "version.ctl", "servers.ini", "vs-externals.json", "cs-externals.json")
        || isExternalFile(fn);
  }

  /**
   * the external value sets and code systems the cache keeps: vs-{uuid}.json and cs-{uuid}.json, the uuid
   * lower case (see UUIDUtilities.makeUuidLC). Nothing else that happens to start vs- or cs-. Checked by hand, not
   * with a regex
   */
  static boolean isExternalFile(String fn) {
    if (fn.length() != 3 + 36 + 5 || !(fn.startsWith("vs-") || fn.startsWith("cs-")) || !fn.endsWith(".json")) {
      return false;
    }
    for (int i = 0; i < 36; i++) {
      char c = fn.charAt(3 + i);
      if (i == 8 || i == 13 || i == 18 || i == 23) {
        if (c != '-') {
          return false;
        }
      } else if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
        return false;
      }
    }
    return true;
  }

  public boolean hasCapabilityStatement(String address) {
    return capabilityStatementCache.containsKey(address);
  }

  public CapabilityStatement getCapabilityStatement(String address) {
    return capabilityStatementCache.get(address);
  }

  /** capabilityStatement is frozen, since every thread that asks gets this one */
  public void cacheCapabilityStatement(String address, CapabilityStatement capabilityStatement) throws IOException {
    freeze(capabilityStatement);
    if (noCaching) {
      return;
    } 
    this.capabilityStatementCache.put(address, capabilityStatement);
    save(capabilityStatement, CAPABILITY_STATEMENT_TITLE+"."+getServerId(address));
  }


  public boolean hasTerminologyCapabilities(String address) {
    return terminologyCapabilitiesCache.containsKey(address);
  }

  public TerminologyCapabilities getTerminologyCapabilities(String address) {
    return terminologyCapabilitiesCache.get(address);
  }

  private void freeze(Resource resource) {
    if (resource != null) {
      // a frozen resource can't be given a model context, and it can't be saved without one
      if (resource.getModelContext() == null) {
        resource.setModelContext(context.getModelContext());
      }
      resource.freeze();
    }
  }

  /** terminologyCapabilities is frozen, since every thread that asks gets this one */
  public void cacheTerminologyCapabilities(String address, TerminologyCapabilities terminologyCapabilities) throws IOException {
    freeze(terminologyCapabilities);
    if (noCaching) {
      return;
    }
    this.terminologyCapabilitiesCache.put(address, terminologyCapabilities);
    save(terminologyCapabilities, TERMINOLOGY_CAPABILITIES_TITLE+"."+getServerId(address));
  }

  private String getSystemName(String name, String oldName) {
    String systemName = getSystemNameKeyGenerator().getNameForSystem(name);
    if (oldName == null)
      oldName = systemName;
    else if (!systemName.equals(oldName))
      oldName = NAME_FOR_NO_SYSTEM;
    return oldName;
  }

  /**
   * The path defaults to "Coding" - the path the great majority of callers validate at. Callers
   * that validate at some other path (the code parameter form, which uses "$") must say so, or
   * they will share cache entries with a query that has a different answer
   */
  public CacheToken generateValidationToken(ValidationOptions options, Coding code, ValueSet vs, Parameters expParameters) {
    return generateValidationToken(options, code, vs, expParameters, "Coding");
  }

  public CacheToken generateValidationToken(ValidationOptions options, Coding code, ValueSet vs, Parameters expParameters, String path) {
    try {
      CacheToken ct = new CacheToken();
      if (code.hasSystem()) {
        ct.setName(getSystemName(code.getSystem(), ct.getName()));
      } else {
        ct.setName(getSystemName(NAME_FOR_NO_SYSTEM, ct.getName()));
      }
      nameCacheToken(vs, ct);
      JsonParser json = new JsonParser(context.getModelContext());
      json.setOutputStyle(OutputStyle.PRETTY);
      String expJS = expParamsJson(json, expParameters);

      // the path is part of the answer, not just the question: it is the prefix of every issue
      // expression in the result, so two calls that differ only in it get different answers and
      // must not share a cache entry (a code validated as "$" - the code parameter form - and the
      // same code validated as "Coding" are not the same query). "Coding" is the common case and
      // is left out, so that entries cached before this was added still match
      String pathJS = (path == null || "Coding".equals(path)) ? "" : ", \"path\": \""+Utilities.escapeJson(path)+"\"";

      if (vs != null && vs.hasUrl() && vs.hasVersion()) {
        ct.setRequest("{\"code\" : " + json.composeString(code, "codeableConcept") + ", \"url\": \"" + Utilities.escapeJson(vs.getUrl())
          + "\", \"version\": \"" + Utilities.escapeJson(vs.getVersion()) + "\"" + (options == null ? "" : ", " + options.toJson()) + pathJS + ", \"profile\": " + expJS + "}\r\n");
      } else  if (vs != null && vs.hasUrl()) {
          ct.setRequest("{\"code\" : "+json.composeString(code, "codeableConcept")+", \"url\": \""+Utilities.escapeJson(vs.getUrl())
            +"\""+(options == null ? "" : ", "+options.toJson())+pathJS+", \"profile\": "+expJS+"}\r\n");
      } else if (options != null && options.getVsAsUrl()) {
        ct.setRequest("{\"code\" : "+json.composeString(code, "code")+", \"valueSet\" :"+extracted(json, vs)+", "+options.toJson()+pathJS+", \"profile\": "+expJS+"}");
      } else {
        ValueSet vsc = getVSEssense(vs);
        ct.setRequest("{\"code\" : "+json.composeString(code, "code")+", \"valueSet\" :"+(vsc == null ? "null" : extracted(json, vsc))+(options == null ? "" : ", "+options.toJson())+pathJS+", \"profile\": "+expJS+"}");
      }
      ct.setKey(String.valueOf(hashJson(ct.getRequest())));
      return ct;
    } catch (IOException e) {
      throw new Error(e);
    }
  }

  public CacheToken generateValidationToken(ValidationOptions options, Coding code, String vsUrl, Parameters expParameters) {
    try {
      CacheToken ct = new CacheToken();
      if (code.hasSystem()) {
        ct.setName(getSystemName(code.getSystem(), ct.getName()));
      } else {
        ct.setName(getSystemName(NAME_FOR_NO_SYSTEM, ct.getName()));
      }
      // with no value set the name comes from the code's system alone, as in the ValueSet form (nameCacheToken)
      if (vsUrl != null) {
        ct.setName(getSystemName(vsUrl, ct.getName()));
      }
      JsonParser json = new JsonParser(context.getModelContext());
      json.setOutputStyle(OutputStyle.PRETTY);
      String expJS = expParamsJson(json, expParameters);

      ct.setRequest("{\"code\" : "+json.composeString(code, "code")+", \"valueSet\" :"+(vsUrl == null ? "null" : vsUrl)+(options == null ? "" : ", "+options.toJson())+", \"profile\": "+expJS+"}");
      ct.setKey(String.valueOf(hashJson(ct.getRequest())));
      return ct;
    } catch (IOException e) {
      throw new Error(e);
    }
  }

  /**
   * Pretty-JSON of the expansion Parameters for use in a cache key, memoised on
   * the Parameters' object identity. Returns "" for null (matching the previous
   * inline behaviour). The output is identical to {@code json.composeString(expParameters)},
   * so cache keys are unchanged.
   */
  private String expParamsJson(JsonParser json, Parameters expParameters) throws IOException {
    if (expParameters == null) {
      return "";
    }
    final ExpParamsJson cached = expParamsJsonCache.get();
    if (cached != null && cached.params == expParameters) {
      return cached.json;
    }
    final String s = json.composeString(expParameters);
    expParamsJsonCache.set(new ExpParamsJson(expParameters, s));
    return s;
  }

  public String extracted(JsonParser json, ValueSet vsc) throws IOException {
    String s = null;
    if (vsc.getExpansion().getContainsList().size() > 1000 || vsc.getCompose().getIncludeFirstRep().getConceptList().size() > 1000) {
      s =  vsc.getUrl();
    } else {
      s = json.composeString(vsc);
    }
    return s;
  }

  public CacheToken generateValidationToken(ValidationOptions options, CodeableConcept code, ValueSet vs, Parameters expParameters) {
    try {
      CacheToken ct = new CacheToken();
      for (Coding c : code.getCodingList()) {
        if (c.hasSystem()) {
          ct.setName(getSystemName(c.getSystem(), ct.getName()));
        }
      }
      nameCacheToken(vs, ct);
      JsonParser json = new JsonParser(context.getModelContext());
      json.setOutputStyle(OutputStyle.PRETTY);
      String expJS = expParamsJson(json, expParameters);
      if (vs != null && vs.hasUrl() && vs.hasVersion()) {
        ct.setRequest("{\"code\" : "+json.composeString(code, "codeableConcept")+", \"url\": \""+Utilities.escapeJson(vs.getUrl())+
            "\", \"version\": \""+Utilities.escapeJson(vs.getVersion())+"\""+(options == null ? "" : ", "+options.toJson())+", \"profile\": "+expJS+"}\r\n");
      } else if (vs == null) { 
        ct.setRequest("{\"code\" : "+json.composeString(code, "codeableConcept")+(options == null ? "" : ", "+options.toJson())+", \"profile\": "+expJS+"}");
      } else {
        ValueSet vsc = getVSEssense(vs);
        ct.setRequest("{\"code\" : "+json.composeString(code, "codeableConcept")+", \"valueSet\" :"+extracted(json, vsc)+(options == null ? "" : ", "+options.toJson())+", \"profile\": "+expJS+"}");
      }
      ct.setKey(String.valueOf(hashJson(ct.getRequest())));
      return ct;
    } catch (IOException e) {
      throw new Error(e);
    }
  }

  public @Nullable ValueSet getVSEssense(ValueSet vs) {
    if (vs == null)
      return null;
    ValueSet vsc = new ValueSet(vs.getModelContext());
    vsc.setCompose(vs.getCompose());
    if (vs.hasExpansion()) {
      vsc.getExpansion().getParameterList().addAll(vs.getExpansion().getParameterList());
      vsc.getExpansion().getContainsList().addAll(vs.getExpansion().getContainsList());
    }
    return vsc;
  }

  public CacheToken generateExpandToken(ValueSet vs, ExpansionOptions options) {
    return generateExpandToken(vs, options, null);
  }

  /**
   * The key for an expansion: the value set (its url and version, or its content), and what the expansion was asked
   * for - hierarchical, the language, and the expansion parameters (count, offset, displayLanguage, system-version,
   * activeOnly...), which change what the expansion is. Without the parameters, an expansion made with one count (or
   * one system-version) would be the answer for another
   */
  public CacheToken generateExpandToken(ValueSet vs, ExpansionOptions options, Parameters parameters) {
    CacheToken ct = new CacheToken();
    nameCacheToken(vs, ct);
    if (vs.hasUrl() && vs.hasVersion()) {
      ct.setRequest("{\"hierarchical\" : "+(options.isHierarchical() ? "true" : "false")+(options.hasLanguage() ?  ", \"language\": \""+options.getLanguage()+"\"" : "")+", \"url\": \""+Utilities.escapeJson(vs.getUrl())+"\", \"version\": \""+Utilities.escapeJson(vs.getVersion())+"\""+expandParameters(parameters)+"}\r\n");
    } else {
      ValueSet vsc = getVSEssense(vs);
      JsonParser json = new JsonParser(context.getModelContext());
      json.setOutputStyle(OutputStyle.PRETTY);
      try {
        ct.setRequest("{\"hierarchical\" : "+(options.isHierarchical() ? "true" : "false")+(options.hasLanguage() ?  ", \"language\": \""+options.getLanguage()+"\"" : "")+", \"valueSet\" :"+extracted(json, vsc)+expandParameters(parameters)+"}\r\n");
      } catch (IOException e) {
        throw new Error(e);
      }
    }
    ct.setKey(String.valueOf(hashJson(ct.getRequest())));
    return ct;
  }
  
  public CacheToken generateExpandToken(String url, ExpansionOptions options) {
    return generateExpandToken(url, options, null);
  }

  /** see {@link #generateExpandToken(ValueSet, ExpansionOptions, Parameters)} */
  public CacheToken generateExpandToken(String url, ExpansionOptions options, Parameters parameters) {
    CacheToken ct = new CacheToken();
    ct.setRequest("{\"hierarchical\" : "+(options.isHierarchical() ? "true" : "false")+(options.hasLanguage() ?  ", \"language\": \""+options.getLanguage()+"\"" : "")+", \"url\": \""+Utilities.escapeJson(url)+"\""+expandParameters(parameters)+"}\r\n");
    ct.setKey(String.valueOf(hashJson(ct.getRequest())));
    return ct;
  }

  /** the expansion parameters, as part of an expansion's key (nothing if there are none, so those keys are as they were) */
  private String expandParameters(Parameters parameters) {
    if (parameters == null || !parameters.hasParameter()) {
      return "";
    }
    try {
      JsonParser json = new JsonParser(context.getModelContext());
      json.setOutputStyle(OutputStyle.PRETTY);
      return ", \"parameters\" : " + json.composeString(parameters);
    } catch (IOException e) {
      throw new Error(e);
    }
  }

  public void nameCacheToken(ValueSet vs, CacheToken ct) {
    if (vs != null) {
      for (ValueSet.ConceptSetComponent inc : vs.getCompose().getIncludeList()) {
        if (inc.hasSystem()) {
          ct.setName(getSystemName(inc.getSystem(), ct.getName()));
        }
      }
      for (ValueSet.ConceptSetComponent inc : vs.getCompose().getExcludeList()) {
        if (inc.hasSystem()) {
          ct.setName(getSystemName(inc.getSystem(), ct.getName()));
        }
      }
      for (ValueSet.ValueSetExpansionContainsComponent inc : vs.getExpansion().getContainsList()) {
        if (inc.hasSystem()) {
          ct.setName(getSystemName(inc.getSystem(), ct.getName()));
        }
      }
    }
  }

  private String normalizeSystemPath(String path) {
    return path.replace("/", "").replace('|','X');
  }



  /**
   * Guard against use after {@link #unload()}. All cache reads and writes route through
   * {@link #getNamedCache}, so checking here rejects the whole read/write surface.
   */
  private void checkUsable() {
    if (unloaded) {
      throw new IllegalStateException("This TerminologyCache has been unloaded and can no longer be read from or written to");
    }
  }

  public NamedCache getNamedCache(CacheToken cacheToken) {
    checkUsable();

    final String cacheName = cacheToken.getName() == null ? "null" : cacheToken.getName();

    NamedCache nc = caches.get(cacheName);

    if (nc == null) {
      nc = new NamedCache(cacheName);
      caches.put(nc.name, nc);
    }
    return nc;
  }

  /**
   * The cached expansion for the token, or null. This is the cached object itself, not a copy: every
   * caller gets the same one, so it must not be changed (see {@link ValueSetExpansionOutcome}).
   */
  public ValueSetExpansionOutcome getExpansion(CacheToken cacheToken) {
    CacheEntry e;
    synchronized (lock) {
      NamedCache nc = getNamedCache(cacheToken);
      e = find(nc, cacheToken.getKey());
    }
    if (e == null || e.foreign) {
      captureDependencies(cacheToken);
      return null;
    }
    return e.e;
  }

  public void cacheExpansion(CacheToken cacheToken, ValueSetExpansionOutcome res, boolean persistent) {
    if (res != null) {
      // whether or not it ends up in the cache, so what a caller can do with it doesn't depend on that
      res.freeze(context.getModelContext());
    }
    CacheEntry e = newEntry(cacheToken, persistent);
    if (e == null) {
      return;
    }
    e.e = res;
    NamedCache toSave = null;
    synchronized (lock) {
      if (stillHolds(cacheToken, e)) {
        toSave = store(cacheToken, persistent, getNamedCache(cacheToken), e);
      }
    }
    write(toSave);
  }

  /**
   * Under the lock: hold the entry.
   *
   * @return the cache it is in, if it is time to save that: it is claimed for the caller, which must call
   *   {@link #write} once it has let go of the lock. Otherwise null
   */
  private NamedCache store(CacheToken cacheToken, boolean persistent, NamedCache nc, CacheEntry e) {
    if (noCaching) {
      return null;
    }

    // Two kinds of result describe the state of the terminology server rather than the content
    // being validated, and so must not outlive this session:
    //  - SERVER_ERROR / NOSERVICE / INTERNAL_ERROR: the server could not be reached, could not be
    //    used, or failed (on its side or ours) this time, rather than answering. Written to disk,
    //    a single timeout becomes permanent for every later run and every later version of the
    //    validator, with no recovery short of deleting the cache directory by hand (see #2524).
    //  - CODESYSTEM_UNSUPPORTED: the server does not have that code system. Load it and the
    //    answer changes, so it is no more durable than the one above (see #2262).
    // Both are still held in memory, so repeat validation of the same code stays cheap within
    // the run; they are simply asked again next time. The first kind is also forgotten after
    // FAILURE_MEMORY_MS, and when a server loses the cache it keeps for us (see
    // forgetServerFailures), so that something that runs for a long time recovers with the server.
    if (persistent && (isTransientFailure(e) || (!cacheErrors && isCodeSystemUnsupported(e)))) {
      persistent = false;
      e.persistent = false;
    }

    if (isTransientFailure(e)) {
      CacheEntry held = nc.map.get(cacheToken.getKey());
      if (held != null && !held.foreign && !isTransientFailure(held)) {
        return null; // another thread asked at the same time, and got an answer: that stands
      }
    }

    // map.put returns the entry this key previously held (or null). It goes from the ordered set too,
    // whatever replaces it, or it would still be written, and couldn't be found to be removed. Removing
    // that exact object is O(1), replacing the old O(n) backward scan that compared full request strings
    // on every persistent write. (It isn't there if it was transient.)
    CacheEntry previous = nc.map.put(cacheToken.getKey(), e);
    unindex(previous);
    index(nc, cacheToken.getKey(), e);
    if (previous != null && nc.list.remove(previous)) {
      nc.dirty = true;
    }
    if (persistent) {
      nc.list.add(e);
      enforceEntryLimit(nc);
      nc.dirty = true;
      long now = System.currentTimeMillis();
      // Coalesce frequent writes: only flush if it's been at least SAVE_DELAY_MS since
      // the last save for this NamedCache. Entries that miss the window stay in memory
      // until the next write past the deadline, or until save() is called explicitly.
      // If another thread is saving it now, this entry may have missed that save, and waits for the next one.
      if (now - nc.lastSaveAt >= saveDelayMs && claim(nc, now)) {
        return nc;
      } else if (deferredFlush && folder != null) {
        scheduleFlush(nc, nc.lastSaveAt + saveDelayMs - now);
      }
    }
    return null;
  }

  private boolean isCodeSystemUnsupported(CacheEntry e) {
    return errorClassOf(e) == TerminologyServiceErrorClass.CODESYSTEM_UNSUPPORTED;
  }

  /**
   * The error class of whatever kind of answer this entry holds - a validation, or an expansion.
   */
  private TerminologyServiceErrorClass errorClassOf(CacheEntry e) {
    if (e.v != null) {
      return e.v.getErrorClass();
    } else if (e.e != null) {
      return e.e.getErrorClass();
    } else {
      return null;
    }
  }

  /**
   * Is this a failure to get an answer from the terminology server, rather than an answer about the content?
   *
   * Deliberately not {@link TerminologyServiceErrorClass#isInfrastructure()}, which also covers
   * RESOURCE_UNSUPPORTED: that describes the request the server was asked to answer, and is
   * reproducible, where these describe the server (or this side) at one moment in time. INTERNAL_ERROR
   * is a server that failed rather than answered (a 500), or a request that failed on this side; even
   * where it is reproducible, it is likely to be fixed, so it is asked again next run.
   */
  private boolean isTransientFailure(CacheEntry e) {
    TerminologyServiceErrorClass ec = errorClassOf(e);
    return ec == TerminologyServiceErrorClass.SERVER_ERROR || ec == TerminologyServiceErrorClass.NOSERVICE
      || ec == TerminologyServiceErrorClass.INTERNAL_ERROR;
  }

  /**
   * Evict oldest persistent entries (FIFO) until the cache is within {@link #maxEntriesPerCache}.
   * Keeps both {@link NamedCache#list} and {@link NamedCache#map} bounded. Only entries whose
   * map slot still points at the evicted object are removed from the map, so a transient or
   * re-stored entry sharing a key is left intact.
   */
  private void enforceEntryLimit(NamedCache nc) {
    // LinkedHashSet iterates in insertion order, so the iterator yields oldest-first; remove
    // through it to evict FIFO in O(1) each (no indexed removal from the front).
    Iterator<CacheEntry> it = nc.list.iterator();
    while (nc.list.size() > maxEntriesPerCache && it.hasNext()) {
      CacheEntry evicted = it.next();
      it.remove();
      unindex(evicted);
      String key = String.valueOf(hashJson(evicted.request));
      if (nc.map.get(key) == evicted) {
        nc.map.remove(key);
      }
    }
  }

  public ValidationResult getValidation(CacheToken cacheToken) {
    if (cacheToken.getKey() == null) {
      return null;
    }
    CacheEntry e;
    synchronized (lock) {
      requestCount++;
      NamedCache nc = getNamedCache(cacheToken);
      e = find(nc, cacheToken.getKey());
      if (e != null && !e.foreign) {
        hitCount++;
      } else {
        networkCount++;
        e = null;
      }
    }
    if (e != null) {
      // the caller gets its own, to change as it likes. What is held is frozen, so it can be copied without the lock
      return new ValidationResult(e.v);
    }
    captureDependencies(cacheToken);
    return null;
  }

  public void cacheValidation(CacheToken cacheToken, ValidationResult res, boolean persistent) {
    if (cacheToken.getKey() != null) {
      CacheEntry e = newEntry(cacheToken, persistent);
      if (e == null) {
        return;
      }
      e.v = new ValidationResult(res).freeze(context.getModelContext());
      NamedCache toSave = null;
      synchronized (lock) {
        if (stillHolds(cacheToken, e)) {
          toSave = store(cacheToken, persistent, getNamedCache(cacheToken), e);
        }
      }
      write(toSave);
    }
  }

  /**
   * see {@link DependencyResolver}. The entries read from disk are checked as the context loads what they depend on, so
   * what it loaded before it was given the cache isn't compared: a url can be loaded again from a later package (THO's
   * after core's), and the entries recorded against that one would be dropped every run
   */
  public void setDependencyResolver(DependencyResolver resolver) {
    synchronized (lock) {
      dependencyResolver = resolver;
    }
  }

  /**
   * A ValueSet or CodeSystem with this url (or url|version) was loaded or changed: the answers that depend on it are
   * dropped if they were stored with something else. For a supplement, the context also gives the url of the code
   * system it supplements
   */
  public void invalidate(String url) {
    invalidate(url, null);
  }

  /**
   * as {@link #invalidate(String)}, checked against the context that loaded it, which can be a copy of the one the
   * cache was given to (they share it)
   */
  public void invalidate(String url, DependencyResolver resolver) {
    if (url == null) {
      return;
    }
    String u = dependencyUrl(url);
    synchronized (lock) {
      changed(u);
      if (!dependents.containsKey(u)) {
        return;
      }
      if (resolver == null) {
        resolver = dependencyResolver;
      }
    }
    check(u, resolver, new HashMap<>());
  }

  /** as {@link #invalidate(String)}, for a resource that was dropped: the answers that depend on it are dropped */
  public void invalidateRemoved(String url) {
    if (url != null) {
      String u = dependencyUrl(url);
      synchronized (lock) {
        changed(u);
        Set<CacheEntry> s = dependents.get(u);
        if (s != null) {
          drop(new ArrayList<>(s), u + " was removed");
        }
      }
    }
  }

  private void changed(String url) {
    dependencyChangedAt.put(url, ++dependencyChanges);
  }

  /**
   * drops the entries whose dependencies with this url aren't in the state they were stored with. Each request is
   * resolved once, and a resource's digest is kept (see contentDigest)
   */
  private void check(String url, DependencyResolver resolver, Map<String, String> now) {
    List<CacheEntry> entries;
    synchronized (lock) {
      Set<CacheEntry> s = dependents.get(url);
      if (s == null) {
        return;
      }
      entries = new ArrayList<>(s);
    }
    Map<String, List<CacheEntry>> drop = new LinkedHashMap<>(); // by reason
    for (CacheEntry e : entries) {
      for (Dependency d : e.dependencies) {
        if (url.equals(d.url)) {
          String state = now.computeIfAbsent(d.request, r -> stateOf(resolver, r));
          if (hasChanged(d.state, state)) {
            drop.computeIfAbsent(d.request + (FAILED.equals(state) ? " can't be loaded" : " changed"), r -> new ArrayList<>()).add(e);
            break;
          }
        }
      }
    }
    if (!drop.isEmpty()) {
      synchronized (lock) {
        drop.forEach((reason, dropped) -> drop(dropped, reason));
      }
    }
  }

  private static String stateOf(DependencyResolver resolver, String request) {
    if (resolver == null) {
      return FAILED;
    }
    try {
      return resolver.stateOf(request);
    } catch (RuntimeException e) {
      log.warn("Unable to check " + request + " for the tx cache: " + e.getMessage());
      return FAILED;
    }
  }

  /**
   * Whether a dependency stored with this state has changed. One that can't be loaded now has, unless it couldn't be
   * then either. One that is absent now hasn't, since the context may not have loaded it yet. Absent and no content
   * are the same (in neither case was there local content), and so is one fetched from a server since: the server had
   * it then too. One fetched from a server is the same as one loaded with that content
   */
  private static boolean hasChanged(String stored, String now) {
    if (now == null || now.equals(stored) || ABSENT.equals(now)) {
      return false;
    }
    if (FAILED.equals(now)) {
      return true;
    }
    if (hadNoContent(stored)) {
      return !NO_CONTENT.equals(now) && !now.startsWith(FETCHED);
    }
    return NO_CONTENT.equals(now) || !unfetched(now).equals(unfetched(stored));
  }

  private static String unfetched(String state) {
    return state != null && state.startsWith(FETCHED) ? state.substring(FETCHED.length()) : state;
  }

  private static boolean hadNoContent(String state) {
    return ABSENT.equals(state) || NO_CONTENT.equals(state);
  }

  /**
   * What was dropped because of what it depends on, and why: the reasons that account for the most entries first, and
   * only the first few
   */
  public String droppedMessage() {
    synchronized (lock) {
      int total = 0;
      List<Map.Entry<String, Integer>> reasons = new ArrayList<>(droppedEntries.entrySet());
      for (Map.Entry<String, Integer> r : reasons) {
        total += r.getValue();
      }
      reasons.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
      StringBuilder b = new StringBuilder("Terminology cache: " + total + (total == 1 ? " cached answer was" : " cached answers were")
        + " dropped, to be worked out again when needed, because of what changed since: ");
      int shown = Math.min(reasons.size(), MAX_DROP_REASONS);
      for (int i = 0; i < shown; i++) {
        b.append(i == 0 ? "" : ", ").append(reasons.get(i).getKey()).append(" (").append(reasons.get(i).getValue()).append(")");
      }
      if (reasons.size() > shown) {
        b.append(", and ").append(reasons.size() - shown).append(" more");
      }
      return b.toString();
    }
  }

  /** under the lock: takes the entries out of the cache */
  private void drop(List<CacheEntry> entries, String reason) {
    int n = 0;
    for (CacheEntry e : entries) {
      if (take(e)) {
        n++;
      }
    }
    if (n > 0) {
      droppedEntries.merge(reason, n, Integer::sum);
      log.debug("Terminology cache: " + n + " cached answer" + (n == 1 ? "" : "s") + " dropped because " + reason);
    }
  }

  /** under the lock: takes the entry out of the cache, returning whether it was in it */
  private boolean take(CacheEntry e) {
    unindex(e);
    NamedCache nc = e.owner;
    if (nc == null || !nc.map.remove(e.key, e)) {
      return false;
    }
    if (nc.list.remove(e)) {
      nc.dirty = true;
    }
    return true;
  }

  /** under the lock: the entry is held in nc with this key, and is dropped when something it depends on changes */
  private void index(NamedCache nc, String key, CacheEntry e) {
    e.owner = nc;
    e.key = key;
    if (e.dependencies != null && !e.foreign) {
      for (Dependency d : e.dependencies) {
        dependents.computeIfAbsent(d.url, k -> new HashSet<>()).add(e);
      }
    }
  }

  /** under the lock, for an entry that is held */
  private void unindex(CacheEntry e) {
    // one that isn't held yet (it is being read from a file, which may be without the lock) isn't in there
    if (e != null && e.owner != null && e.dependencies != null) {
      for (Dependency d : e.dependencies) {
        Set<CacheEntry> s = dependents.get(d.url);
        if (s != null && s.remove(e) && s.isEmpty()) {
          dependents.remove(d.url);
        }
      }
    }
  }

  /** what an answer depends on, taken before it is worked out, so that a change made meanwhile isn't recorded as what it used */
  private static final class CapturedDependencies implements Supplier<Map<String, String>> {
    private final Supplier<Map<String, String>> dependencies;
    /** null if they couldn't be worked out, and then the answer isn't stored */
    private final Map<String, String> states;
    /** dependencyChanges when they were worked out */
    private final long at;
    /** dependencyChanges when what the answer is stored with was worked out */
    private long storedAt;

    private CapturedDependencies(Supplier<Map<String, String>> dependencies, Map<String, String> states, long at) {
      this.dependencies = dependencies;
      this.states = states;
      this.at = at;
    }

    @Override
    public Map<String, String> get() {
      return states;
    }
  }

  /**
   * Takes what the answer will depend on before it is worked out, so that a change made meanwhile isn't recorded as
   * what it used. A miss does this; a caller that works an answer out without looking it up first calls it itself
   */
  public void captureDependencies(CacheToken cacheToken) {
    Supplier<Map<String, String>> dependencies = cacheToken.getDependencies();
    if (dependencies == null || dependencies instanceof CapturedDependencies) {
      return;
    }
    long at;
    synchronized (lock) {
      at = dependencyChanges;
    }
    cacheToken.setDependencies(new CapturedDependencies(dependencies, statesOf(dependencies), at));
  }

  private static Map<String, String> statesOf(Supplier<Map<String, String>> dependencies) {
    try {
      return dependencies.get();
    } catch (RuntimeException e) {
      log.warn("Unable to work out what a terminology answer depends on, so it is not cached: " + e.getMessage());
      return null;
    }
  }

  /** null if what the answer depended on can't be told (see statesUsed) */
  private CacheEntry newEntry(CacheToken cacheToken, boolean persistent) {
    captureDependencies(cacheToken);
    CacheEntry e = new CacheEntry();
    e.request = cacheToken.getRequest();
    e.persistent = persistent;
    e.storedAt = System.nanoTime();
    e.dependencies = NO_DEPENDENCIES;
    if (cacheToken.getDependencies() instanceof CapturedDependencies) {
      Map<String, String> states = statesUsed((CapturedDependencies) cacheToken.getDependencies());
      if (states == null) {
        return null;
      }
      e.dependencies = new Dependency[states.size()];
      int i = 0;
      for (Map.Entry<String, String> d : states.entrySet()) {
        e.dependencies[i++] = dependency(d.getKey(), d.getValue());
      }
    }
    return e;
  }

  /**
   * What the answer depended on. If something it depends on was loaded, changed or dropped while it was worked out,
   * they are worked out again: one that wasn't there before and is now was loaded for the answer (an import fetched
   * from a server, say), so it is stored as it is now; one that was there and is different now leaves it unknown which
   * one the answer used, so then it isn't stored (null)
   */
  private Map<String, String> statesUsed(CapturedDependencies captured) {
    if (captured.states == null) {
      return null;
    }
    long now;
    synchronized (lock) {
      now = dependencyChanges;
      if (!changedSince(captured.states.keySet(), captured.at)) {
        captured.storedAt = captured.at;
        return captured.states;
      }
    }
    Map<String, String> after = statesOf(captured.dependencies);
    if (after == null) {
      return null;
    }
    Map<String, String> res = new LinkedHashMap<>(captured.states);
    for (Map.Entry<String, String> a : after.entrySet()) {
      String before = captured.states.get(a.getKey());
      if (before == null || hadNoContent(before)) {
        res.put(a.getKey(), a.getValue());
      } else if (!before.equals(a.getValue())) {
        return null;
      }
    }
    captured.storedAt = now;
    return res;
  }

  /** under the lock: whether something with the url of one of these requests was loaded, changed or dropped after at */
  private boolean changedSince(Collection<String> requests, long at) {
    for (String request : requests) {
      Long c = dependencyChangedAt.get(dependencyUrl(request));
      if (c != null && c > at) {
        return true;
      }
    }
    return false;
  }

  private boolean changedSince(CacheEntry e, long at) {
    for (Dependency d : e.dependencies) {
      Long c = dependencyChangedAt.get(d.url);
      if (c != null && c > at) {
        return true;
      }
    }
    return false;
  }

  /** under the lock: nothing the entry depends on has changed since what it is stored with was worked out */
  private boolean stillHolds(CacheToken cacheToken, CacheEntry e) {
    return !(cacheToken.getDependencies() instanceof CapturedDependencies) || !changedSince(e, ((CapturedDependencies) cacheToken.getDependencies()).storedAt);
  }

  private Dependency dependency(String request, String state) {
    return new Dependency(keep(request), keep(dependencyUrl(request)), keep(state));
  }

  private String keep(String s) {
    return s == null ? null : dependencyStrings.computeIfAbsent(s, k -> k);
  }

  /**
   * The state of a dependency that is a resource (see {@link DependencyResolver}): a digest of what decides an
   * expansion or validation, so narrative and metadata are left out. Kept by identity: a resource is not edited once
   * it is in a context, and one loaded afresh is a new object
   */
  public String contentDigest(CanonicalResource cr) {
    String res = contentDigests.get(cr);
    if (res == null) {
      JsonParser json = new JsonParser(context.getModelContext());
      json.setOutputStyle(OutputStyle.NORMAL);
      Resource essence = cr instanceof ValueSet ? getVSDefinition((ValueSet) cr) : cr instanceof CodeSystem ? getCSEssence((CodeSystem) cr) : cr;
      StringBuilder b = new StringBuilder(cr.fhirType());
      if (cr.hasUrl() && !cr.getUrl().startsWith("urn:uuid:")) {
        b.append("/").append(cr.getVersionedUrl());
      }
      b.append("\n").append(statusOf(cr));
      try {
        b.append("\n").append(json.composeString(essence));
      } catch (IOException e) {
        throw new FHIRException(e);
      }
      if (cr instanceof ValueSet) {
        for (Extension ext : cr.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
          // a supplement that isn't global is only used when it is named
          b.append("\n").append(ext.hasValue() ? ext.getValue().primitiveValue() : null);
        }
      }
      res = hashJson(b.toString());
      contentDigests.put(cr, res);
    }
    return res;
  }

  /** an expansion warns about draft, experimental, retired, deprecated and withdrawn content; the raw standards status, so a bad value can't throw */
  private String statusOf(CanonicalResource cr) {
    return cr.getStatus() + "|" + cr.getExperimental() + "|" + ownStandardsStatus(cr);
  }

  /**
   * the standards status, unless the publisher propagated it from the IG (it is then marked as derived from where it came
   * from). That one is added after the resource is loaded, so the state checked as the resource loads would never be the one
   * an answer was stored with, and every answer that depends on it would be dropped on the next run
   */
  private String ownStandardsStatus(CanonicalResource cr) {
    Extension ext = cr.getExtensionByUrl(ExtensionDefinitions.EXT_STANDARDS_STATUS);
    if (ext != null && ext.hasValue() && ext.getValue().hasExtension(ExtensionDefinitions.EXT_FMM_DERIVED)) {
      return null;
    }
    return ExtensionUtilities.readStringExtension(cr, ExtensionDefinitions.EXT_STANDARDS_STATUS);
  }

  /** what of a ValueSet decides an expansion: its compose, or the expansion it is defined by, but not one added to it */
  private ValueSet getVSDefinition(ValueSet vs) {
    ValueSet vsc = new ValueSet(vs.getModelContext());
    vsc.setLanguage(vs.getLanguage());
    if (vs.hasCompose()) {
      vsc.setCompose(vs.getCompose());
    } else if (vs.hasExpansion()) {
      vsc.getExpansion().getParameterList().addAll(vs.getExpansion().getParameterList());
      vsc.getExpansion().getContainsList().addAll(vs.getExpansion().getContainsList());
    }
    return vsc;
  }

  /** what of a CodeSystem decides an expansion or validation: its content, not its narrative or metadata */
  private CodeSystem getCSEssence(CodeSystem cs) {
    CodeSystem csc = new CodeSystem(cs.getModelContext());
    if (cs.hasUrl() && !cs.getUrl().startsWith("urn:uuid:")) {
      csc.setUrl(cs.getUrl()); // a contained code system without a url is given a new urn:uuid: every run
    }
    csc.setVersion(cs.getVersion());
    csc.setLanguage(cs.getLanguage());
    csc.setContent(cs.getContent());
    csc.setSupplements(cs.getSupplements());
    csc.setCaseSensitive(cs.getCaseSensitive());
    csc.setHierarchyMeaning(cs.getHierarchyMeaning());
    csc.getPropertyList().addAll(cs.getPropertyList());
    csc.getFilterList().addAll(cs.getFilterList());
    csc.getConceptList().addAll(cs.getConceptList());
    for (Extension ext : cs.getExtensionList()) {
      // e.g. codesystem-supplement-global decides whether a supplement is used. The artifact's metadata doesn't, and the
      // publisher adds it to an IG's own code systems after they are loaded (the standards status is in statusOf)
      if (!Utilities.existsInList(ext.getUrl(), ExtensionDefinitions.EXT_STANDARDS_STATUS, ExtensionDefinitions.EXT_FMM_LEVEL,
          ExtensionDefinitions.EXT_FMM_SUPPORT, ExtensionDefinitions.EXT_NORMATIVE_VERSION, ExtensionDefinitions.EXT_WORKGROUP)) {
        csc.getExtensionList().add(ext);
      }
    }
    return csc;
  }

  // persistence

  /**
   * Flush any NamedCaches that have unsaved persistent entries.
   *
   * <p>{@link #store} coalesces writes into ~{@value #SAVE_DELAY_MS}ms windows, so a
   * NamedCache that has just been written to may still be holding entries in memory.
   * Call this on shutdown (or any other moment you need on-disk consistency) to make
   * sure nothing in flight is lost: when it returns, everything stored before it was called has
   * been written, by this thread or another (unless the write failed, which is logged).
   */
  public void save() {
    List<NamedCache> all;
    synchronized (lock) {
      all = new ArrayList<>(caches.values());
    }
    for (NamedCache nc : all) {
      boolean claimed;
      synchronized (lock) {
        awaitSave(nc); // it may have started before the last of what is there now was stored
        // it isn't ours to write if the cache has been unloaded or cleared
        claimed = nc.dirty && caches.get(nc.name) == nc && claim(nc, System.currentTimeMillis());
      }
      if (claimed) {
        write(nc);
      }
    }
  }

  /**
   * Under the lock: take on saving this cache, if it is kept on disk and no other thread is saving it. The caller must
   * then call {@link #write}, not holding the lock if it can help it
   */
  private boolean claim(NamedCache nc, long now) {
    if (folder == null || nc.saving) {
      return false;
    }
    nc.saving = true;
    // whether or not the write works, so a write that keeps failing (a read-only folder, say)
    // retries once per SAVE_DELAY_MS window rather than on every single store.
    nc.lastSaveAt = now;
    return true;
  }

  /** Under the lock, which it lets go of while it waits: returns when no thread is saving this cache */
  private void awaitSave(NamedCache nc) {
    boolean interrupted = false;
    while (nc.saving) {
      try {
        lock.wait();
      } catch (InterruptedException e) {
        interrupted = true; // it won't be long, and what follows depends on it
      }
    }
    if (interrupted) {
      Thread.currentThread().interrupt();
    }
  }

  /** Under the lock, which it lets go of while it waits: returns when no thread is saving any of the caches */
  private void awaitSaves() {
    boolean waited;
    do {
      waited = false;
      for (NamedCache nc : new ArrayList<>(caches.values())) {
        if (nc.saving) {
          awaitSave(nc);
          waited = true; // and another may have started meanwhile
        }
      }
    } while (waited);
  }

  private <K extends Resource> void save(K resource, String title) {
    if (folder == null)
      return;

    try {
      String target = Utilities.path(folder, title + CACHE_FILE_EXTENSION);
      try (AutoCloseableTempFile tempFile = new AutoCloseableTempFile(tempFileFor(target))) {
        try (OutputStreamWriter tempFileWriter = new OutputStreamWriter(ManagedFileAccess.outStream(tempFile.getFilePath()), StandardCharsets.UTF_8)) {
          JsonParser jsonParser = new JsonParser(context.getModelContext());
          jsonParser.setOutputStyle(OutputStyle.PRETTY);
          tempFileWriter.write(jsonParser.composeString(resource).trim());
        }
        FileUtilities.replaceFileAtomically(ManagedFileAccess.file(tempFile.getFilePath()), ManagedFileAccess.file(target));
        tempFile.setDeleted();
      }
    } catch (Exception e) {
      log.error("error saving capability statement "+e.getMessage(), e);
    }
  }

  /**
   * The scratch file a save writes into before swapping it over {@code target}.
   *
   * <p>It sits beside the target - the swap can only be atomic within one filesystem - and
   * carries a random discriminator so that two processes saving the same cache at the same
   * moment write to different scratch files. Without that they would interleave into one
   * shared temp file and swap the mess into place. With it, the only contended operation is
   * the swap itself, which is atomic, so the loser is simply overwritten.
   */
  private String tempFileFor(String target) {
    return target + "." + UUID.randomUUID().toString() + TEMP_FILE_EXTENSION;
  }

  /**
   * What the nonce file beside a cache says: the nonce written by the save that produced the
   * cache file, and the length that file had when it was written.
   */
  private static class DiskNonce {
    private final String nonce;
    private final long length;

    private DiskNonce(String nonce, long length) {
      this.nonce = nonce;
      this.length = length;
    }
  }

  /**
   * Read the nonce file beside a cache.
   *
   * @return what it says, or null if there isn't one, or it can't be read or understood - all
   *   of which mean the same thing to the caller: we can't prove the cache is untouched
   */
  private DiskNonce readNonce(String name) {
    try {
      String path = Utilities.path(folder, name+NONCE_FILE_EXTENSION);
      if (!ManagedFileAccess.file(path).exists()) {
        return null;
      }
      try (BufferedReader r = new BufferedReader(new InputStreamReader(
          ManagedFileAccess.inStream(path), StandardCharsets.UTF_8))) {
        String line;
        while ((line = r.readLine()) != null) {
          line = line.trim();
          if (line.isEmpty() || line.startsWith("#")) {
            continue;
          }
          int i = line.indexOf(' ');
          if (i < 1) {
            return null;
          }
          return new DiskNonce(line.substring(0, i), Long.parseLong(line.substring(i+1).trim()));
        }
      }
      return null;
    } catch (Exception e) {
      return null;
    }
  }

  /**
   * Write the nonce file beside a cache we have just saved. Records the cache file's length as
   * well as the nonce, because the nonce alone only proves that the last writer to come
   * through this code was us: a checkout of a version-controlled cache folder, a hand edit or
   * an older build can all replace the cache without touching its partner, and the lengths not
   * agreeing is what catches that.
   *
   * @return true if it was written
   */
  private boolean writeNonce(String name, String nonce, long length) {
    try {
      String target = Utilities.path(folder, name+NONCE_FILE_EXTENSION);
      try (AutoCloseableTempFile tempFile = new AutoCloseableTempFile(tempFileFor(target))) {
        try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(
            ManagedFileAccess.outStream(tempFile.getFilePath()), StandardCharsets.UTF_8))) {
          w.write("# nonce for "+name+CACHE_FILE_EXTENSION+" - local bookkeeping, safe to delete, do not commit\r\n");
          w.write(nonce+" "+length+"\r\n");
        }
        FileUtilities.replaceFileAtomically(ManagedFileAccess.file(tempFile.getFilePath()), ManagedFileAccess.file(target));
        tempFile.setDeleted();
      }
      return true;
    } catch (Exception e) {
      log.debug("Unable to write the nonce for "+name+" ("+e.getMessage()+") - the next save will merge from disk");
      return false;
    }
  }

  /**
   * Deletes the scratch file it wraps on close(), unless {@link #setDeleted()} has been called -
   * i.e. cleans up a save's temp file if the save didn't reach the atomic rename.
   */
  private static final class AutoCloseableTempFile implements AutoCloseable {
    private final String filePath;
    private boolean isDeleted = false;

    private AutoCloseableTempFile(String path) {
      this.filePath = path;
    }

    String getFilePath() {
      return filePath;
    }

    void setDeleted() {
      isDeleted = true;
    }

    @Override
    public void close() {
      if (!isDeleted && filePath != null) {
          try {
            ManagedFileAccess.file(filePath).delete();
          } catch (Exception e) {
            log.debug("Exception deleting " + filePath + " after try-catch", e);
          }
        }

    }
  }

  /**
   * Has the file behind this cache been rewritten by someone else since we last read or wrote
   * it?
   *
   * <p>Answered from the nonce beside the file rather than from its timestamp: mtime
   * granularity is a whole second on some filesystems, which sits well inside the window in
   * which two processes can both save, whereas the nonce is exact. Answering costs one small
   * read and a stat.
   *
   * <p>A cache with no nonce beside it counts as changed - it was written by a version of this
   * code from before the partner file existed, or the folder came out of version control, or
   * someone tidied up. That happens once: our own save writes a nonce, so it converges
   * immediately.
   */
  private boolean shouldMergeWithDiskCache(NamedCache nc) {
    try {
      String path = Utilities.path(folder, nc.name+CACHE_FILE_EXTENSION);
      if (!ManagedFileAccess.file(path).exists()) {
        return false;
      }
      DiskNonce disk = readNonce(nc.name);
      if (disk == null || !disk.nonce.equals(nc.nonce)) {
        return true;
      }
      // the nonce is ours, but it only vouches for a file of the length we wrote it for
      return disk.length != ManagedFileAccess.file(path).length();
    } catch (Exception e) {
      // if we can't tell, assume it changed: re-reading a file needlessly is cheap, and
      // dropping another process's entries is not
      log.debug("Unable to check "+nc.name+" for concurrent changes ("+e.getMessage()+") - merging anyway");
      return true;
    }
  }

  /**
   * Fold the on-disk copy of this cache into our in-memory one, so that saving over the top
   * does not discard what another process learned.
   *
   * <p>Direction matters, and it is this way round: start from what is on disk, then replay
   * our own entries on top. For a request we both hold, ours wins - we just got it from the
   * server, so it is the fresher answer - and it lands at the tail of the insertion order.
   * {@link #enforceEntryLimit} evicts oldest-first, so a merge that overflows the cap discards
   * stale entries from disk rather than anything we just fetched.
   *
   * <p>Transient entries are the one wrinkle. They live in the map but never in the list, so
   * they are never written; where disk has a persistent answer for a request we only hold
   * transiently, we take the disk entry - a real answer beats a local outage, and keeping it
   * is also what stops our save from dropping it from the file.
   *
   * <p>Under the lock; the file was read before, without it.
   */
  private void mergeWithDiskCache(NamedCache memoryCache, NamedCache diskCache) {
    Set<CacheEntry> mergedCacheList = new LinkedHashSet<CacheEntry>();
    for (CacheEntry diskEntry : diskCache.list) {
      String key = diskEntry.key;
      CacheEntry memoryEntry = memoryCache.map.get(key);
      if (memoryEntry != null && memoryEntry.persistent) {
        continue; // ours is newer; it goes in below, after everything from disk
      }
      if (memoryCache.cleared && (diskEntry.dependencies == null || diskEntry.dependencies.length == 0)) {
        continue; // removed since the file was read
      }
      mergedCacheList.add(diskEntry);
      // what it depends on was checked against another process's context, not this one
      diskEntry.foreign = diskEntry.dependencies != null && diskEntry.dependencies.length > 0;
      unindex(memoryCache.map.put(key, diskEntry));
      index(memoryCache, key, diskEntry);
    }
    mergedCacheList.addAll(memoryCache.list);
    memoryCache.list = mergedCacheList;
    enforceEntryLimit(memoryCache);
    memoryCache.nonce = diskCache.nonce;
  }

  /**
   * Save a cache that the caller has claimed (see {@link #claim}), and let go of the claim, whatever happens. Null does
   * nothing. Not to be called holding the lock, except by unload(): it takes it when it needs it
   */
  private void write(NamedCache namedCache) {
    if (namedCache == null) {
      return;
    }
    boolean taken = false;
    boolean cleared = false;
    boolean saved = false;
    String nonce = null;
    try {
      // Another process sharing this cache folder may have rewritten this file since we last
      // read or wrote it; fold what it learned in before we save over the top. Costs one line
      // read unless the file really has changed. If it can't be read, that's null, and we keep
      // what we have rather than losing that too.
      NamedCache diskCache = shouldMergeWithDiskCache(namedCache) ? readNamedCache(namedCache.name+CACHE_FILE_EXTENSION, namedCache.name) : null;
      List<CacheEntry> entries;
      synchronized (lock) {
        if (diskCache != null) {
          mergeWithDiskCache(namedCache, diskCache);
        }
        entries = new ArrayList<>(namedCache.list);
        // from here on, these say what has happened since the entries were taken
        cleared = namedCache.cleared;
        namedCache.cleared = false;
        namedCache.dirty = false;
        taken = true;
      }
      nonce = writeCacheFile(namedCache.name, entries);
      saved = true;
    } catch (Exception e) {
      log.error("error saving "+namedCache.name+": "+e.getMessage(), e);
    } finally {
      synchronized (lock) {
        boolean more = taken && namedCache.dirty;
        if (saved) {
          namedCache.nonce = nonce;
        } else {
          // A failed write leaves the cache dirty so that the next save retries these entries,
          // instead of clearing the flag and dropping them silently.
          namedCache.dirty = true;
          namedCache.cleared = namedCache.cleared || cleared;
        }
        namedCache.saving = false;
        if (more && deferredFlush) {
          // changed since: a flush that came due while this was writing left it to us
          scheduleFlush(namedCache, namedCache.lastSaveAt + saveDelayMs - System.currentTimeMillis());
        } else if (saved) {
          cancelFlush(namedCache);
        }
        lock.notifyAll();
      }
    }
  }

  /**
   * Write the whole file into a scratch file beside it and swap that into place once it is
   * complete, rather than writing over the live file. Anything reading concurrently - another
   * validator process sharing this cache folder, our own load(), TerminologyCacheManager
   * zipping the folder up, a git add in the auto-builder - then sees either the old file or
   * the new one, never a truncated one. See FileUtilities.replaceFileAtomically.
   *
   * @return the nonce written beside it, or null if that couldn't be written
   */
  private String writeCacheFile(String name, List<CacheEntry> entries) throws IOException {
    String target = Utilities.path(folder, name+CACHE_FILE_EXTENSION);
    try (AutoCloseableTempFile tempFile = new AutoCloseableTempFile(tempFileFor(target))) {
      // the writer has to be closed - so everything is flushed - before the swap, or the file
      // that lands in place can be missing its tail (and on Windows the move of a file that is
      // still open fails outright)
      try (BufferedWriter tempFileWriter = new BufferedWriter(new OutputStreamWriter(ManagedFileAccess.outStream(tempFile.getFilePath()), StandardCharsets.UTF_8))) {
        tempFileWriter.write(ENTRY_MARKER+"\r\n");
        JsonParser jsonParser = new JsonParser(context.getModelContext());
        jsonParser.setOutputStyle(OutputStyle.PRETTY);
        for (CacheEntry cacheEntry : entries) {
          writeCacheEntryToFile(cacheEntry, tempFileWriter, jsonParser);
        }
      }
      FileUtilities.replaceFileAtomically(ManagedFileAccess.file(tempFile.getFilePath()), ManagedFileAccess.file(target));
      tempFile.setDeleted();
    }
    // The nonce goes in the partner file, and only once the cache itself is in place: if we
    // die between the two, the nonce is stale or missing and the next save merges, which is
    // the safe way round.
    String nonce = UUID.randomUUID().toString();
    return writeNonce(name, nonce, ManagedFileAccess.file(target).length()) ? nonce : null;
  }

  /**
   * Arrange for a NamedCache to be written out once its save window closes. Called with the lock
   * held. If a flush is already scheduled, it will write this entry too.
   */
  private void scheduleFlush(NamedCache namedCache, long delay) {
    if (namedCache.pendingFlush == null) {
      namedCache.pendingFlush = deferredFlusher().schedule(() -> deferredFlush(namedCache), Math.max(0, delay), TimeUnit.MILLISECONDS);
    }
  }

  private void deferredFlush(NamedCache namedCache) {
    boolean claimed;
    synchronized (lock) {
      namedCache.pendingFlush = null;
      // the cache may have been unloaded or cleared since this was scheduled - in which case
      // this NamedCache is no longer ours to write. If another thread is saving it, that thread
      // schedules another flush if there is anything it missed
      claimed = !unloaded && namedCache.dirty && caches.get(namedCache.name) == namedCache && claim(namedCache, System.currentTimeMillis());
    }
    if (claimed) {
      write(namedCache);
    }
  }

  private static void cancelFlush(NamedCache namedCache) {
    if (namedCache.pendingFlush != null) {
      namedCache.pendingFlush.cancel(false);
      namedCache.pendingFlush = null;
    }
  }

  private static synchronized ScheduledExecutorService deferredFlusher() {
    if (deferredFlusher == null) {
      ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, r -> {
        Thread t = new Thread(r, "terminology-cache-deferred-flush");
        t.setDaemon(true); // the shutdown hook writes whatever is still pending when the JVM exits
        return t;
      });
      executor.setRemoveOnCancelPolicy(true);
      deferredFlusher = executor;
    }
    return deferredFlusher;
  }

  /**
   * For tests: shorten the save window, so deferred flush can be observed without waiting
   * {@link #SAVE_DELAY_MS}. Public only because the tests for this class live in another package.
   */
  public void setSaveDelayMs(long saveDelayMs) {
    this.saveDelayMs = saveDelayMs;
  }

  private static void writeCacheEntryToFile(CacheEntry cacheEntry, BufferedWriter writer, JsonParser json) throws IOException {
    writer.write(cacheEntry.request.trim());
    writer.write(BREAK+"\r\n");
    if (cacheEntry.e != null) {
      writer.write("e: {\r\n");
      if (cacheEntry.e.isFromServer()) {
        writer.write("  \"from-server\" : true,\r\n");
      }
      if (cacheEntry.e.getErrorClass() != null) {
        writer.write("  \"class\" : \""+ cacheEntry.e.getErrorClass().toString()+"\",\r\n");
      }
      if (cacheEntry.e.getValueset() != null) {
        if (cacheEntry.e.getValueset().hasUserData(UserDataNames.VS_EXPANSION_SOURCE)) {
          writer.write("  \"source\" : "+Utilities.escapeJson(cacheEntry.e.getValueset().getUserString(UserDataNames.VS_EXPANSION_SOURCE)).trim()+",\r\n");
        }
        writer.write("  \"valueSet\" : "+ json.composeString(cacheEntry.e.getValueset()).trim()+",\r\n");
      }
      if (cacheEntry.dependencies != null) {
        writer.write("  \"depends-on\" : "+dependenciesJson(cacheEntry.dependencies)+",\r\n");
      }
      writer.write("  \"error\" : \""+Utilities.escapeJson(cacheEntry.e.getError()).trim()+"\"\r\n}\r\n");
    } else if (cacheEntry.s != null) {
      writer.write("s: {\r\n");
      if (cacheEntry.dependencies != null) {
        writer.write("  \"depends-on\" : "+dependenciesJson(cacheEntry.dependencies)+",\r\n");
      }
      writer.write("  \"result\" : "+ cacheEntry.s.result+"\r\n}\r\n");
    } else if (cacheEntry.p != null) {
      writer.write("p: {\r\n");
      if (cacheEntry.p.properties == null) {
        writer.write("  \"unknown\" : true\r\n}\r\n");
      } else {
        writer.write("  \"properties\" : "+ PROPERTIES_GSON.toJson(new TreeMap<>(cacheEntry.p.properties))+"\r\n}\r\n");
      }
    } else {
      writer.write("v: {\r\n");
      boolean first = true;
      if (cacheEntry.v.getDisplay() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"display\" : \""+Utilities.escapeJson(cacheEntry.v.getDisplay()).trim()+"\"");
      }
      if (cacheEntry.v.getCode() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"code\" : \""+Utilities.escapeJson(cacheEntry.v.getCode()).trim()+"\"");
      }
      if (cacheEntry.v.getSystem() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"system\" : \""+Utilities.escapeJson(cacheEntry.v.getSystem()).trim()+"\"");
      }
      if (cacheEntry.v.getVersion() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"version\" : \""+Utilities.escapeJson(cacheEntry.v.getVersion()).trim()+"\"");
      }
      if (cacheEntry.v.getSeverity() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"severity\" : "+"\""+ cacheEntry.v.getSeverity().toCode().trim()+"\"");
      }
      if (cacheEntry.v.getMessage() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"error\" : \""+Utilities.escapeJson(cacheEntry.v.getMessage()).trim()+"\"");
      }
      if (cacheEntry.v.getErrorClass() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"class\" : \""+Utilities.escapeJson(cacheEntry.v.getErrorClass().toString())+"\"");
      }
      if (cacheEntry.v.getDefinition() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"definition\" : \""+Utilities.escapeJson(cacheEntry.v.getDefinition()).trim()+"\"");
      }
      if (cacheEntry.v.getStatus() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"status\" : \""+Utilities.escapeJson(cacheEntry.v.getStatus()).trim()+"\"");
      }
      if (cacheEntry.v.getServer() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"server\" : \""+Utilities.escapeJson(cacheEntry.v.getServer()).trim()+"\"");
      }
      if (cacheEntry.v.isInactive()) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"inactive\" : true");
      }
      if (cacheEntry.v.getDiagnostics() != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"diagnostics\" : \""+Utilities.escapeJson(cacheEntry.v.getDiagnostics()).trim()+"\"");
      }
      if (cacheEntry.v.getUnknownSystems() != null && !cacheEntry.v.getUnknownSystems().isEmpty()) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"unknown-systems\" : \""+Utilities.escapeJson(CommaSeparatedStringBuilder.join(",", cacheEntry.v.getUnknownSystems())).trim()+"\"");
      }
      if (cacheEntry.v.isErrorIsDisplayIssue()) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"error-is-display-issue\" : true");
      }
      // the server's parameters are kept in memory, but not written: everything in them that is used is already here,
      // and they would double the size of the file (getOrMakeParameters makes them again)
      if (cacheEntry.v.getIssues() != null) {
        if (first) first = false; else writer.write(",\r\n");
        OperationOutcome oo = new OperationOutcome();
        oo.setIssueList(cacheEntry.v.getIssues());
        writer.write("  \"issues\" : "+ json.composeString(oo).trim()+"\r\n");
      }
      if (cacheEntry.dependencies != null) {
        if (first) first = false; else writer.write(",\r\n");
        writer.write("  \"depends-on\" : "+dependenciesJson(cacheEntry.dependencies));
      }
      writer.write("\r\n}\r\n");
    }
    writer.write(ENTRY_MARKER+"\r\n");
  }

  private boolean isCapabilityCache(String fn) {
    if (fn == null) {
      return false;
    }
    return fn.startsWith(CAPABILITY_STATEMENT_TITLE) || fn.startsWith(TERMINOLOGY_CAPABILITIES_TITLE);
  }

  private void loadCapabilityCache(String fn) throws IOException {
    if (TerminologyCapabilitiesCache.cacheFileHasExpired(Utilities.path(folder, fn), capabilityCacheExpirationMilliseconds)) {
      return;
    }
    try {
      String src = FileUtilities.fileToString(Utilities.path(folder, fn));
      String serverId = Utilities.getFileNameForName(fn).replace(CACHE_FILE_EXTENSION, "");
      serverId = serverId.substring(serverId.indexOf(".")+1);
      serverId = serverId.substring(serverId.indexOf(".")+1);
      String address = getServerForId(serverId);
      if (address != null) {
        JsonObject o = (JsonObject) new com.google.gson.JsonParser().parse(src);
        Resource resource = new JsonParser(context.getModelContext()).parse(o);
        resource.freeze();

        if (fn.startsWith(CAPABILITY_STATEMENT_TITLE)) {
          this.capabilityStatementCache.put(address, (CapabilityStatement) resource);
        } else if (fn.startsWith(TERMINOLOGY_CAPABILITIES_TITLE)) {
          this.terminologyCapabilitiesCache.put(address, (TerminologyCapabilities) resource);
        }
      }
    } catch (Exception e) {
      e.printStackTrace();
      throw new FHIRException("Error loading " + fn + ": " + e.getMessage(), e);
    }
  }

  private String getServerForId(String serverId) {
    for (String n : serverMap.keySet()) {
      if (serverMap.get(n).equals(serverId)) {
        return n;
      }
    }
    return null;
  }

  private static String dependenciesJson(Dependency[] dependencies) {
    StringBuilder b = new StringBuilder("{");
    for (int i = 0; i < dependencies.length; i++) {
      b.append(i == 0 ? "" : ",").append("\r\n    \"").append(Utilities.escapeJson(dependencies[i].request)).append("\" : \"").append(Utilities.escapeJson(dependencies[i].state)).append("\"");
    }
    return b.append(dependencies.length == 0 ? "}" : "\r\n  }").toString();
  }

  private Dependency[] readDependencies(JsonObject o) {
    if (!o.has("depends-on")) {
      return null;
    }
    JsonObject d = o.getAsJsonObject("depends-on");
    Dependency[] res = new Dependency[d.size()];
    int i = 0;
    for (Map.Entry<String, JsonElement> e : d.entrySet()) {
      res[i++] = dependency(e.getKey(), e.getValue().getAsString());
    }
    return res;
  }

  private CacheEntry getCacheEntry(String request, String resultString) throws IOException {
    CacheEntry ce = new CacheEntry();
    ce.persistent = true;
    ce.request = request;
    char e = resultString.charAt(0);
    resultString = resultString.substring(3);
    JsonObject o = (JsonObject) new com.google.gson.JsonParser().parse(resultString);
    String error = loadJS(o.get("error"));
    ce.dependencies = readDependencies(o);
    if (e == 'e') {
      // an expansion that worked has no error class: giving it one here would add it to the file at the next save
      TerminologyServiceErrorClass noClass = error == null ? null : TerminologyServiceErrorClass.UNKNOWN;
      TerminologyServiceErrorClass errorClass = o.has("class") ? TerminologyServiceErrorClass.fromName(o.get("class").getAsString()) : noClass;
      if (o.has("valueSet")) {
        ce.e = new ValueSetExpansionOutcome((ValueSet) new JsonParser(context.getModelContext()).parse(o.getAsJsonObject("valueSet")), error, errorClass, o.has("from-server"));
        if (o.has("source")) {
          ce.e.getValueset().setUserData(UserDataNames.VS_EXPANSION_SOURCE, o.get("source").getAsString());
        }
      } else {
        ce.e = new ValueSetExpansionOutcome(error, errorClass, o.has("from-server"));
      }
    } else if (e == 's') {
      ce.s = new SubsumesResult(o.get("result").getAsBoolean());
    } else if (e == 'p') {
      Map<String, List<String>> props = o.has("unknown") ? null : new HashMap<>();
      if (props != null && o.has("properties")) {
        for (Map.Entry<String, JsonElement> pe : o.getAsJsonObject("properties").entrySet()) {
          List<String> values = new ArrayList<>();
          for (JsonElement v : pe.getValue().getAsJsonArray()) {
            values.add(v.getAsString());
          }
          props.put(pe.getKey(), values);
        }
      }
      ce.p = new PropertiesResult(props);
    } else {
      String t = loadJS(o.get("severity"));
      IssueSeverity severity = t == null ? null :  IssueSeverity.fromCode(t);
      String display = loadJS(o.get("display"));
      String code = loadJS(o.get("code"));
      String system = loadJS(o.get("system"));
      String version = loadJS(o.get("version"));
      String definition = loadJS(o.get("definition"));
      String server = loadJS(o.get("server"));
      String status = loadJS(o.get("status"));
      boolean inactive = "true".equals(loadJS(o.get("inactive")));
      String unknownSystems = loadJS(o.get("unknown-systems"));
      OperationOutcome oo = o.has("issues") ? (OperationOutcome) new JsonParser(context.getModelContext()).parse(o.getAsJsonObject("issues")) : null;
      Parameters p = o.has("parameters") ? (Parameters) new JsonParser(context.getModelContext()).parse(o.getAsJsonObject("parameters")) : null;
      t = loadJS(o.get("class")); 
      TerminologyServiceErrorClass errorClass = t == null ? null : TerminologyServiceErrorClass.fromName(t) ;
      ce.v = new ValidationResult(severity, error, system, version, new CodeSystem.ConceptDefinitionComponent().setDisplay(display).setDefinition(definition).setCode(code), display, null).setErrorClass(errorClass);
      ce.v.setUnknownSystems(CommaSeparatedStringBuilder.toSet(unknownSystems));
      ce.v.setServer(server);
      ce.v.setStatus(inactive, status);
      ce.v.setDiagnostics(loadJS(o.get("diagnostics")));
      ce.v.setErrorIsDisplayIssue("true".equals(loadJS(o.get("error-is-display-issue"))));
      if (oo != null) {
        ce.v.setIssues(oo.getIssueList());
      }
      if (p != null) {
        ce.v.setParameters(p);
      }
      ce.v.freeze(context.getModelContext());
    }
    if (ce.e != null) {
      ce.e.freeze(context.getModelContext());
    }
    return ce;
  }

  private void loadNamedCache(String fn) throws IOException {
    NamedCache nc = readNamedCache(fn, fn.substring(0, fn.lastIndexOf(".")));
    if (nc != null) {
      caches.put(nc.name, nc);
      for (Map.Entry<String, CacheEntry> e : nc.map.entrySet()) {
        index(nc, e.getKey(), e.getValue());
      }
    }
  }

  /**
   * Read a cache file into a fresh NamedCache, without registering it in {@link #caches}.
   *
   * @return the loaded cache, or null if the file could not be read at all
   */
  private NamedCache readNamedCache(String fn, String name) {
    int c = 0;
    NamedCache nc = new NamedCache(name);

    // The nonce is read before the content, not after: if a save lands between the two we end
    // up holding the older nonce for newer content, which costs a needless merge next time
    // rather than losing an entry.
    DiskNonce dn = readNonce(name);
    nc.nonce = dn == null ? null : dn.nonce;

    // Stream the file one entry at a time. Cache files can be very large (e.g. the ICD-11
    // cache), and reading the whole file into a single String (as FileUtilities.fileToString
    // does) needs 2-3x the file size in transient heap just for the read - enough to OOM.
    // Streaming keeps peak memory at one entry plus a line buffer. Lines are rejoined with
    // \r\n to preserve the on-disk request bytes so re-saving doesn't churn line endings;
    // keys are line-ending- and whitespace-insensitive via hashJson regardless.
    try (BufferedReader r = new BufferedReader(new InputStreamReader(
        ManagedFileAccess.inStream(Utilities.path(folder, fn)), StandardCharsets.UTF_8))) {
      StringBuilder segment = new StringBuilder();
      boolean seenMarker = false;
      String line;
      while ((line = r.readLine()) != null) {
        if (line.equals(ENTRY_MARKER)) {
          if (seenMarker) {
            loadCacheEntry(nc, segment.toString(), fn, ++c);
          }
          // Content before the first marker is discarded: a legacy '?' prefix, and the nonce
          // header that builds between #2332 and this change wrote there. Rewriting the file
          // drops that line, so a cache folder in version control settles down after one save.
          seenMarker = true;
          segment.setLength(0);
        } else {
          segment.append(line).append("\r\n");
        }
      }
      // Trailing content after the last marker is intentionally ignored: only
      // marker-terminated entries are loaded (matching the original behavior).
    } catch (Exception e) {
      log.error("Error loading "+fn+": "+e.getMessage()+" entry "+c+" - ignoring it", e);
      return null;
    }
    return nc;
  }

  private void loadCacheEntry(NamedCache nc, String s, String fn, int c) {
    if (Utilities.noString(s)) {
      return;
    }
    try {
      int breakIndex = s.indexOf(BREAK);
      if (breakIndex < 0) {
        log.warn("Malformed entry "+c+" in "+fn+" (no break marker) - ignoring it");
        return;
      }
      String request = s.substring(0, breakIndex);
      String resultString = s.substring(breakIndex + BREAK.length() + 1).trim();

      CacheEntry cacheEntry = getCacheEntry(request, resultString);

      // Caches written before #2524 can hold transient failures. Drop them on the way in
      // rather than serving a stale outage back: the file is rewritten without them the
      // next time this cache saves.
      if (isTransientFailure(cacheEntry)) {
        return;
      }

      // Mirror store()'s dedup so the set and map stay consistent even if a file somehow
      // holds the same request twice: the last occurrence wins, no orphan is left behind.
      cacheEntry.key = String.valueOf(hashJson(cacheEntry.request));
      CacheEntry previous = nc.map.put(cacheEntry.key, cacheEntry);
      if (previous != null) {
        nc.list.remove(previous);
      }
      nc.list.add(cacheEntry);
      // Bound memory while loading: an already-oversized file keeps only its newest
      // maxEntriesPerCache entries (oldest evicted as we stream). The trimmed cache is
      // written back the next time it saves.
      enforceEntryLimit(nc);
    } catch (Exception e) {
      log.error("Error loading entry "+c+" in "+fn+": "+e.getMessage()+" - ignoring it", e);
    }
  }

  private void load() throws FHIRException, IOException {
    IniFile ini = new IniFile(Utilities.path(folder, "servers.ini"));
    if (ini.hasSection("servers")) {
      for (String n : ini.getPropertyNames("servers")) {
        serverMap.put(ini.getStringProperty("servers", n), n);
      }
    }

    for (String fn : ManagedFileAccess.file(folder).list()) {
      if (fn.endsWith(CACHE_FILE_EXTENSION) && !fn.equals("validation" + CACHE_FILE_EXTENSION)) {
        try {
          if (isCapabilityCache(fn)) {
            loadCapabilityCache(fn);
          } else {
            loadNamedCache(fn);
          }
        } catch (FHIRException e) {
          throw e;
        }
      }
    }
    try {
      File f = ManagedFileAccess.file(Utilities.path(folder, "vs-externals.json"));
      if (f.exists()) {
        org.hl7.fhir.utilities.json.model.JsonObject json = org.hl7.fhir.utilities.json.parser.JsonParser.parseObject(f);
        for (JsonProperty p : json.getProperties()) {
          if (p.getValue().isJsonNull()) {
            vsCache.put(p.getName(), null);
          } else {
            org.hl7.fhir.utilities.json.model.JsonObject j = p.getValue().asJsonObject();
            vsCache.put(p.getName(), new SourcedValueSetEntry(j.asString("server"), j.asString("filename")));        
          }
        }
      }
    } catch (Exception e) {
      log.error("Error loading vs external cache: "+e.getMessage(), e);
    }
    try {
      File f = ManagedFileAccess.file(Utilities.path(folder, "cs-externals.json"));
      if (f.exists()) {
        org.hl7.fhir.utilities.json.model.JsonObject json = org.hl7.fhir.utilities.json.parser.JsonParser.parseObject(f);
        for (JsonProperty p : json.getProperties()) {
          if (p.getValue().isJsonNull()) {
            csCache.put(p.getName(), null);
          } else {
            org.hl7.fhir.utilities.json.model.JsonObject j = p.getValue().asJsonObject();
            csCache.put(p.getName(), new SourcedCodeSystemEntry(j.asString("server"), j.asString("filename")));        
          }
        }
      }
    } catch (Exception e) {
      log.error("Error loading vs external cache: "+e.getMessage(), e);
    }
  }

  private String loadJS(JsonElement e) {
    if (e == null)
      return null;
    if (!(e instanceof JsonPrimitive))
      return null;
    String s = e.getAsString();
    if ("".equals(s))
      return null;
    return s;
  }

  public String hashJson(String s) {
    // The cache key must be insensitive to line endings (requests are built with \r\n
    // but round-trip through cache files that may use \n) and to surrounding whitespace.
    // This computes a 64-bit FNV-1a hash over the trimmed, line-ending-normalized
    // characters, without allocating an intermediate normalized string. A 32-bit hash
    // (e.g. String.hashCode) collides far too readily for use as a cache key - a collision
    // returns the wrong cached result - so the key is widened to 64 bits. Keys are held
    // in memory only (recomputed on every load), so the algorithm can change freely.
    int start = 0;
    int end = s.length();

    //Trim leading and trailing whitespace.
    while (start < end && s.charAt(start) <= ' ') start++;     // trim() leading
    while (end > start && s.charAt(end - 1) <= ' ') end--;     // trim() trailing

    long hash = 0xcbf29ce484222325L;                             // FNV-1a 64-bit offset basis
    for (int i = start; i < end; i++) {
      char c = s.charAt(i);

      //Normalize returns and newlines
      if (c == '\r') {                                         // \r and \r\n both become \n
        c = '\n';
        if (i + 1 < end && s.charAt(i + 1) == '\n') i++;
      }

      //Iterate FNV-1a hash
      hash *= 0x100000001b3L; // FNV-1a 64-bit prime
      hash ^= c;
    }
    return Long.toString(hash);
  }

  // management

  public String summary(ValueSet vs) {
    if (vs == null)
      return "null";

    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (ValueSet.ConceptSetComponent cc : vs.getCompose().getIncludeList())
      b.append("Include "+getIncSummary(cc));
    for (ValueSet.ConceptSetComponent cc : vs.getCompose().getExcludeList())
      b.append("Exclude "+getIncSummary(cc));
    return b.toString();
  }

  private String getIncSummary(ValueSet.ConceptSetComponent cc) {
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder();
    for (UriType vs : cc.getValueSetList())
      b.append(vs.asStringValue());
    String vsd = b.length() > 0 ? " where the codes are in the value sets ("+b.toString()+")" : "";
    String system = cc.getSystem();
    if (cc.hasConcept())
      return Integer.toString(cc.getConceptList().size())+" codes from "+system+vsd;
    if (cc.hasFilter()) {
      String s = "";
      for (ValueSet.ConceptSetFilterComponent f : cc.getFilterList()) {
        if (!Utilities.noString(s))
          s = s + " & ";
        s = s + f.getProperty()+" "+(f.hasOp() ? f.getOp().toCode() : "?")+" "+f.getValue();
      }
      return "from "+system+" where "+s+vsd;
    }
    return "All codes from "+system+vsd;
  }

  public String summary(Coding code) {
    return code.getSystem()+"#"+code.getCode()+(code.hasDisplay() ? ": \""+code.getDisplay()+"\"" : "");
  }

  public String summary(CodeableConcept code) {
    StringBuilder b = new StringBuilder();
    b.append("{");
    boolean first = true;
    for (Coding c : code.getCodingList()) {
      if (first) first = false; else b.append(",");
      b.append(summary(c));
    }
    b.append("}: \"");
    b.append(code.getText());
    b.append("\"");
    return b.toString();
  }

  /**
   * Forget the results that say only that a server failed, couldn't be reached, or doesn't support a code system
   * (unless those are kept for later runs), so that it is asked again: the
   * validations and expansions, and the value sets and code systems that couldn't be looked up. They are only ever in
   * memory (see store), so there is nothing to save. Answers are kept, including that something was not found
   */
  public void forgetServerFailures() {
    synchronized (lock) {
      for (NamedCache nc : caches.values()) {
        for (CacheEntry e : new ArrayList<>(nc.map.values())) {
          if (isForgettable(e)) {
            take(e);
          }
        }
      }
      forgetFailedLookups(vsCache, vsTransient);
      forgetFailedLookups(csCache, csTransient);
    }
  }

  private static void forgetFailedLookups(Map<String, ?> found, Map<String, Long> failed) {
    for (String canonical : new ArrayList<>(failed.keySet())) {
      forgetFailedLookup(found, failed, canonical);
    }
  }

  /** under the lock. One that found something is still transient if the registry couldn't be asked, but isn't a failure */
  private static void forgetFailedLookup(Map<String, ?> found, Map<String, Long> failed, String canonical) {
    if (found.get(canonical) == null) {
      found.remove(canonical);
      failed.remove(canonical);
    }
  }

  /** see {@link #FAILURE_MEMORY_MS}. Applies to the failures already remembered too */
  public void setFailureMemoryMs(long failureMemoryMs) {
    this.failureMemoryMs = failureMemoryMs;
  }

  /** Whether a failure that happened then (System.nanoTime()) is too old to be relied on, so the server is to be asked again */
  private boolean isExpired(long failedAt) {
    return System.nanoTime() - failedAt >= TimeUnit.MILLISECONDS.toNanos(failureMemoryMs);
  }

  /**
   * Whether the entry is one that is only remembered for a while, and until a server loses its cache: a server
   * failure, or a server saying it doesn't support a code system, when that isn't kept for later runs (see store).
   * The server that said so may have been the wrong one to ask, or may have the code system by now
   */
  private boolean isForgettable(CacheEntry e) {
    return isTransientFailure(e) || (!e.persistent && isCodeSystemUnsupported(e));
  }

  /** under the lock: the entry with this key, or null. A failure that is too old is taken out, and not returned */
  private CacheEntry find(NamedCache nc, String key) {
    CacheEntry e = nc.map.get(key);
    if (e != null && isForgettable(e) && isExpired(e.storedAt)) {
      take(e);
      return null;
    }
    return e;
  }

  /**
   * Removes the answers about this code system, and from the file at the next save: it is saved over what is there, or
   * if another process has written the file since, or it has no nonce, it is merged without the answers that don't say
   * what they depend on (see {@link NamedCache#cleared})
   */
  public void removeCS(String url) {
    synchronized (lock) {
      String name = getSystemNameKeyGenerator().getNameForSystem(url);
      NamedCache nc = caches.get(name);
      if (nc != null) {
        for (CacheEntry e : nc.map.values()) {
          unindex(e);
        }
        if (!nc.list.isEmpty()) {
          nc.cleared = true;
          nc.dirty = true;
        }
        nc.map.clear();
        nc.list.clear();
      }
    }   
  }

  public String getFolder() {
    return folder;
  }

  public Map<String, String> servers() {
    Map<String, String> servers = new HashMap<>();
//    servers.put("http://local.fhir.org/r2", "tx.fhir.org");
//    servers.put("http://local.fhir.org/r3", "tx.fhir.org");
//    servers.put("http://local.fhir.org/r4", "tx.fhir.org");
//    servers.put("http://local.fhir.org/r5", "tx.fhir.org");
//
//    servers.put("https://tx-dev.fhir.org/r2", "tx.fhir.org");
//    servers.put("https://tx-dev.fhir.org/r3", "tx.fhir.org");
//    servers.put("https://tx-dev.fhir.org/r4", "tx.fhir.org");
//    servers.put("https://tx-dev.fhir.org/r5", "tx.fhir.org");

    servers.put("https://tx.fhir.org/r2", "tx.fhir.org");
    servers.put("https://tx.fhir.org/r3", "tx.fhir.org");
    servers.put("https://tx.fhir.org/r4", "tx.fhir.org");
    servers.put("https://tx.fhir.org/r5", "tx.fhir.org");

    return servers;
  }

  public boolean hasValueSet(String canonical) {
    synchronized (lock) {
      Long failedAt = vsTransient.get(canonical);
      if (failedAt != null && isExpired(failedAt)) {
        forgetFailedLookup(vsCache, vsTransient, canonical);
      }
      return vsCache.containsKey(canonical);
    }
  }

  public boolean hasCodeSystem(String canonical) {
    synchronized (lock) {
      Long failedAt = csTransient.get(canonical);
      if (failedAt != null && isExpired(failedAt)) {
        forgetFailedLookup(csCache, csTransient, canonical);
      }
      return csCache.containsKey(canonical);
    }
  }

  public SourcedValueSet getValueSet(String canonical) {
    SourcedValueSetEntry sp;
    synchronized (lock) {
      sp = vsCache.get(canonical);
    }
    if (sp == null) {
      return null;
    } else if (sp.resource != null) {
      // a copy, as one read from a file is: the caller can change it, and it is given to every context that asks
      return new SourcedValueSet(sp.getServer(), sp.resource.copy(Base.COPY_NOTHING));
    } else if (folder == null) {
      return null;
    } else {
      try {
        return new SourcedValueSet(sp.getServer(), sp.getFilename() == null ? null : (ValueSet) new JsonParser(context.getModelContext()).parseFile(Utilities.path(folder, sp.getFilename())));
      } catch (Exception e) {
        return null;
      }
    }
  }

  public SourcedCodeSystem getCodeSystem(String canonical) {
    SourcedCodeSystemEntry sp;
    synchronized (lock) {
      sp = csCache.get(canonical);
    }
    if (sp == null) {
      return null;
    } else if (sp.resource != null) {
      // a copy, as one read from a file is: the caller can change it, and it is given to every context that asks
      return new SourcedCodeSystem(sp.getServer(), sp.resource.copy(Base.COPY_NOTHING));
    } else if (folder == null) {
      return null;
    } else {
      try {
        return new SourcedCodeSystem(sp.getServer(), sp.getFilename() == null ? null : (CodeSystem) new JsonParser(context.getModelContext()).parseFile(Utilities.path(folder, sp.getFilename())));
      } catch (Exception e) {
        return null;
      }
    }
  }

  /**
   * Write an externals file from a copy of what it records, taken under the lock and numbered then: outside the lock,
   * one file at a time, and only if no later copy has been written already - two threads that cache at once write in
   * either order, and the older copy must not end up on disk
   */
  private void writeExternals(String name, org.hl7.fhir.utilities.json.model.JsonObject j, long copy) throws IOException {
    if (folder == null) {
      return;
    }
    synchronized (externalsWriteLock) {
      Long written = externalsWritten.get(name);
      if (written != null && written > copy) {
        return;
      }
      org.hl7.fhir.utilities.json.parser.JsonParser.compose(j, ManagedFileAccess.file(Utilities.path(folder, name)), true);
      externalsWritten.put(name, copy);
    }
  }

  public void cacheValueSet(String canonical, SourcedValueSet svs) {
    cacheValueSet(canonical, svs, true);
  }

  /**
   * @param persistent false if svs is the result of a failed lookup, so it's kept for this run but not saved
   */
  public void cacheValueSet(String canonical, SourcedValueSet svs, boolean persistent) {
    if (canonical == null) {
      return;
    }
    try {
      // the vs file is written before the entry that names it is put in the cache: another thread can read it as soon
      // as it is there. Each has its own name, so this needs no lock
      SourcedValueSetEntry entry = null;
      if (svs != null) {
        // one that isn't saved isn't written: nothing would ever read the file again
        String fn = folder != null && persistent ? "vs-"+UUIDUtilities.makeUuidLC()+".json" : null;
        if (fn != null) {
          new JsonParser(context.getModelContext()).composeFile(Utilities.path(folder, fn), svs.getVs());
        }
        entry = new SourcedValueSetEntry(svs.getServer(), fn);
        if (fn == null) {
          // hasValueSet() says it is known, so it has to be here to be given out
          entry.resource = svs.getVs();
        }
      }
      org.hl7.fhir.utilities.json.model.JsonObject j = new org.hl7.fhir.utilities.json.model.JsonObject();
      long copy;
      synchronized (lock) {
        if (persistent) {
          vsTransient.remove(canonical);
        } else {
          vsTransient.put(canonical, System.nanoTime());
        }
        vsCache.put(canonical, entry);
        for (String k : vsCache.keySet()) {
          if (vsTransient.containsKey(k)) {
            continue;
          }
          SourcedValueSetEntry sve = vsCache.get(k);
          if (sve == null) {
            j.add(k, new JsonNull());
          } else {
            org.hl7.fhir.utilities.json.model.JsonObject e = new org.hl7.fhir.utilities.json.model.JsonObject();
            e.set("server", sve.getServer());
            if (sve.getFilename() != null) {
              e.set("filename", sve.getFilename());
            }
            j.add(k, e);
          }
        }
        copy = ++externalsCopies;
      }
      writeExternals("vs-externals.json", j, copy);
    } catch (Exception e) {
      log.error("Error caching ValueSet "+canonical+": "+e.getMessage(), e);
    }
  }

  public void cacheCodeSystem(String canonical, SourcedCodeSystem scs) {
    cacheCodeSystem(canonical, scs, true);
  }

  /**
   * @param persistent false if scs is the result of a failed lookup, so it's kept for this run but not saved
   */
  public void cacheCodeSystem(String canonical, SourcedCodeSystem scs, boolean persistent) {
    if (canonical == null) {
      return;
    }
    try {
      // the cs file is written before the entry that names it is put in the cache: another thread can read it as soon
      // as it is there. Each has its own name, so this needs no lock
      SourcedCodeSystemEntry entry = null;
      if (scs != null) {
        // one that isn't saved isn't written: nothing would ever read the file again
        String fn = folder != null && persistent ? "cs-"+UUIDUtilities.makeUuidLC()+".json" : null;
        if (fn != null) {
          new JsonParser(context.getModelContext()).composeFile(Utilities.path(folder, fn), scs.getCs());
        }
        entry = new SourcedCodeSystemEntry(scs.getServer(), fn);
        if (fn == null) {
          // hasCodeSystem() says it is known, so it has to be here to be given out
          entry.resource = scs.getCs();
        }
      }
      org.hl7.fhir.utilities.json.model.JsonObject j = new org.hl7.fhir.utilities.json.model.JsonObject();
      long copy;
      synchronized (lock) {
        if (persistent) {
          csTransient.remove(canonical);
        } else {
          csTransient.put(canonical, System.nanoTime());
        }
        csCache.put(canonical, entry);
        for (String k : csCache.keySet()) {
          if (csTransient.containsKey(k)) {
            continue;
          }
          SourcedCodeSystemEntry sve = csCache.get(k);
          if (sve == null) {
            j.add(k, new JsonNull());
          } else {
            org.hl7.fhir.utilities.json.model.JsonObject e = new org.hl7.fhir.utilities.json.model.JsonObject();
            e.set("server", sve.getServer());
            if (sve.getFilename() != null) {
              e.set("filename", sve.getFilename());
            }
            j.add(k, e);
          }
        }
        copy = ++externalsCopies;
      }
      writeExternals("cs-externals.json", j, copy);
    } catch (Exception e) {
      log.error("Error caching CodeSystem "+canonical+": "+e.getMessage(), e);
    }
  }

  public CacheToken generateSubsumesToken(ValidationOptions options, Coding parent, Coding child, Parameters expParameters) {
    try {
      CacheToken ct = new CacheToken();
      if (parent.hasSystem()) {
        ct.setName(getSystemName(parent.getSystem(), ct.getName()));
      }
      if (child.hasSystem()) {
        ct.setName(getSystemName(child.getSystem(), ct.getName()));
      }
      JsonParser json = new JsonParser(context.getModelContext());
      json.setOutputStyle(OutputStyle.PRETTY);
      String expJS = expParamsJson(json, expParameters);
      ct.setRequest( "{\"op\": \"subsumes\", \"parent\" : "+json.composeString(parent, "code")+", \"child\" :"+json.composeString(child, "code")+(options == null ? "" : ", "+options.toJson())+", \"profile\": "+expJS+"}");
      ct.setKey(String.valueOf(hashJson(ct.getRequest())));
      return ct;
    } catch (IOException e) {
      throw new Error(e);
    }
  }

  public Boolean getSubsumes(CacheToken cacheToken) {
   if (cacheToken.getKey() == null) {
     return null;
   }
   synchronized (lock) {
     requestCount++;
     NamedCache nc = getNamedCache(cacheToken);
     CacheEntry e = find(nc, cacheToken.getKey());
     if (e != null && !e.foreign) {
       hitCount++;
       return e.s.result;
     }
     networkCount++;
   }
   captureDependencies(cacheToken);
   return null;
  }

  public void cacheSubsumes(CacheToken cacheToken, Boolean b, boolean persistent) {
    if (cacheToken.getKey() != null) {
      CacheEntry e = newEntry(cacheToken, persistent);
      if (e == null) {
        return;
      }
      e.s = new SubsumesResult(b);
      NamedCache toSave = null;
      synchronized (lock) {
        if (stillHolds(cacheToken, e)) {
          toSave = store(cacheToken, persistent, getNamedCache(cacheToken), e);
        }
      }
      write(toSave);
    }
  }


  public CacheToken generateLookupPropertiesToken(String system, String version, String code, Set<String> properties) {
    CacheToken ct = new CacheToken();
    ct.setName(getSystemName(system, ct.getName()));
    CommaSeparatedStringBuilder b = new CommaSeparatedStringBuilder(", ");
    for (String p : new TreeSet<>(properties)) {
      b.append("\"" + Utilities.escapeJson(p) + "\"");
    }
    ct.setRequest("{\"op\": \"lookup-properties\", \"system\" : \"" + Utilities.escapeJson(system) + "\", \"version\" : " + (version == null ? "null" : "\"" + Utilities.escapeJson(version) + "\"")
      + ", \"code\" : \"" + Utilities.escapeJson(code) + "\", \"properties\" : [" + b + "]}");
    ct.setKey(String.valueOf(hashJson(ct.getRequest())));
    return ct;
  }

  /**
   * what's cached for the token, or null if there's nothing cached. This is the cached result
   * itself, not a copy: every caller gets the same map and lists, so they can't be changed
   */
  public PropertiesResult getLookupProperties(CacheToken cacheToken) {
    if (cacheToken.getKey() == null) {
      return null;
    }
    synchronized (lock) {
      requestCount++;
      NamedCache nc = getNamedCache(cacheToken);
      CacheEntry e = find(nc, cacheToken.getKey());
      if (e == null || e.p == null) {
        networkCount++;
        return null;
      } else {
        hitCount++;
        return e.p;
      }
    }
  }

  public void cacheLookupProperties(CacheToken cacheToken, Map<String, List<String>> properties, boolean persistent) {
    if (cacheToken.getKey() != null) {
      NamedCache toSave = null;
      synchronized (lock) {
        NamedCache nc = getNamedCache(cacheToken);
        CacheEntry e = new CacheEntry();
        e.request = cacheToken.getRequest();
        e.persistent = persistent;
        e.p = new PropertiesResult(properties);
        toSave = store(cacheToken, persistent, nc, e);
      }
      write(toSave);
    }
  }

  public String getReport() {
    synchronized (lock) {
      int c = 0;
      for (NamedCache nc : caches.values()) {
        c += nc.list.size();
      }
      return "txCache report: "+
        c+" entries in "+caches.size()+" buckets + "+vsCache.size()+" VS, "+csCache.size()+" CS & "+serverMap.size()+" SM. Hitcount = "+hitCount+"/"+requestCount+", "+networkCount;
    }
  }
}