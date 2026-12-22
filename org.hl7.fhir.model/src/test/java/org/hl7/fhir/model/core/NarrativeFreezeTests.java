package org.hl7.fhir.model.core;

import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.Narrative.NarrativeStatus;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.utilities.Tuple;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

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

  /** the values of a div (as FHIRPath reads it) are its HTML, which has line breaks that aren't in the div */
  @Test
  void testFrozenNarrativeWithBlocksHasAValue() {
    Patient patient = patientWithNarrative();
    XhtmlNode ul = patient.getText().getDiv().ul();
    ul.li().tx("one");
    ul.li().tx("two");
    String value = new XhtmlType(patient.getText()).primitiveValue();
    int count = ul.getChildNodes().size();
    patient.freeze();

    XhtmlType div = (XhtmlType) patient.getText().getNamedValue("div", true)[0];
    Assertions.assertEquals(value, div.primitiveValue());
    Assertions.assertTrue(value.contains("</li>\r\n<li>"), value);
    Assertions.assertEquals(count, ul.getChildNodes().size());
  }

  @Test
  void testFreezingUserDataFreezesTheNarrative() {
    Patient patient = patientWithNarrative();
    patient.freezeUserData();
    Assertions.assertTrue(patient.getText().getDiv().isFrozen());
    Assertions.assertTrue(patient.getText().isUserDataFrozen());

    patient.unfreeze();
    Assertions.assertFalse(patient.getText().getDiv().isFrozen());
    Assertions.assertFalse(patient.getText().isUserDataFrozen());
  }

  /** hasDiv() is false for a div with nothing in it, but it's still part of the narrative */
  @Test
  void testFreezingReachesAnEmptyDiv() {
    Patient patient = new Patient(ModelContext.minimalContext());
    XhtmlNode div = new XhtmlNode(NodeType.Element, "div");
    patient.getText().setDiv(div);
    Assertions.assertFalse(patient.getText().hasDiv());
    patient.freeze();
    Assertions.assertTrue(div.isFrozen());
    patient.unfreeze();
    Assertions.assertFalse(div.isFrozen());
  }

  @Test
  void testDivCreatedByAFrozenNarrativeIsFrozen() {
    Patient patient = new Patient(ModelContext.minimalContext());
    patient.getText().setStatus(NarrativeStatus.EMPTY);
    patient.freeze();
    XhtmlNode div = patient.getText().getDiv();
    Assertions.assertTrue(div.isFrozen());
    Assertions.assertThrows(IllegalStateException.class, () -> div.tx("lost"));
  }

  @Test
  void testDivPropertyOfAFrozenNarrativeIsFrozen() {
    Patient patient = patientWithNarrative();
    patient.freeze();
    XhtmlType div = (XhtmlType) patient.getText().getNamedValue("div", true)[0];
    Assertions.assertTrue(div.isFrozen());
    Assertions.assertThrows(IllegalStateException.class, () -> div.setProperty("value", new StringType("<div>other</div>")));
    Assertions.assertThrows(IllegalStateException.class, () -> div.setXhtml(new XhtmlNode(NodeType.Element, "div")));
    Assertions.assertEquals("Max Muster", patient.getText().getDiv().allText().trim());
  }

  /** an XhtmlType is a view of a narrative: its copy is a view of a copy, so nothing done to the copy reaches the narrative */
  @Test
  void testCopyOfADivIsItsOwn() {
    Patient patient = patientWithNarrative();
    XhtmlType div = (XhtmlType) patient.getText().getNamedValue("div", true)[0];
    XhtmlType copy = div.copy(Base.COPY_NOTHING);
    Assertions.assertEquals(div.primitiveValue(), copy.primitiveValue());

    copy.getXhtml().tx("more");
    Assertions.assertFalse(patient.getText().getDiv().allText().contains("more"));
    copy.freeze();
    Assertions.assertFalse(patient.getText().getDiv().isFrozen());

    // and a copy of a frozen one can be changed
    patient.freeze();
    XhtmlType another = div.copy(Base.COPY_NOTHING);
    another.getXhtml().tx("more");
    Assertions.assertTrue(another.primitiveValue().contains("more"));
    Assertions.assertNull(new XhtmlType().copy(Base.COPY_NOTHING).getPlace());
  }

  @Test
  void testFreezingACopiedTupleLeavesTheNarrativeAlone() {
    Patient patient = patientWithNarrative();
    Tuple tuple = new Tuple();
    tuple.addProperty("div", List.of(patient.getText().getNamedValue("div", true)[0]));
    Base copy = tuple.copy(Base.COPY_NOTHING);
    copy.freeze();
    Assertions.assertFalse(patient.getText().getDiv().isFrozen());
    Assertions.assertEquals("Max Muster", ((XhtmlType) copy.getNamedValue("div", true)[0]).getXhtml().allText().trim());
  }
}
