package org.hl7.fhir.utilities.xhtml;

import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.utilities.xml.XMLUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

class XhtmlParserTests {

  private static String nestedDiv(int depth) {
    StringBuilder b = new StringBuilder("<div xmlns=\"http://www.w3.org/1999/xhtml\">");
    for (int i = 0; i < depth; i++) b.append("<div>");
    b.append("x");
    for (int i = 0; i < depth; i++) b.append("</div>");
    b.append("</div>");
    return b.toString();
  }

  // A narrative nested far beyond MAX_XHTML_DEPTH must fail with a FHIRFormatError, never a
  // StackOverflowError from the parseElement/parseElementInner mutual recursion.
  @ParameterizedTest
  @ValueSource(ints = {600, 5000, 20000})
  void testDeeplyNestedDivFailsCleanly(int depth) {
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parse(nestedDiv(depth), "div"));
  }

  // Nesting comfortably below the limit must still parse, guarding against the cap being too tight.
  @Test
  void testModeratelyNestedDivStillParses() throws FHIRFormatError, IOException {
    Assertions.assertNotNull(new XhtmlParser().parse(nestedDiv(100), "div"));
  }

  // parseNode(XmlPullParser) - reached from the XML formats parsers - has no depth counter at
  // all, unlike parseElement/parseElementInner above. A deeply nested narrative recurses until
  // the stack is exhausted instead of failing with a FHIRFormatError.
  @Test
  void testDeeplyNestedDivFailsCleanlyFromPullParser() throws Exception {
    XmlPullParserFactory factory =
        XmlPullParserFactory.newInstance(System.getProperty(XmlPullParserFactory.PROPERTY_NAME), null);
    factory.setNamespaceAware(true);
    factory.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
    XmlPullParser xpp = factory.newPullParser();
    xpp.setInput(new ByteArrayInputStream(nestedDiv(20000).getBytes(StandardCharsets.UTF_8)), "UTF-8");
    while (xpp.next() != XmlPullParser.START_TAG) {
      // skip to the root element
    }
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parseHtmlNode(xpp));
  }

  // parseNode(Element, String) - the DOM walker reached from the element-model XML parsers - has
  // the same gap. 600 is over MAX_XHTML_DEPTH but under the jdk.xml.maxElementDepth of 1000 that
  // XMLUtil.parseToDom imposes, so the DOM builder hands the tree over rather than rejecting it
  // first.
  @Test
  void testDeeplyNestedDivFailsCleanlyFromDom() throws Exception {
    Element root = XMLUtil.parseToDom(nestedDiv(600), true).getDocumentElement();
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parseHtmlNode(root));
  }

  private static final String DIV = "<div xmlns=\"http://www.w3.org/1999/xhtml\">";

  // An entity reference that runs into end-of-input must fail with a FHIRFormatError. Both
  // readUntil overloads used to test peekChar() != 0, but peekChar() returns END_OF_CHARS
  // ((char) -1) at EOF and does not consume, so the loop never terminated and appended
  // (char) -1 to the StringBuilder until the heap was exhausted. A few bytes were enough.
  @ParameterizedTest
  @ValueSource(strings = {
      DIV + "&",
      "<div xmlns=\"http://www.w3.org/1999/xhtml\" title=\"&",
  })
  void testTruncatedEntityFailsCleanly(String src) {
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parse(src, "div"));
  }

  // The same EOF path, reached where the partial entity is still resolvable, must simply
  // terminate. These parse leniently rather than throwing; the point is that they return.
  @ParameterizedTest
  @ValueSource(strings = {
      DIV + "text &amp",
      DIV + "<p>&#3",
  })
  void testTruncatedEntityTerminates(String src) throws FHIRFormatError, IOException {
    Assertions.assertNotNull(new XhtmlParser().parse(src, "div"));
  }

  // Guard the ordinary paths against an over-tight EOF check.
  @Test
  void testWellFormedEntitiesStillParse() throws FHIRFormatError, IOException {
    Assertions.assertNotNull(new XhtmlParser().parse(DIV + "a &amp; b</div>", "div"));
  }

  /**
   * Character references have to come out as a browser reads them: the validator checks the result (for a
   * javascript: link, say), and a browser runs what it reads. These are each a javascript: link to a browser
   */
  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
    "&#106;ava&#115cript:alert(1);//|javascript:alert(1);//|&#115",
    "javascript&#58alert(1);//|javascript:alert(1);//|&#58",
    "&#X6A;avascript:alert(1)|javascript:alert(1)|&#X",
    "jav&#x61script:alert(1)|javascript:alert(1)|&#x61",
    "&#x6A&#x61;vascript:alert(1)|javascript:alert(1)|&#x6A",
    "&#106avascript:alert(1)|javascript:alert(1)|&#106",
    "&#106;avascript:alert(1)|javascript:alert(1)|"
  })
  void testCharacterReferencesAsABrowserReadsThem(String href, String expected, String issue) throws IOException {
    XhtmlParser p = new XhtmlParser();
    p.setXmlMode(true);
    XhtmlNode x = p.parse(DIV + "<a href=\"" + href + "\">x</a><p>after</p></div>", null).getDocumentElement();
    Assertions.assertEquals(expected, x.getElement("a").getAttribute("href"));
    Assertions.assertNotNull(x.getElement("p")); // nothing after the reference is lost
    if (issue == null) {
      Assertions.assertTrue(p.getValidationIssues().isEmpty());
    } else {
      // not well-formed XML: an error as well
      Assertions.assertTrue(p.getValidationIssues().stream().anyMatch(sp -> issue.equals(sp.getValue())), p.getValidationIssues().toString());
    }
  }

  @Test
  void testCharacterReferenceToNothing() throws IOException {
    XhtmlParser p = new XhtmlParser();
    p.setXmlMode(true);
    XhtmlNode x = p.parse(DIV + "<a href=\"&#0;javascript:alert(1)\">x</a></div>", null).getDocumentElement();
    Assertions.assertEquals("\uFFFDjavascript:alert(1)", x.getElement("a").getAttribute("href")); // as a browser: not a scheme
    Assertions.assertFalse(p.getValidationIssues().isEmpty());
  }

  @Test
  void testLenientReferencesKeepWhatFollows() throws IOException {
    XhtmlNode x = new XhtmlParser().setMustBeWellFormed(false).parseFragment(DIV + "AT&T rocks, x &#; y, x &; y, &copy 2024<p>after</p></div>");
    Assertions.assertEquals("AT&T rocks, x &#; y, x &; y, \u00A9 2024", x.getChildNodes().get(0).getContent());
    Assertions.assertNotNull(x.getElement("p"));
  }

  @Test
  void testEntitiesStillDecode() throws IOException {
    XhtmlNode x = new XhtmlParser().parseFragment(DIV + "AT&amp;T &copy; &#169; &#xA9; a&nbsp;b &lt;b&gt;</div>");
    Assertions.assertEquals("AT&T \u00A9 \u00A9 \u00A9 a\u00A0b <b>", x.getChildNodes().get(0).getContent());
  }

  /** what a browser runs, in browser mode: each of these is a script or an event handler to a browser */
  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
    "<a href=\"javascript:alert(1)\" href=\"ok.html\">x</a>|a|href|javascript:alert(1)",
    "<img src=\"x.png\" onerror=\"alert(1)\" ONERROR=\"ok()\" alt=\"\"/>|img|onerror|alert(1)",
    "<!--><img src=\"x.png\" onerror=\"alert(2)\" alt=\"\"/>-->|img|onerror|alert(2)",
    "<!---><img src=\"x.png\" onerror=\"alert(3)\" alt=\"\"/>-->|img|onerror|alert(3)",
    "<!-- a --!><img src=\"x.png\" onerror=\"alert(4)\" alt=\"\"/>-->|img|onerror|alert(4)",
    "<![CDATA[><img src=\"x.png\" onerror=\"alert(5)\" alt=\"\"/>]]>|img|onerror|alert(5)",
    "<a href=javascript:alert(6)//x>x</a>|a|href|javascript:alert(6)//x",
    "<img/src=\"x.png\"/onerror=\"alert(7)\" alt=\"\"/>|img|onerror|alert(7)",
    "<img src=x onerror=alert(8) alt=x>|img|onerror|alert(8)",
    "<noscript><p title=\"</noscript><img src=x onerror=alert(9)>\"></p></noscript>|img|onerror|alert(9)",
    "<svg><style><img src=\"x\" onerror=\"alert(10)\"/></style></svg>|img|onerror|alert(10)",
    "<style>p {}</STYLE ><img src=\"x\" onerror=\"alert(11)\"/>|img|onerror|alert(11)"
  })
  void testBrowserMode(String html, String element, String attribute, String value) throws IOException {
    XhtmlNode x = new XhtmlParser().setBrowserMode(true).setMustBeWellFormed(false).parse("<html><body>" + html + "<p>end</p></body></html>", null);
    XhtmlNode e = find(x, element, attribute);
    Assertions.assertNotNull(e, html);
    Assertions.assertEquals(value, e.getAttribute(attribute), html);
  }

  private XhtmlNode find(XhtmlNode x, String element, String attribute) {
    if (x.getNodeType() == NodeType.Element && element.equalsIgnoreCase(x.getName()) && x.hasAttribute(attribute)) {
      return x;
    }
    if (x.hasChildren()) {
      for (XhtmlNode c : x.getChildNodes()) {
        XhtmlNode r = find(c, element, attribute);
        if (r != null) {
          return r;
        }
      }
    }
    return null;
  }

  @Test
  void testDuplicateAttributes() throws IOException {
    XhtmlParser p = new XhtmlParser().setMustBeWellFormed(false);
    XhtmlNode x = p.parseFragment(DIV + "<a href=\"a.html\" title=\"t\" HREF=\"b.html\">x</a></div>");
    Assertions.assertEquals("a.html", x.getElement("a").getAttribute("href")); // the first, as a browser
    Assertions.assertEquals(1, p.getDuplicateAttributes().size());
    Assertions.assertEquals("HREF", p.getDuplicateAttributes().get(0).getAttribute());
  }

  @Test
  void testXmlModeReportsWhatBrowsersReadDifferently() throws IOException {
    // as XML these are fine (and are read as XML), but a browser reads them differently: errors
    for (String html : new String[] {"<!-->x-->", "<![CDATA[x]]>", "<a href=\"a\" href=\"b\">x</a>"}) {
      XhtmlParser p = new XhtmlParser();
      p.setXmlMode(true);
      p.parse(DIV + html + "</div>", null);
      Assertions.assertFalse(p.getValidationIssues().isEmpty(), html);
    }
  }
}

