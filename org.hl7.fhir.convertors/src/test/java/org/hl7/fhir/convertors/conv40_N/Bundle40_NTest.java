package org.hl7.fhir.convertors.conv40_N;

import org.hl7.fhir.convertors.conv40_N.resources40_N.Bundle40_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_40_N;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.Signature;
import org.hl7.fhir.model.core.StringType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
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

  @Test
  @DisplayName("A signature and a signature extension with another value, R4 -> R6 -> R4")
  void testSignatureAndExtensionWithOtherValue() {
    org.hl7.fhir.r4.model.Bundle src = new org.hl7.fhir.r4.model.Bundle();
    src.getMeta().addExtension(Bundle40_N.EXT_SIGNATURE, new org.hl7.fhir.r4.model.StringType("not a signature"));
    src.getSignature().setSigFormat("application/jose");

    assertTrue(src.equalsDeep(VersionConvertorFactory_40_N.convertResource(VersionConvertorFactory_40_N.convertResource(src))));
  }

  @Test
  @DisplayName("A signature and a signature extension with another signature, R4 -> R6 -> R4")
  void testSignatureAndExtensionWithOtherSignature() {
    org.hl7.fhir.r4.model.Bundle src = new org.hl7.fhir.r4.model.Bundle();
    src.getMeta().addExtension(Bundle40_N.EXT_SIGNATURE, new org.hl7.fhir.r4.model.Signature().setSigFormat("application/signature+xml"));
    src.getSignature().setSigFormat("application/jose");

    assertTrue(src.equalsDeep(VersionConvertorFactory_40_N.convertResource(VersionConvertorFactory_40_N.convertResource(src))));
  }

  @Test
  @DisplayName("Only the last of two signature extensions is Bundle.signature, the other one stays an extension")
  void testTwoSignatureExtensions() {
    Bundle src = new Bundle();
    src.getMeta().addExtension(Bundle40_N.EXT_SIGNATURE, new Signature().setSigFormat("application/signature+xml"));
    src.getMeta().addExtension(Bundle40_N.EXT_SIGNATURE, new Signature().setSigFormat("application/jose"));

    org.hl7.fhir.r4.model.Bundle r4 = (org.hl7.fhir.r4.model.Bundle) VersionConvertorFactory_40_N.convertResource(src);
    assertEquals("application/jose", r4.getSignature().getSigFormat());
    assertEquals(1, r4.getMeta().getExtension().size());
    org.hl7.fhir.r4.model.Signature other = assertInstanceOf(org.hl7.fhir.r4.model.Signature.class, r4.getMeta().getExtension().get(0).getValue());
    assertEquals("application/signature+xml", other.getSigFormat());

    assertTrue(src.equalsDeep(VersionConvertorFactory_40_N.convertResource(r4)));
  }

  @Test
  @DisplayName("An empty signature extension doesn't replace a real one")
  void testEmptySignatureExtension() {
    Bundle src = new Bundle();
    src.getMeta().addExtension(Bundle40_N.EXT_SIGNATURE, new Signature().setSigFormat("application/jose"));
    src.getMeta().addExtension(Bundle40_N.EXT_SIGNATURE, new Signature());

    org.hl7.fhir.r4.model.Bundle r4 = (org.hl7.fhir.r4.model.Bundle) VersionConvertorFactory_40_N.convertResource(src);
    assertEquals("application/jose", r4.getSignature().getSigFormat());
  }
}
