package org.hl7.fhir.r4.test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r4.model.Base;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.formats.JsonParser;
import org.hl7.fhir.r4.elementmodel.Manager.FhirFormat;
import org.hl7.fhir.r4.elementmodel.Element;
import org.hl7.fhir.r4.elementmodel.Manager;
import org.hl7.fhir.r4.context.IWorkerContext;
import org.hl7.fhir.r4.test.utils.TestingUtilities;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Base.compareDeep() / equalsDeep() on real parsed content, in all four combinations of the element model and the
 * generated classes: element - element, element - object, object - element, object - object. All four must give the
 * same answer, it must be symmetric, and it must match the expected groups of equal values. The content is
 * r4/patient-equality.json in fhir-test-cases, which the FHIRPath tests (group testComplexEquality) also use
 */
class ElementModelEqualsDeepTests {

  /**
   * The names in patient-equality.json that are equal to each other. Every other name is equal only to itself.
   * name[8] differs from name[1] only by an extension on the primitive 'family': the extension is part of the
   * content, so they are not equal. name[9] differs from name[1] only by its element id, which is also part of the
   * content
   */
  private static final int[][] EQUAL_NAMES = { { 1, 2, 5 } };
  private static final int NAME_COUNT = 13;
  private static final int CONTACT_COUNT = 2;

  private static IWorkerContext context;
  private static Element elementPatient;
  private static Patient objectPatient;
  private static Element elementPatient2;
  private static Patient objectPatient2;

  @BeforeAll
  static void setUp() throws FHIRException, IOException {
    context = TestingUtilities.context();
    elementPatient = parseElement();
    elementPatient2 = parseElement();
    objectPatient = parseObject();
    objectPatient2 = parseObject();
  }

  @AfterAll
  static void tearDown() {
    context = null;
    elementPatient = null;
    elementPatient2 = null;
    objectPatient = null;
    objectPatient2 = null;
  }

  private static Element parseElement() throws IOException {
    return Manager.parse(context, TestingUtilities.loadTestResourceStream("r4", "patient-equality.json"), FhirFormat.JSON);
  }

  private static Patient parseObject() throws IOException {
    return (Patient) new JsonParser().parse(TestingUtilities.loadTestResourceStream("r4", "patient-equality.json"));
  }

  private static boolean expectedNamesEqual(int i, int j) {
    if (i == j) {
      return true;
    }
    for (int[] group : EQUAL_NAMES) {
      boolean hasI = false;
      boolean hasJ = false;
      for (int n : group) {
        hasI = hasI || n == i;
        hasJ = hasJ || n == j;
      }
      if (hasI && hasJ) {
        return true;
      }
    }
    return false;
  }

  static Stream<Arguments> namePairs() {
    List<Arguments> res = new ArrayList<>();
    for (int i = 0; i < NAME_COUNT; i++) {
      for (int j = 0; j < NAME_COUNT; j++) {
        res.add(Arguments.of(i, j));
      }
    }
    return res.stream();
  }

  @Test
  void fixtureHasTheExpectedContent() {
    Assertions.assertEquals(NAME_COUNT, elementPatient.getChildrenByName("name").size());
    Assertions.assertEquals(NAME_COUNT, objectPatient.getName().size());
    Assertions.assertEquals(CONTACT_COUNT, elementPatient.getChildrenByName("contact").size());
    Assertions.assertEquals(CONTACT_COUNT, objectPatient.getContact().size());
  }

  @ParameterizedTest(name = "name[{0}] and name[{1}]")
  @MethodSource("namePairs")
  void names(int i, int j) {
    // name[i] comes from the first parse and name[j] from the second, so i == j compares two separate copies
    List<Element> e1 = elementPatient.getChildrenByName("name");
    List<Element> e2 = elementPatient2.getChildrenByName("name");
    checkAllCombinations("name[" + i + "] and name[" + j + "]", expectedNamesEqual(i, j),
        e1.get(i), e2.get(j), objectPatient.getName().get(i), objectPatient2.getName().get(j));
  }

