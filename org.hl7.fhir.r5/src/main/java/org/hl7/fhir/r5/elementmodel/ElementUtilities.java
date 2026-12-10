package org.hl7.fhir.r5.elementmodel;

import java.util.List;

public class ElementUtilities {

  public static void findSignatures(Element bundle, List<Element> signatureProvenances) {
    for (Element entry : bundle.getChildrenByName("entry")) {
      Element resource = entry.getNamedChild("resource", false);
      if (isSigningProvenance(resource)) {
        signatureProvenances.add(resource);
      }
    }
  }

  /**
   * Whether the resource is a Provenance that signs the Bundle it's in: one of its targets is '#/'. (Whether it has a
   * signature or not: either way, signatures leave its entry out of what they sign)
   */
  public static boolean isSigningProvenance(Element resource) {
    if (resource == null || !"Provenance".equals(resource.fhirType())) {
      return false;
    }
    for (Element target : resource.getChildrenByName("target")) {
      if ("#/".equals(target.getNamedChildValue("reference"))) {
        return true;
      }
    }
    return false;
  }

}
