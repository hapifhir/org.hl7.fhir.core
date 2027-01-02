package org.hl7.fhir.r5.terminologies.client;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.hl7.fhir.exceptions.TerminologyServiceException;
import org.hl7.fhir.r5.extensions.ExtensionDefinitions;
import org.hl7.fhir.r5.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r5.model.Parameters.ParametersParameterComponent;
import org.hl7.fhir.r5.model.*;
import org.hl7.fhir.r5.terminologies.CodeSystemUtilities;
import org.hl7.fhir.r5.terminologies.ImplicitValueSets;
import org.hl7.fhir.r5.terminologies.ValueSetUtilities;
import org.hl7.fhir.r5.terminologies.client.TerminologyClientContext.TerminologyClientContextUseType;
import org.hl7.fhir.r5.terminologies.utilities.TerminologyCache;
import org.hl7.fhir.r5.terminologies.utilities.TerminologyCache.SourcedCodeSystem;
import org.hl7.fhir.r5.terminologies.utilities.TerminologyCache.SourcedValueSet;
import org.hl7.fhir.r5.utils.client.EFhirClientException;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.VersionUtil;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.hl7.fhir.utilities.*;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.*;


/**
 * The terminology servers a worker context uses: the master server, and whatever other servers the ecosystem
 * routes requests to. Each is held as a TerminologyClientContext.
 * <p>
 * <b>The manager owns its clients, and they are frozen.</b> A client given to setMasterClient(), and every client
 * the manager creates for another server, is frozen (see ITerminologyClient5.freeze()), because it is shared by every thread
 * using the worker context. Set a client up - client headers, format, languages, request id provider - before
 * giving it to the manager: afterwards those setters throw an IllegalStateException, whoever calls them. What can
 * still be changed is what this class passes on to the master client - setUserAgent() and setLogger() -
 * and the cache id, which the contexts look after.
 * The exception is a client whose context started from recorded metadata (see setUseRecordedMetadata()): it isn't frozen
 * until the first request is made. Treat it as if it was.
 * <p>
 * <b>Threads.</b> A worker context is used by many threads at once, and they all route their requests through one
 * manager. What it holds, and how each part is kept safe:
 * <ul>
 * <li><b>The server table</b> ({@code serverList}, {@code serverMap}): a context per server address. Making one
 * reads the server's capabilities and starts a cache on it (see {@link TerminologyClientContext}), which takes
 * seconds, and there must never be two for one address: two contexts would mean two caches on the server, and two
 * records of what it holds. So a context is made by the first thread that wants it (see {@link #contextFor}), with a
 * placeholder in the table while it is being made; other threads that want the same server wait for it, and threads
 * that want other servers don't. The table's lock ({@code tableLock}) is held only to look up, reserve and publish
 * - never while a server is asked anything. The list and the map are concurrent collections, so routing reads them
 * without the lock. getServerMap() returns a copy, so a report can list the servers while requests are running.</li>
 * <li><b>The routing tables</b> ({@code resMap}: what the registry said about a code system; {@code serverSupportMap}:
 * whether a candidate server has a code system): concurrent maps. The registry and the servers are asked outside any
 * lock, so two threads can ask the same question at once. Only answers are remembered: a check that failed is
 * counted against the server ({@code serverFailures}), and never replaces another thread's answer. Saving
 * {@code system-map.json} is serialised.</li>
 * <li><b>The internal log</b>: a synchronized list, and checking for a message and adding it is one step, so a
 * message is logged once. getInternalLog() returns a copy, and clearInternalLog() empties it.</li>
 * <li><b>Switching the ecosystem off</b> after it fails repeatedly happens once, under the table's lock. It is
 * switched on again after a while (see {@code usesEcosystem}), or when a server loses its cache (see
 * {@link #serverCacheLost}).</li>
 * </ul>
 * Setting up a manager - the factory, the master client, the cache, the expansion parameters, copy() - is not for
 * concurrent use: it happens before the worker context is shared.
 */
public class TerminologyClientManager implements ITerminologyClientManager, ServerCacheCoordinator.LostCacheListener {

  // this and expParameters are replaced, never changed, while requests are being made
  private volatile ImplicitValueSets implicitValueSets;

  public class ServerOptionList {
    private String url;
    private List<String> authoritative = new ArrayList<String>();
    private List<String> candidates = new ArrayList<String>();
    private String language; // the language this resolution was made for (null = no language; see Language Specific Claims in the tx ecosystem IG)
    private boolean fallback; // the registry couldn't be asked, so this is just the master server - don't persist it, and ask the registry again after failureMemoryMs
    private final long madeAt = System.nanoTime();
    
    public ServerOptionList(String url, String address) {
      this.url = url;
      candidates.add(address);
    }
    
    public ServerOptionList(String url) {
      this.url = url;
    }

    public ServerOptionList(String url,List<String> auth, List<String> cand) {
      this.url = url;
      authoritative.addAll(auth);
      candidates.addAll(cand);
    }

    public void replace(String src, String dst) {
      for (int i = 0; i < candidates.size(); i++) {
        if (candidates.get(i).contains("://"+src)) {
          candidates.set(i, candidates.get(i).replace("://"+src, "://"+dst));
        }
      }
      for (int i = 0; i < authoritative.size(); i++) {
        if (authoritative.get(i).contains("://"+src)) {
          authoritative.set(i, authoritative.get(i).replace("://"+src, "://"+dst));
        }
      }      
    }

    @Override
    public String toString() {
      return "["+url+(language == null ? "" : " in "+language)+ "]: authoritative = " + CommaSeparatedStringBuilder.join("|", authoritative)+ ", candidates=" + CommaSeparatedStringBuilder.join("|", candidates);
    }    
    
  }

  public ITerminologyClientFactory5 getFactory() {
    return factory;
  }

  public class InternalLogEvent {
    private boolean error;
    private String message;
    private String server;
    private String vs;
    private String systems;
    private String choices;
    private String context;
    private String request;
    protected InternalLogEvent(String message, String server, String vs, String systems, String choices) {
      super();
      this.message = message;
      this.server = server;
      this.vs = vs;
      this.systems = systems;
      this.choices = choices;
    }
    protected InternalLogEvent(String message, String ctxt, String request) {
      super();
      error = true;
      this.message = message;
      this.context = ctxt;
      this.request = request;
    }
    public String getMessage() {
      return message;
    }
    public String getVs() {
      return vs;
    }
    public String getSystems() {
      return systems;
    }
    public String getChoices() {
      return choices;
    }
    public String getServer() {
      return server;
    }
    public boolean isError() {
      return error;
    }
    public String getContext() {
      return context;
    }
    public String getRequest() {
      return request;
    }
  }

  /**
   * A server that might have a code system couldn't be asked whether it does, and no other server is known to have it.
   * The request that needed a server fails with this, rather than going to the primary server: that would say the code
   * system is unknown, which isn't known to be true, and would be remembered for the rest of the run
   */
  public static class CandidateServerUnavailableException extends TerminologyServiceException {
    private static final long serialVersionUID = 1L;
    private final String server;

    public CandidateServerUnavailableException(String server, String message, Throwable cause) {
      super(message, cause);
      this.server = server;
    }

    /** the address of the server that couldn't be asked */
    public String getServer() {
      return server;
    }
  }

  /** Another thread tried to make the context for a server, and failed, while this one waited for it (see contextFor) */
  private static class SharedFailureException extends TerminologyServiceException {
    private static final long serialVersionUID = 1L;

    private SharedFailureException(String message, Throwable cause) {
      super(message, cause);
    }
  }

  /** how many times in a row asking a candidate server has failed, and how it failed last */
  private static class ServerFailures {
    private final int count;
    private final Exception last;
    private final long at = System.nanoTime();

    private ServerFailures(int count, Exception last) {
      this.count = count;
      this.last = last;
    }
  }

  public static final String UNRESOLVED_VALUESET = "--unknown--";

  // a candidate server that fails more often than this in a row isn't asked again for failureMemoryMs. Then it is asked
  // once, and if that fails too, not for that long again (as for the registry)
  private static final int MAX_SERVER_FAILURES = 3;

  // the code systems (system, or system|version) that a server said it doesn't support, and when it said so
  // (System.nanoTime). Remembered like the other failures: for failureMemoryMs, or until a server loses its cache,
  // since the server that was asked may have been the wrong one (the registry couldn't be asked), or may have the
  // code system by now. Read and written by every validation, on any thread: synchronized (not concurrent, which
  // refuses null)
  private final Map<String, Long> unsupportedCodeSystems = Collections.synchronizedMap(new HashMap<>());

  private static final boolean IGNORE_TX_REGISTRY = false;
  
