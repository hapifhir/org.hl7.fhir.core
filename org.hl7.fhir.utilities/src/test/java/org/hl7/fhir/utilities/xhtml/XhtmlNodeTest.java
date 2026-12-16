package org.hl7.fhir.utilities.xhtml;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.utilities.tests.BaseTestingUtilities;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

public class XhtmlNodeTest {

  private static final Logger ourLog = LoggerFactory.getLogger(XhtmlNodeTest.class);

  /**
   * See https://github.com/jamesagnew/hapi-fhir/issues/1488
   */
  @Test
  public void testDontEncodeHtmlOnlyEntities() {

    // Entity that appears in XHTML not not in XML
    XhtmlNode node = new XhtmlNode();
    node.setValueAsString("<div>&reg;</div>");
    Assertions.assertEquals("<div xmlns=\"http://www.w3.org/1999/xhtml\">®</div>", node.getValueAsString());

    // Entity that appears in both
    node = new XhtmlNode();
    node.setValueAsString("<div>&lt;</div>");
    Assertions.assertEquals("<div xmlns=\"http://www.w3.org/1999/xhtml\">&lt;</div>", node.getValueAsString());
  }

  /**
   * See https://github.com/jamesagnew/hapi-fhir/issues/1658
   */
  @Test
  public void testLangAttributePreserved() {
    XhtmlNode dt = new XhtmlNode();
    dt.setValueAsString("<div xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"en-US\">help i'm a bug</div>");
    Assertions.assertEquals("<div xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"en-US\">help i'm a bug</div>", dt.getValueAsString());
    Assertions.assertEquals("<div xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"en-US\">help i'm a bug</div>", new XhtmlNode().setValue(dt.getValue()).getValueAsString());
  }

  @Test
  public void testParseRsquo() {
    XhtmlNode dt = new XhtmlNode();
    dt.setValueAsString("It&rsquo;s January again");
    Assertions.assertEquals("<div xmlns=\"http://www.w3.org/1999/xhtml\">It’s January again</div>", dt.getValueAsString());
    Assertions.assertEquals("<div xmlns=\"http://www.w3.org/1999/xhtml\">It’s January again</div>", new XhtmlNode().setValue(dt.getValue()).getValueAsString());
  }

  @Test
  public void testProcessingInstructionNotPreserved() {
    XhtmlNode dt = new XhtmlNode();
    dt.setValueAsString("<?xml version=\"1.0\" encoding=\"UTF-8\"?><div xmlns=\"http://www.w3.org/1999/xhtml\">help i'm a bug</div>");
    Assertions.assertEquals("<div xmlns=\"http://www.w3.org/1999/xhtml\">help i'm a bug</div>", dt.getValueAsString());
    Assertions.assertEquals("<div xmlns=\"http://www.w3.org/1999/xhtml\">help i'm a bug</div>", new XhtmlNode().setValue(dt.getValue()).getValueAsString());
  }

  @Test
  public void testParseXhtmlQualified() {

    XhtmlNode node = new XhtmlNode();
    node.setValueAsString("<xhtml:div xmlns:xhtml=\"http://www.w3.org/1999/xhtml\">" +
      "<xhtml:img src=\"http://pbs.twimg.com/profile_images/544507893991485440/r_vo3uj2_bigger.png\" alt=\"Twitter Avatar\"/>" +
      "@fhirabend" +
      "</xhtml:div>");

    String output = node.getValueAsString();
//    ourLog.info(output);

    Assertions.assertEquals("<div xmlns=\"http://www.w3.org/1999/xhtml\"><img src=\"http://pbs.twimg.com/profile_images/544507893991485440/r_vo3uj2_bigger.png\" alt=\"Twitter Avatar\"/>@fhirabend</div>", output);
  }

  @Test
  public void testParseXXE() {
    // a DOCTYPE inside the div isn't well formed (and its entities aren't declared): it's an error, and nothing is read
    RuntimeException e = Assertions.assertThrows(RuntimeException.class, () -> {
      XhtmlNode dt = new XhtmlNode();
      dt.setValueAsString("<div xmlns=\"http://www.w3.org/1999/xhtml\">\n      <!DOCTYPE foo [ <!ENTITY xxe SYSTEM \"file://xxe.txt\">]>\n <p>This is some narrative  &xxe;</p>\n    </div>");
    });
    Assertions.assertInstanceOf(FHIRFormatError.class, e.getCause());
  }
  
