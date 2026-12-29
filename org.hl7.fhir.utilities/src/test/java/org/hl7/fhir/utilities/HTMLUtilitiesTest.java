package org.hl7.fhir.utilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HTMLUtilitiesTest {

  // Created by claude-sonnet-4-6
  static Stream<Arguments> containsHtmlTagsCases() {
    return Stream.of(
      // Two simple tags
      Arguments.of("<div><span>", true),
      // Tag with attribute followed by a second tag
      Arguments.of("<p class=\"note\"><br>", true),
      // Tag with multiple attributes followed by a second tag
      Arguments.of("<div id=\"main\" style=\"color:red\"><span>", true),
      // Tags embedded in surrounding text
      Arguments.of("some text <em>content<strong>", true),
      // Opening tag followed by closing tag and another opening tag
      Arguments.of("<h1>heading</h1><h2>", true),
      // Table tags
      Arguments.of("<table><tr>", true),

      // Plain text — no angle brackets
      Arguments.of("no html here", false),
      // Single opening tag: found without a second '<'
      Arguments.of("<div>", true),
      Arguments.of("<img src=x onerror=alert(1)>", true),
      Arguments.of("a <script>", true),
      // Closing tags only: content starts with '/', does not match [a-zA-Z]
      Arguments.of("</div></span>", false),
      // Self-closing tag
      Arguments.of("<br/>", true),
      Arguments.of("x<br/>y<br/>z", true),
      // A tag with an attribute that HTML allows without a value, and a tag with a space before the end
      Arguments.of("<script async>", true),
      Arguments.of("line<br />line", true),
      // Any name, when an attribute has a value
      Arguments.of("<x onclick=\"alert(1)\">", true),
      // Text with < and > that is not a tag: words after the name are not attributes, and the name is not an element
      Arguments.of("x<y and z>w", false),
      Arguments.of("if a<b and c>d then", false),
      Arguments.of("x<y and z>w<q", false),
      Arguments.of("i<j>k", false),
      // Words that aren't attributes don't stop a later attribute with a value being seen, or hide an element that matters by being there
      Arguments.of("<img x src=1 onerror=alert(1)>", true),
      Arguments.of("<img \"x\" src=1 onerror=alert(1)>", true),
      Arguments.of("<script x>alert(1)", true),
      Arguments.of("start<time and time>end", false),
      // ... but this can't be told from a bold tag
      Arguments.of("a<b>c", true),
      // A / between attributes is read as a space by a browser, and a > can be inside a quoted value
      Arguments.of("<img/src=x/onerror=alert(1)>", true),
      Arguments.of("<img title=\">\" onerror=\"alert(1)\">", true),
      Arguments.of("x<y>z", false),
      Arguments.of("1<x/2>3", false),
      // Comparison operators — not angle brackets enclosing a tag
      Arguments.of("3 < 5 > 2", false),
      // Empty string
      Arguments.of("", false),
      // Tag content starting with a digit
      Arguments.of("<123><456>", false)
    );
  }

  @ParameterizedTest
  @MethodSource("containsHtmlTagsCases")
  void testContainsHtmlTags(String input, boolean expected) {
    assertEquals(expected, HTMLUtilities.containsHtmlTags(input));
  }
}
