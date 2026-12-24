package org.hl7.fhir.convertors.txClient;

import org.hl7.fhir.r5.context.BaseWorkerContext;
import org.hl7.fhir.r5.terminologies.client.ITerminologyClient5;
import org.hl7.fhir.r5.terminologies.client.TerminologyClientContext;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.utilities.http.HTTPHeader;
import org.hl7.fhir.utilities.http.HTTPResult;
import org.hl7.fhir.utilities.http.ManagedWebAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The R3 and R4 terminology clients report a failed $expand so that the caller can tell a server that couldn't be
 * reached (a network error, or a 502 etc) from one that answered: the R3 ones keep the HTTP status, and throw on a
 * network error instead of returning an empty expansion; the R4 ones keep the network error as the cause. No network:
 * the HTTP layer is replaced with a canned response.
 */
class TerminologyClientExpandErrorTest {

  private static final String ERROR = "{\"resourceType\":\"OperationOutcome\",\"issue\":[{\"severity\":\"error\",\"code\":\"exception\",\"diagnostics\":\"failed\"}]}";

  private ManagedWebAccess.WebAccessPolicy policy = ManagedWebAccess.getAccessPolicy();
  private ManagedWebAccess.IFhirWebAccessor accessor = ManagedWebAccess.getFhirWebAccessor();

  private static void setFhirWebAccessor(ManagedWebAccess.IFhirWebAccessor accessor) throws Exception {
    Field f = ManagedWebAccess.class.getDeclaredField("fhirWebAccessor");
    f.setAccessible(true);
    f.set(null, accessor);
  }

  private static void respondWith(int code, String contentType, String body) throws Exception {
    setFhirWebAccessor(request -> new HTTPResult(request.getUrl().toString(), code, "error", contentType,
      body.getBytes(StandardCharsets.UTF_8), List.of(new HTTPHeader("Content-Type", contentType))));
    ManagedWebAccess.setAccessPolicy(ManagedWebAccess.WebAccessPolicy.MANAGED);
  }

  private static void failToConnect() {
    // PROHIBITED makes the HTTP layer throw an IOException, as a timeout or a refused connection does
    ManagedWebAccess.setAccessPolicy(ManagedWebAccess.WebAccessPolicy.PROHIBITED);
  }

  @AfterEach
  void restore() throws Exception {
    ManagedWebAccess.setAccessPolicy(policy);
    setFhirWebAccessor(accessor);
  }

  private static Exception expand(ITerminologyClient5 tc) {
    return assertThrows(RuntimeException.class,
      () -> tc.expandValueset(new org.hl7.fhir.r5.model.ValueSet().setUrl("http://example.org/vs"), new org.hl7.fhir.r5.model.Parameters()));
  }

  private static Exception expand(ITerminologyClientN tc) {
    return assertThrows(RuntimeException.class,
      () -> tc.expandValueset(new org.hl7.fhir.model.core.ValueSet().setUrl("http://example.org/vs"), new org.hl7.fhir.model.core.Parameters()));
  }

