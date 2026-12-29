package org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N;

import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.exceptions.FHIRException;

/**
 * R4B has CodeableReference (it came in with R4B); the direct conversions, copied from CodeableReference43_N.
 * Type43_N uses this for a value that is a CodeableReference on both sides (e.g. a fixed or pattern value in an
 * ElementDefinition); CrossVersionDatatype43_N still carries CodeableReference values as complex extensions
 */
public class CodeableReference43_N {

  public static org.hl7.fhir.model.core.CodeableReference convertCodeableReference(org.hl7.fhir.r4b.model.CodeableReference src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.model.core.CodeableReference tgt = new org.hl7.fhir.model.core.CodeableReference();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    if (src.hasConcept())
      tgt.setConcept(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getConcept()));
    if (src.hasReference())
      tgt.setReference(org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N.convertReference(src.getReference()));
    return tgt;
  }


  public static org.hl7.fhir.r4b.model.CodeableReference convertCodeableReference(org.hl7.fhir.model.core.CodeableReference src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4b.model.CodeableReference tgt = new org.hl7.fhir.r4b.model.CodeableReference();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    if (src.hasConcept())
      tgt.setConcept(org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N.CodeableConcept43_N.convertCodeableConcept(src.getConcept()));
    if (src.hasReference())
      tgt.setReference(org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N.convertReference(src.getReference()));
    return tgt;
  }

}
