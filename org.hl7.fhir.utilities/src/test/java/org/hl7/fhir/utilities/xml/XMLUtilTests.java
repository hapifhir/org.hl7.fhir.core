package org.hl7.fhir.utilities.xml;

import net.sf.saxon.trans.XPathException;
import org.hl7.fhir.utilities.filesystem.ManagedFileAccess;
import org.hl7.fhir.utilities.xslt.XsltUtilities;
import org.junit.Test;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;
import javax.xml.transform.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class XMLUtilTests {
  @Test
  public void testDocumentBuilderThrowsExceptionForExternalEntity() throws ParserConfigurationException, IOException {
    DocumentBuilderFactory factory = XMLUtil.newXXEProtectedDocumentBuilderFactory();
    DocumentBuilder safeBuilder = factory.newDocumentBuilder();

    File file = ManagedFileAccess.file("src/test/resources/xml/evil-resource.xml");

    SAXParseException e = assertThrows(SAXParseException.class, ()-> safeBuilder.parse(file));
    assertThat(e.getMessage()).contains("DOCTYPE is disallowed");
  }

  // A document nested far beyond MAX_ELEMENT_DEPTH must fail with a SAXException during DOM
  // construction (via jdk.xml.maxElementDepth) rather than a StackOverflowError inside Xerces.
  @Test
  public void testDocumentBuilderBoundsElementDepth() throws ParserConfigurationException {
    DocumentBuilderFactory factory = XMLUtil.newXXEProtectedDocumentBuilderFactory();
    int depth = 5000;
    StringBuilder b = new StringBuilder("<root xmlns=\"urn:x\">");
    for (int i = 0; i < depth; i++) b.append("<a>");
    b.append("x");
    for (int i = 0; i < depth; i++) b.append("</a>");
    b.append("</root>");
    assertThrows(SAXException.class, () -> {
      DocumentBuilder builder = factory.newDocumentBuilder();
      builder.parse(new InputSource(new StringReader(b.toString())));
    });
  }

  @Test
  public void testTransformerFactoryThrowsExceptionForExternalEntity() throws ParserConfigurationException, IOException, SAXException, TransformerException {
    DocumentBuilderFactory factory = XMLUtil.newXXEProtectedDocumentBuilderFactory();
    DocumentBuilder safeBuilder = factory.newDocumentBuilder();
    TransformerFactory tf = XMLUtil.newXXEProtectedTransformerFactory();

    assertTransformerFactoryThrowsExceptionOnEvilTransform(safeBuilder, tf);
  }

  @Test
  public void testSaxParserFactoryThrowsExceptionForExternalEntity() throws ParserConfigurationException, IOException, SAXException, TransformerException {

    SAXParserFactory spf = XMLUtil.newXXEProtectedSaxParserFactory();
    spf.setNamespaceAware(true);
    spf.setValidating(false);
    XMLReader xmlReader = XMLUtil.getXXEProtectedXMLReader(spf);

    File templateFile = ManagedFileAccess.file("src/test/resources/xml/evil-resource.xml");

    SAXParseException e = assertThrows(SAXParseException.class, () -> xmlReader.parse(new StreamSource(templateFile).getSystemId()));
    assertThat(e.getMessage()).contains("DOCTYPE is disallowed");
  }

  // for a parser that has no depth limit of its own to set (see getXXEProtectedXMLReader)
  @Test
  public void testDepthLimitingFilterRefusesADocumentThatIsTooDeep() throws Exception {
    SAXParserFactory spf = XMLUtil.newXXEProtectedSaxParserFactory();
    spf.setNamespaceAware(true);
    java.util.List<String> seen = new java.util.ArrayList<>();
    org.xml.sax.helpers.DefaultHandler handler = new org.xml.sax.helpers.DefaultHandler() {
      @Override
      public void startElement(String uri, String localName, String qName, org.xml.sax.Attributes attributes) {
        seen.add(localName);
      }
    };

    XMLReader ok = new XMLUtil.DepthLimitingXMLFilter(XMLUtil.getXXEProtectedXMLReader(spf), 3);
    ok.setContentHandler(handler);
    ok.parse(new org.xml.sax.InputSource(new java.io.StringReader("<a><b><c/><c/></b><b><c/></b></a>")));
    assertThat(seen).containsExactly("a", "b", "c", "c", "b", "c");

    XMLReader tooDeep = new XMLUtil.DepthLimitingXMLFilter(XMLUtil.getXXEProtectedXMLReader(spf), 3);
    tooDeep.setContentHandler(handler);
    SAXException e = assertThrows(SAXException.class, () -> tooDeep.parse(new org.xml.sax.InputSource(new java.io.StringReader("<a><b><c><d/></c></b></a>"))));
    assertThat(e.getMessage()).contains("nested 4 levels deep");
  }

  @Test
  public void testSaxonTransformerFactoryThrowsExceptionForExternalEntity() throws ParserConfigurationException, IOException, SAXException, TransformerException {
    DocumentBuilderFactory factory = XMLUtil.newXXEProtectedDocumentBuilderFactory();
    DocumentBuilder safeBuilder = factory.newDocumentBuilder();
    TransformerFactory tf = XsltUtilities.newXXEProtectedSaxonTransformerFactory();

    assertTransformerFactoryThrowsExceptionOnEvilTransform(safeBuilder, tf);
  }

  private static void assertTransformerFactoryThrowsExceptionOnEvilTransform(DocumentBuilder safeBuilder, TransformerFactory tf) throws IOException, SAXException, TransformerConfigurationException {
    File file = ManagedFileAccess.file("src/test/resources/xml/resource.xml");

    Document document = safeBuilder.parse(file);
    StringWriter sw = new StringWriter();

    File templateFile = ManagedFileAccess.file("src/test/resources/xml/evil-transform.xslt");
    Source xsltSource = new StreamSource(templateFile);
    Transformer transformer = tf.newTransformer(xsltSource);
    transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
    transformer.setOutputProperty(OutputKeys.METHOD, "xml");
    transformer.setOutputProperty(OutputKeys.INDENT, "yes");
    transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");

    XPathException e = assertThrows(XPathException.class, () -> transformer.transform(new DOMSource(document), new StreamResult(sw)));
    assertThat(e.getMessage()).contains("Access to URI", "has been prohibited");
  }

  @SuppressWarnings("checkstyle:saxParserFactoryNewInstance")
  @Test
  public void testXMLReaderThrowsExceptionForExternalEntity() {
    SAXParserFactory spf = SAXParserFactory.newInstance();

    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> XMLUtil.getXXEProtectedXMLReader(spf));
    assertThat(e.getMessage()).contains("SAXParserFactory has insecure feature setting");
  }
}
