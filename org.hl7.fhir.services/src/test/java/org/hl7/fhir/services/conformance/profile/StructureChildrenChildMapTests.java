package org.hl7.fhir.services.conformance.profile;

import org.hl7.fhir.exceptions.DefinitionException;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.services.context.IWorkerContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * StructureChildren.getChildMap() on structure definitions that are broken: it says so, rather than overflowing the
 * stack or throwing a NullPointerException
 */
class StructureChildrenChildMapTests {

  // a context that can't hold an analysis: each test gets its own StructureChildren
  private final StructureChildren structureChildren = StructureChildren.of(mock(IWorkerContext.class));

  private static StructureDefinition structure(ElementDefinition... elements) {
    StructureDefinition sd = new StructureDefinition();
    sd.setUrl("http://example.org/StructureDefinition/X");
    for (ElementDefinition ed : elements) {
      sd.getSnapshot().addElement(ed);
    }
    return sd;
  }

  private static ElementDefinition element(String path, String contentReference) {
    ElementDefinition ed = new ElementDefinition();
    if (path != null) {
      ed.setPath(path);
      ed.setId(path);
    }
    if (contentReference != null) {
      ed.setContentReference(contentReference);
    }
    return ed;
  }

  @Test
  void aContentReferenceToTheElementItselfIsAnError() {
    ElementDefinition a = element("X.a", "#X.a");
    StructureDefinition sd = structure(element("X", null), a);

    assertThrows(DefinitionException.class, () -> structureChildren.getChildMap(sd, a, true, null));
  }

  @Test
  void contentReferencesThatReferToEachOtherAreAnError() {
    ElementDefinition a = element("X.a", "#X.b");
    ElementDefinition b = element("X.b", "#X.a");
    StructureDefinition sd = structure(element("X", null), a, b);

    DefinitionException e = assertThrows(DefinitionException.class, () -> structureChildren.getChildMap(sd, a, true, null));
    assertTrue(e.getMessage().contains("leads back"), e.getMessage());
  }

  @Test
  void contentReferencesThatGoRoundThreeElementsAreAnError() {
    ElementDefinition a = element("X.a", "#X.b");
    ElementDefinition b = element("X.b", "#X.c");
    ElementDefinition c = element("X.c", "#X.a");
    StructureDefinition sd = structure(element("X", null), a, b, c);

    assertThrows(DefinitionException.class, () -> structureChildren.getChildMap(sd, b, true, null));
  }

  @Test
  void aContentReferenceToAnElementWithChildrenGivesItsChildren() {
    ElementDefinition a = element("X.a", "#X.b");
    ElementDefinition b = element("X.b", null);
    StructureDefinition sd = structure(element("X", null), a, b, element("X.b.c", null), element("X.b.d", null));

    assertEquals(2, structureChildren.getChildMap(sd, a, true, null).getList().size());
  }

  @Test
  void anElementWithNoPathHasNoChildren() {
    ElementDefinition noPath = element(null, null);
    StructureDefinition sd = structure(element("X", null), noPath, element("X.b", null));

    assertEquals(0, structureChildren.getChildMap(sd, noPath, false, null).getList().size());
  }

  @Test
  void anElementFollowedByOneWithNoPathHasNoChildren() {
    ElementDefinition a = element("X.a", null);
    StructureDefinition sd = structure(element("X", null), a, element(null, null));

    assertEquals(0, structureChildren.getChildMap(sd, a, false, null).getList().size());
  }
}
