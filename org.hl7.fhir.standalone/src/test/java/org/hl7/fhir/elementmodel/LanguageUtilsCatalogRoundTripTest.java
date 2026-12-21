package org.hl7.fhir.elementmodel;

import org.hl7.fhir.model.core.AllergyIntolerance;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.LanguageUtils;
import org.hl7.fhir.standalone.testing.TestingUtilities;
import org.hl7.fhir.utilities.i18n.JsonLangFileProducer;
import org.hl7.fhir.utilities.i18n.LanguageFileProducer;
import org.hl7.fhir.utilities.i18n.LanguageFileProducer.LanguageProducerLanguageSession;
import org.hl7.fhir.utilities.i18n.LanguageFileProducer.LanguageProducerSession;
import org.hl7.fhir.utilities.i18n.LanguageFileProducer.TranslationUnit;
import org.hl7.fhir.utilities.i18n.PoGetTextProducer;
import org.hl7.fhir.utilities.i18n.XLIFFProducer;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LanguageUtilsCatalogRoundTripTest {
  private static final String CLINICAL = "AllergyIntolerance.clinicalStatus.coding.display";
  private static final String VERIFIED = "AllergyIntolerance.verificationStatus.coding.display";
  private static final String SUBSTANCE = "AllergyIntolerance.reaction.substance.coding.display";
  private static final String JSON = "{\"resourceType\":\"AllergyIntolerance\",\"language\":\"en\","
      + "\"clinicalStatus\":{\"coding\":[{\"display\":\"Active\"},{\"display\":\"Dormant\"},{\"display\":\"Active\"}]},"
      + "\"verificationStatus\":{\"coding\":[{\"display\":\"Active\"}]},"
      + "\"reaction\":[{\"substance\":{\"coding\":[{\"display\":\"Dust\"}]}},"
      + "{\"substance\":{\"coding\":[{\"display\":\"Pollen\"}]}}]}";
  private static final Map<String, String> TARGETS = Map.of(
      CLINICAL + "|Active", "Aktivní", CLINICAL + "|Dormant", "Neaktivní",
      VERIFIED + "|Active", "Potvrzená", SUBSTANCE + "|Dust", "Prach", SUBSTANCE + "|Pollen", "Pyl");

  @TempDir
  Path directory;

  private Element parse(IWorkerContext context) throws Exception {
    return parse(context, JSON);
  }

  private Element parse(IWorkerContext context, String json) throws Exception {
    return new org.hl7.fhir.services.elementmodel.JsonParser(context)
        .parseSingle(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), null);
  }

  private LanguageFileProducer producer(String format) {
    switch (format) {
    case "po": return new PoGetTextProducer(directory.toString(), ".", false);
    case "json": return new JsonLangFileProducer(directory.toString(), ".", false);
    case "xliff": return new XLIFFProducer(directory.toString(), ".", false);
    default: throw new IllegalArgumentException(format);
    }
  }

  @ParameterizedTest
  @CsvSource({"4.0.1,po", "4.0.1,json", "4.0.1,xliff", "5.0.0,po", "5.0.0,json", "5.0.0,xliff"})
  void exportedCatalogCanBeTranslatedAndImported(String version, String format) throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext(version);
    LanguageUtils utils = new LanguageUtils(context);
    List<TranslationUnit> exported = utils.generateTranslations(parse(context), "cs");
    LanguageFileProducer writer = producer(format);
    String filename = "example." + format;
    writer.produce("example", "en", "cs", exported, filename);
    assertTrue(Files.size(directory.resolve(filename)) > 0);
    assertEquals(TARGETS.keySet(), exported.stream()
        .map(unit -> unit.getId() + "|" + unit.getSrcText()).collect(Collectors.toSet()));

    // Fill only the translation text. Keep every generated ID and source string unchanged.
    for (TranslationUnit unit : exported) {
      unit.setTgtText(TARGETS.get(unit.getId() + "|" + unit.getSrcText()));
    }
    writer.produce("example", "en", "cs", exported, filename);
    // PO files obtain their target language from the containing IG language directory.
    LanguageFileProducer reader = format.equals("po") ? new PoGetTextProducer("cs") : writer;
    List<TranslationUnit> imported;
    try (InputStream stream = Files.newInputStream(directory.resolve(filename))) {
      imported = reader.loadSource(stream);
    }
    assertEquals(5, imported.size());
    Element resource = parse(context);
    List<ValidationMessage> messages = new ArrayList<>();
    assertEquals(6, utils.importFromTranslations(resource, imported, messages));
    assertTrue(messages.isEmpty(), messages.toString());
    Element translated = utils.copyToLanguage(resource, "cs", true, "en", "en", messages);
    assertEquals(List.of("Aktivní", "Neaktivní", "Aktivní"), displays(translated.getNamedChild("clinicalStatus")));
    assertEquals(List.of("Potvrzená"), displays(translated.getNamedChild("verificationStatus")));
    assertEquals(List.of("Prach"), displays(translated.getChildrenByName("reaction").get(0).getNamedChild("substance")));
    assertEquals(List.of("Pyl"), displays(translated.getChildrenByName("reaction").get(1).getNamedChild("substance")));
    assertEquals("Active", displays(resource.getNamedChild("clinicalStatus")).get(0));
  }

  private List<String> displays(Element concept) {
    return concept.getChildrenByName("coding").stream().map(coding -> coding.getNamedChildValue("display"))
        .collect(Collectors.toList());
  }

  @Test
  void legacyDatatypeIdsStillImportWithoutUnusedDiagnostics() throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext("4.0.1");
    LanguageUtils utils = new LanguageUtils(context);
    Element resource = parse(context);
    List<ValidationMessage> messages = new ArrayList<>();
    assertEquals(3, utils.importFromTranslations(resource,
        List.of(new TranslationUnit("cs", "Coding.display", null, "Active", "Aktivní")), messages));
    assertTrue(messages.isEmpty(), messages.toString());
    Element translated = utils.copyToLanguage(resource, "cs", true, "en", "en", messages);
    assertEquals(List.of("Aktivní", "Dormant", "Aktivní"), displays(translated.getNamedChild("clinicalStatus")));
    assertEquals(List.of("Aktivní"), displays(translated.getNamedChild("verificationStatus")));
  }

  @Test
  void specificIdTakesPrecedencePerLanguageRegardlessOfCatalogOrder() throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext("4.0.1");
    LanguageUtils utils = new LanguageUtils(context);
    TranslationUnit specific = new TranslationUnit("cs", CLINICAL, null, "Active", "Klinicky aktivní");
    TranslationUnit legacy = new TranslationUnit("cs", "Coding.display", null, "Active", "Aktivní");
    TranslationUnit french = new TranslationUnit("fr", "Coding.display", null, "Active", "Actif");
    for (List<TranslationUnit> catalog : List.of(List.of(specific, legacy, french), List.of(french, legacy, specific))) {
      Element resource = parse(context);
      List<ValidationMessage> messages = new ArrayList<>();
      assertEquals(6, utils.importFromTranslations(resource, catalog, messages));
      assertTrue(messages.isEmpty(), messages.toString());
      Element czech = utils.copyToLanguage(resource, "cs", true, "en", "en", messages);
      Element frenchResource = utils.copyToLanguage(resource, "fr", true, "en", "en", messages);
      assertEquals("Klinicky aktivní", displays(czech.getNamedChild("clinicalStatus")).get(0));
      assertEquals("Actif", displays(frenchResource.getNamedChild("clinicalStatus")).get(0));
      assertEquals("Aktivní", displays(czech.getNamedChild("verificationStatus")).get(0));
    }
  }

  @Test
  void legacyIdStillRequiresMatchingSourceText() throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext("4.0.1");
    List<ValidationMessage> messages = new ArrayList<>();
    assertEquals(0, new LanguageUtils(context).importFromTranslations(parse(context),
        List.of(new TranslationUnit("cs", "Coding.display", null, "Outdated", "Starý text")), messages));
    assertEquals(1, messages.size());
    assertTrue(messages.get(0).getMessage().contains("Unused"));
  }

  @Test
  void importOverloadWithoutMessagesUsesTheSameResourcePath() throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext("4.0.1");
    Element resource = parse(context);
    assertEquals(2, new LanguageUtils(context).importFromTranslations(resource,
        List.of(new TranslationUnit("cs", CLINICAL, null, "Active", "Aktivní"))));
    Element translated = new LanguageUtils(context).copyToLanguage(resource, "cs", true, "en", "en", new ArrayList<>());
    assertEquals("Aktivní", displays(translated.getNamedChild("clinicalStatus")).get(0));
  }

  @Test
  void typedResourceImporterAcceptsNewAndLegacyIds() throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext("4.0.1");
    LanguageUtils utils = new LanguageUtils(context);
    AllergyIntolerance resource = (AllergyIntolerance) new org.hl7.fhir.model.core.formats.JsonParser(context.getModelContext())
        .parse(new ByteArrayInputStream(JSON.getBytes(StandardCharsets.UTF_8)));
    List<ValidationMessage> messages = new ArrayList<>();
    assertEquals(3, utils.importFromTranslations(resource, List.of(
        new TranslationUnit("cs", CLINICAL, null, "Active", "Klinicky aktivní"),
        new TranslationUnit("cs", "Coding.display", null, "Active", "Aktivní")), messages));
    assertTrue(messages.isEmpty(), messages.toString());
    assertEquals("Klinicky aktivní", utils.getTranslation(resource.getClinicalStatus().getCodingFirstRep().getDisplayElement(), "cs"));
    assertEquals("Aktivní", utils.getTranslation(resource.getVerificationStatus().getCodingFirstRep().getDisplayElement(), "cs"));
  }

  @Test
  void crossVersionExtensionRetainsItsCatalogIdAndRoundTrips() throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext("4.0.1");
    LanguageUtils utils = new LanguageUtils(context);
    Element resource = parse(context, "{\"resourceType\":\"Patient\",\"extension\":[{"
        + "\"url\":\"http://hl7.org/fhir/5.0/StructureDefinition/extension-ActorDefinition.title\",\"valueString\":\"Actor title\"}]}");
    List<TranslationUnit> units = utils.generateTranslations(resource, "cs");
    assertEquals(1, units.size());
    assertEquals("ActorDefinition.title", units.get(0).getId());
    units.get(0).setTgtText("Název aktéra");
    List<ValidationMessage> messages = new ArrayList<>();
    assertEquals(1, utils.importFromTranslations(resource, units, messages));
    assertTrue(messages.isEmpty(), messages.toString());
    List<TranslationUnit> exportedAgain = utils.generateTranslations(resource, "cs");
    assertEquals("ActorDefinition.title", exportedAgain.get(0).getId());
    assertEquals("Název aktéra", exportedAgain.get(0).getTgtText());
  }

  @Test
  void sessionExporterUsesTheSameCatalogIds() throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext("4.0.1");
    LanguageUtils utils = new LanguageUtils(context);
    LanguageFileProducer writer = producer("json");
    LanguageProducerSession session = writer.startSession("example", "en");
    LanguageProducerLanguageSession language = session.forLang("cs");
    utils.generateTranslations(parse(context), language);
    language.finish();
    session.finish();
    writer.finish();
    try (InputStream stream = Files.newInputStream(directory.resolve("example-en.json"))) {
      assertEquals(TARGETS.keySet(), writer.loadSource(stream).stream()
          .map(unit -> unit.getId() + "|" + unit.getSrcText()).collect(Collectors.toSet()));
    }
  }

  @Test
  void legacyMetadataBasePathsStillImport() throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext("5.0.0");
    LanguageUtils utils = new LanguageUtils(context);
    Element resource = parse(context, "{\"resourceType\":\"CodeSystem\",\"status\":\"draft\",\"content\":\"complete\",\"title\":\"Example\"}");
    List<ValidationMessage> messages = new ArrayList<>();
    assertEquals(1, utils.importFromTranslations(resource,
        List.of(new TranslationUnit("cs", resource.getNamedChild("title").getProperty().getDefinition().getBase().getPath(),
            null, "Example", "Příklad")), messages));
    assertTrue(messages.isEmpty(), messages.toString());
    assertEquals("Příklad", utils.copyToLanguage(resource, "cs", true, "en", "en", messages).getNamedChildValue("title"));
    assertEquals("Příklad", utils.generateTranslations(resource, "cs").stream()
        .filter(unit -> unit.getId().equals("CodeSystem.title")).findFirst().orElseThrow().getTgtText());
  }

  @Test
  void embeddedResourceUsesItsOwnRootPath() throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext("4.0.1");
    LanguageUtils utils = new LanguageUtils(context);
    for (String json : List.of("{\"resourceType\":\"Bundle\",\"type\":\"collection\",\"entry\":[{\"resource\":" + JSON + "}]}",
        "{\"resourceType\":\"Patient\",\"contained\":[" + JSON + "]}")) {
      Element resource = parse(context, json);
      List<TranslationUnit> units = utils.generateTranslations(resource, "cs");
      assertEquals(TARGETS.keySet(), units.stream()
          .map(unit -> unit.getId() + "|" + unit.getSrcText()).collect(Collectors.toSet()));
      for (TranslationUnit unit : units) {
        unit.setTgtText(TARGETS.get(unit.getId() + "|" + unit.getSrcText()));
      }
      List<ValidationMessage> messages = new ArrayList<>();
      assertEquals(6, utils.importFromTranslations(resource, units, messages));
      assertTrue(messages.isEmpty(), messages.toString());
    }
  }

  @Test
  void designationTranslationIsUsedAndReExported() throws Exception {
    IWorkerContext context = TestingUtilities.getSharedWorkerContext("4.0.1");
    LanguageUtils utils = new LanguageUtils(context);
    Element resource = parse(context, "{\"resourceType\":\"CodeSystem\",\"status\":\"draft\",\"content\":\"complete\","
        + "\"concept\":[{\"code\":\"a\",\"display\":\"Alpha\"}]}");
    List<TranslationUnit> units = utils.generateTranslations(resource, "cs");
    assertEquals(1, units.size());
    units.get(0).setTgtText("Alfa");
    List<ValidationMessage> messages = new ArrayList<>();
    assertEquals(1, utils.importFromTranslations(resource, units, messages));
    assertTrue(messages.isEmpty(), messages.toString());
    assertEquals("Alfa", resource.getNamedChild("concept").getNamedChild("designation").getNamedChildValue("value"));
    List<TranslationUnit> exportedAgain = utils.generateTranslations(resource, "cs");
    assertEquals(1, exportedAgain.size());
    assertEquals(units.get(0).getId(), exportedAgain.get(0).getId());
    assertEquals("Alfa", exportedAgain.get(0).getTgtText());
  }
}
