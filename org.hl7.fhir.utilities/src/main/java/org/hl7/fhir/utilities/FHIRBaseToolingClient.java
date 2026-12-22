package org.hl7.fhir.utilities;

import org.hl7.fhir.utilities.http.HTTPHeader;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What the FHIRToolingClient of every FHIR version has in common: how the client is configured, and the
 * headers that go on every request.
 * <p>
 * <b>Threads.</b> A client is shared by all the threads that use a worker context. It is configured
 * first, and then used:
 * <ul>
 * <li><b>Configuration</b> - the client headers, the format, the languages, the request id provider, the
 *   individual timeouts and whatever else the subclass has - is set before the client is used by more than
 *   one thread. Once freeze() has been called, changing any of it throws an IllegalStateException.
 *   The terminology client manager freezes every client it owns, so that one user of a shared client can't
 *   change what another user's requests look like</li>
 * <li><b>The cache id</b> is the one thing that changes while a client is in use (the server issues it, and
 *   can lose it). It is not one of the client headers; it has its own setter, which always works</li>
 * <li><b>The user agent, the logger, the retry count and the timeout factor</b> can also be set at any time.
 *   They are what a worker context passes on to its clients, and applications set them on the context in
 *   no particular order while they set up. Each is a single value, and a request uses the old one or the new
 *   one</li>
 * </ul>
 * Every value is published safely: a request never sees a partly built header list.
 */
public class FHIRBaseToolingClient {

  /** The header that carries the id of the server side cache (see setCacheId) */
  public static final String CACHE_ID_HEADER = "X-Cache-Id";

  private static final int DEFAULT_TIMEOUT_NORMAL = 3000;
  private static final int DEFAULT_TIMEOUT_OPERATION = 30000;
  private static final int DEFAULT_TIMEOUT_ENTRY = 500;
  private static final int DEFAULT_TIMEOUT_OPERATION_LONG = 60000;
  private static final int DEFAULT_TIMEOUT_OPERATION_EXPAND = 120000;

  protected volatile int timeoutNormal = DEFAULT_TIMEOUT_NORMAL;
  protected volatile int timeoutOperation = DEFAULT_TIMEOUT_OPERATION;
  protected volatile int timeoutEntry = DEFAULT_TIMEOUT_ENTRY;
  protected volatile int timeoutLong = DEFAULT_TIMEOUT_OPERATION_LONG;
  protected volatile int timeoutExpand = DEFAULT_TIMEOUT_OPERATION_EXPAND;

  protected volatile boolean versionInMimeTypes;

  private volatile boolean frozen;
  /** never changed once assigned: setClientHeaders replaces the list */
  private volatile List<HTTPHeader> clientHeaders = List.of();
  private volatile String cacheId;
  private volatile String userAgent;
  private volatile String acceptLanguage;
  private volatile String contentLanguage;
  private volatile ITerminologyRequestIdProvider requestIdProvider;
  private final AtomicInteger useCount = new AtomicInteger();

  // -- freezing ---------------------------------------------------------------------------------

  /**
   * The client is configured, and is about to be shared: from now on, changing its configuration throws
   * an IllegalStateException (see the class documentation for what can still change). There is no unfreeze
   */
  public void freeze() {
    frozen = true;
  }

  public boolean isFrozen() {
    return frozen;
  }

  /**
   * Every setter of something that can't change once the client is in use calls this first
   *
   * @param what the name of the thing being changed, for the message
   */
  protected void checkNotFrozen(String what) {
    if (frozen) {
      throw new IllegalStateException("The " + what + " of a FHIR client can't be changed once the client is in use (it is shared, and frozen)");
    }
  }

  // -- headers ----------------------------------------------------------------------------------

  /**
   * The headers that go on every request, as well as the ones the client works out for itself. The cache id
   * isn't one of them - use setCacheId. The list is copied: changing it afterwards changes nothing
   *
   * @throws IllegalStateException if the client is frozen
   */
  public void setClientHeaders(Iterable<HTTPHeader> headers) {
    checkNotFrozen("headers");
    List<HTTPHeader> list = new ArrayList<>();
    if (headers != null) {
      headers.forEach(list::add);
    }
    this.clientHeaders = List.copyOf(list);
  }

  /**
   * @return the headers set by setClientHeaders (can't be modified)
   */
  public List<HTTPHeader> getClientHeaders() {
    return clientHeaders;
  }

  public String getCacheId() {
    return cacheId;
  }

  /**
   * The id of the cache the server keeps for this client, which goes on every request as the X-Cache-Id header.
   * null for none. This can be changed at any time, including while other threads are making requests:
   * a request that is being built has either the old id or the new one
   */
  public void setCacheId(String cacheId) {
    this.cacheId = cacheId;
  }

  public String getUserAgent() {
    return userAgent;
  }

  /** can be changed at any time */
  public void setUserAgent(String userAgent) {
    this.userAgent = userAgent;
  }

  public String getAcceptLanguage() {
    return acceptLanguage;
  }

  /**
   * The Accept-Language header of every request (none if null or empty)
   *
   * @throws IllegalStateException if the client is frozen
   */
  public void setAcceptLanguage(String acceptLanguage) {
    checkNotFrozen("Accept-Language");
    this.acceptLanguage = acceptLanguage;
  }

