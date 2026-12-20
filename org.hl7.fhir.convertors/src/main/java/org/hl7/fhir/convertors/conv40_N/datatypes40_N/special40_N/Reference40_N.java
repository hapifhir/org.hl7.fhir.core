package org.hl7.fhir.convertors.conv40_N.datatypes40_N.special40_N;

import org.hl7.fhir.convertors.context.ConversionContext40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.Identifier40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.String40_N;
import org.hl7.fhir.convertors.conv40_N.datatypes40_N.primitive40_N.Uri40_N;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.core.CodeableReference;

public class Reference40_N {
  public static org.hl7.fhir.model.core.Reference convertReference(org.hl7.fhir.r4.model.Reference src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.model.core.Reference tgt = new org.hl7.fhir.model.core.Reference();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.hasReference()) tgt.setReferenceElement(String40_N.convertString(src.getReferenceElement_()));
    if (src.hasType()) tgt.setTypeElement(Uri40_N.convertUri(src.getTypeElement()));
    if (src.hasIdentifier()) tgt.setIdentifier(Identifier40_N.convertIdentifier(src.getIdentifier()));
    if (src.hasDisplay()) tgt.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
    return tgt;
  }

  public static org.hl7.fhir.r4.model.Reference convertReference(org.hl7.fhir.model.core.Reference src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.r4.model.Reference tgt = new org.hl7.fhir.r4.model.Reference();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.hasReference()) tgt.setReferenceElement(String40_N.convertString(src.getReferenceElement_()));
    if (src.hasType()) tgt.setTypeElement(Uri40_N.convertUri(src.getTypeElement()));
    if (src.hasIdentifier()) tgt.setIdentifier(Identifier40_N.convertIdentifier(src.getIdentifier()));
    if (src.hasDisplay()) tgt.setDisplayElement(String40_N.convertString(src.getDisplayElement()));
    return tgt;
  }

  public static CodeableReference convertReferenceToCodeableReference(org.hl7.fhir.r4.model.Reference src) {
    CodeableReference tgt = new CodeableReference();
    tgt.setReference(convertReference(src));
    // the concept, if convertCodeableReferenceToReference put one there
    String url = org.hl7.fhir.convertors.VersionConvertorConstants.EXT_CODEABLE_REFERENCE_CONCEPT;
    if (src.hasExtension(url) && src.getExtensionByUrl(url).getValue() instanceof org.hl7.fhir.r4.model.CodeableConcept) {
      tgt.setConcept(org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.CodeableConcept40_N.convertCodeableConcept((org.hl7.fhir.r4.model.CodeableConcept) src.getExtensionByUrl(url).getValue()));
      tgt.getReference().getExtension().removeIf(e -> url.equals(e.getUrl()));
      if (tgt.getReference().isEmpty())
        tgt.setReference(null);
    }
    // the id and extensions are the CodeableReference's, if convertCodeableReferenceToReference says so
    String marker = org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE;
    if ("CodeableReference".equals(src.getExtensionString(marker)) && tgt.hasReference()) {
      org.hl7.fhir.model.core.Reference r = tgt.getReference();
      r.getExtension().removeIf(e -> marker.equals(e.getUrl()));
      tgt.setId(r.getId());
      r.setId(null);
      tgt.getExtension().addAll(r.getExtension());
      r.getExtension().clear();
      if (r.isEmpty())
        tgt.setReference(null);
    }
    return tgt;
  }

  /**
   * For R6 CodeableReferences whose R4 element is only a Reference: the concept goes on the Reference in the
   * cross-version extension for CodeableReference.concept (so a concept-only CodeableReference becomes a Reference
   * with just that extension)
   */
  public static org.hl7.fhir.r4.model.Reference convertCodeableReferenceToReference(CodeableReference src) throws FHIRException {
    if (src == null)
      return null;
    org.hl7.fhir.r4.model.Reference tgt = src.hasReference() ? convertReference(src.getReference()) : new org.hl7.fhir.r4.model.Reference();
    // the CodeableReference's own id and extensions, if the Reference has none of its own (marked as the
    // CodeableReference's, for the way back)
    if ((src.hasId() || src.hasExtension()) && !tgt.hasId() && !tgt.hasExtension()) {
      ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
      tgt.addExtension(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_ORIGINAL_DATATYPE, new org.hl7.fhir.r4.model.CodeType("CodeableReference"));
    }
    if (src.hasConcept())
      tgt.addExtension(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_CODEABLE_REFERENCE_CONCEPT, org.hl7.fhir.convertors.conv40_N.datatypes40_N.general40_N.CodeableConcept40_N.convertCodeableConcept(src.getConcept()));
    return tgt;
  }
  

  public static org.hl7.fhir.model.core.CanonicalType convertReferenceToCanonical(org.hl7.fhir.r4.model.Reference src) {
    if (src == null) return null;
    org.hl7.fhir.model.core.CanonicalType tgt = new org.hl7.fhir.model.core.CanonicalType();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.hasReference()) tgt.setValue(src.getReference());
    // a canonical has no display: it's the display extension
    if (src.hasDisplay()) tgt.addExtension(EXT_DISPLAY, new org.hl7.fhir.model.core.StringType(src.getDisplay()));
    return tgt;
  }

  /**
   * R4 Reference to R6 canonical, for an element that's a Reference in R4 and a canonical in R6: as
   * {@link #convertReferenceToCanonical(org.hl7.fhir.r4.model.Reference)}, and if the Reference has more than a
   * canonical can hold (an id or extensions on reference or display, a type, an identifier), the whole Reference is
   * kept as well, in the extension url (the element's 4.0 cross-version extension), for
   * {@link #convertCanonicalToReference(org.hl7.fhir.model.core.CanonicalType, String)}
   */
  public static org.hl7.fhir.model.core.CanonicalType convertReferenceToCanonical(org.hl7.fhir.r4.model.Reference src, String url) {
    org.hl7.fhir.model.core.CanonicalType tgt = convertReferenceToCanonical(src);
    if (tgt != null && referenceHasMore(src))
      tgt.addExtension(url, convertReference(src));
    return tgt;
  }

  private static boolean referenceHasMore(org.hl7.fhir.r4.model.Reference src) {
    return src.getReferenceElement_().hasId() || src.getReferenceElement_().hasExtension()
      || src.getDisplayElement().hasId() || src.getDisplayElement().hasExtension()
      || src.hasType() || src.hasIdentifier();
  }

  /**
   * The reverse of {@link #convertReferenceToCanonical(org.hl7.fhir.r4.model.Reference, String)}: the Reference kept
   * in the extension url if there is one, otherwise the Reference the canonical makes
   */
  public static org.hl7.fhir.r4.model.Reference convertCanonicalToReference(org.hl7.fhir.model.core.CanonicalType src, String url) {
    if (src == null) return null;
    if (src.hasExtension(url) && src.getExtensionByUrl(url).getValue() instanceof org.hl7.fhir.model.core.Reference)
      return convertReference((org.hl7.fhir.model.core.Reference) src.getExtensionByUrl(url).getValue());
    return convertCanonicalToReference(src);
  }

  public static org.hl7.fhir.r4.model.Reference convertReferenceToCanonical(org.hl7.fhir.model.core.CanonicalType src) {
    if (src == null) return null;
    org.hl7.fhir.r4.model.Reference tgt = new org.hl7.fhir.r4.model.Reference();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.hasValue()) tgt.setReference(src.getValue());
    restoreDisplay(tgt);
    return tgt;
  }
  

  public static org.hl7.fhir.r4.model.Reference convertCanonicalToReference(org.hl7.fhir.model.core.CanonicalType src) {
    org.hl7.fhir.r4.model.Reference dst = new org.hl7.fhir.r4.model.Reference(src.getValue());
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, dst);
    restoreDisplay(dst);
    return dst;
  }

  public static final String EXT_DISPLAY = "http://hl7.org/fhir/StructureDefinition/display";

  // the display extension on the canonical is the Reference's display
  private static void restoreDisplay(org.hl7.fhir.r4.model.Reference tgt) {
    if (tgt.hasExtension(EXT_DISPLAY)) {
      tgt.setDisplay(tgt.getExtensionByUrl(EXT_DISPLAY).getValue().primitiveValue());
      tgt.getExtension().removeIf(e -> EXT_DISPLAY.equals(e.getUrl()));
    }

  }

  public static org.hl7.fhir.model.core.Reference convertReferenceFromString(org.hl7.fhir.r4.model.StringType src) throws FHIRException {
    if (src == null) return null;
    org.hl7.fhir.model.core.Reference tgt = new org.hl7.fhir.model.core.Reference();
    ConversionContext40_N.INSTANCE.getVersionConvertor_40_N().copyElement(src, tgt);
    if (src.hasValue()) tgt.setReference(src.primitiveValue());
    return tgt;
  }



}
