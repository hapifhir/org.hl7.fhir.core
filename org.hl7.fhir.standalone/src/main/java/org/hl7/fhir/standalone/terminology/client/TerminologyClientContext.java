package org.hl7.fhir.standalone.terminology.client;

import lombok.Getter;
import lombok.Setter;
import org.hl7.fhir.exceptions.TerminologyServiceException;
import org.hl7.fhir.model.core.TerminologyCapabilities.TerminologyCapabilitiesCodeSystemComponent;
import org.hl7.fhir.model.core.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyCache;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.http.HTTPHeader;
import org.hl7.fhir.utilities.logging.ILoggingService;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;


/**
 * One terminology server, as a TerminologyClientManager uses it: the client that talks to it, what is known about
 * the server (its capabilities, what it has cached), and the server side cache.
 * <p>
 * <b>The client is frozen.</b> Creating a context freezes its client (ITerminologyClientN.freeze()): the client is shared
 * by every thread that uses the manager, so from then on changing its headers, format, languages or request id
 * provider throws an IllegalStateException. Configure a client before it is given to a manager. The context itself
 * changes one thing on the client while it is in use: the cache id, when the server issues one or loses it.
 * <p>
 * <b>The server is normally asked about itself when the context is created</b>, and one that can't be reached or isn't
 * approved is an error then. If the manager uses recorded metadata (see TerminologyClientManager.setUseRecordedMetadata)
 * and there is some, the context starts from that, and the server isn't contacted until the first request is made:
 * then it is connected to in the same way, before the request is built, and the client is frozen.
 * <p>
 * <b>The server's cache belongs to the client, not the context.</b> The cache id, the record of what the server holds,
 * and the rules every request follows so that the two stay true while threads share the client, are kept by the
 * client's {@link ServerCacheCoordinator}, shared by every context on the same client. A request goes to the server
 * through {@link #send(CachedRequest)} (one that refers to nothing the server might hold) or
 * {@link #send(ServerCacheCoordinator.Request)} (one that does).
 */
public class TerminologyClientContext {
  public static final String MIN_TEST_VERSION = "1.6.0";
  public static final String TX_BATCH_VERSION = "1.7.8"; // actually, it's 17.7., but there was an error in the tx.fhir.org code around this
  public static final String LATEST_VERSION = "1.9.0";

  public enum TerminologyClientContextUseType {
    expand, validate, readVS, readCS
  }
  /** how often a context was used for something. Counted under the object's own lock (see seeUse) */
  public class TerminologyClientContextUseCount {
    private volatile int expands;
    private volatile int validates;
    private volatile int readVS;
    private volatile int readCS;

    public int getReadVS() {
      return readVS;
    }
    public void setReadVS(int readVS) {
      this.readVS = readVS;
    }
    public int getReadCS() {
      return readCS;
    }
    public void setReadCS(int readCS) {
      this.readCS = readCS;
    }
    public int getExpands() {
      return expands;
    }
    public void setExpands(int expands) {
      this.expands = expands;
    }
    public int getValidates() {
      return validates;
    }
    public void setValidates(int validates) {
      this.validates = validates;
    }
  }

  @Getter
  private static boolean allowNonConformantServers = false;
  @Getter
  @Setter
  private static boolean canAllowNonConformantServers = false;

  @Getter
  private static boolean canUseCacheId;

  private ITerminologyClientN client;

  private volatile CapabilityStatement capabilitiesStatement;
  private volatile TerminologyCapabilities txcaps; // replaced when the server is connected to, if it was recorded
  @Getter
  private final TerminologyCache txCache;
  private volatile String testVersion;
  
  // The HTTP header that carries the server-issued cache-id on subsequent requests.
  public static final String CACHE_ID_HEADER = "X-Cache-Id";
  // The HTTP header in which the server says whether a request added the resources it sent to the cache (true or
  // false): see ServerCacheCoordinator
  public static final String CACHE_ADDED_HEADER = "X-Cache-Added";