  @Test
  void contacts() {
    List<Element> e1 = elementPatient.getChildrenByName("contact");
    List<Element> e2 = elementPatient2.getChildrenByName("contact");
    for (int i = 0; i < CONTACT_COUNT; i++) {
      for (int j = 0; j < CONTACT_COUNT; j++) {
        checkAllCombinations("contact[" + i + "] and contact[" + j + "]", i == j,
            e1.get(i), e2.get(j), objectPatient.getContact().get(i), objectPatient2.getContact().get(j));
      }
    }
  }

  @Test
  void resourceIdIsAnId() {
    // the R4 definitions give Resource.id the type string: the element model has it as an id, as the generated classes do
    Assertions.assertEquals("id", elementPatient.getNamedChild("id").fhirType());
    Assertions.assertEquals("id", objectPatient.getIdElement().fhirType());
  }

  @Test
  void wholeResource() {
    checkAllCombinations("the whole Patient", true, elementPatient, elementPatient2, objectPatient, objectPatient2);
  }

  @Test
  void wholeResourceWithOneDifference() throws IOException {
    Element changed = parseElement();
    changed.getChildrenByName("name").get(12).getNamedChild("family").setValue("Smyth");
    Patient changedObject = parseObject();
    changedObject.getName().get(12).setFamily("Smyth");
    checkAllCombinations("the whole Patient with one value changed", false, elementPatient, changed, objectPatient, changedObject);
  }

  @Test
  void wholeResourceWithOneMoreRepeat() throws IOException {
    Element changed = parseElement();
    Element given = parseElement().getChildrenByName("name").get(1).getNamedChild("given");
    changed.getChildrenByName("name").get(0).getChildren().add(given); // name[0] now has a given: John
    Patient changedObject = parseObject();
    changedObject.getName().get(0).addGiven("John");
    checkAllCombinations("the whole Patient with one more repeat", false, elementPatient, changed, objectPatient, changedObject);
  }


  private static final String OBS = "{\"resourceType\": \"Observation\", \"id\": \"o1\", \"status\": \"final\", \"code\": {\"text\": \"t\"}";
  private static final String PAT = "{\"resourceType\": \"Patient\", \"id\": \"p1\"";