  @Test
  public void testSerializable() {
    assertDoesNotThrow(() -> {
      XhtmlNode node = new XhtmlNode();
      node.setValueAsString("<?xml version=\"1.0\" encoding=\"UTF-8\"?><div xmlns=\"http://www.w3.org/1999/xhtml\">Test</div>");

      ByteArrayOutputStream bout = new ByteArrayOutputStream();
      ObjectOutputStream oout = new ObjectOutputStream(bout);
      oout.writeObject(node);
    });
  }
  
  @Test
  public void testParseBadChars() throws FHIRFormatError {
    assertDoesNotThrow(() -> {
      XhtmlNode x = new XhtmlParser().parse(BaseTestingUtilities.loadTestResource("xhtml", "bad-chars.html"), "div");
    });
  }  
  
  @Test
  public void testParseBadLink1() throws FHIRFormatError {
    assertDoesNotThrow(() -> {
      XhtmlNode x = new XhtmlParser().setMustBeWellFormed(false).parse(BaseTestingUtilities.loadTestResource("xhtml", "bad-link.html"), "div");
    });
  }
    
  @Test
  public void testParseBadLink2() throws FHIRFormatError, IOException {
    Assertions.assertThrows(FHIRException.class, () -> new XhtmlParser().parse(BaseTestingUtilities.loadTestResource("xhtml", "bad-link.html"), "div"));
  }

  @Test
  public void testParseEntities() throws FHIRFormatError {
    assertDoesNotThrow(() -> {
      XhtmlNode x = new XhtmlParser().parse(BaseTestingUtilities.loadTestResource("xhtml", "entities.html"), "div");
    });
  }

  @Test
  public void testParseSvg() throws FHIRFormatError, IOException {
    XhtmlNode x = new XhtmlParser().parse(BaseTestingUtilities.loadTestResource("xhtml", "svg.html"), "svg");

    Assertions.assertEquals("http://www.w3.org/2000/svg", x.getChildNodes().get(1).getAttributes().get("xmlns"));
    Assertions.assertEquals("http://www.w3.org/1999/xlink", x.getChildNodes().get(1).getAttributes().get("xmlns:xlink"));
  }

  @Test
  public void testParseSvgNotRoot() throws FHIRFormatError, IOException {
    XhtmlNode x = new XhtmlParser().parse(BaseTestingUtilities.loadTestResource("xhtml", "non-root-svg.html"), "div");

    Assertions.assertEquals("http://www.w3.org/2000/svg", x.getChildNodes().get(0).getChildNodes().get(1).getAttributes().get("xmlns"));
    Assertions.assertEquals("http://www.w3.org/1999/xlink", x.getChildNodes().get(0).getChildNodes().get(1).getAttributes().get("xmlns:xlink"));
  }

  @Test
  public void testParseNamespacedSvgNotRoot() throws FHIRFormatError, IOException {
    XhtmlNode x = new XhtmlParser().parse(BaseTestingUtilities.loadTestResource("xhtml", "namespaced-non-root-svg.html"), "div");

    Assertions.assertEquals("http://www.w3.org/2000/svg", x.getChildNodes().get(0).getChildNodes().get(1).getAttributes().get("xmlns"));
    Assertions.assertEquals("http://www.w3.org/1999/xlink", x.getChildNodes().get(0).getChildNodes().get(1).getAttributes().get("xmlns:xlink"));
  }

  @Test
  public void testParseSvgComment() throws FHIRFormatError, IOException {
    XhtmlNode x = new XhtmlParser().parse(BaseTestingUtilities.loadTestResource("xhtml", "svg-comment.svg"), "svg");

    Assertions.assertNotNull(x);
  }


  @Test
  public void testParseSvgElements() throws FHIRFormatError, IOException {
    String src = BaseTestingUtilities.loadTestResource("xhtml", "xhtml-empty-elements.xml");
    XhtmlNode x = new XhtmlParser().parse(src, "xml");
   
    String xml = new XhtmlComposer(true, false).compose(x);
    Assertions.assertEquals("<xml xmlns=\"http://something\"><empty attr=\"1\"/><empty attr=\"2\"/></xml>", xml.trim());
  }

  @Test
  public void testComposeScripted1() throws IOException {
    XhtmlNode x = new XhtmlNode(NodeType.Element, "div");
    x.para().tx("This is a paragraph");
    Assertions.assertEquals("<div><p>This is a paragraph</p></div>", new XhtmlComposer(true, false).compose(x));
  }
  
