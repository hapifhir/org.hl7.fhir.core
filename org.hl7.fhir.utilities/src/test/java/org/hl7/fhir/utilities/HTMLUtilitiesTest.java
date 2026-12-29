package org.hl7.fhir.utilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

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
      // A < can be inside a quoted value too: the tag goes on to the next >, whatever is in between
      Arguments.of("<img title=\"<\" src=x onerror=alert(1)>", true),
      Arguments.of("<input value=\"1 < 2\" onfocus=alert(1) autofocus>", true),
      Arguments.of("<a href='a<b'>x</a>", true),
      Arguments.of("1<x and <img src=x>", true),
      // ... and a < that isn't the start of a tag doesn't hide a later one that is
      Arguments.of("a<b and c<br>d", true),
      Arguments.of("a < b <script x>", true),
      Arguments.of("a<b and c<d>e", false),
      Arguments.of("a<b, c<d and e>f", false),
      Arguments.of("<<<<>>>>", false),
      Arguments.of("a<b and c<d", false),
      // The elements that matter by being there are elements with no attributes too
      Arguments.of("<plaintext>", true),
      Arguments.of("<xmp>", true),
      Arguments.of("<noembed>", true),
      Arguments.of("<noframes>", true),
      Arguments.of("<XMP x>", true),
      // Elements that are no longer in HTML, but that browsers still read
      Arguments.of("<applet>", true),
      Arguments.of("<center>", true),
      Arguments.of("<big>", true),
      Arguments.of("<image>", true),
      Arguments.of("<listing>", true),
      Arguments.of("<nobr>", true),
      Arguments.of("<center and more>", false),
      Arguments.of("1<x/2>3", false),
      // Comparison operators — not angle brackets enclosing a tag
      Arguments.of("3 < 5 > 2", false),
      // Empty string
      Arguments.of("", false),
      // Tag content starting with a digit
      Arguments.of("<123><456>", false)
    );
  }

  // strings that make each < read on to a far off >, or that have no > at all: the time taken must not be in
  // proportion to the square of the length (a million repeats took minutes when it was)
  static Stream<Arguments> longInputCases() {
    return Stream.of(
      Arguments.of("<", "", false),
      Arguments.of("<", ">", false),
      Arguments.of("<a ", "", false),
      Arguments.of("<y ", ">", false),
      Arguments.of("<y hidden ", ">", false),
      Arguments.of("<y x", "> ", false),
      Arguments.of("<a<", ">", false),
      Arguments.of("<y      ", "z>", false),
      Arguments.of("<y hidden ", "<a>", true),
      Arguments.of("<y <a hidden hidden ", ">", true)
    );
  }

  @ParameterizedTest
  @MethodSource("longInputCases")
  void testContainsHtmlTagsTimeOnLongInput(String repeated, String end, boolean expected) {
    String input = repeated.repeat(1_000_000) + end;
    assertEquals(expected, assertTimeoutPreemptively(Duration.ofSeconds(10), () -> HTMLUtilities.containsHtmlTags(input)));
  }

  @ParameterizedTest
  @MethodSource("containsHtmlTagsCases")
  void testContainsHtmlTags(String input, boolean expected) {
    assertEquals(expected, HTMLUtilities.containsHtmlTags(input));
  }
}
