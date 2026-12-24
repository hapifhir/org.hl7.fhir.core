package org.hl7.fhir.services.client;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.IntegerType;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.utilities.FHIRBaseToolingClient;
import org.hl7.fhir.utilities.http.HTTPHeader;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The R6 FHIRToolingClient as the terminology clients use it: set up, frozen, and then shared by several threads.
 * The network is replaced by a client that records what would have been sent. (The R5 copy of these tests is in
 * org.hl7.fhir.r5)
 */
class FHIRToolingClientThreadTests {

  private static final String ADDRESS = "http://tx.example.org/r6";
  private static final String USER_AGENT = "fhir/test";
  private static final HTTPHeader HEADER = new HTTPHeader("X-Test", "one");
  private static final int THREADS = 8;
  private static final int REQUESTS = 50;
  private static final IModelContext CONTEXT = ModelContext.fullCoreContext();

  /** What would have been sent */
  private static class Sent {
    final URI uri;
    final String format;
    final List<HTTPHeader> headers = new ArrayList<>();
    final byte[] body;

    Sent(URI uri, String format, Iterable<HTTPHeader> headers, byte[] body) {
      this.uri = uri;
      this.format = format;
      headers.forEach(this.headers::add);
      this.body = body;
    }

    List<String> values(String name) {
      List<String> list = new ArrayList<>();
      for (HTTPHeader h : headers) {
        if (h.getName().equalsIgnoreCase(name)) {
          list.add(h.getValue());
        }
      }
      return list;
    }
  }

  /** A network client that records each request and answers it, without a network */
  private static class RecordingClient extends Client {
    RecordingClient() {
      super(CONTEXT);
    }

    final List<Sent> sent = Collections.synchronizedList(new ArrayList<>());
    /** when set, the server won't give its metadata as JSON (415), only as XML */
    volatile boolean metadataOnlyAsXml;
    /** when set, the server won't give its metadata in any format (415) */
    volatile boolean noMetadata;
    /** when set, the server can't be reached */
    volatile boolean unreachable;
    /** whether something has been posted in each format */
    volatile boolean postedJson;
    volatile boolean postedXml;

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Resource> ResourceRequest<T> issueGetResourceRequest(URI uri, String format, Iterable<HTTPHeader> headers, String message, long timeout) throws IOException {
      sent.add(new Sent(uri, format, headers, null));
      Resource answer;
      if (uri.toString().contains("metadata")) {
        if (unreachable) {
          throw new IOException("the server can't be reached");
        }
        if (noMetadata || (metadataOnlyAsXml && format.contains("json"))) {
          throw new EFhirClientException(415, "the server won't answer in " + format);
        }
        answer = uri.toString().contains("mode=terminology") ? new TerminologyCapabilities(CONTEXT) : new CapabilityStatement(CONTEXT);
      } else {
        answer = new Parameters(CONTEXT);
      }
      return (ResourceRequest<T>) new ResourceRequest<>(answer, 200, null);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Resource> ResourceRequest<T> issuePostRequest(URI uri, byte[] payload, String format, Iterable<HTTPHeader> headers, String message, long timeout) throws IOException {
      sent.add(new Sent(uri, format, headers, payload));
      if (format.contains("json")) {
        postedJson = true;
      } else {
        postedXml = true;
      }
      Resource answer = uri.toString().contains("$expand") ? new ValueSet(CONTEXT) : new Parameters(CONTEXT);
      return (ResourceRequest<T>) new ResourceRequest<>(answer, 200, null);
    }

    List<Sent> metadataRequests() {
      synchronized (sent) {
        return sent.stream().filter(s -> s.uri.toString().contains("metadata")).toList();
      }
    }
  }

  private static FHIRToolingClient makeClient(RecordingClient network) throws URISyntaxException {
    FHIRToolingClient client = new FHIRToolingClient(ADDRESS, USER_AGENT, CONTEXT);
    client.setClient(network);
    client.setClientHeaders(List.of(HEADER));
    return client;
  }

  /** has a Coding, so it is sent as a POST */
  private static Parameters validateCodeParameters() {
    Parameters p = new Parameters(CONTEXT);
    p.addParameter().setName("url").setValue(new UriType(CONTEXT, "http://example.org/vs"));
    p.addParameter().setName("coding").setValue(new Coding(CONTEXT, "http://example.org/cs", "a", "A"));
    return p;
  }

  private static boolean looksLikeJson(byte[] body) {
    String s = new String(body, StandardCharsets.UTF_8).trim();
    return s.startsWith("{");
  }

