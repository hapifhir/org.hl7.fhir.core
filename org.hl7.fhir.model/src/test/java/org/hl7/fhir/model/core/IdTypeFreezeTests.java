package org.hl7.fhir.model.core;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.core.formats.XmlParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * An IdType made from parts builds its value when the parts are set, not on first read: getValue() mustn't
 * write, because the id may be frozen by the time it's read.
 *
 * The cases supply the id rather than passing it: JUnit makes the test's display name from each argument's
 * toString(), and IdType.toString() reads the value, which would hide a write on first read
 */
class IdTypeFreezeTests {

  static Stream<Arguments> parts() {
    return Stream.of(
      Arguments.of(Named.of("Patient/123", (Supplier<IdType>) () -> new IdType("Patient", "123")), "Patient/123"),
      Arguments.of(Named.of("Patient/123", (Supplier<IdType>) () -> new IdType("Patient", 123L)), "Patient/123"),
      Arguments.of(Named.of("Patient/123/_history/2", (Supplier<IdType>) () -> new IdType("Patient", "123", "2")), "Patient/123/_history/2"),
      Arguments.of(Named.of("http://example.org/fhir/Patient/123/_history/2", (Supplier<IdType>) () -> new IdType("http://example.org/fhir", "Patient", "123", "2")), "http://example.org/fhir/Patient/123/_history/2"),
      Arguments.of(Named.of("http://example.org/fhir/Patient/123", (Supplier<IdType>) () -> new IdType("http://example.org/fhir/", "Patient", "123", null)), "http://example.org/fhir/Patient/123"),
      Arguments.of(Named.of("#c1", (Supplier<IdType>) () -> new IdType((String) null, null, "#c1", null)), "#c1"),
      Arguments.of(Named.of("urn:uuid:4f3c4b6e-1d0a-4b8e-9a0e-2a7c6d7d9f10", (Supplier<IdType>) () -> new IdType((String) null, null, "urn:uuid:4f3c4b6e-1d0a-4b8e-9a0e-2a7c6d7d9f10", null)), "urn:uuid:4f3c4b6e-1d0a-4b8e-9a0e-2a7c6d7d9f10"),
      Arguments.of(Named.of("Observation/o1/_history/3", (Supplier<IdType>) () -> (IdType) new IdType().setParts(null, "Observation", "o1", "3")), "Observation/o1/_history/3"),
      Arguments.of(Named.of("Patient/123", (Supplier<IdType>) () -> new IdType("http://example.org/fhir/Patient/123/_history/2").toUnqualifiedVersionless()), "Patient/123"),
      Arguments.of(Named.of("Patient/123", (Supplier<IdType>) () -> new IdType("Patient/123/_history/2").toVersionless()), "Patient/123"),
      Arguments.of(Named.of("Patient/123/_history/5", (Supplier<IdType>) () -> new IdType("Patient/123").withVersion("5")), "Patient/123/_history/5")
    );
  }

  @ParameterizedTest
  @MethodSource("parts")
  void testFrozenIdFromPartsCanBeRead(Supplier<IdType> id, String expected) {
    IdType idType = id.get();
    idType.freeze();
    Assertions.assertEquals(expected, idType.getValue());
    Assertions.assertEquals(expected, idType.getValueAsString());
    Assertions.assertEquals(expected, idType.asStringValue());
  }

  @Test
  void testSetPartsOnAFrozenIdFails() {
    IdType id = new IdType("Patient", "123");
    id.freeze();
    Assertions.assertThrows(IllegalStateException.class, () -> id.setParts(null, "Patient", "456", null));
    Assertions.assertEquals("Patient/123", id.getValue());
  }

  @Test
  void testFrozenResourceWithIdFromPartsComposes() throws IOException {
    Patient patient = new Patient(ModelContext.minimalContext());
    patient.setIdElement(new IdType("Patient", "123", "2"));
    patient.addName().setFamily("Muster");
    patient.freeze();

    String json = new JsonParser(ModelContext.minimalContext()).composeString(patient);
    Assertions.assertTrue(json.contains("\"id\":\"Patient/123/_history/2\""), json);
    String xml = new XmlParser(ModelContext.minimalContext()).composeString(patient);
    Assertions.assertTrue(xml.contains("<id value=\"Patient/123/_history/2\"/>"), xml);
  }

  /** no id part: the last part of the url is taken as the type. The value is what was set, and is stored, not built on each read */
  @ParameterizedTest
  @ValueSource(strings = {"http://example.org/foo", "http://example.org/foo/_history/1", "http://example.org/"})
  void testValueOfAnUrlWithNoIdIsStored(String url) {
    IdType id = new IdType(url);
    Assertions.assertEquals(url, id.getValue());
    Assertions.assertSame(id.getValue(), id.getValue());
    Assertions.assertEquals("http://example.org", id.getBaseUrl());
    Assertions.assertNull(id.getIdPart());
    Assertions.assertEquals(url, id.copy(Base.COPY_NOTHING).getValue());
  }
}
