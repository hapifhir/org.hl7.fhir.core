package org.hl7.fhir.r5.terminologies.client;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r5.model.CapabilityStatement;
import org.hl7.fhir.r5.model.CodeSystem;
import org.hl7.fhir.r5.model.IdType;
import org.hl7.fhir.r5.model.OperationOutcome;
import org.hl7.fhir.r5.model.Parameters;
import org.hl7.fhir.r5.model.StringType;
import org.hl7.fhir.r5.model.TerminologyCapabilities;
import org.hl7.fhir.r5.model.ValueSet;
import org.hl7.fhir.r5.utils.client.EFhirClientException;
import org.hl7.fhir.utilities.http.HTTPHeader;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the $cache-control client logic in TerminologyClientContext:
 * detecting server support, starting a cache, carrying the cache-id as a header,
 * failing safe, and ending the cache. These mock ITerminologyClient and need no
 * network. (Lives in this package so it can call the protected constructor.)
 */
public class TerminologyClientContextTests {

  private static final String CACHE_ID = "cid-12345";

  @BeforeEach
  public void setup() {
    // The mock capability statements don't carry the conformance feature
    // extensions checkFeature() looks for, so allow non-conformant servers.
    TerminologyClientContext.setAllowNonConformantServers(true);
    TerminologyClientContext.setCanUseCacheId(true);
  }

  @AfterEach
  public void teardown() {
    TerminologyClientContext.setCanUseCacheId(false);
    TerminologyClientContext.setAllowNonConformantServers(false);
  }

