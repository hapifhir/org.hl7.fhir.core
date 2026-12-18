package org.hl7.fhir.utilities.tests;

import org.hl7.fhir.utilities.ToolingClientLogger;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;


public class CacheVerificationLogger implements ToolingClientLogger {

  private final AtomicInteger requests = new AtomicInteger();

  public int getRequests() {
    return requests.get();
  }

  @Override
  public String logRequest(String method, String url, List<String> headers, byte[] body) {
    if (!TestConfig.getInstance().isRebuildCache()) {
      System.err.println("Unexpected request to server");
      System.err.println(method);
      System.err.println(url);
      if (headers != null) {
        for (String header : headers) {

          System.err.println("Header: " + ToolingClientLogger.presentHeader(header));
        }
      }
      if (body != null) {
        System.err.println("Body");
        System.err.println("----");
        System.err.println(new String(body, StandardCharsets.UTF_8));
      }
    }
    requests.incrementAndGet();
    return null;
  }

  @Override
  public void logResponse(String id, String outcome, List<String> headers, byte[] body, long start) {

  }

  @Override
  public String getLastId() {
    return null;
  }

  @Override
  public void clearLastId() {

  }



  public boolean verifyHasNoRequests() {
    if (TestConfig.getInstance().isRebuildCache()) {
      return true;
    } else {
      if (requests.get() != 0) {
        System.err.println(requests.get() + " unexpected TX server requests logged. If a new test has been added, you may need to " +
          "rebuild the TX Cache for the test using the 'mvn test -D" + TestConfig.FHIR_TXCACHE_REBUILD + "=true' option");
        return false;
      } else {
        return true;
      }
    }
  }
}
