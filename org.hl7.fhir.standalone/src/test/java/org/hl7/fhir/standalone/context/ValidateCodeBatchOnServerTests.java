package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.OperationOutcome;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.client.EFhirClientException;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.client.TerminologyClientR6;
import org.hl7.fhir.services.terminology.CodingValidationRequest;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * How a batch of codes is validated against a value set on the server: the value set, and what it depends on, is
 * sent with the batch, or named by url when the server holds it, as it is for one code. The server is a mock with a
 * cache: it only knows the value sets it has been sent, and says so for the others.
 */
class ValidateCodeBatchOnServerTests {

  private static final long WAIT = 10;
  private static final String VS_URL = "http://example.org/fhir/ValueSet/remote";
  /** a code system only the server knows */
  private static final String SYSTEM = "http://example.org/fhir/CodeSystem/remote";

  @TempDir
  Path folder;
  private SimpleWorkerContext context;
  private ITerminologyClientN server;
  private ExecutorService threads;
  /** without the local check: with it, a code that the context can't check itself goes to the server on its own */
  private final ValidationOptions options = new ValidationOptions(FhirPublication.R5).withNoClient();
  /** the urls of the value sets the server holds */
  private final Set<String> held = Collections.synchronizedSet(new HashSet<>());
  /** the batches the server was sent */
  private final List<Parameters> batches = Collections.synchronizedList(new ArrayList<>());

  /** how many caches the server has started: each has its own id */
  private final AtomicInteger caches = new AtomicInteger();

