package org.hl7.fhir.model.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Reference.valueMatches, used by the QuestionnaireValidator to find a derived Questionnaire's Reference answer
 * option among the source Questionnaire's answer options. An empty column is null (not set).
 */
class ReferenceValueMatchesTests {

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', value = {
    // description                  | ref       | system  | value | other ref | other system | other value | expected
    "same reference                 | Patient/1 |         |       | Patient/1 |              |             | true",
    "different reference            | Patient/1 |         |       | Patient/2 |              |             | false",
    "reference vs display only      | Patient/1 |         |       |           |              |             | false",
    "display only vs reference      |           |         |       | Patient/1 |              |             | false",
    "display only vs display only   |           |         |       |           |              |             | false",
    "same identifier                |           | http://x | 1    |           | http://x     | 1           | true",
    "different identifier value     |           | http://x | 1    |           | http://x     | 2           | false",
    "different identifier system    |           | http://x | 1    |           | http://y     | 1           | false",
    "identifier vs reference        |           | http://x | 1    | Patient/1 |              |             | false",
    "same reference and identifier  | Patient/1 | http://x | 1    | Patient/1 | http://x     | 1           | true",
    "same reference, different id   | Patient/1 | http://x | 1    | Patient/1 | http://x     | 2           | false",
    "reference and id vs reference  | Patient/1 | http://x | 1    | Patient/1 |              |             | false",
    "reference vs reference and id  | Patient/1 |         |       | Patient/1 | http://x     | 1           | false"
  })
  void valueMatches(String description, String ref, String system, String value, String otherRef, String otherSystem, String otherValue, boolean expected) {
    assertEquals(expected, makeReference(ref, system, value).valueMatches(makeReference(otherRef, otherSystem, otherValue)));
  }

  private static Reference makeReference(String ref, String system, String value) {
    Reference reference = new Reference().setReference(ref).setDisplay("display");
    if (system != null || value != null) {
      reference.setIdentifier(new Identifier().setSystem(system).setValue(value));
    }
    return reference;
  }
}
