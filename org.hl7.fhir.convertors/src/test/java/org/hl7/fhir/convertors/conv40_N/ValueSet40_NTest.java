package org.hl7.fhir.convertors.conv40_N;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.hl7.fhir.convertors.VersionConvertorConstants;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_40_N;
import org.hl7.fhir.model.core.ValueSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The R5 elements R4 ValueSet doesn't have go in extensions: the metadata (as for CodeSystem), expansion.next and
 * expansion.property. A property's uri is optional: a property without one must not become a uri sub-extension with
 * no value (ext-1), and such an extension, which earlier releases wrote, must still be read.
 */
class ValueSet40_NTest {

  @Test
  @DisplayName("copyrightLabel and expansion.next round trip through R4")
  void testR5Elements() {
    ValueSet src = new ValueSet();
    src.setUrl("http://example.org/vs");
    src.setStatus(org.hl7.fhir.model.core.Enumerations.PublicationStatus.DRAFT);
    src.setCopyrightLabel("(c) Example");
    src.getExpansion().setTimestampElement(new org.hl7.fhir.model.core.DateTimeType("2026-11-22T10:00:00Z"));
    src.getExpansion().setNext("http://example.org/fhir/ValueSet/$expand?page=2");

    org.hl7.fhir.r4.model.ValueSet r4 = (org.hl7.fhir.r4.model.ValueSet) VersionConvertorFactory_40_N.convertResource(src);
    assertEquals("(c) Example", r4.getExtensionString("http://hl7.org/fhir/5.0/StructureDefinition/extension-ValueSet.copyrightLabel"));
    assertEquals("http://example.org/fhir/ValueSet/$expand?page=2", r4.getExpansion().getExtensionString("http://hl7.org/fhir/5.0/StructureDefinition/extension-ValueSet.expansion.next"));

    ValueSet back = (ValueSet) VersionConvertorFactory_40_N.convertResource(r4);
    assertTrue(src.equalsDeep(back));
  }

  @Test
  @DisplayName("An expansion property without a uri goes to R4 with no empty uri extension, and comes back the same")
  void testExpansionPropertyWithoutUri() {
    ValueSet src = new ValueSet();
    src.setUrl("http://example.org/vs");
    src.getExpansion().addProperty().setCode("parent").setUri("http://hl7.org/fhir/concept-properties#parent");
    src.getExpansion().addProperty().setCode("local");

    org.hl7.fhir.r4.model.ValueSet r4 = (org.hl7.fhir.r4.model.ValueSet) VersionConvertorFactory_40_N.convertResource(src);
    List<org.hl7.fhir.r4.model.Extension> props = r4.getExpansion().getExtensionsByUrl(VersionConvertorConstants.EXT_VS_EXP_PROP);
    assertEquals(2, props.size());
    for (org.hl7.fhir.r4.model.Extension prop : props) {
      for (org.hl7.fhir.r4.model.Extension part : prop.getExtension()) {
        assertTrue(part.hasValue(), "sub-extension " + part.getUrl() + " has no value");
      }
    }
    assertFalse(props.get(1).hasExtension("uri"));

    ValueSet back = (ValueSet) VersionConvertorFactory_40_N.convertResource(r4);
    assertTrue(src.equalsDeep(back));
  }

  @Test
  @DisplayName("An R4 expansion property whose uri sub-extension has no value is read as a property without a uri")
  void testValuelessUriSubExtension() {
    org.hl7.fhir.r4.model.ValueSet src = new org.hl7.fhir.r4.model.ValueSet();
    src.setUrl("http://example.org/vs");
    org.hl7.fhir.r4.model.Extension prop = src.getExpansion().addExtension().setUrl(VersionConvertorConstants.EXT_VS_EXP_PROP);
    prop.addExtension().setUrl("code").setValue(new org.hl7.fhir.r4.model.CodeType("local"));
    prop.addExtension().setUrl("uri");

    ValueSet r6 = (ValueSet) VersionConvertorFactory_40_N.convertResource(src);
    assertEquals(1, r6.getExpansion().getPropertyList().size());
    assertEquals("local", r6.getExpansion().getPropertyList().get(0).getCode());
    assertFalse(r6.getExpansion().getPropertyList().get(0).hasUri());
  }
}
