package org.hl7.fhir.validation;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.OperationOutcome;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.elementmodel.ObjectConverter;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.validation.tests.utilities.TestUtilities;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ValidationEngine.fetch() keeps the resources it converted to the element model, and returns a copy on each call
 */
class ValidationEngineFetchTests {

  private static final String URL = "http://hl7.org/fhir/administrative-gender";

  // more than 10 concepts: NamedItemList looks children up in a name map, built lazily, from 10 children on
  private static final String TEST_URL = "http://example.org/fhir/CodeSystem/fetch-test";
  private static final int TEST_CONCEPTS = 25;

  private static ValidationEngine engine;

  @BeforeAll
  static void setUp() throws Exception {
    engine = TestUtilities.getValidationEngineNoTxServer("hl7.fhir.r5.core#5.0.0", "5.0.0");
    String concepts = IntStream.range(0, TEST_CONCEPTS)
      .mapToObj(i -> "{\"code\":\"c" + i + "\",\"display\":\"Concept " + i + "\"}")
      .collect(Collectors.joining(","));
    String cs = "{\"resourceType\":\"CodeSystem\",\"url\":\"" + TEST_URL + "\",\"status\":\"active\",\"content\":\"complete\",\"concept\":[" + concepts + "]}";
    engine.getContext().cacheResource(new JsonParser(engine.getContext().getModelContext()).parse(new ByteArrayInputStream(cs.getBytes(StandardCharsets.UTF_8))));
  }

  @Test
  void testFetchReturnsACopyOfTheConvertedResource() throws Exception {
    Element first = engine.fetch(null, null, URL);
    Element second = engine.fetch(null, null, URL);
    assertNotNull(first);
    assertNotSame(first, second);

    // the same content as the conversion without the cache
    CodeSystem cs = engine.getContext().fetchResource(CodeSystem.class, URL, VersionResolutionRules.defaultRule());
    String expected = compose(new ObjectConverter(engine.getContext()).convert(cs));
    assertEquals(expected, compose(first));
    assertEquals(expected, compose(second));

    // the list items are numbered, as by the parser
    List<Element> concepts = second.getChildrenByName("concept");
    assertEquals(4, concepts.size());
    for (int i = 0; i < concepts.size(); i++) {
      assertEquals(i, concepts.get(i).getIndex());
    }

    // what the composer doesn't write, but the validator reads (the parser's source object for
    // the ViewDefinition checks), is kept too
    assertNotNull(second.getNativeObject());
    assertNotNull(concepts.get(0).getNativeObject());
  }

  /** the copy keeps what the parser recorded but the composer doesn't write, e.g. the definition of an additional resource */
  @Test
  void testCopyKeepsWhatTheComposerDoesntWrite() throws Exception {
    CodeSystem cs = engine.getContext().fetchResource(CodeSystem.class, URL, VersionResolutionRules.defaultRule());
    Element original = new ObjectConverter(engine.getContext()).convert(cs);
    original.setResourceDefinition("http://example.org/fhir/StructureDefinition/additional-resource");
    original.setWebPath("codesystem-administrative-gender.html");
    original.setIgnorePropertyOrder(true);

    Element copy = original.copy(Base.COPY_ALL);
    assertEquals(original.getResourceDefinition(), copy.getResourceDefinition());
    assertEquals(original.getWebPath(), copy.getWebPath());
    assertTrue(copy.isIgnorePropertyOrder());
    assertTrue(copy.getChildrenByName("concept").get(0).isIgnorePropertyOrder());
    assertNotNull(original.getNativeObject());
    assertSame(original.getNativeObject(), copy.getNativeObject());
  }

  @Test
  void testChangesToACopyDontChangeTheNextOne() throws Exception {
    Element first = engine.fetch(null, null, URL);
    String before = compose(first);
    first.getChildrenByName("concept").get(0).getNamedChild("code").setValue("changed");
    first.removeChild("concept");

    assertEquals(before, compose(engine.fetch(null, null, URL)));
  }

  @Test
  void testCopiesDontShareTheNarrative() throws Exception {
    String patient = "{\"resourceType\":\"Patient\",\"text\":{\"status\":\"generated\",\"div\":\"<div xmlns=\\\"http://www.w3.org/1999/xhtml\\\"><p>Narrative</p></div>\"}}";
    Element original = Manager.parseSingle(engine.getContext(), new ByteArrayInputStream(patient.getBytes(StandardCharsets.UTF_8)), FhirFormat.JSON);
    Element copy = original.copy(Base.COPY_ALL);
    var div = original.getNamedChild("text").getNamedChild("div").getXhtml();
    var copiedDiv = copy.getNamedChild("text").getNamedChild("div").getXhtml();
    assertNotSame(div, copiedDiv);
    String text = div.allText();
    assertEquals(text, copiedDiv.allText());

    copiedDiv.addText(" changed");
    assertEquals(text, div.allText());
  }

