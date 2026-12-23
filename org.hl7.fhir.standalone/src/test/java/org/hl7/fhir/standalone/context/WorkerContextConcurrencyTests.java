package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.CapabilityStatement;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.TerminologyCapabilities;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.services.client.ITerminologyClientN;
import org.hl7.fhir.services.client.TerminologyClientR6;
import org.hl7.fhir.services.terminology.ExpansionOptions;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.services.terminology.ValueSetExpansionOutcome;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyCache;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * One worker context used by many threads at once, for its terminology operations: the model is that start-up
 * (connecting, loading, setting the expansion parameters) is done first, on one thread, and then any number of
 * threads use it. A real context (a copy of the shared test context) with a real local cache in a temporary folder;
 * the terminology server is a mock that answers each request from what it was sent, and records it.
 */
class WorkerContextConcurrencyTests {

  private static final long WAIT = 10;
  private static final int THREADS = 16;
  private static final String SERVER = "http://tx.example.org/r6";
  private static final String VS_URL = "http://example.org/fhir/ValueSet/remote";
  private static final String VS_ID = "remote";
  /** a code system only the server knows */
  private static final String SYSTEM = "http://example.org/fhir/CodeSystem/remote";

  @TempDir
  Path folder;
  private SimpleWorkerContext context;
  private ITerminologyClientN server;
  private ExecutorService threads;

  @BeforeEach
  void setup() throws Exception {
    TerminologyClientContext.setAllowNonConformantServers(true);
    context = new SimpleWorkerContext(TestingUtilities.getSharedWorkerContext());
    context.initTxCache(folder.toString());
    server = mock(ITerminologyClientN.class);
    when(server.getAddress()).thenReturn(SERVER);
    CapabilityStatement cs = new CapabilityStatement();
    cs.setSoftware(new CapabilityStatement.CapabilityStatementSoftwareComponent().setVersion("test"));
    when(server.getCapabilitiesStatement()).thenReturn(cs);
    when(server.getCapabilitiesStatementQuick()).thenReturn(cs);
    TerminologyCapabilities tcaps = new TerminologyCapabilities();
    tcaps.addCodeSystem().setUri(SYSTEM);
    when(server.getTerminologyCapabilities()).thenReturn(tcaps);
    context.connectToTSServer(new TerminologyClientR6.TerminologyClientR6Factory(), server, null);
    threads = Executors.newFixedThreadPool(THREADS);
  }

  @AfterEach
  void teardown() {
    threads.shutdownNow();
    TerminologyClientContext.setAllowNonConformantServers(false);
  }

  private static <T> T get(Future<T> f) throws Exception {
    return f.get(WAIT, TimeUnit.SECONDS);
  }

  /** so that it isn't adopted later, by whichever thread composes the resource first, while others are using it */
  @Test
  void aResourceBuiltWithoutAModelContextHasOneOnceItIsLoaded() {
    CodeSystem cs = new CodeSystem();
    cs.setUrl("http://example.org/fhir/CodeSystem/built");
    cs.addConcept().setCode("a").addConcept().setCode("b");
    context.cacheResource(cs);
    assertTrue(cs.hasConsistentModelContext(context.getModelContext()));
  }

  /** a value set the server has: a new object each time it is read, as from the network */
  private static ValueSet remoteValueSet() {
    ValueSet vs = new ValueSet();
    vs.setId(VS_ID);
    vs.setUrl(VS_URL);
    vs.setVersion("1");
    vs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(SYSTEM);
    return vs;
  }

  /**
   * Threads that look up a value set only the server has, at once, all get the same one, and it is registered once.
   * Two of them fetch it from the server before either has registered it (the server holds the first until the
   * second arrives): the second leaves the first one's in the context and goes on with it. Before, it registered
   * its own too - a duplicate, which a context that doesn't allow them refuses with an exception
   */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void threadsThatLookUpTheSameValueSetOnTheServerAllGetTheOneRegistered(boolean allowDuplicates) throws Exception {
    context.setAllowLoadingDuplicates(allowDuplicates);
    Bundle bnd = new Bundle();
    bnd.addEntry().setResource(remoteValueSet());
    when(server.search(eq("ValueSet"), anyString())).thenReturn(bnd);
    AtomicInteger reads = new AtomicInteger();
    CountDownLatch two = new CountDownLatch(2);
    when(server.read("ValueSet", VS_ID)).thenAnswer(inv -> {
      reads.incrementAndGet();
      two.countDown();
      assertTrue(two.await(WAIT, TimeUnit.SECONDS), "a second thread never came to the server");
      return remoteValueSet();
    });

    List<Future<ValueSet>> found = new ArrayList<>();
    for (int i = 0; i < THREADS; i++) {
      found.add(threads.submit(() -> context.findTxResource(ValueSet.class, VS_URL, VersionResolutionRules.defaultRule())));
    }
    List<ValueSet> answers = new ArrayList<>();
    for (Future<ValueSet> f : found) {
      answers.add(get(f));
    }
    ValueSet registered = context.fetchResource(ValueSet.class, VS_URL);
    assertNotNull(registered);
    assertTrue(reads.get() >= 2, "two threads fetched it from the server");
    for (ValueSet vs : answers) {
      assertSame(registered, vs, "every thread has the one in the context");
    }
    assertEquals(1, context.fetchResourceVersions(ValueSet.class, VS_URL).size(), "registered once");
  }

