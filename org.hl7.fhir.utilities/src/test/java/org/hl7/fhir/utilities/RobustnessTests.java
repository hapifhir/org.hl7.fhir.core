package org.hl7.fhir.utilities;

import org.hl7.fhir.exceptions.FHIRFormatError;
import org.hl7.fhir.utilities.http.ManagedWebAccessUtils;
import org.hl7.fhir.utilities.i18n.AcceptLanguageHeader;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.hl7.fhir.utilities.turtle.Turtle;
import org.hl7.fhir.utilities.xml.EndOfInputGuardInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Input that used to end in an exception, a loop or a wrong answer in the utilities: the edges of numbers, paths,
 * versions, JSON escapes, language headers, addresses, and input that is cut off
 */
// one of these tests changes the default locale of the JVM for a moment: no other test class runs at the same time
@org.junit.jupiter.api.parallel.Isolated
class RobustnessTests {

  @ParameterizedTest
  @CsvSource({
    "12, true",
    "-12, true",
    "9223372036854775807, true",
    "9223372036854775808, false",
    "-9223372036854775808, true",
    "-9223372036854775809, false",
    "-, false"
  })
  void isLongKnowsTheRangeOfALong(String value, boolean expected) {
    assertEquals(expected, Utilities.isLong(value));
  }

  @Test
  void capitalizeDoesNotDependOnTheLocale() {
    Locale saved = Locale.getDefault();
    try {
      // in Turkish, the upper case of i is a dotted capital I, and the lower case of I is a dotless i
      Locale.setDefault(Locale.forLanguageTag("tr"));
      assertEquals("Integer", Utilities.capitalize("integer"));
      assertEquals("integer", Utilities.uncapitalize("Integer"));
      assertEquals("I", Utilities.capitalize("i"));
    } finally {
      Locale.setDefault(saved);
    }
  }

  @Test
  void pathKeepsALeadingParentFolder() throws IOException {
    assertEquals(".." + File.separator + "patient.json", Utilities.path("../patient.json"));
    assertEquals(".." + File.separator + "a" + File.separator + "b.json", Utilities.path("../a", "b.json"));
  }

  @Test
  void pathStillRefusesToLeaveTheFirstEntry() {
    // the refusal itself, not whatever else might go wrong on the way (a StringIndexOutOfBoundsException, once)
    for (String[] path : new String[][] { { "../a", "../b" }, { "a", "../../etc" } }) {
      RuntimeException e = assertThrows(RuntimeException.class, () -> Utilities.path(path));
      assertEquals(RuntimeException.class, e.getClass());
      assertEquals("Computed path does not start with first element: " + String.join(", ", path), e.getMessage());
    }
  }

  @Test
  void integerVersionsCanBeLargerThanAnInt() {
    assertTrue(VersionUtilities.compareVersionsGeneral("20230101000000", "20240101000000") < 0);
    assertTrue(VersionUtilities.compareVersionsGeneral("20240101000000", "20230101000000") > 0);
    assertEquals(0, VersionUtilities.compareVersionsGeneral("20240101000000", "20240101000000"));
  }

  @Test
  void aLabelIsComparedWithANumericLabelWithoutAnException() {
    assertTrue(VersionUtilities.compareVersions("1.0.0-rc", "1.0.0-1") > 0);
    assertTrue(VersionUtilities.compareVersions("1.0.0-1", "1.0.0-rc") < 0);
  }

  @Test
  void jsonStringsCanHaveFormFeedAndBackspaceEscapes() throws IOException {
    assertEquals("x\fy\bz", JsonParser.parseObject("{\"a\" : \"x\\fy\\bz\"}").asString("a"));
  }

  @ParameterizedTest
  @ValueSource(strings = { "{\"a\" : \"\\uZZZZ\"}", "{\"a\" : \"\\u+041\"}", "{\"a\" : \"\\u00\"}",
    // the end of the input in the escape, and straight after it
    "{\"a\":\"\\u", "{\"a\":\"\\u0", "{\"a\":\"\\u004", "{\"a\":\"\\u0041" })
  void jsonUnicodeEscapesNeedFourHexDigits(String json) {
    assertThrows(IOException.class, () -> JsonParser.parseObject(json));
  }

  @ParameterizedTest
  @ValueSource(strings = { "{\"a\":\"\\u", "{\"a\":\"\\u0", "{\"a\":\"\\u004", "{\"a\":\"\\u0041", "{\"a\":tru", "{\"a\":t" })
  void theTrackingJsonParserReportsInputThatEndsInAnEscapeOrAWord(String json) {
    assertThrows(IOException.class, () -> org.hl7.fhir.utilities.json.JsonTrackingParser.parseJson(json));
  }

  @Test
  void jsonUnicodeEscapesAreRead() throws IOException {
    assertEquals("A\u00e9", JsonParser.parseObject("{\"a\" : \"\\u0041\\u00E9\"}").asString("a"));
  }

  @ParameterizedTest
  @ValueSource(strings = { "en;", "en;q=x", "en;q=", "en; q=0.5, fr;" })
  void aLanguageHeaderWithABadWeightIsStillRead(String header) {
    AcceptLanguageHeader h = assertDoesNotThrow(() -> new AcceptLanguageHeader(header, false));
    assertFalse(h.getLangs().isEmpty());
  }

  @ParameterizedTest
  @ValueSource(strings = { "198.18.0.1", "198.19.255.255", "240.0.0.1", "255.255.255.255", "192.0.0.1", "64:ff9b:1::a00:1", "2002:a00:1::1", "::10.0.0.1", "2001:0:7f00:1::1", "100::1", "2001:db8::1" })
  void addressesThatAreNotPublicAreRefused(String address) throws IOException {
    InetAddress a = InetAddress.getByName(address);
    assertThrows(IOException.class, () -> ManagedWebAccessUtils.throwExceptionIfNonPublicAddress(a, address));
  }

  @ParameterizedTest
  @ValueSource(strings = { "8.8.8.8", "198.17.0.1", "198.20.0.1", "2001:4860:4860::8888", "2a00:1450:4001:81b::200e" })
  void publicAddressesAreAllowed(String address) throws IOException {
    InetAddress a = InetAddress.getByName(address);
    assertDoesNotThrow(() -> ManagedWebAccessUtils.throwExceptionIfNonPublicAddress(a, address));
  }

  @ParameterizedTest
  @ValueSource(strings = {
    "@prefix fhir: <http://hl7.org/fhir/> .\n<http://example.org/x> fhir:a ( 1 ; 2 ) .",
    "@prefix fhir: <http://hl7.org/fhir/> .\n<http://example.org/x> fhir:a ( 1",
    "@prefix fhir: <http://hl7.org/fhir/> .\n<http://example.org/x> fhir:a abc"
  })
  void turtleThatIsCutOffOrWrongEndsWithAnError(String source) {
    assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertThrows(FHIRFormatError.class, () -> new Turtle().parse(source)));
  }

  @Test
  void theEndOfInputCanOnlyBeReadSoManyTimes() throws IOException {
    InputStream in = new EndOfInputGuardInputStream(new ByteArrayInputStream(new byte[] { 1, 2 }));
    assertEquals(1, in.read());
    assertEquals(2, in.read());
    // a reader that behaves gets the end of the input, more than once if it asks
    assertEquals(-1, in.read());
    assertEquals(-1, in.read(new byte[4], 0, 4));
    // one that never stops asking gets an exception
    assertThrows(EOFException.class, () -> {
      for (int i = 0; i < 100; i++) {
        in.read();
      }
    });
  }
}
