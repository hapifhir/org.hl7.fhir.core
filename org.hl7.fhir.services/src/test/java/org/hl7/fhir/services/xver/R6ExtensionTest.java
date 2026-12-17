package org.hl7.fhir.services.xver;

import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.xver.XVerExtensionManager.XVerExtensionStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class R6ExtensionTest {
  private static final String PREFIX = "http://hl7.org/fhir/6.0/StructureDefinition/extension-";
  private final IWorkerContext context = mock(IWorkerContext.class);
  private final XVerExtensionManager manager = new XVerExtensionManagerOld(context);

  R6ExtensionTest() {
    when(context.getFHIRVersion()).thenReturn("5.0.0");
    when(context.getSpecUrl()).thenReturn("http://hl7.org/fhir/R5");
  }

  @Test
  void definesKnownR6PathsWithoutPackageIndex() {
    String key = PREFIX + "Requirements.actor.key";
    assertEquals(XVerExtensionStatus.Valid, manager.status(key));
    StructureDefinition sd = manager.getDefinition(key);
    assertEquals("Requirements.actor", sd.getContextFirstRep().getExpression());
    assertEquals("id", sd.getDifferential().getElementByPath("Extension.value[x]").getTypeFirstRep().getCode());

    for (String path : new String[] {"Requirements.imports", "Requirements.statement.actor",
        "Requirements.statement.partOf", "Requirements.statement.category", "Requirements.versionAlgorithm%5Bx%5D",
        "ActivityDefinition.dosageInstruction.renderedInstruction", "ValueSet.compose.include.filter.filter",
        "ClinicalUseDefinition.indication.undesirableEffect"}) {
      assertEquals(XVerExtensionStatus.Valid, manager.status(PREFIX + path), path);
      assertNotNull(manager.getDefinition(PREFIX + path), path);
    }
  }

  @Test
  void rejectsUnknownPathsAndVersions() {
    for (String path : new String[] {"Requirements.actor.invalid", "MissingResource.name", "Requirements.actor.key.value"}) {
      assertEquals(XVerExtensionStatus.Unknown, manager.status(PREFIX + path));
      assertNull(manager.getDefinition(PREFIX + path));
    }
    assertEquals(XVerExtensionStatus.BadVersion, manager.status(PREFIX.replace("6.0", "9.0") + "Requirements.actor.key"));
  }

  @Test
  void packageIndexTakesPrecedence() {
    when(context.hasBinaryKey("xver-paths-6.0.json")).thenReturn(true);
    when(context.getBinaryForKey("xver-paths-6.0.json")).thenReturn(new byte[] {'{', '}'});
    assertEquals(XVerExtensionStatus.Unknown, manager.status(PREFIX + "Requirements.actor.key"));
  }
}
