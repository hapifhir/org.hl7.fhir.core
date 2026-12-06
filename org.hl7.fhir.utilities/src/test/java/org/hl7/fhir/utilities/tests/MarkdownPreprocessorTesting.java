package org.hl7.fhir.utilities.tests;

import org.hl7.fhir.utilities.MarkDownProcessor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class MarkdownPreprocessorTesting {

  @Test
  public void testSimple() throws IOException {
    assertEquals(MarkDownProcessor.preProcess("1 < 2"), "1 < 2");
  }
  
  @Test
  public void testHTML() throws IOException {
    assertEquals(MarkDownProcessor.preProcess("<type>"), "\\<type>");
    assertEquals(MarkDownProcessor.preProcess("\\<type>"), "\\<type>");
    assertEquals(MarkDownProcessor.preProcess("</type>"), "\\</type>");
    assertEquals(MarkDownProcessor.preProcess("<http://hl7.org>"), "<http://hl7.org>");
    assertEquals(MarkDownProcessor.preProcess("\\<http://hl7.org>"), "\\<http://hl7.org>");
  }


  @Test
  public void testBorder() throws IOException {
    assertEquals(MarkDownProcessor.preProcess("<>"), "<>");
    assertEquals(MarkDownProcessor.preProcess("><"), "><");
  }

  /** tags as a browser reads them: any name that starts with a letter, ended by whitespace, / or > */
  @ParameterizedTest
  @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
    "a<br/>b|a\\<br/>b",
    "<img/src=x onerror=alert(1)>|\\<img/src=x onerror=alert(1)>",
    "<a:b onmouseover=alert(1)>x|\\<a:b onmouseover=alert(1)>x",
    "<x_y onclick=alert(1)>|\\<x_y onclick=alert(1)>",
    "<x.y>|\\<x.y>",
    "</x.y>|\\</x.y>",
    // an escaped backslash, then a tag; an escaped <
    "\\\\<img src=x>|\\\\\\<img src=x>",
    "\\\\\\<img src=x>|\\\\\\<img src=x>",
    // comments, declarations, processing instructions: escaped unless they are already
    "<!-- x -->|\\<!-- x -->",
    "\\<!-- x -->|\\<!-- x -->",
    "<?x?>|\\<?x?>",
    // autolinks aren't html
    "<https://hl7.org/fhir>|<https://hl7.org/fhir>",
    "<someone@example.org>|<someone@example.org>",
    "<urn:oid:1.2.3>|<urn:oid:1.2.3>",
    // not tags
    "a < b|a < b",
    "a <b|a <b",
    "<1>|<1>",
    "x <= y|x <= y"
  })
  void testTagsAsABrowserReadsThem(String source, String expected) {
    Assertions.assertEquals(expected, MarkDownProcessor.preProcess(source));
  }

  /** a scan, not a regex: no quadratic behaviour on long runs of < */
  @Test
  void testLongInput() {
    String s = "<a".repeat(200000);
    Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () -> MarkDownProcessor.preProcess(s));
    String t = "<a ".repeat(200000) + ">";
    Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () -> MarkDownProcessor.preProcess(t));
  }
}
