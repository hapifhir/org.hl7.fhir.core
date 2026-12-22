package org.hl7.fhir.model.core;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.Narrative.NarrativeStatus;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;

/**
 * Freezing a resource freezes its narrative's XHTML, through the XhtmlType that the Narrative presents as its
 * div child; unfreezing it unfreezes the XHTML, and neither adds a div that wasn't there
 */
class NarrativeFreezeTests {

  private static Patient patientWithNarrative() {
    Patient patient = new Patient(ModelContext.minimalContext());
    XhtmlNode div = new XhtmlNode(NodeType.Element, "div");
    div.para().tx("Max Muster");
    patient.getText().setStatus(NarrativeStatus.GENERATED).setDiv(div);
    return patient;
  }

  @Test
  void testFreezingAResourceFreezesItsNarrative() throws IOException {
    Patient patient = patientWithNarrative();
    patient.freeze();

    XhtmlNode div = patient.getText().getDiv();
    Assertions.assertTrue(div.isFrozen());
    Assertions.assertTrue(div.getChildNodes().get(0).isFrozen());
    Assertions.assertThrows(IllegalStateException.class, () -> div.tx("more"));
    Assertions.assertThrows(IllegalStateException.class, () -> div.getChildNodes().get(0).setAttribute("class", "x"));
    Assertions.assertThrows(IllegalStateException.class, () -> patient.getText().setDiv(new XhtmlNode(NodeType.Element, "div")));

    // a frozen resource can still be written
    String json = new JsonParser(ModelContext.minimalContext()).composeString(patient);
    Assertions.assertTrue(json.contains("Max Muster"), json);
    Assertions.assertTrue(json.contains("<div xmlns=\\\"http://www.w3.org/1999/xhtml\\\">"), json);
  }

  @Test
  void testComposingDoesntChangeTheNarrative() throws IOException {
    Patient patient = patientWithNarrative();
    String json = new JsonParser(ModelContext.minimalContext()).composeString(patient);
    // the namespace is in the output, not added to the div
    Assertions.assertTrue(json.contains("<div xmlns=\\\"http://www.w3.org/1999/xhtml\\\">"), json);
    Assertions.assertNull(patient.getText().getDiv().getNsDecl());
  }

  @Test
  void testUnfreezingAResourceUnfreezesItsNarrative() {
    Patient patient = patientWithNarrative();
    patient.freeze();
    patient.unfreeze();

    XhtmlNode div = patient.getText().getDiv();
    Assertions.assertFalse(div.isFrozen());
    div.tx("more");
    Assertions.assertTrue(div.allText().endsWith("more"), div.allText());
  }

  @Test
  void testFreezingDoesntAddADiv() {
    Patient patient = new Patient(ModelContext.minimalContext());
    patient.getText().setStatus(NarrativeStatus.EMPTY);
    patient.freeze();
    Assertions.assertNull(patient.getText().div);
    patient.unfreeze();
    Assertions.assertNull(patient.getText().div);
  }

  @Test
  void testCopyOfAFrozenResourceHasAnUnfrozenNarrative() {
    Patient patient = patientWithNarrative();
    patient.freeze();
    Patient copy = patient.copy(Base.COPY_ALL);

    XhtmlNode div = copy.getText().getDiv();
    Assertions.assertFalse(div.isFrozen());
    div.tx("more");
    Assertions.assertFalse(patient.getText().getDiv().allText().contains("more"));
  }
}
