package org.hl7.fhir.convertors.conv40_N;

import org.hl7.fhir.convertors.conv40_N.resources40_N.Bundle40_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_40_N;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.StringType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R4's Bundle.signature is kept in meta.extension in R6. The round trip of a real signature is tested by
 * RoundTrip40_NTest
 */
class Bundle40_NTest {

  @Test
  @DisplayName("A signature extension with a value that isn't a Signature stays an extension")
  void testSignatureExtensionWithOtherValue() {
    Bundle src = new Bundle();
    src.getMeta().addExtension(Bundle40_N.EXT_SIGNATURE, new StringType("not a signature"));

    org.hl7.fhir.r4.model.Bundle r4 = (org.hl7.fhir.r4.model.Bundle) VersionConvertorFactory_40_N.convertResource(src);
    assertFalse(r4.hasSignature());
    assertTrue(r4.getMeta().hasExtension(Bundle40_N.EXT_SIGNATURE));

    assertTrue(src.equalsDeep(VersionConvertorFactory_40_N.convertResource(r4)));
  }
}