  public String getContentLanguage() {
    return contentLanguage;
  }

  /**
   * The Content-Language header of every request that has a body (none if null or empty)
   *
   * @throws IllegalStateException if the client is frozen
   */
  public void setContentLanguage(String contentLanguage) {
    checkNotFrozen("Content-Language");
    this.contentLanguage = contentLanguage;
  }

  public ITerminologyRequestIdProvider getRequestIdProvider() {
    return requestIdProvider;
  }

  /**
   * What supplies the X-Request-Id header of each request. It is called on the thread making the request
   *
   * @throws IllegalStateException if the client is frozen
   */
  public void setRequestIdProvider(ITerminologyRequestIdProvider requestIdProvider) {
    checkNotFrozen("request id provider");
    this.requestIdProvider = requestIdProvider;
  }

  /**
   * @return the headers for one request: the client headers, the cache id, the user agent, the languages
   *   and the request id. A new list each time, that the caller owns
   */
  protected List<HTTPHeader> generateHeaders(boolean hasBody) {
    List<HTTPHeader> headers = new ArrayList<>(clientHeaders);
    // the cache id only comes from setCacheId: one in the client headers is never sent, so that it goes when the
    // cache id is cleared (and two are read by the server as a single id it doesn't know)
    headers.removeIf(h -> CACHE_ID_HEADER.equalsIgnoreCase(h.getName()));
    String cid = cacheId;
    if (!Utilities.noString(cid)) {
      headers.add(new HTTPHeader(CACHE_ID_HEADER, cid));
    }
    String ua = userAgent;
    if (!Utilities.noString(ua)) {
      headers.add(new HTTPHeader("User-Agent", ua));
    }
    String al = acceptLanguage;
    if (!Utilities.noString(al)) {
      headers.add(new HTTPHeader("Accept-Language", al));
    }
    String cl = contentLanguage;
    if (hasBody && !Utilities.noString(cl)) {
      headers.add(new HTTPHeader("Content-Language", cl));
    }
    ITerminologyRequestIdProvider provider = requestIdProvider;
    if (provider != null) {
      String header = provider.getRequestId();
      if (header != null) {
        headers.add(new HTTPHeader("X-Request-Id", header));
      }
    }
    return headers;
  }

  // -- use --------------------------------------------------------------------------------------

  protected void recordUse() {
    useCount.incrementAndGet();
  }

  /**
   * @return how many operations this client has been asked to perform
   */
  public int getUseCount() {
    return useCount.get();
  }

  // -- timeouts ---------------------------------------------------------------------------------

  public long getTimeoutNormal() {
    return timeoutNormal;
  }

  /**
   * @throws IllegalStateException if the client is frozen (setTimeoutFactor can still be used)
   */
  public void setTimeoutNormal(int timeoutNormal) {
    checkNotFrozen("timeout");
    this.timeoutNormal = timeoutNormal;
  }

  public long getTimeoutOperation() {
    return timeoutOperation;
  }

  /**
   * @throws IllegalStateException if the client is frozen (setTimeoutFactor can still be used)
   */
  public void setTimeoutOperation(int timeoutOperation) {
    checkNotFrozen("timeout");
    this.timeoutOperation = timeoutOperation;
  }

  public long getTimeoutEntry() {
    return timeoutEntry;
  }

  /**
   * @throws IllegalStateException if the client is frozen (setTimeoutFactor can still be used)
   */
  public void setTimeoutEntry(int timeoutEntry) {
    checkNotFrozen("timeout");
    this.timeoutEntry = timeoutEntry;
  }

  public long getTimeoutLong() {
    return timeoutLong;
  }

  /**
   * @throws IllegalStateException if the client is frozen (setTimeoutFactor can still be used)
   */
  public void setTimeoutLong(int timeoutLong) {
    checkNotFrozen("timeout");
    this.timeoutLong = timeoutLong;
  }

  public long getTimeoutExpand() {
    return timeoutExpand;
  }

  /**
   * @throws IllegalStateException if the client is frozen (setTimeoutFactor can still be used)
   */
  public void setTimeoutExpand(int timeoutExpand) {
    checkNotFrozen("timeout");
    this.timeoutExpand = timeoutExpand;
  }

  /** can be changed at any time (a request in flight may be timed with a mix of the old and new values) */
  public void setTimeoutFactor(int i) {
    timeoutNormal = i * DEFAULT_TIMEOUT_NORMAL;
    timeoutOperation = i * DEFAULT_TIMEOUT_OPERATION;
    timeoutEntry = i * DEFAULT_TIMEOUT_ENTRY;
    timeoutLong = i * DEFAULT_TIMEOUT_OPERATION_LONG;
    timeoutExpand = i * DEFAULT_TIMEOUT_OPERATION_EXPAND;
  }

  protected String withVer(String header, String version) {
    return header+(versionInMimeTypes ? "; fhirVersion="+version : "");
  }

  public boolean isVersionInMimeTypes() {
    return versionInMimeTypes;
  }

  /** Can be set at any time, frozen or not (the terminology clients always set it to true) */
  public void setVersionInMimeTypes(boolean versionInMimeTypes) {
    this.versionInMimeTypes = versionInMimeTypes;
  }

}
