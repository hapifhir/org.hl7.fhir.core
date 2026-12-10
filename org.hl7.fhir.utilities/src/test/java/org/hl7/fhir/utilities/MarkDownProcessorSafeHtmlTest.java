package org.hl7.fhir.utilities;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * MarkDownProcessor.markdownToSafeHtml: html for scripts to insert in the browser, where nothing checks it afterwards
 */
class MarkDownProcessorSafeHtmlTest {

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
    "plain *text*|<p>plain <em>text</em></p>",
    "[x](page.html) [y](http://a.org/b) [z](mailto:a@b.org)|<p><a href=\"page.html\">x</a> <a href=\"http://a.org/b\">y</a> <a href=\"mailto:a@b.org\">z</a></p>",
    "[x](javascript:alert(1))|<p><a href=\"\">x</a></p>",
    "[x](JaVaScRiPt:alert(1))|<p><a href=\"\">x</a></p>",
    "[x](java&#x09;script:alert(1))|<p><a href=\"\">x</a></p>",
    "[x](vbscript:x) ![i](data:text/html;base64,PHNjcmlwdD4=)|<p><a href=\"\">x</a> <img src=\"\" alt=\"i\" /></p>",
    "<img src=x onerror=alert(1)>|<p>&lt;img src=x onerror=alert(1)&gt;</p>",
    "<b>bold</b>|<p>&lt;b&gt;bold&lt;/b&gt;</p>",
    "[y](z){: onmouseover=\"alert(2)\"}|<p><a href=\"z\">y</a>{: onmouseover=&quot;alert(2)&quot;}</p>",
    "<javascript:alert(3)>|<p><a href=\"\">javascript:alert(3)</a></p>"
  })
  void safeHtml(String md, String html) {
    Assertions.assertEquals(html, MarkDownProcessor.markdownToSafeHtml(md));
  }
}
