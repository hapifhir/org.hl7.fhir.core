package org.hl7.fhir.convertors.conv40_50;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_40_50;
import org.hl7.fhir.r5.formats.IParser.OutputStyle;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

public class ValueSet40_50Test {


  @Test
  @DisplayName("Test ValueSet R4 <-> R5 with property extensions")
  public void testValueExpressionConversion40_50() throws IOException {
    InputStream r4_stream = this.getClass().getResourceAsStream("/value_set_r4.json");
    org.hl7.fhir.r4.model.ValueSet r4_input = (org.hl7.fhir.r4.model.ValueSet) new org.hl7.fhir.r4.formats.JsonParser().parse(r4_stream);

    InputStream r5_stream = this.getClass().getResourceAsStream("/value_set_r5.json");
    org.hl7.fhir.r5.model.ValueSet r5_input = (org.hl7.fhir.r5.model.ValueSet) new org.hl7.fhir.r5.formats.JsonParser().parse(r5_stream);

    org.hl7.fhir.r5.model.ValueSet r5_output = (org.hl7.fhir.r5.model.ValueSet) VersionConvertorFactory_40_50.convertResource(r4_input);
    org.hl7.fhir.r4.model.ValueSet r4_output = (org.hl7.fhir.r4.model.ValueSet) VersionConvertorFactory_40_50.convertResource(r5_input);

    org.hl7.fhir.r5.formats.JsonParser r5_parser = new org.hl7.fhir.r5.formats.JsonParser();
    String r5_in = r5_parser.setOutputStyle(OutputStyle.PRETTY).composeString(r5_input);
    String r5_out = r5_parser.composeString(r5_output);
    boolean pass = r5_input.equalsDeep(r5_output);
    if (!pass) {
       System.out.println("R5. Expected out ->\n"+ r5_in + "\n\nActual out ->\n" + r5_out);
    }
    Assertions.assertTrue(pass);
    
    org.hl7.fhir.r4.formats.JsonParser r4_parser = new org.hl7.fhir.r4.formats.JsonParser();
    String r4_in = r4_parser.composeString(r4_input);
    String r4_out = r4_parser.composeString(r4_output);
    pass = r4_input.equalsDeep(r4_output);
    if (!pass) {
      System.out.println("R4. Expected out ->\n"+ r4_in + "\n\nActual out ->\n" + r4_out);
    }
    Assertions.assertTrue(pass);
  }

  @Test
  @DisplayName("Test ValueSet.scope R5 <-> R4 via the valueset-scope extension")
  public void testScopeConversion40_50() throws IOException {
    org.hl7.fhir.r5.model.ValueSet r5 = new org.hl7.fhir.r5.model.ValueSet();
    r5.setUrl("http://example.org/fhir/ValueSet/scope-test");
    r5.getScope().setInclusionCriteria("all the codes we want");
    r5.getScope().setExclusionCriteria("none of the ones we don't");

    org.hl7.fhir.r4.model.ValueSet r4 = (org.hl7.fhir.r4.model.ValueSet) VersionConvertorFactory_40_50.convertResource(r5);
    org.hl7.fhir.r4.model.Extension ext = r4.getExtensionByUrl("http://hl7.org/fhir/StructureDefinition/valueset-scope");
    Assertions.assertNotNull(ext);
    Assertions.assertEquals("all the codes we want", ext.getExtensionByUrl("inclusionCriteria").getValue().primitiveValue());
    Assertions.assertEquals("none of the ones we don't", ext.getExtensionByUrl("exclusionCriteria").getValue().primitiveValue());

    org.hl7.fhir.r5.model.ValueSet back = (org.hl7.fhir.r5.model.ValueSet) VersionConvertorFactory_40_50.convertResource(r4);
    Assertions.assertEquals("all the codes we want", back.getScope().getInclusionCriteria());
    Assertions.assertEquals("none of the ones we don't", back.getScope().getExclusionCriteria());
    Assertions.assertFalse(back.hasExtension("http://hl7.org/fhir/StructureDefinition/valueset-scope"));
  }

  @Test
  @DisplayName("Test ValueSet.expansion.property without a uri R5 <-> R4: no uri sub-extension without a value")
  void testExpansionPropertyWithoutUri40_50() {
    org.hl7.fhir.r5.model.ValueSet r5 = new org.hl7.fhir.r5.model.ValueSet();
    r5.setUrl("http://example.org/fhir/ValueSet/property-test");
    r5.getExpansion().addProperty().setCode("parent").setUri("http://hl7.org/fhir/concept-properties#parent");
    r5.getExpansion().addProperty().setCode("local");

    org.hl7.fhir.r4.model.ValueSet r4 = (org.hl7.fhir.r4.model.ValueSet) VersionConvertorFactory_40_50.convertResource(r5);
    java.util.List<org.hl7.fhir.r4.model.Extension> props = r4.getExpansion().getExtensionsByUrl(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_VS_EXP_PROP);
    Assertions.assertEquals(2, props.size());
    for (org.hl7.fhir.r4.model.Extension prop : props) {
      for (org.hl7.fhir.r4.model.Extension part : prop.getExtension()) {
        Assertions.assertTrue(part.hasValue(), "sub-extension " + part.getUrl() + " has no value");
      }
    }
    Assertions.assertFalse(props.get(1).hasExtension("uri"));

    org.hl7.fhir.r5.model.ValueSet back = (org.hl7.fhir.r5.model.ValueSet) VersionConvertorFactory_40_50.convertResource(r4);
    Assertions.assertTrue(r5.equalsDeep(back));
  }

  @Test
  @DisplayName("Test an R4 ValueSet.expansion.property whose uri sub-extension has no value reads as a property without a uri")
  void testValuelessUriSubExtension40_50() {
    org.hl7.fhir.r4.model.ValueSet r4 = new org.hl7.fhir.r4.model.ValueSet();
    r4.setUrl("http://example.org/fhir/ValueSet/property-test");
    org.hl7.fhir.r4.model.Extension prop = r4.getExpansion().addExtension().setUrl(org.hl7.fhir.convertors.VersionConvertorConstants.EXT_VS_EXP_PROP);
    prop.addExtension().setUrl("code").setValue(new org.hl7.fhir.r4.model.CodeType("local"));
    prop.addExtension().setUrl("uri");

    org.hl7.fhir.r5.model.ValueSet r5 = (org.hl7.fhir.r5.model.ValueSet) VersionConvertorFactory_40_50.convertResource(r4);
    Assertions.assertEquals(1, r5.getExpansion().getProperty().size());
    Assertions.assertEquals("local", r5.getExpansion().getProperty().get(0).getCode());
    Assertions.assertFalse(r5.getExpansion().getProperty().get(0).hasUri());
  }
}
