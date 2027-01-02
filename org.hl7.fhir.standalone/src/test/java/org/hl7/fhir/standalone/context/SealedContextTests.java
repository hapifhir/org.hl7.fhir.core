package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.ActivityDefinition;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.context.IWorkerContextManager.ISnapshotGenerator;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Sealing a context: what seal() does to what's in it, what a sealed context hands out, and what can be added to it
 * afterwards. The context is built for these tests alone (sealing freezes the resources, and the shared test context
 * shares its resources with every other test), and the tests run in order, because there's no unsealing
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SealedContextTests {

  private static final String PATIENT = "http://hl7.org/fhir/StructureDefinition/Patient";
  private static final String BEFORE = "http://example.org/StructureDefinition/patient-before";
  private static final String AFTER = "http://example.org/StructureDefinition/patient-after";

  private static SimpleWorkerContext context;

  @BeforeAll
  static void setUp() throws Exception {
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
    context = TestingUtilities.getWorkerContext(pcm.loadPackage("hl7.fhir.r5.core", "5.0.0"));
  }

  /** a profile on Patient, with a differential and no snapshot */
  private static StructureDefinition profile(String id, String url, String base) {
    StructureDefinition sd = new StructureDefinition();
    sd.setId(id);
    sd.setUrl(url);
    sd.setName(id.replace("-", ""));
    sd.setVersion("1.0.0");
    sd.setFhirVersion(org.hl7.fhir.model.core.Enumerations.FHIRVersion._5_0_0);
    sd.setKind(StructureDefinitionKind.RESOURCE);
    sd.setAbstract(false);
    sd.setType("Patient");
    sd.setBaseDefinition(base);
    sd.setDerivation(TypeDerivationRule.CONSTRAINT);
    sd.getDifferential().addElement().setPath("Patient");
    sd.getDifferential().addElement().setPath("Patient.gender").setMin(1);
    return sd;
  }

  @Test
  @Order(1)
  void aContextStartsUnsealed() {
    assertFalse(context.isSealed());
    assertFalse(context.fetchResource(StructureDefinition.class, PATIENT).isFrozen());
    // a profile that is added now has no snapshot, and nothing has to be done about that yet
    StructureDefinition before = profile("patient-before", BEFORE, PATIENT);
    context.cacheResource(before);
    assertFalse(before.isFrozen());
  }

  @Test
  @Order(2)
  void sealingGeneratesTheMissingSnapshotsAndFreezesEverything() {
    context.seal();
    assertTrue(context.isSealed());
    context.seal(); // again does nothing

    StructureDefinition before = context.fetchResource(StructureDefinition.class, BEFORE);
    assertTrue(before.hasSnapshot());
    assertTrue(before.isFrozen());
    assertEquals(1, before.getSnapshot().getElementList().stream().filter(e -> "Patient.gender".equals(e.getPath())).findFirst().orElseThrow().getMin());
  }

  @Test
  @Order(3)
  void everythingASealedContextHandsOutIsFrozen() {
    // however it's asked for - and asking for a frozen definition doesn't try to do anything to it
    assertTrue(context.fetchResource(StructureDefinition.class, PATIENT).isFrozen());
    assertTrue(context.fetchResource(StructureDefinition.class, PATIENT).isFrozen());
    assertTrue(context.fetchResource(Resource.class, PATIENT).isFrozen());
    assertTrue(context.fetchTypeDefinition("Patient").isFrozen());
    assertTrue(context.fetchTypeDefinition("string").isFrozen());
    assertSame(context.fetchResource(StructureDefinition.class, PATIENT), context.fetchTypeDefinition("Patient"));
    for (Resource r : context.fetchResourceVersions(Resource.class, PATIENT)) {
      assertTrue(r.isFrozen());
    }
    for (StructureDefinition sd : context.fetchResourcesByType(StructureDefinition.class)) {
      assertTrue(sd.isFrozen(), sd.getUrl());
      assertTrue(sd.hasSnapshot(), sd.getUrl());
    }
    // resources that are loaded when they're first asked for, which is now
    List<CodeSystem> codeSystems = context.fetchResourcesByType(CodeSystem.class);
    assertFalse(codeSystems.isEmpty());
    for (CodeSystem cs : codeSystems) {
      assertTrue(cs.isFrozen(), cs.getUrl());
    }
    ValueSet gender = context.fetchResource(ValueSet.class, "http://hl7.org/fhir/ValueSet/administrative-gender");
    assertTrue(gender.isFrozen());
    assertTrue(context.fetchResource(CodeSystem.class, "http://hl7.org/fhir/administrative-gender").isFrozen());
    for (Resource r : context.fetchResourceVersions(Resource.class, "http://hl7.org/fhir/ValueSet/administrative-gender")) {
      assertSame(gender, r);
    }
  }

  @Test
  @Order(4)
  void aDefinitionAddedToASealedContextGetsItsSnapshotFirst() {
    StructureDefinition after = profile("patient-after", AFTER, PATIENT);
    context.cacheResource(after);
    assertTrue(after.hasSnapshot());
    assertTrue(after.isFrozen());
    assertSame(after, context.fetchResource(StructureDefinition.class, AFTER));
    // and one that builds on it can follow
    StructureDefinition next = profile("patient-next", "http://example.org/StructureDefinition/patient-next", AFTER);
    context.cacheResource(next);
    assertTrue(next.hasSnapshot());
    assertTrue(next.isFrozen());
  }

  @Test
  @Order(5)
  void aDefinitionWhoseSnapshotCannotBeGeneratedGoesInWithoutOne() {
    String url = "http://example.org/StructureDefinition/patient-orphan";
    StructureDefinition orphan = profile("patient-orphan", url, "http://example.org/StructureDefinition/not-loaded-yet");
    context.cacheResource(orphan);
    assertSame(orphan, context.fetchResource(StructureDefinition.class, url));
    assertTrue(orphan.isFrozen());
    assertFalse(orphan.hasSnapshot());
    // and it stays that way, even once what it's based on is there: asking for it again doesn't try again
    context.cacheResource(profile("not-loaded-yet", "http://example.org/StructureDefinition/not-loaded-yet", PATIENT));
    assertFalse(context.fetchResource(StructureDefinition.class, url).hasSnapshot());
  }

  @Test
  @Order(5)
  void aContainedResourceGetsAUrlFromItsContainerBeforeItIsFrozen() {
    org.hl7.fhir.model.core.Questionnaire q = new org.hl7.fhir.model.core.Questionnaire();
    q.setId("with-contained");
    q.setUrl("http://example.org/Questionnaire/with-contained");
    ValueSet vs = new ValueSet();
    vs.setId("options");
    q.addContained(vs);
    ValueSet named = new ValueSet();
    named.setId("named");
    named.setUrl("http://example.org/ValueSet/named");
    q.addContained(named);
    context.cacheResource(q);
    assertTrue(q.isFrozen());
    // the same url every time, so what is cached about it is found again
    assertEquals("http://example.org/Questionnaire/with-contained#options", vs.getUrl());
    assertEquals("http://example.org/ValueSet/named", named.getUrl());
    // and resolving the reference to it doesn't try to change it
    assertSame(vs, context.fetchResource(ValueSet.class, "#options", VersionResolutionRules.defaultRule(), null, q));
  }

  @Test
  void aContainedResourceUrlIncludesTheVersionOfItsContainer() {
    // two versions of a container can each contain a different resource with the same id
    ValueSet[] contained = new ValueSet[2];
    for (int i = 0; i < 2; i++) {
      org.hl7.fhir.model.core.Questionnaire q = new org.hl7.fhir.model.core.Questionnaire();
      q.setId("versioned-" + i);
      q.setUrl("http://example.org/Questionnaire/versioned");
      q.setVersion((i + 1) + ".0.0");
      contained[i] = new ValueSet();
      contained[i].setId("options");
      q.addContained(contained[i]);
      context.cacheResource(q);
    }
    assertEquals("http://example.org/Questionnaire/versioned-1.0.0#options", contained[0].getUrl());
    assertEquals("http://example.org/Questionnaire/versioned-2.0.0#options", contained[1].getUrl());
  }

  @Test
  @Order(6)
  void aSetOfResourcesAddedToASealedContextCanBeInAnyOrder() {
    // each is based on the next, so none of them can get its snapshot until the last has been seen
    String base = "http://example.org/StructureDefinition/set-";
    List<StructureDefinition> set = List.of(profile("set-1", base + "1", base + "2"), profile("set-2", base + "2", base + "3"), profile("set-3", base + "3", PATIENT));
    context.cacheResources(set);
    for (StructureDefinition sd : set) {
      assertTrue(sd.isFrozen(), sd.getUrl());
      assertTrue(sd.hasSnapshot(), sd.getUrl());
      assertSame(sd, context.fetchResource(StructureDefinition.class, sd.getUrl()));
    }
    // one at a time, in that order, the first would have been left without a snapshot
    StructureDefinition alone = profile("alone-1", "http://example.org/StructureDefinition/alone-1", "http://example.org/StructureDefinition/alone-2");
    context.cacheResource(alone);
    assertFalse(alone.hasSnapshot());
  }

  @Test
  @Order(6)
  void otherResourcesAddedToASealedContextAreFrozen() {
    CodeSystem cs = new CodeSystem();
    cs.setId("sealed-cs");
    cs.setUrl("http://example.org/CodeSystem/sealed");
    cs.setVersion("1.0.0");
    cs.setContent(org.hl7.fhir.model.core.Enumerations.CodeSystemContentMode.COMPLETE);
    cs.addConcept().setCode("a");
    context.cacheResource(cs);
    assertTrue(cs.isFrozen());
    assertSame(cs, context.fetchResource(CodeSystem.class, "http://example.org/CodeSystem/sealed"));

    // a type that no manager holds
    ActivityDefinition ad = new ActivityDefinition();
    ad.setId("sealed-ad");
    ad.setUrl("http://example.org/ActivityDefinition/sealed");
    context.cacheResource(ad);
    assertTrue(ad.isFrozen());
    assertSame(ad, context.fetchResource(Resource.class, "http://example.org/ActivityDefinition/sealed"));
  }

  @Test
  @Order(7)
  void aCopyOfASealedContextIsNotSealedUntilItIsSealedItself() throws Exception {
    SimpleWorkerContext copy = new SimpleWorkerContext(context);
    assertFalse(copy.isSealed());
    // what it shares with the original is frozen
    assertTrue(copy.fetchResource(StructureDefinition.class, PATIENT).isFrozen());
    // what's added to it is its own: it doesn't have to arrive ready, or in order
    StructureDefinition second = profile("patient-copy-2", "http://example.org/StructureDefinition/patient-copy-2", "http://example.org/StructureDefinition/patient-copy-1");
    StructureDefinition first = profile("patient-copy-1", "http://example.org/StructureDefinition/patient-copy-1", PATIENT);
    copy.cacheResource(second);
    copy.cacheResource(first);
    assertFalse(second.isFrozen());
    assertFalse(second.hasSnapshot());

    copy.seal();
    assertTrue(copy.isSealed());
    assertTrue(first.isFrozen() && first.hasSnapshot());
    assertTrue(second.isFrozen() && second.hasSnapshot());
    assertSame(second, copy.fetchResource(StructureDefinition.class, "http://example.org/StructureDefinition/patient-copy-2"));
    // and none of it is in the original
    assertNull(context.fetchResource(StructureDefinition.class, "http://example.org/StructureDefinition/patient-copy-1"));
  }

  @Test
  @Order(8)
  void resourcesCanStillBeDroppedFromASealedContext() {
    context.dropResource("StructureDefinition", "patient-after");
    assertNull(context.fetchResource(StructureDefinition.class, AFTER));
    assertNotNull(context.fetchTypeDefinition("Patient"));
  }

  @Test
  @Order(9)
  void aCopyUsesTheSameSnapshotGenerator() throws Exception {
    assertNotNull(context.getSnapshotGenerator());
    SimpleWorkerContext copy = new SimpleWorkerContext(context);
    assertSame(context.getSnapshotGenerator(), copy.getSnapshotGenerator());
  }

  @Test
  @Order(10)
  void theGeneratorWorksInTheContextThatTheSetIsGotReadyIn() {
    ISnapshotGenerator original = context.getSnapshotGenerator();
    List<IWorkerContext> used = new ArrayList<>();
    context.setSnapshotGenerator((ctxt, sd) -> {
      used.add(ctxt);
      original.generateSnapshot(ctxt, sd);
    });
    try {
      // the second is based on the first, which the sealed context doesn't have: only the context they're got ready in does
      StructureDefinition second = profile("patient-set-2", "http://example.org/StructureDefinition/patient-set-2", "http://example.org/StructureDefinition/patient-set-1");
      StructureDefinition first = profile("patient-set-1", "http://example.org/StructureDefinition/patient-set-1", PATIENT);
      context.cacheResources(List.of(second, first));
      assertTrue(first.hasSnapshot() && first.isFrozen());
      assertTrue(second.hasSnapshot() && second.isFrozen());
      assertFalse(used.isEmpty());
      for (IWorkerContext ctxt : used) {
        assertNotSame(context, ctxt);
      }
    } finally {
      context.setSnapshotGenerator(original);
    }
  }

  @Test
  @Order(11)
  void aContextWithNoSnapshotGeneratorLeavesDefinitionsAsTheyCame() throws Exception {
    SimpleWorkerContext copy = new SimpleWorkerContext(context);
    copy.setSnapshotGenerator(null);
    StructureDefinition sd = profile("patient-nogen", "http://example.org/StructureDefinition/patient-nogen", PATIENT);
    copy.cacheResource(sd);
    assertSame(sd, copy.fetchResource(StructureDefinition.class, "http://example.org/StructureDefinition/patient-nogen"));
    assertFalse(sd.hasSnapshot());
    copy.seal();
    assertTrue(copy.isSealed());
    assertTrue(sd.isFrozen());
    assertFalse(sd.hasSnapshot());
    // the original still has its generator
    assertNotNull(context.getSnapshotGenerator());
  }
}
