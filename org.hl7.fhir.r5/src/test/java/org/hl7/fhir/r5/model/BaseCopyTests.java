package org.hl7.fhir.r5.model;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

class BaseCopyTests {

  @Test
  void testCopyTuple() {
    Patient patient = new Patient();
    patient.setActive(true);
    Tuple tuple = new Tuple();
    tuple.addProperty("a", List.of(new StringType("x"), new StringType("y")));
    tuple.addProperty("b", List.of(patient));
    Tuple copy = (Tuple) tuple.copy();
    Assertions.assertEquals(2, copy.listChildrenByName("a", true).length);
    Assertions.assertEquals("y", copy.listChildrenByName("a", true)[1].primitiveValue());
    Patient copied = (Patient) copy.listChildrenByName("b", true)[0];
    Assertions.assertNotSame(patient, copied);
    Assertions.assertTrue(copied.equalsDeep(patient));
  }

  @Test
  void testCopyFormatComments() {
    Patient pre = new Patient();
    pre.addFormatCommentsPre(List.of("before"));
    Patient post = new Patient();
    post.addFormatCommentsPost(List.of("after"));
    Patient dst = new Patient();

    dst.copyFormatComments(pre);
    Assertions.assertEquals(List.of("before"), dst.getFormatCommentsPre());
    Assertions.assertFalse(dst.hasFormatCommentPost());

    dst.copyFormatComments(post);
    Assertions.assertFalse(dst.hasFormatCommentPre());
    Assertions.assertEquals(List.of("after"), dst.getFormatCommentsPost());

    dst.getFormatCommentsPost().add("more");
    Assertions.assertEquals(1, post.getFormatCommentsPost().size());
    dst.copyFormatComments(new Patient());
    Assertions.assertFalse(dst.hasFormatComment());
  }

  @Test
  void testCopyDivOfANarrative() throws Exception {
    Patient patient = new Patient();
    patient.getText().setDivAsString("<div>some text</div>");
    XhtmlType copy = new XhtmlType(patient.getText()).copy();
    Assertions.assertEquals("some text", copy.getXhtml().allText());
    copy.getXhtml().tx("more");
    Assertions.assertEquals("some text", patient.getText().getDiv().allText());
  }

  @Test
  void testRemoveExtensionRemovesModifierExtensions() {
    Patient.ContactComponent contact = new Patient.ContactComponent();
    contact.addExtension("http://example.org/a", new StringType("1"));
    contact.addModifierExtension(new Extension("http://example.org/b"));
    contact.addModifierExtension(new Extension("http://example.org/c"));
    contact.removeExtension("http://example.org/b");
    Assertions.assertEquals(1, contact.getExtension().size());
    Assertions.assertEquals(1, contact.getModifierExtension().size());
    Assertions.assertEquals("http://example.org/c", contact.getModifierExtension().get(0).getUrl());
  }
}
