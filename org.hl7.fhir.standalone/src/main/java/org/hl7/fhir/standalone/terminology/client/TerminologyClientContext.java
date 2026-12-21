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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;


/**
 * One terminology server, as a TerminologyClientManager uses it: the client that talks to it, what is known about
 * the server (its capabilities, what it has cached), and the server side cache.
 * <p>
 * <b>The client is frozen.</b> Creating a context freezes its client (ITerminologyClientN.freeze()): the client is shared
 * by every thread that uses the manager, so from then on changing its headers, format, languages or request id
 * provider throws an IllegalStateException. Configure a client before it is given to a manager. The context itself
 * changes one thing on the client while it is in use: the cache id, when the server issues one or loses it.
 */
public class TerminologyClientContext {
  public static final String MIN_TEST_VERSION = "1.6.0";
  public static final String TX_BATCH_VERSION = "1.7.8"; // actually, it's 17.7., but there was an error in the tx.fhir.org code around this
  public static final String LATEST_VERSION = "1.9.0";

  public enum TerminologyClientContextUseType {
    expand, validate, readVS, readCS
  }
  public class TerminologyClientContextUseCount {
    private int expands;
    private int validates;
    private int readVS;
    private int readCS;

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

  private CapabilityStatement capabilitiesStatement;
  private TerminologyCapabilities txcaps;
  @Getter
  private final TerminologyCache txCache;
  private String testVersion;
  
  // The HTTP header that carries the server-issued cache-id on subsequent requests.
  public static final String CACHE_ID_HEADER = "X-Cache-Id";

  private Map<String, TerminologyClientContextUseCount> useCounts = new HashMap<>();
  private boolean isTxCaching;
  private final Set<String> cached = new HashSet<>();
  private boolean master;
  // The cache-id for this server: server-issued via $cache-control during
  // construction, or adopted from a shared client (see the constructor). null
  // means this server isn't caching (didn't advertise $cache-control, caching
  // was disabled, or starting a cache failed). It changes only when the server
  // says it no longer has the cache (see send()): a new one is started in its
  // place. shutdown() ends its *use*, it doesn't change the identity.
  private volatile String cacheId;
  // Whether this context started the cache itself (and so is responsible for
  // releasing it at shutdown), as opposed to adopting one already carried by a
  // shared client.
  private volatile boolean cacheOwned;
  // Lifecycle: set once by shutdown(), never cleared. After shutdown the context
  // must not be used for further requests (see shutdown()).
  private boolean isShutdown;
  // How many TerminologyClientManagers currently hold this context. One context
  // object can be in several managers at once, because TerminologyClientManager.copy
  // shares the server list by reference rather than rebuilding it - so a worker
  // context built by copying another shares its servers, and its caches, with the
  // original. The server-side cache belongs to all of them jointly, so it is only
  // released when the LAST holder lets go (see shutdown()); whichever manager is
  // torn down first must not pull the cache out from under the others.
  private int holders = 1;
  // why the server can't do $batch-validate-code, once it has said so in this run (405 or 501, or a 404 for the
  // CodeSystem form); null until then
  private volatile String batchUnsupported;
  private final ILoggingService logger;

