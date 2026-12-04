package org.hl7.fhir.r4.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.List;

import org.hl7.fhir.r4.context.SimpleWorkerContext;
import org.hl7.fhir.r4.fhirpath.FHIRPathEngine;
import org.hl7.fhir.r4.model.Base;
import org.hl7.fhir.r4.model.Narrative;
import org.hl7.fhir.r4.model.XhtmlType;
import org.hl7.fhir.utilities.xhtml.XhtmlParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * htmlChecks() on content inside a &lt;p&gt;: a &lt;p&gt; can contain only inline content. The same cases are in
 * the shared FHIRPath suites for R5 and R6 (htmlTest05 to htmlTest07), but they can't be run there for R4: in the R4
 * model, Narrative.getProperty returns div as a StringType, so text.div.htmlChecks() is always false. These tests
 * evaluate htmlChecks() on an XhtmlType directly instead.
 */
class FHIRPathHtmlChecksTests {

  private static FHIRPathEngine fp;

  @BeforeAll
  static void setUp() throws IOException {
    fp = new FHIRPathEngine(SimpleWorkerContext.fromNothing());
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', value = {
    "<p>Hello</p>|true",
    "<p>Some <b>bold</b> and a <a href=\"http://example.org/\">link</a></p>|true",
    "<p>Outer <p>inner</p></p>|false",
    "<p><table><tr><td>x</td></tr></table></p>|false"
  })
  void htmlChecksInsideParagraph(String content, boolean expected) throws IOException {
    Narrative narrative = new Narrative();
    narrative.setDiv(new XhtmlParser().parseFragment("<div xmlns=\"http://www.w3.org/1999/xhtml\">" + content + "</div>"));

    List<Base> result = fp.evaluate(new XhtmlType(narrative), "htmlChecks()");

    assertEquals(1, result.size());
    assertEquals(Boolean.toString(expected), result.get(0).primitiveValue());
  }
}