  /**
   * Two contexts that share a cache with no folder: a value set that one has fetched, the other finds too. The cache
   * said it had it, but didn't keep it, so the other was told there is no such value set - as was another thread using
   * the same context, between when it was cached and when it was registered
   */
  @Test
  void aValueSetFetchedIntoAMemoryOnlyCacheIsFoundByTheOthersThatUseIt() throws Exception {
    context.initTxCache(new TerminologyCache(new Object(), null, context));
    SimpleWorkerContext other = new SimpleWorkerContext(context);
    Bundle bnd = new Bundle();
    bnd.addEntry().setResource(remoteValueSet());
    when(server.search(eq("ValueSet"), anyString())).thenReturn(bnd);
    when(server.read("ValueSet", VS_ID)).thenAnswer(inv -> remoteValueSet());

    ValueSet fetched = context.findTxResource(ValueSet.class, VS_URL, VersionResolutionRules.defaultRule());
    assertNotNull(fetched);
    ValueSet found = other.findTxResource(ValueSet.class, VS_URL, VersionResolutionRules.defaultRule());
    assertNotNull(found);
    assertEquals(VS_URL, found.getUrl());
    assertEquals(fetched.getWebPath(), found.getWebPath());
    assertTrue(fetched.isFrozen());
    assertTrue(found.isFrozen());
  }

  /** whether one code subsumes another is worked out again when the code system changes */
  @Test
  void subsumptionFollowsTheCodeSystem() {
    String url = "http://example.org/fhir/CodeSystem/hierarchy";
    ValidationOptions options = new ValidationOptions(FhirPublication.R5);
    Coding parent = new Coding(url, "parent", null);
    Coding child = new Coding(url, "child", null);
    context.setAllowLoadingDuplicates(true);
    CodeSystem nested = codeSystem(url);
    nested.addConcept().setCode("parent").addConcept().setCode("child");
    context.cacheResource(nested);
    assertEquals(Boolean.TRUE, context.subsumes(options, parent, child));

    CodeSystem flat = codeSystem(url);
    flat.addConcept().setCode("parent");
    flat.addConcept().setCode("child");
    context.dropResource(nested);
    context.cacheResource(flat);
    assertEquals(Boolean.FALSE, context.subsumes(options, parent, child));
  }

  private static CodeSystem codeSystem(String url) {
    CodeSystem cs = new CodeSystem();
    cs.setId("hierarchy");
    cs.setUrl(url);
    cs.setVersion("1");
    cs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    cs.setContent(Enumerations.CodeSystemContentMode.COMPLETE);
    return cs;
  }

  /** the cache's keys are made from the expansion parameters, so they can't be changed once they are set */
  @Test
  void expansionParametersAreFrozenOnceSet() {
    Parameters p = new Parameters();
    p.addParameter("activeOnly", true);
    context.setExpansionParameters(p);
    assertThrows(IllegalStateException.class, () -> p.addParameter("count", 1));

    Parameters copy = context.getExpansionParameters();
    copy.addParameter("count", 1);
    assertEquals(1, context.getExpansionParameters().getParameterList().size());
  }

  /** the expansion is frozen when it is cached, but not the code system it was made from, which it takes values from */
  @Test
  void anExpansionDoesNotFreezeTheCodeSystemItIsMadeFrom() {
    CodeSystem cs = codeSystem("http://example.org/fhir/CodeSystem/hierarchy");
    cs.addProperty().setCode("p").setType(CodeSystem.PropertyType.STRING);
    CodeSystem.ConceptDefinitionComponent c = cs.addConcept().setCode("a").setDisplay("A");
    c.addExtension("http://hl7.org/fhir/StructureDefinition/codesystem-label", new StringType("1."));
    c.addProperty().setCode("p").setValue(new StringType("v"));
    c.addDesignation().setLanguage("fr").setValue("Ah").setUse(new Coding("http://example.org/use", "u", null));
    context.cacheResource(cs);
    ValueSet vs = new ValueSet();
    vs.setUrl("http://example.org/fhir/ValueSet/hierarchy");
    vs.setStatus(Enumerations.PublicationStatus.ACTIVE);
    vs.getCompose().addInclude().setSystem(cs.getUrl());
    Parameters p = new Parameters();
    p.addParameter("includeDesignations", true);
    p.addParameter("property", "p");
    ValueSetExpansionOutcome res = context.expandVS(new ExpansionOptions(), vs, p, false);

    assertTrue(res.isOk(), res.getError());
    assertTrue(res.getValueset().isFrozen());
    ValueSet.ValueSetExpansionContainsComponent cc = res.getValueset().getExpansion().getContainsList().get(0);
    assertEquals(2, cc.getPropertyList().size());
    assertEquals(1, cc.getDesignationList().size());
    assertFalse(c.getExtension().get(0).getValue().isFrozen());
    assertFalse(c.getPropertyList().get(0).getValue().isFrozen());
    assertFalse(c.getDesignationList().get(0).getUse().isFrozen());
    assertFalse(p.getParameterList().get(0).getValue().isFrozen());
    assertFalse(vs.isFrozen());
  }