  public TerminologyClientContext(ITerminologyClientN client, TerminologyCache txCache, boolean master, ILoggingService logger) throws IOException {
    super();
    this.client = client;
    this.txCache = txCache;
    this.master = master;
    this.logger = logger;
    // A context is how a TerminologyClientManager owns a client, and the client is shared by every thread
    // that uses the manager from here on: its configuration (headers, format, languages) can't change any
    // more. Anything that tries gets an IllegalStateException. The cache-id can change (see applyCacheIdHeader),
    // and so can what the manager passes on: user agent, logger, retry count.
    // The server's metadata is fetched first, while the client is still this context's own: if the server only
    // answers in another format, the client switches to it now, rather than failing once it's frozen
    initialize();
    client.freeze();

    // Engage server-side caching. If this client instance already carries a
    // cache-id header, another TerminologyClientContext has already started a
    // cache on it (e.g. the IG publisher's version comparators wrap the master
    // client in their own per-version contexts). Adopt that cache rather than
    // starting a second one. The adopting context re-sends
    // resources it hasn't seen the server cache (its own bookkeeping starts
    // empty), which is harmless because the cache is unsealed.
    String adopted = (TerminologyClientContext.canUseCacheId && serverSupportsCacheControl()) ? existingCacheIdHeader() : null;
    if (adopted != null) {
      this.cacheId = adopted;
      this.cacheOwned = false;
      if (client.getCacheId() == null) {
        // it was given as a client header, which isn't sent (see FHIRBaseToolingClient.generateHeaders)
        client.setCacheId(adopted);
      }
    } else {
      this.cacheId = startCache();
      this.cacheOwned = this.cacheId != null;
    }
    if (this.cacheId != null) {
      setTxCaching(true);
    }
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
    TerminologyClientContextUseCount uc = useCounts.get(s);
    if (uc == null) {
      uc = new TerminologyClientContextUseCount();
      useCounts.put(s,uc);
    }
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

  public TerminologyCapabilities getTxCapabilities() {
    return txcaps;
  }

  public void setTxCapabilities(TerminologyCapabilities txcaps) {
    this.txcaps = txcaps;
  }

  public Set<String> getCached() {
    return cached;
  }

  /**
   * The key a resource is listed by in the server's cache (see getCached()): its versioned url (url|version, or just
   * the url when it has no version). The same whichever way it was sent - as a tx-resource, or as an operation's
   * value set - since the server keeps both
   */
  public static String cacheKey(CanonicalResource cr) {
    return cr.getVUrl();
  }

  public boolean alreadyCached(CanonicalResource cr) {
    return cached.contains(cacheKey(cr));
  }

  public void addToCache(CanonicalResource cr) {
    cached.add(cacheKey(cr));
  }

  /**
   * Whether the server's cache has this value set (sent as an operation's value set, or as a tx-resource: the
   * server keeps both), so that it can be named by its url instead of being sent again
   */
  public boolean isValueSetCached(ValueSet vs) {
    return usingCache() && vs != null && vs.getUrl() != null && cached.contains(cacheKey(vs));
  }

  /** A value set sent as an operation's value set: the server's cache has it now (see isValueSetCached) */
  public void valueSetCached(ValueSet vs) {
    if (usingCache() && vs != null && vs.getUrl() != null) {
      cached.add(cacheKey(vs));
    }
  }

  public String getAddress() {
    return client.getAddress();
  }

  /** Why the server can't do $batch-validate-code, if it has said so in this run, or null */
  public String getBatchUnsupported() {
    return batchUnsupported;
  }

  /** @return true the first time: whoever gets it says so in the log */
  public synchronized boolean setBatchUnsupported(String reason) {
    if (batchUnsupported != null) {
      return false;
    }
    batchUnsupported = reason;
    return true;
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

  public boolean usingCache() {
    return !isShutdown && isTxCaching && cacheId != null;
  }

  public String getCacheId() {
    // after shutdown the cache no longer exists (or is no longer ours to use),
    // so don't report it
    return isShutdown ? null : cacheId;
  }

  private void initialize() throws IOException {

      // we don't cache the quick CS - we want to know that the server is with us. 
      capabilitiesStatement = client.getCapabilitiesStatement();
      checkFeature();
      if (txCache != null && txCache.hasTerminologyCapabilities(getAddress())) {
        txcaps = txCache.getTerminologyCapabilities(getAddress());
        if (txcaps.getSoftware().hasVersion() && !txcaps.getSoftware().getVersion().equals(capabilitiesStatement.getSoftware().getVersion())) {
          txcaps = null;
        }
      }
      if (txcaps == null) {
        txcaps = client.getTerminologyCapabilities();

        // we don't use these, and they pollute the cache
        if (txcaps != null) {
          txcaps.setDate(null);
          txcaps.setVersion(null);
          txcaps.setImplementation(null);
        }

        if (txCache != null) {
          try {
            txCache.cacheTerminologyCapabilities(getAddress(), txcaps);
          } catch (IOException e) {
            e.printStackTrace();
          }
        }
      }
  }

  /**
   * Start a server-side cache via the explicit $cache-control protocol: if the
   * server advertises the operation (and caching is enabled), ask it to start a
   * cache and use the server-issued id thereafter, carried as an HTTP header.
   * The server owns the id, so it can authoritatively reject an unknown cache
   * later. Called once, from the constructor.
   *
   * @return the server-issued cache-id, or null if the server doesn't support
   * caching, caching is disabled, or the start failed.
   */
  private String startCache() {
    if (!TerminologyClientContext.canUseCacheId || !serverSupportsCacheControl()) {
      return null;
    }
    try {
      // Ask for an *unsealed* cache: this client populates the cache
      // incrementally (it sends each resource the first time it is needed, then
      // refers to it by reference thereafter), so the cache must be allowed to
      // grow after it is created. The protocol default is sealed=true, so we
      // must request sealed=false explicitly. The body is r5 Parameters; the
      // R3/R4 clients convert it down before sending.
      Parameters body = new Parameters();
      body.addParameter("sealed", false);
      Parameters res = client.cacheControl(ITerminologyClientN.CacheControlMode.START_CACHE, body);
      String id = (res != null && res.hasParameter("cache-id")) ? res.getParameterValue("cache-id").primitiveValue() : null;
      if (id != null && !id.isEmpty()) {
        applyCacheIdHeader(id);
        return id;
      } else if (logger != null) {
        logger.logMessage("Terminology server " + getAddress() + " advertised $cache-control but $cache-control?mode=start returned no cache-id; caching disabled for this server");
      }
    } catch (Exception e) {
      if (logger != null) {
        logger.logMessage("Unable to start a terminology cache on " + getAddress() + " via $cache-control (" + e.getMessage() + "); caching disabled for this server");
      }
    }
    return null;
  }

  /**
   * Take an additional hold on this context, because another manager is about to
   * start using it (see TerminologyClientManager.copy). Balanced by one shutdown().
   *
   * Called by TerminologyClientManager only; a caller that retains without ever
   * shutting down simply leaves the cache to the server's idle timeout, which is
   * the safe direction to fail in.
   */
  synchronized public void retain() {
    if (isShutdown) {
      return; // already released - there is nothing left to hold
    }
    holders++;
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
   * caches out anyway); an adopted cache (see the constructor) is left alone, because
   * the context that owns it may still be using it.
   *
   * Idempotent once fully shut down, because this is reached from best-effort
   * teardown paths (e.g. BaseWorkerContext.unload()) that must be safe to run more
   * than once - though each MANAGER must call it exactly once, or the count is wrong;
   * TerminologyClientManager.shutdown() guards that. After the final shutdown the
   * context must not be used for further requests: the underlying client still
   * carries the (now released) cache-id header, so a server would reject them as
   * referencing an unknown cache.
   */
  public synchronized void shutdown() {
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
    if (cacheId != null && cacheOwned) {
      try {
        client.cacheControl(ITerminologyClientN.CacheControlMode.END_CACHE, null);
      } catch (Exception e) {
        // best-effort release; ignore
      }
    }
    setTxCaching(false);
  }

  /**
   * @return how many managers currently hold this context (test/diagnostic use).
   */
  public synchronized int getHolderCount() {
    return holders;
  }

  /**
   * @return the cache-id this context's client is already using (set by another context sharing
   * the same client), or null. A client that was given the id as a client header is recognised too.
   */
  private String existingCacheIdHeader() {
    String id = client.getCacheId();
    if (id != null) {
      return id;
    }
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
   * Give the client the server-issued cache-id, so every subsequent request carries it. The cache-id
   * is not one of the client's headers: it is the one thing about a client that changes while other
   * threads are using it, and the client publishes it safely (and lets it change when it is frozen).
   */
  private void applyCacheIdHeader(String id) {
    client.setCacheId(id);
  }

  private void checkFeature() {
    if (!allowNonConformantServers && capabilitiesStatement != null) {
      boolean csParams = false;

      for (Extension t : capabilitiesStatement.getExtension()) {
        if (ExtensionDefinitions.EXT_FEATURE.equals(t.getUrl())) {
          String defn = t.getExtensionString("definition");
          if (ExtensionDefinitions.FEATURE_TX_TEST_VERSION.equals(defn)) {
            testVersion = t.getExtensionString("value");
          } else if (ExtensionDefinitions.FEATURE_TX_CS_PARAMS.equals(defn)) {
            csParams = "true".equals(t.getExtensionString("value"));
          } 
        }
      }

      if (testVersion == null) {
        if (canAllowNonConformantServers) {
          throw new TerminologyServiceException("The terminology server "+client.getAddress()+" is not approved for use with this software (it does not pass the required tests).\r\nIf you wish to use this server, add the parameter -authorise-non-conformant-tx-servers to the command line parameters");
        } else {
          throw new TerminologyServiceException("The terminology server "+client.getAddress()+" is not approved for use with this software (it does not pass the required tests)");
        }
      } else if (!VersionUtilities.isThisOrLater(MIN_TEST_VERSION, testVersion, VersionUtilities.VersionPrecision.MINOR)) {
        if (canAllowNonConformantServers) {
          throw new TerminologyServiceException("The terminology server "+client.getAddress()+" is not approved for use with this software as it is too old (test version = "+testVersion+").\r\nIf you wish to use this server, add the parameter -authorise-non-conformant-tx-servers to the command line parameters");
        } else {
          throw new TerminologyServiceException("The terminology server "+client.getAddress()+" is not approved for use with this software as it is too old (test version = "+testVersion+")");
        }
      } else if (!csParams) {
        if (canAllowNonConformantServers) {
          throw new TerminologyServiceException("The terminology server "+client.getAddress()+" is not approved for use as it does not accept code systems in the tx-resource parameter.\r\nIf you wish to use this server, add the parameter -authorise-non-conformant-tx-servers to the command line parameters");
        } else {
          throw new TerminologyServiceException("The terminology server "+client.getAddress()+" is not approved for use as it does not accept code systems in the tx-resource parameter");
        }
      } else {
        // all good
      }
    }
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

  /**
   * A request that is sent with this context's cache, and that can be made again from scratch.
   */
  public interface CachedRequest<T> {
    /**
     * Build the request and send it. Whatever the request refers to by reference because the server
     * has it in its cache (see getCached() / alreadyCached()) must be worked out here, each time:
     * when the server has lost the cache, this is called again, with the context's record of what
     * the server has cleared, so everything is sent again.
     *
     * @param again true when this is the second time, after the server lost the cache
     */
    T run(boolean again);
  }

  /**
   * Send a request that uses this server's cache. If the server says it doesn't have the cache
   * (tx-issue-type cache-id-unknown: it restarted, the cache expired or was dropped, or the request
   * reached a different instance), the operation has not been performed: the context forgets what it
   * thought the server had, starts a new cache, and makes the request again, from scratch. Once only:
   * if the new cache is lost as well, the error goes to the caller.
   */
  public <T> T send(CachedRequest<T> request) {
    String used = syncCacheId();
    try {
      return request.run(false);
    } catch (RuntimeException e) {
      if (used == null || isShutdown || !isCacheGone(e)) {
        throw e;
      }
      restartCache(used, e);
      return request.run(true);
    }
  }

  /**
   * Whether an error from a server says that it doesn't have the cache the request named - which is
   * about the server's state, not about the request (a 404 that doesn't mean the code is unknown).
   * The issue is coded tx-issue-type#cache-id-unknown, whatever the reason the cache is gone (the
   * server restarted, the cache expired or was evicted, or a request would have made it too big -
   * FHIRsmith answers all of these the same way); the message id only says which.
   */
  public static boolean isCacheGone(Throwable t) {
    for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
      if (c instanceof EFhirClientException && ((EFhirClientException) c).hasServerErrors()) {
        for (OperationOutcome oo : ((EFhirClientException) c).getServerErrors()) {
          for (OperationOutcome.OperationOutcomeIssueComponent iss : oo.getIssueList()) {
            if (iss.hasDetails()) {
              for (Coding cd : iss.getDetails().getCodingList()) {
                if (TX_ISSUE_TYPE.equals(cd.getSystem()) && "cache-id-unknown".equals(cd.getCode())) {
                  return true;
                }
              }
            }
          }
        }
      }
    }
    return false;
  }

  /**
   * The cache this context should be using now. A client can be shared by more than one context
   * (see the constructor): if another one has replaced the cache, the header on the client names the
   * new one, and this context's record of what the server has is for the old one, so it is dropped.
   */
  private synchronized String syncCacheId() {
    if (cacheId == null || isShutdown) {
      return cacheId;
    }
    String current = existingCacheIdHeader();
    if (current != null && !current.equals(cacheId)) {
      cached.clear();
      cacheId = current;
      cacheOwned = false;
    }
    return cacheId;
  }

  /**
   * The server doesn't have the cache that was used: start a new one - unless another thread (or
   * another context on the same client) already has. Never silent: the server's reason is logged,
   * because a cache that keeps going away is a problem someone needs to hear about.
   */
  private synchronized void restartCache(String lost, Throwable why) {
    syncCacheId();
    if (cacheId != null && !cacheId.equals(lost)) {
      return; // already replaced
    }
    if (logger != null) {
      logger.logMessage("Terminology server " + getAddress() + " no longer has the cache " + lost + " (" + why.getMessage() + "); starting a new cache, and sending the request again");
    }
    cached.clear();
    removeCacheIdHeader();
    cacheId = startCache();
    cacheOwned = cacheId != null;
    setTxCaching(cacheId != null);
  }

  /** Take the cache-id off the client. Its headers are as they were. */
  private void removeCacheIdHeader() {
    client.setCacheId(null);
  }
}
