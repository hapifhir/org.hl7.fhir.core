package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.services.context.ContextUtilities;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.renderers.utils.ResourceWrapper;
import org.hl7.fhir.services.utilities.StructureDefinitionUtilities;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ContextUtilities is deprecated, and nothing here uses it, but it's still there for the code that does: it has to go
 * on giving the answers it gave, by way of what replaced it
 */
@SuppressWarnings("deprecation")
class DeprecatedContextUtilitiesTests {

  private SimpleWorkerContext context;

  @BeforeEach
  void setUp() throws Exception {
    FilesystemPackageCacheManager pcm = new FilesystemPackageCacheManager.Builder().build();
    context = new SimpleWorkerContext(TestingUtilities.getWorkerContext(pcm.loadPackage("hl7.fhir.r5.core", "5.0.0")));
  }

  private static StructureDefinition profile(String id) {
    StructureDefinition sd = new StructureDefinition();
    sd.setId(id);
    sd.setUrl("http://example.org/StructureDefinition/" + id);
    sd.setName(id.replace("-", ""));
    sd.setVersion("1.0.0");
    sd.setFhirVersion(org.hl7.fhir.model.core.Enumerations.FHIRVersion._5_0_0);
    sd.setKind(StructureDefinitionKind.RESOURCE);
    sd.setAbstract(false);
    sd.setType("Patient");
    sd.setBaseDefinition("http://hl7.org/fhir/StructureDefinition/Patient");
    sd.setDerivation(TypeDerivationRule.CONSTRAINT);
    sd.getDifferential().addElement().setPath("Patient");
    sd.getDifferential().addElement().setPath("Patient.gender").setMin(1);
    return sd;
  }

  @Test
  void itAnswersAsWhatReplacedItDoes() {
    ContextUtilities cu = new ContextUtilities(context);
    assertSame(context, cu.getWorker());
    assertEquals(new HashSet<>(StructureDefinitionUtilities.allStructures(context)), new HashSet<>(cu.allStructures()));
    assertEquals(StructureDefinitionUtilities.getTypeNames(context), cu.getTypeNames());
    assertEquals(StructureDefinitionUtilities.getTypeNameSet(context), cu.getTypeNameSet());
    assertEquals(context.typeServices().getCanonicalResourceNames(), cu.getCanonicalResourceNames());
    assertEquals(context.typeServices().getConcreteResourceNames(), cu.getConcreteResources());
    assertEquals(context.typeServices().getConcreteResourceNamesAsSet(), cu.getConcreteResourceSet());
    assertTrue(cu.isResource("Patient"));
    assertFalse(cu.isResource("Coding"));
    assertTrue(cu.isDatatype("Coding"));
    assertTrue(cu.isDatatype("string"));
    assertTrue(cu.isPrimitiveType("string"));
    assertTrue(cu.isCanonicalResource("ValueSet"));
    assertFalse(cu.isCanonicalResource("Patient"));
    assertTrue(cu.isDomainResource("Patient"));
    assertTrue(cu.isAbstractType("DomainResource"));
    assertEquals("http://hl7.org/fhir/StructureDefinition/Patient", cu.findType("Patient").getUrl());
    assertEquals("http://hl7.org/fhir/StructureDefinition/Patient", cu.fetchStructureByName("Patient").getUrl());
    assertEquals("http://loinc.org", cu.oid2Uri("2.16.840.1.113883.6.1"));
    assertEquals("http://example.org/ValueSet/x|1.0", cu.pinValueSet("http://example.org/ValueSet/x|1.0"));
  }

  @Test
  void theListsItHandsOutCanStillBeChanged() {
    ContextUtilities cu = new ContextUtilities(context);
    List<StructureDefinition> all = cu.allStructures();
    all.sort((a, b) -> a.getUrl().compareTo(b.getUrl()));
    cu.getCanonicalResourceNames().add("Other");
    cu.getConcreteResources().add("Other");
    cu.getConcreteResourceSet().add("Other");
    // and that changed nothing that anyone else sees
    assertFalse(context.typeServices().getCanonicalResourceNames().contains("Other"));
    assertFalse(context.typeServices().getConcreteResourceNamesAsSet().contains("Other"));
  }

  @Test
  void itsListOfStructuresIsNotBroughtUpToDate() {
    ContextUtilities cu = new ContextUtilities(context);
    int size = cu.allStructures().size();
    context.cacheResource(profile("deprecated-cu-1"));
    assertEquals(size, cu.allStructures().size()); // which is why it's deprecated
    assertEquals(size + 1, new ContextUtilities(context).allStructures().size());
  }

  @Test
  void snapshotsAreGeneratedByTheContextsGeneratorAndItsSettingsAreIgnored() {
    List<IWorkerContext> used = new ArrayList<>();
    IWorkerContextManagerGenerator original = new IWorkerContextManagerGenerator(context);
    context.setSnapshotGenerator((ctxt, sd) -> {
      used.add(ctxt);
      original.generate(ctxt, sd);
    });
    ContextUtilities cu = new ContextUtilities(context, List.of("http://hl7.org/v3"));
    cu.setLocalFileNames(new HashSet<>());
    StructureDefinition sd = profile("deprecated-cu-2");
    cu.generateSnapshot(sd);
    assertTrue(sd.hasSnapshot());
    assertEquals(1, used.size());
    // the mapping that this object was told to suppress is there: the context's generator wasn't told to
    assertTrue(sd.getMappingList().stream().anyMatch(m -> "http://hl7.org/v3".equals(m.getUri())));

    // with no generator, nothing happens
    context.setSnapshotGenerator(null);
    StructureDefinition other = profile("deprecated-cu-3");
    cu.generateSnapshot(other);
    assertFalse(other.hasSnapshot());
  }

  @Test
  void theDeprecatedWaysOfPassingItAroundStillWork() {
    ContextUtilities cu = new ContextUtilities(context);
    StructureDefinition patient = context.fetchTypeDefinition("Patient");
    ResourceWrapper w = ResourceWrapper.forResource(cu, patient);
    assertEquals("StructureDefinition", w.fhirType());
    assertSame(context, w.getWorker());
    assertSame(context, w.getContextUtilities().getWorker());
    assertSame(context, context.getCutils().getWorker());
  }

  /** the generator the context started with */
  private static class IWorkerContextManagerGenerator {
    private final org.hl7.fhir.services.context.IWorkerContextManager.ISnapshotGenerator generator;

    IWorkerContextManagerGenerator(SimpleWorkerContext context) {
      this.generator = context.getSnapshotGenerator();
    }

    void generate(IWorkerContext ctxt, StructureDefinition sd) {
      generator.generateSnapshot(ctxt, sd);
    }
  }
}