  // what this context was used for, by code system or canonical. Every thread routed here counts, so it's concurrent
  private final Map<String, TerminologyClientContextUseCount> useCounts = new ConcurrentHashMap<>();
  private volatile boolean isTxCaching;
  private boolean master;
  // The server's cache - its id, what it holds, and the rules for using it - is the client's: kept by the client's
  // coordinator, shared with every other context on the same client (see ServerCacheCoordinator)
  private final ServerCacheCoordinator coordinator;
  // Whether this context started the cache, or tried to (and so ends it when its last holder releases it), as opposed to using one another context on
  // the client started, or one the client was given. Guarded by this object's lock
  private boolean startedCache;
  private final boolean useRecordedMetadata;
  // Whether the server has been asked about itself, and the client is ready for use. Only false after the context is
  // created if it started from recorded metadata (see connect())
  private volatile boolean connected;
  private final Object connectLock = new Object(); // held while connecting; the other requests wait
  // Lifecycle: set once, when the last holder calls release(), and never cleared. After that the context
  // must not be used for further requests (see release()).
  private volatile boolean isShutdown; // written under this object's lock; read by usingCache() and getCacheId() without it
  // How many TerminologyClientManagers currently hold this context. One context
  // object can be in several managers at once, because TerminologyClientManager.copy
  // shares the server list by reference rather than rebuilding it - so a worker
  // context built by copying another shares its servers, and its caches, with the
  // original. The server-side cache belongs to all of them jointly, so it is only
  // released when the LAST holder lets go (see release()); whichever manager is
  // torn down first must not pull the cache out from under the others.
  private int holders = 1;
  private final ILoggingService logger;

  public TerminologyClientContext(ITerminologyClientN client, TerminologyCache txCache, boolean master, ILoggingService logger) throws IOException {
    this(client, txCache, master, logger, false);
  }

  /**
   * @param useRecordedMetadata start from what the terminology cache has recorded about the server, if it has, and don't
   *   contact the server until a request is made. See TerminologyClientManager.setUseRecordedMetadata
   */
  public TerminologyClientContext(ITerminologyClientN client, TerminologyCache txCache, boolean master, ILoggingService logger, boolean useRecordedMetadata) throws IOException {
    super();
    this.client = client;
    this.txCache = txCache;
    this.master = master;
    this.logger = logger;
    this.useRecordedMetadata = useRecordedMetadata;
    this.coordinator = ServerCacheCoordinator.forClient(client);
    if (!useRecordedMetadata || !loadRecordedMetadata()) {
      connect();
    }
  }

  /**
   * Ask the server about itself, check that it can be used, and start a cache on it, if that hasn't been done. When the
   * context is created, unless it started from recorded metadata; then, before the first request is built, since what
   * goes in a request depends on it. If it fails, the request does, and the next request tries again.
   * <p>
   * Two things to know about connecting when the first request is made, rather than when the context is created:
   * <ul>
   *   <li>Requests that are waiting for the connection when it fails each try again, one after the other. If the server
   *   doesn't answer at all, the last of them waits for the timeout as many times as there are requests waiting</li>
   *   <li>If several contexts share a client, the cache on the server belongs to the one that connects first. When that
   *   is shut down the cache is ended, and the others have none from then on: what they send is sent in full</li>
   * </ul>
   */
  private void connect() throws IOException {
    synchronized (connectLock) {
      if (connected) {
        return;
      }
      // A context is how a TerminologyClientManager owns a client, and the client is shared by every thread
      // that uses the manager from here on: its configuration (headers, format, languages) can't change any
      // more. Anything that tries gets an IllegalStateException. The cache-id can change (see ServerCacheCoordinator),
      // and so can what the manager passes on: user agent, logger, timeout factor.
      // The server's metadata is fetched first, while no request has been made with the client: if the server only
      // answers in another format, the client switches to it now, rather than failing once it's frozen
      initialize();
      client.freeze();

      // Engage server-side caching, through the client's coordinator. If another context on this client instance has
      // started a cache (the IG publisher's version comparators wrap the master client in their own per-version
      // contexts), this one uses it, and shares the coordinator's record of what it holds. If the client was given a
      // cache id by whoever made it, that cache is used. Otherwise one is started, if the server supports
      // $cache-control and caching is on
      boolean useCache = TerminologyClientContext.canUseCacheId && serverSupportsCacheControl();
      boolean started = coordinator.attach(client, useCache, useCache ? givenCacheIdHeader() : null, logger);
      boolean late;
      synchronized (this) {
        late = isShutdown;
        if (!late) {
          startedCache = started;
          // whether or not there is a cache now: another context on the client can start one later, and then what this
          // one sends has to be recorded too. With no cache, everything is sent in full
          setTxCaching(useCache);
        }
      }
      if (late && started) {
        // the context was shut down while it was connecting, so release() didn't end this cache
        coordinator.end(client);
      }
      connected = true;
    }
  }