  @Test
  public void testComposeScripted2() throws IOException {
    XhtmlNode x = new XhtmlNode(NodeType.Element, "div");
    XhtmlNode p = x.para();
    p.tx("This is ");
    p.tx("a paragraph");
    Assertions.assertEquals("<div><p>This is a paragraph</p></div>", new XhtmlComposer(true, false).compose(x));
  }

  @Test
  public void testComposeScripted3() throws IOException {
    XhtmlNode x = new XhtmlNode(NodeType.Element, "div");
    XhtmlNode p = x.para();
    p.tx("This is a ");
    p.b().tx("long");
    p.tx(" paragraph");
    Assertions.assertEquals("<div><p>This is a <b>long</b> paragraph</p></div>", new XhtmlComposer(true, false).compose(x));
  }
  
  @Test
  public void testComposeScripted4() throws IOException {
    XhtmlNode x = new XhtmlNode(NodeType.Element, "div");
    XhtmlNode p = x.para();
    p.startScript("test");
    p.param("long").b().tx("long");
    p.execScript("This <b>is</b> a <param name='long'/> paragraph");
    p.closeScript();
    Assertions.assertEquals("<div><p>This <b>is</b> a <b>long</b> paragraph</p></div>", new XhtmlComposer(true, false).compose(x));
  }


  @Test
  public void testComposeScripted5() throws IOException {
    XhtmlNode x = new XhtmlNode(NodeType.Element, "div");
    XhtmlNode p = x.para();
    p.startScript("test");
    p.param("long").b().tx("long");
    p.paramValue("count", "2");
    p.execScript("This <b>is</b> a <param name='long'/> paragraph<if test='count != 1'>s</if>");
    p.closeScript();
    Assertions.assertEquals("<div><p>This <b>is</b> a <b>long</b> paragraphs</p></div>", new XhtmlComposer(true, false).compose(x));
  }


  @Test
  public void testComposeScripted6() throws IOException {
    XhtmlNode x = new XhtmlNode(NodeType.Element, "div");
    XhtmlNode p = x.para();
    p.startScript("test");
    p.param("long").b().tx("long");
    p.paramValue("count", "1");
    p.execScript("This <b>is</b> a <param name='long'/> paragraph<if test='count != 1'>s</if>");
    p.closeScript();
    Assertions.assertEquals("<div><p>This <b>is</b> a <b>long</b> paragraph</p></div>", new XhtmlComposer(true, false).compose(x));
  }

