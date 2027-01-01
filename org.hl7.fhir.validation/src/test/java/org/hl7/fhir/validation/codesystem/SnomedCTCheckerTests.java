package org.hl7.fhir.validation.codesystem;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Whether a SNOMED CT display ends in a semantic tag: by the terminology server's list of tags if there is one, or
 * else by the length of the bracket it ends in
 */
class SnomedCTCheckerTests {

  private static final Set<String> TAGS = Set.of("finding", "disorder", "morphologic abnormality", "regime/therapy", "foundation metadata concept");

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
    "Fever (finding)|true",
    "Abscess (morphologic abnormality)|true",
    "Dialysis (regime/therapy)|true",
    "Some refset (foundation metadata concept)|true",
    // a bracket that isn't a tag
    "Conductor (musical)|false",
    "Art director (films)|false",
    "Fracture of femur (closed)|false",
    // no bracket at the end, or nothing before it
    "Fever|false",
    "Fever (finding) present|false",
    "(finding)|false",
    "Fever(finding)|false",
    "Fever (finding|false"
  })
  void withTheListOfTags(String display, boolean tagged) {
    assertEquals(tagged, SnomedCTChecker.hasSemanticTag(display, TAGS));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
    "Fever (finding)|true",
    "Abscess (morphologic abnormality)|true",
    "Some refset (foundation metadata concept)|true",
    "Geneesmiddel (farmaceutisch product en vorm)|true",
    // with no list, the fallback list is used: a bracket that is not one of its tags is not a tag
    "Conductor (musical)|false",
    "Koorts (bevinding)|true",
    "Fever(finding)|false",
    "Exempt (& [exempt from military service] or [conscientious objector])|false",
    "Fever|false",
    "Fever (finding) present|false"
  })
  void withNoListOfTags(String display, boolean tagged) {
    assertEquals(tagged, SnomedCTChecker.hasSemanticTag(display, Collections.emptySet()));
    assertEquals(tagged, SnomedCTChecker.hasSemanticTag(display, null));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
    "http://snomed.info/sct/900000000000207008/version/20260701|http://snomed.info/sct/900000000000207008",
    "http://snomed.info/sct/32506021000036107|http://snomed.info/sct/32506021000036107"
  })
  void theEditionOfAVersion(String version, String edition) {
    assertEquals(edition, SnomedCTChecker.editionOf(version));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = { "20260701", "http://snomed.info/xsct/1/version/2", "http://example.org/x" })
  void aVersionThatNamesNoEdition(String version) {
    assertNull(SnomedCTChecker.editionOf(version));
    assertNull(SnomedCTChecker.editionOf(null));
  }
}
