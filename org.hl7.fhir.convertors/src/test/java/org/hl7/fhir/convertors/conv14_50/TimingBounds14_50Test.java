package org.hl7.fhir.convertors.conv14_50;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_14_50;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Timing.repeat.bounds[x] is boundsQuantity in this version, and boundsDuration in R5: it's one or the other in each
 * direction
 */
class TimingBounds14_50Test {

  @Test
  void aBoundsDurationInR5IsABoundsQuantityInThisVersionAndBack() {
    org.hl7.fhir.r5.model.Timing r5 = new org.hl7.fhir.r5.model.Timing();
    org.hl7.fhir.r5.model.Duration duration = new org.hl7.fhir.r5.model.Duration();
    duration.setValue(3).setUnit("d").setSystem("http://unitsofmeasure.org").setCode("d");
    r5.getRepeat().setBounds(duration);

    org.hl7.fhir.dstu2016may.model.Timing older = (org.hl7.fhir.dstu2016may.model.Timing) VersionConvertorFactory_14_50.convertType(r5);
    assertEquals(org.hl7.fhir.dstu2016may.model.Quantity.class, older.getRepeat().getBounds().getClass());
    org.hl7.fhir.dstu2016may.model.Quantity quantity = (org.hl7.fhir.dstu2016may.model.Quantity) older.getRepeat().getBounds();
    assertEquals("3", quantity.getValue().toPlainString());
    assertEquals("d", quantity.getCode());

    org.hl7.fhir.r5.model.Timing back = (org.hl7.fhir.r5.model.Timing) VersionConvertorFactory_14_50.convertType(older);
    assertEquals(org.hl7.fhir.r5.model.Duration.class, back.getRepeat().getBounds().getClass());
    assertEquals("d", ((org.hl7.fhir.r5.model.Duration) back.getRepeat().getBounds()).getCode());
  }

  @Test
  void aBoundsRangeIsStillARange() {
    org.hl7.fhir.r5.model.Timing r5 = new org.hl7.fhir.r5.model.Timing();
    org.hl7.fhir.r5.model.Range range = new org.hl7.fhir.r5.model.Range();
    range.getLow().setValue(1).setCode("d");
    r5.getRepeat().setBounds(range);

    org.hl7.fhir.dstu2016may.model.Timing older = (org.hl7.fhir.dstu2016may.model.Timing) VersionConvertorFactory_14_50.convertType(r5);
    assertEquals(org.hl7.fhir.dstu2016may.model.Range.class, older.getRepeat().getBounds().getClass());
  }
}
