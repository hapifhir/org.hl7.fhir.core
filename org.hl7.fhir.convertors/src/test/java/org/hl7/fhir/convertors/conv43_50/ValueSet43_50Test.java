package org.hl7.fhir.convertors.conv43_50;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.hl7.fhir.convertors.VersionConvertorConstants;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_43_50;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * ValueSet.expansion.property goes to R4B as the cross-version extension, with a code and a uri sub-extension.
 * uri is optional: a property without one must not become a uri sub-extension with no value (ext-1), and such an
 * extension, which earlier releases wrote, must still be read.
 */
class ValueSet43_50Test {

  @Test
  @DisplayName("An expansion property without a uri goes to R4B with no empty uri extension, and comes back the same")
  void testExpansionPropertyWithoutUri() {
    org.hl7.fhir.r5.model.ValueSet src = new org.hl7.fhir.r5.model.ValueSet();
    src.setUrl("http://example.org/vs");
    src.getExpansion().addProperty().setCode("parent").setUri("http://hl7.org/fhir/concept-properties#parent");
    src.getExpansion().addProperty().setCode("local");

    org.hl7.fhir.r4b.model.ValueSet r4b = (org.hl7.fhir.r4b.model.ValueSet) VersionConvertorFactory_43_50.convertResource(src);
    List<org.hl7.fhir.r4b.model.Extension> props = r4b.getExpansion().getExtensionsByUrl(VersionConvertorConstants.EXT_VS_EXP_PROP);
    assertEquals(2, props.size());
    for (org.hl7.fhir.r4b.model.Extension prop : props) {
      for (org.hl7.fhir.r4b.model.Extension part : prop.getExtension()) {
        assertTrue(part.hasValue(), "sub-extension " + part.getUrl() + " has no value");
      }
    }
    assertFalse(props.get(1).hasExtension("uri"));

    org.hl7.fhir.r5.model.ValueSet back = (org.hl7.fhir.r5.model.ValueSet) VersionConvertorFactory_43_50.convertResource(r4b);
    assertTrue(src.equalsDeep(back));
  }

  @Test
  @DisplayName("An R4B expansion property whose uri sub-extension has no value is read as a property without a uri")
  void testValuelessUriSubExtension() {
    org.hl7.fhir.r4b.model.ValueSet src = new org.hl7.fhir.r4b.model.ValueSet();
    src.setUrl("http://example.org/vs");
    org.hl7.fhir.r4b.model.Extension prop = src.getExpansion().addExtension().setUrl(VersionConvertorConstants.EXT_VS_EXP_PROP);
    prop.addExtension().setUrl("code").setValue(new org.hl7.fhir.r4b.model.CodeType("local"));
    prop.addExtension().setUrl("uri");

    org.hl7.fhir.r5.model.ValueSet tgt = (org.hl7.fhir.r5.model.ValueSet) VersionConvertorFactory_43_50.convertResource(src);
    assertEquals(1, tgt.getExpansion().getProperty().size());
    assertEquals("local", tgt.getExpansion().getProperty().get(0).getCode());
    assertFalse(tgt.getExpansion().getProperty().get(0).hasUri());
  }
}
