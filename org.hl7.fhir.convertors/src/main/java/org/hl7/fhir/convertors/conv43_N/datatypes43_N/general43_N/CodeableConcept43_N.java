package org.hl7.fhir.convertors.conv43_N.datatypes43_N.general43_N;

import org.hl7.fhir.convertors.context.ConversionContext43_N;
import org.hl7.fhir.convertors.conv43_N.datatypes43_N.primitive43_N.String43_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CodeableReference;

public class CodeableConcept43_N {
  public static org.hl7.fhir.model.core.CodeableConcept convertCodeableConcept(org.hl7.fhir.r4b.model.CodeableConcept src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.model.core.CodeableConcept tgt = new org.hl7.fhir.model.core.CodeableConcept();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    for (org.hl7.fhir.r4b.model.Coding t : src.getCoding()) tgt.addCoding(Coding43_N.convertCoding(t));
    if (src.hasText()) tgt.setTextElement(String43_N.convertString(src.getTextElement()));
    return tgt;
  }

  public static org.hl7.fhir.r4b.model.CodeableConcept convertCodeableConcept(org.hl7.fhir.model.core.CodeableConcept src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.r4b.model.CodeableConcept tgt = new org.hl7.fhir.r4b.model.CodeableConcept();
    ConversionContext43_N.INSTANCE.getVersionConvertor_43_N().copyElement(src, tgt);
    for (org.hl7.fhir.model.core.Coding t : src.getCodingList()) tgt.addCoding(Coding43_N.convertCoding(t));
    if (src.hasText()) tgt.setTextElement(String43_N.convertString(src.getTextElement()));
    return tgt;
  }

  public static CodeableReference convertCodeableConceptToCodeableReference(org.hl7.fhir.r4b.model.CodeableConcept src) {
    CodeableReference tgt = new CodeableReference();
    tgt.setConcept(convertCodeableConcept(src));
    return tgt;
  }
  

  public static org.hl7.fhir.r4b.model.CodeableConcept convertCodeableReferenceToCodeableConcept(CodeableReference src) {
    return convertCodeableConcept(src.getConcept());
  }

  /**
   * R4B reasonCode + reasonReference to R6 reason (a list of CodeableReference): codes first, then references
   */
  public static void convertReasonsToR6(java.util.List<org.hl7.fhir.r4b.model.CodeableConcept> codes, java.util.List<org.hl7.fhir.r4b.model.Reference> references, java.util.List<CodeableReference> tgt) throws FHIRException {
    // if the R4B elements have group indexes (see convertReasonsToR4B), that's the R6 order
    java.util.List<CodeableReference> list = new java.util.ArrayList<>();
    java.util.Map<CodeableReference, Integer> index = new java.util.IdentityHashMap<>();
    for (org.hl7.fhir.r4b.model.CodeableConcept t : codes) {
      CodeableReference cr = convertCodeableConceptToCodeableReference(t);
      takeIndex(t, cr.getConcept(), cr, index);
      list.add(cr);
    }
    for (org.hl7.fhir.r4b.model.Reference t : references) {
      CodeableReference cr = org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N.convertReferenceToCodeableReference(t);
      takeIndex(t, cr.getReference(), cr, index);
      list.add(cr);
    }
    if (!index.isEmpty())
      list.sort((a, b) -> Integer.compare(index.getOrDefault(a, Integer.MAX_VALUE), index.getOrDefault(b, Integer.MAX_VALUE)));
    tgt.addAll(list);
  }

  private static void takeIndex(org.hl7.fhir.r4b.model.Element src, org.hl7.fhir.model.core.Element tgt, CodeableReference cr, java.util.Map<CodeableReference, Integer> index) {
    org.hl7.fhir.r4b.model.Extension ext = src.getExtensionByUrl(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_GROUP_INDEX);
    if (ext != null && ext.getValue() instanceof org.hl7.fhir.r4b.model.IntegerType && ((org.hl7.fhir.r4b.model.IntegerType) ext.getValue()).hasValue())
      index.put(cr, ((org.hl7.fhir.r4b.model.IntegerType) ext.getValue()).getValue());
    if (tgt != null)
      tgt.getExtension().removeIf(e -> org.hl7.fhir.convertors.VersionConvertorConstants.EXT_GROUP_INDEX.equals(e.getUrl()));
  }

  /**
   * The reverse: a reason with a concept is a reasonCode (with any reference on it in the CodeableReference
   * extension), one with only a reference is a reasonReference
   */
  public static void convertReasonsToR4B(java.util.List<CodeableReference> src, java.util.List<org.hl7.fhir.r4b.model.CodeableConcept> codes, java.util.List<org.hl7.fhir.r4b.model.Reference> references) throws FHIRException {
    // R4B has the codes before the references: if that changes the order, each gets its position in the R6 list in
    // a group index extension, and convertReasonsToR6 puts them back in that order
    boolean reordered = false;
    boolean sawReference = false;
    for (CodeableReference t : src) {
      if (t.hasConcept() && sawReference)
        reordered = true;
      if (!t.hasConcept() && t.hasReference())
        sawReference = true;
    }
    for (int i = 0; i < src.size(); i++) {
      CodeableReference t = src.get(i);
      org.hl7.fhir.r4b.model.Element e = null;
      if (t.hasConcept()) {
        e = convertCodeableReferenceToCodeableConcept(t);
        codes.add((org.hl7.fhir.r4b.model.CodeableConcept) e);
      } else if (t.hasReference()) {
        e = org.hl7.fhir.convertors.conv43_N.datatypes43_N.special43_N.Reference43_N.convertReference(t.getReference());
        references.add((org.hl7.fhir.r4b.model.Reference) e);
      }
      if (e != null && reordered)
        e.addExtension(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_GROUP_INDEX, new org.hl7.fhir.r4b.model.IntegerType(i));
    }
  }
}
