package org.hl7.fhir.r4b.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.stream.Collectors;

import org.hl7.fhir.r4b.context.IWorkerContext;
import org.hl7.fhir.r4b.fhirpath.FHIRPathEngine;
import org.hl7.fhir.r4b.model.Base;
import org.hl7.fhir.r4b.model.Observation;
import org.hl7.fhir.r4b.model.StringType;
import org.hl7.fhir.r4b.test.utils.TestingUtilities;
import org.hl7.fhir.exceptions.PathEngineException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Type names in is/as/ofType with a context that can't list its type names: HAPI's HapiWorkerContext throws
 * UnsupportedOperationException (HAPI-0280) from getTypeNames(), and HAPI's FhirPathR4B turns case-insensitive type
 * names on (setDoNotEnforceAsCaseSensitive(true))
 */
class FHIRPathTypeNamesContextTests {

  /** the test context, except that getTypeNames() throws, as HAPI's does */
  private static IWorkerContext hapiLikeContext() {
    IWorkerContext real = TestingUtilities.context();
    return (IWorkerContext) Proxy.newProxyInstance(IWorkerContext.class.getClassLoader(), new Class<?>[] { IWorkerContext.class },
      (proxy, method, args) -> {
        if ("getTypeNames".equals(method.getName())) {
          throw new UnsupportedOperationException("HAPI-0280: ");
        }
        try {
          return method.invoke(real, args);
        } catch (InvocationTargetException e) {
          throw e.getCause();
        }
      });
  }

  @ParameterizedTest(name = "{0}, case insensitive: {1}")
  @CsvSource(delimiter = '|', value = {
    "Observation.value.as(string)|false|x",
    "Observation.value.as(FHIR.string)|false|x",
    "Observation.value.as(String)|false|",
    "Observation.value.as(string)|true|x",
    "Observation.value.as(String)|true|x",
    "Observation.value.as(FHIR.String)|true|x",
    "Observation.value.ofType(String)|true|x",
    "(Observation.value is String)|true|true",
    "(Observation.value is String)|false|false"
  })
  void typeNamesWithAContextThatCantListThem(String expression, boolean caseInsensitive, String expected) {
    FHIRPathEngine fp = new FHIRPathEngine(hapiLikeContext());
    fp.setDoNotEnforceAsCaseSensitive(caseInsensitive);
    Observation obs = new Observation();
    obs.setValue(new StringType("x"));
    assertEquals(expected == null ? "" : expected, values(fp.evaluate(obs, expression)));
  }

  /** FHIR.String, case sensitive, is no type at all: an error, as for any unknown type name */
  @Test
  void anUnknownQualifiedTypeNameIsAnError() {
    FHIRPathEngine fp = new FHIRPathEngine(hapiLikeContext());
    Observation obs = new Observation();
    obs.setValue(new StringType("x"));
    assertThrows(PathEngineException.class, () -> fp.evaluate(obs, "Observation.value.as(FHIR.String)"));
  }

  private static String values(List<Base> list) {
    return list.stream().map(Base::primitiveValue).collect(Collectors.joining(","));
  }
}
