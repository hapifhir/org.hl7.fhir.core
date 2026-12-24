package org.hl7.fhir.utilities;

import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.hl7.fhir.utilities.MarkDownProcessor.Dialect;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarkdownTests {

  @Test
  void testMarkdownDetection() {
    testMarkdown("this is a test string", false);
    testMarkdown("this is a \r\ntest string", false);
    testMarkdown("this is a \r\ntest string", true, true);
    testMarkdown("this is a t*est strin*g", false);
    testMarkdown("this is a *test strin*g", false);
    testMarkdown("this is a *test string*", true);
    testMarkdown("this is a *test *string", false);
    testMarkdown("this is a *test* string", true);
    testMarkdown("this [is] a test string", false);
    testMarkdown("this [is](link) a test string", true);
    testMarkdown("this [is](link a test string", false);
    testMarkdown("this [is] (link) a test string", false);
    testMarkdown("this [is(link)] a test string", false);
    testMarkdown("this [is](link a test string", false);
    testMarkdown("this [i]s] (link) a test string", false);
    testMarkdown("this <https://hl7.org> is a test string", true);
    testMarkdown("this < https://hl7.org> is a test string", false);
    testMarkdown("this <mailto:info@hl7.org> is a test string", true);
    testMarkdown("this <b>is</b> a test string", false);
    testMarkdown("## heading", true);
    testMarkdown("# heading", false);
    testMarkdown("##  heading", false);
    testMarkdown("###", false);
  }

  @ParameterizedTest
  @ValueSource(strings = {"Patient", "a`b", "``a`", "`", "a```b``", " a", "a*b*[c](d)"})
  void testCodeSpan(String text) {
    // shown as it is, whatever is in it
    String html = new MarkDownProcessor(Dialect.COMMON_MARK).process("x " + MarkDownProcessor.codeSpan(text) + " y", "test");
    assertEquals("<p>x <code>" + text + "</code> y</p>", html.trim());
  }

  @Test
  void testFirstHtml() {
    // html as CommonMark reads it
    assertEquals("<p>", MarkDownProcessor.firstHtml("some text <p>more</p>"));
    assertEquals("<b>", MarkDownProcessor.firstHtml("this <b>is</b> a <i>test</i>"));
    assertEquals("<!-- note -->", MarkDownProcessor.firstHtml("a <!-- note --> b"));
    Assertions.assertTrue(MarkDownProcessor.firstHtml("<div>\nblock\n</div>").startsWith("<div>"));
    // not html: text a browser would read as a tag but CommonMark doesn't (preProcess escapes these), autolinks, code, escapes
    Assertions.assertNull(MarkDownProcessor.firstHtml("[For] Observation [the] <patient|user|system>/Observation.rs?category=x"));
    Assertions.assertNull(MarkDownProcessor.firstHtml("see <https://hl7.org> or <someone@example.org>"));
    Assertions.assertNull(MarkDownProcessor.firstHtml("a `List<String>` b"));
    Assertions.assertNull(MarkDownProcessor.firstHtml("```\n<p>code</p>\n```"));
    Assertions.assertNull(MarkDownProcessor.firstHtml("an escaped \\<p> tag"));
    Assertions.assertNull(MarkDownProcessor.firstHtml("a < b and c > d"));
    Assertions.assertNull(MarkDownProcessor.firstHtml(null));
  }

  // The html-in-markdown check (firstHtml) reports exactly what CommonMark turns into html, and nothing else: FHIR's
  // markdown is CommonMark. These tests tie that to a CommonMark renderer: rendered with raw html passed through, and
  // with it escaped, the output only differs if CommonMark made html of something, and that's what firstHtml reports

  /** html as CommonMark reads it, including tags that run script: reported */
  @ParameterizedTest
  @ValueSource(strings = {
    "some text <p>more</p>",
    "a <img src=x onerror=alert(1)> b",
    "a <IMG SRC=x ONERROR=alert(1)> b",
    "a <img src=\"x\" onerror='alert(1)'/> b",
    "a <img\nsrc=x onerror=alert(1)> b",
    "<svg onload=alert(1)>",
    "<a href=\"javascript:alert(1)\">x</a>",
    "a <x-y onclick=alert(1)>x</x-y> b",
    "a <a b='1' c=\"2\" d=e f> b",
    "<details open>\nx\n</details>",
    "<div/>",
    "</div>",
    "<script>alert(1)</script>",
    "<style>p { color: red }</style>",
    "a <!-- comment --> b",
    "<!DOCTYPE html>",
    "a <![CDATA[x]]> b",
    "a <?php echo 1 ?> b",
    "`code` and <b>bold</b>",
    "## a <b>heading</b>",
    "- a <i>list</i> item",
    "> a <b>quote</b>",
    "[<b>link</b>](https://hl7.org)",
    "| a | b |\n|---|---|\n| <b>x</b> | y |",
    "para\n<div>\nblock\n</div>"
  })
  void testFirstHtmlCommonMarkHtml(String markdown) {
    Assertions.assertNotNull(MarkDownProcessor.firstHtml(markdown), markdown);
    Assertions.assertNotEquals(renderCommonMark(markdown, false), renderCommonMark(markdown, true), markdown);
  }

  /** text that CommonMark doesn't turn into html: not reported, and a CommonMark renderer shows it as text */
  @ParameterizedTest
  @ValueSource(strings = {
    "[For] Observation [the] <patient|user|system>/Observation.rs?category=x",
    "one of <this|that|other>",
    "see <https://hl7.org> or <someone@example.org>",
    "a `List<String>` b",
    "```\n<p>code</p>\n```",
    "para\n\n    <p>indented code</p>",
    "an escaped \\<p> tag",
    "an entity &lt;p&gt;",
    "a < b and c > d",
    "a <1abc> b",
    "a < p> b",
    "a <> b",
    "a <img src=\"x> b",
    "a <a href=x b",
    "a <p\n\n> b"
  })
  void testFirstHtmlNotHtml(String markdown) {
    Assertions.assertNull(MarkDownProcessor.firstHtml(markdown), markdown);
    Assertions.assertEquals(renderCommonMark(markdown, false), renderCommonMark(markdown, true), markdown);
  }

  /**
   * Tags that a browser would read (and run), but CommonMark doesn't parse as html: not reported, because CommonMark
   * shows them as text. A CommonMark renderer escapes the '<' (the raw and escaped renderings are the same), and core's
   * renderer escapes them anyway (preProcess)
   */
  @ParameterizedTest
  @ValueSource(strings = {
    "<img/src=x onerror=alert(1)>",
    "<svg/onload=alert(1)>",
    "<x_y onmouseover=alert(1)>hover</x_y>",
    "<a:b onclick=alert(1)>x"
  })
  void testFirstHtmlBrowserOnlyTags(String markdown) {
    Assertions.assertNull(MarkDownProcessor.firstHtml(markdown), markdown);
    Assertions.assertEquals(renderCommonMark(markdown, false), renderCommonMark(markdown, true), markdown);
    Assertions.assertFalse(renderCommonMark(markdown, false).contains(markdown.substring(0, 4)), markdown);
    Assertions.assertNotEquals(markdown, MarkDownProcessor.preProcess(markdown), markdown);
    Assertions.assertFalse(new MarkDownProcessor(Dialect.COMMON_MARK).process(markdown, null).contains(markdown.substring(0, 4)), markdown);
  }

  /** plain CommonMark (with GFM tables, as core uses), with raw html passed through or escaped */
  private static String renderCommonMark(String markdown, boolean escapeHtml) {
    Node doc = Parser.builder().extensions(Collections.singleton(TablesExtension.create())).build().parse(markdown);
    return HtmlRenderer.builder().escapeHtml(escapeHtml).extensions(Collections.singleton(TablesExtension.create())).build().render(doc);
  }

  private void testMarkdown(String content, boolean isMD) {
    testMarkdown(content, isMD, false);
  }

  private void testMarkdown(String content, boolean isMD, boolean ifLines) {
    boolean test = new MarkDownProcessor(Dialect.COMMON_MARK).isProbablyMarkdown(content, ifLines);
    assertEquals(isMD, test);    
  }

  @Test
  void testStringToMarkdown() {
    // first, we test the need for replacing
    Assertions.assertEquals("<p>This is a string</p>", new MarkDownProcessor(Dialect.COMMON_MARK).process("This is a string", null).trim());
    Assertions.assertEquals("<p>This is *a string</p>", new MarkDownProcessor(Dialect.COMMON_MARK).process("This is *a string", null).trim());
    Assertions.assertNotEquals("<p>This is *a* string</p>", new MarkDownProcessor(Dialect.COMMON_MARK).process("This is *a* string", null).trim());
    Assertions.assertEquals("<p>This is *a *string</p>", new MarkDownProcessor(Dialect.COMMON_MARK).process("This is *a *string", null).trim());
    
    Assertions.assertNotEquals("<p>This genomic study analyzes CYP2D6*1 and CYP2D6*2</p>", new MarkDownProcessor(Dialect.COMMON_MARK).process("This genomic study analyzes CYP2D6*1 and CYP2D6*2", null).trim());
    Assertions.assertEquals("<p>This genomic study analyzes CYP2D6*1 and CYP2D6*2</p>", new MarkDownProcessor(Dialect.COMMON_MARK).process("This genomic study analyzes CYP2D6*1 and CYP2D6\\*2", null).trim());
    
    
    Assertions.assertEquals("This is \\*a test\\*", MarkDownProcessor.makeStringSafeAsMarkdown("This is *a test*"));
    Assertions.assertEquals("This is *a test*", MarkDownProcessor.makeMarkdownForString("This is \\*a test\\*"));
  }

}
//
//case '*':
//case '&':
//case '#':
//case '[':
//case '>':
//case '<':
//case '`':
//  -
//  |
//  :
//  ~
//  ^
//  =