  /**
   * Several threads use one frozen client while the server's cache id is replaced over and over, and while another
   * thread keeps fetching the metadata of a server that only gives it as XML. A frozen client refuses that rather
   * than change its format under the other threads. Every request is complete, in the client's format, and its body
   * is in the format its headers say it is
   */
  @Test
  void requestsFromSeveralThreadsAreWellFormed() throws Exception {
    RecordingClient network = new RecordingClient();
    network.metadataOnlyAsXml = true;
    FHIRToolingClient client = makeClient(network);
    client.freeze();

    Parameters shared = validateCodeParameters();
    Parameters original = shared.copy(Base.COPY_NOTHING);
    ValueSet vs = new ValueSet(CONTEXT).setUrl("http://example.org/vs");
    ValueSet vsOriginal = vs.copy(Base.COPY_NOTHING);
    Parameters expParams = new Parameters(CONTEXT);
    expParams.addParameter().setName("count").setValue(new IntegerType(10));
    Parameters expOriginal = expParams.copy(Base.COPY_NOTHING);

    AtomicBoolean done = new AtomicBoolean();
    ExecutorService pool = Executors.newFixedThreadPool(THREADS + 2);
    try {
      CyclicBarrier start = new CyclicBarrier(THREADS + 2);
      List<Future<?>> work = new ArrayList<>();
      for (int t = 0; t < THREADS; t++) {
        final int thread = t;
        work.add(pool.submit(() -> {
          start.await();
          for (int i = 0; i < REQUESTS; i++) {
            if ((i + thread) % 2 == 0) {
              assertNotNull(client.operateType(ValueSet.class, "validate-code", shared));
            } else {
              assertNotNull(client.expandValueset(vs, expParams));
            }
          }
          return null;
        }));
      }
      Future<?> cacheIds = pool.submit(() -> {
        start.await();
        int i = 0;
        while (!done.get()) {
          client.setCacheId(i % 3 == 0 ? null : "cache-" + (i % 3));
          i++;
        }
        return null;
      });
      Future<?> metadata = pool.submit(() -> {
        start.await();
        while (!done.get()) {
          FHIRException e = assertThrows(FHIRException.class, client::getCapabilitiesStatement);
          assertTrue(e.getMessage().contains("only answers in"), e.getMessage());
        }
        return null;
      });
      for (Future<?> f : work) {
        f.get(60, TimeUnit.SECONDS);
      }
      done.set(true);
      cacheIds.get(10, TimeUnit.SECONDS);
      metadata.get(10, TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }

    List<Sent> operations;
    synchronized (network.sent) {
      operations = network.sent.stream().filter(s -> s.body != null).toList();
    }
    assertEquals(THREADS * REQUESTS, operations.size());
    for (Sent s : operations) {
      assertTrue(s.format.startsWith(ResourceFormat.RESOURCE_JSON.getHeader()), "a frozen client's format doesn't change: " + s.format);
      assertEquals(s.format.contains("json"), looksLikeJson(s.body), "the body is in the format the request says");
      assertEquals(List.of(USER_AGENT), s.values("User-Agent"));
      assertEquals(List.of("one"), s.values("X-Test"));
      List<String> cid = s.values(FHIRBaseToolingClient.CACHE_ID_HEADER);
      assertTrue(cid.isEmpty() || (cid.size() == 1 && Set.of("cache-1", "cache-2").contains(cid.get(0))), "cache id: " + cid);
    }
    assertTrue(network.metadataRequests().stream().anyMatch(s -> s.format.contains("xml")), "the metadata was asked for as XML");

    assertTrue(shared.equalsDeep(original), "the caller's parameters are not changed");
    assertTrue(vs.equalsDeep(vsOriginal), "the caller's value set is not changed");
    assertTrue(expParams.equalsDeep(expOriginal), "the caller's expansion parameters are not changed");
  }

  @Test
  void theMetadataIsFetchedInTheOtherFormatWhenThePreferredOneFails() throws Exception {
    RecordingClient network = new RecordingClient();
    network.metadataOnlyAsXml = true;
    FHIRToolingClient client = makeClient(network);

    assertNotNull(client.getTerminologyCapabilities());
    List<Sent> requests = network.metadataRequests();
    assertEquals(2, requests.size());
    assertTrue(requests.get(0).format.startsWith(ResourceFormat.RESOURCE_JSON.getHeader()), requests.get(0).format);
    assertTrue(requests.get(1).format.startsWith(ResourceFormat.RESOURCE_XML.getHeader()), "the second attempt asks for XML: " + requests.get(1).format);
    assertEquals(ResourceFormat.RESOURCE_XML.getHeader(), client.getPreferredResourceFormat(), "a client that isn't frozen switches to the format that worked");
  }

  /**
   * A frozen client is shared, so it can't change its format: if the server only gives its metadata in another
   * format, the fetch fails, saying so, and the client goes on using its own format. (A terminology client context
   * fetches the metadata before it freezes the client, so it doesn't get here)
   */
  @Test
  void aFrozenClientFailsWhenTheMetadataIsOnlyAvailableInAnotherFormat() throws Exception {
    RecordingClient network = new RecordingClient();
    network.metadataOnlyAsXml = true;
    FHIRToolingClient client = makeClient(network);
    client.freeze();

    FHIRException e = assertThrows(FHIRException.class, client::getCapabilitiesStatement);
    assertTrue(e.getMessage().contains("only answers in " + ResourceFormat.RESOURCE_XML.getHeader()), e.getMessage());
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), client.getPreferredResourceFormat());
    client.operateType(CodeSystem.class, "validate-code", validateCodeParameters());
    Sent last = network.sent.get(network.sent.size() - 1);
    assertTrue(last.format.startsWith(ResourceFormat.RESOURCE_JSON.getHeader()), last.format);
    assertTrue(looksLikeJson(last.body));
  }

