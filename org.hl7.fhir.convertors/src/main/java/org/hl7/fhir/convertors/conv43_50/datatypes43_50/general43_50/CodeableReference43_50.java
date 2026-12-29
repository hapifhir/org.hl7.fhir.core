package org.hl7.fhir.convertors.conv43_50.datatypes43_50.general43_50;

import org.hl7.fhir.convertors.context.ConversionContext43_50;
import org.hl7.fhir.convertors.conv43_50.datatypes43_50.special43_50.Reference43_50;
import org.hl7.fhir.exceptions.FHIRException;

public class CodeableReference43_50 {
  public static org.hl7.fhir.r5.model.CodeableReference convertCodeableReference(org.hl7.fhir.r4b.model.CodeableReference src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.r5.model.CodeableReference tgt = new org.hl7.fhir.r5.model.CodeableReference();
    ConversionContext43_50.INSTANCE.getVersionConvertor_43_50().copyElement(src, tgt);
    if (src.hasConcept()) tgt.setConcept(CodeableConcept43_50.convertCodeableConcept(src.getConcept()));
    if (src.hasReference()) tgt.setReference(Reference43_50.convertReference(src.getReference()));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.CodeableReference convertCodeableReference(org.hl7.fhir.r5.model.CodeableReference src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.r4b.model.CodeableReference tgt = new org.hl7.fhir.r4b.model.CodeableReference();
    ConversionContext43_50.INSTANCE.getVersionConvertor_43_50().copyElement(src, tgt);
    if (src.hasConcept()) tgt.setConcept(CodeableConcept43_50.convertCodeableConcept(src.getConcept()));
    if (src.hasReference()) tgt.setReference(Reference43_50.convertReference(src.getReference()));
    return tgt;
  }
}
