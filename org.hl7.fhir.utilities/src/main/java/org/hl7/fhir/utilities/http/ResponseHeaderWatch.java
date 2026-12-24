package org.hl7.fhir.utilities.http;

/**
 * Watches, on this thread, for the answers to requests that carry a given request header with a given value, and keeps
 * the value of a given response header from the last of them.
 * <p>
 * This is how the terminology client's cache coordinator learns what the server says in X-Cache-Added about a request
 * it sent with X-Cache-Id: it opens a watch, the request goes out on the same thread through
 * {@link ManagedFhirWebAccessor#httpCall}, which reports each answer here, and the coordinator reads the value when the
 * request is done. The clients for each FHIR version (and their exceptions) don't have to carry response headers back
 * to it.
 * <p>
 * Watches nest: opening one hides the one already open on the thread until it is closed. Use try-with-resources, so
 * that they are closed in order, and by the thread that opened them. (A watch closed out of order is just skipped when
 * those inside it close.)
 */
public final class ResponseHeaderWatch implements AutoCloseable {

  private static final ThreadLocal<ResponseHeaderWatch> CURRENT = new ThreadLocal<>();

  private final String requestHeader;
  private final String requestValue;
  private final String responseHeader;
  private final ResponseHeaderWatch outer;
  private boolean closed;
  private boolean answered;
  private String value;

  private ResponseHeaderWatch(String requestHeader, String requestValue, String responseHeader, ResponseHeaderWatch outer) {
    this.requestHeader = requestHeader;
    this.requestValue = requestValue;
    this.responseHeader = responseHeader;
    this.outer = outer;
  }

  /**
   * Start watching on this thread
   *
   * @param requestHeader  only answers to requests with this header count...
   * @param requestValue   ...and only if this is its value. If null, no request has it, so no answers count
   * @param responseHeader the header whose value is kept
   */
  public static ResponseHeaderWatch open(String requestHeader, String requestValue, String responseHeader) {
    ResponseHeaderWatch watch = new ResponseHeaderWatch(requestHeader, requestValue, responseHeader, CURRENT.get());
    CURRENT.set(watch);
    return watch;
  }

  /**
   * An answer came for a request sent on this thread. Nothing happens unless a watch is open and the request had its
   * request header, with its value
   *
   * @param requestHeaders  the headers the request was sent with
   * @param responseHeaders the headers of the answer
   */
  public static void answered(Iterable<HTTPHeader> requestHeaders, Iterable<HTTPHeader> responseHeaders) {
    ResponseHeaderWatch watch = CURRENT.get();
    if (watch != null && watch.requestValue != null && requestHeaders != null && watch.requestValue.equals(HTTPHeaderUtil.getSingleHeader(requestHeaders, watch.requestHeader))) {
      watch.answered = true;
      watch.value = responseHeaders == null ? null : HTTPHeaderUtil.getSingleHeader(responseHeaders, watch.responseHeader);
    }
  }

  /** @return whether a request with the request header and its value got an answer (of any status) while this watch was open */
  public boolean isAnswered() {
    return answered;
  }

  /** @return the response header's value in the last such answer, or null if it had none (or there was no answer) */
  public String getValue() {
    return value;
  }

  @Override
  public void close() {
    closed = true;
    if (CURRENT.get() != this) {
      return; // one inside it is still open, and skips this when it closes
    }
    ResponseHeaderWatch next = outer;
    while (next != null && next.closed) {
      next = next.outer;
    }
    if (next == null) {
      CURRENT.remove();
    } else {
      CURRENT.set(next);
    }
  }
}
