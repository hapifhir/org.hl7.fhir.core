package org.hl7.fhir.standalone.terminology;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.hl7.fhir.model.ModelContext;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.formats.JsonParser;
import org.hl7.fhir.model.utilities.VCLParser;
import org.hl7.fhir.utilities.tests.BaseTestingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * VCL parser tests. The cases are shared with FHIRsmith (vcl/vcl-parser.js): fhir-test-cases
 * vcl/vcl-tests.json, whose readme sets out the rules. Each case has the VCL, and either the
 * ValueSet.compose it gives, or an error.
 */
class VCLParserTest {

  // the code system for the expressions here that have none of their own (a code or filter with no system is an error)
  private static final String CS = "http://example.org/fhir/CodeSystem/vcl";

  static Stream<Arguments> cases() throws IOException {
    JsonArray cases = com.google.gson.JsonParser.parseString(BaseTestingUtilities.loadTestResource("vcl", "vcl-tests.json")).getAsJsonObject().getAsJsonArray("cases");
    List<Arguments> list = new ArrayList<>();
    for (JsonElement e : cases) {
      JsonObject c = e.getAsJsonObject();
      list.add(Arguments.of(c.get("name").getAsString(), c));
    }
    return list.stream();
  }

  private static JsonObject compose(ValueSet vs) throws IOException {
    String json = new JsonParser(ModelContext.minimalContext()).composeString(vs);
    JsonObject o = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
    return o.getAsJsonObject("compose");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void testCase(String name, JsonObject c) throws Exception {
    String vcl = c.get("vcl").getAsString();
    String system = c.has("system") ? c.get("system").getAsString() : null;
    if (c.has("error")) {
      assertThrows(VCLParser.VCLParseException.class, () -> VCLParser.parse(vcl, system), "expected an error for " + vcl);
    } else {
      // gson's JsonObject equality ignores property order; arrays keep theirs
      assertEquals(c.getAsJsonObject("compose"), compose(VCLParser.parse(vcl, system)), vcl);
    }
  }

  static Stream<Arguments> implicitUrls() throws IOException {
    JsonArray cases = com.google.gson.JsonParser.parseString(BaseTestingUtilities.loadTestResource("vcl", "vcl-tests.json")).getAsJsonObject().getAsJsonArray("implicitUrls");
    List<Arguments> list = new ArrayList<>();
    for (JsonElement e : cases) {
      JsonObject c = e.getAsJsonObject();
      list.add(Arguments.of(c.get("name").getAsString(), c));
    }
    return list.stream();
  }

  // reading an implicit value set URL: the VCL it is, or an error if it isn't validly percent-encoded
  @ParameterizedTest(name = "{0}")
  @MethodSource("implicitUrls")
  void testImplicitUrl(String name, JsonObject c) throws Exception {
    String url = c.get("url").getAsString();
    if (c.has("error")) {
      assertThrows(VCLParser.VCLParseException.class, () -> VCLParser.vclFromImplicitUrl(url), "expected an error for " + url);
    } else {
      assertEquals(c.get("vcl").getAsString(), VCLParser.vclFromImplicitUrl(url), url);
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void testImplicitUrlsParse(String name, JsonObject c) throws Exception {
    if (c.has("compose")) {
      for (String url : valueSets(c.getAsJsonObject("compose"))) {
        String inner = VCLParser.vclFromImplicitUrl(url);
        if (inner != null) {
          assertNotNull(VCLParser.parse(inner), url);
        }
      }
    }
  }

  private static List<String> valueSets(JsonObject compose) {
    List<String> list = new ArrayList<>();
    for (String side : new String[] { "include", "exclude" }) {
      if (compose.has(side)) {
        for (JsonElement inc : compose.getAsJsonArray(side)) {
          JsonObject o = inc.getAsJsonObject();
          if (o.has("valueSet")) {
            for (JsonElement v : o.getAsJsonArray("valueSet")) {
              list.add(v.getAsString());
            }
          }
          if (o.has("filter")) {
            for (JsonElement f : o.getAsJsonArray("filter")) {
              String v = f.getAsJsonObject().get("value").getAsString();
              if (v.startsWith(VCLParser.VCL_URI)) {
                list.add(v);
              }
            }
          }
        }
      }
    }
    return list;
  }

  @Test
  void testImplicitUrlRoundTrip() throws Exception {
    String vcl = "(http://loinc.org)(a;b+c;\"x y\")";
    String url = VCLParser.VCL_URI + VCLParser.percentEncode(vcl);
    assertEquals(vcl, VCLParser.vclFromImplicitUrl(url));
    // + is a plus, not a space
    assertEquals("a+b", VCLParser.vclFromImplicitUrl(VCLParser.VCL_URI + "a+b"));
    assertNull(VCLParser.vclFromImplicitUrl("http://example.org/ValueSet/x"));
    assertThrows(VCLParser.VCLParseException.class, () -> VCLParser.vclFromImplicitUrl(VCLParser.VCL_URI + "a%2"));
  }

  @Test
  void testParseAndId() throws Exception {
    ValueSet vs = VCLParser.parseAndId("(http://loinc.org)(a;b)", ModelContext.minimalContext());
    assertTrue(vs.getUrl().startsWith("cid:"));
    assertEquals(vs.getUrl(), VCLParser.parseAndId("(http://loinc.org)(a;b)", ModelContext.minimalContext()).getUrl());
  }

  @Test
  void testNestingLimit() throws Exception {
    String deep = "(".repeat(VCLParser.MAX_NESTING_DEPTH + 1) + "a" + ")".repeat(VCLParser.MAX_NESTING_DEPTH + 1);
    assertThrows(VCLParser.VCLParseException.class, () -> VCLParser.parse(deep));
    String ok = "(".repeat(VCLParser.MAX_NESTING_DEPTH) + "a" + ")".repeat(VCLParser.MAX_NESTING_DEPTH);
    assertTrue(VCLParser.parse(ok, CS).getCompose().hasInclude());
  }

  @Test
  void testDeepNestingIsAnErrorNotAStackOverflow() {
    assertThrows(VCLParser.VCLParseException.class, () -> VCLParser.parse("(".repeat(100000) + "a" + ")".repeat(100000)));
    assertThrows(VCLParser.VCLParseException.class, () -> VCLParser.parse("p^" + "{q^".repeat(100000) + "{x=y" + "}".repeat(100001)));
  }

  @Test
  void testFilterListNestingLimit() throws Exception {
    // filter lists ({...}) nest too, and count towards the same limit
    int max = VCLParser.MAX_NESTING_DEPTH;
    assertTrue(VCLParser.parse("p^" + "{q^".repeat(max - 1) + "{x=y" + "}".repeat(max), CS).getCompose().hasInclude());
    assertThrows(VCLParser.VCLParseException.class, () -> VCLParser.parse("p^" + "{q^".repeat(max) + "{x=y" + "}".repeat(max + 1)));
  }

  private static String list(int n, String prefix, String sep) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) {
      b.append(i > 0 ? sep : "").append(prefix).append(i);
    }
    return b.toString();
  }

  @Test
  @Timeout(30)
  void testLargeExpressionsTakeLinearTime() throws Exception {
    // each of these took quadratic time (or time in proportion to depth times size) at one point
    String codes = list(100000, "c", ";");
    assertEquals(100000, VCLParser.parse(codes, CS).getCompose().getIncludeFirstRep().getConceptList().size());
    assertEquals(100000, VCLParser.parse("(" + codes + "),(" + codes + ")", CS).getCompose().getIncludeFirstRep().getConceptList().size());
    StringBuilder systems = new StringBuilder();
    for (int i = 0; i < 100000; i++) {
      systems.append(i > 0 ? ";" : "").append("(http://s").append(i).append(")c").append(i);
    }
    assertEquals(100000, VCLParser.parse(systems.toString()).getCompose().getIncludeList().size());
    String big = list(1000, "p=c", ";");
    String s = big;
    for (int i = 0; i < 49; i++) {
      s = "((" + s + "),q" + i + "=x);(" + big + ")";
    }
    assertTrue(VCLParser.parse(s, CS).getCompose().hasInclude());
    s = "a";
    for (int i = 0; i < 99; i++) {
      s = "(http://s" + i + ")a" + i + ",(" + s + "),(" + big + ")";
    }
    assertTrue(VCLParser.parse(s, CS).getCompose().hasInclude());
    // the same, with no default system: every code and filter has its own (system), and each implicit value set inside
    // another is checked for one
    String bigScoped = "(http://b)(" + big + ")";
    s = bigScoped;
    for (int i = 0; i < 49; i++) {
      s = "((" + s + "),(http://q)q" + i + "=x);(" + bigScoped + ")";
    }
    assertTrue(VCLParser.parse(s).getCompose().hasInclude());
    s = "(http://x)a";
    for (int i = 0; i < 99; i++) {
      s = "(http://s" + i + ")a" + i + ",(" + s + "),(" + bigScoped + ")";
    }
    assertTrue(VCLParser.parse(s).getCompose().hasInclude());
  }

  @Test
  void testEmpty() {
    assertThrows(VCLParser.VCLParseException.class, () -> VCLParser.parse(""));
    assertThrows(VCLParser.VCLParseException.class, () -> VCLParser.parse("  "));
    assertThrows(VCLParser.VCLParseException.class, () -> VCLParser.parse(null));
  }
}
