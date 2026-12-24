package org.hl7.fhir.standalone.terminology.client;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.IdType;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyCache;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.FileUtilities;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.logging.ILoggingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Starting from what the terminology cache has recorded about a server, and only contacting it when there's a request to
 * make (TerminologyClientManager.setUseRecordedMetadata). The client is a mock: no network
 */
class TerminologyClientRecordedMetadataTests {

  private static final String ADDRESS = "https://tx.example.org/r6";
  private static final String CACHE_ID = "cid-1";

  @TempDir
  Path folder;

  @BeforeEach
  void setUp() {
    TerminologyClientContext.setAllowNonConformantServers(false);
    TerminologyClientContext.setCanUseCacheId(true);
  }

  @AfterEach
  void tearDown() {
    TerminologyClientContext.setCanUseCacheId(false);
  }

  /** a new cache on the folder each time, as a new run has */
  private TerminologyCache cache() throws IOException {
    return new TerminologyCache(new Object(), folder.toString(), TestingUtilities.getSharedWorkerContext());
  }

  private CapabilityStatement statement(boolean approved) {
    CapabilityStatement cs = new CapabilityStatement();
    cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion("1.0"));
    cs.addRest().addOperation().setName("cache-control").setDefinition("http://hl7.org/fhir/tools/OperationDefinition/cache-control");
    if (approved) {
      cs.addExtension(feature(ExtensionDefinitions.FEATURE_TX_TEST_VERSION, TerminologyClientContext.MIN_TEST_VERSION));
      cs.addExtension(feature(ExtensionDefinitions.FEATURE_TX_CS_PARAMS, "true"));
    }
    return cs;
  }

  private Extension feature(String definition, String value) {
    Extension feature = new Extension(ExtensionDefinitions.EXT_FEATURE);
    feature.addExtension("definition", new StringType(definition));
    feature.addExtension("value", new StringType(value));
    return feature;
  }

  private TerminologyCapabilities capabilities(String system) {
    TerminologyCapabilities tc = new TerminologyCapabilities();
    tc.addCodeSystem().setUri(system);
    return tc;
  }

  private ITerminologyClientN client() throws IOException {
    ITerminologyClientN client = mock(ITerminologyClientN.class);
    when(client.getAddress()).thenReturn(ADDRESS);
    when(client.getCapabilitiesStatement()).thenAnswer(inv -> statement(true));
    when(client.getTerminologyCapabilities()).thenAnswer(inv -> capabilities("http://loinc.org"));
    when(client.setCacheId(any())).thenReturn(client);
    when(client.cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any())).thenAnswer(inv -> cacheStarted());
    return client;
  }

  private static Parameters cacheStarted() {
    Parameters started = new Parameters();
    started.addParameter().setName("cache-id").setValue(new IdType(CACHE_ID));
    return started;
  }

  private TerminologyClientContext context(ITerminologyClientN client, boolean useRecorded) throws IOException {
    return new TerminologyClientContext(client, cache(), true, mock(ILoggingService.class), useRecorded);
  }

  /** a run that contacts the server, and records what it says about itself */
  private void record() throws IOException {
    assertTrue(context(client(), true).isConnected());
  }

  private void expireRecord() throws IOException {
    for (File f : ManagedFileAccess.file(folder.toString()).listFiles()) {
      assertTrue(f.setLastModified(System.currentTimeMillis() - 10L * 24 * 60 * 60 * 1000));
    }
  }

  private String search(TerminologyClientContext ctx, ITerminologyClientN client) {
    return ctx.send(again -> {
      client.search("CodeSystem", "?url=x");
      return "answer";
    });
  }

  @Test
  void nothingRecorded_contactsTheServerAndRecordsIt() throws IOException {
    ITerminologyClientN client = client();
    TerminologyClientContext ctx = context(client, true);

    assertTrue(ctx.isConnected());
    verify(client).getCapabilitiesStatement();
    verify(client).freeze();
    assertEquals("1.0", cache().getRecordedCapabilityStatement(ADDRESS).getSoftware().getVersion());
  }

  @Test
  void recorded_serverIsNotContactedUntilThereIsARequest() throws IOException {
    record();
    ITerminologyClientN client = client();
    TerminologyClientContext ctx = context(client, true);

    assertFalse(ctx.isConnected());
    assertTrue(ctx.supportsSystem("http://loinc.org"), "what was recorded is used");
    assertFalse(ctx.usingCache());
    verify(client, never()).getCapabilitiesStatement();
    verify(client, never()).getTerminologyCapabilities();
    verify(client, never()).cacheControl(any(), any());

    assertEquals("answer", search(ctx, client));
    assertEquals("answer", search(ctx, client));

    // connected to once, as it is without the option, and before the request is made
    assertTrue(ctx.isConnected());
    assertEquals(CACHE_ID, ctx.getCacheId());
    InOrder order = inOrder(client);
    order.verify(client).getCapabilitiesStatement();
    order.verify(client).freeze();
    order.verify(client).cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any());
    order.verify(client, times(2)).search(any(), any());
    verify(client, times(1)).getCapabilitiesStatement();
  }

  /** the record is used whatever its age, but only until the server can be asked */
  @Test
  void expiredRecord_isUsedUntilTheServerIsContacted() throws IOException {
    record();
    expireRecord();
    assertNull(cache().getCapabilityStatement(ADDRESS), "it has expired");
    ITerminologyClientN client = client();
    when(client.getTerminologyCapabilities()).thenAnswer(inv -> capabilities("http://snomed.info/sct"));
    TerminologyClientContext ctx = context(client, true);

    assertFalse(ctx.isConnected());
    assertTrue(ctx.supportsSystem("http://loinc.org"));

    search(ctx, client);

    assertTrue(ctx.supportsSystem("http://snomed.info/sct"));
    assertFalse(ctx.supportsSystem("http://loinc.org"));
  }

  @Test
  void optionOff_contactsTheServerWhateverIsRecorded() throws IOException {
    record();
    ITerminologyClientN client = client();

    assertTrue(context(client, false).isConnected());
    verify(client).getCapabilitiesStatement();
  }

  @Test
  void optionOff_doesNotRecordTheCapabilityStatement() throws IOException {
    context(client(), false);

    assertNull(cache().getRecordedCapabilityStatement(ADDRESS));
  }

  @Test
  void serverUnavailable_failsTheRequestAndTheNextOneTriesAgain() throws IOException {
    record();
    ITerminologyClientN client = client();
    when(client.getCapabilitiesStatement()).thenThrow(new FHIRException("no answer")).thenAnswer(inv -> statement(true));
    TerminologyClientContext ctx = context(client, true);

    assertThrows(FHIRException.class, () -> search(ctx, client));
    assertFalse(ctx.isConnected());
    verify(client, never()).search(any(), any());

    assertEquals("answer", search(ctx, client));
    assertTrue(ctx.isConnected());
  }

  @Test
  void serverNoLongerApproved_isNotUsed() throws IOException {
    record();
    ITerminologyClientN client = client();
    when(client.getCapabilitiesStatement()).thenAnswer(inv -> statement(false));
    TerminologyClientContext ctx = context(client, true);

    assertThrows(TerminologyClientContext.ServerNotApprovedException.class, () -> search(ctx, client));
    verify(client, never()).search(any(), any());
  }

  /** the test version was recorded, but it's what the server says now that counts */
  @Test
  void serverThatNoLongerSaysItsTestVersion_isNotUsed() throws IOException {
    record();
    ITerminologyClientN client = client();
    CapabilityStatement noVersion = statement(false);
    noVersion.addExtension(feature(ExtensionDefinitions.FEATURE_TX_CS_PARAMS, "true"));
    when(client.getCapabilitiesStatement()).thenReturn(noVersion);
    TerminologyClientContext ctx = context(client, true);

    Exception e = assertThrows(TerminologyClientContext.ServerNotApprovedException.class, () -> search(ctx, client));
    assertTrue(e.getMessage().contains("does not pass the required tests"), e.getMessage());
    verify(client, never()).search(any(), any());
  }

  @Test
  void whenOnlySomeOfTheMetadataCanBeFetched_theRecordIsStillUsed() throws IOException {
    record();
    expireRecord();
    ITerminologyClientN client = client();
    when(client.getTerminologyCapabilities()).thenThrow(new FHIRException("no answer")).thenAnswer(inv -> capabilities("http://snomed.info/sct"));
    TerminologyClientContext ctx = context(client, true);

    assertThrows(TerminologyClientContext.ServerNotConnectedException.class, () -> search(ctx, client));
    assertFalse(ctx.isConnected());
    assertTrue(ctx.supportsSystem("http://loinc.org"));

    search(ctx, client);
    assertTrue(ctx.supportsSystem("http://snomed.info/sct"));
  }

  @Test
  @Timeout(30)
  void whileConnecting_otherThreadsUseTheRecord() throws Exception {
    record();
    expireRecord();
    ITerminologyClientN client = client();
    CountDownLatch fetching = new CountDownLatch(1);
    CountDownLatch answer = new CountDownLatch(1);
    when(client.getTerminologyCapabilities()).thenAnswer(inv -> {
      fetching.countDown();
      answer.await();
      return capabilities("http://snomed.info/sct");
    });
    TerminologyClientContext ctx = context(client, true);
    ExecutorService threads = Executors.newSingleThreadExecutor();
    try {
      Future<String> request = threads.submit(() -> search(ctx, client));
      fetching.await();
      assertTrue(ctx.supportsSystem("http://loinc.org"));
      answer.countDown();
      assertEquals("answer", request.get());
    } finally {
      answer.countDown();
      threads.shutdownNow();
    }
    assertFalse(ctx.supportsSystem("http://loinc.org"));
  }

  @Test
  @Timeout(30)
  void manyThreadsMakingTheFirstRequest_connectOnce() throws Exception {
    record();
    ITerminologyClientN client = client();
    TerminologyClientContext ctx = context(client, true);
    int count = 8;
    CyclicBarrier together = new CyclicBarrier(count);
    ExecutorService threads = Executors.newFixedThreadPool(count);
    try {
      List<Future<String>> requests = new ArrayList<>();
      for (int i = 0; i < count; i++) {
        requests.add(threads.submit(() -> {
          together.await();
          return search(ctx, client);
        }));
      }
      for (Future<String> request : requests) {
        assertEquals("answer", request.get());
      }
    } finally {
      threads.shutdownNow();
    }
    verify(client, times(1)).getCapabilitiesStatement();
    verify(client, times(1)).cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any());
    verify(client, times(count)).search(any(), any());
  }

  @Test
  @Timeout(30)
  void shutDownWhileConnecting_endsTheCacheThatWasStarted() throws Exception {
    record();
    ITerminologyClientN client = client();
    CountDownLatch starting = new CountDownLatch(1);
    CountDownLatch answer = new CountDownLatch(1);
    when(client.cacheControl(eq(ITerminologyClientN.CacheControlMode.START_CACHE), any())).thenAnswer(inv -> {
      starting.countDown();
      answer.await();
      return cacheStarted();
    });
    TerminologyClientContext ctx = context(client, true);
    ExecutorService threads = Executors.newSingleThreadExecutor();
    try {
      Future<String> request = threads.submit(() -> search(ctx, client));
      starting.await();
      ctx.shutdown();
      answer.countDown();
      request.get();
    } finally {
      answer.countDown();
      threads.shutdownNow();
    }
    verify(client).cacheControl(eq(ITerminologyClientN.CacheControlMode.END_CACHE), any());
  }

  @Test
  void recordOfAnotherType_contactsTheServer() throws IOException {
    record();
    String id = cache().getServerId(ADDRESS);
    FileUtilities.stringToFile("{\"resourceType\":\"Basic\"}", ManagedFileAccess.file(Utilities.path(folder.toString(), ".capabilityStatement." + id + ".cache")));
    expireRecord();
    ITerminologyClientN client = client();

    assertTrue(context(client, true).isConnected());
    verify(client).getCapabilitiesStatement();
  }

  @Test
  void shutDownBeforeARequest_doesNotContactTheServer() throws IOException {
    record();
    ITerminologyClientN client = client();
    context(client, true).shutdown();

    verify(client, never()).getCapabilitiesStatement();
    verify(client, never()).cacheControl(any(), any());
  }

  @Test
  void unreadableRecord_contactsTheServer() throws IOException {
    record();
    File statement = ManagedFileAccess.file(Utilities.path(folder.toString(), ".capabilityStatement." + cache().getServerId(ADDRESS) + ".cache"));
    assertTrue(statement.exists());
    FileUtilities.stringToFile("{ not json", statement);
    assertTrue(statement.setLastModified(System.currentTimeMillis() - 10L * 24 * 60 * 60 * 1000));
    ITerminologyClientN client = client();

    assertTrue(context(client, true).isConnected());
    verify(client).getCapabilitiesStatement();
  }

  @Test
  void theManagerPassesTheOptionOn() throws IOException {
    record();
    ITerminologyClientN client = client();
    TerminologyClientManager manager = new TerminologyClientManager(TestingUtilities.getSharedWorkerContext().getModelContext(), null, mock(ILoggingService.class));
    assertFalse(manager.isUseRecordedMetadata(), "off by default");
    manager.setCache(cache());
    manager.setUseRecordedMetadata(true);

    assertFalse(manager.setMasterClient(client, null).isConnected());
    verify(client, never()).getCapabilitiesStatement();
  }
}