  @Test
  void metadataThatCantBeFetchedInAnyFormatFails() throws Exception {
    RecordingClient network = new RecordingClient();
    network.noMetadata = true;
    FHIRToolingClient client = makeClient(network);

    assertThrows(FHIRException.class, client::getCapabilitiesStatement);
    List<Sent> requests = network.metadataRequests();
    assertEquals(2, requests.size(), "each format is tried once");
    assertTrue(requests.get(0).format.contains("json"));
    assertTrue(requests.get(1).format.contains("xml"));
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), client.getPreferredResourceFormat());
  }

  @Test
  void theMetadataIsntAskedForInAnotherFormatWhenTheServerCantBeReached() throws Exception {
    RecordingClient network = new RecordingClient();
    network.unreachable = true;
    FHIRToolingClient client = makeClient(network);

    FHIRException e = assertThrows(FHIRException.class, client::getCapabilitiesStatement);
    assertInstanceOf(IOException.class, e.getCause());
    assertEquals(1, network.metadataRequests().size(), "the other format isn't tried");
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), client.getPreferredResourceFormat());
  }

  /**
   * Before a client is frozen, its format can change while other threads are using it. Each request reads the
   * format once, so its body and its headers still agree
   */
  @Test
  void eachRequestIsInOneFormatWhileAnUnfrozenClientsFormatChanges() throws Exception {
    RecordingClient network = new RecordingClient();
    FHIRToolingClient client = makeClient(network);
    Parameters shared = validateCodeParameters();

    int made = 0;
    AtomicBoolean done = new AtomicBoolean();
    ExecutorService pool = Executors.newFixedThreadPool(THREADS + 1);
    try {
      CyclicBarrier start = new CyclicBarrier(THREADS + 1);
      List<Future<Integer>> work = new ArrayList<>();
      for (int t = 0; t < THREADS; t++) {
        work.add(pool.submit(() -> {
          start.await();
          // on a busy machine, all the requests can be made before the thread that changes the format gets to run,
          // so carry on until both formats have been used
          long giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
          int count = 0;
          while (count < REQUESTS || (!(network.postedJson && network.postedXml) && System.nanoTime() < giveUp)) {
            assertNotNull(client.operateType(ValueSet.class, "validate-code", shared));
            count++;
          }
          return count;
        }));
      }
      Future<?> formats = pool.submit(() -> {
        start.await();
        int i = 0;
        while (!done.get()) {
          client.setPreferredResourceFormat(i % 2 == 0 ? ResourceFormat.RESOURCE_XML : ResourceFormat.RESOURCE_JSON);
          i++;
        }
        return null;
      });
      for (Future<Integer> f : work) {
        made += f.get(60, TimeUnit.SECONDS);
      }
      done.set(true);
      formats.get(10, TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }

    List<Sent> operations;
    synchronized (network.sent) {
      operations = network.sent.stream().filter(s -> s.body != null).toList();
    }
    assertEquals(made, operations.size());
    assertTrue(network.postedJson && network.postedXml,
      "precondition: the format changed while the requests were made");
    for (Sent s : operations) {
      assertEquals(s.format.contains("json"), looksLikeJson(s.body), "the body is in the format the request says: " + s.format);
    }
  }

  @Test
  void aFrozenClientRefusesTheToolingClientsOwnConfiguration() throws Exception {
    FHIRToolingClient client = makeClient(new RecordingClient());
    client.freeze();

    assertThrows(IllegalStateException.class, () -> client.setPreferredResourceFormat(ResourceFormat.RESOURCE_XML));
    assertThrows(IllegalStateException.class, () -> client.setClient(new RecordingClient()));
    assertThrows(IllegalStateException.class, () -> client.setTimeout(1000));
    assertThrows(IllegalStateException.class, () -> client.setMaximumRecordCount(10));
    assertThrows(IllegalStateException.class, () -> client.initialize("http://other.example.org/r6", CONTEXT));
    assertEquals(ADDRESS, client.getAddress(), "a refused change changes nothing");
    assertEquals(ResourceFormat.RESOURCE_JSON.getHeader(), client.getPreferredResourceFormat());
    assertEquals(-1, client.getMaximumRecordCount());

    assertDoesNotThrow(() -> client.setCacheId("cache-1"));
    assertDoesNotThrow(() -> client.setUserAgent("fhir/other"));
    assertDoesNotThrow(() -> client.setLogger(null));
    assertDoesNotThrow(() -> client.setTimeoutFactor(2));
  }
}