  private ITerminologyClientFactory5 factory;
  // the contexts, the master first. Copy on write: it's rarely changed, and read (and iterated) on every routing
  private final List<TerminologyClientContext> serverList = new CopyOnWriteArrayList<>();
  // the contexts by server address. Synchronized rather than concurrent, because callers look up null addresses
  private final Map<String, TerminologyClientContext> serverMap = Collections.synchronizedMap(new HashMap<>());
  // contexts being made, by server address (see contextFor). Guarded by tableLock
  private final Map<String, FutureTask<TerminologyClientContext>> making = new HashMap<>();
  /** the number in the id of the last client made (the master is 1): ids are for the logs, and are never reused */
  private final AtomicInteger lastClientId = new AtomicInteger(1);
  // held to look up, reserve and publish a context; never while a server is being asked anything
  private final Object tableLock = new Object();
  private final Map<String, Boolean> serverSupportMap = new ConcurrentHashMap<>(); // whether server^codesystem is usable there. Only answers, never failures
  private final Map<String, ServerFailures> serverFailures = new ConcurrentHashMap<>(); // by candidate server address; removed when it answers
  private final Map<String, ServerOptionList> resMap = new ConcurrentHashMap<>(); // client resolution list
  private final Object saveLock = new Object(); // serialises writing system-map.json
  private volatile List<InternalLogEvent> internalLog = Collections.synchronizedList(new ArrayList<>());
  protected volatile Parameters expParameters;

  private TerminologyCache cache;

  private File cacheFile;
  private String usage;

  // the ecosystem coordination server (tx-reg) - see setMasterClient. null when there is no ecosystem
  private String monitorServiceURL;

  // the registry the persisted resolutions in system-map.json were made against (see setCache)
  private String cacheRegistryURL;

  // whether the registry is asked: read it through usesEcosystem(), which switches it on again when it is time to
  private volatile boolean useEcosystem;
  private long ecosystemOffSince; // System.nanoTime() when it was switched off, because it failed. Guarded by tableLock
  private volatile long failureMemoryMs = TerminologyCache.FAILURE_MEMORY_MS;

  private volatile boolean useRecordedMetadata; // see setUseRecordedMetadata

  private ILoggingService logger;

  private volatile int ecosystemfailCount; // consecutive failures; counted under tableLock

  // canonicals for which a findValueSetOnServer / findCodeSystemOnServer call failed in this run
  // (registry or server down, timeout, error) rather than got an answer - see lookupFailed().
  // Only ever added to, so a concurrent lookup of the same canonical can't clear a failure
  private Set<String> failedLookups = ConcurrentHashMap.newKeySet();

  // hosts (with the usage, if there is one: see unknownHostKey) that the registry said, when it
  // found no server for a code system on them, no server hosts any code system on at all
  // (unknown-host: see 'Unknown Hosts' in the tx ecosystem IG). The registry isn't asked about
  // any other code system on them in this run. Not persisted: like any other resolution that
  // found nothing, it's asked again next run
  private Set<String> unknownHosts = ConcurrentHashMap.newKeySet();

  // Set once by shutdown(). A manager must release its hold on each server context
  // exactly once, or the holder count those contexts keep goes wrong and a shared
  // cache is closed while another manager is still using it - so repeat shutdowns
  // (unload() is a best-effort path that may run more than once) do nothing here.
  private boolean isShutdown; // guarded by tableLock

  public TerminologyClientManager(ITerminologyClientFactory5 factory, ILoggingService logger) {
    super();
    this.factory = factory;
    this.logger = logger;
    implicitValueSets = new ImplicitValueSets(null);
  }

  /**
   * Adopt another manager's servers. Note that this shares the server contexts by
   * reference - it does not build new ones - so afterwards both managers are using
   * the same connections and the same server-side terminology caches. Each context
   * is retained here so it knows it now has two holders, and only releases its
   * cache when the last of them shuts down (see TerminologyClientContext.shutdown).
   * <p>
   * The terminology cache is shared too, so what a server that this manager adds says about itself is cached. Two
   * things aren't copied:
   * <ul>
   * <li>the expansion parameters: the worker context sets its own copy of them here, so that the requests it makes
   * and the servers chosen for them always go by the same parameters</li>
   * <li>the file the routes are saved in (system-map.json): each manager saves all the routes it has, so two saving
   * to one file would drop each other's. The routes found so far are copied; ones this manager finds aren't saved</li>
   * </ul>
   */
  public void copy(TerminologyClientManager other) {
    // one snapshot of the other manager's table, for both the holds and the copy: a context it made in between would
    // otherwise be shared without a hold, and ended under this one
    List<TerminologyClientContext> servers;
    Map<String, TerminologyClientContext> map;
    synchronized (other.tableLock) {
      servers = new ArrayList<>(other.serverList);
      map = new HashMap<>(other.serverMap);
    }
    for (TerminologyClientContext server : servers) {
      server.retain();
      server.getCoordinator().addListener(this);
    }
    synchronized (tableLock) {
      serverList.addAll(servers);
      serverMap.putAll(map);
    }
    resMap.putAll(other.resMap);
    unknownHosts.addAll(other.unknownHosts);
    serverFailures.putAll(other.serverFailures);
    // putAll reads the other's one at a time, without its lock
    synchronized (other.unsupportedCodeSystems) {
      unsupportedCodeSystems.putAll(other.unsupportedCodeSystems);
    }
    useEcosystem = other.useEcosystem;
    ecosystemfailCount = other.ecosystemfailCount;
    synchronized (other.tableLock) {
      ecosystemOffSince = other.ecosystemOffSince;
    }
    failureMemoryMs = other.failureMemoryMs;
    useRecordedMetadata = other.useRecordedMetadata;
    lastClientId.set(other.lastClientId.get());
    monitorServiceURL = other.monitorServiceURL;
    cacheRegistryURL = other.cacheRegistryURL;
    factory = other.factory;
    usage = other.usage;
    internalLog = other.internalLog;
    cache = other.cache;
  }


  public TerminologyClientContext chooseServer(ValueSet vs, Set<String> systems, boolean expand) throws TerminologyServiceException {
    return chooseServer(vs, systems, expand, null);
  }

  /**
   * Choose a server for a set of code systems.
   * 
   * language is the language(s) of the request being routed, in Accept-Language syntax, or null.
   * Language specific authoritative claims in the ecosystem registration are only considered when
   * a language is passed, so it should only be provided when the operation being routed is language
   * sensitive (an expansion where the display language matters, a validation that checks a display,
   * a lookup that returns designations). The routing language and the language on the subsequent
   * operation must agree, or the routing is meaningless.
   *
   * @throws CandidateServerUnavailableException if a server that might have the code systems couldn't be asked, and no
   * other server is known to have them
   */
  public TerminologyClientContext chooseServer(ValueSet vs, Set<String> systems, boolean expand, String language) throws TerminologyServiceException {
    return chooseServerInt(vs, withRequiredSupplements(vs, systems), expand, language);
  }

