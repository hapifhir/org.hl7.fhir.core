package org.hl7.fhir.utilities.i18n;

import org.hl7.fhir.utilities.i18n.LanguageFileProducer.TranslationUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PoGetTextProducerTest {
  private ByteArrayInputStream input(String entry) {
    return new ByteArrayInputStream(("# en -> cs\n#: code@definition\n" + entry).getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void decodesLineBreaksInSourceAndTranslation() throws Exception {
    List<TranslationUnit> units = new PoGetTextProducer().loadSource(input(
        "msgid \"First\\r\\n\\r\\nSecond\"\nmsgstr \"První\\r\\rDruhý\\nTřetí\"\n"));
    assertEquals(1, units.size());
    assertEquals("First\r\n\r\nSecond", units.get(0).getSrcText());
    assertEquals("První\r\rDruhý\nTřetí", units.get(0).getTgtText());
  }

  @Test
  void preservesContinuationWhitespaceAndDecodesQuotesAndTabs() throws Exception {
    List<TranslationUnit> units = new PoGetTextProducer().loadSource(input(
        "msgid \"First \"\n\"second\"\nmsgstr \"První \"\n\"\\\"druhý\\\"\\třádek\"\n"));
    assertEquals("First second", units.get(0).getSrcText());
    assertEquals("První \"druhý\"\třádek", units.get(0).getTgtText());
  }

  @Test
  void decodesEscapesOnceAndPreservesLiteralBackslashes() throws Exception {
    List<TranslationUnit> units = new PoGetTextProducer().loadSource(input(
        "msgid \"Example\"\nmsgstr \"Doslovné \\\\n a \\\\r, C:\\\\temp\\\\file\"\n"));
    assertEquals("Doslovné \\n a \\r, C:\\temp\\file", units.get(0).getTgtText());
  }

  @Test
  void legacyPoSourceRetainsEscapedRepresentation() throws Exception {
    POSource source = POSource.loadPOFile(input("msgid \"Example\"\nmsgstr \"První\\nDruhý\"\n"));
    assertEquals("První\\nDruhý", source.getPOObjects().get(0).getMsgstrFirst());
  }

  @Test
  void invalidEscapeFailsInsteadOfSilentlyCorruptingTranslation() {
    assertThrows(IOException.class, () -> new PoGetTextProducer().loadSource(input(
        "msgid \"Example\"\nmsgstr \"Invalid\\q\"\n")));
  }

  @Test
  void preservesLeadingAndTrailingWhitespaceInContinuationLines() throws Exception {
    List<TranslationUnit> units = new PoGetTextProducer().loadSource(input(
        "msgid \"  First \"\n\" second  \"\nmsgstr \"  První \"\n\" druhý  \"\n"));
    assertEquals("  First  second  ", units.get(0).getSrcText());
    assertEquals("  První  druhý  ", units.get(0).getTgtText());
  }

  @Test
  void decodesEscapesInPluralEntriesAndPreviousSource() throws Exception {
    POSource source = POSource.loadPOFile(input(
        "#| msgid \"Old\\nsource\"\n"
        + "msgid \"One\\nitem\"\nmsgid_plural \"Many\\nitems\"\n"
        + "msgstr[0] \"Jedna\\npoložka\"\nmsgstr[1] \"Více\\npoložek\"\n"), true);
    POObject entry = source.getPOObjects().get(0);
    assertEquals("Old\nsource", entry.getOldMsgId());
    assertEquals("One\nitem", entry.getMsgid());
    assertEquals("Many\nitems", entry.getMsgidPlural());
    assertEquals(List.of("Jedna\npoložka", "Více\npoložek"), entry.getMsgstr());
  }

  @Test
  void acceptsEmptyTranslation() throws Exception {
    List<TranslationUnit> units = new PoGetTextProducer().loadSource(input(
        "msgid \"Example\"\nmsgstr \"\"\n"));
    assertEquals("Example", units.get(0).getSrcText());
    assertEquals("", units.get(0).getTgtText());
  }

  @Test
  void rejectsUnterminatedQuotedString() {
    assertThrows(IOException.class, () -> new PoGetTextProducer().loadSource(input(
        "msgid \"Example\"\nmsgstr \"Unterminated\n")));
  }

  @Test
  void rejectsIncompleteEscape() {
    assertThrows(IOException.class, () -> new PoGetTextProducer().loadSource(input(
        "msgid \"Example\"\nmsgstr \"Incomplete\\\"\n")));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void roundTripsEscapesThroughBothExportApis(boolean useSession, @TempDir Path temp) throws Exception {
    String src = "  First\r\n\r\nSecond \"quoted\"\t\\d+ literal \\n, C:\\temp\\file  ";
    String tgt = "  První\n\nDruhý \"citace\"\t\\d+ doslovné \\n, C:\\temp\\file  ";
    TranslationUnit unit = new TranslationUnit("cs", "code@definition", "Definition", src, tgt);
    Files.createDirectory(temp.resolve("catalogs"));
    PoGetTextProducer producer = new PoGetTextProducer(temp.toString(), "catalogs", false);
    Path output;
    if (useSession) {
      var session = producer.startSession("example", "en");
      var language = session.forLang("cs");
      language.entry(unit);
      language.finish();
      session.finish();
      output = temp.resolve("catalogs/example");
    } else {
      producer.produce("example", "en", "cs", List.of(unit), "example.po");
      output = temp.resolve("catalogs/example.po");
    }
    try (var stream = Files.newInputStream(output)) {
      List<TranslationUnit> units = producer.loadSource(stream);
      assertEquals(1, units.size());
      assertEquals(unit.getId(), units.get(0).getId());
      assertEquals(src, units.get(0).getSrcText());
      assertEquals(tgt, units.get(0).getTgtText());
    }
  }
}
