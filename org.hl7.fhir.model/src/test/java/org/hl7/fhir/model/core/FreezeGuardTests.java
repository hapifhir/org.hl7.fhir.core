package org.hl7.fhir.model.core;

import ca.uhn.fhir.model.api.TemporalPrecisionEnum;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.ValidationInformation;
import org.hl7.fhir.model.core.Enumerations.AdministrativeGender;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.hl7.fhir.model.extensions.ExtensionUtilities;
import org.hl7.fhir.model.utilities.Tuple;
import org.hl7.fhir.utilities.FhirPublication;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * The frozen checks on the paths that don't go through the generated setters: copying onto an object, the
 * hand-written Period and Parameters setters, and serialisation
 */
class FreezeGuardTests {

  private static final IModelContext CONTEXT = ModelContext.minimalContext();

  @Test
  void testFrozenCheckNamesTheType() {
    Patient patient = new Patient(CONTEXT);
    patient.freeze();
    IllegalStateException e = Assertions.assertThrows(IllegalStateException.class, () -> patient.setActive(true));
    Assertions.assertTrue(e.getMessage().contains("Patient"), e.getMessage());
  }

  @Test
  void testCopyOntoAFrozenObjectChangesNothing() {
    Patient src = new Patient(CONTEXT);
    src.setGender(AdministrativeGender.FEMALE);
    src.addName().setFamily("Muster");
    Patient dst = new Patient(CONTEXT);
    dst.setGender(AdministrativeGender.MALE);
    dst.freeze();

    Assertions.assertThrows(IllegalStateException.class, () -> src.copyValues(dst, Base.COPY_ALL));
    Assertions.assertThrows(IllegalStateException.class, () -> src.assignValues(dst, Base.COPY_ALL));
    // the check comes before anything is copied
    Assertions.assertEquals(AdministrativeGender.MALE, dst.getGender());
    Assertions.assertFalse(dst.hasName());
  }

  @Test
  void testCopyOntoAFrozenPrimitiveChangesNothing() {
    StringType dst = new StringType(CONTEXT, "a");
    dst.freeze();
    Assertions.assertThrows(IllegalStateException.class, () -> new StringType(CONTEXT, "b").copyValues(dst, Base.COPY_ALL));
    Assertions.assertEquals("a", dst.getValue());
  }

  @Test
  void testCopyOntoAnUnfrozenObject() {
    Patient src = new Patient(CONTEXT);
    src.setGender(AdministrativeGender.FEMALE);
    src.setUserData("x", "y");
    src.freeze(); // a frozen source can be copied from
    Patient dst = new Patient(CONTEXT);

    src.copyValues(dst, Base.COPY_ALL);
    Assertions.assertEquals(AdministrativeGender.FEMALE, dst.getGender());
    Assertions.assertEquals("y", dst.getUserData("x"));
    Assertions.assertFalse(dst.isFrozen());
  }

  /** makeProperty says the caller is about to change the value, so it's refused even though it changes nothing itself */
  @Test
  void testMakePropertyOnAFrozenPrimitive() {
    StringType s = new StringType(CONTEXT, "a");
    Assertions.assertSame(s, s.makeProperty("value"));
    s.freeze();
    Assertions.assertThrows(IllegalStateException.class, () -> s.makeProperty("value"));
  }

  @Test
  void testNamedElementExtensionChecksFrozen() {
    NamedElementExtension ext = new NamedElementExtension("name", new StringType(CONTEXT, "a"));
    ext.setProperty("value[x]", new StringType(CONTEXT, "b"));
    Assertions.assertEquals("b", ext.getValue().primitiveValue());
    ext.freeze();
    Assertions.assertThrows(IllegalStateException.class, () -> ext.setValue(new StringType(CONTEXT, "c")));
    Assertions.assertThrows(IllegalStateException.class, () -> ext.setProperty("value[x]", new StringType(CONTEXT, "c")));
    Assertions.assertThrows(IllegalStateException.class, () -> ext.getValue().setProperty("value", new StringType(CONTEXT, "c")));
    Assertions.assertEquals("b", ext.getValue().primitiveValue());
  }

