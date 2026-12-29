package org.hl7.fhir.convertors.conv30_50;

import org.hl7.fhir.convertors.VersionConvertorConstants;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_30_50;
import org.hl7.fhir.r5.extensions.ExtensionDefinitions;
import org.hl7.fhir.r5.model.ElementDefinition.ElementDefinitionBindingComponent;
import org.hl7.fhir.r5.model.StructureDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * An R5 additional binding is an extension in STU3. It's written with the tools url, as conv40_50 writes it, and read
 * from that url and from the R5 cross-version url
 */
class AdditionalBinding30_50Test {

  private static final String VALUE_SET = "http://example.org/ValueSet/extra";

  private static StructureDefinition r5WithAdditionalBinding() {
    StructureDefinition sd = new StructureDefinition();
    sd.setUrl("http://example.org/StructureDefinition/x");
    ElementDefinitionBindingComponent binding = sd.getSnapshot().addElement().setPath("Patient.gender").getBinding();
    binding.setValueSet("http://example.org/ValueSet/main");
    binding.addAdditional().setValueSet(VALUE_SET).setPurpose(org.hl7.fhir.r5.model.ElementDefinition.AdditionalBindingPurposeVS.EXTENSIBLE);
    return sd;
  }

  private static org.hl7.fhir.dstu3.model.ElementDefinition.ElementDefinitionBindingComponent bindingOf(org.hl7.fhir.dstu3.model.Resource res) {
    return ((org.hl7.fhir.dstu3.model.StructureDefinition) res).getSnapshot().getElement().get(0).getBinding();
  }

  @Test
  void anAdditionalBindingIsWrittenWithTheToolsUrlAndReadBack() {
    org.hl7.fhir.dstu3.model.Resource older = VersionConvertorFactory_30_50.convertResource(r5WithAdditionalBinding());
    assertEquals(1, bindingOf(older).getExtensionsByUrl(ExtensionDefinitions.EXT_BINDING_ADDITIONAL).size());
    assertEquals(1, bindingOf(older).getExtension().size());

    StructureDefinition back = (StructureDefinition) VersionConvertorFactory_30_50.convertResource(older);
    ElementDefinitionBindingComponent binding = back.getSnapshot().getElement().get(0).getBinding();
    assertEquals(1, binding.getAdditional().size());
    assertEquals(VALUE_SET, binding.getAdditional().get(0).getValueSet());
    assertEquals("extensible", binding.getAdditional().get(0).getPurpose().toCode());
    assertEquals(0, binding.getExtension().size());
  }

  @ParameterizedTest
  @ValueSource(strings = { VersionConvertorConstants.EXT_ADDITIONAL_BINDING, ExtensionDefinitions.EXT_BINDING_ADDITIONAL })
  void anAdditionalBindingIsReadFromEitherUrl(String url) {
    org.hl7.fhir.dstu3.model.Resource older = VersionConvertorFactory_30_50.convertResource(r5WithAdditionalBinding());
    bindingOf(older).getExtension().get(0).setUrl(url);

    StructureDefinition back = (StructureDefinition) VersionConvertorFactory_30_50.convertResource(older);
    ElementDefinitionBindingComponent binding = back.getSnapshot().getElement().get(0).getBinding();
    assertEquals(1, binding.getAdditional().size());
    assertEquals(VALUE_SET, binding.getAdditional().get(0).getValueSet());
    assertEquals(0, binding.getExtension().size());
  }
}
