package org.hl7.fhir.utilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MimeTypeTest {

  @Test
  void parametersAsTokensOrQuotedStrings() {
    // a parameter value with ':' or '/' in it has to be a quoted-string (RFC 9110); a token need not be
    MimeType mt = new MimeType("application/fhir+json; canonicalization=\"http://hl7.org/fhir/canonicalization/json#document\"; charset=utf-8");
    assertEquals("application/fhir+json", mt.getBase());
    assertEquals("http://hl7.org/fhir/canonicalization/json#document", mt.getParams().get("canonicalization"));
    assertEquals("utf-8", mt.getParams().get("charset"));
    // escapes in a quoted-string
    assertEquals("a\"b", new MimeType("text/plain; x=\"a\\\"b\"").getParams().get("x"));
    // as it has been written, unquoted
    assertEquals("http://hl7.org/fhir/canonicalization/json", new MimeType("application/fhir+json; canonicalization=http://hl7.org/fhir/canonicalization/json").getParams().get("canonicalization"));
    // a parameter with no value is left out, rather than failing
    assertEquals(0, new MimeType("text/plain; odd").getParams().size());
  }

  @Test
  void quotedValuesCanHaveSemicolons() {
    MimeType mt = new MimeType("text/plain; x=\"a;b\"; y=c");
    assertEquals("text/plain", mt.getBase());
    assertEquals("a;b", mt.getParams().get("x"));
    assertEquals("c", mt.getParams().get("y"));
    assertTrue(mt.isValid());
    // an escaped quote doesn't end the quoted-string
    MimeType mt2 = new MimeType("text/plain; x=\"a\\\";b\"; y=c");
    assertEquals("a\";b", mt2.getParams().get("x"));
    assertEquals("c", mt2.getParams().get("y"));
  }

  @Test
  void unterminatedQuoteIsInvalid() {
    assertFalse(new MimeType("text/plain; x=\"abc").isValid());
    assertFalse(new MimeType("text/plain; x=\"a;b").isValid());
    assertTrue(new MimeType("text/plain; x=\"abc\"").isValid());
  }

  @Test
  void listsDontSplitInQuotedValues() {
    java.util.List<MimeType> list = MimeType.parseList("text/plain; x=\"a,b\", text/html");
    assertEquals(2, list.size());
    assertEquals("text/plain", list.get(0).getBase());
    assertEquals("a,b", list.get(0).getParams().get("x"));
    assertTrue(list.get(0).isValid());
    assertEquals("text/html", list.get(1).getBase());
    assertTrue(list.get(1).isValid());
    // a quote that isn't closed: the rest of the list is in it, and that type is invalid
    java.util.List<MimeType> bad = MimeType.parseList("text/html, text/plain; x=\"a,b");
    assertEquals(2, bad.size());
    assertTrue(bad.get(0).isValid());
    assertFalse(bad.get(1).isValid());
  }

  @Test
  void listsSkipBlankEntries() {
    // a trailing comma (or two commas together) isn't another type
    assertEquals(2, MimeType.parseList("text/plain, text/html,").size());
    assertEquals(2, MimeType.parseList("text/plain,, text/html").size());
    assertEquals(1, MimeType.parseList("text/plain, ").size());
  }
}
