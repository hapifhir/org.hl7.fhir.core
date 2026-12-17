package org.hl7.fhir.utilities;

import java.io.Closeable;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;

import lombok.extern.slf4j.Slf4j;

/**
 * The common part of the loggers that record the requests a terminology (or other FHIR) client makes in a file.
 * <p>
 * Thread safe: one logger is shared by all the threads that use a client (or a worker context).
 * <ul>
 * <li>Every request gets a number that is unique for this logger, whatever thread makes it (the IG publisher
 *   links from qa.html to the entry in qa-tx.html by this number)</li>
 * <li>A request isn't written when it is logged. It is held until its response (or failure) is logged, and then
 *   the two are written together, so an entry in the file is always one request followed by its own outcome.
 *   Entries are in the file in the order the requests finished, not the order they started</li>
 * <li>A request whose outcome is never logged (something went wrong between the two that the client didn't catch)
 *   is written, with a note that no outcome was recorded, when the next request is logged on the same thread: requests
 *   are made synchronously, so by then that request is over. One that is still waiting when the program stops (the
 *   last request of a thread, or of a program that was killed) is not in the file</li>
 * <li>getLastId() and clearLastId() are per thread: the last request logged on the calling thread. Requests are made
 *   synchronously, and logged on the thread that makes them, so after a call to a client this is the request
 *   that call made, whatever other threads are doing</li>
 * </ul>
 * Subclasses only decide what an entry looks like.
 */
@Slf4j
public abstract class BaseClientLogger implements ToolingClientLogger, Closeable {

  protected static final String EOLN = System.lineSeparator();

  /** null if nothing is being recorded - in which case no ids are allocated either */
  private final PrintStream file;
  private final AtomicInteger counter = new AtomicInteger();
  private final ThreadLocal<String> lastId = new ThreadLocal<>();
  /** the request logged on this thread that is waiting for its outcome, if there is one */
  private final ThreadLocal<String> waiting = new ThreadLocal<>();
  /** requests that have been logged, and are waiting for their outcome: id -> the text of the request */
  private final Map<String, String> pending = new ConcurrentHashMap<>();
  private final Object writeLock = new Object();

  /**
   * @param log the name of the file to write to. null means nothing is recorded (also the case if the file can't be created)
   */
  protected BaseClientLogger(String log) throws IOException {
    PrintStream f = null;
    if (log != null) {
      try {
        f = new PrintStream(ManagedFileAccess.outStream(log), false, StandardCharsets.UTF_8);
      } catch (FileNotFoundException e) {
        // no log, then
      }
    }
    file = f;
  }

  @Override
  public String logRequest(String method, String url, List<String> headers, byte[] body) {
    if (log.isDebugEnabled()) {
      log.debug(" txlog req: " + method + " " + url + " " + present(body));
    }
    if (file == null) {
      return null;
    }
    // a request on this thread that is still waiting will never get its outcome: write what there is
    String previous = waiting.get();
    if (previous != null && pending.containsKey(previous)) {
      write(previous, formatNoOutcome());
    }
    String id = Integer.toString(counter.incrementAndGet());
    lastId.set(id);
    waiting.set(id);
    pending.put(id, formatRequest(id, method, url, headers, body));
    return id;
  }

  @Override
  public void logResponse(String id, String outcome, List<String> headers, byte[] body, long elapsed) {
    if (log.isDebugEnabled()) {
      log.debug(" txlog resp: " + outcome + " " + present(body));
    }
    if (file != null) {
      write(id, formatResponse(outcome, headers, body, elapsed));
    }
  }

  @Override
  public void logFailure(String id, String error, long elapsed) {
    log.debug(" txlog fail: " + error + " after " + elapsed + "ms");
    if (file != null) {
      write(id, formatFailure(error, elapsed));
    }
  }

  private void write(String id, String outcome) {
    String request = id == null ? null : pending.remove(id);
    if (id != null && id.equals(waiting.get())) {
      waiting.remove();
    }
    if (request == null) {
      log.info("Record Response without request");
    }
    synchronized (writeLock) {
      if (request != null) {
        file.print(request);
      }
      file.print(outcome);
    }
  }

  @Override
  public String getLastId() {
    return lastId.get();
  }

  @Override
  public void clearLastId() {
    lastId.remove();
  }

  /**
   * Closes the file. A logger usually lives as long as the program, but on Windows, a file that is still open
   * can't be deleted (or moved), so close a logger when its file is wanted before the program ends. Requests still
   * waiting for their outcome aren't written, and nothing is written after this
   */
  @Override
  public void close() {
    if (file != null) {
      synchronized (writeLock) {
        file.close();
      }
    }
  }

  /**
   * @return the text of a request, as it goes in the file. id is the number of the entry
   */
  protected abstract String formatRequest(String id, String method, String url, List<String> headers, byte[] body);

  /**
   * @return the text of a response, as it goes in the file after its request
   */
  protected abstract String formatResponse(String outcome, List<String> headers, byte[] body, long elapsed);

  /**
   * @return what goes in the file after a request that got no response
   */
  protected abstract String formatFailure(String error, long elapsed);

  /**
   * @return what goes in the file after a request whose outcome was never logged
   */
  protected abstract String formatNoOutcome();

  private String present(byte[] body) {
    if (body == null) {
      return "";
    }
    String cnt = new String(body, StandardCharsets.UTF_8);
    cnt = cnt.replace("\n", " ").replace("\r", "");
    if (cnt.length() > 800) {
      return cnt.substring(0, 798) + "...";
    } else {
      return cnt;
    }
  }
}
