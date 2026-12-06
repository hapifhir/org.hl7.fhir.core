package org.hl7.fhir.utilities;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
