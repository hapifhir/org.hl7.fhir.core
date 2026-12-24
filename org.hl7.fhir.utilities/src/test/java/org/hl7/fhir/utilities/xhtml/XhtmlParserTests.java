package org.hl7.fhir.utilities.xhtml;

import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.utilities.i18n.I18nConstants;
import org.hl7.fhir.utilities.xml.XMLUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.stream.Stream;

class XhtmlParserTests {

  private static String nestedDiv(int depth) {
    StringBuilder b = new StringBuilder("<div xmlns=\"http://www.w3.org/1999/xhtml\">");
    for (int i = 0; i < depth; i++) b.append("<div>");
    b.append("x");
    for (int i = 0; i < depth; i++) b.append("</div>");
    b.append("</div>");
    return b.toString();
  }

  /**
   * A small thread stack. How much stack a nesting level takes depends on the JVM, the platform and what the JIT has
   * compiled (a test that passed on one machine got a StackOverflowError at 500 levels on CI's macOS and Windows
   * runners), so the deep nesting tests also run on a thread with this much: the parse has to fail cleanly however
   * little stack there is
   */
  private static final long SMALL_STACK = 256 * 1024;

  /** runs parse on a thread with SMALL_STACK, and returns what it threw (null if nothing) */
  private static Throwable onSmallStack(Executable parse) throws InterruptedException {
    Throwable[] thrown = new Throwable[1];
    Thread thread = new Thread(null, () -> {
      try {
        parse.execute();
      } catch (Throwable e) {
        thrown[0] = e;
      }
    }, "small-stack", SMALL_STACK);
    thread.start();
    thread.join();
    return thrown[0];
  }