  private TerminologyClientContext chooseServerInt(ValueSet vs, Set<String> systems, boolean expand, String language) throws TerminologyServiceException {
    if (serverList.isEmpty()) {
      return null;
    }
    if (systems.contains(UNRESOLVED_VALUESET) || systems.isEmpty() || !usesEcosystem()) {
      return getMaster();
    }
    language = effectiveLanguage(language, expand);
    
    List<ServerOptionList> choices = new ArrayList<>();
    for (String s : systems) {
      choices.add(findServerForSystem(s, language));
    }    
    
    TerminologyClientContext agreed = findAuthoritativeServer(vs, systems, expand, choices);
    if (agreed != null) {
      return agreed;
    }

    for (String sys : systems) {
      String uri = sys.contains("|") ? sys.substring(0, sys.indexOf("|")) : sys;
      // this list is the list of code systems that have special handling on tx.fhir.org, and might not be resolved above.
      // we don't want them to go to secondary servers (e.g. VSAC) by accident (they might go deliberately above)
      if (Utilities.existsInList(uri, "http://snomed.info/sct") && systems.size() > 1) {
        Set<String> sct = new HashSet<>();
        sct.add("http://snomed.info/sct");
        return chooseServerInt(vs, sct, expand, language);
      }
      if (Utilities.existsInList(uri, "http://unitsofmeasure.org", "http://loinc.org", "http://snomed.info/sct",
        "http://www.nlm.nih.gov/research/umls/rxnorm", "http://hl7.org/fhir/sid/cvx", "urn:ietf:bcp:13", "urn:ietf:bcp:47",
        "urn:ietf:rfc:3986", "http://www.ama-assn.org/go/cpt", "urn:oid:1.2.36.1.2001.1005.17", "urn:iso:std:iso:3166",
        "http://varnomen.hgvs.org", "http://unstats.un.org/unsd/methods/m49/m49.htm", "urn:iso:std:iso:4217",
        "http://hl7.org/fhir/sid/ndc", "http://fhir.ohdsi.org/CodeSystem/concepts", "http://fdasis.nlm.nih.gov", "https://www.usps.com/")) {
        TerminologyClientContext pserver = findPrimaryServer(serverList);
        log(vs, pserver.getAddress(), systems, choices, "Use primary server for "+uri);
        return pserver;
      }
    }

    agreed = findCandidateServer(vs, systems, expand, choices);
    if (agreed != null) {
      return agreed;
    }


    // no agreement - take the one that is most authoritative
    Map<String, Integer> counts = new HashMap<>();
    for (ServerOptionList ol : choices) {
      for (String s : ol.authoritative) {
        counts.put(s, counts.getOrDefault(s, 0) + 1);
      }
    }
    // Find the maximum
    String max = counts.entrySet().stream()
        .max(Map.Entry.comparingByValue())
        .map(Map.Entry::getKey)
        .orElse(null);
    if (max != null) {
      log(vs, max, systems, choices, "Found most authoritative server "+max);
      return findClientContext(max, systems, expand);
    }

    // no agreement? Then what we do depends     
    if (vs != null) {
      if (vs.hasUserData(UserDataNames.render_external_link)) {
        String el = vs.getUserString(UserDataNames.render_external_link);
        if ("https://vsac.nlm.nih.gov".equals(el)) {
          el = getMaster().getAddress();
        }
        if (systems.size() == 1) {
          log(vs, el, systems, choices, "Not handled by any servers. Using source @ '"+el+"'");
        } else {
          log(vs, el, systems, choices, "Handled by multiple servers. Using source @ '"+el+"'");
        }        
        return findClientContext(el, systems, expand);
      } else {
        if (systems.size() == 1) {
          log(vs, serverList.get(0).getAddress(), systems, choices, "System not handled by any servers. Using primary server");
        } else {
          log(vs, serverList.get(0).getAddress(), systems, choices, "Systems handled by multiple servers. Using primary server");
        }
        return findClientContext(serverList.get(0).getAddress(), systems, expand);
      }      
    } else {
      if (systems.size() == 1) {
        log(vs, serverList.get(0).getAddress(), systems, choices, "System not handled by any servers. Using primary server");
      } else {
        log(vs, serverList.get(0).getAddress(), systems, choices, "Systems handled by multiple servers. Using primary server");
      }
      log(vs, serverList.get(0).getAddress(), systems, choices, "Fallback: primary server");
      return findClientContext(serverList.get(0).getAddress(), systems, expand);
    }
  }

  /**
   * the registry answered, but knows of no server at all for the system
   */
  /**
   * Choose a server that can handle all of these code systems by itself, or null if there isn't one.
   *
   * chooseServer() always picks a server, even when the systems are spread across servers and none of
   * them can do it all. This only returns a server when one server is authoritative or a candidate for
   * all of the systems (or there's only one system, or the ecosystem isn't in use), so the caller can
   * send a whole value set there, instead of splitting it up by code system (fhir-ig-publisher#1469)
   */
  public TerminologyClientContext chooseSingleServer(ValueSet vs, Set<String> systems, boolean expand) throws TerminologyServiceException {
    if (serverList.isEmpty() || systems.isEmpty() || systems.contains(UNRESOLVED_VALUESET)) {
      return null;
    }
    systems = withRequiredSupplements(vs, systems);
    if (systems.size() == 1 || !usesEcosystem()) {
      return chooseServer(vs, systems, expand);
    }
    String language = effectiveLanguage(null, expand);
    List<ServerOptionList> choices = new ArrayList<>();
    for (String s : systems) {
      choices.add(findServerForSystem(s, language));
    }
    TerminologyClientContext agreed = findAuthoritativeServer(vs, systems, expand, choices);
    if (agreed == null) {
      agreed = findCandidateServer(vs, systems, expand, choices);
    }
    if (agreed == null) {
      log(vs, null, systems, choices, "No single server handles all the systems");
    }
    return agreed;
  }

  /**
   * The supplements a value set requires (valueset-supplement) are routed as if they were code systems
   * in their own right: the server that does the operation has to know them, so a server that is
   * authoritative for the code system, but doesn't know the supplement, is the wrong choice (e.g. a
   * value set from the Canadian server that includes v3 ActCode, and requires the Infoway fr-CA
   * supplement to it, has to go to the Canadian server, not to tx.fhir.org). The registry resolves a
   * supplement url (and version) the same way it does a code system url.
   *
   * Returns a new set if anything is added - the caller's set is not changed (it may be immutable)
   */
  private Set<String> withRequiredSupplements(ValueSet vs, Set<String> systems) {
    if (vs == null) {
      return systems;
    }
    Set<String> res = null;
    for (Extension ext : vs.getExtensionsByUrl(ExtensionDefinitions.EXT_VS_CS_SUPPL_NEEDED)) {
      if (ext.hasValue() && ext.getValue().isPrimitive() && !Utilities.noString(ext.getValue().primitiveValue())) {
        String supp = ext.getValue().primitiveValue();
        if (!systems.contains(supp)) {
          if (res == null) {
            res = new HashSet<>(systems);
          }
          res.add(supp);
        }
      }
    }
    return res == null ? systems : res;
  }

  private TerminologyClientContext findAuthoritativeServer(ValueSet vs, Set<String> systems, boolean expand, List<ServerOptionList> choices) {
    // first we look for a server that's authoritative for all of them
    for (ServerOptionList ol : choices) {
      for (String s : ol.authoritative) {
        boolean ok = true;
        for (ServerOptionList t : choices) {
          if (!t.authoritative.contains(s)) {
            ok = false;
          }
        }
        if (ok) {
          log(vs, s, systems, choices, "Found authoritative server "+s);
          return findClientContext(s, systems, expand);
        }
      }
    }

    // now we look for a server that's authoritative for one of them and a candidate for the others.
    // A system that the registry knows no server for at all doesn't constrain the choice - any
    // server is as good as any other for it - so it doesn't stop a server qualifying here
    for (ServerOptionList ol : choices) {
      for (String s : ol.authoritative) {
        boolean ok = true;
        for (ServerOptionList t : choices) {
          if (!isUnresolved(t) && !t.authoritative.contains(s) && !t.candidates.contains(s)) {
            ok = false;
          }
        }
        if (ok) {
          log(vs, s, systems, choices, "Found partially authoritative server "+s);
          return findClientContext(s, systems, expand);
        }
      }
    }
    return null;
  }

  private TerminologyClientContext findCandidateServer(ValueSet vs, Set<String> systems, boolean expand, List<ServerOptionList> choices) {
    // now we look for a server that's a candidate for all of them (again, systems no server is
    // known for don't constrain the choice), and that actually has a usable copy of the code
    // systems. The support check costs a round trip (or several) per server, so it's only done
    // for a server that would otherwise be chosen, stopping at the first that passes. Note that
    // the outcome of the check is not written back to the ServerOptionList objects: they are
    // cached in resMap (and persisted to system-map.json), and must keep recording what the
    // registry actually said, not the outcome of a possibly-transient support check.
    // A server that couldn't be asked is passed over if another candidate has the code systems. If none does, the
    // request fails: whether the code systems are supported isn't known
    CandidateServerUnavailableException unavailable = null;
    Set<String> notAsked = new HashSet<>();
    for (ServerOptionList ol : choices) {
      for (String s : ol.candidates) {
        boolean ok = !notAsked.contains(s);
        for (ServerOptionList t : choices) {
          if (!isUnresolved(t) && !t.candidates.contains(s)) {
            ok = false;
          }
        }
        if (ok) {
          try {
            ok = actuallySupportsAll(vs, s, systems, choices);
          } catch (CandidateServerUnavailableException e) {
            log(vs, null, systems, choices, e.getMessage());
            notAsked.add(s);
            // (the primary server is where the request goes when no candidate has them, so it goes there anyway. It's
            // a candidate when the registry can't be asked)
            if (unavailable == null && !isPrimary(s)) {
              unavailable = e;
            }
            ok = false;
          }
        }
        if (ok) {
          log(vs, s, systems, choices, "Found candidate server " + s);
          return findClientContext(s, systems, expand);
        }
      }
    }
    if (unavailable != null) {
      throw unavailable;
    }
    return null;
  }

  private boolean isPrimary(String server) {
    return ManagedWebAccess.makeSecureRef(server).equals(ManagedWebAccess.makeSecureRef(getMaster().getAddress()));
  }

  private boolean isUnresolved(ServerOptionList choice) {
    return choice.authoritative.isEmpty() && choice.candidates.isEmpty();
  }

