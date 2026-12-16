package org.hl7.fhir.r4.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.Stream;

import org.hl7.fhir.r4.context.BaseWorkerContext;
import org.hl7.fhir.r4.context.IWorkerContext;
import org.hl7.fhir.r4.fhirpath.FHIRPathEngine;
import org.hl7.fhir.r4.formats.JsonParser;
import org.hl7.fhir.r4.model.Base;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.test.utils.TestingUtilities;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * core #2664: memberOf() against a value set whose code system isn't available, but whose expansion has the code
 * (as in the WHO SMART Guidelines packages). The Coding form threw a NullPointerException; it's now the same as the
 * CodeableConcept form
 */
class MemberOfExpansionTests {

  private static final String VS_URL = "http://example.org/fhir/ValueSet/r4-2664";

  private static IWorkerContext ctxt;
  private static Resource obs;

  @BeforeAll
  static void setUp() throws Exception {
    ctxt = TestingUtilities.context();
    ((BaseWorkerContext) ctxt).setCanRunWithoutTerminology(true);
    JsonParser json = new JsonParser();
    ctxt.cacheResource(json.parse("{\"resourceType\":\"ValueSet\",\"url\":\"" + VS_URL + "\",\"status\":\"active\","
      + "\"compose\":{\"include\":[{\"system\":\"http://example.org/cs-2664\",\"concept\":[{\"code\":\"A\"}]}]},"
      + "\"expansion\":{\"timestamp\":\"2026-01-01T00:00:00Z\",\"contains\":[{\"system\":\"http://example.org/cs-2664\",\"code\":\"A\"}]}}"));
    obs = json.parse("{\"resourceType\":\"Observation\",\"status\":\"final\","
      + "\"code\":{\"coding\":[{\"system\":\"http://example.org/cs-2664\",\"code\":\"A\"}]}}");
  }

  private static Stream<Arguments> cases() {
    return Stream.of(
      Arguments.of("Observation.code.memberOf('" + VS_URL + "')", "true"),
      Arguments.of("Observation.code.coding.memberOf('" + VS_URL + "')", "true"),
      Arguments.of("Observation.code memberOf '" + VS_URL + "'", "true"),
      Arguments.of("Observation.code.coding memberOf '" + VS_URL + "'", "true")
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void memberOf(String expression, String expected) {
    FHIRPathEngine fp = new FHIRPathEngine(ctxt);
    List<Base> res = fp.evaluate(obs, expression);
    assertEquals(expected, res.isEmpty() ? "{}" : res.get(0).primitiveValue());
  }
}