  /** Connect before a request is made, if the context started from recorded metadata and this is the first */
  private void ensureConnected() {
    if (!connected) {
      try {
        connect();
      } catch (ServerNotApprovedException e) {
        throw e;
      } catch (IOException | RuntimeException e) {
        throw new ServerNotConnectedException(e.getMessage() == null ? e.getClass().getName() : e.getMessage(), e);
      }
    }
  }

  /**
   * Whether the server has been contacted: false only if this context started from recorded metadata, and no request has
   * been made since
   */
  public boolean isConnected() {
    return connected;
  }

  /**
   * Start from what the terminology cache has recorded about the server, however old it is. It's replaced by what the
   * server says before anything is asked of the server (see connect()). Until then it's what decides which code systems
   * the server supports, and so what is sent to it
   *
   * @return false if there isn't a complete record, or the server it describes isn't approved for use (it might be by
   *   now), so the server has to be asked
   */
  private boolean loadRecordedMetadata() throws IOException {
    if (txCache == null) {
      return false;
    }
    CapabilityStatement recordedStatement = txCache.getRecordedCapabilityStatement(getAddress());
    TerminologyCapabilities recordedCapabilities = recordedStatement == null ? null : txCache.getRecordedTerminologyCapabilities(getAddress());
    if (recordedCapabilities == null) {
      return false;
    }
    String version;
    try {
      version = checkFeature(recordedStatement);
    } catch (ServerNotApprovedException e) {
      return false;
    }
    capabilitiesStatement = recordedStatement;
    testVersion = version;
    txcaps = recordedCapabilities;
    return true;
  }

  public Map<String, TerminologyClientContextUseCount> getUseCounts() {
    return useCounts;
  }

  public boolean isMaster() {
    return master;
  }

  public ITerminologyClientN getClient() {
    return client;
  }

  public void seeUse(Set<String> systems, TerminologyClientContextUseType useType) {
    if (systems != null) {
      for (String s : systems) {
        seeUse(s, useType);
      }
    }
  }
  
  public void seeUse(String s, TerminologyClientContextUseType useType) {
    if (s == null) {
      return;
    }
    TerminologyClientContextUseCount uc = useCounts.computeIfAbsent(s, k -> new TerminologyClientContextUseCount());
    synchronized (uc) {
      switch (useType) {
      case expand:
        uc.expands++;
        break;
      case readVS:
        uc.readVS++;
        break;
      case readCS:
        uc.readCS++;
        break;
      case validate:
        uc.validates++;
        break;
      default:
        break;
      }
    }
  }

  public TerminologyCapabilities getTxCapabilities() {
    return txcaps;
  }

  public void setTxCapabilities(TerminologyCapabilities txcaps) {
    this.txcaps = txcaps;
  }

  /**
   * The key a resource is known by in the record of what the server holds (see ServerCacheCoordinator): its
   * type, and its versioned url (url|version, or just the url when it has no version), since the server keeps a value
   * set and a code system with the same url apart. Only for a resource that has a url. The same whichever way it was
   * sent - as a tx-resource, or as an operation's value set - since the server keeps both
   */
  public static String cacheKey(CanonicalResource cr) {
    return cacheKey(cr.fhirType(), cr.getVUrl());
  }

  static String cacheKey(String type, String versionedUrl) {
    return type + " " + versionedUrl;
  }

  /**
   * Whether the server's cache holds this resource now (sent in an answered request, as a tx-resource or as an
   * operation's value set: the server keeps both). A snapshot, for reporting and tests: whether a request sends a
   * resource or refers to it is decided by the coordinator when the request is made, not on this
   */
  public boolean isHeld(CanonicalResource cr) {
    return usingCache() && cr != null && cr.getUrl() != null && coordinator.isHeld(cacheKey(cr));
  }

  /** see isHeld */
  public boolean isValueSetCached(ValueSet vs) {
    return isHeld(vs);
  }