  // A narrative nested far beyond MAX_XHTML_DEPTH must fail with a FHIRFormatError, never a
  // StackOverflowError from the parseElement/parseElementInner mutual recursion, however small the stack.
  @ParameterizedTest
  @ValueSource(ints = {600, 5000, 20000})
  void testDeeplyNestedDivFailsCleanly(int depth) throws InterruptedException {
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parse(nestedDiv(depth), "div"));
    Assertions.assertInstanceOf(FHIRFormatError.class, onSmallStack(() -> new XhtmlParser().parse(nestedDiv(depth), "div")));
    Assertions.assertInstanceOf(FHIRFormatError.class, onSmallStack(() -> new XhtmlParser().parseFragment(nestedDiv(depth))));
  }

  // Nesting comfortably below the limit must still parse, guarding against the cap being too tight
  // (and against the levels taking much more stack than they do).
  @Test
  void testModeratelyNestedDivStillParses() throws FHIRFormatError, IOException, InterruptedException {
    Assertions.assertNotNull(new XhtmlParser().parse(nestedDiv(100), "div"));
    Assertions.assertNull(onSmallStack(() -> new XhtmlParser().parse(nestedDiv(100), "div")));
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
    Assertions.assertInstanceOf(FHIRFormatError.class, onSmallStack(() -> new XhtmlParser().parseHtmlNode(xpp)));
  }

  // parseNode(Element, String) - the DOM walker reached from the element-model XML parsers - has
  // the same gap. 600 is over MAX_XHTML_DEPTH but under the jdk.xml.maxElementDepth of 1000 that
  // XMLUtil.parseToDom imposes, so the DOM builder hands the tree over rather than rejecting it
  // first.
  @Test
  void testDeeplyNestedDivFailsCleanlyFromDom() throws Exception {
    Element root = XMLUtil.parseToDom(nestedDiv(600), true).getDocumentElement();
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parseHtmlNode(root));
    Assertions.assertInstanceOf(FHIRFormatError.class, onSmallStack(() -> new XhtmlParser().parseHtmlNode(root)));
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
  static Stream<Arguments> browserModeCases() {
    return Stream.of(
      linkHref("<a href=\"javascript:alert(1)\" href=\"ok.html\">x</a>", "javascript:alert(1)"),
      imgOnerror("<img src=\"x.png\" onerror=\"alert(1)\" ONERROR=\"ok()\" alt=\"\"/>", "alert(1)"),
      imgOnerror("<!--><img src=\"x.png\" onerror=\"alert(2)\" alt=\"\"/>-->", "alert(2)"),
      imgOnerror("<!---><img src=\"x.png\" onerror=\"alert(3)\" alt=\"\"/>-->", "alert(3)"),
      imgOnerror("<!-- a --!><img src=\"x.png\" onerror=\"alert(4)\" alt=\"\"/>-->", "alert(4)"),
      imgOnerror("<![CDATA[><img src=\"x.png\" onerror=\"alert(5)\" alt=\"\"/>]]>", "alert(5)"),
      linkHref("<a href=javascript:alert(6)//x>x</a>", "javascript:alert(6)//x"),
      imgOnerror("<img/src=\"x.png\"/onerror=\"alert(7)\" alt=\"\"/>", "alert(7)"),
      imgOnerror("<img src=x onerror=alert(8) alt=x>", "alert(8)"),
      imgOnerror("<noscript><p title=\"</noscript><img src=x onerror=alert(9)>\"></p></noscript>", "alert(9)"),
      imgOnerror("<svg><style><img src=\"x\" onerror=\"alert(10)\"/></style></svg>", "alert(10)"),
      imgOnerror("<style>p {}</STYLE ><img src=\"x\" onerror=\"alert(11)\"/>", "alert(11)"),
      // title and textarea are RCDATA: they end at their end tag, whatever the markup in them looks like
      imgOnerror("<title><p title=\"</title><img src=x onerror=alert(12)>\"></p></title>", "alert(12)"),
      imgOnerror("<textarea><p title=\"</textarea><img src=x onerror=alert(13)>\"></p></textarea>", "alert(13)"),
      // a browser ignores the / in <iframe/>: the raw text still follows
      imgOnerror("<iframe/><p title=\"</iframe><img src=x onerror=alert(14)>\"></p>", "alert(14)"),
      imgOnerror("<script/><p title=\"</script><img src=x onerror=alert(15)>\"></p>", "alert(15)"),
      // html integration points in svg and math: their content is html again
      imgOnerror("<svg><foreignObject><style><p title=\"</style><img src=x onerror=alert(16)>\"></p></style></foreignObject></svg>", "alert(16)"),
      imgOnerror("<math><mtext><style><p title=\"</style><img src=x onerror=alert(17)>\"></p></style></mtext></math>", "alert(17)"),
      // ASCII case folding only: </scr\u0130pt> doesn't end a script
      imgOnerror("<script>x</scr\u0130pt><p title=\"</script><img src=x onerror=alert(18)>\"></p>", "alert(18)"),
      // html whitespace only: </script\u3000> doesn't end a script
      imgOnerror("<script>x</script\u3000><p title=\"</script><img src=x onerror=alert(19)>\"></p>", "alert(19)"),
      // in svg, script has markup in it (and an html element breaks out into the page)
      imgOnerror("<svg><script><img src=x onerror=alert(20)></script></svg>", "alert(20)"),
      // a > in a quoted value doesn't end an end tag
      imgOnerror("<p>x</p x=\"><!--\"><img src=x onerror=alert(21)>-->", "alert(21)"),
      imgOnerror("<style>x</style x=\"><!--\"><img src=x onerror=alert(22)>-->", "alert(22)"),
      // names are lower case to a browser
      linkHref("<a HREF=\"javascript:alert(23)\">x</a>", "javascript:alert(23)"),
      imgOnerror("<IMG SRC=x ONERROR=alert(24)>", "alert(24)"),
      // html whitespace only, between attributes
      linkHref("<a x=\u3000 href=javascript:alert(25)>x</a>", "javascript:alert(25)"),
      // end tags: single quotes, an unquoted value, and an = with no name (which a browser ends at the first >)
      imgOnerror("<p>x</p x='><!--'><img src=x onerror=alert(26)>-->", "alert(26)"),
      imgOnerror("<p>x</p x=a\"><img src=x onerror=alert(27)>", "alert(27)"),
      imgOnerror("<p>x</p =\">\"<img src=x onerror=alert(28)>", "alert(28)"),
      imgOnerror("<style>x</style =\">\"<img src=x onerror=alert(29)>", "alert(29)"),
      // the other html integration points
      imgOnerror("<svg><desc><style><p title=\"</style><img src=x onerror=alert(30)>\"></p></style></desc></svg>", "alert(30)"),
      imgOnerror("<svg><title><style><p title=\"</style><img src=x onerror=alert(31)>\"></p></style></title></svg>", "alert(31)"),
      imgOnerror("<math><mi><style><p title=\"</style><img src=x onerror=alert(32)>\"></p></style></mi></math>", "alert(32)"),
      imgOnerror("<math><mo><style><p title=\"</style><img src=x onerror=alert(33)>\"></p></style></mo></math>", "alert(33)"),
      imgOnerror("<math><mn><style><p title=\"</style><img src=x onerror=alert(34)>\"></p></style></mn></math>", "alert(34)"),
      imgOnerror("<math><ms><style><p title=\"</style><img src=x onerror=alert(35)>\"></p></style></ms></math>", "alert(35)"),
      imgOnerror("<math><annotation-xml encoding=\"text/html\"><style><p title=\"</style><img src=x onerror=alert(36)>\"></p></style></annotation-xml></math>", "alert(36)"),
      imgOnerror("<math><annotation-xml encoding=\"Application/XHTML+XML\"><style><p title=\"</style><img src=x onerror=alert(37)>\"></p></style></annotation-xml></math>", "alert(37)"),
      // in svg, <script/> is closed: what follows is markup
      imgOnerror("<svg><script/><img src=x onerror=alert(38)></svg>", "alert(38)"),
      // form feed is html whitespace
      linkHref("<a x=y\fhref=javascript:alert(39)>x</a>", "javascript:alert(39)"),
      imgOnerror("<script>x</script\f><img src=x onerror=alert(40)>", "alert(40)"),
      // svg in a mathml annotation-xml is svg, so its desc is an integration point
      imgOnerror("<math><annotation-xml><svg><desc><style><p title=\"</style><img src=x onerror=alert(41)>\"></p></style></desc></svg></annotation-xml></math>", "alert(41)"),
      // an end tag's name runs to whitespace, / or >: these are end tags named p"a=, p!a= (and so on), which don't
      // match <p> and end at the first >, so the img follows them
      imgOnerror("<p>x</p\"a=\"><img src=x onerror=alert(42)>\">", "alert(42)"),
      imgOnerror("<p>x</p!a=\"><img src=x onerror=alert(43)>\">", "alert(43)"),
      imgOnerror("<p>x</p'a='><img src=x onerror=alert(44)>'>", "alert(44)"),
      imgOnerror("<p>x</p@a=\"><img src=x onerror=alert(45)>\">", "alert(45)"),
      imgOnerror("<p>x</p\u00A0a=\"><img src=x onerror=alert(46)>\">", "alert(46)"),
      imgOnerror("<p>x</p\u3000a=\"><img src=x onerror=alert(47)>\">", "alert(47)"),
      // </ followed by something other than an ASCII letter is a bogus comment, which ends at the first >
      imgOnerror("<p>x</p></1 a=\"><img src=x onerror=alert(48)>\">", "alert(48)"),
      imgOnerror("<p>x<1>y</1 a=\"><img src=x onerror=alert(49)>\"></p>", "alert(49)"),
      imgOnerror("<p>x</p=\"><img src=x onerror=alert(50)>\">", "alert(50)"),
      // an html element (p, b, font with color, face or size etc.) breaks out of svg or math: it's html, so a CDATA
      // section in it is a bogus comment (which ends at the first >), and style in it is raw text
      imgOnerror("<svg><p><![CDATA[><img src=x onerror=alert(51)>]]></p></svg>", "alert(51)"),
      imgOnerror("<math><b><![CDATA[><img src=x onerror=alert(52)>]]></b></math>", "alert(52)"),
      imgOnerror("<svg><p><style><p title=\"</style><img src=x onerror=alert(53)>\"></p></style></p></svg>", "alert(53)"),
      imgOnerror("<svg><font color=red><![CDATA[><img src=x onerror=alert(54)>]]></font></svg>", "alert(54)"),
      // mglyph and malignmark in a mathml text integration point are mathml, so style in them isn't raw text
      imgOnerror("<math><mi><mglyph><style><img src=x onerror=alert(55)></style></mglyph></mi></math>", "alert(55)"),
      imgOnerror("<math><mi><malignmark><style><img src=x onerror=alert(56)></style></malignmark></mi></math>", "alert(56)"),
      // a tag starts with an ASCII letter: <1 and <\u00E9 are text, so the img that follows is markup
      imgOnerror("<1 x=\"><img src=x onerror=alert(57)>\">", "alert(57)"),
      imgOnerror("<\u00E9 x=\"><img src=x onerror=alert(58)>\">", "alert(58)"),
      // a DOCTYPE in the content is a bogus comment, which ends at the first >
      imgOnerror("<!DOCTYPE x [ ><img src=x onerror=alert(59)> ]>", "alert(59)")
    );
  }

  /** a case where a browser runs an img's onerror handler: the value is the handler */
  private static Arguments imgOnerror(String bodyHtml, String expectedOnerror) {
    return Arguments.of(bodyHtml, "img", "onerror", expectedOnerror);
  }

  /** a case where a browser reads a link's href: the value is the URL it loads */
  private static Arguments linkHref(String bodyHtml, String expectedHref) {
    return Arguments.of(bodyHtml, "a", "href", expectedHref);
  }

  @ParameterizedTest
  @MethodSource("browserModeCases")
  void testBrowserMode(String bodyHtml, String expectedElement, String expectedAttribute, String expectedValue) throws IOException {
    XhtmlNode document = new XhtmlParser().setBrowserMode(true).setMustBeWellFormed(false).parse("<html><body>" + bodyHtml + "<p>end</p></body></html>", null);
    XhtmlNode found = find(document, expectedElement, expectedAttribute);
    Assertions.assertNotNull(found, bodyHtml);
    Assertions.assertEquals(expectedValue, found.getAttribute(expectedAttribute), bodyHtml);
  }

  /** the first element (depth-first, including searchRoot itself) named elementNameToFind, ignoring case, that has requiredAttributeName (exact case); null if none */
  private XhtmlNode find(XhtmlNode searchRoot, String elementNameToFind, String requiredAttributeName) {
    if (searchRoot.getNodeType() == NodeType.Element && elementNameToFind.equalsIgnoreCase(searchRoot.getName()) && searchRoot.hasAttribute(requiredAttributeName)) {
      return searchRoot;
    }
    if (searchRoot.hasChildren()) {
      for (XhtmlNode c : searchRoot.getChildNodes()) {
        XhtmlNode childResult = find(c, elementNameToFind, requiredAttributeName);
        if (childResult != null) {
          return childResult;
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

  /**
   * As XML these are fine (and are read as XML), but a browser reads them differently: an error, which says why
   */
  @ParameterizedTest
  @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
    "<!-->x-->|" + I18nConstants.XHTML_XHTML_BROWSER_READS_DIFFERENTLY,
    "<![CDATA[x]]>|" + I18nConstants.XHTML_XHTML_BROWSER_READS_DIFFERENTLY,
    "<a href=\"a\" href=\"b\">x</a>|" + I18nConstants.XHTML_XHTML_DUPLICATE_ATTRIBUTE
  })
  void testXmlModeReportsWhatBrowsersReadDifferently(String html, String messageId) throws IOException {
    XhtmlParser p = new XhtmlParser();
    p.setXmlMode(true);
    p.parse(DIV + html + "</div>", null);
    Assertions.assertEquals(1, p.getValidationIssues().size(), html);
    Assertions.assertEquals(messageId, p.getValidationIssues().get(0).getName(), html);
  }

  /**
   * The canonical form (used for signatures) writes a tab, line feed or carriage return in an attribute value, and a
   * carriage return in text, as a character reference (it used to leave out the '&')
   */
  @Test
  void testCanonicalComposerCharacterReferences() throws IOException {
    XhtmlNode x = new XhtmlParser().parseFragment(DIV + "<p title=\"a&#x9;b&#xA;c&#xD;d\">e&#xD;f</p></div>");
    Assertions.assertEquals("<div><p title=\"a&#x9;b&#xA;c&#xD;d\">e&#xD;f</p></div>", new XhtmlComposer(true).setCanonical(true).compose(x));
  }

  /**
   * Without a ';', a browser decodes only the legacy names (and the longest of them that the name starts with), and in an
   * attribute value, not even those when '=' or a letter or digit follows - so a link is checked as the URL the browser loads
   */
  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
    "?a=1&lang=en|?a=1&lang=en",
    "?a=1&copy=2|?a=1&copy=2",
    "?a=1&copyx|?a=1&copyx",
    "?a=1&notit;|?a=1&notit;",
    "?a=1&copy;x|?a=1\u00A9x",
    "?a=1&lang;|?a=1\u27E8",
    "x&copy y|x\u00A9 y",
    "x&AMP;y&ampz|x&y&ampz",
    "x&hellip y|x&hellip y"
  })
  void testNamedReferencesInAttributes(String href, String expected) throws IOException {
    XhtmlNode x = new XhtmlParser().setMustBeWellFormed(false).parseFragment(DIV + "<a href=\"" + href + "\">x</a></div>");
    Assertions.assertEquals(expected, x.getElement("a").getAttribute("href"));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
    "&notit;|\u00ACit;",
    "&copyx|\u00A9x",
    "&amp=x|&=x",
    "&lang=en|&lang=en",
    "&hellip|&hellip",
    "&hellip;|\u2026",
    "&GT &LT;|> <"
  })
  void testNamedReferencesInText(String text, String expected) throws IOException {
    XhtmlNode x = new XhtmlParser().setMustBeWellFormed(false).parseFragment(DIV + text + "</div>");
    Assertions.assertEquals(expected, x.getChildNodes().get(0).getContent());
  }

  @Test
  void testNamedReferenceWithoutSemicolonIsAnErrorInXmlMode() throws IOException {
    XhtmlParser p = new XhtmlParser();
    p.setXmlMode(true);
    p.parse(DIV + "<a href=\"?a=1&amp;b=2&lang=en\">x</a></div>", null);
    Assertions.assertFalse(p.getValidationIssues().isEmpty());
  }

  /** the duplicate check is linear in the number of attributes: narratives come from users */
  @Test
  void testManyAttributes() {
    StringBuilder b = new StringBuilder(DIV + "<p");
    for (int i = 0; i < 40000; i++) {
      b.append(" a").append(i).append("=\"x\"");
    }
    b.append(" A0=\"y\">x</p></div>");
    XhtmlParser p = new XhtmlParser().setMustBeWellFormed(false);
    XhtmlNode x = Assertions.assertTimeoutPreemptively(Duration.ofSeconds(5), () -> p.parseFragment(b.toString()));
    Assertions.assertEquals(40000, x.getElement("p").getAttributes().size());
    Assertions.assertEquals(1, p.getDuplicateAttributes().size());
  }

  @Test
  void testBrowserModeRcdataDecodesReferences() throws IOException {
    XhtmlNode x = new XhtmlParser().setBrowserMode(true).setMustBeWellFormed(false).parse("<html><head><title>a &amp; b &lt;i&gt;</title></head></html>", null);
    Assertions.assertEquals("a & b <i>", x.getElement("html").getElement("head").getElement("title").allText());
  }

  @Test
  void testBrowserModeKeepsSvgCamelCase() throws IOException {
    XhtmlNode x = new XhtmlParser().setBrowserMode(true).setMustBeWellFormed(false).parse("<HTML><BODY><SVG VIEWBOX=\"0 0 1 1\"><linearGradient GradientUnits=\"x\"/></SVG></BODY></HTML>", null);
    XhtmlNode svg = x.getElement("html").getElement("body").getElement("svg");
    Assertions.assertNotNull(svg);
    Assertions.assertEquals("0 0 1 1", svg.getAttribute("viewBox"));
    Assertions.assertEquals("x", svg.getElement("linearGradient").getAttribute("gradientUnits"));
  }

  @Test
  void testQuotedGreaterThanInEndTag() throws IOException {
    // not just browser mode: the end tag ends where a browser ends it
    XhtmlNode x = new XhtmlParser().setMustBeWellFormed(false).parseFragment(DIV + "<p>x</p x=\"><!--\"><img src=\"x\" onerror=\"alert(1)\"/>--></div>");
    Assertions.assertNotNull(x.getElement("img"));
  }

  /**
   * End tags as a browser reads them: the name runs to whitespace, / or >, and </ followed by something other than an
   * ASCII letter is a bogus comment that ends at the first >. Each of these is followed by an img that a browser runs
   */
  private static final String[] END_TAG_NAMES_AS_A_BROWSER_READS_THEM = {
    "<p>x</p\"a=\"><img src=\"x\" onerror=\"alert(1)\"/>\">",
    "<p>x</p!a=\"><img src=\"x\" onerror=\"alert(1)\"/>\">",
    "<p>x</p'a='><img src='x' onerror='alert(1)'/>'>",
    "<p>x</p@a=\"><img src=\"x\" onerror=\"alert(1)\"/>\">",
    "<p>x</p;a=\"><img src=\"x\" onerror=\"alert(1)\"/>\">",
    "<p>x</p\u00A0a=\"><img src=\"x\" onerror=\"alert(1)\"/>\">",
    "<p>x</p\u00B7a=\"><img src=\"x\" onerror=\"alert(1)\"/>\">",
    "<p>x</p\u3000a=\"><img src=\"x\" onerror=\"alert(1)\"/>\">",
    "<p>x</p></1 a=\"><img src=\"x\" onerror=\"alert(1)\"/>\">",
    "<p>x<1>y</1 a=\"><img src=\"x\" onerror=\"alert(1)\"/>\"></p>"
  };

  static String[] endTagNamesAsABrowserReadsThem() {
    return END_TAG_NAMES_AS_A_BROWSER_READS_THEM;
  }

  /** not just browser mode: parsing leniently, the img is in the tree, as it is in the page */
  @ParameterizedTest
  @MethodSource("endTagNamesAsABrowserReadsThem")
  void testLenientEndTagNameAsABrowserReadsIt(String html) throws IOException {
    XhtmlNode x = new XhtmlParser().setMustBeWellFormed(false).parseFragment(DIV + html + "</div>");
    Assertions.assertNotNull(find(x, "img", "onerror"), html);
  }

  /**
   * In strict xml mode (as for a JSON narrative), each of these is malformed, as are attributes or a / in an end tag.
   * They must not parse with the img hidden inside the end tag
   */
  @ParameterizedTest
  @MethodSource("endTagNamesAsABrowserReadsThem")
  @ValueSource(strings = {
    "<p>x</p a=\"b\">",
    "<p>x</p/>",
    "<p>x</p a=\"><img src=\"x\" onerror=\"alert(1)\"/>\">"})
  void testStrictXmlModeRejectsMalformedEndTags(String html) {
    XhtmlParser p = new XhtmlParser().setXmlMode(true).setMustBeWellFormed(true);
    Assertions.assertThrows(FHIRFormatError.class, () -> p.parse(DIV + html + "</div>", "div"), html);
  }

  @ParameterizedTest
  @ValueSource(strings = {"<![]]>", "<![CDATA[abc", "<![x]>"})
  void testMalformedCDataIsAFormatError(String cdata) {
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parse(DIV + cdata + "</div>", "div"));
    Assertions.assertDoesNotThrow(() -> new XhtmlParser().setMustBeWellFormed(false).parse(DIV + cdata + "</div>", "div"));
  }

  @Test
  void testCommentWithGreaterThanInPrologue() throws IOException {
    XhtmlDocument doc = new XhtmlParser().setBrowserMode(true).setMustBeWellFormed(false).parse("<!-- > x --><html><body><p>a</p></body></html>", null);
    Assertions.assertNotNull(doc.getElement("html"));
  }

  /** U+FFFF (the parser's end of input) doesn't end the parse: it's reported, and what follows it is read */
  @Test
  void testNoncharacterFFFFDoesNotEndParsing() throws IOException {
    XhtmlParser xp = new XhtmlParser().setXmlMode(true);
    XhtmlNode x = xp.parse(DIV + "ok\uFFFF<p>more</p></div>", null).getDocumentElement();
    Assertions.assertNotNull(x.getElement("p"));
    Assertions.assertEquals("ok\uFFFD", x.getChildNodes().get(0).getContent());
    Assertions.assertTrue(xp.getValidationIssues().stream().anyMatch(i -> I18nConstants.XHTML_XHTML_ILLEGAL_CHARACTER.equals(i.getName())));
  }

  /** parsing leniently, the end of the source ends an open comment or doctype (it didn't end the loop reading it) */
  @ParameterizedTest
  @ValueSource(strings = {"<div><p>x</p><!-- x", "<div><p>x</p><!--", "<div><!-- x -", "<!-- x", "<!DOCTYPE html", "<div><!DOCTYPE html"})
  void testLenientEndOfSourceInCommentOrDoctype(String html) {
    Assertions.assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
      try {
        new XhtmlParser().setMustBeWellFormed(false).parse(html, null);
      } catch (FHIRFormatError e) {
        // fine: there may be no element; what matters is that it ends
      }
    }, html);
    Assertions.assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
      try {
        new XhtmlParser().setBrowserMode(true).setMustBeWellFormed(false).parse("<html><body>" + html, null);
      } catch (FHIRFormatError e) {
        // as above
      }
    }, html);
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parse(html, null), html);
  }

  @Test
  void testWindows1252References() throws IOException {
    XhtmlNode x = new XhtmlParser().parseFragment(DIV + "&#x80; &#150; &#x81;</div>");
    Assertions.assertEquals("\u20AC \u2013 \u0081", x.getChildNodes().get(0).getContent());
  }

  /** &#128; to &#159; are the windows-1252 characters to a browser, but the C1 controls to xml */
  @Test
  void testWindows1252ReferencesOnlyInBrowserMode() throws IOException {
    XhtmlNode x = new XhtmlParser().setXmlMode(true).parse(DIV + "<p>&#128;</p></div>", "div");
    Assertions.assertEquals("\u0080", x.getElement("div").getElement("p").allText());
    x = parseInBrowserMode("<p>&#128;</p>");
    Assertions.assertEquals("\u20AC", x.getElement("html").getElement("body").getElement("p").allText());
  }

  /** a tag starts with an ASCII letter: strictly, < followed by anything else is an error */
  @ParameterizedTest
  @ValueSource(strings = {"<1 x=\"><img src=x onerror=alert(1)>\">", "<\u00E9 x=\"><img src=x onerror=alert(1)>\">", "a < b"})
  void testTagStartIsAnAsciiLetter(String html) throws IOException {
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().setXmlMode(true).parse(DIV + html + "</div>", "div"), html);
    XhtmlNode x = new XhtmlParser().setMustBeWellFormed(false).parseFragment(DIV + html + "</div>");
    Assertions.assertTrue(x.allText().contains("<"), html);
  }

  /**
   * a DOCTYPE in the content is an error strictly (in xml mode, the validator reports the comment it becomes). Otherwise
   * it's a bogus comment that ends at the first >, as a browser reads it, and the entities in it aren't declared: nothing
   * overrides &amp; (or any other reference)
   */
  @Test
  void testDoctypeInContent() throws IOException {
    String html = "<!DOCTYPE x [ <!ENTITY amp \"<img src=x onerror=alert(1)>\"> <!ENTITY xxe SYSTEM \"file://xxe.txt\"> ]><p>&amp;</p>";
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parse(DIV + html + "</div>", "div"));
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parse(DIV + "<!doctype x><p>a</p></div>", "div"));
    XhtmlNode div = new XhtmlParser().setXmlMode(true).parse(DIV + html + "</div>", "div").getElement("div");
    Assertions.assertTrue(div.getChildNodes().get(0).getContent().startsWith("DOCTYPE x ["));
    Assertions.assertNull(find(div, "img", "onerror"));
    Assertions.assertEquals("&", div.getElement("p").allText());
    // (there, it declares its other entities, as their value: unread, for a SYSTEM one)
    div = new XhtmlParser().setXmlMode(true).parse(DIV + "<!DOCTYPE x [ <!ENTITY e \"ok\"> <!ENTITY f SYSTEM 'file://f.txt'> ]><p>&e; &f;</p></div>", "div").getElement("div");
    Assertions.assertEquals("ok file://f.txt", div.getElement("p").allText());
    XhtmlNode x = new XhtmlParser().setMustBeWellFormed(false).parseFragment(DIV + html + "</div>");
    Assertions.assertNull(find(x, "img", "onerror"));
    Assertions.assertEquals("&", x.getElement("p").allText());
    x = parseInBrowserMode(html);
    Assertions.assertNull(find(x, "img", "onerror"));
    Assertions.assertEquals("&", x.getElement("html").getElement("body").getElement("p").allText());
    // an entity a DOCTYPE in the content declares isn't declared
    XhtmlNode y = new XhtmlParser().setMustBeWellFormed(false).parseFragment(DIV + "<!DOCTYPE x [ <!ENTITY e \"bad\"> ]><p>&e;</p></div>");
    Assertions.assertFalse(y.allText().contains("bad"));
  }

  /**
   * In xml mode, a DOCTYPE in the content declares its entities. What the references to them add to the text is limited,
   * or a short source could use up the memory: 57KB made 270 million characters. The limit is for all of them together,
   * wherever they are: in text, in an attribute, or with one of the names that HTML allows without a ;
   */
  @ParameterizedTest
  @ValueSource(strings = {"<p>%s</p>|a|&a;", "<p title=\"%s\">x</p>|a|&a;", "<p>%s</p>|nbsp|&nbsp;", "<p>%s</p>|nbsp|&nbsp", "<p title=\"%s\">x</p>|nbsp|&nbsp"})
  void testDeclaredEntityExpansionIsLimited(String test) throws IOException {
    String[] t = test.split("\\|");
    // (long enough that the limit isn't the one that depends on the length of the source)
    String doctype = DIV + " ".repeat(10_000) + "<!DOCTYPE div [<!ENTITY " + t[1] + " \"" + "x".repeat(1000) + "\">]>";
    XhtmlParser p = new XhtmlParser().setXmlMode(true);
    String tooMuch = doctype + t[0].replace("%s", t[2].repeat(101)) + "</div>";
    FHIRFormatError e = Assertions.assertThrows(FHIRFormatError.class, () -> p.parse(tooMuch, "div"));
    Assertions.assertTrue(e.getMessage().contains("entities"), e.getMessage());
    // up to the limit is ok, and each parse has its own
    String ok = doctype + t[0].replace("%s", t[2].repeat(100)) + "</div>";
    for (int i = 0; i < 2; i++) {
      XhtmlNode n = p.parse(ok, "div").getElement("div").getElement("p");
      Assertions.assertEquals(100_000, (n.hasAttribute("title") ? n.getAttribute("title") : n.allText()).length());
    }
  }

  @Test
  void testDeclaredEntityExpansionIsLimitedInTotal() {
    StringBuilder b = new StringBuilder(DIV + "<!DOCTYPE div [");
    for (int i = 0; i < 101; i++) {
      b.append("<!ENTITY e").append(i).append(" \"").append("x".repeat(1000)).append("\">");
    }
    b.append("]>");
    for (int i = 0; i < 101; i++) {
      b.append("<p title=\"&e").append(i).append(";\">x</p>");
    }
    FHIRFormatError e = Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().setXmlMode(true).parse(b + "</div>", "div"));
    Assertions.assertTrue(e.getMessage().contains("entities declared in the DOCTYPE add more than the maximum of 100000 "), e.getMessage());
  }

  /** each narrative in a resource is a source of its own, so a short one can't add as much as a long one */
  @Test
  void testDeclaredEntityExpansionIsLimitedByLengthOfSource() throws IOException {
    String doctype = DIV + "<!DOCTYPE div [<!ENTITY e \"" + "x".repeat(1000) + "\">]><p>";
    String ok = doctype + "&e;".repeat(10) + "</p></div>";
    Assertions.assertEquals(10_000, new XhtmlParser().setXmlMode(true).parse(ok, "div").getElement("div").getElement("p").allText().length());
    String tooMuch = doctype + "&e;".repeat(20) + "</p></div>";
    FHIRFormatError e = Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().setXmlMode(true).parse(tooMuch, "div"));
    Assertions.assertTrue(e.getMessage().contains("more than the maximum of " + (tooMuch.length() * 10) + " "), e.getMessage());
  }

  /** the entities that one source declares are not declared in the next one that the parser reads */
  @Test
  void testDeclaredEntitiesAreForOneParse() throws IOException {
    XhtmlParser p = new XhtmlParser().setXmlMode(true);
    XhtmlNode div = p.parse(DIV + "<!DOCTYPE x [ <!ENTITY nbsp \"bad\"> ]><p>&nbsp;</p></div>", "div").getElement("div");
    Assertions.assertEquals("bad", div.getElement("p").allText());
    div = p.parse(DIV + "<p>&nbsp;</p></div>", "div").getElement("div");
    Assertions.assertEquals("\u00A0", div.getElement("p").allText());
  }

  private XhtmlNode parseInBrowserMode(String html) throws IOException {
    return new XhtmlParser().setBrowserMode(true).setMustBeWellFormed(false).parse("<html><body>" + html + "<p>end</p></body></html>", null);
  }

  /** a reference in RCDATA can't end it: only the end tag as written does */
  @Test
  void testBrowserModeRcdataReferenceDoesNotEndIt() throws IOException {
    XhtmlNode x = parseInBrowserMode("<title>&lt;/title>x</title><textarea>a &amp; b &lt;/textarea> c</textarea>");
    XhtmlNode body = x.getElement("html").getElement("body");
    Assertions.assertEquals("</title>x", body.getElement("title").allText());
    Assertions.assertEquals("a & b </textarea> c", body.getElement("textarea").allText());
  }

  /** content that's foreign (svg or math, and not in an integration point) has markup in its style: no img comes out of it */
  @ParameterizedTest
  @ValueSource(strings = {
    "<svg><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></svg>",
    "<math><annotation-xml><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></annotation-xml></math>",
    "<math><annotation-xml encoding=\"text/plain\"><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></annotation-xml></math>",
    "<svg><foreignObject><svg><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></svg></foreignObject></svg>",
    // the integration points are only integration points in their own namespace: elsewhere, they're foreign elements
    "<math><desc><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></desc></math>",
    "<math><title><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></title></math>",
    "<math><foreignObject><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></foreignObject></math>",
    "<svg><mi><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></mi></svg>",
    "<svg><mtext><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></mtext></svg>",
    "<svg><annotation-xml encoding=\"text/html\"><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></annotation-xml></svg>",
    "<svg><math><mi><svg><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></svg></mi></math></svg>",
    // font only breaks out with a color, face or size
    "<svg><font><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></font></svg>",
    "<math><font class=\"x\"><style><p title=\"</style><img src=x onerror=alert(1)>\"></p></style></font></math>"
  })
  void testBrowserModeForeignContentStaysForeign(String html) throws IOException {
    XhtmlNode x = parseInBrowserMode(html);
    Assertions.assertNull(find(x, "img", "onerror"), html);
    Assertions.assertNotNull(find(x, "p", "title"), html); // the markup is read as markup
  }

  /** a browser lowercases names, and matches end tags ignoring case; xml mode keeps them as written */
  @Test
  void testNameCase() throws IOException {
    XhtmlNode x = parseInBrowserMode("<P CLASS=\"a\">x</p><img src=\"y\" alt=\"\"/>");
    XhtmlNode body = x.getElement("html").getElement("body");
    XhtmlNode p = body.getElement("p");
    Assertions.assertNotNull(p);
    Assertions.assertEquals("a", p.getAttribute("class"));
    Assertions.assertNull(p.getElement("img")); // </p> closed <P>
    Assertions.assertNotNull(body.getElement("img"));

    XhtmlParser xp = new XhtmlParser();
    xp.setXmlMode(true);
    XhtmlNode d = xp.parse(DIV + "<a HREF=\"x\">a</a></div>", null).getDocumentElement();
    Assertions.assertEquals("x", d.getElement("a").getAttribute("HREF"));
    Assertions.assertNull(d.getElement("a").getAttribute("href"));
  }

  /** to a browser, </p"x="> is an end tag that ends at the first >: the img after it is markup */
  @Test
  void testQuoteAfterEndTagName() throws IOException {
    XhtmlNode x = new XhtmlParser().setMustBeWellFormed(false).parseFragment(DIV + "<p>x</p\"x=\"><img src=\"x\" onerror=\"alert(1)\"/>\"></div>");
    Assertions.assertNotNull(x.getElement("img"));
  }

  /** strict (xml) mode: an end tag is its name, whitespace and >. Nothing else */
  @ParameterizedTest
  @ValueSource(strings = {
    "<p>x</p\"x=\"><img src=\"x\" onerror=\"alert(1)\"/>\"></div>",
    "<p>x</p=\"><img src=\"x\" onerror=\"alert(1)\"/>\"></div>",
    "<p>x</p x=\"y\"></div>",
    "<p>x</p x></div>",
    "<p>x</p/></div>"
  })
  void testEndTagNotWellFormed(String html) {
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().setXmlMode(true).setMustBeWellFormed(true).parse(DIV + html, "div"));
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parse(DIV + html, "div"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"<p>x</p></div>", "<p>x</p ></div>", "<p>x</p\n\t></div>"})
  void testEndTagWellFormed(String html) throws IOException {
    XhtmlNode x = new XhtmlParser().setXmlMode(true).setMustBeWellFormed(true).parse(DIV + html, "div").getDocumentElement();
    Assertions.assertEquals("x", x.getElement("p").allText());
  }

  /** an end tag cut off by the end of the source */
  @Test
  void testEndTagCutOff() {
    Assertions.assertThrows(FHIRFormatError.class, () -> new XhtmlParser().parse(DIV + "<p>x</p x=\"a", "div"));
    Assertions.assertDoesNotThrow(() -> new XhtmlParser().setMustBeWellFormed(false).parse(DIV + "<p>x</p x=\"a", "div"));
  }

  @Test
  void testLenientCDataKeepsWhatItCan() throws IOException {
    XhtmlNode x = new XhtmlParser().setMustBeWellFormed(false).parse(DIV + "<![CDATA[abc", "div").getDocumentElement();
    Assertions.assertEquals(NodeType.CData, x.getChildNodes().get(0).getNodeType());
    Assertions.assertEquals("abc", x.getChildNodes().get(0).getContent());
    x = new XhtmlParser().setMustBeWellFormed(false).parse(DIV + "<![x]>y</div>", "div").getDocumentElement();
    Assertions.assertEquals("y", x.getChildNodes().get(x.getChildNodes().size() - 1).getContent());
  }

  @Test
  void testEmptyCommentInPrologue() throws IOException {
    // <!--> is a whole comment to a browser: the page follows it
    XhtmlDocument doc = new XhtmlParser().setBrowserMode(true).setMustBeWellFormed(false).parse("<!--><html><body><p>a</p></body></html>", null);
    Assertions.assertNotNull(doc.getElement("html"));
    Assertions.assertNotNull(doc.getElement("html").getElement("body").getElement("p"));
  }
}
