package org.hl7.fhir.services.elementmodel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The element model can't be frozen: it says so, rather than reporting that it's frozen and still changing */
class ElementFreezeTest {

  @Test
  void refusesToBeFrozen() {
    Element element = new Element("name");
    Element child = new Element("family");
    element.getChildList().add(child);

    assertThrows(UnsupportedOperationException.class, element::freeze);
    assertThrows(UnsupportedOperationException.class, element::freezeUserData);

    assertFalse(element.isFrozen());
    assertFalse(element.isUserDataFrozen());
    assertFalse(child.isFrozen());
  }

  @Test
  void unfreezeDoesNothing() {
    Element element = new Element("family");
    element.setType("string");
    element.unfreeze();
    element.setValue("Smith");
    element.setUserData("key", "value");

    assertFalse(element.isFrozen());
    assertEquals("Smith", element.getValue());
    assertEquals("value", element.getUserData("key"));
  }
}