  private static int status(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof org.hl7.fhir.services.client.EFhirClientException && ((org.hl7.fhir.services.client.EFhirClientException) t).getCode() > 0) {
        return ((org.hl7.fhir.services.client.EFhirClientException) t).getCode();
      }
    }
    return 0;
  }

  private static boolean hasNetworkCause(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof IOException) {
        return true;
      }
    }
    return false;
  }

  private static ITerminologyClient5 r3() throws Exception {
    return new TerminologyClient5R3("id", "http://tx.example.org/r3", "test");
  }

  private static ITerminologyClient5 r4() throws Exception {
    return new TerminologyClient5R4("id", "http://tx.example.org/r4", "test");
  }

  private static ITerminologyClientN nr3() throws Exception {
    return new TerminologyClientNR3(org.hl7.fhir.model.ModelContext.fullCoreContext(), "id", "http://tx.example.org/r3", "test");
  }

  private static ITerminologyClientN nr4() throws Exception {
    return new TerminologyClientNR4(org.hl7.fhir.model.ModelContext.fullCoreContext(), "id", "http://tx.example.org/r4", "test");
  }

  @ParameterizedTest
  @ValueSource(ints = {408, 429, 502, 503, 504})
  void unavailableStatusIsServerUnavailable(int code) throws Exception {
    for (String contentType : new String[] {"text/html", "application/fhir+json"}) {
      respondWith(code, contentType, contentType.contains("json") ? ERROR : "<html><body>" + code + "</body></html>");
      assertTrue(BaseWorkerContext.isServerUnavailable(expand(r3())), "R3 " + contentType);
      assertTrue(BaseWorkerContext.isServerUnavailable(expand(r4())), "R4 " + contentType);
      assertEquals(code, status(expand(nr3())), "NR3 " + contentType);
      assertEquals(code, status(expand(nr4())), "NR4 " + contentType);
    }
  }

  @ParameterizedTest
  @ValueSource(ints = {400, 401, 404, 422, 500})
  void otherStatusIsAnAnswer(int code) throws Exception {
    respondWith(code, "application/fhir+json", ERROR);
    assertFalse(BaseWorkerContext.isServerUnavailable(expand(r3())), "R3");
    assertFalse(BaseWorkerContext.isServerUnavailable(expand(r4())), "R4");
    assertEquals(code, status(expand(nr3())));
    assertEquals(code, status(expand(nr4())));
    // the R3 client fails to parse an error page or broken json with an IOException, but there was a response, so
    // its status decides
    respondWith(code, "text/html", "<html><body>" + code + "</body></html>");
    assertFalse(BaseWorkerContext.isServerUnavailable(expand(r3())), "R3 error page");
    assertFalse(BaseWorkerContext.isServerUnavailable(expand(r4())), "R4 error page");
    respondWith(code, "application/fhir+json", "{\"resourceType\":");
    assertFalse(BaseWorkerContext.isServerUnavailable(expand(r3())), "R3 broken json");
    assertFalse(BaseWorkerContext.isServerUnavailable(expand(r4())), "R4 broken json");
  }

  @ParameterizedTest
  @ValueSource(ints = {3, 4})
  void networkFailureIsServerUnavailable(int version) throws Exception {
    failToConnect();
    assertTrue(BaseWorkerContext.isServerUnavailable(expand(version == 3 ? r3() : r4())));
    Exception e = expand(version == 3 ? nr3() : nr4());
    assertTrue(hasNetworkCause(e), e.toString());
    assertEquals(0, status(e));
  }

  private static ITerminologyClientN nr5() throws Exception {
    return new TerminologyClientNR5("id", "http://tx.example.org/r5", "test", org.hl7.fhir.model.ModelContext.fullCoreContext());
  }

  // whether a server supports a code system is found out with these: a server that is unavailable has to be told from
  // one that says it can't answer that, whatever its version

  private static Exception fails(Executable request) {
    return assertThrows(RuntimeException.class, request);
  }

  private static List<Exception> askAboutSupport(ITerminologyClientN tc) {
    return List.of(fails(() -> tc.search("CodeSystem", "?url=x")), fails(tc::getCapabilitiesStatement), fails(tc::getTerminologyCapabilities));
  }

  private static List<Exception> askAboutSupport(ITerminologyClient5 tc) {
    return List.of(fails(() -> tc.search("CodeSystem", "?url=x")), fails(tc::getCapabilitiesStatement), fails(tc::getTerminologyCapabilities));
  }

  @ParameterizedTest
  @ValueSource(ints = {404, 503})
  void statusIsKeptWhenAskingAboutSupport(int code) throws Exception {
    for (String contentType : new String[] {"text/html", "application/fhir+json"}) {
      respondWith(code, contentType, contentType.contains("json") ? ERROR : "<html><body>" + code + "</body></html>");
      for (ITerminologyClientN tc : List.of(nr3(), nr4(), nr5())) {
        for (Exception e : askAboutSupport(tc)) {
          assertEquals(code, status(e), tc.getClass().getSimpleName() + " " + contentType + ": " + e);
        }
      }
      for (ITerminologyClient5 tc : List.of(r3(), r4())) {
        for (Exception e : askAboutSupport(tc)) {
          assertEquals(code, statusR5(e), tc.getClass().getSimpleName() + " " + contentType + ": " + e);
        }
      }
    }
  }

  private static int statusR5(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof org.hl7.fhir.r5.utils.client.EFhirClientException && ((org.hl7.fhir.r5.utils.client.EFhirClientException) t).getCode() > 0) {
        return ((org.hl7.fhir.r5.utils.client.EFhirClientException) t).getCode();
      }
    }
    return 0;
  }

  @Test
  void networkFailureIsKeptWhenAskingAboutSupport() throws Exception {
    failToConnect();
    for (ITerminologyClientN tc : List.of(nr3(), nr4(), nr5())) {
      for (Exception e : askAboutSupport(tc)) {
        assertTrue(hasNetworkCause(e), tc.getClass().getSimpleName() + ": " + e);
      }
    }
    for (ITerminologyClient5 tc : List.of(r3(), r4())) {
      for (Exception e : askAboutSupport(tc)) {
        assertTrue(hasNetworkCause(e), tc.getClass().getSimpleName() + ": " + e);
      }
    }
  }

  // the server says that it no longer has the client's cache: whatever the request, and the server's version, the
  // worker context has to see that, to start a new cache and send the request again

  private static final String CACHE_GONE = "{\"resourceType\":\"OperationOutcome\",\"issue\":[{\"severity\":\"error\",\"code\":\"not-found\","
    + "\"details\":{\"coding\":[{\"system\":\"http://hl7.org/fhir/tools/CodeSystem/tx-issue-type\",\"code\":\"cache-id-unknown\"}],\"text\":\"gone\"}}]}";

  private static boolean isCacheGone(Exception e) {
    return e instanceof org.hl7.fhir.services.client.EFhirClientException && ((org.hl7.fhir.services.client.EFhirClientException) e).getServerErrors().stream()
      .map(oo -> oo.getIssueList().get(0).getDetails().getCodingList().get(0))
      .anyMatch(cd -> "http://hl7.org/fhir/tools/CodeSystem/tx-issue-type".equals(cd.getSystem()) && "cache-id-unknown".equals(cd.getCode()));
  }

  @Test
  void lostCacheIsReportedForEveryRequest() throws Exception {
    respondWith(404, "application/fhir+json", CACHE_GONE);
    for (ITerminologyClientN tc : List.of(nr3(), nr4(), nr5())) {
      org.hl7.fhir.model.core.Parameters p = new org.hl7.fhir.model.core.Parameters();
      p.addParameter("code", "x");
      for (Exception e : List.of(expand(tc), fails(() -> tc.validateVS(p)), fails(() -> tc.validateCS(p)), fails(() -> tc.batchValidateVS(p)),
          fails(() -> tc.batchValidateCS(p)), fails(() -> tc.subsumes(p)), fails(() -> tc.lookupCode(p)), fails(() -> tc.lookupCode(java.util.Map.of("code", "x"))), fails(() -> tc.search("CodeSystem", "?url=x")),
          fails(() -> tc.read("CodeSystem", "x")), fails(() -> tc.translate(p)), fails(() -> tc.validateResource(p)),
          fails(() -> tc.batch(new org.hl7.fhir.model.core.Bundle())), fails(() -> tc.doCompare(p)), fails(() -> tc.closure(p)))) {
        assertTrue(isCacheGone(e), tc.getClass().getSimpleName() + ": " + e);
        assertEquals(404, ((org.hl7.fhir.services.client.EFhirClientException) e).getCode(), tc.getClass().getSimpleName());
        assertNotNull(e.getCause(), tc.getClass().getSimpleName());
      }
    }
    for (ITerminologyClient5 tc : List.of(r3(), r4())) {
      org.hl7.fhir.r5.model.Parameters p = new org.hl7.fhir.r5.model.Parameters();
      p.addParameter("code", "x");
      for (Exception e : List.of(expand(tc), fails(() -> tc.validateVS(p)), fails(() -> tc.validateCS(p)), fails(() -> tc.batchValidateVS(p)),
          fails(() -> tc.batchValidateCS(p)), fails(() -> tc.subsumes(p)), fails(() -> tc.lookupCode(p)), fails(() -> tc.lookupCode(java.util.Map.of("code", "x"))), fails(() -> tc.search("CodeSystem", "?url=x")),
          fails(() -> tc.read("CodeSystem", "x")), fails(() -> tc.translate(p)), fails(() -> tc.validateResource(p)),
          fails(() -> tc.batch(new org.hl7.fhir.r5.model.Bundle())), fails(() -> tc.doCompare(p)))) {
        assertTrue(TerminologyClientContext.isCacheGone(e), tc.getClass().getSimpleName() + ": " + e);
      }
    }
  }

  /** a value set the server has already is named by url in the parameters, and not sent */
  @Test
  void valueSetCanBeExpandedByUrl() throws Exception {
    respondWith(200, "application/fhir+json", "{\"resourceType\":\"ValueSet\",\"url\":\"http://example.org/vs\",\"status\":\"active\"}");
    for (ITerminologyClientN tc : List.of(nr3(), nr4(), nr5())) {
      assertEquals("http://example.org/vs", tc.expandValueset(null, new org.hl7.fhir.model.core.Parameters()).getUrl());
    }
    for (ITerminologyClient5 tc : List.of(r3(), r4())) {
      assertEquals("http://example.org/vs", tc.expandValueset(null, new org.hl7.fhir.r5.model.Parameters()).getUrl());
    }
  }
}
