package org.hl7.fhir.model.core;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.IModelContext;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;

/**
 * Freezing fixes the model context along with the content: a frozen node can't adopt a context or have it changed,
 * so the host application must make the tree's context consistent before freezing it
 */
class ModelContextFreezeTests {

  private static Patient patientWithoutContext() {
    Patient patient = new Patient();
    patient.addName().setFamily("Muster");
    return patient;
  }

  @Test
  void testFrozenTreeWithContextCanBeComposed() throws IOException {
    IModelContext context = ModelContext.minimalContext();
    Patient patient = patientWithoutContext();
    patient.assertModelContext(context); // the host makes the context consistent, then freezes
    patient.freeze();

    String json = new JsonParser(context).composeString(patient);
    Assertions.assertTrue(json.contains("Muster"), json);
  }

  @Test
  void testFrozenTreeWithoutContextCantBeComposed() {
    Patient patient = patientWithoutContext();
    patient.freeze();

    IllegalStateException e = Assertions.assertThrows(IllegalStateException.class, () -> new JsonParser(ModelContext.minimalContext()).composeString(patient));
    Assertions.assertTrue(e.getMessage().contains("model context"), e.getMessage());
    Assertions.assertNull(patient.getModelContext());
  }

  @Test
  void testFrozenTreeCantAdoptAContext() {
    Patient patient = patientWithoutContext();
    patient.freeze();
    IModelContext context = ModelContext.minimalContext();

    Assertions.assertThrows(IllegalStateException.class, () -> patient.setModelContext(context));
    Assertions.assertThrows(IllegalStateException.class, () -> patient.checkModelContext(context));
    FHIRException e = Assertions.assertThrows(FHIRException.class, () -> patient.assertModelContext(context));
    Assertions.assertTrue(e.getMessage().contains("frozen"), e.getMessage());
    Assertions.assertNull(patient.getModelContext());
  }

  @Test
  void testFrozenTreeCantChangeContext() {
    IModelContext context = ModelContext.minimalContext();
    Patient patient = patientWithoutContext();
    patient.assertModelContext(context);
    patient.freeze();

    Assertions.assertThrows(IllegalStateException.class, () -> patient.changeModelContext(null));
    Assertions.assertSame(context, patient.getModelContext());
  }

  @Test
  void testChangeContextWithAFrozenSubtreeChangesNothing() {
    IModelContext context = ModelContext.minimalContext();
    Patient patient = patientWithoutContext();
    patient.assertModelContext(context);
    HumanName name = patient.getNameFirstRep();
    name.freeze(); // only the name is frozen: the patient isn't

    Assertions.assertThrows(IllegalStateException.class, () -> patient.changeModelContext(null));
    // the check comes before any change, so the patient above the frozen name wasn't changed either
    Assertions.assertSame(context, patient.getModelContext());
    Assertions.assertSame(context, name.getModelContext());
  }
}
