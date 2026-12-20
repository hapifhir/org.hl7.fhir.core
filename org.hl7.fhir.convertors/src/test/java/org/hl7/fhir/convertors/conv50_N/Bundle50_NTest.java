package org.hl7.fhir.convertors.conv50_N;

import org.hl7.fhir.convertors.conv50_N.resources50_N.Bundle50_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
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

  @Test
  @DisplayName("A signature and a signature extension with another value, R5 -> R6 -> R5")
  void testSignatureAndExtensionWithOtherValue() {
    org.hl7.fhir.r5.model.Bundle src = new org.hl7.fhir.r5.model.Bundle();
    src.getMeta().addExtension(Bundle50_N.EXT_SIGNATURE, new org.hl7.fhir.r5.model.StringType("not a signature"));
    src.getSignature().setSigFormat("application/jose");

    assertTrue(src.equalsDeep(VersionConvertorFactory_50_N.convertResource(VersionConvertorFactory_50_N.convertResource(src))));
  }

  @Test
  @DisplayName("A signature and a signature extension with another signature, R5 -> R6 -> R5")
  void testSignatureAndExtensionWithOtherSignature() {
    org.hl7.fhir.r5.model.Bundle src = new org.hl7.fhir.r5.model.Bundle();
    src.getMeta().addExtension(Bundle50_N.EXT_SIGNATURE, new org.hl7.fhir.r5.model.Signature().setSigFormat("application/signature+xml"));
    src.getSignature().setSigFormat("application/jose");

    assertTrue(src.equalsDeep(VersionConvertorFactory_50_N.convertResource(VersionConvertorFactory_50_N.convertResource(src))));
  }

  @Test
  @DisplayName("Only the last of two signature extensions is Bundle.signature, the other one stays an extension")
  void testTwoSignatureExtensions() {
    Bundle src = new Bundle();
    src.getMeta().addExtension(Bundle50_N.EXT_SIGNATURE, new Signature().setSigFormat("application/signature+xml"));
    src.getMeta().addExtension(Bundle50_N.EXT_SIGNATURE, new Signature().setSigFormat("application/jose"));

    org.hl7.fhir.r5.model.Bundle r5 = (org.hl7.fhir.r5.model.Bundle) VersionConvertorFactory_50_N.convertResource(src);
    assertEquals("application/jose", r5.getSignature().getSigFormat());
    assertEquals(1, r5.getMeta().getExtension().size());
    org.hl7.fhir.r5.model.Signature other = assertInstanceOf(org.hl7.fhir.r5.model.Signature.class, r5.getMeta().getExtension().get(0).getValue());
    assertEquals("application/signature+xml", other.getSigFormat());

    assertTrue(src.equalsDeep(VersionConvertorFactory_50_N.convertResource(r5)));
  }

  @Test
  @DisplayName("An empty signature extension doesn't replace a real one")
  void testEmptySignatureExtension() {
    Bundle src = new Bundle();
    src.getMeta().addExtension(Bundle50_N.EXT_SIGNATURE, new Signature().setSigFormat("application/jose"));
    src.getMeta().addExtension(Bundle50_N.EXT_SIGNATURE, new Signature());

    org.hl7.fhir.r5.model.Bundle r5 = (org.hl7.fhir.r5.model.Bundle) VersionConvertorFactory_50_N.convertResource(src);
    assertEquals("application/jose", r5.getSignature().getSigFormat());
  }
}