  /** the coordinator for this context's client, which this context's requests go through */
  public ServerCacheCoordinator getCoordinator() {
    return coordinator;
  }

  public String getAddress() {
    return client.getAddress();
  }

  public int getUseCount() {
    return getClient().getUseCount();
  }

  public boolean isTxCaching() {
    return isTxCaching;
  }
  
  public void setTxCaching(boolean isTxCaching) {
    this.isTxCaching = isTxCaching;
  }

  /**
   * Whether this context uses the server's cache at all: it hasn't been shut down, and caching is on for it. Requests
   * mark the resources the server might hold whenever this is true - even while a cache is being started, when
   * {@link #usingCache()} is false - and the coordinator decides at admission (see ServerCacheCoordinator)
   */
  public boolean mayUseCache() {
    return !isShutdown && isTxCaching;
  }

  /**
   * Whether this context's requests use the server's cache now: this context hasn't been shut down, caching is on for
   * it, and the client has a cache now (a restart that failed leaves it without one). A snapshot: for decisions about
   * what to send, see {@link #mayUseCache()}
   */
  public boolean usingCache() {
    return !isShutdown && isTxCaching && coordinator.isActive();
  }

  public String getCacheId() {
    // after shutdown the cache no longer exists (or is no longer ours to use),
    // so don't report it
    return isShutdown ? null : coordinator.getCacheId();
  }

  /**
   * Ask the server about itself. Nothing this context knows is changed until it has all been fetched and checked: if it
   * started from recorded metadata, other threads are using that, and go on using it if this fails
   */
  private void initialize() throws IOException {

      // always from the server, even if there's one recorded - we want to know that the server is with us.
      CapabilityStatement statement = client.getCapabilitiesStatement();
      String version = checkFeature(statement);
      // one get, not has then get: the entry can expire in between
      TerminologyCapabilities capabilities = txCache == null ? null : txCache.getTerminologyCapabilities(getAddress());
      if (capabilities != null) {
        if (capabilities.getSoftware().hasVersion() && !capabilities.getSoftware().getVersion().equals(statement.getSoftware().getVersion())) {
          capabilities = null;
        }
      }
      if (capabilities == null) {
        capabilities = client.getTerminologyCapabilities();

        // we don't use these, and they pollute the cache
        if (capabilities != null) {
          capabilities.setDate(null);
          capabilities.setVersion(null);
          capabilities.setImplementation(null);
        }

        if (txCache != null) {
          try {
            txCache.cacheTerminologyCapabilities(getAddress(), capabilities);
          } catch (IOException e) {
            e.printStackTrace();
          }
        }
      }
      if (capabilities != null && !capabilities.isFrozen()) {
        capabilities.freeze(); // every thread reads it (the cache, if there is one, has done this)
      }
      if (useRecordedMetadata && txCache != null && statement != null) {
        if (statement.hasDate()) {
          statement.setDate(null); // not used, and it's different every time, so it would pollute the cache
        }
        txCache.cacheCapabilityStatement(getAddress(), statement); // for the next run to start from
      }
      capabilitiesStatement = statement;
      testVersion = version;
      txcaps = capabilities;
  }

  /**
   * Take an additional hold on this context, because another manager is about to
   * start using it (see TerminologyClientManager.copy). Balanced by one release().
   *
   * Called by TerminologyClientManager only; a caller that retains without ever
   * releasing simply leaves the cache to the server's idle timeout, which is
   * the safe direction to fail in.
   */
  synchronized public void retain() {
    if (isShutdown) {
      return; // already released - there is nothing left to hold
    }
    holders++;
  }

  /** whether this context has been shut down by its last holder */
  boolean isShutdown() {
    return isShutdown;
  }