  /**
   * check that a candidate server really has a usable copy of each of the code systems
   * it is a candidate for. Systems where tx.fhir.org is among the candidates aren't
   * checked (then the registry is trusted)
   */
  private boolean actuallySupportsAll(ValueSet vs, String server, Set<String> systems, List<ServerOptionList> choices) {
    for (ServerOptionList t : choices) {
      if (isUnresolved(t) || !t.candidates.contains(server) || hasTxFhirOrgCandidate(t)) {
        continue;
      }
      if (!isSupportedServer(server, t.url)) {
        log(vs, null, systems, choices, "Candidate server "+server+" dropped for "+t.url+": no usable copy of the code system found there");
        return false;
      }
    }
    return true;
  }

  private boolean hasTxFhirOrgCandidate(ServerOptionList choice) {
    for (String s : choice.candidates) {
      if (isTxFhirOrg(s)) {
        return true;
      }
    }
    return false;
  }

  private boolean isSupportedServer(String server, String url) {
    if (isTxFhirOrg(server)) {
      return true;
    }
    return checkCSAvailable(server, url);
  }

  private boolean isTxFhirOrg(String s) {
    String server = s.replace("http://", "https://");
    return Utilities.startsWithInList(server, "https://tx.fhir.org/", "https://tx-dev.fhir.org/");
  }

  private TerminologyClientContext findPrimaryServer(List<TerminologyClientContext> serverList) {
    for (TerminologyClientContext sc : serverList) {
      if (Utilities.existsInList(sc.getAddress(), FhirSettings.getTxFhirProduction(), FhirSettings.getTxFhirDevelopment(), FhirSettings.getTxFhirLocal())) {
        return sc;
      }
    }
    return serverList.get(0);
  }

  public TerminologyClientContext chooseServer(String vs, boolean expand) throws TerminologyServiceException {
    return chooseServer(vs, expand, null);
  }

  public TerminologyClientContext chooseServer(String vs, boolean expand, String language) throws TerminologyServiceException {
    if (serverList.isEmpty()) {
      return null;
    }
    if (IGNORE_TX_REGISTRY || !usesEcosystem()) {
      return findClientContext(getMasterClient().getAddress(), null, expand);
    }
    language = effectiveLanguage(language, expand);
    String request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&valueSet="+Utilities.URLEncode(vs));
    if (usage != null) {
      request = request + "&usage="+usage;
    } 
    if (language != null) {
      request = request + "&language="+Utilities.URLEncode(language);
    }
    try {
      JsonObject json = fetchRegistryJson(request);
      for (JsonObject item : json.getJsonObjects("authoritative")) {
        return findClientContext(item.asString("url"), null, expand);
      }
      for (JsonObject item : json.getJsonObjects("candidates")) {
        return findClientContext(item.asString("url"), null, expand);
      }
    } catch (Exception e) {
      String msg = "Error resolving valueSet "+vs+": "+e.getMessage();
      logError(msg, vs, request);
      logger.logDebugMessage(ILoggingService.LogCategory.TX, ExceptionUtils.getStackTrace(e));
      // no server because the registry couldn't be asked, not because none has it
      failedLookups.add(vs);
    }
    return null; 
  }

  private void log(ValueSet vs, String server, Set<String> systems, List<ServerOptionList> choices, String message) {
    String svs = (vs == null ? "null" : vs.getVersionedUrl());
    String sys = systems.isEmpty() ? "--" : systems.size() == 1 ? systems.iterator().next() : systems.toString();
    String sch = choices.isEmpty() ? "--" : choices.size() == 1 ? choices.iterator().next().toString() : choices.toString();
    internalLog.add(new InternalLogEvent(message, server, svs, sys, sch));
  }

  private TerminologyClientContext findClientContext(String server, Set<String> systems, boolean expand) {
    TerminologyClientContext client = contextFor(server, systems == null ? null : () -> CommaSeparatedStringBuilder.join(",", systems));
    client.seeUse(systems, expand ? TerminologyClientContextUseType.expand : TerminologyClientContextUseType.validate);
    return client;
  }

  /**
   * The context for a server, made if there isn't one yet. It is looked up by the address as given (the master is
   * stored under its client's address), then made secure; one that is made is stored under the secure address.
   * <p>
   * Making a context reads the server's capabilities and starts a cache on it, which takes seconds, and there must
   * not be two for one server (two caches on it, and two records of what it holds). So the first thread that wants
   * one puts a placeholder (a {@link FutureTask}) in {@code making}, under the table's lock, and makes the context
   * outside it; a thread that wants the same server meanwhile waits for that one, and threads that want other servers
   * aren't held up. When it is made it is published - added to the list and the map, and the placeholder removed -
   * in one step under the lock. If making it fails, every thread that waited gets the failure, the placeholder is
   * removed, and the next thread that wants the server tries again (as each did before).
   *
   * @param forWhat what the server is wanted for, for the error message; null for none (then the error is the
   *                cause, wrapped)
   */
  private TerminologyClientContext contextFor(String address, java.util.function.Supplier<String> forWhat) {
    String server = ManagedWebAccess.makeSecureRef(address);
    FutureTask<TerminologyClientContext> task;
    boolean mine = false;
    synchronized (tableLock) {
      TerminologyClientContext existing = serverMap.get(address);
      if (existing == null) {
        existing = serverMap.get(server);
      }
      if (existing != null) {
        return existing;
      }
      task = making.get(server);
      if (task == null) {
        String id = "id" + lastClientId.incrementAndGet();
        ITerminologyClient5 master = getMasterClient();
        task = new FutureTask<>(() -> new TerminologyClientContext(factory.makeClientR5(id, server, master.getUserAgent(), master.getLogger()), cache, false, logger, useRecordedMetadata));
        making.put(server, task);
        mine = true;
      }
    }
    if (mine) {
      task.run(); // in this thread
    }
    try {
      TerminologyClientContext made = task.get(); // waits while another thread is making it
      if (mine) {
        boolean late;
        synchronized (tableLock) {
          making.remove(server);
          late = isShutdown;
          if (!late) {
            made.getCoordinator().addListener(this);
            serverList.add(made);
            serverMap.put(server, made);
          }
        }
        if (late) {
          // the manager was shut down while it was being made: it's of no further use
          made.shutdown();
        }
      }
      return made;
    } catch (ExecutionException e) {
      if (mine) {
        synchronized (tableLock) {
          making.remove(server);
        }
      }
      Throwable cause = e.getCause();
      if (cause instanceof Error) {
        throw (Error) cause;
      }
      String what = forWhat == null ? null : forWhat.get();
      String msg = what == null ? cause.toString() : "Error accessing "+server+" for "+what+": "+cause.getMessage();
      throw mine ? new TerminologyServiceException(msg, cause) : new SharedFailureException(msg, cause);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new TerminologyServiceException("Interrupted waiting for the terminology server "+server, e);
    }
  }

  /**
   * All access to the ecosystem coordination server (tx-reg) goes through here, so that
   * tests can supply their own registry responses without any network access
   * (see TerminologyClientManagerLanguageTest)
   */
  protected JsonObject fetchRegistryJson(String request) throws IOException, org.hl7.fhir.utilities.json.JsonException {
    return JsonParser.parseObjectFromUrl(request);
  }

  private ServerOptionList findServerForSystem(String s, String language) throws TerminologyServiceException {
    // resolutions are language specific - the server chosen for German requests is not the
    // right resolution for the same code system in English - so resolutions are remembered
    // (and persisted) against both the code system and the language they were made for.
    // The code system has the version that is asked about: the expansion parameters can fix it, and
    // servers have different versions, so a route found for one version isn't the route for another
    String url = applyFixedVersion(s);
    String key = routeKey(url, language);
    ServerOptionList serverList = resMap.get(key);
    if (serverList != null && serverList.fallback && isExpired(serverList.madeAt)) {
      resMap.remove(key, serverList);
      serverList = null;
    }
    if (serverList == null) {
      // the registry is asked outside any lock: two threads can ask at once. The first answer stored is kept
      serverList = decideWhichServer(url, language);
      // testing support
      try {
        serverList.replace("tx.fhir.org", host());
      } catch (MalformedURLException e) {
      }
      ServerOptionList stored = resMap.putIfAbsent(key, serverList);
      if (stored != null) {
        return stored;
      }
      save();
    }
    return serverList;
  }

  /**
   * What a route is remembered against, in resMap and system-map.json
   */
  private static String routeKey(String url, String language) {
    return language == null ? url : url+" in "+language;
  }

  private String host() throws MalformedURLException {
    URL url = URI.create(getMasterClient().getAddress()).toURL();
    if (url.getPort() > 0) {
      return url.getHost()+":"+url.getPort();
    } else {
      return url.getHost();
    }
  }

  /**
   * The language to use for routing: whatever the caller passed, if anything, else (for
   * expansions) whatever displayLanguage is fixed in the expansion parameters - the same
   * approach as the version handling in applyFixedVersion()
   */
  private String effectiveLanguage(String language, boolean expand) {
    if (language != null) {
      language = language.trim();
      if (language.isEmpty()) {
        language = null;
      }
    }
    if (language == null && expand && expParameters != null) {
      for (ParametersParameterComponent p : expParameters.getParameter()) {
        if ("displayLanguage".equals(p.getName()) && p.hasValuePrimitive()) {
          language = p.getValue().primitiveValue();
        }
      }
    }
    return language;
  }

