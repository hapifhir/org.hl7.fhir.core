package org.hl7.fhir.utilities.json;

import org.hl7.fhir.utilities.json.model.JsonArray;
import org.hl7.fhir.utilities.json.model.JsonBoolean;
import org.hl7.fhir.utilities.json.model.JsonElement;
import org.hl7.fhir.utilities.json.model.JsonLocationData;
import org.hl7.fhir.utilities.json.model.JsonNull;
import org.hl7.fhir.utilities.json.model.JsonNumber;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.json.model.JsonPrimitive;
import org.hl7.fhir.utilities.json.model.JsonProperty;
import org.hl7.fhir.utilities.json.model.JsonString;
import org.hl7.fhir.utilities.json.parser.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JsonElement.deepCopy(): the copy has the value, the source locations, the comments and the parser's json5 flags of
 * every element, and keeps duplicate property names. Elements, locations and lists aren't shared with the source; the
 * JsonComments are (nothing changes them once they're parsed). User data is copied
 * only by deepCopy(true). Also the (thread safe) user data of JsonElement
 */
class JsonElementCopyTests {

  private static final String DOCUMENT = "{\n"
    + "  \"resourceType\": \"Patient\",\n"
    + "  \"id\": \"example\",\n"
    + "  \"active\": true,\n"
    + "  \"deceased\": false,\n"
    + "  \"multipleBirth\": 2,\n"
    + "  \"weight\": 12.50,\n"
    + "  \"big\": 12345678901234567890,\n"
    + "  \"nothing\": null,\n"
    + "  \"empty\": {},\n"
    + "  \"none\": [],\n"
    + "  \"name\": [\n"
    + "    { \"family\": \"Chalmers\", \"given\": [ \"Peter\", \"James\" ] },\n"
    + "    { \"use\": \"usual\", \"given\": [ \"Jim\" ] }\n"
    + "  ],\n"
    + "  \"mixed\": [ 1, \"two\", true, null, { \"a\": [ [ 1, 2 ], [] ] }, [ { } ] ],\n"
    + "  \"text\": \"esc\\\"aped \\u00e9 \\n line\"\n"
    + "}";

  // -- parameterised over documents ---------------------------------------------------------------------------------

  static Stream<Arguments> documents() {
    return Stream.of(
      Arguments.of("object", DOCUMENT),
      Arguments.of("empty object", "{}"),
      Arguments.of("empty array", "[]"),
      Arguments.of("array", "[ 1, \"a\", { \"b\": [ null, false ] } ]"),
      Arguments.of("string", "\"just a string\""),
      Arguments.of("number", "-1.5e3"),
      Arguments.of("true", "true"),
      Arguments.of("false", "false"),
      Arguments.of("null", "null"),
      Arguments.of("duplicates", "{\n  \"a\": 1,\n  \"b\": { \"c\": 1, \"c\": [ 2 ] },\n  \"a\": \"two\"\n}"),
      Arguments.of("deep", deep(60))
    );
  }

  private static String deep(int depth) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < depth; i++) {
      b.append(i % 2 == 0 ? "{ \"p" + i + "\": " : "[ ");
    }
    b.append("\"leaf\"");
    for (int i = depth - 1; i >= 0; i--) {
      b.append(i % 2 == 0 ? " }" : " ]");
    }
    return b.toString();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("documents")
  void copyHasEverythingOfTheSource(String name, String json) throws Exception {
    JsonElement source = JsonParser.parse(json, false, true);
    JsonElement copy = source.deepCopy();
    assertCopy(source, copy, "$", false);
    assertEquals(JsonParser.compose(source, true), JsonParser.compose(copy, true));
    assertEquals(JsonParser.compose(source, false), JsonParser.compose(copy, false));
    assertEquals(source.toString(), copy.toString());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("documents")
  void copyOfACopyHasEverythingOfTheSource(String name, String json) throws Exception {
    JsonElement source = JsonParser.parse(json, false, true);
    assertCopy(source, source.deepCopy().deepCopy(), "$", false);
    assertCopy(source, source.deepCopy(true).deepCopy(true), "$", true);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("documents")
  void parsedElementsHaveLocations(String name, String json) throws Exception {
    // precondition for the tests above: otherwise they wouldn't test that the locations are copied
    JsonElement source = JsonParser.parse(json, false, true);
    forEach(source, e -> {
      assertNotNull(e.getStart());
      assertNotNull(e.getEnd());
    });
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("documents")
  void copyIsIndependentOfTheSource(String name, String json) throws Exception {
    JsonElement source = JsonParser.parse(json, false, true);
    String before = JsonParser.compose(source, true);
    List<String> locationsBefore = locations(source);

    JsonElement copy = source.deepCopy();
    mutate(copy);
    assertEquals(before, JsonParser.compose(source, true), "changing the copy changed the source");
    assertEquals(locationsBefore, locations(source), "changing the copy's locations changed the source");

    // and the other way around
    JsonElement copy2 = source.deepCopy();
    String copyBefore = JsonParser.compose(copy2, true);
    List<String> copyLocationsBefore = locations(copy2);
    mutate(source);
    assertEquals(copyBefore, JsonParser.compose(copy2, true), "changing the source changed the copy");
    assertEquals(copyLocationsBefore, locations(copy2), "changing the source's locations changed the copy");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("documents")
  void concurrentCopiesOfASharedSourceAreAllComplete(String name, String json) throws Exception {
    JsonElement source = JsonParser.parse(json, false, true);
    decorate(source, "k");
    String expected = JsonParser.compose(source, true);
    runConcurrently(8, 50, i -> {
      JsonElement copy = source.deepCopy(i % 2 == 0);
      assertCopy(source, copy, "$", i % 2 == 0);
      assertEquals(expected, JsonParser.compose(copy, true));
    });
  }

  // -- the parts of an element ---------------------------------------------------------------------------------------

  @Test
  void locationsAreCopiedNotShared() throws Exception {
    JsonObject source = JsonParser.parseObject("{\n  \"a\": \"b\"\n}");
    JsonObject copy = source.deepCopy();
    assertNotSame(source.getStart(), copy.getStart());
    assertNotSame(source.getEnd(), copy.getEnd());
    assertNotSame(source.get("a").getStart(), copy.get("a").getStart());
    assertEquals(2, copy.get("a").getStart().getLine());
    assertEquals(source.get("a").getStart().getCol(), copy.get("a").getStart().getCol());
    assertEquals(source.get("a").getEnd().getLine(), copy.get("a").getEnd().getLine());
    assertEquals(source.get("a").getEnd().getCol(), copy.get("a").getEnd().getCol());
  }

  @Test
  void elementsWithoutLocationsAreCopied() {
    JsonObject source = new JsonObject();
    source.add("s", "v");
    source.add("n", 3);
    source.add("b", true);
    source.add("a", new JsonArray().add("x").add(new JsonNull()));
    JsonObject copy = source.deepCopy();
    assertCopy(source, copy, "$", false);
    forEach(copy, e -> {
      assertNull(e.getStart());
      assertNull(e.getEnd());
      assertFalse(e.hasComments());
    });
  }

  @Test
  void commentsAreCopied() throws Exception {
    JsonObject source = JsonParser.parseObject("{\n  // about a\n  \"a\": 1,\n  // about b\n  // more about b\n  \"b\": [ 1 ]\n}", true);
    assertTrue(source.get("a").hasComments(), "precondition: the parser keeps comments in json5 mode");
    assertTrue(source.get("b").hasComments(), "precondition: the parser keeps comments in json5 mode");

    JsonObject copy = source.deepCopy();
    assertCopy(source, copy, "$", false);
    assertEquals(source.get("b").getComments().size(), copy.get("b").getComments().size());
    assertEquals(source.get("a").getComments().get(0).getContent(), copy.get("a").getComments().get(0).getContent());

    // the lists are independent
    int count = source.get("a").getComments().size();
    copy.get("a").getComments().clear();
    assertEquals(count, source.get("a").getComments().size());
  }

  @Test
  void commentsAreCopiedManually() {
    JsonString source = new JsonString("v");
    source.getComments().add(new org.hl7.fhir.utilities.json.model.JsonComment("c", new JsonLocationData(1, 2), new JsonLocationData(1, 5)));
    JsonElement copy = source.deepCopy();
    assertTrue(copy.hasComments());
    assertEquals("c", copy.getComments().get(0).getContent());
    assertNotSame(source.getComments(), copy.getComments());
  }

  @Test
  void duplicatePropertiesAreCopied() throws Exception {
    JsonObject source = JsonParser.parseObject("{ \"a\": 1, \"b\": true, \"a\": \"two\", \"a\": [ 3 ] }", false, true);
    assertEquals(4, source.getProperties().size(), "precondition: the parser keeps duplicates");

    JsonObject copy = source.deepCopy(); // threw a JsonException before
    assertEquals(4, copy.getProperties().size());
    assertEquals(List.of("a", "b", "a", "a"), names(copy));
    // the last one wins, as in the parser
    assertTrue(copy.get("a").isJsonArray());
    assertSame(copy.getProperties().get(3).getValue(), copy.get("a"));
    assertEquals("1", copy.getProperties().get(0).getValue().asString());
    assertEquals("two", copy.getProperties().get(2).getValue().asString());
    assertEquals(JsonParser.compose(source, false), JsonParser.compose(copy, false));
  }

  @Test
  void duplicatePropertiesCanBeRemovedFromTheCopy() throws Exception {
    JsonObject source = JsonParser.parseObject("{ \"a\": 1, \"a\": 2, \"b\": 3 }", false, true);
    JsonObject copy = source.deepCopy();
    copy.remove("a");
    assertEquals(List.of("b"), names(copy));
    assertEquals(List.of("a", "a", "b"), names(source));
  }

  @Test
  void copyOfAnObjectWithoutDuplicatesStillRejectsANewDuplicate() throws Exception {
    JsonObject copy = JsonParser.parseObject("{ \"a\": 1 }").deepCopy();
    org.junit.jupiter.api.Assertions.assertThrows(JsonException.class, () -> copy.add("a", "x"));
  }

  @Test
  void json5PropertyFlagsAreCopied() {
    JsonObject source = new JsonObject();
    source.addForParser("a", new JsonString("1"), true, false, false);
    source.addForParser("b", new JsonString("2"), false, true, false);
    source.addForParser("c", new JsonString("3"), false, false, true);
    source.addForParser("d", new JsonString("4"), true, true, true);
    source.getProperties().get(2).setTag(42);
    source.setExtraComma(true);

    JsonObject copy = source.deepCopy();
    assertCopy(source, copy, "$", false);
    assertTrue(copy.getProperties().get(0).isNoComma());
    assertTrue(copy.getProperties().get(1).isUnquotedName());
    assertTrue(copy.getProperties().get(2).isUnquotedValue());
    assertEquals(42, copy.getProperties().get(2).getTag());
    assertTrue(copy.isExtraComma());
  }

  @Test
  void json5ArrayFlagsAreCopied() throws Exception {
    JsonArray source = new JsonArray();
    source.addForParser(new JsonString("1"), true, false);
    source.addForParser(new JsonString("2"), false, true);
    source.addForParser(new JsonNumber(3), false, false);
    source.setExtraComma(true);

    JsonArray copy = source.deepCopy();
    assertCopy(source, copy, "$", false);
    assertTrue(copy.isNoComma(0));
    assertFalse(copy.isUnquoted(0));
    assertTrue(copy.isUnquoted(1));
    assertFalse(copy.isNoComma(2));
    assertTrue(copy.isExtraComma());

    // the flag lists are independent
    copy.addForParser(new JsonString("4"), true, true);
    assertEquals(3, source.size());
    assertTrue(copy.isNoComma(3));
  }

  @Test
  void arrayWithoutParserFlagsCanStillBeAddedToAfterCopy() {
    JsonArray source = new JsonArray().add("x");
    JsonArray copy = source.deepCopy();
    copy.add("y");
    assertEquals(2, copy.size());
    assertEquals(1, source.size());
    assertFalse(copy.isNoComma(0));
  }

  @Test
  void arrayWithParserFlagsCanStillBeAddedToAfterCopy() throws Exception {
    // the parser's flag lists only cover the items it read: items added later have no flags (they used to throw
    // IndexOutOfBoundsException)
    JsonArray source = (JsonArray) JsonParser.parse("[ 1, 2 ]");
    JsonArray copy = source.deepCopy();
    copy.add("x");
    assertEquals(3, copy.size());
    assertFalse(copy.isNoComma(2));
    assertFalse(copy.isUnquoted(2));
    source.add("y");
    assertFalse(source.isNoComma(2));
    assertFalse(source.isUnquoted(2));
  }

  @Test
  void parsedJson5FlagsAreCopied() throws Exception {
    JsonObject source = JsonParser.parseObject("{ \"a\": [ 1, 2, ], \"b\": 1, }", true);
    JsonObject copy = source.deepCopy();
    assertCopy(source, copy, "$", false);
    assertEquals(source.isExtraComma(), copy.isExtraComma());
    assertEquals(source.getJsonArray("a").isExtraComma(), copy.getJsonArray("a").isExtraComma());
  }

  @Test
  void primitivesKeepTheirExactValue() {
    assertEquals("12.50", new JsonNumber("12.50").deepCopy().asString());
    assertEquals("12345678901234567890", new JsonNumber("12345678901234567890").deepCopy().asString());
    assertEquals("true", new JsonBoolean(true).deepCopy().asString());
    assertEquals("false", new JsonBoolean(false).deepCopy().asString());
    assertTrue(new JsonNull().deepCopy().isJsonNull());
    assertEquals("", new JsonString("").deepCopy().asString());
    assertEquals("\u00e9\n\"", new JsonString("\u00e9\n\"").deepCopy().asString());
  }

  @Test
  void deepCopyKeepsTheType() {
    // compile time: the covariant overrides
    JsonObject o = new JsonObject().deepCopy();
    JsonObject o2 = new JsonObject().deepCopy(true);
    JsonArray a = new JsonArray().deepCopy();
    JsonArray a2 = new JsonArray().deepCopy(false);
    assertNotNull(o);
    assertNotNull(o2);
    assertNotNull(a);
    assertNotNull(a2);
    // run time
    assertEquals(JsonString.class, new JsonString("x").deepCopy().getClass());
    assertEquals(JsonNumber.class, new JsonNumber(1).deepCopy().getClass());
    assertEquals(JsonBoolean.class, new JsonBoolean(true).deepCopy().getClass());
    assertEquals(JsonNull.class, new JsonNull().deepCopy().getClass());
  }

  // -- user data and deepCopy ---------------------------------------------------------------------------------------

  @ParameterizedTest(name = "{0}")
  @MethodSource("documents")
  void deepCopyDoesNotCopyUserData(String name, String json) throws Exception {
    JsonElement source = JsonParser.parse(json, false, true);
    decorate(source, "k");
    forEach(source.deepCopy(), e -> assertFalse(e.hasUserData("k"), "deepCopy() copied user data"));
    forEach(source.deepCopy(false), e -> assertFalse(e.hasUserData("k"), "deepCopy(false) copied user data"));
    forEach(source, e -> assertTrue(e.hasUserData("k"))); // and the source still has it
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("documents")
  void deepCopyTrueCopiesUserDataEverywhere(String name, String json) throws Exception {
    JsonElement source = JsonParser.parse(json, false, true);
    decorate(source, "k");
    JsonElement copy = source.deepCopy(true);
    assertCopy(source, copy, "$", true);
  }

  @Test
  void copiedUserDataIsIndependentButItsValuesAreShared() {
    List<String> shared = new ArrayList<>();
    JsonObject source = new JsonObject();
    source.add("a", "b");
    source.setUserData("list", shared);
    source.setUserData("x", "1");
    source.get("a").setUserData("y", 2);

    JsonObject copy = source.deepCopy(true);
    assertSame(shared, copy.getUserData("list"), "the values are shared, as in model.Base");
    assertEquals(2, copy.get("a").getUserInt("y"));

    copy.setUserData("x", "changed");
    copy.setUserData("new", "n");
    copy.get("a").clearUserData("y");
    assertEquals("1", source.getUserString("x"));
    assertFalse(source.hasUserData("new"));
    assertEquals(2, source.get("a").getUserInt("y"));

    source.setUserData("x", "source");
    source.setUserData("sourceOnly", "s");
    assertEquals("changed", copy.getUserString("x"));
    assertFalse(copy.hasUserData("sourceOnly"));
  }

  @Test
  void deepCopyTrueOfAnElementWithoutUserData() {
    JsonObject source = new JsonObject();
    source.add("a", "b");
    JsonObject copy = source.deepCopy(true);
    assertFalse(copy.hasUserData("x"));
    copy.setUserData("x", "y");
    assertEquals("y", copy.getUserString("x"));
    assertFalse(source.hasUserData("x"));
  }

  @Test
  void deepCopyTrueOfAnElementWhoseUserDataWasCleared() {
    JsonString source = new JsonString("v");
    source.setUserData("x", "y");
    source.clearUserData("x");
    JsonElement copy = source.deepCopy(true);
    assertFalse(copy.hasUserData("x"));
    copy.setUserData("z", "1");
    assertFalse(source.hasUserData("z"));
  }

  // -- user data -----------------------------------------------------------------------------------------------------

  @Test
  void userDataBasics() {
    JsonString e = new JsonString("v");
    assertNull(e.getUserData("a"));
    assertFalse(e.hasUserData("a"));
    assertNull(e.getUserString("a"));
    assertEquals(0, e.getUserInt("a"));

    e.setUserData("a", "x");
    e.setUserData("i", 7);
    e.setUserData("o", new StringBuilder("sb"));
    assertTrue(e.hasUserData("a"));
    assertEquals("x", e.getUserData("a"));
    assertEquals("x", e.getUserString("a"));
    assertEquals(7, e.getUserInt("i"));
    assertEquals("7", e.getUserString("i"));
    assertEquals("sb", e.getUserString("o"));

    e.setUserData("a", "replaced");
    assertEquals("replaced", e.getUserString("a"));

    e.clearUserData("a");
    assertFalse(e.hasUserData("a"));
    assertNull(e.getUserData("a"));
    e.clearUserData("a"); // twice is fine
    e.clearUserData("never");
    assertTrue(e.hasUserData("i"));
  }

  @Test
  void clearUserDataBeforeAnyIsSet() {
    JsonString e = new JsonString("v");
    e.clearUserData("a");
    assertFalse(e.hasUserData("a"));
  }

  @Test
  void settingNullRemovesTheUserData() {
    // as before: hasUserData was false for a null value
    JsonString e = new JsonString("v");
    e.setUserData("a", null);
    assertFalse(e.hasUserData("a"));
    assertNull(e.getUserData("a"));
    e.setUserData("a", "x");
    e.setUserData("a", null);
    assertFalse(e.hasUserData("a"));
    assertNull(e.getUserData("a"));
    assertEquals(0, e.getUserInt("a"));
  }

  @Test
  void setUserDataIfNotNull() {
    JsonString e = new JsonString("v");
    e.setUserDataINN("a", null);
    assertFalse(e.hasUserData("a"));
    e.setUserDataINN("a", "x");
    assertEquals("x", e.getUserData("a"));
    e.setUserDataINN("a", null);
    assertEquals("x", e.getUserData("a"), "a null value leaves the existing entry");
    e.setUserDataINN("a", "y");
    assertEquals("y", e.getUserData("a"));
  }

  @Test
  void copyUserDataMerges() {
    JsonString from = new JsonString("from");
    from.setUserData("shared", "from");
    from.setUserData("fromOnly", 1);
    JsonString to = new JsonString("to");
    to.setUserData("shared", "to");
    to.setUserData("toOnly", 2);

    to.copyUserData(from);
    assertEquals("from", to.getUserData("shared"));
    assertEquals(1, to.getUserInt("fromOnly"));
    assertEquals(2, to.getUserInt("toOnly"));

    // independent afterwards
    from.setUserData("later", "x");
    to.setUserData("fromOnly", 9);
    assertFalse(to.hasUserData("later"));
    assertEquals(1, from.getUserInt("fromOnly"));
  }

  @Test
  void copyUserDataFromAnElementWithoutUserData() {
    JsonString to = new JsonString("to");
    to.copyUserData(new JsonString("from"));
    assertFalse(to.hasUserData("x"));
    to.setUserData("x", "y");
    to.copyUserData(new JsonString("from"));
    assertEquals("y", to.getUserData("x"));

    JsonString from = new JsonString("from");
    from.setUserData("a", "b");
    from.clearUserData("a");
    JsonString empty = new JsonString("to");
    empty.copyUserData(from);
    assertFalse(empty.hasUserData("a"));
  }

  @Test
  void copyUserDataIsShallow() {
    JsonObject from = new JsonObject();
    from.add("a", "b");
    from.get("a").setUserData("child", "c");
    JsonObject to = new JsonObject();
    to.add("a", "b");
    to.copyUserData(from);
    assertFalse(to.get("a").hasUserData("child"), "copyUserData copies the element's own user data only");
  }

  // -- user data under concurrency ----------------------------------------------------------------------------------

  @Test
  void concurrentFirstWritesAreAllKept() throws Exception {
    // the map is created lazily: threads that create it at the same time mustn't lose each other's entries
    int threads = 16;
    ExecutorService ex = Executors.newFixedThreadPool(threads);
    try {
      for (int round = 0; round < 500; round++) {
        JsonString e = new JsonString("v");
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> fs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
          final int ft = t;
          fs.add(ex.submit(() -> {
            go.await();
            e.setUserData("t" + ft, ft);
            return null;
          }));
        }
        go.countDown();
        for (Future<?> f : fs) {
          f.get(30, TimeUnit.SECONDS);
        }
        for (int t = 0; t < threads; t++) {
          assertEquals(t, e.getUserInt("t" + t), "round " + round + ": lost the entry of thread " + t);
        }
      }
    } finally {
      ex.shutdownNow();
    }
  }

  @Test
  void getUserInt() {
    JsonString e = new JsonString("v");
    assertEquals(0, e.getUserInt("n"));
    e.setUserData("n", 7);
    assertEquals(7, e.getUserInt("n"));
    e.clearUserData("n");
    assertEquals(0, e.getUserInt("n"));
  }

  @Test
  void getUserIntWhileAnotherThreadClearsIt() throws Exception {
    // getUserInt used to check hasUserData and then read: an entry cleared in between was unboxed as null (NPE)
    JsonString e = new JsonString("v");
    AtomicBoolean stop = new AtomicBoolean(false);
    ExecutorService ex = Executors.newFixedThreadPool(5);
    try {
      Future<?> toggler = ex.submit(() -> {
        while (!stop.get()) {
          e.setUserData("n", 7);
          e.clearUserData("n");
        }
        return null;
      });
      List<Future<?>> readers = new ArrayList<>();
      for (int r = 0; r < 4; r++) {
        readers.add(ex.submit(() -> {
          for (int i = 0; i < 1_000_000; i++) {
            int v = e.getUserInt("n");
            if (v != 0 && v != 7) {
              throw new AssertionError("getUserInt returned " + v);
            }
          }
          return null;
        }));
      }
      for (Future<?> f : readers) {
        f.get(60, TimeUnit.SECONDS); // rethrows an NPE from a reader
      }
      stop.set(true);
      toggler.get(60, TimeUnit.SECONDS);
    } finally {
      stop.set(true);
      ex.shutdownNow();
    }
  }

  @Test
  void concurrentWritesReadsAndCopiesOfTheSameElement() throws Exception {
    JsonObject source = JsonParser.parseObject(DOCUMENT);
    AtomicBoolean stop = new AtomicBoolean(false);
    int writers = 4;
    // every writer finishes one pass over the whole document before they're stopped, so the check at the end holds
    // however late a writer is scheduled
    CountDownLatch firstPass = new CountDownLatch(writers);
    ExecutorService ex = Executors.newFixedThreadPool(writers + 4);
    try {
      List<Future<?>> fs = new ArrayList<>();
      for (int w = 0; w < writers; w++) {
        final int fw = w;
        fs.add(ex.submit(() -> {
          int i = 0;
          do {
            String key = "w" + fw + "-" + (i % 50);
            forEach(source, e -> {
              e.setUserData(key, key);
              e.setUserDataINN(key + "inn", key);
              e.clearUserData(key + "inn");
            });
            if (i == 0) {
              firstPass.countDown();
            }
            i++;
          } while (!stop.get());
          return null;
        }));
      }
      for (int r = 0; r < 4; r++) {
        fs.add(ex.submit(() -> {
          for (int i = 0; i < 200; i++) {
            JsonObject copy = source.deepCopy(true);
            forEach(copy, e -> {
              Object v = e.getUserData("w0-0");
              if (v != null) {
                assertEquals("w0-0", v);
              }
            });
            JsonString target = new JsonString("t");
            target.copyUserData(source);
            source.hasUserData("w1-1");
            source.getUserString("w2-2");
          }
          return null;
        }));
      }
      for (int i = writers; i < fs.size(); i++) {
        fs.get(i).get(60, TimeUnit.SECONDS); // rethrows anything from the readers
      }
      assertTrue(firstPass.await(60, TimeUnit.SECONDS), "a writer didn't finish a pass");
      stop.set(true);
      for (int i = 0; i < writers; i++) {
        fs.get(i).get(60, TimeUnit.SECONDS);
      }
    } finally {
      stop.set(true);
      ex.shutdownNow();
    }
    // every writer's keys ended up on every element
    forEach(source, e -> {
      for (int w = 0; w < writers; w++) {
        assertTrue(e.hasUserData("w" + w + "-0"));
      }
    });
  }

  // -- helpers -------------------------------------------------------------------------------------------------------

  private interface ElementAction {
    void apply(JsonElement e);
  }

  private interface IndexedTask {
    void run(int i) throws Exception;
  }

  private static void forEach(JsonElement e, ElementAction action) {
    action.apply(e);
    if (e instanceof JsonObject) {
      for (JsonProperty p : ((JsonObject) e).getProperties()) {
        forEach(p.getValue(), action);
      }
    } else if (e instanceof JsonArray) {
      for (JsonElement i : ((JsonArray) e).getItems()) {
        forEach(i, action);
      }
    }
  }

  /** a different user data value on every element, so that a copy at the wrong place shows */
  private static void decorate(JsonElement root, String key) {
    int[] n = {0};
    forEach(root, e -> e.setUserData(key, key + (n[0]++)));
  }

  private static List<String> locations(JsonElement root) {
    List<String> res = new ArrayList<>();
    forEach(root, e -> res.add(e.getStart() + "-" + e.getEnd()));
    return res;
  }

  private static List<String> names(JsonObject o) {
    List<String> res = new ArrayList<>();
    for (JsonProperty p : o.getProperties()) {
      res.add(p.getName());
    }
    return res;
  }

  /** change every element of the tree: its value, its locations, its children */
  private static void mutate(JsonElement root) {
    List<JsonElement> all = new ArrayList<>();
    forEach(root, all::add);
    for (JsonElement e : all) {
      if (e.getStart() != null) {
        e.getStart().newLine();
        e.getStart().incCol();
      }
      if (e.getEnd() != null) {
        e.getEnd().incCol();
      }
      e.getComments().add(new org.hl7.fhir.utilities.json.model.JsonComment("added", null, null));
      if (e instanceof JsonObject) {
        JsonObject o = (JsonObject) e;
        if (!o.getProperties().isEmpty()) {
          o.getProperties().get(0).setNoComma(!o.getProperties().get(0).isNoComma());
          o.remove(o.getProperties().get(0).getName());
        }
        o.set("addedByMutate", "x");
        o.setExtraComma(!o.isExtraComma());
      } else if (e instanceof JsonArray) {
        JsonArray a = (JsonArray) e;
        a.add("addedByMutate");
        a.setExtraComma(!a.isExtraComma());
      } else if (e instanceof JsonBoolean) {
        ((JsonBoolean) e).setValue(!((JsonBoolean) e).isValue());
      }
    }
  }

  private static void runConcurrently(int threads, int perThread, IndexedTask task) throws Exception {
    ExecutorService ex = Executors.newFixedThreadPool(threads);
    try {
      CountDownLatch go = new CountDownLatch(1);
      List<Future<?>> fs = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        final int ft = t;
        fs.add(ex.submit(() -> {
          go.await();
          for (int i = 0; i < perThread; i++) {
            task.run(ft * perThread + i);
          }
          return null;
        }));
      }
      go.countDown();
      for (Future<?> f : fs) {
        f.get(60, TimeUnit.SECONDS);
      }
    } finally {
      ex.shutdownNow();
    }
  }

  private static void assertLocation(JsonLocationData source, JsonLocationData copy, String path) {
    if (source == null) {
      assertNull(copy, path);
    } else {
      assertNotNull(copy, path);
      assertNotSame(source, copy, path + ": the location is shared");
      assertEquals(source.getLine(), copy.getLine(), path);
      assertEquals(source.getCol(), copy.getCol(), path);
    }
  }

  /** copy is a deep copy of source: same content, locations, comments and flags, nothing mutable shared */
  private static void assertCopy(JsonElement source, JsonElement copy, String path, boolean withUserData) {
    assertNotNull(copy, path);
    assertNotSame(source, copy, path);
    assertEquals(source.getClass(), copy.getClass(), path);
    assertEquals(source.type(), copy.type(), path);
    assertLocation(source.getStart(), copy.getStart(), path + " start");
    assertLocation(source.getEnd(), copy.getEnd(), path + " end");
    assertEquals(source.hasComments(), copy.hasComments(), path + " comments");
    if (source.hasComments()) {
      assertNotSame(source.getComments(), copy.getComments(), path + ": the comment list is shared");
      assertEquals(source.getComments().size(), copy.getComments().size(), path);
      for (int i = 0; i < source.getComments().size(); i++) {
        assertEquals(source.getComments().get(i).getContent(), copy.getComments().get(i).getContent(), path);
      }
    }
    if (source.hasUserData("k")) {
      if (withUserData) {
        assertEquals(source.getUserData("k"), copy.getUserData("k"), path + " user data");
      } else {
        assertFalse(copy.hasUserData("k"), path + ": user data was copied");
      }
    }
    if (source instanceof JsonObject) {
      JsonObject so = (JsonObject) source;
      JsonObject co = (JsonObject) copy;
      assertEquals(so.isExtraComma(), co.isExtraComma(), path + " extraComma");
      assertEquals(so.getProperties().size(), co.getProperties().size(), path + " property count");
      for (int i = 0; i < so.getProperties().size(); i++) {
        JsonProperty sp = so.getProperties().get(i);
        JsonProperty cp = co.getProperties().get(i);
        assertNotSame(sp, cp, path);
        assertEquals(sp.getName(), cp.getName(), path);
        assertEquals(sp.getNameHash(), cp.getNameHash(), path);
        assertEquals(sp.isNoComma(), cp.isNoComma(), path + "." + sp.getName() + " noComma");
        assertEquals(sp.isUnquotedName(), cp.isUnquotedName(), path + "." + sp.getName() + " unquotedName");
        assertEquals(sp.isUnquotedValue(), cp.isUnquotedValue(), path + "." + sp.getName() + " unquotedValue");
        assertEquals(sp.getTag(), cp.getTag(), path + "." + sp.getName() + " tag");
        assertCopy(sp.getValue(), cp.getValue(), path + "." + sp.getName() + "[" + i + "]", withUserData);
      }
      // the map: each name finds the copy of the property the source finds (the last of duplicates)
      for (String n : so.getNames()) {
        int si = so.getProperties().indexOf(findProperty(so, n));
        assertSame(co.getProperties().get(si).getValue(), co.get(n), path + "." + n + " lookup");
      }
    } else if (source instanceof JsonArray) {
      JsonArray sa = (JsonArray) source;
      JsonArray ca = (JsonArray) copy;
      assertEquals(sa.isExtraComma(), ca.isExtraComma(), path + " extraComma");
      assertEquals(sa.size(), ca.size(), path + " size");
      for (int i = 0; i < sa.size(); i++) {
        assertEquals(sa.isNoComma(i), ca.isNoComma(i), path + "[" + i + "] noComma");
        assertEquals(sa.isUnquoted(i), ca.isUnquoted(i), path + "[" + i + "] unquoted");
        assertCopy(sa.get(i), ca.get(i), path + "[" + i + "]", withUserData);
      }
    } else {
      assertEquals(((JsonPrimitive) source).getValue(), ((JsonPrimitive) copy).getValue(), path + " value");
    }
  }

  private static JsonProperty findProperty(JsonObject o, String name) {
    JsonElement v = o.get(name);
    for (JsonProperty p : o.getProperties()) {
      if (p.getValue() == v) {
        return p;
      }
    }
    return null;
  }
}
