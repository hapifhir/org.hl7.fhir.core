package org.hl7.fhir.convertors.conv50_N.datatypes50_N.special50_N;

import org.hl7.fhir.convertors.conv50_N.datatypes50_N.metadata50_N.RelatedArtifact50_N;
import org.hl7.fhir.exceptions.FHIRException;

/**
 * R5 RelatedArtifact elements that R6 made a relatesTo backbone element (a type and one target): Composition.relatesTo,
 * Evidence, EvidenceVariable and ResearchStudy relatedArtifact. The backbone element holds an R5 RelatedArtifact that
 * has only a type and one target; any other (a label, display, classifier, citation beside a target, publication
 * status or date, more than one target, its own id or extensions) is also kept whole in a 5.0 extension on it, so the
 * way back is exact
 */
public class RelatesTo50_N {

  /**
   * The 6.0 extension that holds an R6 target R5's RelatedArtifact has no place for (a uri)
   */
  public static String targetUrl(String resource) {
    return "http://hl7.org/fhir/6.0/StructureDefinition/extension-" + resource + ".relatesTo.target";
  }

  public static boolean isPlain(org.hl7.fhir.r5.model.RelatedArtifact src, String targetUrl) {
    boolean uri = src.hasExtension(targetUrl);
    int targets = (src.hasDocument() ? 1 : 0) + (src.hasResourceReference() ? 1 : 0) + (src.hasResource() ? 1 : 0) + (src.hasCitation() ? 1 : 0) + (uri ? 1 : 0);
    return !src.hasId() && src.getExtension().size() == (uri ? 1 : 0) && src.hasType() && targets == 1 && !src.hasClassifier() && !src.hasLabel()
      && !src.hasDisplay() && !src.hasPublicationStatus() && !src.hasPublicationDate();
  }

  /**
   * R5 to R6: after the convertor has made tgt from src
   */
  public static void keepR5(org.hl7.fhir.r5.model.RelatedArtifact src, org.hl7.fhir.model.core.Element tgt, String url, String targetUrl) throws FHIRException {
    if (src != null && tgt != null && !isPlain(src, targetUrl))
      tgt.addExtension(url, RelatedArtifact50_N.convertRelatedArtifact(src));
  }

  public static final String TYPE_SYSTEM = "http://terminology.hl7.org/CodeSystem/artifact-relationship-type";

  /**
   * R5 to R6: the type code as a concept, or the concept the way R6 to R5 kept it in the 6.0 extension url
   */
  public static org.hl7.fhir.model.core.CodeableConcept typeToR6(org.hl7.fhir.r5.model.Enumeration<org.hl7.fhir.r5.model.RelatedArtifact.RelatedArtifactType> src, String url) throws FHIRException {
    org.hl7.fhir.model.core.CodeableConcept cc = new org.hl7.fhir.model.core.CodeableConcept();
    org.hl7.fhir.convertors.context.ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement(src, cc, url);
    if (src.getValue() != null && src.getValue() != org.hl7.fhir.r5.model.RelatedArtifact.RelatedArtifactType.NULL)
      cc.addCoding(TYPE_SYSTEM, src.getValue().toCode(), src.getValue().getDisplay());
    return CrossVersionElements50_N.r5CodeToConcept(src, cc, c -> typeToR5(c, url), url);
  }

  /**
   * R6 to R5: the code. When the concept is more than the R5 code makes again (another code, system or display, text,
   * more codings), the whole concept is kept in the 6.0 extension url on the code
   */
  public static org.hl7.fhir.r5.model.Enumeration<org.hl7.fhir.r5.model.RelatedArtifact.RelatedArtifactType> typeToR5(org.hl7.fhir.model.core.CodeableConcept src, String url) throws FHIRException {
    org.hl7.fhir.r5.model.Enumeration<org.hl7.fhir.r5.model.RelatedArtifact.RelatedArtifactType> c = new org.hl7.fhir.r5.model.Enumeration<>(new org.hl7.fhir.r5.model.RelatedArtifact.RelatedArtifactTypeEnumFactory());
    org.hl7.fhir.convertors.context.ConversionContext50_N.INSTANCE.getVersionConvertor_50_N().copyElement(src, c);
    try {
      c.setValue(org.hl7.fhir.r5.model.RelatedArtifact.RelatedArtifactType.fromCode(src.getCodingFirstRep().getCode()));
    } catch (FHIRException e) {
      // not an R5 code: the concept goes in the extension
    }
    return CrossVersionElements50_N.conceptToR5Code(src, c, t -> typeToR6(t, url), url);
  }

  /**
   * R6 to R5: the R5 RelatedArtifact kept by {@link #keepR5}, or null when there is none, or src isn't what toR6 (the
   * convertor the other way) makes of it any more: then src was changed since, and is what has to be converted
   */
  public static <T extends org.hl7.fhir.model.core.Element> org.hl7.fhir.r5.model.RelatedArtifact restoreR5(T src,
      java.util.function.Function<org.hl7.fhir.r5.model.RelatedArtifact, T> toR6, String url) throws FHIRException {
    if (src == null || !src.hasExtension(url) || !(src.getExtensionByUrl(url).getValue() instanceof org.hl7.fhir.model.core.RelatedArtifact))
      return null;
    org.hl7.fhir.r5.model.RelatedArtifact kept = RelatedArtifact50_N.convertRelatedArtifact((org.hl7.fhir.model.core.RelatedArtifact) src.getExtensionByUrl(url).getValue());
    return toR6.apply(kept).equalsDeep(src) ? kept : null;
  }

  /**
   * R6 to R5, when {@link #restoreR5} returned null: take out a kept RelatedArtifact that was copied with the extensions
   */
  public static void removeKept(org.hl7.fhir.r5.model.RelatedArtifact tgt, String url) {
    tgt.getExtension().removeIf(e -> url.equals(e.getUrl()) && e.getValue() instanceof org.hl7.fhir.r5.model.RelatedArtifact);
  }
}