  /**
   * Release one hold on this context. The last holder ends the server-side cache;
   * earlier ones just let go.
   *
   * The distinction matters because TerminologyClientManager.copy shares context
   * objects by reference: a worker context created by copying another has the same
   * TerminologyClientContext in its manager, and unloading either worker context
   * calls through to here. Ending the cache on the first call would release a cache
   * the surviving worker context is still sending the cache-id for, and every
   * subsequent request would be rejected as referencing an unknown cache - an error
   * that reads like an expiry but isn't one.
   *
   * When this IS the last holder: if this context started the cache, it is released
   * via $cache-control?mode=end (best-effort: failures are ignored, the server times
   * caches out anyway), and the other contexts on the client go on without a cache; a cache
   * another context started, or the client was given, is left alone (see ServerCacheCoordinator.end).
   *
   * Idempotent once fully shut down, because this is reached from best-effort
   * teardown paths (e.g. BaseWorkerContext.unload()) that must be safe to run more
   * than once - though each MANAGER must call it exactly once, or the count is wrong;
   * TerminologyClientManager.shutdown() guards that. After the final release the
   * context must not be used for further requests.
   */
  public void release() {
    synchronized (this) {
      if (isShutdown) {
        return;
      }
      if (holders > 0) {
        holders--;
      }
      if (holders > 0) {
        // Somebody else is still working with this server. Not ours to close.
        return;
      }
      isShutdown = true;
      setTxCaching(false);
      if (!startedCache) {
        return;
      }
    }
    // the coordinator ends it (and takes the id off the client), so the other contexts on the client go on without it.
    // Not under this object's lock: ending waits for the requests in flight, and asks the server
    coordinator.end(client);
  }

  /**
   * @return how many managers currently hold this context (test/diagnostic use).
   */
  public synchronized int getHolderCount() {
    return holders;
  }

  /**
   * @return the cache-id that this context's client was given as a client header by whoever made it, or null. (One set
   * with setCacheId is found by the coordinator, under its lock: another context may be ending that cache now)
   */
  private String givenCacheIdHeader() {
    if (client.getClientHeaders() == null) {
      return null;
    }
    for (HTTPHeader h : client.getClientHeaders()) {
      if (CACHE_ID_HEADER.equalsIgnoreCase(h.getName())) {
        return h.getValue();
      }
    }
    return null;
  }

