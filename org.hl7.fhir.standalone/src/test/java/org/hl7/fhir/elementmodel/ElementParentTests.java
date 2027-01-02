package org.hl7.fhir.elementmodel;

import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * An element's parent, for trees that are built the way they really are: parsed, and then changed with the helpers
 * that the mapping engine, the test data factory and the IG publisher use. (The child list itself is tested without
 * a context, in ElementParentTest in the services module.)
 */
class ElementParentTests {

  private static final String EXT = "http://example.org/fhir/StructureDefinition/thing";

  private static final String PATIENT = "{\"resourceType\":\"Patient\",\"id\":\"p1\","
      + "\"extension\":[{\"url\":\"" + EXT + "\",\"valueString\":\"x\"},{\"url\":\"http://example.org/fhir/StructureDefinition/other\",\"valueString\":\"y\"}],"
      + "\"name\":[{\"family\":\"Smith\",\"given\":[\"Jo\",\"Ann\"]}],"
      + "\"gender\":\"female\","
      + "\"active\":true}";

  private Element parse(String json) throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext();
    return Manager.parseSingle(context, new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), FhirFormat.JSON);
  }

  /** every element under root says that the element that lists it is its parent; returns how many were checked */
  private int assertParents(Element element) {
    int count = 0;
    if (element.hasChildren()) {
      for (Element child : element.getChildList()) {
        assertSame(element, child.getParent(), "the parent of " + child.getName() + " in " + element.getName());
        count = count + 1 + assertParents(child);
      }
    }
    return count;
  }

  @Test
  void aParsedTreeKnowsItsParents() throws Exception {
    Element patient = parse(PATIENT);
    assertNull(patient.getParent());
    assertEquals(patient.countDescendents(), assertParents(patient));
    assertSame(patient.getNamedChild("name"), patient.getNamedChild("name").getNamedChild("family").getParent());
  }

  @Test
  void sortingKeepsTheParents() throws Exception {
    Element patient = parse(PATIENT);
    int count = patient.countDescendents();
    patient.sort(); // gender is before active in the source, and after it in the definition
    assertEquals(count, assertParents(patient));
    patient.sortChildren((a, b) -> b.getName().compareTo(a.getName()));
    assertEquals(count, assertParents(patient));
  }

  @Test
  void aRemovedExtensionHasNoParent() throws Exception {
    Element patient = parse(PATIENT);
    Element gone = null;
    Element kept = null;
    for (Element e : patient.getChildren("extension")) {
      if (EXT.equals(e.getNamedChildValue("url"))) {
        gone = e;
      } else {
        kept = e;
      }
    }
    patient.removeExtension(EXT);
    assertNull(gone.getParent());
    assertSame(patient, kept.getParent());
    assertEquals(1, patient.getChildren("extension").size());
    assertParents(patient);
  }

  @Test
  void madeElementsKnowTheirParent() throws Exception {
    Element patient = parse("{\"resourceType\":\"Patient\",\"id\":\"p2\"}");
    Element name = patient.addElement("name");
    assertSame(patient, name.getParent());
    Element family = name.makeElement("family");
    assertSame(name, family.getParent());
    Element birthDate = patient.forceElement("birthDate");
    assertSame(patient, birthDate.getParent());
    assertSame(birthDate, patient.forceElement("birthDate")); // it's there now: the same one comes back
    assertParents(patient);
  }

  @Test
  void settingAPropertyToAnElementLeavesTheElementItsChildren() throws Exception {
    Element source = parse(PATIENT);
    Element sourceName = source.getNamedChild("name");
    Element sourceFamily = sourceName.getNamedChild("family");
    Element target = parse("{\"resourceType\":\"Patient\",\"id\":\"p2\"}");

    Element targetName = (Element) target.setProperty("name", sourceName);

    // the target has a name of its own, with children of its own
    assertNotSame(sourceName, targetName);
    assertSame(target, targetName.getParent());
    assertEquals("Smith", targetName.getNamedChildValue("family"));
    assertNotSame(sourceFamily, targetName.getNamedChild("family"));
    assertParents(target);
    // and the source is as it was
    assertSame(source, sourceName.getParent());
    assertSame(sourceName, sourceFamily.getParent());
    assertParents(source);
  }
}
