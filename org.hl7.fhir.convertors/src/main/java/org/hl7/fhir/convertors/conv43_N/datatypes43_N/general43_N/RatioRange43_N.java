package org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N;

import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.exceptions.FHIRException;

public class RatioRange43_N {
  public static org.hl7.fhir.model.core.RatioRange convertRatioRange(org.hl7.fhir.r4b.model.RatioRange src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.model.core.RatioRange tgt = new org.hl7.fhir.model.core.RatioRange();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    if (src.hasLowNumerator()) tgt.setLowNumerator(Quantity43_N.convertQuantity(src.getLowNumerator()));
    if (src.hasHighNumerator()) tgt.setHighNumerator(Quantity43_N.convertQuantity(src.getHighNumerator()));
    if (src.hasDenominator()) tgt.setDenominator(Quantity43_N.convertQuantity(src.getDenominator()));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.RatioRange convertRatioRange(org.hl7.fhir.model.core.RatioRange src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.r4b.model.RatioRange tgt = new org.hl7.fhir.r4b.model.RatioRange();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    if (src.hasLowNumerator()) tgt.setLowNumerator(Quantity43_N.convertQuantity(src.getLowNumerator()));
    if (src.hasHighNumerator()) tgt.setHighNumerator(Quantity43_N.convertQuantity(src.getHighNumerator()));
    if (src.hasDenominator()) tgt.setDenominator(Quantity43_N.convertQuantity(src.getDenominator()));
    return tgt;
  }
}