  @Test
  void testPeriodDateSettersCheckFrozen() {
    Period period = new Period(CONTEXT);
    Date now = new Date();
    period.setStart(now, TemporalPrecisionEnum.DAY);
    period.setEnd(now, TemporalPrecisionEnum.DAY);
    // through the element setters: the values carry the Period's context
    Assertions.assertSame(CONTEXT, period.getStartElement().getModelContext());
    Assertions.assertSame(CONTEXT, period.getEndElement().getModelContext());

    period.freeze();
    Assertions.assertThrows(IllegalStateException.class, () -> period.setStart(now, TemporalPrecisionEnum.SECOND));
    Assertions.assertThrows(IllegalStateException.class, () -> period.setEnd(now, TemporalPrecisionEnum.SECOND));
    Assertions.assertEquals(TemporalPrecisionEnum.DAY, period.getStartElement().getPrecision());
  }

  @Test
  void testParametersSetParameterChecksFrozen() {
    Parameters params = new Parameters(CONTEXT);
    ParametersParameterComponent p = new ParametersParameterComponent();
    p.setName("a");
    params.setParameter(p);
    // added through the generated list: it carries the context, and a later add through the list is checked too
    Assertions.assertSame(CONTEXT, params.getParameter("a").getModelContext());

    params.freeze();
    ParametersParameterComponent q = new ParametersParameterComponent();
    q.setName("b");
    Assertions.assertThrows(IllegalStateException.class, () -> params.setParameter(q));
    Assertions.assertThrows(IllegalStateException.class, () -> params.getParameterList().add(q));
    Assertions.assertEquals(1, params.getParameterList().size());
  }

  @Test
  void testParametersSetParameterOnEmpty() {
    Parameters params = new Parameters(CONTEXT);
    params.freeze();
    ParametersParameterComponent p = new ParametersParameterComponent();
    p.setName("a");
    Assertions.assertThrows(IllegalStateException.class, () -> params.setParameter(p));
    Assertions.assertFalse(params.hasParameter());
  }