  /**
   * Many threads validate codes against a value set only the server can check, at once: each gets the answer to its
   * own question, and the server was sent each question as asked
   */
  @Test
  void threadsThatValidateCodesOnTheServerAtOnceEachGetTheirOwnAnswer() throws Exception {
    Map<String, Integer> asked = Collections.synchronizedMap(new HashMap<>());
    when(server.validateVS(any())).thenAnswer(inv -> answer(inv.getArgument(0), asked));
    when(server.validateCS(any())).thenAnswer(inv -> answer(inv.getArgument(0), asked));
    ValueSet vs = remoteValueSet();
    ValidationOptions options = new ValidationOptions(FhirPublication.R5);

    int codes = 10;
    int rounds = 5;
    List<Future<ValidationResult>> results = new ArrayList<>();
    List<String> questions = new ArrayList<>();
    for (int r = 0; r < rounds; r++) {
      for (int i = 0; i < codes; i++) {
        String code = "c" + i;
        questions.add(code);
        results.add(threads.submit(() -> context.validateCode(options, SYSTEM, null, code, null, vs)));
      }
    }
    for (int i = 0; i < results.size(); i++) {
      ValidationResult vr = get(results.get(i));
      String code = questions.get(i);
      assertTrue(vr.isOk(), code + ": " + vr.getMessage());
      assertEquals(code, vr.getCode(), "the answer to this thread's question");
      assertEquals("Display of " + code, vr.getDisplay(), "the answer to this thread's question");
    }
    for (int i = 0; i < codes; i++) {
      assertTrue(asked.getOrDefault("c" + i, 0) >= 1, "c" + i + " was asked");
    }
    assertEquals(codes, asked.size(), "nothing but the codes asked about: " + asked.keySet());
  }

  /** the server's answer to a $validate-code: the code it was asked about is valid, with a display made from it */
  private static Parameters answer(Parameters pin, Map<String, Integer> asked) {
    Coding coding = (Coding) pin.getParameterValue("coding");
    String code = coding != null ? coding.getCode() : ((CodeType) pin.getParameterValue("code")).getValue();
    asked.merge(code, 1, Integer::sum);
    Parameters p = new Parameters();
    p.addParameter("result", true);
    p.addParameter("system", new UriType(SYSTEM));
    p.addParameter("code", new CodeType(code));
    p.addParameter("display", "Display of " + code);
    return p;
  }

  /**
   * Supplements registered while other threads read them (as findTxResource registers what it fetches while other
   * threads build requests): the readers never see the resource manager half changed. Before, they read it without
   * the lock, and failed with a ConcurrentModificationException. A stress test: without the lock it fails most runs,
   * not every run
   */
  @Test
  void supplementsCanBeReadWhileOthersAreRegistered() throws Exception {
    int count = 500;
    CountDownLatch start = new CountDownLatch(1);
    AtomicBoolean done = new AtomicBoolean();
    Future<?> writer = threads.submit(() -> {
      start.await();
      try {
        for (int i = 0; i < count; i++) {
          CodeSystem supp = new CodeSystem();
          supp.setUrl("http://example.org/fhir/CodeSystem/supplement" + i);
          supp.setVersion("1");
          supp.setStatus(Enumerations.PublicationStatus.ACTIVE);
          supp.setContent(Enumerations.CodeSystemContentMode.SUPPLEMENT);
          supp.setSupplements(SYSTEM);
          context.cacheResource(supp);
        }
      } finally {
        done.set(true); // or the readers would never stop
      }
      return null;
    });
    List<Future<Integer>> readers = new ArrayList<>();
    for (int r = 0; r < THREADS - 1; r++) {
      readers.add(threads.submit(() -> {
        start.await();
        int seen = 0;
        while (!done.get()) {
          seen = Math.max(seen, context.fetchSupplementsFor(SYSTEM, null).size());
        }
        return seen;
      }));
    }
    start.countDown();
    get(writer);
    for (Future<Integer> f : readers) {
      get(f);
    }
    assertEquals(count, context.fetchSupplementsFor(SYSTEM, null).size());
  }

  /** as one that is cached is: what a caller can do with it doesn't depend on where it came from */
  @Test
  void anExpansionThatIsNotCachedIsFrozenToo() {
    ValueSet vs = new ValueSet(); // with no url, its own expansion is used
    vs.getExpansion().addContains().setSystem(SYSTEM).setCode("a");
    assertTrue(context.expandVS(vs, true, false).getValueset().isFrozen());
    assertFalse(vs.isFrozen());
  }
}