  /**
   * The host of an http: or https: code system url (any version after '|' ignored), as the
   * registry gives it in unknown-host: lower case, with the port if it isn't the scheme's
   * default. null for anything else (urn:oid:, urn:uuid: ...)
   */
  public static String hostOf(String url) {
    if (url == null) {
      return null;
    }
    String base = url.contains("|") ? url.substring(0, url.indexOf("|")) : url;
    String lower = base.toLowerCase(Locale.ROOT);
    boolean https = lower.startsWith("https://");
    if (!https && !lower.startsWith("http://")) {
      return null;
    }
    try {
      URI uri = new URI(base);
      String host = uri.getHost();
      if (host == null || host.isEmpty()) {
        return null;
      }
      host = host.toLowerCase(Locale.ROOT);
      int port = uri.getPort();
      if (port > 0 && port != (https ? 443 : 80)) {
        host = host + ":" + port;
      }
      return host;
    } catch (URISyntaxException e) {
      return null;
    }
  }

  /**
   * What an unknown host is remembered under: the registry's answer depends on the usage
   * as well as the host (the FHIR version is fixed for a manager)
   */
  private String unknownHostKey(String url) {
    String host = hostOf(url);
    return host == null ? null : usage == null ? host : host + "|" + usage;
  }

  /** Whether the registry has said, in this run, that it knows of no code system on url's host */
  private boolean isUnknownHost(String url) {
    String hostKey = unknownHostKey(url);
    return hostKey != null && unknownHosts.contains(hostKey);
  }

  /**
   * The search for a canonical (url|version) on a server: by url, and by version if there is one. The url is
   * what's before the first '|' (a url can't have a '|' in it; a version could)
   */
  static String searchCriteria(String canonical) {
    CanonicalPair cp = CanonicalPair.of(canonical);
    return "?_format=json&url="+Utilities.URLEncode(cp.getUrl())+(cp.hasVersion() ? "&version="+Utilities.URLEncode(cp.getVersion()) : "");
  }

  /**
   * When a resolution of url found nothing, remember it if the registry said that it knows
   * of no code system on url's host at all
   */
  private void seeUnknownHost(String url, JsonObject json) {
    String host = hostOf(url);
    if (host != null && json.has("unknown-host") && host.equals(json.asString("unknown-host"))) {
      unknownHosts.add(unknownHostKey(url));
    }
  }

  /**
   * The code system to ask the registry about: with the version that the expansion parameters fix for it, if they do.
   * As in an expansion or validation, force-system-version applies whatever version is asked for, and system-version
   * only if none is
   */
  private String applyFixedVersion(String url) {
    int sep = url.indexOf("|");
    String forced = fixedVersion("force-system-version", sep < 0 ? url : url.substring(0, sep));
    if (forced != null) {
      return forced;
    }
    String dflt = sep < 0 ? fixedVersion("system-version", url) : null;
    return dflt == null ? url : dflt;
  }

  /** The value (url|version) of the first expansion parameter with the name that is about the code system, or null */
  private String fixedVersion(String name, String system) {
    if (expParameters != null) {
      for (ParametersParameterComponent p : expParameters.getParameter()) {
        if (name.equals(p.getName()) && p.hasValuePrimitive() && p.getValue().primitiveValue() != null && p.getValue().primitiveValue().startsWith(system+"|")) {
          return p.getValue().primitiveValue();
        }
      }
    }
    return null;
  }

  /**
   * Ask the registry which servers to use. url has the version to ask about, if there is one (see applyFixedVersion)
   */
  private ServerOptionList decideWhichServer(String url, String language) {
    if (IGNORE_TX_REGISTRY || !usesEcosystem()) {
      ServerOptionList ret = new ServerOptionList(url, getMasterClient().getAddress());
      // there is a registry, but it's switched off, because it stopped responding
      ret.fallback = !IGNORE_TX_REGISTRY && monitorServiceURL != null;
      return ret;
    }
    if (isUnknownHost(url)) {
      // the registry has said it knows of no code system on this host
      ServerOptionList ret = new ServerOptionList(url);
      ret.language = language;
      return ret;
    }
    String request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&url="+Utilities.URLEncode(url));
    if (usage != null) {
      request = request + "&usage="+usage;
    } 
    if (language != null) {
      request = request + "&language="+Utilities.URLEncode(language);
    }
    try {
      ServerOptionList ret = new ServerOptionList(url);
      ret.language = language;
      JsonObject json = fetchRegistryJson(request);
      for (JsonObject item : json.getJsonObjects("authoritative")) {
          ret.authoritative.add(item.asString("url"));
      }
      for (JsonObject item : json.getJsonObjects("candidates")) {
        ret.candidates.add(item.asString("url"));
      }
      if (ret.authoritative.isEmpty() && ret.candidates.isEmpty()) {
        seeUnknownHost(url, json);
      }
      return ret;
    } catch (Exception e) {
      String msg = "Error resolving system "+url+": "+e.getMessage();
      logError(msg, url, request);
      logger.logDebugMessage(ILoggingService.LogCategory.TX, ExceptionUtils.getStackTrace(e));
    }
    ServerOptionList ret = new ServerOptionList(url, getMasterClient().getAddress());
    ret.fallback = true;
    return ret;
  }

  /** Whether a failure that happened then (System.nanoTime()) is too old to be relied on, so what failed is to be asked again */
  /**
   * A server said that it doesn't support this code system, so the servers aren't asked about it again for a while
   * (see isUnsupportedCodeSystem)
   *
   * @param key the system, or system|version
   */
  public void seeUnsupportedCodeSystem(String key) {
    unsupportedCodeSystems.put(key, System.nanoTime());
  }

  /**
   * Whether a server said that it doesn't support this code system (seeUnsupportedCodeSystem), not longer ago than
   * the failure memory (setFailureMemoryMs), and with no server losing its cache since. After that the servers are
   * asked again
   */
  public boolean isUnsupportedCodeSystem(String key) {
    Long at = unsupportedCodeSystems.get(key);
    if (at == null) {
      return false;
    }
    if (isExpired(at)) {
      unsupportedCodeSystems.remove(key, at);
      return false;
    }
    return true;
  }

  private boolean isExpired(long failedAt) {
    return System.nanoTime() - failedAt >= TimeUnit.MILLISECONDS.toNanos(failureMemoryMs);
  }

  /** How long failures are remembered: see TerminologyCache.FAILURE_MEMORY_MS. Applies to those already remembered too */
  public void setFailureMemoryMs(long failureMemoryMs) {
    this.failureMemoryMs = failureMemoryMs;
  }

  /**
   * Whether to ask the registry. If it was switched off because it stopped responding, it is switched on again after
   * failureMemoryMs, and off again if the next request to it that counts fails
   */
  private boolean usesEcosystem() {
    if (useEcosystem || monitorServiceURL == null) {
      return useEcosystem;
    }
    synchronized (tableLock) {
      if (!useEcosystem && isExpired(ecosystemOffSince)) {
        ecosystemfailCount = MAX_SERVER_FAILURES;
        useEcosystem = true;
        forgetFallbackRoutes();
      }
      return useEcosystem;
    }
  }

  /** the routes to the master server that were only used because the registry couldn't be asked: it is asked again */
  private void forgetFallbackRoutes() {
    resMap.values().removeIf(route -> route.fallback);
  }

  /**
   * A server has lost the cache it kept for a client: it restarted, or the cache was not used for a while. What is
   * remembered about servers failing is from before that, so it is forgotten - about every server, and the registry -
   * and they are asked again. (They are also forgotten after a while: see setFailureMemoryMs. A server doesn't time out
   * the cache of a client that keeps using it.)
   * <p>
   * failedLookups stays: it says that a lookup's result can't be saved, and one that is under way relies on it. It
   * doesn't stop anything being asked again
   */
  @Override
  public void serverCacheLost() {
    serverFailures.clear();
    synchronized (tableLock) {
      ecosystemfailCount = 0;
      useEcosystem = monitorServiceURL != null;
    }
    forgetFallbackRoutes();
    unsupportedCodeSystems.clear();
    TerminologyCache c = cache;
    if (c != null) {
      c.forgetServerFailures();
    }
  }

  /**
   * true if a findValueSetOnServer / findCodeSystemOnServer / chooseServer(url) call for this canonical
   * failed in this run rather than got an answer, so a null result means 'unknown', not 'not found',
   * and shouldn't be remembered across runs
   */
  public boolean lookupFailed(String canonical) {
    return failedLookups.contains(canonical);
  }

