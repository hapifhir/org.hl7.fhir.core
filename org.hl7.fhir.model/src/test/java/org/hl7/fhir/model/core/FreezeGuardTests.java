package org.hl7.fhir.model.core;

import ca.uhn.fhir.model.api.TemporalPrecisionEnum;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.Enumerations.AdministrativeGender;
import org.hl7.fhir.model.core.Parameters.ParametersParameterComponent;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Date;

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
}
