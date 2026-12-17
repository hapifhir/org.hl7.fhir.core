package org.hl7.fhir.r4.utils.client.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.hl7.fhir.r4.formats.IParser;
import org.hl7.fhir.r4.formats.JsonParser;
import org.hl7.fhir.r4.formats.XmlParser;
import org.hl7.fhir.r4.model.CodeSystem;
import org.hl7.fhir.r4.model.Narrative;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.ValueSet;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A resource sent to a terminology server (noXhtml) goes without its narrative: not even the
 * text element, in the resource or in what it contains. A code system in an IG can carry
 * megabytes of narrative, which the server has no use for.
 */
class ByteUtilsNarrativeTest {

  private static Narrative narrative(String text) {
    Narrative n = new Narrative();
    n.setStatus(Narrative.NarrativeStatus.GENERATED);
    XhtmlNode div = new XhtmlNode(NodeType.Element, "div");
    div.addText(text);
    n.setDiv(div);
    return n;
  }

  private static Parameters request() {
    CodeSystem cs = new CodeSystem();
    cs.setUrl("http://example.org/cs");
    cs.setText(narrative("all the concepts, as a table"));
    cs.addConcept().setCode("a").setDisplay("A");
    ValueSet vs = new ValueSet();
    vs.setId("vs");
    vs.setText(narrative("a contained value set"));
    cs.addContained(vs);
    Parameters p = new Parameters();
    p.addParameter().setName("tx-resource").setResource(cs);
    return p;
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void narrativeLeftOutForTerminologyOperations(boolean isJson) throws Exception {
    byte[] sent = ByteUtils.resourceToByteArray(request(), false, isJson, true);
    String text = new String(sent, StandardCharsets.UTF_8);
    assertFalse(text.contains("all the concepts"));
    assertFalse(text.contains("a contained value set"));
    assertFalse(text.contains("div"));
    assertFalse(text.contains("Narrative"));

    IParser parser = isJson ? new JsonParser() : new XmlParser();
    Parameters back = (Parameters) parser.parse(new ByteArrayInputStream(sent));
    CodeSystem cs = (CodeSystem) back.getParameterFirstRep().getResource();
    assertFalse(cs.hasText());
    assertFalse(((ValueSet) cs.getContained().get(0)).hasText());
    assertEquals("A", cs.getConceptFirstRep().getDisplay());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void narrativeKeptOtherwise(boolean isJson) throws Exception {
    String text = new String(ByteUtils.resourceToByteArray(request(), false, isJson, false), StandardCharsets.UTF_8);
    assertTrue(text.contains("all the concepts"));
    assertTrue(text.contains("a contained value set"));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void suppressedNarrativeIsAValidPlaceholder(boolean isJson) throws Exception {
    IParser composer = isJson ? new JsonParser() : new XmlParser();
    composer.setSuppressXhtml("Narrative removed");
    String text = composer.composeString(request());
    assertFalse(text.contains("all the concepts"));
    IParser parser = isJson ? new JsonParser() : new XmlParser();
    Parameters back = (Parameters) parser.parse(text);
    CodeSystem cs = (CodeSystem) back.getParameterFirstRep().getResource();
    assertEquals("div", cs.getText().getDiv().getName());
  }
}