  @BeforeEach
  void setup() throws Exception {
    TerminologyClientContext.setAllowNonConformantServers(true);
    TerminologyClientContext.setCanUseCacheId(true);
    context = new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
    context.initTxCache(folder.toString());
    server = mock(ITerminologyClientN.class);
    when(server.getAddress()).thenReturn("http://tx.example.org/r6");
    CapabilityStatement cs = new CapabilityStatement();
    cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion("test"));
    cs.addRest().addOperation().setName("cache-control");
    when(server.getCapabilitiesStatement()).thenReturn(cs);
    when(server.getCapabilitiesStatementQuick()).thenReturn(cs);
    TerminologyCapabilities tcaps = new TerminologyCapabilities();
    tcaps.addCodeSystem().setUri(SYSTEM);
    when(server.getTerminologyCapabilities()).thenReturn(tcaps);
    when(server.cacheControl(any(), any())).thenAnswer(inv -> {
      Parameters cacheId = new Parameters();
      cacheId.addParameter("cache-id", "c" + caches.incrementAndGet());
      return cacheId;
    });
    when(server.batchValidateVS(any())).thenAnswer(inv -> answerBatch(inv.getArgument(0)));
    when(server.validateVS(any())).thenAnswer(inv -> answer(hasValueSet(inv.getArgument(0))));
    context.connectToTSServer(new TerminologyClientR6.TerminologyClientR6Factory(), server, null);
    threads = Executors.newFixedThreadPool(2);
  }

  @AfterEach
  void teardown() {
    threads.shutdownNow();
    TerminologyClientContext.setCanUseCacheId(false);
    TerminologyClientContext.setAllowNonConformantServers(false);
  }

  // ---- the server ---------------------------------------------------------------------------------------------

  /** whether the server has the value set the request is about: the request has it, or an earlier one had */
  private boolean hasValueSet(Parameters pin) {
    ValueSet vs = valueSetIn(pin);
    if (vs == null) {
      return held.contains(pin.getParameterValue("url").primitiveValue());
    }
    if (vs.hasUrl()) {
      held.add(vs.getUrl());
    }
    return true;
  }

  private Parameters answerBatch(Parameters pin) {
    batches.add(pin);
    boolean ok = hasValueSet(pin);
    Parameters res = new Parameters();
    for (int i = 0; i < pin.getParameters("validation").size(); i++) {
      res.addParameter().setName("validation").setResource(answer(ok));
    }
    return res;
  }

  private static Parameters answer(boolean ok) {
    Parameters p = new Parameters();
    p.addParameter("result", ok);
    if (!ok) {
      p.addParameter("message", "A definition for the value set could not be found");
    }
    return p;
  }

  private static EFhirClientException cacheGone() {
    OperationOutcome oo = new OperationOutcome();
    oo.addIssue().setSeverity(OperationOutcome.IssueSeverity.ERROR).setCode(OperationOutcome.IssueType.NOTFOUND).getDetails()
      .addCoding().setSystem("http://hl7.org/fhir/tools/CodeSystem/tx-issue-type").setCode("cache-id-unknown");
    return new EFhirClientException(404, "The cache 'c1' was dropped", oo);
  }

  // ---- the requests -------------------------------------------------------------------------------------------

  private static ValueSet valueSet(String url) {
    ValueSet vs = new ValueSet();
    vs.setUrl(url);
    vs.setVersion("1");
    vs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(SYSTEM);
    return vs;
  }

  /** validates the codes in one batch, and checks that the server had the value set for every one of them */
  private void validate(ValidationOptions options, ValueSet vs, String... codes) {
    List<CodingValidationRequest> requests = new ArrayList<>();
    for (String code : codes) {
      requests.add(new CodingValidationRequest(new Coding(SYSTEM, code, null)));
    }
    context.validateCodeBatch(options, requests, vs);
    for (CodingValidationRequest r : requests) {
      assertTrue(r.getResult().isOk(), r.getCoding().getCode() + ": " + r.getResult().getMessage());
    }
  }

  private static ValueSet valueSetIn(Parameters pin) {
    List<ParametersParameterComponent> list = pin.getParameters("valueSet");
    return list.isEmpty() ? null : (ValueSet) list.get(0).getResource();
  }

  private static List<Parameters> validations(Parameters batch) {
    List<Parameters> res = new ArrayList<>();
    for (ParametersParameterComponent p : batch.getParameters("validation")) {
      res.add((Parameters) p.getResource());
    }
    return res;
  }

  private static void assertSentInFull(Parameters batch, ValueSet vs) {
    assertEquals(vs.getUrl(), valueSetIn(batch).getUrl());
    assertFalse(batch.hasParameter("url"));
    for (Parameters v : validations(batch)) {
      assertFalse(v.hasParameter("valueSetVersion"));
    }
  }

  /** the url once, for all the validations. The version on each: servers don't apply it from the top level */
  private static void assertSentByUrl(Parameters batch, ValueSet vs, int count) {
    assertTrue(batch.getParameters("valueSet").isEmpty());
    assertEquals(vs.getUrl(), batch.getParameterValue("url").primitiveValue());
    assertFalse(batch.hasParameter("valueSetVersion"));
    assertEquals(count, validations(batch).size());
    for (Parameters v : validations(batch)) {
      assertEquals(1, v.getParameters("valueSetVersion").size());
      assertEquals(vs.getVersion(), v.getParameterValue("valueSetVersion").primitiveValue());
      assertTrue(v.hasParameter("coding"));
    }
  }

  // ---- the tests ----------------------------------------------------------------------------------------------

  @Test
  void theFirstBatchSendsTheValueSetAndTheNextNamesIt() {
    ValueSet vs = valueSet(VS_URL);
    validate(options, vs, "a", "b");
    validate(options, vs, "c", "d");

    assertEquals(2, batches.size());
    assertSentInFull(batches.get(0), vs);
    assertSentByUrl(batches.get(1), vs, 2);
  }

  /**
   * A batch that needs a value set another thread is still uploading waits until the server has it. Before, it named
   * the value set by url at once, was told that there's no such value set, and that was cached as the codes' answer
   */
  @Test
  void aBatchWaitsForTheValueSetAnotherThreadIsUploading() throws Exception {
    ValueSet vs = valueSet(VS_URL);
    CountDownLatch uploading = new CountDownLatch(1);
    CountDownLatch answered = new CountDownLatch(1);
    doAnswer(inv -> {
      uploading.countDown();
      assertTrue(answered.await(WAIT, TimeUnit.SECONDS));
      return answer(hasValueSet(inv.getArgument(0)));
    }).when(server).validateVS(any());
    Future<ValidationResult> upload = threads.submit(() -> context.validateCode(options, new Coding(SYSTEM, "a", null), vs));
    assertTrue(uploading.await(WAIT, TimeUnit.SECONDS));
    Future<?> batch = threads.submit(() -> validate(options, vs, "b", "c"));

    assertThrows(TimeoutException.class, () -> batch.get(500, TimeUnit.MILLISECONDS));
    assertTrue(batches.isEmpty());
    answered.countDown();
    batch.get(WAIT, TimeUnit.SECONDS);
    assertTrue(upload.get(WAIT, TimeUnit.SECONDS).isOk());
    assertEquals(1, batches.size());
    assertSentByUrl(batches.get(0), vs, 2);
  }

  @Test
  void aBatchThatFindsTheCacheGoneSendsTheValueSetToTheNewOne() {
    ValueSet vs = valueSet(VS_URL);
    validate(options, vs, "a", "b");
    doAnswer(inv -> {
      batches.add(inv.getArgument(0));
      held.clear();
      throw cacheGone();
    }).doAnswer(inv -> answerBatch(inv.getArgument(0))).when(server).batchValidateVS(any());
    validate(options, vs, "c", "d");

    assertEquals(3, batches.size());
    assertSentByUrl(batches.get(1), vs, 2);
    assertEquals("c2", context.getTxClientManager().getMaster().getCacheId());
    // made again from the start: nothing is left of the version the first attempt added
    assertSentInFull(batches.get(2), vs);
  }

  /** nothing to name it by, so it's sent every time. Before, the batch went with an empty url */
  @Test
  void aValueSetWithNoUrlIsAlwaysSent() {
    ValueSet vs = valueSet(null);
    validate(options, vs, "a", "b");
    validate(options, vs, "c", "d");

    assertEquals(2, batches.size());
    for (Parameters batch : batches) {
      assertSentInFull(batch, vs);
    }
  }

  @Test
  void aValueSetTheOptionsSayToSendByUrlIsNeverSent() {
    ValueSet vs = valueSet(VS_URL);
    held.add(VS_URL);
    validate(options.withVsAsUrl(), vs, "a", "b");

    assertEquals(1, batches.size());
    assertTrue(batches.get(0).getParameters("valueSet").isEmpty());
    assertEquals(VS_URL, batches.get(0).getParameterValue("url").primitiveValue());
  }

  /**
   * A value set the options say to send by url goes with its version only when the server's cache holds it, and that
   * is decided when the request is made. A request that had the version while the cache was there doesn't keep it when
   * it is made again for a new cache, which doesn't have the value set. Before, the version was decided when the
   * request was built, from what the cache held then
   */
  @Test
  void aValueSetSentByUrlHasItsVersionOnlyWhileTheCacheHoldsIt() {
    ValueSet vs = valueSet(VS_URL);
    held.add(VS_URL); // the server knows it anyway
    validate(options.withVsAsUrl(), vs, "a", "b");
    validate(options, vs, "c", "d");
    validate(options.withVsAsUrl(), vs, "e", "f");
    doAnswer(inv -> {
      batches.add(inv.getArgument(0));
      throw cacheGone();
    }).doAnswer(inv -> answerBatch(inv.getArgument(0))).when(server).batchValidateVS(any());
    validate(options.withVsAsUrl(), vs, "g", "h");

    assertEquals(5, batches.size());
    assertNamedWithoutVersion(batches.get(0));
    assertSentInFull(batches.get(1), vs);
    assertSentByUrl(batches.get(2), vs, 2);
    assertSentByUrl(batches.get(3), vs, 2);
    assertEquals("c2", context.getTxClientManager().getMaster().getCacheId());
    assertNamedWithoutVersion(batches.get(4));
  }

  private static void assertNamedWithoutVersion(Parameters batch) {
    assertTrue(batch.getParameters("valueSet").isEmpty());
    assertEquals(VS_URL, batch.getParameterValue("url").primitiveValue());
    assertFalse(batch.hasParameter("valueSetVersion"));
    for (Parameters v : validations(batch)) {
      assertFalse(v.hasParameter("valueSetVersion"));
    }
  }

  /**
   * What the value set depends on goes with it, once, at the top level: here a supplement to the version of the code
   * system that the expansion parameters fix. The expansion parameters are on each validation, where servers read them
   */
  @Test
  void whatTheValueSetDependsOnIsSentOnceAndTheExpansionParametersWithEachCode() {
    CodeSystem supp = new CodeSystem();
    supp.setUrl("http://example.org/fhir/CodeSystem/supplement");
    supp.setVersion("1");
    supp.setStatus(Enumerations.PublicationStatus.ACTIVE);
    supp.setContent(Enumerations.CodeSystemContentMode.SUPPLEMENT);
    supp.setSupplements(SYSTEM + "|2");
    context.cacheResource(supp);
    Parameters exp = new Parameters();
    exp.addParameter("system-version", new UriType(SYSTEM + "|2"));
    context.setExpansionParameters(exp);
    validate(options, valueSet(VS_URL), "a", "b");
    validate(options, valueSet(VS_URL), "c", "d");

    assertEquals(2, batches.size());
    List<ParametersParameterComponent> sent = batches.get(0).getParameters("tx-resource");
    assertEquals(1, sent.size());
    assertEquals(supp.getUrl(), ((CodeSystem) sent.get(0).getResource()).getUrl());
    assertTrue(batches.get(1).getParameters("tx-resource").isEmpty());
    for (Parameters batch : batches) {
      assertFalse(batch.hasParameter("system-version"));
      for (Parameters v : validations(batch)) {
        assertEquals(SYSTEM + "|2", v.getParameterValue("system-version").primitiveValue());
      }
    }
  }

  /** with no value set, the codes are checked against their code system, and its supplements are needed for that too */
  @Test
  void withNoValueSetTheSupplementsAreSentOnce() {
    when(server.batchValidateCS(any())).thenAnswer(inv -> answerBatchCS(inv.getArgument(0)));
    CodeSystem supp = new CodeSystem();
    supp.setUrl("http://example.org/fhir/CodeSystem/supplement");
    supp.setVersion("1");
    supp.setStatus(Enumerations.PublicationStatus.ACTIVE);
    supp.setContent(Enumerations.CodeSystemContentMode.SUPPLEMENT);
    supp.setSupplements(SYSTEM);
    context.cacheResource(supp);
    validate(options, null, "a", "b");
    validate(options, null, "c", "d");

    assertEquals(2, batches.size());
    List<ParametersParameterComponent> sent = batches.get(0).getParameters("tx-resource");
    assertEquals(1, sent.size());
    assertEquals(supp.getUrl(), ((CodeSystem) sent.get(0).getResource()).getUrl());
    assertEquals(2, validations(batches.get(0)).size());
    assertTrue(batches.get(1).getParameters("tx-resource").isEmpty(), "the server has it now");
    assertEquals(2, validations(batches.get(1)).size());
  }

  private Parameters answerBatchCS(Parameters pin) {
    batches.add(pin);
    Parameters res = new Parameters();
    for (int i = 0; i < pin.getParameters("validation").size(); i++) {
      res.addParameter().setName("validation").setResource(answer(true));
    }
    return res;
  }
}
