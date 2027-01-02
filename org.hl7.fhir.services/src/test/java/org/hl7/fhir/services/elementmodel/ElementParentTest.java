package org.hl7.fhir.services.elementmodel;

import org.hl7.fhir.model.Base;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An element's parent is kept by the child list it's in, however the tree is built or changed */
class ElementParentTest {

  @Test
  void addingToTheChildListSetsTheParent() {
    Element root = new Element("Patient");
    Element name = new Element("name");
    Element family = new Element("family");
    Element given = new Element("given");

    assertNull(root.getParent());
    root.getChildList().add(name);
    name.getChildList().addAll(Arrays.asList(family));
    name.getChildList().add(0, given);

    assertNull(root.getParent());
    assertSame(root, name.getParent());
    assertSame(name, family.getParent());
    assertSame(name, given.getParent());
  }

  @Test
  void removingClearsTheParent() {
    Element root = new Element("Patient");
    Element a = new Element("a");
    Element b = new Element("b");
    Element c = new Element("c");
    Element d = new Element("d");
    root.getChildList().addAll(Arrays.asList(a, b, c, d));

    root.getChildList().remove(a);
    root.removeChild("b");
    root.removeChild(c);
    assertNull(a.getParent());
    assertNull(b.getParent());
    assertNull(c.getParent());
    assertSame(root, d.getParent());

    root.getChildList().clear();
    assertNull(d.getParent());
  }

  @Test
  void removingSeveralAtOnceClearsTheirParents() {
    Element root = new Element("Patient");
    Element a = new Element("a");
    Element b = new Element("b");
    Element c = new Element("c");
    Element d = new Element("d");
    root.getChildList().addAll(Arrays.asList(a, b, c, d));

    root.getChildList().removeAll(Arrays.asList(a, b));
    assertNull(a.getParent());
    assertNull(b.getParent());
    assertSame(root, c.getParent());
    assertSame(root, d.getParent());

    root.getChildList().retainAll(Arrays.asList(d));
    assertNull(c.getParent());
    assertSame(root, d.getParent());
  }

  @Test
  void movedChildrenBelongToWhereTheyWereMovedTo() {
    Element first = new Element("first");
    Element second = new Element("second");
    Element child = new Element("child");
    first.getChildList().add(child);

    second.getChildList().addAll(first.getChildList());
    assertSame(second, child.getParent());

    // the first one letting go of them doesn't take them from the second
    first.getChildList().clear();
    assertSame(second, child.getParent());
  }

  /** nothing gives a leaf an empty child list any more, so everything that reads the children copes with there being none */
  @Test
  void anElementWithNoChildListReadsAsHavingNoChildren() {
    Element leaf = new Element("family");
    assertTrue(leaf.getChildrenByName("extension").isEmpty());
    assertTrue(leaf.getChildren("extension").isEmpty());
    assertNull(leaf.getNamedChild("extension"));
    assertFalse(leaf.hasChildren());
    assertFalse(leaf.hasChildren("extension"));
    leaf.removeChild("extension");
    leaf.removeChild(new Element("extension"));
    leaf.sortChildren((a, b) -> 0);
    leaf.clear();
  }

  @Test
  void aCopyIsATreeOfItsOwn() {
    Element root = new Element("Patient");
    Element name = new Element("name");
    Element family = new Element("family");
    root.getChildList().add(name);
    name.getChildList().add(family);

    Element copy = name.copy(Base.COPY_ALL);
    assertNull(copy.getParent());
    Element familyCopy = copy.getChildList().get(0);
    assertSame(copy, familyCopy.getParent());
    assertSame(name, family.getParent());
  }
}
