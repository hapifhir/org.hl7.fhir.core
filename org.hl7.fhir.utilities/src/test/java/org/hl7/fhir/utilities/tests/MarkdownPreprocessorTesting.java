package org.hl7.fhir.utilities.tests;

import org.hl7.fhir.utilities.MarkDownProcessor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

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
    "<HTTP://hl7.org/fhir>|<HTTP://hl7.org/fhir>",
    "<mailto:someone@example.org>|<mailto:someone@example.org>",
    // ... but not with an uncommon scheme and a /: a renderer that passes html through reads that as a tag
    "<ab:c/onclick=alert(1)>|\\<ab:c/onclick=alert(1)>",
    "<x/onclick=a@example.org>|\\<x/onclick=a@example.org>",
    // not tags
    "a < b|a < b",
    "a <b|a <b",
    "<1>|<1>",
    "x <= y|x <= y"
  })
  void testTagsAsABrowserReadsThem(String source, String expected) {
    Assertions.assertEquals(expected, MarkDownProcessor.preProcess(source));
  }

  /** code spans: a \\ is literal there */
  @Test
  void testCodeSpansNotEscaped() {
    Assertions.assertEquals("`Map<K,V>`", MarkDownProcessor.preProcess("`Map<K,V>`"));
    Assertions.assertEquals("``a <b> ` c``", MarkDownProcessor.preProcess("``a <b> ` c``"));
    Assertions.assertEquals("`List<String>` and \\<b>", MarkDownProcessor.preProcess("`List<String>` and <b>"));
    Assertions.assertEquals("\\<b>`<i>`\\</b>", MarkDownProcessor.preProcess("<b>`<i>`</b>"));
    // a line that starts with <script>, <div> etc ends the paragraph, and the code span with it: that's html
    Assertions.assertEquals("`a\n\\<script>alert(1)\\</script>`", MarkDownProcessor.preProcess("`a\n<script>alert(1)</script>`"));
    Assertions.assertEquals("`a\n\\<div onmouseover=alert(1)>x\\</div>`", MarkDownProcessor.preProcess("`a\n<div onmouseover=alert(1)>x</div>`"));
    Assertions.assertEquals("`a\n\\<!-- x -->`", MarkDownProcessor.preProcess("`a\n<!-- x -->`"));
    // ... but an <img> can't end a paragraph: it's in the code span
    Assertions.assertEquals("`a\n<img src=x onerror=alert(1)>`", MarkDownProcessor.preProcess("`a\n<img src=x onerror=alert(1)>`"));
    // not a code span (no closing `): escaped
    Assertions.assertEquals("`a \\<b>", MarkDownProcessor.preProcess("`a <b>"));
  }

  /** code blocks: a \\ is literal there */
  @ParameterizedTest
  @ValueSource(strings = {
    "```\n<b>x</b>\n```",
    "~~~xml\n<b>x</b>\n~~~",
    "text\n\n    <b>x</b>\n",
    "```\r\n<b>x</b>\r\n```"
  })
  void testCodeBlocksNotEscaped(String source) {
    Assertions.assertEquals(source, MarkDownProcessor.preProcess(source));
  }

  /** what's shown, not just what preProcess does */
  @ParameterizedTest
  @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
    // html is shown as text
    "<b>x</b>|<p>&lt;b&gt;x&lt;/b&gt;</p>",
    "a <img src=x onerror=alert(1)> b|<p>a &lt;img src=x onerror=alert(1)&gt; b</p>",
    // no stray backslashes in code
    "`Map<K,V>`|<p><code>Map&lt;K,V&gt;</code></p>",
    "`List<String>` and <i>|<p><code>List&lt;String&gt;</code> and &lt;i&gt;</p>",
    // autolinks are links
    "<https://hl7.org/fhir>|<p><a href=\"https://hl7.org/fhir\">https://hl7.org/fhir</a></p>",
    "<ab:c/onclick=alert(1)>|<p>&lt;ab:c/onclick=alert(1)&gt;</p>"
  })
  void testRendered(String source, String expected) {
    Assertions.assertEquals(expected, new MarkDownProcessor(MarkDownProcessor.Dialect.COMMON_MARK).process(source, "test").trim());
  }

  /** process() drops urls that run script, and keeps the rest */
  @ParameterizedTest
  @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
    "<javascript:alert(1)>|<p><a href=\"\">javascript:alert(1)</a></p>",
    "[x](javascript:alert(1))|<p><a href=\"\">x</a></p>",
    "[x](JavaScript:alert(1))|<p><a href=\"\">x</a></p>",
    "[x](java&#9;script:alert(1))|<p><a href=\"\">x</a></p>",
    "[x](&#32;javascript:alert(1))|<p><a href=\"\">x</a></p>",
    "[x](vbscript:msgbox)|<p><a href=\"\">x</a></p>",
    "[x](data:text/html,x)|<p><a href=\"\">x</a></p>",
    "[x](data:image/svg+xml,x)|<p><a href=\"\">x</a></p>",
    "[x](data:IMAGE/SVG+XML;base64,x)|<p><a href=\"\">x</a></p>",
    "[x](data:,x)|<p><a href=\"\">x</a></p>",
    "[x](data:image/png;base64,iVBOR)|<p><a href=\"data:image/png;base64,iVBOR\">x</a></p>",
    "[x](Data:Image/JPEG,x)|<p><a href=\"Data:Image/JPEG,x\">x</a></p>",
    "![x](data:image/png;base64,iVBOR)|<p><img src=\"data:image/png;base64,iVBOR\" alt=\"x\" /></p>",
    "![x](data:image/svg+xml,x)|<p><img src=\"data:image/svg+xml,x\" alt=\"x\" /></p>",
    "![x](javascript:alert(1))|<p><img src=\"\" alt=\"x\" /></p>",
    "[x](https://hl7.org)|<p><a href=\"https://hl7.org\">x</a></p>",
    "[x](urn:oid:1.2.3)|<p><a href=\"urn:oid:1.2.3\">x</a></p>",
    "[x](a/javascript:b)|<p><a href=\"a/javascript:b\">x</a></p>",
    "[x](#javascript:b)|<p><a href=\"#javascript:b\">x</a></p>"
  })
  void testRenderedUrls(String source, String expected) {
    Assertions.assertEquals(expected, new MarkDownProcessor(MarkDownProcessor.Dialect.COMMON_MARK).process(source, "test").trim());
  }

  @Test
  void testRenderedCodeBlock() {
    String html = new MarkDownProcessor(MarkDownProcessor.Dialect.COMMON_MARK).process("```\n<b>x</b>\n```", "test").trim();
    Assertions.assertEquals("<pre><code>&lt;b&gt;x&lt;/b&gt;\n</code></pre>", html);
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
