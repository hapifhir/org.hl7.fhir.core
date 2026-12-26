package org.hl7.fhir.standalone.context;

import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.core.StructureDefinition.TypeDerivationRule;
import org.hl7.fhir.services.utilities.StructureDefinitionUtilities;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * StructureDefinitionUtilities.allStructures(): the list is the context's to remember, it's the same list until the definitions
 * change, and a list that's been handed out never changes
 */
class ContextUtilitiesStructuresTests {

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
    sd.setKind(StructureDefinitionKind.RESOURCE);
    sd.setAbstract(false);
    sd.setType("Patient");
    sd.setBaseDefinition("http://hl7.org/fhir/StructureDefinition/Patient");
    sd.setDerivation(TypeDerivationRule.CONSTRAINT);
    sd.getDifferential().addElement().setPath("Patient");
    return sd;
  }

  @Test
  void theListHasEveryStructureOnce() {
    List<StructureDefinition> all = StructureDefinitionUtilities.allStructures(context);
    assertFalse(all.isEmpty());
    assertEquals(all.size(), new HashSet<>(all).size());
    assertEquals(new HashSet<>(context.fetchResourcesByType(StructureDefinition.class)), new HashSet<>(all));
    assertThrows(UnsupportedOperationException.class, () -> all.add(new StructureDefinition()));
  }

  @Test
  void theSameListIsHandedOutUntilTheDefinitionsChange() {
    List<StructureDefinition> first = StructureDefinitionUtilities.allStructures(context);
    assertSame(first, StructureDefinitionUtilities.allStructures(context));
    int size = first.size();

    StructureDefinition added = profile("structures-test-1");
    context.cacheResource(added);
    List<StructureDefinition> second = StructureDefinitionUtilities.allStructures(context);
    assertNotSame(first, second);
    assertTrue(second.contains(added));
    assertSame(second, StructureDefinitionUtilities.allStructures(context));
    // the list that was handed out before is as it was
    assertEquals(size, first.size());
    assertFalse(first.contains(added));

    context.dropResource("StructureDefinition", "structures-test-1");
    assertFalse(StructureDefinitionUtilities.allStructures(context).contains(added));
  }

  @Test
  void itFollowsWhatIsAddedToASealedContext() {
    context.seal();
    List<StructureDefinition> first = StructureDefinitionUtilities.allStructures(context);
    assertSame(first, StructureDefinitionUtilities.allStructures(context));
    StructureDefinition added = profile("structures-test-2");
    context.cacheResource(added);
    List<StructureDefinition> second = StructureDefinitionUtilities.allStructures(context);
    assertTrue(second.contains(added));
    assertFalse(first.contains(added));
    assertEquals(first.size() + 1, second.size());
  }

  @Test
  void theOtherListsAndLookupsWorkFromIt() {
    List<StructureDefinition> base = StructureDefinitionUtilities.allBaseStructures(context);
    assertFalse(base.isEmpty());
    for (StructureDefinition sd : base) {
      assertEquals(TypeDerivationRule.SPECIALIZATION, sd.getDerivation());
      assertNotEquals(StructureDefinitionKind.LOGICAL, sd.getKind());
    }
    assertEquals("http://hl7.org/fhir/StructureDefinition/Patient", StructureDefinitionUtilities.fetchStructureByName(context, "Patient").getUrl());
    assertNull(StructureDefinitionUtilities.fetchStructureByName(context, "NoSuchStructure"));
    assertNull(StructureDefinitionUtilities.fetchByJsonName(context, "no-such-json-name"));
    assertTrue(StructureDefinitionUtilities.getTypeNames(context).contains("Patient"));
    assertTrue(StructureDefinitionUtilities.getTypeNameSet(context).contains("Patient"));
  }
}
