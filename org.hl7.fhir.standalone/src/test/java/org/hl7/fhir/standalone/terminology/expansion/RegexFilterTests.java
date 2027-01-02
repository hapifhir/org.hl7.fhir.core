package org.hl7.fhir.standalone.terminology.expansion;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeSystem.ConceptDefinitionComponent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class RegexFilterTests {

  private final CodeSystem cs = new CodeSystem();

  private ConceptDefinitionComponent concept(String code) {
    return new ConceptDefinitionComponent().setCode(code);
  }

  @Test
  void matchesTheWholeCode() {
    RegexFilter filter = new RegexFilter(new ArrayList<>(), "a[0-9]+", 5);
    assertTrue(filter.includeConcept(cs, concept("a12")));
    assertFalse(filter.includeConcept(cs, concept("a12b")));
  }

  /** Once the time for the whole filter is up, it stops whoever is walking the code system, on their own thread */
  @Test
  void stopsWhenTheTimeIsUp() {
    RegexFilter filter = new RegexFilter(new ArrayList<>(), "a[0-9]+", -1); // the time was up before it started
    ConceptDefinitionComponent concept = concept("a12");
    FHIRException e = assertThrows(FHIRException.class, () -> filter.includeConcept(cs, concept));
    assertEquals("Regex filter evaluation timed out", e.getMessage());
  }
}