  private CapabilityStatement capabilityStatement(boolean withCacheControl) {
    CapabilityStatement cs = new CapabilityStatement();
    cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion("test"));
    CapabilityStatement.CapabilityStatementRestComponent rest = cs.addRest();
    rest.addOperation().setName("expand").setDefinition("http://hl7.org/fhir/OperationDefinition/ValueSet-expand");
    if (withCacheControl) {
      rest.addOperation().setName("cache-control").setDefinition("http://hl7.org/fhir/tools/OperationDefinition/cache-control");
    }
    return cs;
  }

  private Parameters cacheIdResponse(String id) {
    Parameters p = new Parameters();
    p.addParameter().setName("cache-id").setValue(new IdType(id));
    return p;
  }

  /** Matches the START_CACHE request body: Parameters with sealed=false. */
  private static org.mockito.ArgumentMatcher<Parameters> sealedFalseBody() {
    return p -> p != null && p.hasParameter("sealed") && "false".equals(p.getParameterValue("sealed").primitiveValue());
  }

  private ITerminologyClient5 baseMock(CapabilityStatement cs) throws IOException {
    ITerminologyClient5 client = mock(ITerminologyClient5.class);
    when(client.getAddress()).thenReturn("http://tx.example.org/r5");
    when(client.getCapabilitiesStatement()).thenReturn(cs);
    when(client.getTerminologyCapabilities()).thenAnswer(inv -> new TerminologyCapabilities());
    when(client.setCacheId(any())).thenReturn(client);
    return client;
  }

  @Test
  public void serverAdvertisesCacheControl_startsCacheAndSetsHeader() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), argThat(sealedFalseBody()))).thenReturn(cacheIdResponse(CACHE_ID));
    ILoggingService logger = mock(ILoggingService.class);

    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, logger);

    assertEquals(CACHE_ID, ctx.getCacheId(), "the server-issued cache-id should be stored");
    assertTrue(ctx.usingCache(), "caching should be engaged");
    verify(client).cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), argThat(sealedFalseBody()));
    verify(client).setCacheId(CACHE_ID);
    // the cache-id is not a client header, and a client that a context owns is frozen
    verify(client, never()).addClientHeader(any());
    verify(client, never()).setClientHeaders(any());
    verify(client).freeze();
  }

  /**
   * The server's metadata is fetched while the client is still the context's own, and only then is the client frozen:
   * a client whose server only answers in another format can still switch to that format (a frozen one can't)
   */
  @Test
  void capabilitiesAreFetchedBeforeTheClientIsFrozen() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(false));

    new TerminologyClientContext(client, null, true, mock(ILoggingService.class));

    InOrder order = inOrder(client);
    order.verify(client).getCapabilitiesStatement();
    order.verify(client).getTerminologyCapabilities();
    order.verify(client).freeze();
  }

  @Test
  public void serverDoesNotAdvertiseCacheControl_noCacheStarted() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(false));
    ILoggingService logger = mock(ILoggingService.class);

    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, logger);

    assertNull(ctx.getCacheId(), "no cache should be started when the operation isn't advertised");
    assertFalse(ctx.usingCache());
    verify(client, never()).cacheControl(any(), any());
    verify(client, never()).setCacheId(any());
  }

  @Test
  public void cachingDisabled_noCacheStartedEvenIfAdvertised() throws IOException {
    TerminologyClientContext.setCanUseCacheId(false);
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    ILoggingService logger = mock(ILoggingService.class);

    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, logger);

    assertNull(ctx.getCacheId());
    assertFalse(ctx.usingCache());
    verify(client, never()).cacheControl(any(), any());
  }

  /** one whose cache couldn't be started still marks what it sends, or what it adds to a cache started later isn't recorded */
  @Test
  void aContextWithoutACacheUsesTheOneAnotherContextStartsLater() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), argThat(sealedFalseBody())))
      .thenThrow(new FHIRException("server unavailable")).thenReturn(cacheIdResponse(CACHE_ID));
    TerminologyClientContext first = new TerminologyClientContext(client, null, true, mock(ILoggingService.class));
    assertFalse(first.usingCache());
    assertTrue(first.mayUseCache());

    new TerminologyClientContext(client, null, true, mock(ILoggingService.class));
    assertTrue(first.usingCache());
    assertEquals(CACHE_ID, first.getCacheId());
  }

  /** the server keeps them apart */
  @Test
  void aValueSetAndACodeSystemWithTheSameUrlHaveDifferentKeys() {
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/same").setVersion("1");
    CodeSystem cs = new CodeSystem();
    cs.setUrl("http://example.org/same").setVersion("1");
    assertNotEquals(TerminologyClientContext.cacheKey(vs), TerminologyClientContext.cacheKey(cs));
  }

  @Test
  public void startFails_cachingOffAndLogged() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), argThat(sealedFalseBody()))).thenThrow(new FHIRException("server unavailable"));
    ILoggingService logger = mock(ILoggingService.class);

    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, logger);

    assertNull(ctx.getCacheId(), "a failed start must leave the cache-id null");
    assertFalse(ctx.usingCache());
    verify(logger).logMessage(argThat(m -> m != null && m.contains("tx.example.org")));
    verify(client, never()).setCacheId(any());
  }

  @Test
  public void startReturnsNoCacheId_cachingOffAndLogged() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), argThat(sealedFalseBody()))).thenReturn(new Parameters()); // no cache-id parameter
    ILoggingService logger = mock(ILoggingService.class);

    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, logger);

    assertNull(ctx.getCacheId());
    assertFalse(ctx.usingCache());
    verify(logger).logMessage(argThat(m -> m != null && m.contains("no cache-id")));
  }

  @Test
  public void shutdown_releasesOwnedCache() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), argThat(sealedFalseBody()))).thenReturn(cacheIdResponse(CACHE_ID));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), isNull())).thenReturn(new Parameters());
    ILoggingService logger = mock(ILoggingService.class);

    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, logger);
    assertEquals(CACHE_ID, ctx.getCacheId());

    ctx.shutdown();

    verify(client).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), isNull());
    assertNull(ctx.getCacheId(), "no cache-id should be reported after shutdown");
    assertFalse(ctx.usingCache());
  }

  @Test
  public void shutdown_isIdempotent_releasesOnlyOnce() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), argThat(sealedFalseBody()))).thenReturn(cacheIdResponse(CACHE_ID));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), isNull())).thenReturn(new Parameters());
    ILoggingService logger = mock(ILoggingService.class);

    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, logger);

    ctx.shutdown();
    ctx.shutdown(); // reached from best-effort teardown paths; must be a safe no-op

    verify(client, times(1)).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), isNull());
    assertNull(ctx.getCacheId());
    assertFalse(ctx.usingCache());
  }

  @Test
  public void shutdown_noActiveCache_isNoOp() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(false)); // no cache started
    ILoggingService logger = mock(ILoggingService.class);
    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, logger);

    ctx.shutdown();

    verify(client, never()).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), any());
  }

  /**
   * When a second context wraps a client that already carries a cache-id header
   * (the IG publisher's version comparators reuse the master client for their
   * per-version contexts), it must adopt that cache rather than starting a second
   * one. Starting again appended a second X-Cache-Id header, which the server
   * reads as one unknown id ("id1, id2") and rejects with CACHE_ID_UNKNOWN.
   */
  @Test
  public void sharedClientWithExistingCacheId_adoptsInsteadOfStartingSecondCache() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    when(client.getClientHeaders()).thenReturn(java.util.Collections.singletonList(
      new HTTPHeader(TerminologyClientContext.CACHE_ID_HEADER, CACHE_ID)));
    ILoggingService logger = mock(ILoggingService.class);

    TerminologyClientContext ctx = new TerminologyClientContext(client, null, false, logger);

    assertEquals(CACHE_ID, ctx.getCacheId(), "the existing cache-id should be adopted");
    assertTrue(ctx.usingCache());
    verify(client, never()).cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), any());
    // a cache id given as a client header isn't sent: it is moved to the client's cache id
    verify(client).setCacheId(CACHE_ID);
  }

  @Test
  public void adoptedCache_isNotReleasedByShutdown() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    when(client.getClientHeaders()).thenReturn(java.util.Collections.singletonList(
      new HTTPHeader(TerminologyClientContext.CACHE_ID_HEADER, CACHE_ID)));
    ILoggingService logger = mock(ILoggingService.class);

    TerminologyClientContext ctx = new TerminologyClientContext(client, null, false, logger);
    assertEquals(CACHE_ID, ctx.getCacheId());

    ctx.shutdown();

    // the owning context may still be using the cache; the adopter must not end it
    verify(client, never()).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), any());
    assertNull(ctx.getCacheId(), "the adopter no longer reports the cache after shutdown");
    assertFalse(ctx.usingCache());
  }

  // ---- shared contexts (TerminologyClientManager.copy) ----
  //
  // TerminologyClientManager.copy shares server contexts by reference, so a worker
  // context built by copying another ends up with the SAME TerminologyClientContext
  // in its manager - and the same server-side cache. Whichever worker context is
  // unloaded first must not end that cache: the other one is still sending its
  // cache-id on every request, and the server would (correctly) reject those as
  // referencing a cache that no longer exists.

  private TerminologyClientManager managerFor(ITerminologyClient5 client) throws IOException {
    TerminologyClientManager mgr = new TerminologyClientManager(mock(ITerminologyClientFactory5.class), mock(ILoggingService.class));
    mgr.setMasterClient(client, null);
    return mgr;
  }

  private ITerminologyClient5 cachingClientMock() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), argThat(sealedFalseBody()))).thenReturn(cacheIdResponse(CACHE_ID));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), isNull())).thenReturn(new Parameters());
    return client;
  }

  @Test
  public void unsharedManager_shutdownStillEndsTheCache() throws IOException {
    ITerminologyClient5 client = cachingClientMock();
    TerminologyClientManager mgr = managerFor(client);
    assertEquals(1, mgr.getMaster().getHolderCount());

    mgr.shutdown();

    verify(client, times(1)).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), isNull());
  }

  @Test
  public void copiedManager_firstShutdownDoesNotEndTheSharedCache() throws IOException {
    ITerminologyClient5 client = cachingClientMock();
    TerminologyClientManager original = managerFor(client);
    TerminologyClientManager copy = new TerminologyClientManager(mock(ITerminologyClientFactory5.class), mock(ILoggingService.class));
    copy.copy(original);

    assertEquals(2, original.getMaster().getHolderCount(), "both managers hold the same context");

    copy.shutdown();

    verify(client, never()).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), any());
    assertTrue(original.getMaster().usingCache(), "the original manager is still caching");
    assertEquals(CACHE_ID, original.getMaster().getCacheId());
  }

  @Test
  public void copiedManager_lastShutdownEndsTheCacheExactlyOnce() throws IOException {
    ITerminologyClient5 client = cachingClientMock();
    TerminologyClientManager original = managerFor(client);
    TerminologyClientManager copy = new TerminologyClientManager(mock(ITerminologyClientFactory5.class), mock(ILoggingService.class));
    copy.copy(original);

    copy.shutdown();
    original.shutdown();

    verify(client, times(1)).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), isNull());
  }

  @Test
  public void copiedManager_orderDoesNotMatter_originalFirst() throws IOException {
    ITerminologyClient5 client = cachingClientMock();
    TerminologyClientManager original = managerFor(client);
    TerminologyClientManager copy = new TerminologyClientManager(mock(ITerminologyClientFactory5.class), mock(ILoggingService.class));
    copy.copy(original);

    // The manager that started the cache lets go first - the copy is still working.
    original.shutdown();

    verify(client, never()).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), any());
    assertTrue(copy.getMaster().usingCache());

    copy.shutdown();
    verify(client, times(1)).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), isNull());
  }

  /**
   * unload() is best-effort and may run more than once, so a repeated manager
   * shutdown must not consume a second hold - that would end a cache the other
   * manager is still using, which is the very bug this counting prevents.
   */
  @Test
  public void managerShutdown_isIdempotent_doesNotOverReleaseASharedContext() throws IOException {
    ITerminologyClient5 client = cachingClientMock();
    TerminologyClientManager original = managerFor(client);
    TerminologyClientManager copy = new TerminologyClientManager(mock(ITerminologyClientFactory5.class), mock(ILoggingService.class));
    copy.copy(original);

    copy.shutdown();
    copy.shutdown();
    copy.shutdown();

    verify(client, never()).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), any());
    assertEquals(1, original.getMaster().getHolderCount(), "only one hold should have been released");
    assertTrue(original.getMaster().usingCache());
  }

  @Test
  public void copyingAfterShutdown_doesNotResurrectAHold() throws IOException {
    ITerminologyClient5 client = cachingClientMock();
    TerminologyClientManager original = managerFor(client);
    TerminologyClientContext ctx = original.getMaster();

    original.shutdown();
    assertEquals(0, ctx.getHolderCount());

    ctx.retain(); // a copy of an already-torn-down manager
    assertEquals(0, ctx.getHolderCount(), "a released context has nothing left to hold");

    ctx.shutdown();
    verify(client, times(1)).cacheControl(eq(ITerminologyClient5.CacheControlMode.END_CACHE), isNull());
  }

  // ---- when the server no longer has the cache ----

  /** A client mock that keeps its headers, as a real client does. */
  private ITerminologyClient5 headerKeepingMock(CapabilityStatement cs, List<HTTPHeader> headers) throws IOException {
    ITerminologyClient5 client = baseMock(cs);
    // the cache id is kept apart from the client headers, and sent as the cache-id header
    when(client.setCacheId(any())).thenAnswer(inv -> {
      headers.removeIf(h -> TerminologyClientContext.CACHE_ID_HEADER.equals(h.getName()));
      if (inv.getArgument(0) != null) {
        headers.add(new HTTPHeader(TerminologyClientContext.CACHE_ID_HEADER, inv.getArgument(0)));
      }
      return client;
    });
    when(client.getCacheId()).thenAnswer(inv -> cacheHeader(headers));
    when(client.getClientHeaders()).thenAnswer(inv -> new ArrayList<>(headers));
    return client;
  }

  private static String cacheHeader(List<HTTPHeader> headers) {
    String v = null;
    int n = 0;
    for (HTTPHeader h : headers) {
      if (TerminologyClientContext.CACHE_ID_HEADER.equals(h.getName())) {
        v = h.getValue();
        n++;
      }
    }
    assertTrue(n <= 1, "never more than one cache-id header");
    return v;
  }

  /**
   * A request that sends the resources needs in full unless the server holds them: body gets the attempt and what goes
   * by reference
   */
  static <T> ServerCacheCoordinator.Request<T> needing(Set<String> needs, BiFunction<Integer, Set<String>, T> body) {
    return new ServerCacheCoordinator.Request<T>() {
      private int attempt;

      @Override
      public Collection<String> prepare(int attempt) {
        this.attempt = attempt;
        return needs;
      }

      @Override
      public T send(Set<String> byReference) {
        return body.apply(attempt, byReference);
      }
    };
  }

  private static CodeSystem codeSystem(String url, String version) {
    CodeSystem cs = new CodeSystem();
    cs.setUrl(url);
    cs.setVersion(version);
    return cs;
  }

  /** The error the server sends for a cache it doesn't have: 404, tx-issue-type cache-id-unknown. */
  private static EFhirClientException cacheIdUnknown(String id) {
    OperationOutcome oo = new OperationOutcome();
    OperationOutcome.OperationOutcomeIssueComponent iss = oo.addIssue();
    iss.setSeverity(OperationOutcome.IssueSeverity.ERROR);
    iss.setCode(OperationOutcome.IssueType.NOTFOUND);
    iss.getDetails().setText("The cache '" + id + "' was never issued by this server");
    iss.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "cache-id-unknown", null);
    iss.addExtension("http://hl7.org/fhir/StructureDefinition/operationoutcome-message-id", new StringType("CACHE_ID_UNKNOWN"));
    return new EFhirClientException(404, "Server returned error code 404: The cache '" + id + "' was never issued by this server", oo);
  }

  @Test
  public void cacheGone_forgetsWhatTheServerHad_startsANewCache_andSendsTheRequestAgain() throws IOException {
    List<HTTPHeader> headers = new ArrayList<>();
    ITerminologyClient5 client = headerKeepingMock(capabilityStatement(true), headers);
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), any())).thenReturn(cacheIdResponse("one"), cacheIdResponse("two"));
    ILoggingService logger = mock(ILoggingService.class);
    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, logger);
    String x = "http://example.org/ValueSet/x|1";
    // the server holds x once a request that sent it is answered
    ctx.send(needing(Set.of(x), (attempt, byReference) -> "sent"));
    assertTrue(ctx.getCoordinator().isHeld(x));

    List<String> seen = new ArrayList<>();
    String result = ctx.send(needing(Set.of(x), (attempt, byReference) -> {
      // what the request sends by reference, and the cache it goes with
      seen.add(attempt + ":" + cacheHeader(headers) + ":" + byReference);
      if (attempt == 0) {
        throw cacheIdUnknown("one");
      }
      return "done";
    }));

    assertEquals("done", result);
    assertEquals(List.of("0:one:[" + x + "]", "1:two:[]"), seen, "the second time, a new cache, and nothing assumed to be in it");
    assertTrue(ctx.getCoordinator().isHeld(x), "sent in full to the new cache, which holds it now");
    assertEquals("two", ctx.getCacheId());
    assertTrue(ctx.usingCache());
    verify(client, times(2)).cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), any());
    verify(logger).logMessage(argThat(m -> m != null && m.contains("no longer has the cache one")));
  }

  @Test
  public void cacheGoneAgain_theErrorGoesToTheCaller_afterOneNewCache() throws IOException {
    List<HTTPHeader> headers = new ArrayList<>();
    ITerminologyClient5 client = headerKeepingMock(capabilityStatement(true), headers);
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), any())).thenReturn(cacheIdResponse("one"), cacheIdResponse("two"), cacheIdResponse("three"));
    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, mock(ILoggingService.class));

    AtomicInteger runs = new AtomicInteger();
    EFhirClientException e = assertThrows(EFhirClientException.class, () -> ctx.send(again -> {
      runs.incrementAndGet();
      throw cacheIdUnknown(ctx.getCacheId());
    }));
    assertTrue(TerminologyClientContext.isCacheGone(e));
    assertEquals(2, runs.get(), "once, and once again - no more");
    verify(client, times(2)).cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), any());
  }

  @Test
  public void otherErrors_areNotRetried() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(true));
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), any())).thenReturn(cacheIdResponse(CACHE_ID));
    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, mock(ILoggingService.class));

    AtomicInteger runs = new AtomicInteger();
    assertThrows(EFhirClientException.class, () -> ctx.send(again -> {
      runs.incrementAndGet();
      throw new EFhirClientException(404, "Unknown code", (OperationOutcome) null);
    }));
    assertEquals(1, runs.get());
    verify(client, times(1)).cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), any());
  }

  @Test
  public void noCache_errorsAreNotRetried() throws IOException {
    ITerminologyClient5 client = baseMock(capabilityStatement(false));
    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, mock(ILoggingService.class));

    AtomicInteger runs = new AtomicInteger();
    assertThrows(EFhirClientException.class, () -> ctx.send(again -> {
      runs.incrementAndGet();
      throw cacheIdUnknown("x");
    }));
    assertEquals(1, runs.get(), "a client that didn't send a cache-id has no cache to replace");
  }

  @Test
  public void newCacheCannotStart_theRequestGoesAgainWithoutACache() throws IOException {
    List<HTTPHeader> headers = new ArrayList<>();
    ITerminologyClient5 client = headerKeepingMock(capabilityStatement(true), headers);
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), any())).thenReturn(cacheIdResponse("one")).thenThrow(new FHIRException("down"));
    TerminologyClientContext ctx = new TerminologyClientContext(client, null, true, mock(ILoggingService.class));

    String result = ctx.send(again -> {
      if (!again) {
        throw cacheIdUnknown("one");
      }
      return "inline";
    });
    assertEquals("inline", result);
    assertNull(ctx.getCacheId());
    assertFalse(ctx.usingCache(), "without a cache, everything is sent with the request");
    assertNull(cacheHeader(headers), "and no cache-id is sent");
  }

  @Test
  public void sharedClient_theOtherContextFollowsTheNewCache() throws IOException {
    List<HTTPHeader> headers = new ArrayList<>();
    ITerminologyClient5 client = headerKeepingMock(capabilityStatement(true), headers);
    when(client.cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), any())).thenReturn(cacheIdResponse("one"), cacheIdResponse("two"));
    TerminologyClientContext first = new TerminologyClientContext(client, null, true, mock(ILoggingService.class));
    TerminologyClientContext second = new TerminologyClientContext(client, null, false, mock(ILoggingService.class));
    assertEquals("one", second.getCacheId(), "the second context adopts the first's cache");
    assertSame(first.getCoordinator(), second.getCoordinator(), "and the record of what it holds");
    String y = "CodeSystem http://example.org/CodeSystem/y|2";
    second.send(needing(Set.of(y), (attempt, byReference) -> null));
    assertTrue(first.isHeld(codeSystem("http://example.org/CodeSystem/y", "2")), "what one context sent, the other refers to");

    first.send(again -> {
      if (!again) {
        throw cacheIdUnknown("one");
      }
      return null;
    });
    List<String> seen = new ArrayList<>();
    second.send(needing(Set.of(y), (attempt, byReference) -> {
      seen.add(attempt + ":" + second.getCacheId() + ":" + byReference);
      return null;
    }));
    assertEquals(List.of("0:two:[]"), seen, "the second context uses the new cache, and assumes nothing is in it");
    verify(client, times(2)).cacheControl(eq(ITerminologyClient5.CacheControlMode.START_CACHE), any());
  }

  @Test
  public void cacheGone_isTheCodingNotTheMessageId() {
    // a cache dropped for growing too big: 404, coded cache-id-unknown, with a message id saying why
    OperationOutcome oo = new OperationOutcome();
    OperationOutcome.OperationOutcomeIssueComponent iss = oo.addIssue();
    iss.setCode(OperationOutcome.IssueType.NOTFOUND);
    iss.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "cache-id-unknown", null);
    iss.addExtension("http://hl7.org/fhir/StructureDefinition/operationoutcome-message-id", new StringType("CACHE_ID_DISCARDED_TOO_BIG"));
    assertTrue(TerminologyClientContext.isCacheGone(new EFhirClientException(404, "too big", oo)));
    // a request too big for any cache is too-costly: about the request, not the cache, so not retried
    OperationOutcome tooCostly = new OperationOutcome();
    OperationOutcome.OperationOutcomeIssueComponent iss2 = tooCostly.addIssue();
    iss2.setCode(OperationOutcome.IssueType.TOOCOSTLY);
    iss2.getDetails().addCoding("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type", "too-costly", null);
    assertFalse(TerminologyClientContext.isCacheGone(new EFhirClientException(422, "too costly", tooCostly)));
    // nor a 404 that isn't about the cache, nor something wrapped that is
    assertFalse(TerminologyClientContext.isCacheGone(new EFhirClientException(404, "Unknown code", (OperationOutcome) null)));
    assertTrue(TerminologyClientContext.isCacheGone(new FHIRException("wrapped", cacheIdUnknown("x"))));
  }
}
