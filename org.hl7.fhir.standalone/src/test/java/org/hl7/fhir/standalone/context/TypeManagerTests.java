package org.hl7.fhir.standalone.context;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The type manager: what it finds by type name, that it follows what is added to and dropped from the manager one
 * definition at a time, that it hands out what the manager does (frozen, when sealed), and that reading it never waits
 * for a change that is being made
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class TypeManagerTests {

  private static final String FHIR = "http://hl7.org/fhir/StructureDefinition/";

  private final CanonicalResourceManager<StructureDefinition> structures = new CanonicalResourceManager<>(false);
  private final TypeManager types = new TypeManager(structures);

  private static StructureDefinition sd(String id, String url, String type, StructureDefinitionKind kind, TypeDerivationRule derivation) {
    StructureDefinition sd = new StructureDefinition();
    sd.setId(id);
    sd.setUrl(url);
    sd.setVersion("1.0.0");
    sd.setType(type);
    sd.setKind(kind);
    sd.setDerivation(derivation);
    return sd;
  }

  private static StructureDefinition resource(String name) {
    return sd(name, FHIR + name, name, StructureDefinitionKind.RESOURCE, TypeDerivationRule.SPECIALIZATION);
  }

  /** adds a definition to the manager: the type manager is never told anything directly */
  private StructureDefinition add(StructureDefinition sd) {
    structures.see(sd, null);
    return sd;
  }

  private ManagerTestProxy addProxy(StructureDefinition sd) {
    ManagerTestProxy proxy = new ManagerTestProxy(sd);
    structures.register(proxy, null);
    return proxy;
  }

  @Test
  void findsADefinitionByItsTypeName() {
    StructureDefinition patient = add(resource("Patient"));
    add(resource("Observation"));
    assertSame(patient, types.fetchTypeDefinition("Patient"));
    assertNull(types.fetchTypeDefinition("Encounter"));
    assertEquals(List.of(patient), types.getDefinitions("Patient"));
    assertTrue(types.getDefinitions("Encounter").isEmpty());
    List<String> names = new ArrayList<>();
    types.getTypeNames().forEach(names::add);
    assertEquals(2, names.size());
    assertTrue(names.contains("Patient") && names.contains("Observation"));
  }

  @Test
  void aTypeThatIsAUrlIsAlsoFoundByItsLastPart() {
    StructureDefinition model = add(sd("model", "http://example.org/StructureDefinition/Model", "http://example.org/StructureDefinition/Model",
      StructureDefinitionKind.LOGICAL, TypeDerivationRule.SPECIALIZATION));
    assertSame(model, types.fetchTypeDefinition("http://example.org/StructureDefinition/Model"));
    assertSame(model, types.fetchTypeDefinition("Model"));
  }

  @Test
  void aConstraintIsNotIndexedAndNotLoadedToFindThatOut() {
    ManagerTestProxy profile = addProxy(sd("my-patient", "http://example.org/StructureDefinition/my-patient", "Patient",
      StructureDefinitionKind.RESOURCE, TypeDerivationRule.CONSTRAINT));
    assertNull(types.fetchTypeDefinition("Patient"));
    assertEquals(0, profile.loads.get());
    // nor when everything is indexed again
    types.reload();
    assertNull(types.fetchTypeDefinition("Patient"));
    assertEquals(0, profile.loads.get());
    // one that was given, not loaded, and says it's a constraint
    add(sd("my-obs", "http://example.org/StructureDefinition/my-obs", "Observation", StructureDefinitionKind.RESOURCE, TypeDerivationRule.CONSTRAINT));
    assertNull(types.fetchTypeDefinition("Observation"));
  }

  @Test
  void aDefinitionFromAnExamplesPackageIsNotIndexed() {
    PackageInformation examples = new PackageInformation("hl7.fhir.r4.examples", "4.0.1", "4.0.1", new Date());
    structures.see(resource("Patient"), examples);
    assertNull(types.fetchTypeDefinition("Patient"));
    assertEquals(1, structures.size());
  }

  @Test
  void knowsThePrimitiveAndDataTypes() {
    add(sd("xstring", FHIR + "xstring", "xstring", StructureDefinitionKind.PRIMITIVETYPE, TypeDerivationRule.SPECIALIZATION));
    add(sd("XQuantity", FHIR + "XQuantity", "XQuantity", StructureDefinitionKind.COMPLEXTYPE, TypeDerivationRule.SPECIALIZATION));
    add(resource("Patient"));
    assertTrue(types.isPrimitive("xstring"));
    assertFalse(types.isPrimitive("XQuantity"));
    assertFalse(types.isPrimitive("Patient"));
    assertTrue(types.isDataType("XQuantity"));
    assertFalse(types.isDataType("xstring"));
    assertFalse(types.isDataType("Patient"));
    // the ones every version has are known without their definitions
    assertTrue(types.isPrimitive("string"));
    assertTrue(types.isDataType("Quantity"));
    assertFalse(types.isPrimitive("NoSuchType"));
  }

  @Test
  void theDefinitionInTheFhirNamespaceIsTheOneForATypeDefinedTwice() {
    StructureDefinition core = add(resource("Patient"));
    add(sd("other-patient", "http://example.org/StructureDefinition/Patient", "Patient", StructureDefinitionKind.LOGICAL, TypeDerivationRule.SPECIALIZATION));
    assertSame(core, types.fetchTypeDefinition("Patient"));
    assertEquals(2, types.getDefinitions("Patient").size());
  }

  @Test
  void twoDefinitionsInTheFhirNamespaceAreAmbiguous() {
    add(resource("Patient"));
    add(sd("Patient2", FHIR + "Patient2", "Patient", StructureDefinitionKind.RESOURCE, TypeDerivationRule.SPECIALIZATION));
    FHIRException e = assertThrows(FHIRException.class, () -> types.fetchTypeDefinition("Patient"));
    assertTrue(e.getMessage().contains("Ambiguous type Patient"), e.getMessage());
  }

  @Test
  void droppingADefinitionRemovesItAndNothingElse() {
    StructureDefinition patient = add(resource("Patient"));
    ManagerTestProxy observation = addProxy(resource("Observation"));
    add(sd("xstring", FHIR + "xstring", "xstring", StructureDefinitionKind.PRIMITIVETYPE, TypeDerivationRule.SPECIALIZATION));
    StructureDefinition model = add(sd("model", "http://example.org/StructureDefinition/Model", "http://example.org/StructureDefinition/Model",
      StructureDefinitionKind.LOGICAL, TypeDerivationRule.SPECIALIZATION));
    assertEquals(1, observation.loads.get());

    structures.drop("xstring");
    assertFalse(types.isPrimitive("xstring"));
    assertNull(types.fetchTypeDefinition("xstring"));

    structures.drop("model");
    assertNull(types.fetchTypeDefinition("Model"));
    assertNull(types.fetchTypeDefinition("http://example.org/StructureDefinition/Model"));
    assertNotNull(model);

    structures.drop("no-such-id");
    // the others are as they were, and nothing was loaded again to keep them
    assertSame(patient, types.fetchTypeDefinition("Patient"));
    assertNotNull(types.fetchTypeDefinition("Observation"));
    assertEquals(1, observation.loads.get());
  }

  @Test
  void aDefinitionTheManagerDropsOfItsOwnAccordGoesToo() {
    // hl7.terminology's resource displaces the core package's with the same url: the manager drops the core one
    PackageInformation core = new PackageInformation("hl7.fhir.r4.core", "4.0.1", "4.0.1", new Date());
    PackageInformation tho = new PackageInformation("hl7.terminology.r4", "6.0.2", "4.0.1", new Date());
    String url = "http://terminology.hl7.org/StructureDefinition/Thing";
    structures.see(sd("thing-core", url, "Thing", StructureDefinitionKind.LOGICAL, TypeDerivationRule.SPECIALIZATION), core);
    assertEquals("thing-core", types.fetchTypeDefinition("Thing").getId());
    structures.see(sd("thing-tho", url, "Thing", StructureDefinitionKind.LOGICAL, TypeDerivationRule.SPECIALIZATION), tho);
    assertEquals(1, structures.size());
    assertEquals("thing-tho", types.fetchTypeDefinition("Thing").getId());
    assertEquals(1, types.getDefinitions("Thing").size());
  }

  @Test
  void aDefinitionReplacedByOneWithAnotherIdGoesToo() {
    add(resource("Patient"));
    // the same url and version, another id: the manager drops the first and adds this
    StructureDefinition again = add(sd("Patient-b", FHIR + "Patient", "Patient", StructureDefinitionKind.RESOURCE, TypeDerivationRule.SPECIALIZATION));
    assertEquals(1, structures.size());
    assertSame(again, types.fetchTypeDefinition("Patient"));
    assertEquals(List.of(again), types.getDefinitions("Patient"));
  }

  @Test
  void droppingOneEntryOrClearingTheManagerIsHeardToo() {
    add(resource("Patient"));
    add(resource("Observation"));
    structures.drop(structures.entries().stream().filter(e -> "Patient".equals(e.getId())).findFirst().orElseThrow());
    assertNull(types.fetchTypeDefinition("Patient"));
    assertNotNull(types.fetchTypeDefinition("Observation"));
    structures.clear();
    assertNull(types.fetchTypeDefinition("Observation"));
    assertFalse(types.getTypeNames().iterator().hasNext());
  }

  @Test
  void aCopyOfAnotherManagerIsHeardToo() {
    add(resource("Patient"));
    CanonicalResourceManager<StructureDefinition> other = new CanonicalResourceManager<>(false);
    other.see(resource("Observation"), null);
    structures.copy(other);
    // what was there has gone, and what came with the copy is there
    assertNull(types.fetchTypeDefinition("Patient"));
    assertNotNull(types.fetchTypeDefinition("Observation"));
  }

  @Test
  void aDefinitionThatIsGivenAgainIsIndexedAsItIsNow() {
    add(sd("thing", FHIR + "thing", "thing", StructureDefinitionKind.PRIMITIVETYPE, TypeDerivationRule.SPECIALIZATION));
    assertTrue(types.isPrimitive("thing"));
    // the same url, version and id, so it takes the place of the first in the manager - with another kind
    StructureDefinition again = add(sd("thing", FHIR + "thing", "thing", StructureDefinitionKind.COMPLEXTYPE, TypeDerivationRule.SPECIALIZATION));
    assertEquals(1, structures.size());
    assertSame(again, types.fetchTypeDefinition("thing"));
    assertEquals(List.of(again), types.getDefinitions("thing"));
    assertTrue(types.isDataType("thing"));
    assertFalse(types.isPrimitive("thing"));
  }

  @Test
  void whatASealedManagerHandsOutIsFrozen() {
    structures.seal();
    ManagerTestProxy proxy = addProxy(resource("Patient"));
    add(resource("Observation"));
    assertEquals(1, proxy.loads.get());
    assertTrue(types.fetchTypeDefinition("Patient").isFrozen());
    assertTrue(types.fetchTypeDefinition("Observation").isFrozen());
    for (StructureDefinition sd : types.getDefinitions("Patient")) {
      assertTrue(sd.isFrozen());
    }
    // and it is the one the manager hands out
    assertSame(structures.get(FHIR + "Patient"), types.fetchTypeDefinition("Patient"));
  }

  @Test
  void aTypeManagerMadeForAManagerThatHasDefinitionsStartsWithThem() {
    CanonicalResourceManager<StructureDefinition> other = new CanonicalResourceManager<>(false);
    other.see(resource("Patient"), null);
    other.register(new ManagerTestProxy(resource("Observation")), null);
    TypeManager made = new TypeManager(other);
    assertNotNull(made.fetchTypeDefinition("Patient"));
    assertNotNull(made.fetchTypeDefinition("Observation"));
    // reload() starts again from what the manager has, and comes to the same
    made.reload();
    assertNotNull(made.fetchTypeDefinition("Patient"));
    assertEquals(1, made.getDefinitions("Observation").size());
    // and from then on it follows the manager
    other.see(resource("Encounter"), null);
    assertNotNull(made.fetchTypeDefinition("Encounter"));
  }

  @Test
  void aBatchIsHeardOfAsOne() {
    List<StructureDefinition> batch = List.of(resource("Patient"), resource("Observation"));
    structures.seeAll(batch, null);
    structures.registerAll(List.of(new ManagerTestProxy(resource("Encounter")), new ManagerTestProxy(resource("Condition"))), null);
    for (String name : List.of("Patient", "Observation", "Encounter", "Condition")) {
      assertNotNull(types.fetchTypeDefinition(name), name);
    }
  }

  @Test
  void unloadIsTheEnd() {
    add(resource("Patient"));
    add(sd("xstring", FHIR + "xstring", "xstring", StructureDefinitionKind.PRIMITIVETYPE, TypeDerivationRule.SPECIALIZATION));
    types.unload();
    assertNull(types.fetchTypeDefinition("Patient"));
    assertFalse(types.isPrimitive("xstring"));
    assertFalse(types.getTypeNames().iterator().hasNext());
    assertEquals(0, structures.size());
  }

  @Test
  void readingDoesNotWaitForADefinitionThatIsBeingAdded() throws Exception {
    StructureDefinition patient = add(resource("Patient"));
    CountDownLatch loading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    StructureDefinition slow = resource("Observation");
    ManagerTestProxy proxy = new ManagerTestProxy(slow, () -> {
      loading.countDown();
      try {
        release.await(30, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      return slow;
    });
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      // adding it loads it, to see what type it defines: the writer is parked in the middle of that
      Future<?> writer = pool.submit(() -> structures.register(proxy, null));
      assertTrue(loading.await(30, TimeUnit.SECONDS));
      Future<?> reader = pool.submit(() -> {
        assertSame(patient, types.fetchTypeDefinition("Patient"));
        assertEquals(List.of(patient), types.getDefinitions("Patient"));
        assertNull(types.fetchTypeDefinition("Observation")); // not there yet
        assertTrue(types.isPrimitive("string"));
        assertFalse(types.isDataType("Patient"));
        assertTrue(types.getTypeNames().iterator().hasNext());
      });
      reader.get(20, TimeUnit.SECONDS);
      assertFalse(writer.isDone());
      release.countDown();
      writer.get(20, TimeUnit.SECONDS);
      assertSame(slow, types.fetchTypeDefinition("Observation"));
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @RepeatedTest(10)
  void readersSeeAConsistentTypeManagerWhileItIsBeingChanged() throws Exception {
    structures.seal();
    StructureDefinition patient = add(resource("Patient"));
    add(sd("xstring", FHIR + "xstring", "xstring", StructureDefinitionKind.PRIMITIVETYPE, TypeDerivationRule.SPECIALIZATION));
    final int threads = 8;
    final int changes = 300;
    AtomicBoolean done = new AtomicBoolean();
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      CyclicBarrier start = new CyclicBarrier(threads);
      List<Future<Void>> futures = new ArrayList<>();
      futures.add(pool.submit(() -> {
        start.await(30, TimeUnit.SECONDS);
        try {
          for (int i = 0; i < changes; i++) {
            // types that come and go, some loaded on demand, and a primitive among them
            StructureDefinition sd = i % 3 == 0
              ? sd("t" + i, FHIR + "T" + i, "T" + i, StructureDefinitionKind.PRIMITIVETYPE, TypeDerivationRule.SPECIALIZATION)
              : resource("T" + i);
            if (i % 2 == 0) {
              structures.see(sd, null);
            } else {
              structures.register(new ManagerTestProxy(sd), null);
            }
            if (i >= 5) {
              String old = (i - 5) % 3 == 0 ? "t" + (i - 5) : "T" + (i - 5);
              structures.drop(old);
            }
          }
        } finally {
          done.set(true);
        }
        return null;
      }));
      for (int t = 1; t < threads; t++) {
        futures.add(pool.submit(() -> {
          start.await(30, TimeUnit.SECONDS);
          do {
            assertSame(patient, types.fetchTypeDefinition("Patient"));
            assertTrue(types.isPrimitive("xstring"));
            assertFalse(types.isDataType("xstring"));
            for (String name : types.getTypeNames()) {
              // a type that is listed may have gone by the time it's asked for, but what comes back is whole
              StructureDefinition sd = types.fetchTypeDefinition(name);
              if (sd != null) {
                assertEquals(name, sd.getType());
                assertTrue(sd.isFrozen());
              }
              for (StructureDefinition d : types.getDefinitions(name)) {
                assertTrue(d.isFrozen());
              }
            }
          } while (!done.get());
          return null;
        }));
      }
      for (Future<Void> f : futures) {
        f.get(50, TimeUnit.SECONDS);
      }
    } finally {
      pool.shutdownNow();
    }
    // what's left is the last five that were added, with the two that were there all along
    List<String> names = new ArrayList<>();
    types.getTypeNames().forEach(names::add);
    assertEquals(7, names.size());
    assertEquals(List.of(), structures.checkIntegrity());
  }

  // -- the type services (IContextTypeServices) -------------------------------------------------------

  private StructureDefinition named(StructureDefinition sd, String base, boolean isAbstract) {
    sd.setName(sd.getType());
    sd.setAbstract(isAbstract);
    if (base != null) {
      sd.setBaseDefinition(FHIR + base);
    }
    return sd;
  }

  /** Resource <- DomainResource <- CanonicalResource (an interface) <- CodeSystem; Patient is a DomainResource */
  private void addResourceTypes() {
    add(named(resource("Resource"), null, true));
    add(named(resource("DomainResource"), "Resource", true));
    add(named(resource("CanonicalResource"), "DomainResource", true));
    add(named(resource("CodeSystem"), "CanonicalResource", false));
    add(named(resource("Patient"), "DomainResource", false));
    add(named(sd("string", FHIR + "string", "string", StructureDefinitionKind.PRIMITIVETYPE, TypeDerivationRule.SPECIALIZATION), null, false));
    add(named(sd("Coding", FHIR + "Coding", "Coding", StructureDefinitionKind.COMPLEXTYPE, TypeDerivationRule.SPECIALIZATION), null, false));
    // a profile on Patient says nothing about types
    add(named(sd("us-patient", "http://example.org/StructureDefinition/us-patient", "Patient", StructureDefinitionKind.RESOURCE, TypeDerivationRule.CONSTRAINT), "Patient", false));
  }

  @Test
  void theResourceNamesAreTheResourcesThatAreDefined() {
    addResourceTypes();
    assertEquals(List.of("CanonicalResource", "CodeSystem", "DomainResource", "Patient", "Resource"), types.getResourceNames());
    assertEquals(5, types.getResourceNamesAsSet().size());
    assertTrue(types.getResourceNamesAsSet().contains("Patient"));
    assertFalse(types.getResourceNamesAsSet().contains("Coding"));
    assertThrows(UnsupportedOperationException.class, () -> types.getResourceNames().add("Other"));
    assertThrows(UnsupportedOperationException.class, () -> types.getResourceNamesAsSet().add("Other"));
  }

  @Test
  void theConcreteResourceNamesLeaveOutTheAbstractOnes() {
    addResourceTypes();
    assertEquals(List.of("CodeSystem", "Patient"), types.getConcreteResourceNames());
    assertEquals(2, types.getConcreteResourceNamesAsSet().size());
    assertTrue(types.getConcreteResourceNamesAsSet().contains("Patient"));
    assertFalse(types.getConcreteResourceNamesAsSet().contains("DomainResource"));
    assertThrows(UnsupportedOperationException.class, () -> types.getConcreteResourceNames().add("Other"));
    assertThrows(UnsupportedOperationException.class, () -> types.getConcreteResourceNamesAsSet().add("Other"));
    add(named(resource("Encounter"), "DomainResource", false));
    assertEquals(List.of("CodeSystem", "Encounter", "Patient"), types.getConcreteResourceNames());
  }

  @Test
  void aResourceIsAConcreteOneOrAnAbstractOneFromTheSpecification() {
    addResourceTypes();
    assertTrue(types.isResource("Patient"));
    assertTrue(types.isResource("CodeSystem"));
    assertTrue(types.isResource("DomainResource")); // abstract, but defined in the specification
    assertFalse(types.isResource("Coding"));
    assertFalse(types.isResource("string"));
    assertFalse(types.isResource("us-patient"));
    assertFalse(types.isResource("Encounter"));
    assertFalse(types.isResource(null));
    assertTrue(types.isPrimitiveType("string"));
    assertTrue(types.isDataType("Coding"));
  }

  @Test
  void aResourceIsCanonicalIfItSpecializesCanonicalResourceOrSaysItImplementsIt() {
    addResourceTypes();
    assertTrue(types.isCanonicalResource("CodeSystem"));
    assertFalse(types.isCanonicalResource("Patient"));
    assertFalse(types.isCanonicalResource("Encounter"));
    assertFalse(types.isCanonicalResource(null));
    // R5 and on: it's said with an extension. Directly, or by way of something else that implements it
    StructureDefinition metadata = named(resource("MetadataResource"), "DomainResource", true);
    metadata.addExtension(org.hl7.fhir.model.extensions.ExtensionDefinitions.EXT_RESOURCE_IMPLEMENTS, new org.hl7.fhir.model.core.UriType(FHIR + "CanonicalResource"));
    add(metadata);
    StructureDefinition library = named(resource("Library"), "DomainResource", false);
    library.addExtension(org.hl7.fhir.model.extensions.ExtensionDefinitions.EXT_RESOURCE_IMPLEMENTS, new org.hl7.fhir.model.core.UriType(FHIR + "MetadataResource"));
    add(library);
    assertTrue(types.isCanonicalResource("Library"));
    assertEquals(List.of("CodeSystem", "Library"), types.getCanonicalResourceNames());
    assertThrows(UnsupportedOperationException.class, () -> types.getCanonicalResourceNames().add("Other"));
  }

  @Test
  void theAnswersFollowWhatIsAddedAndDropped() {
    addResourceTypes();
    assertFalse(types.isResource("ValueSet"));
    assertFalse(types.isCanonicalResource("ValueSet"));
    assertEquals(List.of("CodeSystem"), types.getCanonicalResourceNames());
    add(named(resource("ValueSet"), "CanonicalResource", false));
    assertTrue(types.isResource("ValueSet"));
    assertTrue(types.isCanonicalResource("ValueSet"));
    assertEquals(List.of("CodeSystem", "ValueSet"), types.getCanonicalResourceNames());
    assertTrue(types.getResourceNames().contains("ValueSet"));
    structures.drop("ValueSet");
    assertFalse(types.isResource("ValueSet"));
    assertFalse(types.isCanonicalResource("ValueSet"));
    assertEquals(List.of("CodeSystem"), types.getCanonicalResourceNames());
    assertFalse(types.getResourceNames().contains("ValueSet"));
  }

  @Test
  void beforeR5TheKnownCanonicalResourcesOfTheVersionCountToo() {
    CanonicalResourceManager<StructureDefinition> r4 = new CanonicalResourceManager<>(false);
    TypeManager r4Types = new TypeManager(r4, () -> "4.0.1");
    // in R4 nothing says that ValueSet is a canonical resource: it's a DomainResource, and that's all
    r4.see(named(resource("DomainResource"), null, true), null);
    r4.see(named(resource("ValueSet"), "DomainResource", false), null);
    r4.see(named(resource("Patient"), "DomainResource", false), null);
    assertTrue(r4Types.isCanonicalResource("ValueSet"));
    assertFalse(r4Types.isCanonicalResource("Patient"));
    assertTrue(r4Types.isCanonicalResource("CodeSystem")); // not loaded, but it's on the list
    assertEquals(List.of("ValueSet"), r4Types.getCanonicalResourceNames());
    // with no version, there's no list to go by
    add(named(resource("DomainResource"), null, true));
    add(named(resource("ValueSet"), "DomainResource", false));
    assertFalse(types.isCanonicalResource("ValueSet"));
  }
}
