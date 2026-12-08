package org.hl7.fhir.test;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import org.hl7.fhir.services.liquid.LiquidEngine;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.hl7.fhir.utilities.xhtml.XhtmlParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * LiquidEngine.replaceInHtml runs on narrative the author wrote (the IG publisher puts in {{site.data.fhir.path}} before
 * validation): in a URL, only the values put in are escaped, so the validator still sees what the author wrote
 */
class LiquidReplaceInHtmlTests {

  @Test
  void testOnlySubstitutedValuesAreEscaped() throws IOException {
    XhtmlNode x = new XhtmlParser().parseFragment("<div xmlns=\"http://www.w3.org/1999/xhtml\">"
        + "<a href=\"{{site.data.fhir.path}}a b.html\">x</a><img src=\"{{v}}\" alt=\"\"/><span title=\"{{site.data.fhir.path}}\">t</span> {{v}}</div>");
    Map<String, String> vars = new HashMap<>();
    vars.put("{{site.data.fhir.path}}", "http://hl7.org/fhir/{x}/");
    vars.put("{{v}}", "a b");
    Assertions.assertTrue(new LiquidEngine(TestingUtilities.getSharedWorkerContext(), null).replaceInHtml(x, vars));
    // the author's space is left for the validator to find; the value put in is escaped
    Assertions.assertEquals("http://hl7.org/fhir/%7Bx%7D/a b.html", x.getElement("a").getAttribute("href"));
    Assertions.assertEquals("a%20b", x.getElement("img").getAttribute("src"));
    // not a URL: as it is
    Assertions.assertEquals("http://hl7.org/fhir/{x}/", x.getElement("span").getAttribute("title"));
    Assertions.assertEquals("a b", x.getChildNodes().get(x.getChildNodes().size() - 1).getContent().trim());
  }
}
