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

  public static boolean isPlain(org.hl7.fhir.r5.model.RelatedArtifact src) {
    int targets = (src.hasDocument() ? 1 : 0) + (src.hasResourceReference() ? 1 : 0) + (src.hasResource() ? 1 : 0) + (src.hasCitation() ? 1 : 0);
    return !src.hasId() && !src.hasExtension() && src.hasType() && targets == 1 && !src.hasClassifier() && !src.hasLabel()
      && !src.hasDisplay() && !src.hasPublicationStatus() && !src.hasPublicationDate();
  }

  /**
   * R5 to R6: after the convertor has made tgt from src
   */
  public static void keepR5(org.hl7.fhir.r5.model.RelatedArtifact src, org.hl7.fhir.model.core.Element tgt, String url) throws FHIRException {
    if (src != null && tgt != null && !isPlain(src))
      tgt.addExtension(url, RelatedArtifact50_N.convertRelatedArtifact(src));
  }

  /**
   * R6 to R5: the R5 RelatedArtifact kept by {@link #keepR5}, or null
   */
  public static org.hl7.fhir.r5.model.RelatedArtifact restoreR5(org.hl7.fhir.model.core.Element src, String url) throws FHIRException {
    if (src != null && src.hasExtension(url) && src.getExtensionByUrl(url).getValue() instanceof org.hl7.fhir.model.core.RelatedArtifact)
      return RelatedArtifact50_N.convertRelatedArtifact((org.hl7.fhir.model.core.RelatedArtifact) src.getExtensionByUrl(url).getValue());
    return null;
  }
}
