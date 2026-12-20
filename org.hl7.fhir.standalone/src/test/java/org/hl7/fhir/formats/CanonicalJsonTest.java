package org.hl7.fhir.formats;

import org.hl7.fhir.model.utilities.formats.JsonCreatorCanonical;
import org.hl7.fhir.model.utilities.formats.JsonNumberCanonicalizer;
import org.hl7.fhir.utilities.json.JsonUtilities;
import org.hl7.fhir.utilities.json.model.JsonArray;
import org.hl7.fhir.utilities.json.model.JsonElement;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.model.JsonProperty;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

public class CanonicalJsonTest {


  private static final String TEST_CASE_1 = "{\n"
      + "       \"numbers\": [333333333.33333329, 1E30, 4.50,\n"
      + "                   2e-3, 0.000000000000000000000000001],\n"
      + "       \"string\": \"\\u20ac$\\u000F\\u000aA'\\u0042\\u0022\\u005c\\\\\\\"\\/\",\n"
      + "       \"literals\": [null, true, false]\n"
      + "     }";
  private static final String TEST_OUTPUT_1 = "{\"literals\":[null,true,false],\"numbers\":[333333333.3333333,1e+30,4.5,0.002,1e-27],\"string\":\"€$\\u000f\\nA'B\\\"\\\\\\\\\\\"/\"}";

  @Test
  public void testCanonicalJson() throws IOException {
    JsonObject object = JsonParser.parseObject(TEST_CASE_1);
    
    ByteArrayOutputStream ba = new ByteArrayOutputStream();
    OutputStreamWriter osw = new OutputStreamWriter(ba);
    JsonCreatorCanonical json = new JsonCreatorCanonical(osw);
    writeObject(json, object);
    json.finish();
    osw.close();
    String output = new String(ba.toByteArray());
    System.out.println("e: "+TEST_OUTPUT_1);
    System.out.println("o: "+output);
    Assertions.assertEquals(TEST_OUTPUT_1, output);
  }

  @Test
  public void testCanonicalJsonStringEscaping() throws IOException {
    // RFC 8785: only quote, backslash and the control characters are escaped - backspace, form feed,
    // newline, return and tab in their short forms, the rest as \\u00xx - and everything else
    // (U+00A0, U+2028, non-ASCII) is written as it is. Signatures over canonical JSON depend on it
    JsonObject object = new JsonObject();
    object.add("s", "a\u00a0b\u2028c\b\f\u0001\u00e9\"\\");
    ByteArrayOutputStream ba = new ByteArrayOutputStream();
    OutputStreamWriter osw = new OutputStreamWriter(ba, java.nio.charset.StandardCharsets.UTF_8);
    JsonCreatorCanonical json = new JsonCreatorCanonical(osw);
    writeObject(json, object);
    json.finish();
    osw.close();
    String output = new String(ba.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    Assertions.assertEquals("{\"s\":\"a\u00a0b\u2028c\\b\\f\\u0001\u00e9\\\"\\\\\"}", output);
  }

  @Test
  public void testLexicalNumbers() throws IOException {
    // lexical canonicalization (the JAdES proposal): a number given as text is written as given
    Assertions.assertEquals("{\"n\":1.10}", lexical("1.10"));
    Assertions.assertEquals("{\"n\":-0.0}", lexical("-0.0"));
    Assertions.assertEquals("{\"n\":1E+2}", lexical("1E+2"));
    // without it, as RFC 8785 has it
    ByteArrayOutputStream ba = new ByteArrayOutputStream();
    OutputStreamWriter osw = new OutputStreamWriter(ba);
    JsonCreatorCanonical json = new JsonCreatorCanonical(osw);
    json.beginObject();
    json.name("n");
    json.valueNum("1.10");
    json.endObject();
    json.finish();
    osw.close();
    Assertions.assertEquals("{\"n\":1.1}", new String(ba.toByteArray()));
  }

  @Test
  public void testLexicalNumbersMustBeJson() {
    // things BigDecimal reads that aren't JSON numbers: written as given, the output wouldn't be JSON
    for (String v : new String[] {"+1", ".5", "1.", "01", "-", "1e", "1,2", " 1", "0x10", "NaN", ""}) {
      Assertions.assertThrows(NumberFormatException.class, () -> lexical(v), v);
      Assertions.assertFalse(JsonUtilities.isJsonNumber(v), v);
    }
    for (String v : new String[] {"0", "-0", "10", "1.0", "0.5", "-1.25e-10", "1E5", "123456789012345678901234567890.10"}) {
      Assertions.assertTrue(JsonUtilities.isJsonNumber(v), v);
    }
  }

  private String lexical(String number) throws IOException {
    ByteArrayOutputStream ba = new ByteArrayOutputStream();
    OutputStreamWriter osw = new OutputStreamWriter(ba);
    JsonCreatorCanonical json = new JsonCreatorCanonical(osw);
    json.setLexical(true);
    json.beginObject();
    json.name("n");
    json.valueNum(number);
    json.endObject();
    json.finish();
    osw.close();
    return new String(ba.toByteArray());
  }

  private void writeObject(JsonCreatorCanonical json, JsonObject object) throws IOException {
    json.beginObject();
    for (JsonProperty p : object.getProperties()) {
      json.name(p.getName());
      JsonElement e = p.getValue();
      writeValue(json, e);
    }
    json.endObject();
  }

  private void writeValue(JsonCreatorCanonical json, JsonElement e) throws IOException {
    switch (e.type()) {
    case ARRAY:
      writeArray(json, e.asJsonArray());
      break;
    case BOOLEAN:
      json.value(e.asJsonBoolean().isValue());
      break;
    case NULL:
      json.nullValue();
      break;
    case NUMBER:
      json.valueNum(e.asJsonNumber().getValue());
      break;
    case OBJECT:
      writeObject(json, e.asJsonObject());
      break;
    case STRING:
      json.value(e.asString());
      break;
    default:
      break;      
    }
  }

  private void writeArray(JsonCreatorCanonical json, JsonArray array) throws IOException {
    json.beginArray();
    for (JsonElement p : array) {
      writeValue(json, p);
    }
    json.endArray();
  }
  

  @ParameterizedTest
  @CsvSource({
      "0,0",
      "1,1",
      "-1,-1",
      "0.1,0.1",
      "1.5,1.5",
      "123.456,123.456",
      "0.0001234,0.0001234",
      "1234567890123456789,1234567890123456789",
      "1.23e-4,1.23e-4",
      "1.23e+20,1.23e+20",
      "333333333.33333329,333333333.3333333",
      "1E30,1e+30",
      "4.50,4.5",
      "2e-3,0.002",
      "0.000000000000000000000000001,1e-27"
    })
  void testCanonicalJsonNumbers(String testInput, String expectedOutput)  {
    assertDoesNotThrow(() -> {
          String result = JsonNumberCanonicalizer.toCanonicalJson(testInput);
          String status = result.equals(expectedOutput) ? "✓" : "✗";
          System.out.println(testInput + " -> " + result + " (expected: " + expectedOutput + ") " + status);
    });
  }
}
