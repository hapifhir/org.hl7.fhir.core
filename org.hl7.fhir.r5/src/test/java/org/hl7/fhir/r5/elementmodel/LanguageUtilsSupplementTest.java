package org.hl7.fhir.r5.elementmodel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.hl7.fhir.r5.model.CodeSystem;
import org.hl7.fhir.r5.model.Coding;
import org.hl7.fhir.utilities.UserDataNames;
import org.hl7.fhir.utilities.i18n.JsonLangFileProducer;
import org.hl7.fhir.utilities.i18n.LanguageFileProducer;
import org.hl7.fhir.utilities.i18n.LanguageFileProducer.TranslationUnit;
import org.hl7.fhir.utilities.i18n.PoGetTextProducer;
import org.hl7.fhir.utilities.i18n.XLIFFProducer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LanguageUtilsSupplementTest {

  private CodeSystem source() {
    CodeSystem source = new CodeSystem();
    CodeSystem.ConceptDefinitionComponent concept = source.addConcept()
        .setCode("a").setDisplay("Alpha").setDefinition("Definition of Alpha");
    concept.addDesignation().setUse(new Coding("http://example.org/use", "syn", null)).setValue("First");
    concept.addConcept().setCode("b").setDisplay("Beta").setDefinition("Definition of Beta");
    return source;
  }

  @ParameterizedTest
  @ValueSource(strings = {"po", "xliff", "json"})
  void importsDesignationsAndDefinitionsFromEachFormat(String format) throws Exception {
    LanguageFileProducer loader;
    String input;
    switch (format) {
    case "po":
      loader = new PoGetTextProducer();
      input = """
          # en -> cs
          #: a
          msgid "Alpha"
          msgstr "Alfa"

          #: a@definition
          msgid "Definition of Alpha"
          msgstr "Definice alfy"

          #: a@syn
          msgid "First"
          msgstr "První"

          #: b@definition
          msgid "Definition of Beta"
          msgstr "Definice bety"
          """;
      break;
    case "xliff":
      loader = new XLIFFProducer();
      input = """
          <xliff version="2.0">
            <file source-language="en" target-language="cs"><body>
              <trans-unit resname="a"><source>Alpha</source><target>Alfa</target></trans-unit>
              <trans-unit resname="a@definition"><source>Definition of Alpha</source><target>Definice alfy</target></trans-unit>
              <trans-unit resname="a@syn"><source>First</source><target>První</target></trans-unit>
              <trans-unit resname="b@definition"><source>Definition of Beta</source><target>Definice bety</target></trans-unit>
            </body></file>
          </xliff>
          """;
      break;
    default:
      loader = new JsonLangFileProducer();
      input = """
          {"languages":[{"targetLang":"cs","entries":[
            {"id":"a","source":"Alpha","target":"Alfa"},
            {"id":"a@definition","source":"Definition of Alpha","target":"Definice alfy"},
            {"id":"a@syn","source":"First","target":"První"},
            {"id":"b@definition","source":"Definition of Beta","target":"Definice bety"}
          ]}]}
          """;
    }
    List<TranslationUnit> units;
    try (ByteArrayInputStream stream = new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8))) {
      units = loader.loadSource(stream);
    }
    assertEquals(4, units.size());
    CodeSystem source = source();
    CodeSystem supplement = new CodeSystem();
    supplement.setLanguage("cs");

    new LanguageUtils(null).fillSupplement(source, supplement, units);

    assertEquals(2, supplement.getConcept().size());
    CodeSystem.ConceptDefinitionComponent a = supplement.getConcept().get(0);
    assertEquals("a", a.getCode());
    assertFalse(a.hasDisplay());
    assertEquals("Definice alfy", a.getDefinition());
    assertEquals(2, a.getDesignation().size());
    assertEquals("cs", a.getDesignation().get(0).getLanguage());
    assertEquals("Alfa", a.getDesignation().get(0).getValue());
    assertFalse(a.getDesignation().get(0).hasUse());
    assertEquals("cs", a.getDesignation().get(1).getLanguage());
    assertEquals("syn", a.getDesignation().get(1).getUse().getCode());
    assertEquals("První", a.getDesignation().get(1).getValue());
    CodeSystem.ConceptDefinitionComponent b = supplement.getConcept().get(1);
    assertEquals("b", b.getCode());
    assertEquals("Definice bety", b.getDefinition());
    assertFalse(b.hasDisplay());
    assertFalse(source.hasUserData(UserDataNames.LANGUTILS_ORPHAN));
    assertEquals("Alpha", source.getConcept().get(0).getDisplay());
    assertEquals("Definition of Alpha", source.getConcept().get(0).getDefinition());
  }

  @Test
  void usesTranslationLanguageAndFallsBackToSupplementLanguage() {
    CodeSystem supplement = new CodeSystem();
    supplement.setLanguage("cs");
    new LanguageUtils(null).fillSupplement(source(), supplement, List.of(
        new TranslationUnit("de", "a", null, "Alpha", "Alfa deutsch"),
        new TranslationUnit(null, "a", null, "Alpha", "Alfa")));
    assertEquals("de", supplement.getConcept().get(0).getDesignation().get(0).getLanguage());
    assertEquals("cs", supplement.getConcept().get(0).getDesignation().get(1).getLanguage());
  }

  @Test
  void preservesTranslationsMarkedWithChangedSource() {
    CodeSystem supplement = new CodeSystem();
    new LanguageUtils(null).fillSupplement(source(), supplement, List.of(
        new TranslationUnit("cs", "a@definition", null, "Old definition", "!!Definice alfy")));
    assertEquals("Definice alfy", supplement.getConcept().get(0).getDefinition());
  }

  @Test
  void retainsUnknownConceptsAsOrphans() {
    CodeSystem source = source();
    CodeSystem supplement = new CodeSystem();
    TranslationUnit unknown = new TranslationUnit("cs", "unknown@definition", null, "Unknown", "Neznámý");
    new LanguageUtils(null).fillSupplement(source, supplement, List.of(unknown));
    assertFalse(supplement.hasConcept());
    assertEquals(List.of(unknown), source.getUserData(UserDataNames.LANGUTILS_ORPHAN));
  }

  @Test
  void ignoresUntranslatedEntries() {
    CodeSystem supplement = new CodeSystem();
    new LanguageUtils(null).fillSupplement(source(), supplement, List.of(
        new TranslationUnit("cs", "a", null, "Alpha", null),
        new TranslationUnit("cs", "a@definition", null, "Definition of Alpha", "")));
    assertFalse(supplement.hasConcept());
  }
}