  /**
   * Whether a candidate server has the content of a code system (canonical may have a version).
   * What its TerminologyCapabilities says comes first: if it lists the code system, that's enough,
   * whatever content it reports (listing it says the server supports it). Otherwise its CodeSystem
   * resources are searched for, and one with complete or fragment content is needed.
   *
   * Only candidates are checked (see actuallySupportsAll): a server that provides services for a
   * code system it says it has no content for (because it holds the concepts in its own tables)
   * has to be registered as authoritative for it
   *
   * The server's answer is remembered. If it couldn't be asked, that isn't an answer, so it isn't: this throws, and the
   * server is asked again next time, unless it has failed more than MAX_SERVER_FAILURES times in a row, the last of them
   * within failureMemoryMs. Nor is it remembered if it comes from recorded metadata, because the server hasn't been
   * asked yet (see setUseRecordedMetadata)
   */
  private boolean checkCSAvailable(String server, String canonical) throws CandidateServerUnavailableException {
    if (isTxFhirOrg(server)) {
      return true;
    }
    String key = server+"^"+canonical;
    Boolean known = serverSupportMap.get(key);
    if (known != null) {
      return known;
    }
    ServerFailures failures = serverFailures.get(server);
    if (failures != null && failures.count > MAX_SERVER_FAILURES && !isExpired(failures.at)) {
      throw unavailable(server, canonical, failures);
    }
    boolean ok;
    boolean fromRecord = false;
    try {
      TerminologyClientContext client = findClientContext(server, null, false);
      boolean connected = client.isConnected(); // before it's asked, since another thread might connect it meanwhile
      ok = client.supportsSystem(canonical);
      if (ok) {
        fromRecord = !connected;
      } else {
        ok = hasUsableCodeSystem(client, canonical);
        if (!ok && !connected) {
          // the search connected to the server, so now it's known what it supports
          ok = client.supportsSystem(canonical);
        }
      }
    } catch (Exception e) {
      if (!isRefusal(e)) {
        if (e instanceof SharedFailureException) {
          // the thread that tried counts it: it only failed once, however many threads were waiting
          ServerFailures counted = serverFailures.get(server);
          throw unavailable(server, canonical, counted == null ? new ServerFailures(1, e) : counted);
        }
        throw unavailable(server, canonical, serverFailures.merge(server, new ServerFailures(1, e), (was, now) -> new ServerFailures(was.count + 1, e)));
      }
      ok = false;
    }
    if (!fromRecord) {
      serverFailures.remove(server);
      serverSupportMap.put(key, ok);
    }
    return ok;
  }

  private CandidateServerUnavailableException unavailable(String server, String canonical, ServerFailures failures) {
    String msg = failures.last.getMessage() == null ? failures.last.getClass().getName() : failures.last.getMessage();
    return new CandidateServerUnavailableException(server, "The terminology server "+server+" might support the code system "+canonical+
      ", but it could not be asked: "+msg+(failures.count > MAX_SERVER_FAILURES ? " (it has failed "+failures.count+" times in a row, so it is not being asked again)" : ""), failures.last);
  }

  private boolean hasUsableCodeSystem(TerminologyClientContext client, String canonical) {
    String url = canonical.contains("|") ? canonical.substring(0, canonical.indexOf("|")) : canonical;
    if (canonical.contains("|")) {
      Bundle bnd = searchForCodeSystem(client, "?url=" + Utilities.escapeUrl(url)+"&version="+Utilities.escapeUrl(canonical.substring(canonical.indexOf("|")+1)));
      if (bnd.getEntry().size() > 0) {
        return anyUsableCodeSystem(bnd);
      }
    }
    return anyUsableCodeSystem(searchForCodeSystem(client, "?url=" + Utilities.escapeUrl(url)));
  }

  private Bundle searchForCodeSystem(TerminologyClientContext client, String criteria) {
    // (requests go through send(): if the server has lost this client's cache, a new one is started)
    Bundle bnd = client.send(again -> client.getClient().search("CodeSystem", criteria));
    if (bnd == null) {
      throw new TerminologyServiceException("The server returned no search results");
    }
    return bnd;
  }