  /**
   * @return true if the server's CapabilityStatement advertises the system-level
   * $cache-control operation.
   */
  private boolean serverSupportsCacheControl() {
    if (capabilitiesStatement == null) {
      return false;
    }
    for (CapabilityStatement.CapabilityStatementRestComponent rest : capabilitiesStatement.getRestList()) {
      for (CapabilityStatement.CapabilityStatementRestResourceOperationComponent op : rest.getOperationList()) {
        if ("cache-control".equals(op.getName())) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * A request wasn't made, because the server couldn't be connected to first (see connect()). Whatever the cause says -
   * it may have a response status, from asking for the server's metadata - it's not an answer to the request
   */
  public static class ServerNotConnectedException extends TerminologyServiceException {
    private static final long serialVersionUID = 1L;

    public ServerNotConnectedException(String message, Throwable cause) {
      super(message, cause);
    }
  }

  /** The server answered, but it isn't one this software may use: it doesn't pass the tests, or not a late enough version of them */
  public static class ServerNotApprovedException extends TerminologyServiceException {
    private static final long serialVersionUID = 1L;

    public ServerNotApprovedException(String message) {
      super(message);
    }
  }

  /**
   * Check that the server a CapabilityStatement describes is approved for use
   *
   * @return the version of the tests it says it passes, or null if that isn't checked (non-conformant servers are allowed)
   */
  private String checkFeature(CapabilityStatement statement) {
    String version = null;
    if (!allowNonConformantServers && statement != null) {
      boolean csParams = false;

      for (Extension t : statement.getExtension()) {
        if (ExtensionDefinitions.EXT_FEATURE.equals(t.getUrl())) {
          String defn = t.getExtensionString("definition");
          if (ExtensionDefinitions.FEATURE_TX_TEST_VERSION.equals(defn)) {
            version = t.getExtensionString("value");
          } else if (ExtensionDefinitions.FEATURE_TX_CS_PARAMS.equals(defn)) {
            csParams = "true".equals(t.getExtensionString("value"));
          } 
        }
      }

      if (version == null) {
        if (canAllowNonConformantServers) {
          throw new ServerNotApprovedException("The terminology server "+client.getAddress()+" is not approved for use with this software (it does not pass the required tests).\r\nIf you wish to use this server, add the parameter -authorise-non-conformant-tx-servers to the command line parameters");
        } else {
          throw new ServerNotApprovedException("The terminology server "+client.getAddress()+" is not approved for use with this software (it does not pass the required tests)");
        }
      } else if (!VersionUtilities.isThisOrLater(MIN_TEST_VERSION, version, VersionUtilities.VersionPrecision.MINOR)) {
        if (canAllowNonConformantServers) {
          throw new ServerNotApprovedException("The terminology server "+client.getAddress()+" is not approved for use with this software as it is too old (test version = "+version+").\r\nIf you wish to use this server, add the parameter -authorise-non-conformant-tx-servers to the command line parameters");
        } else {
          throw new ServerNotApprovedException("The terminology server "+client.getAddress()+" is not approved for use with this software as it is too old (test version = "+version+")");
        }
      } else if (!csParams) {
        if (canAllowNonConformantServers) {
          throw new ServerNotApprovedException("The terminology server "+client.getAddress()+" is not approved for use as it does not accept code systems in the tx-resource parameter.\r\nIf you wish to use this server, add the parameter -authorise-non-conformant-tx-servers to the command line parameters");
        } else {
          throw new ServerNotApprovedException("The terminology server "+client.getAddress()+" is not approved for use as it does not accept code systems in the tx-resource parameter");
        }
      } else {
        // all good
      }
    }
    return version;
  }

  /**
   * @deprecated use supportsSystem: this no longer looks at TerminologyCapabilities.codeSystem.content
   */
  @Deprecated
  public boolean listsWithContent(String canonical) throws IOException {
    return supportsSystem(canonical);
  }

  /**
   * true if the server's TerminologyCapabilities lists the code system (and version, if system has
   * one: system may be a canonical with a |version; for SNOMED CT, an edition matches the versions
   * of it). In the tx ecosystem, listing a code system (version) there says the server supports it -
   * it can $validate-code against it - whatever TerminologyCapabilities.codeSystem.content says:
   * servers list stubs for code systems they hold in their own tables (e.g. SNOMED CT, with
   * content = not-present), and don't list code systems they can't validate against (Dec 2026,
   * agreed with Ontoserver). So the content isn't looked at here
   */
  public boolean supportsSystem(String system) throws IOException {
    return findSystemDeclaration(system) != null;
  }

  public org.hl7.fhir.model.core.TerminologyCapabilities.TerminologyCapabilitiesCodeSystemComponent findSystemDeclaration(String system) throws IOException {
    for (TerminologyCapabilitiesCodeSystemComponent tccs : txcaps.getCodeSystemList()) {
      if (system.equals(tccs.getUri())) {
        return tccs;
      }
      if (system.startsWith(tccs.getUri()+"|")) {
        String version = system.substring(tccs.getUri().length()+1);
        if (tccs.hasVersion()) {
          for (org.hl7.fhir.model.core.TerminologyCapabilities.TerminologyCapabilitiesCodeSystemVersionComponent v : tccs.getVersionList()) {
            if (version.equals(v.getValue())) {
              return tccs;
            }
          }
          if (system.startsWith("http://snomed.info/sct")) { // edition matching logic
            for (org.hl7.fhir.model.core.TerminologyCapabilities.TerminologyCapabilitiesCodeSystemVersionComponent v : tccs.getVersionList()) {
              if (v.hasValue() && v.getValue().startsWith(version)) {
                return tccs;
              }
            }
          }
        }
      }
    }
    return null;
  }

  public String getTxTestVersion() {
    try {
      return testVersion;
    } catch (Exception e) {
      // debug?
      return null;
    }
  }

  @Override
  public String toString() {
    return client.getAddress();
  }

  public static void setCanUseCacheId(boolean canUseCacheId) {
    TerminologyClientContext.canUseCacheId = canUseCacheId;
  }

  public String getHost() {
    try {
      URL uri = URI.create(getAddress()).toURL();
      return uri.getHost();
    } catch (MalformedURLException e) {
      return getAddress();
    }
  }

  public static void setAllowNonConformantServers(boolean allowNonConformantServers) {
    TerminologyClientContext.allowNonConformantServers = allowNonConformantServers;
  }


  // ---- when the server no longer has the cache ----

  private static final String TX_ISSUE_TYPE = "http://hl7.org/fhir/tools/CodeSystem/tx-issue-type";
  /** the message id of the error for a resource sent again that the server refuses to take again */
  private static final String RESEND_REFUSED = "CACHE_RESOURCE_RESENT";
  private static final String CACHE_TOO_BIG = "CACHE_ID_DISCARDED_TOO_BIG";


  /**
   * A request that refers to nothing the server might hold (a search, a read, $lookup, $subsumes, an expansion of a
   * value set the server has by url): see send(CachedRequest).
   */
  public interface CachedRequest<T> {
    /**
     * Send the request.
     *
     * @param again true when it is made again, because the server lost its cache, or another thread found it lost
     *              while this request was being made (see ServerCacheCoordinator, rule 3)
     */
    T run(boolean again);
  }

  /**
   * Send a request that refers to nothing the server might hold. It still goes through the client's coordinator: it
   * waits while a cache is being started, and if the server says it doesn't have the cache (tx-issue-type
   * cache-id-unknown: it restarted, the cache expired or was dropped, or the request reached a different instance),
   * the operation hasn't been performed, a new cache is started and the request is made again. So is a request that
   * was in flight when another thread found the cache gone. At most ServerCacheCoordinator.MAX_SESSION_RETRIES more
   * times: then the error goes to the caller.
   */
  public <T> T send(CachedRequest<T> request) {
    ensureConnected();
    return coordinator.execute(client, new ServerCacheCoordinator.Request<T>() {
      private boolean again;

      @Override
      public Collection<String> prepare(int attempt) {
        again = attempt > 0;
        return Collections.emptySet();
      }

      @Override
      public T send(Set<String> byReference) {
        return request.run(again);
      }
    }, logger);
  }

  /**
   * Send a request that may refer to resources the server holds instead of sending them: see
   * ServerCacheCoordinator.Request for what the request does, and ServerCacheCoordinator for the rules it is made by.
   */
  public <T> T send(ServerCacheCoordinator.Request<T> request) {
    ensureConnected();
    return coordinator.execute(client, request, logger);
  }

  /**
   * Whether an error from a server says that it doesn't have the cache the request named - which is
   * about the server's state, not about the request (a 404 that doesn't mean the code is unknown).
   * The issue is coded tx-issue-type#cache-id-unknown, whatever the reason the cache is gone (the
   * server restarted, the cache expired or was evicted, or a request would have made it too big -
   * FHIRsmith answers all of these the same way); the message id only says which.
   */
  public static boolean isCacheGone(Throwable t) {
    return hasServerIssue(t, iss -> {
      if (iss.hasDetails()) {
        for (Coding cd : iss.getDetails().getCodingList()) {
          if (TX_ISSUE_TYPE.equals(cd.getSystem()) && "cache-id-unknown".equals(cd.getCode())) {
            return true;
          }
        }
      }
      return false;
    });
  }

  /**
   * Whether the cache is gone (see isCacheGone) because the client put more in it than the server allows, rather than
   * because of something that happened to the server or a timeout. FHIRsmith says so in the message id
   */
  static boolean isCacheTooBig(Throwable t) {
    return hasServerIssue(t, iss -> hasMessageId(iss, CACHE_TOO_BIG));
  }

  /**
   * Whether an error from a server says that it refused the request because it sent a resource the cache holds
   * already (FHIRsmith does this for big ones: they are to be referred to, not sent again). Nothing in the request
   * was added to the cache, or done. The issue is identified by its message id
   */
  public static boolean isResendRefused(Throwable t) {
    return hasServerIssue(t, iss -> hasMessageId(iss, RESEND_REFUSED));
  }

  private static boolean hasMessageId(OperationOutcome.OperationOutcomeIssueComponent iss, String id) {
    for (Extension ext : iss.getExtensionsByUrl(ExtensionDefinitions.EXT_ISSUE_MSG_ID)) {
      if (ext.hasValue() && id.equals(ext.getValue().primitiveValue())) {
        return true;
      }
    }
    return false;
  }

  /** whether the server's error, in the exception or one of its causes, has an issue that passes the test */
  private static boolean hasServerIssue(Throwable t, Predicate<OperationOutcome.OperationOutcomeIssueComponent> test) {
    for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
      if (c instanceof EFhirClientException && ((EFhirClientException) c).hasServerErrors()) {
        for (OperationOutcome oo : ((EFhirClientException) c).getServerErrors()) {
          for (OperationOutcome.OperationOutcomeIssueComponent iss : oo.getIssueList()) {
            if (test.test(iss)) {
              return true;
            }
          }
        }
      }
    }
    return false;
  }
}