  /**
   * Concurrent validations fetch the same resource, navigate their copies by name (through the name map
   * of NamedItemList) and change them: each one must see all children
   */
  @Test
  void testConcurrentFetches() throws Exception {
    CodeSystem cs = engine.getContext().fetchResource(CodeSystem.class, TEST_URL, VersionResolutionRules.defaultRule());
    Element converted = new ObjectConverter(engine.getContext()).convert(cs);
    List<String> expectedCodes = codes(converted);
    assertEquals(TEST_CONCEPTS, expectedCodes.size());
    String expected = compose(converted);

    int threads = 8;
    int iterations = 500;
    Queue<String> failures = new ConcurrentLinkedQueue<>();
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try {
      List<Future<?>> futures = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        futures.add(executor.submit(() -> {
          start.await();
          for (int i = 0; i < iterations; i++) {
            Element copy = engine.fetch(null, null, TEST_URL);
            List<String> codes = codes(copy);
            if (!expectedCodes.equals(codes)) {
              failures.add("codes: " + codes);
            }
            if (i % 50 == 0 && !expected.equals(compose(copy))) {
              failures.add("content differs");
            }
            // the validator decorates its copy (e.g. the parents), and changes to a copy must not be seen by the others
            copy.getChildrenByName("concept").forEach(c -> c.setParentForValidator(copy));
            copy.getChildrenByName("concept").get(0).getChildrenByName("code").get(0).setValue("changed");
            copy.removeChild("concept");
          }
          return null;
        }));
      }
      start.countDown();
      for (Future<?> future : futures) {
        future.get();
      }
    } finally {
      executor.shutdownNow();
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " failures, e.g. " + failures.peek());
    assertEquals(expected, compose(engine.fetch(null, null, TEST_URL)));
  }

  private static List<String> codes(Element codeSystem) {
    return codeSystem.getChildrenByName("concept").stream()
      .map(concept -> concept.getChildrenByName("code").get(0).primitiveValue())
      .toList();
  }

  /**
   * Only the last used resources are kept, and none with a size of 0
   */
  @Test
  void testTheCacheIsLimited() throws Exception {
    ValidationEngine limited = new ValidationEngine(engine);
    assertEquals(ValidationEngine.DEFAULT_FETCH_CACHE_MAX_SIZE, limited.getFetchCacheMaxSize());
    assertTrue(limited.getFetchCacheUrls().isEmpty(), "a copy of an engine doesn't share the converted resources");

    String third = "http://example.org/fhir/CodeSystem/fetch-test-third";
    limited.getContext().cacheResource(codeSystem(third, 2));
    limited.setFetchCacheMaxSize(2);
    String expected = compose(limited.fetch(null, null, URL));
    limited.fetch(null, null, TEST_URL);
    limited.fetch(null, null, URL);
    assertEquals(List.of(TEST_URL, URL), limited.getFetchCacheUrls());
    limited.fetch(null, null, third);
    assertEquals(List.of(URL, third), limited.getFetchCacheUrls());

    limited.setFetchCacheMaxSize(1);
    assertEquals(List.of(third), limited.getFetchCacheUrls());

    limited.setFetchCacheMaxSize(0);
    assertTrue(limited.getFetchCacheUrls().isEmpty());
    assertEquals(expected, compose(limited.fetch(null, null, URL)));
    assertTrue(limited.getFetchCacheUrls().isEmpty());

    limited.setFetchCacheMaxSize(2);
    limited.fetch(null, null, URL);
    limited.clearFetchCache();
    assertTrue(limited.getFetchCacheUrls().isEmpty());
  }

  /**
   * A resource that is replaced in the context is a new instance, and is converted again
   */
  @Test
  void testAReplacedResourceIsConvertedAgain() throws Exception {
    ValidationEngine replacing = new ValidationEngine(engine);
    String url = "http://example.org/fhir/CodeSystem/fetch-test-replaced";
    replacing.getContext().cacheResource(codeSystem(url, 3));
    assertEquals(3, replacing.fetch(null, null, url).getChildrenByName("concept").size());

    replacing.getContext().cacheResource(codeSystem(url, 5));
    assertEquals(5, replacing.fetch(null, null, url).getChildrenByName("concept").size());
  }

  /**
   * A FHIRPath expression that resolves the same URL several times fetches it once per validation 
   * (ValidatorHostServices.resolveReference uses the fetch cache of the validation). Like in the reference
   * validation, only resources that were found are kept: a URL that isn't found is fetched again
   */
  @Test
  void testAValidationFetchesAUrlOnce() throws Exception {
    AtomicInteger fetches = new AtomicInteger();
    AtomicInteger unknownFetches = new AtomicInteger();
    String unknownUrl = "http://example.org/fhir/CodeSystem/fetch-test-unknown";
    ValidationEngine counting = new ValidationEngine(engine) {
      @Override
      public Element fetch(IResourceValidator validator, Object appContext, String url) throws IOException {
        if (TEST_URL.equals(url)) {
          fetches.incrementAndGet();
        } else if (unknownUrl.equals(url)) {
          unknownFetches.incrementAndGet();
        }
        return super.fetch(validator, appContext, url);
      }
    };
    String resolve = "'" + TEST_URL + "'.resolve()";
    String profileUrl = "http://example.org/fhir/StructureDefinition/fetch-test-patient";
    String profile = "{\"resourceType\":\"StructureDefinition\",\"url\":\"" + profileUrl + "\",\"name\":\"FetchTestPatient\","
      + "\"status\":\"active\",\"fhirVersion\":\"5.0.0\",\"kind\":\"resource\",\"abstract\":false,\"type\":\"Patient\","
      + "\"baseDefinition\":\"http://hl7.org/fhir/StructureDefinition/Patient\",\"derivation\":\"constraint\","
      + "\"differential\":{\"element\":[{\"id\":\"Patient\",\"path\":\"Patient\",\"constraint\":["
      + "{\"key\":\"fct-1\",\"severity\":\"error\",\"human\":\"resolves\",\"expression\":\"" + resolve + ".concept.count() = " + TEST_CONCEPTS
      + " and " + resolve + ".concept.where(code = 'c3').exists()\"},"
      + "{\"key\":\"fct-2\",\"severity\":\"error\",\"human\":\"fails\",\"expression\":\"" + resolve + ".concept.count() = 99\"},"
      + "{\"key\":\"fct-3\",\"severity\":\"error\",\"human\":\"unknown\",\"expression\":\"'" + unknownUrl + "'.resolve().empty() and '" + unknownUrl + "'.resolve().empty()\"}]}]}}";
    byte[] snapshot = counting.generateSnapshot(profile.getBytes(StandardCharsets.UTF_8), FhirFormat.JSON);
    counting.getContext().cacheResource(new JsonParser(counting.getContext().getModelContext()).parse(new ByteArrayInputStream(snapshot)));

    for (int validation = 1; validation <= 2; validation++) {
      OperationOutcome outcome = counting.validate(FhirFormat.JSON,
        new ByteArrayInputStream("{\"resourceType\":\"Patient\"}".getBytes(StandardCharsets.UTF_8)), List.of(profileUrl));
      List<String> errors = outcome.getIssueList().stream()
        .filter(issue -> issue.getSeverity() == OperationOutcome.IssueSeverity.ERROR)
        .map(issue -> issue.getDetails().getText())
        .toList();
      assertEquals(1, errors.size(), () -> "errors: " + errors);
      assertTrue(errors.get(0).contains("fct-2"), errors.get(0));
      assertEquals(validation, fetches.get(), "three resolve() of the same URL, one fetch per validation");
      assertEquals(2 * validation, unknownFetches.get(), "a URL that isn't found isn't kept");
    }
  }

  private static Resource codeSystem(String url, int concepts) throws IOException {
    String json = "{\"resourceType\":\"CodeSystem\",\"url\":\"" + url + "\",\"status\":\"active\",\"content\":\"complete\",\"concept\":["
      + IntStream.range(0, concepts).mapToObj(i -> "{\"code\":\"c" + i + "\"}").collect(Collectors.joining(",")) + "]}";
    return new JsonParser(engine.getContext().getModelContext()).parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
  }

  @Test
  void testUnknownUrl() throws Exception {
    assertNull(engine.fetch(null, null, "http://example.org/fhir/CodeSystem/unknown"));
  }

  private static String compose(Element element) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Manager.compose(engine.getContext(), element, out, FhirFormat.JSON, OutputStyle.PRETTY, null);
    return out.toString(StandardCharsets.UTF_8);
  }

  /**
   * A copy of an engine works on its own context: what loads for it and evaluates for it isn't the original's
   */
  @Test
  void testACopyHasItsOwnLoaderAndFHIRPathEngine() throws Exception {
    ValidationEngine copy = new ValidationEngine(engine);
    assertNotSame(engine.getContext(), copy.getContext());
    assertNotNull(copy.getIgLoader());
    assertNotSame(engine.getIgLoader(), copy.getIgLoader());
    assertSame(copy.getContext(), copy.getIgLoader().getContext());
    assertSame(engine.getContext(), engine.getIgLoader().getContext());
    assertEquals(engine.getIgLoader().getVersion(), copy.getIgLoader().getVersion());
    assertNotNull(copy.getFhirPathEngine());
    assertNotSame(engine.getFhirPathEngine(), copy.getFhirPathEngine());
    if (engine.getContext().getLoaderFactory() == engine.getIgLoader()) {
      assertSame(copy.getIgLoader(), copy.getContext().getLoaderFactory());
    }
  }
}
