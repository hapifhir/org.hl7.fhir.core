package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the context's lock is held for, and what it isn't: a set of things is added in one step, and no one waits for
 * someone else's resource to be loaded
 */
class ContextLockTests {

  private static final String SLOW = "http://example.org/CodeSystem/slow";
  private static final String OTHER = "http://example.org/CodeSystem/other";
  private static final long WAIT = 10;

  private SimpleWorkerContext context;
  private ExecutorService threads;
  private final CountDownLatch loading = new CountDownLatch(1);
  private final CountDownLatch carryOn = new CountDownLatch(1);

  @BeforeEach
  void setup() throws Exception {
    context = new SimpleWorkerContext.SimpleWorkerContextBuilder(ModelContext.fullCoreContext()).fromNothing();
    threads = Executors.newFixedThreadPool(4);
  }

  @AfterEach
  void teardown() {
    carryOn.countDown();
    threads.shutdownNow();
  }

  private CodeSystem codeSystem(String url) {
    CodeSystem cs = new CodeSystem(context.getModelContext());
    cs.setId(url.substring(url.lastIndexOf("/") + 1));
    cs.setUrl(url);
    cs.setVersion("1.0.0");
    cs.setContent(Enumerations.CodeSystemContentMode.COMPLETE);
    return cs;
  }

  /** registers a code system that, once it's being loaded, isn't finished until carryOn */
  private void registerSlow() {
    CodeSystem slow = codeSystem(SLOW);
    context.registerResourceFromPackage(new ManagerTestProxy(slow, () -> {
      loading.countDown();
      try {
        assertTrue(carryOn.await(WAIT * 2, TimeUnit.SECONDS));
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
      return slow;
    }), new PackageInformation("example.test", "1.0.0", "5.0.0", new Date()));
  }

  /** whatever asks for the slow resource, others can look things up, and add things, while it is loading */
  private void checkOthersDontWait(Callable<?> asksForTheSlowOne) throws Exception {
    registerSlow();
    context.cacheResource(codeSystem(OTHER));
    context.seal();
    Future<?> first = threads.submit(asksForTheSlowOne);
    assertTrue(loading.await(WAIT, TimeUnit.SECONDS));
    Future<?> second = threads.submit(() -> {
      assertNotNull(context.fetchResource(CodeSystem.class, OTHER, VersionResolutionRules.defaultRule()));
      assertNotNull(context.fetchResource(Resource.class, OTHER, VersionResolutionRules.defaultRule()));
      assertTrue(context.hasResourceVersion("CodeSystem", SLOW, "1.0.0")); // known, though not loaded
      context.cacheResource(codeSystem(OTHER + "2"));
      assertNotNull(context.fetchResource(CodeSystem.class, OTHER + "2", VersionResolutionRules.defaultRule()));
      return null;
    });
    second.get(WAIT, TimeUnit.SECONDS);
    assertFalse(first.isDone());
    carryOn.countDown();
    assertNotNull(first.get(WAIT, TimeUnit.SECONDS));
    assertTrue(context.fetchResource(CodeSystem.class, SLOW, VersionResolutionRules.defaultRule()).isFrozen());
  }

  @Test
  void noOneWaitsForAFetch() throws Exception {
    checkOthersDontWait(() -> context.fetchResource(CodeSystem.class, SLOW, VersionResolutionRules.defaultRule()));
  }

  @Test
  void noOneWaitsForAFetchByTypeName() throws Exception {
    checkOthersDontWait(() -> context.fetchResourceWithException("CodeSystem", SLOW, VersionResolutionRules.defaultRule()));
  }

  @Test
  void noOneWaitsForAList() throws Exception {
    checkOthersDontWait(() -> context.fetchResourcesByType(CodeSystem.class));
  }

  @Test
  void noOneWaitsForTheVersions() throws Exception {
    checkOthersDontWait(() -> context.fetchResourceVersions(CodeSystem.class, SLOW));
  }

  @Test
  void noOneWaitsForTheSupportInformation() throws Exception {
    checkOthersDontWait(() -> context.getTxSupportInfo(SLOW, null));
  }

  /** the first of a set to be registered is never there without the last */
  @Test
  void aSetIsSeenWhole() throws Exception {
    context.seal();
    int sets = 40;
    int size = 50;
    AtomicBoolean finished = new AtomicBoolean();
    List<Future<Integer>> readers = new ArrayList<>();
    for (int t = 0; t < 3; t++) {
      readers.add(threads.submit(() -> {
        int seen = 0;
        for (int s = 0; s < sets; s++) {
          String url = "http://example.org/CodeSystem/set-" + s + "-";
          while (context.fetchResource(CodeSystem.class, url + "0", VersionResolutionRules.defaultRule()) == null) {
            if (finished.get() && context.fetchResource(CodeSystem.class, url + "0", VersionResolutionRules.defaultRule()) == null) {
              return seen;
            }
          }
          assertNotNull(context.fetchResource(CodeSystem.class, url + (size - 1), VersionResolutionRules.defaultRule()), url);
          seen++;
        }
        return seen;
      }));
    }
    try {
      for (int s = 0; s < sets; s++) {
        List<Resource> set = new ArrayList<>();
        for (int i = 0; i < size; i++) {
          set.add(codeSystem("http://example.org/CodeSystem/set-" + s + "-" + i));
        }
        context.cacheResources(set);
      }
    } finally {
      finished.set(true);
    }
    for (Future<Integer> r : readers) {
      assertEquals(sets, r.get(WAIT, TimeUnit.SECONDS));
    }
  }

  private static String displayLanguage(Parameters p) {
    for (Parameters.ParametersParameterComponent pp : p.getParameterList()) {
      if ("defaultDisplayLanguage".equals(pp.getName())) {
        return pp.getValue().primitiveValue();
      }
    }
    return null;
  }

  /** no one sees the parameters without the display language, and the server is chosen by the ones that are used */
  @Test
  void expansionParametersAreReplacedInOneStep() throws Exception {
    context.setLocale(Locale.GERMAN);
    context.setExpansionParameters(new Parameters());
    context.seal();
    AtomicBoolean finished = new AtomicBoolean();
    Future<?> reader = threads.submit(() -> {
      while (!finished.get()) {
        assertEquals("de", displayLanguage(context.getExpansionParameters()));
        assertEquals("de", displayLanguage(context.getTxClientManager().getExpansionParameters()));
      }
      return null;
    });
    List<Future<?>> writers = new ArrayList<>();
    for (int t = 0; t < 2; t++) {
      String name = "writer" + t;
      writers.add(threads.submit(() -> {
        for (int i = 0; i < 500; i++) {
          Parameters p = new Parameters();
          p.addParameter().setName(name).setValue(new CodeType("c" + i));
          context.setExpansionParameters(p);
        }
      }));
    }
    try {
      for (Future<?> w : writers) {
        w.get(WAIT, TimeUnit.SECONDS);
      }
    } finally {
      finished.set(true);
    }
    reader.get(WAIT, TimeUnit.SECONDS);
    assertSame(context.getExpansionParametersForCacheToken(), context.getTxClientManager().getExpansionParameters());
  }
}