  @Test
  public void testEntityNumberGreaterThanFFFF_Decimal() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div>&#128567;</div>", "div");
    Assertions.assertEquals("\uD83D\uDE37", x.getFirstElement().getChildNodes().get(0).getContent());
  }

  @Test
  public void testEntityNumberGreaterThanFFFF_Hex() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div>&#x1F637;</div>", "div");
    Assertions.assertEquals("\uD83D\uDE37", x.getFirstElement().getChildNodes().get(0).getContent());
    String html = new XhtmlComposer(false).compose(x);
    Assertions.assertEquals("<div>&#x1F637;</div>", html);
  }

  @Test
  public void testFirstNamedDescendent() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div><p>test</p></div>", "div");
    Assertions.assertEquals("test", x.firstNamedDescendent("p").allText());
  }

  @Test
  public void testFirstNamedDescendentNotFound() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div><p>test</p></div>", "div");
    Assertions.assertNull(x.firstNamedDescendent("span"));
  }

  @Test
  public void testFirstNamedDescendentMultipleMatches() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div><p>first</p><p>second</p></div>", "div");
    Assertions.assertEquals("first", x.firstNamedDescendent("p").allText());
  }

  @Test
  public void testFirstNamedDescendentNestedStructure() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div><section><p>nested</p></section><p>top-level</p></div>", "div");
    Assertions.assertEquals("nested", x.firstNamedDescendent("p").allText());
  }

  @Test
  public void testFirstNamedDescendentDeepNesting() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div><a><b><c><span>deep</span></c></b></a></div>", "div");
    Assertions.assertEquals("deep", x.firstNamedDescendent("span").allText());
  }

  @Test
  public void testFirstNamedDescendentEmptyTree() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div></div>", "div");
    Assertions.assertNull(x.firstNamedDescendent("p"));
  }

  @Test
  public void testFirstNamedDescendentSelfMatch() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<p>self</p>", "p");
    Assertions.assertNotNull(x.firstNamedDescendent("p"));
  }

  @Test
  public void testFirstNamedDescendentWithAttributes() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div><p class='test'>content</p></div>", "div");
    XhtmlNode result = x.firstNamedDescendent("p");
    Assertions.assertEquals("content", result.allText());
    Assertions.assertEquals("test", result.getAttribute("class"));
  }

  @Test
  public void testFirstNamedDescendentMixedContent() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div>text<p>paragraph</p>more text<span>span</span></div>", "div");
    Assertions.assertEquals("paragraph", x.firstNamedDescendent("p").allText());
    Assertions.assertEquals("span", x.firstNamedDescendent("span").allText());
  }

  @Test
  public void testAllTextNested() throws IOException {
    XhtmlNode x = new XhtmlParser().parse("<div><p>a<b>b</b></p><ul><li>one</li><li>two<img alt='pic'/></li></ul><table><tr><td>x</td><td><img src='y'/></td></tr></table><span/>end</div>", "div");
    // the document holds the div, which ends with a line break
    Assertions.assertEquals("ab\r\n* one\r\n* twopic\r\n\r\nx [image] \r\nend\r\n", x.allText());
    Assertions.assertEquals("* one\r\n* twopic\r\n", x.firstNamedDescendent("ul").allText());
    Assertions.assertEquals("", x.firstNamedDescendent("span").allText());
  }

  @Test
  void testGeneratedHrefsAreEscaped() {
    XhtmlNode x = new XhtmlNode(NodeType.Element, "div");
    x.ah("http://snomed.info/id/{attribute}").tx("a");
    x.ah("http://example.org/x", "title").tx("b");
    x.addTag("a").setAttribute("href", "#item.a b");
    x.addTag("a").attributeNN("href", "http://example.org/a|b");
    Assertions.assertEquals("http://snomed.info/id/%7Battribute%7D", x.getChildNodes().get(0).getAttribute("href"));
    Assertions.assertEquals("http://example.org/x", x.getChildNodes().get(1).getAttribute("href"));
    Assertions.assertEquals("#item.a%20b", x.getChildNodes().get(2).getAttribute("href"));
    Assertions.assertEquals("http://example.org/a|b", x.getChildNodes().get(3).getAttribute("href"));
  }

  @Test
  void testGeneratedUrlAttributesAreEscaped() {
    XhtmlNode x = new XhtmlNode(NodeType.Element, "div");
    XhtmlNode img = x.img("icons/{name}.png", "icon");
    img.setAttribute("longdesc", "desc/a b.html");
    img.setAttribute("usemap", "#map 1");
    x.addTag("blockquote").attribute("cite", "http://example.org/a^b");
    x.addTag("area").setAttribute("href", "http://example.org/{x}");
    x.addTag("span").attribute("title", "a {title} with spaces");
    XhtmlNode svgLink = x.svgAx("diagram.html#{x}");
    Assertions.assertEquals("icons/%7Bname%7D.png", img.getAttribute("src"));
    Assertions.assertEquals("desc/a%20b.html", img.getAttribute("longdesc"));
    Assertions.assertEquals("#map 1", img.getAttribute("usemap")); // a name, not a URL
    Assertions.assertEquals("http://example.org/a%5Eb", x.getElement("blockquote").getAttribute("cite"));
    Assertions.assertEquals("http://example.org/%7Bx%7D", x.getElement("area").getAttribute("href"));
    Assertions.assertEquals("a {title} with spaces", x.getElement("span").getAttribute("title"));
    Assertions.assertEquals("diagram.html#%7Bx%7D", svgLink.getAttribute("xlink:href"));
  }

  @Test
  void testDataUrlsAreUnchanged() {
    XhtmlNode x = new XhtmlNode(NodeType.Element, "div");
    String data = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==";
    Assertions.assertEquals(data, x.img(data, "pixel").getAttribute("src"));
  }

  @Test
  void testUrlAttributeNamesIgnoreCase() {
    XhtmlNode x = new XhtmlNode(NodeType.Element, "div");
    x.addTag("a").setAttribute("HREF", "http://example.org/{x}");
    x.addTag("img").attribute("Src", "a b.png");
    Assertions.assertEquals("http://example.org/%7Bx%7D", x.getChildNodes().get(0).getAttribute("HREF"));
    Assertions.assertEquals("a%20b.png", x.getChildNodes().get(1).getAttribute("Src"));
  }

  @Test
  void testParsedHrefsAreNotEscaped() throws IOException {
    // the validator has to see what the author actually wrote
    XhtmlNode x = new XhtmlParser().parseFragment("<div xmlns=\"http://www.w3.org/1999/xhtml\"><a href=\"http://snomed.info/id/{attribute}\">a</a></div>");
    Assertions.assertEquals("http://snomed.info/id/{attribute}", x.getElement("a").getAttribute("href"));
  }
}

