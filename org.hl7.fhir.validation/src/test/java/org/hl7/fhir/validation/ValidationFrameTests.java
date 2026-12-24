package org.hl7.fhir.validation;

import org.hl7.fhir.model.core.ElementDefinition.ConstraintSeverity;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine.FHIRPathEngineSettings;
import org.hl7.fhir.services.validation.ValidatorSession;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.hl7.fhir.validation.ValidationFrame.ExecutedInvariant;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The terminology options and the FHIRPath settings of a validation call carry whether the content is an example
 * (ValidationFrame.setExample), so when that changes they're made again. And the invariants executed in a call are kept
 * by element
 */
class ValidationFrameTests {

  private static ValidationFrame frame() {
    return new ValidationFrame(new ValidatorSettings(), new ValidatorSession(), new ArrayList<>());
  }

  @Test
  void txOptionsCarryExample() {
    ValidationFrame frame = frame().setExample(true);
    assertTrue(frame.getTxOptions().isExample());
    assertFalse(frame.getSettings().isExample(), "the settings are not changed");
  }

  @Test
  void setExampleReplacesTheTxOptionsWithANewCopy() {
    ValidationFrame frame = frame();
    ValidationOptions before = frame.getTxOptions();
    assertFalse(before.isExample());

    frame.setExample(true);

    ValidationOptions after = frame.getTxOptions();
    assertNotSame(before, after);
    assertTrue(after.isExample());
    assertFalse(before.isExample(), "the old options, which may have been handed out, are not changed");
  }

  @Test
  void setExampleToTheSameValueKeepsTheTxOptions() {
    ValidationFrame frame = frame().setExample(true);
    ValidationOptions before = frame.getTxOptions();
    frame.setExample(true);
    assertSame(before, frame.getTxOptions());
  }

  @Test
  void setExampleRemakesTheFhirPathSettingsWithTheNewTxOptions() {
    FHIRPathEngine engine = mock(FHIRPathEngine.class);
    FHIRPathEngineSettings engineSettings = mock(FHIRPathEngineSettings.class);
    FHIRPathEngineSettings first = mock(FHIRPathEngineSettings.class);
    FHIRPathEngineSettings second = mock(FHIRPathEngineSettings.class);
    when(engine.getSettings()).thenReturn(engineSettings);
    when(engineSettings.copy()).thenReturn(first, second);
    ValidationFrame frame = frame();

    frame.newFHIRPathFrame(engine);
    verify(first).setTerminologyServiceOptions(argThat(o -> !o.isExample()));

    frame.setExample(true);
    frame.newFHIRPathFrame(engine);

    verify(second).setTerminologyServiceOptions(argThat(o -> o.isExample() && o == frame.getTxOptions()));
    verify(first, never()).setTerminologyServiceOptions(argThat(ValidationOptions::isExample));
  }

  @Test
  void executedInvariantsAreMatchedByTheIdentityOfTheElement() {
    ValidationFrame frame = frame();
    Element element = new Element("name");
    frame.getExecutedInvariants(element).put(new ExecutedInvariant("a", ConstraintSeverity.ERROR), new ArrayList<>());

    assertTrue(frame.getExecutedInvariants(element).containsKey(new ExecutedInvariant("a", ConstraintSeverity.ERROR)));
    assertFalse(frame.getExecutedInvariants(element).containsKey(new ExecutedInvariant("a", ConstraintSeverity.WARNING)));
    assertTrue(frame.getExecutedInvariants(new Element("name")).isEmpty());
    assertTrue(frame().getExecutedInvariants(element).isEmpty());
  }
}
