package org.hl7.fhir.convertors.conv43_N;

import org.hl7.fhir.convertors.conv43_N.resources43_N.Bundle43_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_43_N;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.Signature;
import org.hl7.fhir.model.core.StringType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R4B's Bundle.signature is kept in meta.extension in R6
 */
class Bundle43_NTest {

  @Test
  @DisplayName("Bundle.signature R4B -> R6 -> R4B")
  void testSignatureRoundTrip() {
    org.hl7.fhir.r4b.model.Bundle src = new org.hl7.fhir.r4b.model.Bundle();
    src.setType(org.hl7.fhir.r4b.model.Bundle.BundleType.DOCUMENT);
    src.getMeta().addProfile("http://example.org/fhir/StructureDefinition/signed-bundle");
    src.getSignature().addType().setSystem("urn:iso-astm:E1762-95:2013").setCode("1.2.840.10065.1.12.1.1");
    src.getSignature().getWhenElement().setValueAsString("2026-12-20T10:00:00Z");
    src.getSignature().getWho().setReference("Practitioner/example");
    src.getSignature().setSigFormat("application/jose");
    src.getSignature().setData("signature".getBytes(StandardCharsets.UTF_8));

    Bundle r6 = (Bundle) VersionConvertorFactory_43_N.convertResource(src);
    assertTrue(r6.getMeta().hasExtension(Bundle43_N.EXT_SIGNATURE));
    Signature signature = assertInstanceOf(Signature.class, r6.getMeta().getExtensionByUrl(Bundle43_N.EXT_SIGNATURE).getValue());
    assertEquals("Practitioner/example", signature.getWho().getReference());

    org.hl7.fhir.r4b.model.Bundle back = (org.hl7.fhir.r4b.model.Bundle) VersionConvertorFactory_43_N.convertResource(r6);
    assertFalse(back.getMeta().hasExtension(Bundle43_N.EXT_SIGNATURE));
    assertTrue(src.equalsDeep(back));
  }

  @Test
  @DisplayName("A signature extension with a value that isn't a Signature stays an extension")
  void testSignatureExtensionWithOtherValue() {
    Bundle src = new Bundle();
    src.getMeta().addExtension(Bundle43_N.EXT_SIGNATURE, new StringType("not a signature"));

    org.hl7.fhir.r4b.model.Bundle r4b = (org.hl7.fhir.r4b.model.Bundle) VersionConvertorFactory_43_N.convertResource(src);
    assertFalse(r4b.hasSignature());
    assertTrue(r4b.getMeta().hasExtension(Bundle43_N.EXT_SIGNATURE));

    assertTrue(src.equalsDeep(VersionConvertorFactory_43_N.convertResource(r4b)));
  }

  @Test
  @DisplayName("A signature and a signature extension with another value, R4B -> R6 -> R4B")
  void testSignatureAndExtensionWithOtherValue() {
    org.hl7.fhir.r4b.model.Bundle src = new org.hl7.fhir.r4b.model.Bundle();
    src.getMeta().addExtension(Bundle43_N.EXT_SIGNATURE, new org.hl7.fhir.r4b.model.StringType("not a signature"));
    src.getSignature().setSigFormat("application/jose");

    assertTrue(src.equalsDeep(VersionConvertorFactory_43_N.convertResource(VersionConvertorFactory_43_N.convertResource(src))));
  }

  @Test
  @DisplayName("A signature and a signature extension with another signature, R4B -> R6 -> R4B")
  void testSignatureAndExtensionWithOtherSignature() {
    org.hl7.fhir.r4b.model.Bundle src = new org.hl7.fhir.r4b.model.Bundle();
    src.getMeta().addExtension(Bundle43_N.EXT_SIGNATURE, new org.hl7.fhir.r4b.model.Signature().setSigFormat("application/signature+xml"));
    src.getSignature().setSigFormat("application/jose");

    assertTrue(src.equalsDeep(VersionConvertorFactory_43_N.convertResource(VersionConvertorFactory_43_N.convertResource(src))));
  }

  @Test
  @DisplayName("Only the last of two signature extensions is Bundle.signature, the other one stays an extension")
  void testTwoSignatureExtensions() {
    Bundle src = new Bundle();
    src.getMeta().addExtension(Bundle43_N.EXT_SIGNATURE, new Signature().setSigFormat("application/signature+xml"));
    src.getMeta().addExtension(Bundle43_N.EXT_SIGNATURE, new Signature().setSigFormat("application/jose"));

    org.hl7.fhir.r4b.model.Bundle r4b = (org.hl7.fhir.r4b.model.Bundle) VersionConvertorFactory_43_N.convertResource(src);
    assertEquals("application/jose", r4b.getSignature().getSigFormat());
    assertEquals(1, r4b.getMeta().getExtension().size());
    org.hl7.fhir.r4b.model.Signature other = assertInstanceOf(org.hl7.fhir.r4b.model.Signature.class, r4b.getMeta().getExtension().get(0).getValue());
    assertEquals("application/signature+xml", other.getSigFormat());

    assertTrue(src.equalsDeep(VersionConvertorFactory_43_N.convertResource(r4b)));
  }

  @Test
  @DisplayName("An empty signature extension doesn't replace a real one")
  void testEmptySignatureExtension() {
    Bundle src = new Bundle();
    src.getMeta().addExtension(Bundle43_N.EXT_SIGNATURE, new Signature().setSigFormat("application/jose"));
    src.getMeta().addExtension(Bundle43_N.EXT_SIGNATURE, new Signature());

    org.hl7.fhir.r4b.model.Bundle r4b = (org.hl7.fhir.r4b.model.Bundle) VersionConvertorFactory_43_N.convertResource(src);
    assertEquals("application/jose", r4b.getSignature().getSigFormat());
  }
}
