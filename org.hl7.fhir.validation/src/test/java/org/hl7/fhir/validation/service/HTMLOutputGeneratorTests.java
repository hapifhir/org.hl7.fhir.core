package org.hl7.fhir.validation.service;

import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationMessage.Source;
import org.hl7.fhir.validation.ValidationRecord;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What goes into the HTML report from the content that was validated (the location of a message has the urls of the
 * extensions in the content, and the name of the file is whatever it is) is escaped
 */
class HTMLOutputGeneratorTests {

  @Test
  void locationsFromTheContentAreEscaped() {
    List<ValidationMessage> messages = new ArrayList<>();
    messages.add(new ValidationMessage(Source.InstanceValidator, IssueType.INVALID, 3, 7,
      "Patient.extension('http://example.org/x<script>alert(1)</script>').value", "Not valid", IssueSeverity.ERROR));
    List<ValidationRecord> records = new ArrayList<>();
    records.add(new ValidationRecord("a\"><script>alert(2)</script>.json", messages));

    String html = new HTMLOutputGenerator(records).generate(1000);

    assertFalse(html.contains("<script>alert("), html);
    assertTrue(html.contains("Patient.extension('http://example.org/x&lt;script&gt;alert(1)&lt;/script&gt;').value (l3/c7)"), html);
    assertFalse(html.contains("title=\"null\""), html);
  }
}
