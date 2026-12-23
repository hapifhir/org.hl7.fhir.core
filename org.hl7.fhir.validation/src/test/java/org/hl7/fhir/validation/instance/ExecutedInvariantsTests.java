package org.hl7.fhir.validation.instance;

import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.services.validation.ValidatorSession;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.ValidationEngine;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.ValidationFrame.ExecutedInvariant;
import org.hl7.fhir.validation.tests.utilities.TestUtilities;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The results of the invariants are kept for the validation call that executed them, and not on the elements after it */
class ExecutedInvariantsTests {

  // pat-1: a contact has details or a reference to an organization
  private static final String PATIENT = "{\"resourceType\":\"Patient\",\"contact\":[{\"gender\":\"male\"}]}";

  private static ValidationEngine engine;

  @BeforeAll
  static void setUp() throws Exception {
    engine = TestUtilities.getValidationEngineNoTxServer("hl7.fhir.r5.core#5.0.0", "5.0.0");
  }

  @Test
  void resultsAreOnTheFrameAndNotOnTheElements() throws Exception {
    Element patient = parse();
    ValidationFrame frame = validate(patient);

    Element contact = patient.getChildrenByName("contact").get(0);
    assertTrue(frame.getExecutedInvariants(contact).values().stream().flatMap(List::stream).anyMatch(m -> m.getMessage().contains("pat-1")));
    assertNoMaps(patient);
  }

  @Test
  void anInvariantThatWasExecutedInTheCallIsNotExecutedAgain() throws Exception {
    Element patient = parse();
    Element contact = patient.getChildrenByName("contact").get(0);
    Map<ExecutedInvariant, List<ValidationMessage>> executed = validate(patient).getExecutedInvariants(contact);

    ValidationFrame frame = frame();
    executed.keySet().forEach(invariant -> frame.getExecutedInvariants(contact).put(invariant, new ArrayList<>()));
    engine.getValidator(FhirFormat.JSON).validate(frame, "Patient", patient);

    assertTrue(pat1(frame).isEmpty(), "the results on the frame say that pat-1 is met");
  }

  @Test
  void aFailureThatWasFoundInTheCallIsReportedAgain() throws Exception {
    Element patient = parse();
    Element contact = patient.getChildrenByName("contact").get(0);
    Map<ExecutedInvariant, List<ValidationMessage>> executed = validate(patient).getExecutedInvariants(contact);

    ValidationFrame frame = frame();
    executed.forEach((invariant, messages) -> frame.getExecutedInvariants(contact).put(invariant, messages));
    engine.getValidator(FhirFormat.JSON).validate(frame, "Patient", patient);

    assertEquals(1, pat1(frame).size());
    ValidationMessage found = executed.values().stream().flatMap(List::stream).filter(m -> m.getMessage().contains("pat-1")).findFirst().orElseThrow();
    assertTrue(frame.getErrors().stream().anyMatch(m -> m == found), "the message is the one that was on the frame");
  }

  @Test
  void validatingTheSameElementsAgainGivesTheSameMessages() throws Exception {
    Element patient = parse();
    List<String> first = pat1(validate(patient));
    List<String> second = pat1(validate(patient));
    assertEquals(1, first.size());
    assertEquals(first, second);
  }

  private static List<String> pat1(ValidationFrame frame) {
    return frame.getErrors().stream().map(ValidationMessage::getMessage).filter(m -> m.contains("pat-1")).toList();
  }

  private static Element parse() throws Exception {
    return Manager.parseSingle(engine.getContext(), new ByteArrayInputStream(PATIENT.getBytes(StandardCharsets.UTF_8)), FhirFormat.JSON);
  }

  private static ValidationFrame frame() throws Exception {
    return new ValidationFrame(engine.getValidatorSettings(), new ValidatorSession(), new ArrayList<>());
  }

  private static ValidationFrame validate(Element element) throws Exception {
    ValidationFrame frame = frame();
    engine.getValidator(FhirFormat.JSON).validate(frame, "Patient", element);
    return frame;
  }

  private static void assertNoMaps(Element element) {
    for (Object value : element.getUserDataSnapshot().values()) {
      assertFalse(value instanceof Map, () -> element.getPath() + ": " + value);
    }
    for (Element child : element.getChildList()) {
      assertNoMaps(child);
    }
  }
}