  /**
   * Whether a failure to ask a server about a code system is an answer all the same: it can't be used for it. That's a
   * server that isn't approved for use, or one that refused the request (e.g. it doesn't support the search): a 4xx.
   * Not a 408 or 429 (it's too busy now), a 401, 403 or 407 (we may not ask), or a server that lost its cache: those
   * say nothing about the code system, and nor does a 5xx, or no response at all
   */
  private boolean isRefusal(Exception e) {
    if (TerminologyClientContext.isCacheGone(e)) {
      return false;
    }
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof TerminologyClientContext.ServerNotApprovedException) {
        return true;
      }
      if (t instanceof EFhirClientException && ((EFhirClientException) t).getCode() > 0) {
        int code = ((EFhirClientException) t).getCode();
        return code >= 400 && code < 500 && !Utilities.existsInList(code, 401, 403, 407, 408, 429);
      }
    }
    return false;
  }

  /**
   * A server supports a code system if any version it hosts has usable content.
   * Servers commonly host multiple versions of the same code system (e.g. ANZSCO
   * on the AU servers) - this used to require exactly one search match, which
   * wrongly disqualified any server holding more than one version.
   */
  private boolean anyUsableCodeSystem(Bundle bnd) {
    for (Bundle.BundleEntryComponent be : bnd.getEntry()) {
      if (be.hasResource() && be.getResource() instanceof CodeSystem) {
        CodeSystem cs = (CodeSystem) be.getResource();
        if (cs.getContent() == Enumerations.CodeSystemContentMode.COMPLETE || cs.getContent() == Enumerations.CodeSystemContentMode.FRAGMENT) {
          return true;
        }
      }
    }
    return false;
  }

  /** log an error, unless the same message has been logged already */
  private void logError(String msg, String ctxt, String request) {
    List<InternalLogEvent> log = internalLog;
    synchronized (log) {
      for (InternalLogEvent e : log) {
        if (msg.equals(e.message)) {
          return;
        }
      }
      log.add(new InternalLogEvent(msg, ctxt, request));
    }
  }

  public List<TerminologyClientContext> serverList() {
    return serverList;
  }

  /**
   * Release this manager's hold on every server context, e.g. on worker context
   * unload. A context shared with another manager (see copy()) keeps working for
   * that manager; a context nobody else holds releases its owned server cache
   * (best-effort). Idempotent, and it must be: releasing twice would make a shared
   * context think it had lost a holder it never had. Once this manager has shut
   * down, its contexts must not be used for further requests.
   */
  public void shutdown() {
    List<TerminologyClientContext> servers;
    synchronized (tableLock) {
      if (isShutdown) {
        return;
      }
      isShutdown = true;
      servers = new ArrayList<>(serverList);
    }
    for (TerminologyClientContext server : servers) {
      server.shutdown();
    }
  }
  
  public boolean hasClient() {
    return !serverList.isEmpty();
  }

  public void setUserAgent(String value) {
    if (hasClient()) {
      // what the tool is, and this library's version, as the factory makes them
      getMasterClient().setUserAgent(VersionUtil.toolingUserAgent(value));
    }
  }

  public void setLogger(ToolingClientLogger txLog) {
    if (hasClient()) {
      getMasterClient().setLogger(txLog);
    }
  }

  /**
   * @deprecated use {@link #setMasterClient(ITerminologyClient5, String)}: the ecosystem
   * registry is no longer located relative to the terminology server. true means the
   * default ecosystem if the server is the default one, and none otherwise
   * (FhirSettings.getDefaultTxEcosystemFor()); false means no ecosystem
   */
  @Deprecated
  public TerminologyClientContext setMasterClient(ITerminologyClient5 client, boolean useEcosystem) throws IOException {
    return setMasterClient(client, useEcosystem ? FhirSettings.getDefaultTxEcosystemFor(client.getAddress()) : null);
  }

  /**
   * Set the terminology server this manager talks to, and the ecosystem coordination
   * server (tx-reg) it consults for routing. The two are independent: the ecosystem
   * is typically https://ecosystem.hl7.org/tx-reg (FhirSettings.getTxEcosystem())
   * whichever terminology server is in use, and null means that no ecosystem is
   * consulted - all requests go to the master server. When an ecosystem is in use
   * with a server other than tx.fhir.org, that server stands in for tx.fhir.org in
   * the ecosystem's answers (see findServerForSystem)
   */
  public TerminologyClientContext setMasterClient(ITerminologyClient5 client, String ecosystemUrl) throws IOException {
    this.monitorServiceURL = ecosystemUrl;
    this.useEcosystem = ecosystemUrl != null;
    this.ecosystemfailCount = 0;
    failedLookups.clear();
    TerminologyClientContext terminologyClientContext = new TerminologyClientContext(client, cache, true, logger, useRecordedMetadata);
    // Note: the cleared contexts are deliberately NOT released here. Releasing one
    // that turned out to be the last holder would end its cache - and if it shared
    // this client, the context just constructed above has already adopted that very
    // cache-id from the client's header, so we would be closing the cache we are
    // about to use. Leaving the hold means an abandoned cache lives until the
    // server's idle timeout instead, which is the harmless direction to be wrong in.
    synchronized (tableLock) {
      serverList.clear();
      terminologyClientContext.getCoordinator().addListener(this);
      serverList.add(terminologyClientContext);
      serverMap.put(client.getAddress(), terminologyClientContext);
    }
    checkRegistryMatches();
    return terminologyClientContext;
  }
  
  public boolean isUseRecordedMetadata() {
    return useRecordedMetadata;
  }

  /**
   * Whether to start from what the terminology cache has recorded about a server (its CapabilityStatement and
   * TerminologyCapabilities), and not contact the server until something is needed that isn't in the cache. Off by
   * default. Set it before connecting to a server: it applies to the servers added after it is set.
   * <p>
   * With this on, connecting to a server that is recorded doesn't contact it. When a request has to be made, the server
   * is asked about itself first, as it otherwise is when connecting, so a server that can't be reached or isn't approved
   * for use is an error for the requests that need it, not an error at the start. A server that isn't recorded, or that
   * is recorded as one that isn't approved, is contacted when connecting, and then recorded: this needs a terminology
   * cache with a folder. The record is used whatever its age.
   * <p>
   * Until a server is contacted, the record decides what is sent to it. If the record says that a server supports a code
   * system, the first request for it goes there, even if the server no longer does. And if the server is down, requests
   * for the code system fail until it's back: with this off, another server that supports it would be used instead.
   * (As always, a request that has failed isn't made again until the failure is forgotten: see setFailureMemoryMs.)
   * <p>
   * This is about terminology servers: the ecosystem coordination server (tx-reg) is still asked about code systems
   * that system-map.json has no route for.
   */
  public void setUseRecordedMetadata(boolean useRecordedMetadata) {
    this.useRecordedMetadata = useRecordedMetadata;
  }

  public TerminologyClientContext getMaster() {
    return serverList.isEmpty() ? null : serverList.get(0);
  }

  public ITerminologyClient5 getMasterClient() {
    return serverList.isEmpty() ? null : serverList.get(0).getClient();
  }

  public Map<String, TerminologyClientContext> serverMap() {
    Map<String, TerminologyClientContext> map = new HashMap<>();
    for (TerminologyClientContext t : serverList) {
      map.put(t.getClient().getAddress(), t);
    }
    return map;
  }


  public void setFactory(ITerminologyClientFactory5 factory) {
    this.factory = factory;    
  }

  public void setCache(TerminologyCache cache) {
    this.cache = cache;
    this.cacheFile = null;

    if (cache != null && cache.getFolder() != null) {
      try {
        cacheFile = ManagedFileAccess.file(Utilities.path(cache.getFolder(), "system-map.json"));
        if (cacheFile.exists()) {
          JsonObject json = JsonParser.parseObject(cacheFile);
          cacheRegistryURL = json.asString("registry");
          for (JsonObject pair : json.getJsonObjects("systems")) {
            String url = pair.asString("url");
            // older versions saved a route against the code system as it was asked for, not the version that the
            // expansion parameters fixed for it: that route is wrong once the parameters change, so ask again
            if (url != null && routeKey(url, pair.asString("language")).equals(pair.asString("system"))) {
              if (pair.has("server")) {
                resMap.put(pair.asString("system"), new ServerOptionList(url, pair.asString("server")));
              } else {
                ServerOptionList sol = new ServerOptionList(url, pair.getStrings("authoritative"), pair.getStrings("candidates"));
                if (sol.authoritative.isEmpty() && sol.candidates.isEmpty()) {
                  continue; // don't reload a persisted empty resolution (written by older versions) - re-ask the registry
                }
                sol.language = pair.asString("language");
                resMap.put(pair.asString("system"), sol);
              }
            }
          }
        }
      } catch (Exception e) {
        e.printStackTrace();
      }
    }
    if (hasClient()) {
      checkRegistryMatches();
    }
  }

  /**
   * Resolutions are only meaningful for the registry that made them, so the
   * registry is recorded in system-map.json and the persisted resolutions are
   * discarded if this manager is talking to a different one (or none). setCache
   * and setMasterClient can happen in either order, so both call this.
   */
  private void checkRegistryMatches() {
    if (!Objects.equals(cacheRegistryURL, monitorServiceURL)) {
      resMap.clear();
      cacheRegistryURL = monitorServiceURL;
    }
  }

  private void save() {
    synchronized (saveLock) {
      saveInt();
    }
  }

  private void saveInt() {
    if (cacheFile != null && cache.getFolder() != null) {
      JsonObject json = new JsonObject();
      if (monitorServiceURL != null) {
        json.add("registry", monitorServiceURL);
      }
      for (String s : Utilities.sorted(resMap.keySet())) {
        ServerOptionList sol = resMap.get(s);
        if (sol.fallback || (sol.authoritative.isEmpty() && sol.candidates.isEmpty())) {
          continue; // a fallback or empty resolution isn't worth remembering across runs - it may have been transient (registry outage etc), so re-ask next time
        }
        JsonObject si = new JsonObject();
        json.forceArray("systems").add(si);
        si.add("system", s);
        si.add("url", sol.url);
        if (sol.language != null) {
          si.add("language", sol.language);
        }
        si.add("authoritative", sol.authoritative);
        si.add("candidates", sol.candidates);
      }
      try {
        JsonParser.compose(json, cacheFile, true);
      } catch (IOException e) {
      }
    }
  }

  public List<TerminologyClientContext> getServerList() {
    return serverList;
  }

  /**
   * The servers that have a context, by address: a copy, so it can be read while other threads add servers
   */
  public Map<String, TerminologyClientContext> getServerMap() {
    synchronized (serverMap) {
      return new HashMap<>(serverMap);
    }
  }

  /**
   * The ecosystem coordination server (tx-reg) in use, or null if there is none
   */
  public String getMonitorServiceURL() {
    return monitorServiceURL;
  }

  public Parameters getExpansionParameters() {
    return expParameters;
  }

  public void setExpansionParameters(Parameters expParameters) {
    this.expParameters = expParameters;
    implicitValueSets = new ImplicitValueSets(expParameters);
  }

  public String getUsage() {
    return usage;
  }

  public void setUsage(String usage) {
    this.usage = usage;
  }

  public SourcedValueSet findValueSetOnServer(String canonical) {
    if (IGNORE_TX_REGISTRY || getMasterClient() == null) {
      return null;
    }
    String request = null;
    boolean isImplicit = false;
    String iVersion = null;
    if (implicitValueSets.isImplicitSCTValueSet(canonical)) {
      isImplicit = true;
      iVersion = canonical.substring(0, canonical.indexOf("?fhir_vs"));
      if ("http://snomed.info/sct".equals(iVersion) && canonical.contains("|")) {
        iVersion = canonical.substring(canonical.indexOf("|")+1);
      } 
      iVersion = ValueSetUtilities.versionFromExpansionParams(expParameters, "http://snomed.info/sct", iVersion); 
      request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&url="+Utilities.URLEncode("http://snomed.info/sct"+(iVersion == null ? "": "|"+iVersion)));
    } else if (implicitValueSets.isImplicitLoincValueSet(canonical)) {
      isImplicit = true;
      iVersion = null;
      if (canonical.contains("|")) {
        iVersion = canonical.substring(canonical.indexOf("|")+1);
      } 
      iVersion = ValueSetUtilities.versionFromExpansionParams(expParameters, "http://loinc.org", iVersion); 
      request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&url="+Utilities.URLEncode("http://loinc.org"+(iVersion == null ? "": "|"+iVersion)));
    } else {
      request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&valueSet="+Utilities.URLEncode(canonical));
    }
    String server = null;
    try {
      if (!usesEcosystem()) {
        server = getMasterClient().getAddress();
        if (monitorServiceURL != null) { // there is a registry, but it's switched off, because it stopped responding
          failedLookups.add(canonical);
        }
      } else {
        try {
          if (usage != null) {
            request = request + "&usage="+usage;
          }
          JsonObject json = fetchRegistryJson(request);
          // the count is of consecutive failures: a response from the ecosystem server resets it
          synchronized (tableLock) {
            ecosystemfailCount = 0;
          }
          for (JsonObject item : json.getJsonObjects("authoritative")) {
            if (server == null) {
              server = item.asString("url");
            }
          }
          for (JsonObject item : json.getJsonObjects("candidates")) {
            if (server == null) {
              server = item.asString("url");
            }
          }
          if (server == null) {
            server = getMasterClient().getAddress();
          }
          if (server.contains("://tx.fhir.org")) {
            try {
              server = server.replace("tx.fhir.org", host());
            } catch (MalformedURLException e) {
            }
          }
        } catch (Exception e) {
          // the ecosystem cal failed, so we're just going to fall back to 
          String msg = "Error resolving valueSet "+canonical+": "+e.getMessage();
          logError(msg, canonical, request);
          logger.logDebugMessage(ILoggingService.LogCategory.TX, ExceptionUtils.getStackTrace(e));
          boolean switchOff = false;
          synchronized (tableLock) {
            ecosystemfailCount++;
            if (ecosystemfailCount > MAX_SERVER_FAILURES && useEcosystem) {
              // the ecosystem server is independent of the terminology server, so it can be
              // down (or blocked) while the terminology server is fine: stop asking, and send
              // everything to the master server until it is time to ask it again (see usesEcosystem)
              useEcosystem = false;
              ecosystemOffSince = System.nanoTime();
              switchOff = true;
            }
          }
          if (switchOff) {
            logger.logMessage("The terminology ecosystem server at "+monitorServiceURL+" is not responding; all terminology requests will go to "+getMasterClient().getAddress()+" for the next "+TimeUnit.MILLISECONDS.toMinutes(failureMemoryMs)+" minutes");
          }
          // whatever the master server says, the registry wasn't asked, so don't let it be persisted
          failedLookups.add(canonical);
          server = getMasterClient().getAddress();
        }
      }
      TerminologyClientContext client = contextFor(server, null);
      client.seeUse(canonical, TerminologyClientContextUseType.readVS);
      final TerminologyClientContext tcc = client;
      String criteria = searchCriteria(canonical);
      request = Utilities.pathURL(client.getAddress(), "ValueSet"+ criteria);
      Bundle bnd = tcc.send(again -> tcc.getClient().search("ValueSet", criteria));
      // only a value set with the url asked for is an answer: a server may return others too
      // (one that left matches the url found ...1267.39 for ...1267.3), and the url decides the
      // order they are sorted in below, so the wrong one can win
      String vsUrl = CanonicalPair.of(canonical).getUrl();
      List<ValueSet> vslist = new ArrayList<>();
      for (BundleEntryComponent be : bnd.getEntry()) {
        if (be.hasResource() && be.getResource() instanceof ValueSet && vsUrl.equals(((ValueSet) be.getResource()).getUrl())) {
          vslist.add((ValueSet) be.getResource());
        }
      }
      String rid = null;
      if (vslist.isEmpty()) {
        if (isImplicit) {
          // couldn't find it, but can we expand on it? 
          Parameters p= new Parameters();
          p.addParameter("url", new UriType(canonical));
          p.addParameter("count", 0);
          p.addParameters(expParameters);
          try {
            ValueSet vs = tcc.send(again -> tcc.getClient().expandValueset(null, p));
            if (vs != null) {
              // for SNOMED CT, the value set gets the version that its url or force-system-version fixes, and not the
              // default that iVersion has for choosing the server
              boolean sct = implicitValueSets.isImplicitSCTValueSet(canonical);
              ValueSet ivs = sct ? implicitValueSets.generateImplicitValueSet(canonical) : implicitValueSets.generateImplicitValueSet(canonical, iVersion);
              // the server can expand it, but it's a form that isn't known here: there's no value set to return
              return ivs == null ? null : new SourcedValueSet(server, ivs);
            }
          } catch (Exception e) {
            failedLookups.add(canonical);
            return null;
          }
        } else {
          return null;
        }
      } else {
        Collections.sort(vslist, new ValueSetUtilities.ValueSetSorter());
        rid = vslist.get(vslist.size()-1).getIdBase();
      }
      if (rid == null) {
        return null;
      }
      final String vsid = rid;
      ValueSet vs = (ValueSet) tcc.send(again -> tcc.getClient().read("ValueSet", vsid));
      return new SourcedValueSet(server, vs);
    } catch (Exception e) {
      String msg = "Error resolving valueSet "+canonical+": "+e.getMessage();
      logError(msg, canonical, request);
      logger.logDebugMessage(ILoggingService.LogCategory.TX, ExceptionUtils.getStackTrace(e));
      failedLookups.add(canonical);
      return null;
    }
  }
  public SourcedCodeSystem findCodeSystemOnServer(String canonical) {
    if (IGNORE_TX_REGISTRY || getMasterClient() == null || !usesEcosystem()) {
      if (monitorServiceURL != null) { // there is a registry, but it's switched off, because it stopped responding
        failedLookups.add(canonical);
      }
      return null;
    }
    if (isUnknownHost(canonical)) {
      return null; // the registry has said it knows of no code system on this host
    }
    String request = Utilities.pathURL(monitorServiceURL, "resolve?fhirVersion="+factory.getVersion()+"&url="+Utilities.URLEncode(canonical));
    if (usage != null) {
      request = request + "&usage="+usage;
    }
    String server = null;
    try {
      JsonObject json = fetchRegistryJson(request);
      for (JsonObject item : json.getJsonObjects("authoritative")) {
        if (server == null) {
          server = item.asString("url");
        }
      }
      for (JsonObject item : json.getJsonObjects("candidates")) {
        if (server == null) {
          server = item.asString("url");
        }
      }
      if (server == null) {
        seeUnknownHost(canonical, json);
        return null;
      }
      if (server.contains("://tx.fhir.org")) {
        try {
          server = server.replace("tx.fhir.org", host());
        } catch (MalformedURLException e) {
        }
      }
      final String forCanonical = canonical;
      TerminologyClientContext client = contextFor(server, () -> forCanonical);
      client.seeUse(canonical, TerminologyClientContextUseType.readCS);
      final TerminologyClientContext tcc = client;
      String criteria = searchCriteria(canonical);
      request = Utilities.pathURL(client.getAddress(), "CodeSystem"+ criteria);
      Bundle bnd = tcc.send(again -> tcc.getClient().search("CodeSystem", criteria));
      String rid = null;
      if (bnd.getEntry().size() == 0) {
        return null;
      } else if (bnd.getEntry().size() > 1) {
        List<CodeSystem> cslist = new ArrayList<>();
        for (BundleEntryComponent be : bnd.getEntry()) {
          if (be.hasResource() && be.getResource() instanceof CodeSystem) {
            CodeSystem cs = (CodeSystem) be.getResource();
            if (canonical.equals(cs.getUrl())) {
              cslist.add(cs);
            }
          }
        }
        if (cslist.isEmpty()) {
          return null;
        }
        Collections.sort(cslist, new CodeSystemUtilities.CodeSystemSorter());
        rid = cslist.get(cslist.size()-1).getIdBase();
      } else {
        if (bnd.getEntryFirstRep().hasResource() && bnd.getEntryFirstRep().getResource() instanceof CodeSystem) {
          rid = bnd.getEntryFirstRep().getResource().getIdBase();
        }
      }
      if (rid == null) {
        return null;
      }
      final String csid = rid;
      CodeSystem vs = (CodeSystem) tcc.send(again -> tcc.getClient().read("CodeSystem", csid));
      return new SourcedCodeSystem(server, vs);
    } catch (Exception e) {
      String msg = "Error resolving CodeSystem "+canonical+": "+e.getMessage();
      logError(msg, canonical, request);
      logger.logDebugMessage(ILoggingService.LogCategory.TX, ExceptionUtils.getStackTrace(e));
      failedLookups.add(canonical);
      return null;
    }
  }

  /**
   * Whether the ecosystem registry knows of a server for this canonical (a code system or a supplement,
   * with or without a version). false if the ecosystem isn't in use, or the registry couldn't be asked
   * (then nothing is known about it)
   */
  public boolean isKnownToEcosystem(String url) {
    if (serverList.isEmpty() || !usesEcosystem() || IGNORE_TX_REGISTRY || Utilities.noString(url)) {
      return false;
    }
    try {
      ServerOptionList ol = findServerForSystem(url, null);
      return !ol.fallback && !isUnresolved(ol);
    } catch (TerminologyServiceException e) {
      return false;
    }
  }

  public boolean supportsSystem(String system) throws IOException {
    for (TerminologyClientContext client : serverList) {
      if (client.supportsSystem(system)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The internal log: a copy, so it can be read while other threads add to it. To empty it, use clearInternalLog()
   */
  public List<InternalLogEvent> getInternalLog() {
    List<InternalLogEvent> log = internalLog;
    synchronized (log) {
      return new ArrayList<>(log);
    }
  }

  /** empty the internal log (it is shared with the managers this one was copied to, or from) */
  public void clearInternalLog() {
    internalLog.clear();
  }

  public ILoggingService getLogger() {
    return logger;
  }

  public void setLogger(ILoggingService logger) {
    this.logger = logger;
  }

  
}