  @Test
  void testFreezingIsNotSerialised() throws IOException, ClassNotFoundException {
    Patient patient = new Patient(); // no context: a ModelContext isn't Serializable
    patient.setActive(true);
    patient.addName().setFamily("Muster");
    patient.freezeUserData();

    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
      out.writeObject(patient);
    }
    Patient copy;
    try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
      copy = (Patient) in.readObject();
    }
    // complex nodes and primitives come back the same way: unfrozen
    Assertions.assertFalse(copy.isFrozen());
    Assertions.assertFalse(copy.isUserDataFrozen());
    Assertions.assertFalse(copy.getNameFirstRep().isFrozen());
    Assertions.assertFalse(copy.getActiveElement().isFrozen());
    Assertions.assertTrue(copy.getActive());
  }

  /** freeze() leaves the user data open, freezeUserData() closes it, for the whole tree, and unfreeze() opens it */
  @Test
  void testFreezeUserData() {
    Patient patient = new Patient(CONTEXT);
    HumanName name = patient.addName().setFamily("Muster");
    patient.freeze();
    name.setUserData("x", "1");
    Assertions.assertFalse(name.isUserDataFrozen());

    patient.freezeUserData();
    Assertions.assertThrows(IllegalStateException.class, () -> patient.setUserData("x", "2"));
    Assertions.assertThrows(IllegalStateException.class, () -> name.setUserData("x", "2"));
    Assertions.assertThrows(IllegalStateException.class, () -> name.setUserDataINN("x", "2"));
    Assertions.assertThrows(IllegalStateException.class, () -> name.clearUserData("x"));
    Assertions.assertThrows(IllegalStateException.class, () -> name.clearUserData());
    Assertions.assertThrows(IllegalStateException.class, () -> name.setFamily("Other"));
    Assertions.assertEquals("1", name.getUserData("x"));

    // freezing the content again doesn't open the user data
    patient.freeze();
    Assertions.assertTrue(name.isUserDataFrozen());

    patient.unfreeze();
    name.setUserData("x", "2");
    name.setFamily("Other");
    Assertions.assertEquals("2", name.getUserData("x"));
  }

  @Test
  void testFormatCommentsCheckFrozen() {
    Patient src = new Patient(CONTEXT);
    src.addFormatCommentsPre(List.of("other"));
    Patient patient = new Patient(CONTEXT);
    patient.addFormatCommentsPre(List.of("a comment"));
    patient.freeze();
    // whether there are comments already (pre) or not (post)
    Assertions.assertThrows(IllegalStateException.class, () -> patient.addFormatCommentsPre(List.of("x")));
    Assertions.assertThrows(IllegalStateException.class, () -> patient.addFormatCommentsPost(List.of("x")));
    Assertions.assertThrows(IllegalStateException.class, () -> patient.copyFormatComments(src));
    Assertions.assertThrows(UnsupportedOperationException.class, () -> patient.getFormatCommentsPre().add("x"));
    Assertions.assertEquals(List.of("a comment"), patient.getFormatCommentsPre());
  }

  @Test
  void testValidationInformation() {
    StructureDefinition sd = new StructureDefinition(CONTEXT);
    StructureDefinition other = new StructureDefinition(CONTEXT);
    ElementDefinition ed = new ElementDefinition(CONTEXT);
    ValidationInformation.ValidationMode mode = new ValidationInformation.ValidationMode(ValidationInformation.ValidationReason.values()[0], ValidationInformation.ProfileSource.values()[0]);
    Patient patient = new Patient(CONTEXT);
    Assertions.assertTrue(patient.getValidationInfoForProfile(sd).isEmpty());
    Assertions.assertFalse(patient.isValid());

    ValidationInformation first = patient.addDefinition(sd, ed, mode);
    ValidationInformation second = patient.addDefinition(other, ed, mode);
    Assertions.assertEquals(List.of(first), patient.getValidationInfoForProfile(sd));
    first.setValid(true);
    Assertions.assertFalse(patient.isValid());
    second.setValid(true);
    Assertions.assertTrue(patient.isValid());

    patient.freeze();
    Assertions.assertThrows(IllegalStateException.class, () -> patient.addDefinition(sd, ed, mode));
  }

  /** a tuple has its own lists: the caller's can't be used to change it */
  @Test
  void testTupleDoesntShareTheCallersLists() {
    List<Base> a = new ArrayList<>(List.of(new StringType("a")));
    List<Base> b = new ArrayList<>(List.of(new StringType("b")));
    Tuple tuple = Tuple.fromMapList(FhirPublication.R6, Map.of("a", a));
    tuple.addProperty("b", b);
    tuple.freeze();
    a.add(new StringType("x"));
    b.add(new StringType("x"));
    Assertions.assertEquals(1, tuple.getNamedValue("a", true).length);
    Assertions.assertEquals(1, tuple.getNamedValue("b", true).length);
  }

  @Test
  void testGetExtensionFloat() {
    Patient patient = new Patient(CONTEXT);
    patient.addExtension("http://example.org/decimal", new DecimalType("1.5"));
    patient.addExtension("http://example.org/integer", new IntegerType(2));
    Assertions.assertEquals(new BigDecimal("1.5"), ExtensionUtilities.getExtensionFloat(patient, "http://example.org/decimal"));
    Assertions.assertNull(ExtensionUtilities.getExtensionFloat(patient, "http://example.org/integer"));
    Assertions.assertNull(ExtensionUtilities.getExtensionFloat(patient, "http://example.org/none"));
  }

  @Test
  void testCopyTuple() {
    Patient patient = new Patient(CONTEXT);
    patient.setActive(true);
    Tuple tuple = new Tuple();
    tuple.addProperty("a", List.of(new StringType("x"), new StringType("y")));
    tuple.addProperty("b", List.of(patient));
    tuple.freeze();
    Tuple copy = (Tuple) tuple.copy(Base.COPY_ALL);
    Assertions.assertEquals(2, copy.getNamedValue("a", true).length);
    Assertions.assertEquals("y", copy.getNamedValue("a", true)[1].primitiveValue());
    Patient copied = (Patient) copy.getNamedValue("b", true)[0];
    Assertions.assertNotSame(patient, copied);
    Assertions.assertTrue(copied.equalsDeep(patient));
    // the copy of a frozen tuple can be changed
    copied.setActive(false);
    copy.addProperty("c", List.of(new StringType("z")));
    Assertions.assertTrue(patient.getActive());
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
  void testDateOfAFrozenObjectIsACopy() {
    for (BaseDateTimeType date : List.of(new DateTimeType("2024-03-05T10:11:12.345+10:00"), new DateType("2024-03-05"), new InstantType("2024-03-05T10:11:12.345Z"))) {
      String value = date.getValueAsString();
      long time = date.getValue().getTime();
      date.freeze();
      date.getValue().setTime(0);
      Assertions.assertEquals(time, date.getValue().getTime());
      Assertions.assertEquals(value, date.getValueAsString());

      // the copy isn't frozen, and has a Date of its own
      BaseDateTimeType copy = (BaseDateTimeType) date.copy(Base.COPY_NOTHING);
      Assertions.assertEquals(value, copy.getValueAsString());
      copy.getValue().setTime(0);
      Assertions.assertEquals(time, date.getValue().getTime());
    }
    DateTimeType empty = new DateTimeType();
    empty.freeze();
    Assertions.assertNull(empty.getValue());
    Assertions.assertNull(empty.copy(Base.COPY_NOTHING).getValue());
  }

  @Test
  void testRemoveExtensionRemovesModifierExtensions() {
    Patient.ContactComponent contact = new Patient.ContactComponent();
    contact.addExtension("http://example.org/a", new StringType("1"));
    contact.addExtension("http://example.org/b", new StringType("2"));
    contact.addModifierExtension(new Extension("http://example.org/b"));
    contact.addModifierExtension(new Extension("http://example.org/c"));
    contact.addModifierExtension(new Extension("http://example.org/b"));

    contact.removeExtension("http://example.org/b");
    Assertions.assertEquals(1, contact.getExtensionList().size());
    Assertions.assertEquals("http://example.org/a", contact.getExtensionList().get(0).getUrl());
    Assertions.assertEquals(1, contact.getModifierExtensionList().size());
    Assertions.assertEquals("http://example.org/c", contact.getModifierExtensionList().get(0).getUrl());

    contact.freeze();
    Assertions.assertThrows(IllegalStateException.class, () -> contact.removeExtension("http://example.org/a"));
  }

  @Test
  void testCopyCarriesWhereAResourceCameFrom() {
    StructureDefinition sd = new StructureDefinition();
    PackageInformation pi = new PackageInformation("example.package", "1.0.0", "4.0.1", new java.util.Date());
    sd.setWebPath("http://example.org/sd.html");
    sd.setSourcePackage(pi);
    sd.setGeneratedSnapshot(true);
    sd.setGeneratingSnapshot(true);
    sd.freeze();

    StructureDefinition copy = sd.copy(Base.COPY_NOTHING);
    Assertions.assertEquals("http://example.org/sd.html", copy.getWebPath());
    Assertions.assertSame(pi, copy.getSourcePackage());
    Assertions.assertTrue(copy.isGeneratedSnapshot());
    Assertions.assertFalse(copy.isGeneratingSnapshot()); // nothing is generating the copy's
    copy.setWebPath("http://example.org/other.html");
  }
}
