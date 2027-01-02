package org.hl7.fhir.convertors.conv43_50.datatypes43_50.general43_50;

import org.hl7.fhir.convertors.context.ConversionContext43_50;
import org.hl7.fhir.exceptions.FHIRException;

public class RatioRange43_50 {
  public static org.hl7.fhir.r5.model.RatioRange convertRatioRange(org.hl7.fhir.r4b.model.RatioRange src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.r5.model.RatioRange tgt = new org.hl7.fhir.r5.model.RatioRange();
    ConversionContext43_50.INSTANCE.getVersionConvertor_43_50().copyElement(src, tgt);
    if (src.hasLowNumerator()) tgt.setLowNumerator(Quantity43_50.convertQuantity(src.getLowNumerator()));
    if (src.hasHighNumerator()) tgt.setHighNumerator(Quantity43_50.convertQuantity(src.getHighNumerator()));
    if (src.hasDenominator()) tgt.setDenominator(Quantity43_50.convertQuantity(src.getDenominator()));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.RatioRange convertRatioRange(org.hl7.fhir.r5.model.RatioRange src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.r4b.model.RatioRange tgt = new org.hl7.fhir.r4b.model.RatioRange();
    ConversionContext43_50.INSTANCE.getVersionConvertor_43_50().copyElement(src, tgt);
    if (src.hasLowNumerator()) tgt.setLowNumerator(Quantity43_50.convertQuantity(src.getLowNumerator()));
    if (src.hasHighNumerator()) tgt.setHighNumerator(Quantity43_50.convertQuantity(src.getHighNumerator()));
    if (src.hasDenominator()) tgt.setDenominator(Quantity43_50.convertQuantity(src.getDenominator()));
    return tgt;
  }
}
