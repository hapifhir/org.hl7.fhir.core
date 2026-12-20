package org.hl7.fhir.convertors.conv50_N;

import org.hl7.fhir.convertors.conv50_N.resources50_N.Bundle50_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.StringType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R5's Bundle.signature is kept in meta.extension in R6. The round trip of a real signature is tested by
 * RoundTrip50_NTest (Bundle-father)
 */
class Bundle50_NTest {

  @Test
  @DisplayName("A signature extension with a value that isn't a Signature stays an extension")
  void testSignatureExtensionWithOtherValue() {
    Bundle src = new Bundle();
    src.getMeta().addExtension(Bundle50_N.EXT_SIGNATURE, new StringType("not a signature"));

    org.hl7.fhir.r5.model.Bundle r5 = (org.hl7.fhir.r5.model.Bundle) VersionConvertorFactory_50_N.convertResource(src);
    assertFalse(r5.hasSignature());
    assertTrue(r5.getMeta().hasExtension(Bundle50_N.EXT_SIGNATURE));

    assertTrue(src.equalsDeep(VersionConvertorFactory_50_N.convertResource(r5)));
  }
}
