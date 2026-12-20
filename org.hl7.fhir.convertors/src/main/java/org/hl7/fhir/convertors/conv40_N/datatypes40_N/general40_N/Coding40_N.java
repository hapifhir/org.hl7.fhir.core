package org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N;

import org.hl7.fhir.convertors.context.ConversionContext40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Boolean40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Code40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.String40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Uri40_N;
import org.hl7.fhir.exceptions.FHIRException;

public class Coding40_N {
  public static org.hl7.fhir.model.core.Coding convertCoding(org.hl7.fhir.r4.model.Coding src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.model.core.Coding tgt = new org.hl7.fhir.model.core.Coding();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.hasSystem()) tgt.setSystemElement(Uri40_N.convertUri(src.getSystemElement()));
    if (src.hasVersion()) tgt.setVersionElement(String40_N.convertString(src.getVersionElement()));
    if (src.hasCode()) tgt.setCodeElement(Code40_N.convertCode(src.getCodeElement()));
    if (src.hasDisplay()) tgt.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
    if (src.hasUserSelected()) tgt.setUserSelectedElement(Boolean40_N.convertBoolean(src.getUserSelectedElement()));
    return tgt;
  }

  public static org.hl7.fhir.r4.model.Coding convertCoding(org.hl7.fhir.model.core.Coding src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.r4.model.Coding tgt = new org.hl7.fhir.r4.model.Coding();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.hasSystem()) tgt.setSystemElement(Uri40_N.convertUri(src.getSystemElement()));
    if (src.hasVersion()) tgt.setVersionElement(String40_N.convertString(src.getVersionElement()));
    if (src.hasCode()) tgt.setCodeElement(Code40_N.convertCode(src.getCodeElement()));
    if (src.hasDisplay()) tgt.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
    if (src.hasUserSelected()) tgt.setUserSelectedElement(Boolean40_N.convertBoolean(src.getUserSelectedElement()));
    return tgt;
  }
  
  /**
   * For R4 elements that hold just a code, where the system is implied: true if the code (with its own id and extensions)
   * isn't enough to make the same Coding again, so the whole Coding has to be kept in an extension
   */
  public static boolean hasMoreThanCode(org.hl7.fhir.model.core.Coding c, String system) {
    return !system.equals(c.getSystem()) || c.hasDisplay() || c.hasVersion() || c.hasUserSelected() || c.hasId() || c.hasExtension()
      || (c.hasSystemElement() && (c.getSystemElement().hasId() || c.getSystemElement().hasExtension()));
  }

  public static org.hl7.fhir.model.core.CodeableConcept convertCodingToCodeableConcept(org.hl7.fhir.r4.model.Coding src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.model.core.CodeableConcept tgt = new org.hl7.fhir.model.core.CodeableConcept();
    // the R4 Coding becomes the CodeableConcept's coding, with its own id and extensions, and those of its parts
    tgt.addCoding(convertCoding(src));
    return tgt;
  }

  public static org.hl7.fhir.model.core.Coding convertCoding(org.hl7.fhir.r4.model.CodeableConcept src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.model.core.Coding tgt = new org.hl7.fhir.model.core.Coding();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.hasCoding()) {
      // the parts are copied as elements, so their ids and extensions come too
      if (src.getCodingFirstRep().hasSystem()) tgt.setSystemElement(Uri40_N.convertUri(src.getCodingFirstRep().getSystemElement()));
      if (src.getCodingFirstRep().hasVersion()) tgt.setVersionElement(String40_N.convertString(src.getCodingFirstRep().getVersionElement()));
      if (src.getCodingFirstRep().hasCode()) tgt.setCodeElement(Code40_N.convertCode(src.getCodingFirstRep().getCodeElement()));
      if (src.getCodingFirstRep().hasDisplay()) tgt.setDisplayElement(String40_N.convertString(src.getCodingFirstRep().getDisplayElement()));
      if (src.getCodingFirstRep().hasUserSelected()) tgt.setUserSelectedElement(Boolean40_N.convertBoolean(src.getCodingFirstRep().getUserSelectedElement()));
    }
    return tgt;
  }
  

  public static org.hl7.fhir.r4.model.Coding convertCoding(org.hl7.fhir.model.core.CodeableConcept src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.r4.model.Coding tgt = new org.hl7.fhir.r4.model.Coding();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.hasCoding()) {
      // the parts are copied as elements, so their ids and extensions come too
      if (src.getCodingFirstRep().hasSystem()) tgt.setSystemElement(Uri40_N.convertUri(src.getCodingFirstRep().getSystemElement()));
      if (src.getCodingFirstRep().hasVersion()) tgt.setVersionElement(String40_N.convertString(src.getCodingFirstRep().getVersionElement()));
      if (src.getCodingFirstRep().hasCode()) tgt.setCodeElement(Code40_N.convertCode(src.getCodingFirstRep().getCodeElement()));
      if (src.getCodingFirstRep().hasDisplay()) tgt.setDisplayElement(String40_N.convertString(src.getCodingFirstRep().getDisplayElement()));
      if (src.getCodingFirstRep().hasUserSelected()) tgt.setUserSelectedElement(Boolean40_N.convertBoolean(src.getCodingFirstRep().getUserSelectedElement()));
    }
    return tgt;
  }

  
}
