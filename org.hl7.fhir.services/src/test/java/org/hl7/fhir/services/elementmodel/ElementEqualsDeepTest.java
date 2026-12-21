package org.hl7.fhir.services.elementmodel;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.ElementDefinition;
import org.hl7.fhir.model.core.Extension;
import org.hl7.fhir.model.core.HumanName;
import org.hl7.fhir.model.core.Period;
import org.hl7.fhir.model.core.StringType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ElementEqualsDeepTest {

  @Test
  void comparesAllPopulatedPropertiesInBothDirections() {
    for (int left = 0; left < 8; left++) {
      for (int right = 0; right < 8; right++) {
        assertEquals(left == right, name(left).equalsDeep(name(right)),
            "Optional property masks: " + left + " and " + right);
      }
    }
  }

  @Test
  void comparesNestedProperties() {
    Element left = name(0);
    Element right = name(0);
    Element leftPeriod = element("period", "Period", null);
    Element rightPeriod = element("period", "Period", null);
    left.getChildList().add(leftPeriod);
    right.getChildList().add(rightPeriod);
    leftPeriod.getChildList().add(element("end", "dateTime", "2026-02-01"));
    rightPeriod.getChildList().add(element("end", "dateTime", "2026-02-01"));
    rightPeriod.getChildList().add(element("start", "dateTime", "2026-01-01"));

    assertFalse(left.equalsDeep(right));
    assertFalse(right.equalsDeep(left));
  }

  @Test
  void preservesEqualityWithUnpopulatedObjectModelProperties() {
    Element element = name(0);
    HumanName model = new HumanName().setFamily("Smith").setPeriod(new Period());

    assertTrue(Base.compareDeep(element, model, true));
    assertTrue(Base.compareDeep(model, element, true));
    model.addGiven("John");
    assertFalse(Base.compareDeep(element, model, true));
    assertFalse(Base.compareDeep(model, element, true));
  }

  @Test
  void preservesMatchingChoiceProperties() {
    Element element = element("extension", "Extension", null);
    element.getChildList().add(element("url", "uri", "http://example.org/extension"));
    element.getChildList().add(element("valueString", "Extension.value[x]", "string", "example")); // as a parser makes it
    Extension model = new Extension().setUrl("http://example.org/extension")
        .setValue(new StringType("example"));

    assertTrue(Base.compareDeep(element, model, true));
    assertTrue(Base.compareDeep(model, element, true));
  }

  private static Element name(int mask) {
    Element element = element("name", "HumanName", null);
    element.getChildList().add(element("family", "string", "Smith"));
    if ((mask & 1) != 0) {
      element.getChildList().add(element("given", "string", "John"));
    }
    if ((mask & 2) != 0) {
      element.getChildList().add(element("prefix", "string", "Dr"));
    }
    if ((mask & 4) != 0) {
      element.getChildList().add(element("suffix", "string", "Jr"));
    }
    return element;
  }

  private static Element element(String name, String type, String value) {
    return element(name, name, type, value);
  }

  private static Element element(String name, String path, String type, String value) {
    ElementDefinition definition = new ElementDefinition().setPath(path).setMin(0).setMax("*");
    Property property = new Property(null, definition, null, null, null) {
      @Override
      public boolean isPrimitive(String code) {
        return "string".equals(code) || "uri".equals(code) || "dateTime".equals(code);
      }
    };
    return new Element(name, property, type, value);
  }
}