  /**
   * Pairs of resources, each written as JSON, with whether they are equal. Each pair is compared in all four ways
   * (element - element, object - object, element - object, object - element), in both directions
   */
  static Stream<Arguments> resourcePairs() {
    return Stream.of(
      Arguments.of("same choice value", OBS + ", \"valueQuantity\": {\"value\": 1, \"unit\": \"mg\"}}", OBS + ", \"valueQuantity\": {\"value\": 1, \"unit\": \"mg\"}}", true),
      Arguments.of("choice values differ", OBS + ", \"valueQuantity\": {\"value\": 1, \"unit\": \"mg\"}}", OBS + ", \"valueQuantity\": {\"value\": 1, \"unit\": \"g\"}}", false),
      Arguments.of("choice of different types", OBS + ", \"effectiveDateTime\": \"2020-01-01\"}", OBS + ", \"effectivePeriod\": {\"start\": \"2020-01-01\"}}", false),
      Arguments.of("choice on one side only", OBS + ", \"valueString\": \"x\"}", OBS + "}", false),
      Arguments.of("nested choices", OBS + ", \"component\": [{\"code\": {\"text\": \"c\"}, \"valueQuantity\": {\"value\": 2}}, {\"code\": {\"text\": \"d\"}, \"valueString\": \"s\"}]}",
          OBS + ", \"component\": [{\"code\": {\"text\": \"c\"}, \"valueQuantity\": {\"value\": 2}}, {\"code\": {\"text\": \"d\"}, \"valueString\": \"s\"}]}", true),
      Arguments.of("nested choices differ", OBS + ", \"component\": [{\"code\": {\"text\": \"c\"}, \"valueQuantity\": {\"value\": 2}}]}",
          OBS + ", \"component\": [{\"code\": {\"text\": \"c\"}, \"valueQuantity\": {\"value\": 3}}]}", false),
      Arguments.of("extension values of the same type", OBS + ", \"extension\": [{\"url\": \"http://example.org/e\", \"valueString\": \"x\"}]}", OBS + ", \"extension\": [{\"url\": \"http://example.org/e\", \"valueString\": \"x\"}]}", true),
      Arguments.of("extension values of different types", OBS + ", \"extension\": [{\"url\": \"http://example.org/e\", \"valueString\": \"x\"}]}", OBS + ", \"extension\": [{\"url\": \"http://example.org/e\", \"valueCode\": \"x\"}]}", false),
      Arguments.of("extensions in a different order", OBS + ", \"extension\": [{\"url\": \"http://example.org/a\", \"valueString\": \"x\"}, {\"url\": \"http://example.org/b\", \"valueString\": \"x\"}]}",
          OBS + ", \"extension\": [{\"url\": \"http://example.org/b\", \"valueString\": \"x\"}, {\"url\": \"http://example.org/a\", \"valueString\": \"x\"}]}", false),
      Arguments.of("a modifier extension on one side", OBS + "}", OBS + ", \"modifierExtension\": [{\"url\": \"http://example.org/m\", \"valueBoolean\": true}]}", false),
      Arguments.of("primitives with only an extension, the same", PAT + ", \"_birthDate\": {\"extension\": [{\"url\": \"http://hl7.org/fhir/StructureDefinition/data-absent-reason\", \"valueCode\": \"unknown\"}]}}",
          PAT + ", \"_birthDate\": {\"extension\": [{\"url\": \"http://hl7.org/fhir/StructureDefinition/data-absent-reason\", \"valueCode\": \"unknown\"}]}}", true),
      Arguments.of("primitives with only an extension, different", PAT + ", \"_birthDate\": {\"extension\": [{\"url\": \"http://hl7.org/fhir/StructureDefinition/data-absent-reason\", \"valueCode\": \"unknown\"}]}}",
          PAT + ", \"_birthDate\": {\"extension\": [{\"url\": \"http://hl7.org/fhir/StructureDefinition/data-absent-reason\", \"valueCode\": \"masked\"}]}}", false),
      Arguments.of("a date with a value, and one with only an extension", PAT + ", \"birthDate\": \"2020-01-01\"}",
          PAT + ", \"_birthDate\": {\"extension\": [{\"url\": \"http://hl7.org/fhir/StructureDefinition/data-absent-reason\", \"valueCode\": \"unknown\"}]}}", false),
      Arguments.of("a date with a value and an extension, and one with only the extension", PAT + ", \"birthDate\": \"2020-01-01\", \"_birthDate\": {\"extension\": [{\"url\": \"http://hl7.org/fhir/StructureDefinition/data-absent-reason\", \"valueCode\": \"unknown\"}]}}",
          PAT + ", \"_birthDate\": {\"extension\": [{\"url\": \"http://hl7.org/fhir/StructureDefinition/data-absent-reason\", \"valueCode\": \"unknown\"}]}}", false),
      Arguments.of("a primitive with a value and an extension, and one with just the value", PAT + ", \"birthDate\": \"1980\", \"_birthDate\": {\"extension\": [{\"url\": \"http://example.org/e\", \"valueString\": \"x\"}]}}",
          PAT + ", \"birthDate\": \"1980\"}", false),
      Arguments.of("repeating primitives with an extension on one repeat", PAT + ", \"name\": [{\"given\": [\"A\", \"B\"], \"_given\": [null, {\"extension\": [{\"url\": \"http://example.org/e\", \"valueString\": \"x\"}]}]}]}",
          PAT + ", \"name\": [{\"given\": [\"A\", \"B\"], \"_given\": [null, {\"extension\": [{\"url\": \"http://example.org/e\", \"valueString\": \"x\"}]}]}]}", true),
      Arguments.of("the extension on a different repeat", PAT + ", \"name\": [{\"given\": [\"A\", \"B\"], \"_given\": [null, {\"extension\": [{\"url\": \"http://example.org/e\", \"valueString\": \"x\"}]}]}]}",
          PAT + ", \"name\": [{\"given\": [\"A\", \"B\"], \"_given\": [{\"extension\": [{\"url\": \"http://example.org/e\", \"valueString\": \"x\"}]}, null]}]}", false),
      Arguments.of("element ids on a datatype differ", OBS.replace("\"text\": \"t\"", "\"id\": \"a\", \"text\": \"t\"") + "}", OBS.replace("\"text\": \"t\"", "\"id\": \"b\", \"text\": \"t\"") + "}", false),
      Arguments.of("an element id on a primitive", PAT + ", \"birthDate\": \"1980\", \"_birthDate\": {\"id\": \"x\"}}", PAT + ", \"birthDate\": \"1980\"}", false),
      Arguments.of("resource ids differ", PAT + "}", "{\"resourceType\": \"Patient\", \"id\": \"p2\"}", false),
      Arguments.of("meta differs", PAT + ", \"meta\": {\"versionId\": \"1\"}}", PAT + ", \"meta\": {\"versionId\": \"2\"}}", false),
      Arguments.of("same contained resource", PAT + ", \"contained\": [{\"resourceType\": \"Organization\", \"id\": \"o\", \"name\": \"x\"}]}", PAT + ", \"contained\": [{\"resourceType\": \"Organization\", \"id\": \"o\", \"name\": \"x\"}]}", true),
      Arguments.of("contained resource ids differ", PAT + ", \"contained\": [{\"resourceType\": \"Organization\", \"id\": \"o\", \"name\": \"x\"}]}", PAT + ", \"contained\": [{\"resourceType\": \"Organization\", \"id\": \"q\", \"name\": \"x\"}]}", false),
      Arguments.of("contained resources of different types", PAT + ", \"contained\": [{\"resourceType\": \"Organization\", \"id\": \"o\"}]}", PAT + ", \"contained\": [{\"resourceType\": \"Practitioner\", \"id\": \"o\"}]}", false),
      Arguments.of("same bundle", "{\"resourceType\": \"Bundle\", \"type\": \"collection\", \"entry\": [{\"fullUrl\": \"urn:uuid:1\", \"resource\": " + PAT + ", \"active\": true}}]}",
          "{\"resourceType\": \"Bundle\", \"type\": \"collection\", \"entry\": [{\"fullUrl\": \"urn:uuid:1\", \"resource\": " + PAT + ", \"active\": true}}]}", true),
      Arguments.of("bundles that differ in an entry resource", "{\"resourceType\": \"Bundle\", \"type\": \"collection\", \"entry\": [{\"fullUrl\": \"urn:uuid:1\", \"resource\": " + PAT + ", \"active\": true}}]}",
          "{\"resourceType\": \"Bundle\", \"type\": \"collection\", \"entry\": [{\"fullUrl\": \"urn:uuid:1\", \"resource\": " + PAT + ", \"active\": false}}]}", false),
      Arguments.of("same narrative", PAT + ", \"text\": {\"status\": \"generated\", \"div\": \"<div xmlns=\\\"http://www.w3.org/1999/xhtml\\\"><p>Hello</p></div>\"}}",
          PAT + ", \"text\": {\"status\": \"generated\", \"div\": \"<div xmlns=\\\"http://www.w3.org/1999/xhtml\\\"><p>Hello</p></div>\"}}", true),
      Arguments.of("narratives differ", PAT + ", \"text\": {\"status\": \"generated\", \"div\": \"<div xmlns=\\\"http://www.w3.org/1999/xhtml\\\"><p>Hello</p></div>\"}}",
          PAT + ", \"text\": {\"status\": \"generated\", \"div\": \"<div xmlns=\\\"http://www.w3.org/1999/xhtml\\\"><p>Goodbye</p></div>\"}}", false),
      Arguments.of("decimals with different precision", OBS + ", \"valueQuantity\": {\"value\": 1.0}}", OBS + ", \"valueQuantity\": {\"value\": 1.00}}", false),
      Arguments.of("the same instant in different timezones (dates compare as dates)", OBS + ", \"effectiveDateTime\": \"2020-01-01T10:00:00+10:00\"}", OBS + ", \"effectiveDateTime\": \"2020-01-01T00:00:00Z\"}", true),
      Arguments.of(DIFFERENT_PRECISION + "dateTimes", OBS + ", \"effectiveDateTime\": \"2020-01-01\"}", OBS + ", \"effectiveDateTime\": \"2020-01-01T00:00:00Z\"}", false),
      Arguments.of(DIFFERENT_PRECISION + "dates 2020 and 2020-01", PAT + ", \"birthDate\": \"2020\"}", PAT + ", \"birthDate\": \"2020-01\"}", false)
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("resourcePairs")
  void resources(String what, String json1, String json2, boolean expected) throws IOException {
    checkAllCombinations(what, expected, parseElement(json1), parseElement(json2), parseObject(json1), parseObject(json2),
        !what.startsWith(DIFFERENT_PRECISION));
  }

  /**
   * The generated classes, compared with each other, compare dates as java.util.Date values: 2020 equals 2020-01 (both
   * are the start of 2020), and a date with no timezone is read in the JVM's default timezone, so whether 2020-01-01
   * equals 2020-01-01T00:00:00Z depends on the machine (it does in UTC). The element model uses the FHIRPath rules, where
   * different precisions are never equal. So for these pairs, object - object isn't checked
   */
  private static final String DIFFERENT_PRECISION = "different precision: ";

  private static Element parseElement(String json) throws IOException {
    return Manager.parse(context, new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), FhirFormat.JSON);
  }

  private static Resource parseObject(String json) throws IOException {
    return new JsonParser().parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
  }

  /**
   * e1 and o1 are the same content (as an element and an object), and so are e2 and o2. Every way of comparing the
   * first with the second, in both directions, must give the expected answer
   */
  private void checkAllCombinations(String what, boolean expected, Base e1, Base e2, Base o1, Base o2) {
    checkAllCombinations(what, expected, e1, e2, o1, o2, true);
  }

  private void checkAllCombinations(String what, boolean expected, Base e1, Base e2, Base o1, Base o2, boolean checkObjectObject) {
    Assertions.assertEquals(expected, Base.compareDeep(e1, e2, false), what + ": element - element");
    Assertions.assertEquals(expected, Base.compareDeep(e2, e1, false), what + ": element - element, reversed");
    if (checkObjectObject) {
      Assertions.assertEquals(expected, Base.compareDeep(o1, o2, false), what + ": object - object");
      Assertions.assertEquals(expected, Base.compareDeep(o2, o1, false), what + ": object - object, reversed");
    }
    Assertions.assertEquals(expected, Base.compareDeep(e1, o2, false), what + ": element - object");
    Assertions.assertEquals(expected, Base.compareDeep(o2, e1, false), what + ": object - element");
    Assertions.assertEquals(expected, Base.compareDeep(o1, e2, false), what + ": object - element (2)");
    Assertions.assertEquals(expected, Base.compareDeep(e2, o1, false), what + ": element - object (2)");
    // and the same content in the two models is always equal
    Assertions.assertTrue(Base.compareDeep(e1, o1, false), what + ": the element and object forms of the first are equal");
    Assertions.assertTrue(Base.compareDeep(o2, e2, false), what + ": the element and object forms of the second are equal");
  }
}
