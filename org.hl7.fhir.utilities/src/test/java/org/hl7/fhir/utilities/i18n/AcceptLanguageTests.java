package org.hl7.fhir.utilities.i18n;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

public class AcceptLanguageTests {

  @Test
  public void testEasy() {
    AcceptLanguageHeader hdr = new AcceptLanguageHeader("en", true);
    Assertions.assertEquals(2, hdr.getLangs().size());
    Assertions.assertEquals(1, hdr.getLangs().get(0).getValue());
    Assertions.assertEquals(0, hdr.getLangs().get(0).getOrder());
    Assertions.assertEquals("en", hdr.getLangs().get(0).getLang());
  }
  

  @Test
  public void testEasy2() {
    AcceptLanguageHeader hdr = new AcceptLanguageHeader("en", false);
    Assertions.assertEquals(1, hdr.getLangs().size());
    Assertions.assertEquals(1, hdr.getLangs().get(0).getValue());
    Assertions.assertEquals(0, hdr.getLangs().get(0).getOrder());
    Assertions.assertEquals("en", hdr.getLangs().get(0).getLang());
  }
  

  @Test
  public void testComplex() {
    AcceptLanguageHeader hdr = new AcceptLanguageHeader("en; q=0.9, de;q=0.7, *", true);
    Assertions.assertEquals(3, hdr.getLangs().size());
    
    Assertions.assertEquals(1, hdr.getLangs().get(0).getValue());
    Assertions.assertEquals(2, hdr.getLangs().get(0).getOrder());
    Assertions.assertEquals("*", hdr.getLangs().get(0).getLang());
    
    Assertions.assertEquals(0.9, hdr.getLangs().get(1).getValue(), 0.001);
    Assertions.assertEquals(0, hdr.getLangs().get(1).getOrder());
    Assertions.assertEquals("en", hdr.getLangs().get(1).getLang());
    
    Assertions.assertEquals(0.7, hdr.getLangs().get(2).getValue(), 0.001);
    Assertions.assertEquals(1, hdr.getLangs().get(2).getOrder());
    Assertions.assertEquals("de", hdr.getLangs().get(2).getLang());
  }
  

  @Test
  public void testBadSyntax() {
    AcceptLanguageHeader hdr = new AcceptLanguageHeader("en; 0.9, ; q=0.7, *:0.1", true);
    Assertions.assertEquals(3, hdr.getLangs().size());
    
  }
  
  
  @ParameterizedTest
  @CsvSource({
    "en, true", "de-CH, true", "zh-Hant-TW, true", "es-419, true", "sl-rozaj-biske, true", "de-CH-1901, true",
    "en-a-bbb, true", "en-a-bbb-b-ccc, true", "en-a-bbb-x-priv, true", "x-whatever, true", "zh-yue-HK, true",
    "i-klingon, true", "en-GB-oed, true", "EN-us, true",
    "en-a-bbb-a-ccc, false", "sl-rozaj-rozaj, false", "en-a, false", "en-x, false", "e, false", "en--us, false",
    "en-, false", "toolonglanguage, false", "en-US-x, false", "en_US, false", "123, false", "en-a-b, false",
    // non-ASCII letters that lowercase to ASCII ones: U+212A (Kelvin sign) to k, U+0130 (I with dot above) to i and a combining dot
    "Ka, false", "en-Kr, false", "İt, false"
  })
  void wellFormed(String code, boolean wellFormed) {
    Assertions.assertEquals(wellFormed, LanguageTag.isWellFormed(code), code);
  }

  @Test
  void readableEntries() {
    // all read: as it was
    Assertions.assertEquals("en, en-AU; q=0.4", AcceptLanguageHeader.readableEntries("en, en-AU; q=0.4"));
    Assertions.assertEquals("de,*;q=0", AcceptLanguageHeader.readableEntries("de,*;q=0"));
    // an entry that can't be read is left out
    Assertions.assertEquals("de", AcceptLanguageHeader.readableEntries("de,en-a-bbb-a-ccc;q=0.5"));
    Assertions.assertEquals("de,fr;q=0.5", AcceptLanguageHeader.readableEntries("de, en_US;q=0.8, fr;q=0.5"));
    Assertions.assertEquals("de", AcceptLanguageHeader.readableEntries("de,fr;q=2"));
    Assertions.assertEquals("de", AcceptLanguageHeader.readableEntries("de,fr;level=1"));
    Assertions.assertEquals("de", AcceptLanguageHeader.readableEntries("de,Ka;q=0.5"));
    // weights as RFC 9110 writes them, and only those
    Assertions.assertEquals("de,fr;q=0.125,it;q=1.000,es;q=0.", AcceptLanguageHeader.readableEntries("de,fr;q=0.125,it;q=1.000,es;q=0."));
    Assertions.assertEquals("de", AcceptLanguageHeader.readableEntries("de,fr;q=NaN"));
    Assertions.assertEquals("de", AcceptLanguageHeader.readableEntries("de,fr;q=5e-1"));
    Assertions.assertEquals("de", AcceptLanguageHeader.readableEntries("de,fr;q=.5"));
    Assertions.assertEquals("de", AcceptLanguageHeader.readableEntries("de,fr;q=1.5"));
    Assertions.assertEquals("de", AcceptLanguageHeader.readableEntries("de,fr;q=0.1234"));
    Assertions.assertEquals("de", AcceptLanguageHeader.readableEntries("de,fr;q="));
    // none can be read
    Assertions.assertNull(AcceptLanguageHeader.readableEntries("en-a-bbb-a-ccc"));
    Assertions.assertNull(AcceptLanguageHeader.readableEntries(null));
  }

}
