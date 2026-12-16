package org.hl7.fhir.convertors.conv50_N;

import java.io.IOException;

import org.hl7.fhir.convertors.conv50_N.resources50_N.Requirements50_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.hl7.fhir.services.utilities.TestingUtilities;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class Requirements50_NTest {

  private static org.hl7.fhir.model.core.Requirements load() throws IOException {
    org.hl7.fhir.r5.model.Requirements r5 = (org.hl7.fhir.r5.model.Requirements) new org.hl7.fhir.r5.formats.JsonParser()
      .parse(TestingUtilities.loadTestResourceBytes("conversion", "requirements-actorkey-r5.json"));
    return (org.hl7.fhir.model.core.Requirements) VersionConvertorFactory_50_N.convertResource(r5);
  }

  @Test
  @DisplayName("Requirements.actor key R5 -> R6 from the 6.0 extension and the tools requirements-actorkey extension")
  void testActorKey50_N() throws IOException {
    org.hl7.fhir.model.core.Requirements r6 = load();

    Assertions.assertEquals(3, r6.getActorList().size());
    Assertions.assertEquals("http://example.org/fhir/ActorDefinition/client", r6.getActorList().get(0).getReference());
    Assertions.assertEquals("client", r6.getActorList().get(0).getKey());
    Assertions.assertEquals("http://example.org/fhir/ActorDefinition/server", r6.getActorList().get(1).getReference());
    Assertions.assertEquals("server", r6.getActorList().get(1).getKey());
    Assertions.assertEquals("http://example.org/fhir/ActorDefinition/other", r6.getActorList().get(2).getReference());
    Assertions.assertFalse(r6.getActorList().get(2).hasKey());
  }

  @Test
  @DisplayName("Requirements.actor key R5 -> R6 -> R5 is written with the published tools extension")
  void testActorKeyRoundTrip50_N() throws IOException {
    org.hl7.fhir.r5.model.Requirements back = (org.hl7.fhir.r5.model.Requirements) VersionConvertorFactory_50_N.convertResource(load());

    Assertions.assertEquals(3, back.getActor().size());
    Assertions.assertEquals("client", back.getActor().get(0).getExtensionByUrl(Requirements50_N.TOOLS_ACTOR_KEY_EXTENSION_URL).getValue().primitiveValue());
    Assertions.assertEquals("server", back.getActor().get(1).getExtensionByUrl(Requirements50_N.TOOLS_ACTOR_KEY_EXTENSION_URL).getValue().primitiveValue());
    Assertions.assertFalse(back.getActor().get(2).hasExtension());
    String json = new org.hl7.fhir.r5.formats.JsonParser().composeString(back);
    Assertions.assertFalse(json.contains(Requirements50_N.ACTOR_KEY_EXTENSION_URL));
    Assertions.assertTrue(json.contains("http://hl7.org/fhir/tools/StructureDefinition/requirements-actorkey"));
  }

  @Test
  void convertsLegacyStatementExtensionsToPublishedTypes() throws IOException {
    var source = new org.hl7.fhir.r5.model.Requirements();
    var statement = source.addStatement().setKey("s1");
    statement.addExtension(Requirements50_N.STATEMENT_ACTOR_EXTENSION_URL, new org.hl7.fhir.r5.model.IdType("client"));
    statement.addExtension(Requirements50_N.STATEMENT_CATEGORY_EXTENSION_URL, new org.hl7.fhir.r5.model.Coding().setCode("test"));
    statement.addExtension(ExtensionDefinitions.EXT_REQUIREMENTS_STATEMENT_SHALL_NOT, new org.hl7.fhir.r5.model.BooleanType(true));

    var r6 = (org.hl7.fhir.model.core.Requirements) VersionConvertorFactory_50_N.convertResource(source);
    var nativeStatement = r6.getStatementFirstRep();
    Assertions.assertEquals("client", nativeStatement.getActorList().get(0).getValue());
    Assertions.assertEquals("test", nativeStatement.getCategoryFirstRep().getCode());
    Assertions.assertEquals("SHALL-NOT", nativeStatement.getConformanceList().get(0).primitiveValue());
    Assertions.assertFalse(nativeStatement.hasExtension());

    var back = (org.hl7.fhir.r5.model.Requirements) VersionConvertorFactory_50_N.convertResource(r6);
    var result = back.getStatementFirstRep();
    Assertions.assertEquals(3, result.getExtension().size());
    Assertions.assertEquals("client", result.getExtensionByUrl(ExtensionDefinitions.EXT_REQUIREMENTS_STATEMENT_ACTOR).getValue().primitiveValue());
    var category = result.getExtensionByUrl(ExtensionDefinitions.EXT_REQUIREMENTS_STATEMENT_CATEGORY).getValueCodeableConcept();
    Assertions.assertEquals("test", category.getCodingFirstRep().getCode());
    Assertions.assertTrue(result.getExtensionByUrl(ExtensionDefinitions.EXT_REQUIREMENTS_STATEMENT_SHALL_NOT).getValueBooleanType().booleanValue());
    Assertions.assertFalse(new org.hl7.fhir.r5.formats.JsonParser().composeString(back).contains("/6.0/"));
  }
}
