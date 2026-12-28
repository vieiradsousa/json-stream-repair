package jsonstream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class JsonStreamParserTest {
    /** Shows a value with a "~" after each part that is not complete. */
    private static String show(JsonValue value) {
        String text;
        if (value instanceof JsonObject object) {
            text = "{" + String.join(",", object.members().stream()
                    .map(m -> m.name() + ":" + show(m.value())).toList()) + "}";
        } else if (value instanceof JsonArray array) {
            text = "[" + String.join(",", array.values().stream()
                    .map(JsonStreamParserTest::show).toList()) + "]";
        } else {
            text = value.toJson();
        }
        return value.isComplete() ? text : text + "~";
    }

    private static String snapshot(String input) {
        return new JsonStreamParser(RepairOptions.lenient()).feed(input).snapshot().map(JsonStreamParserTest::show)
                .orElse("none");
    }

    private static String parse(RepairOptions.Builder options, String input) {
        return JsonRepair.parse(input, options.build()).value().toJson();
    }

    @Test
    void snapshotsShowWhatIsKnown() {
        assertEquals("none", snapshot(""));
        assertEquals("none", snapshot("Here is"));
        assertEquals("{}~", snapshot("{"));
        assertEquals("{}~", snapshot("{\"na"));
        assertEquals("{}~", snapshot("{\"name\":"));
        assertEquals("{name:\"\"~}~", snapshot("{\"name\":\""));
        assertEquals("{name:\"An\"~}~", snapshot("{\"name\":\"An"));
        // The quote may turn out to be an unescaped one.
        assertEquals("{name:\"Ann\"~}~", snapshot("{\"name\":\"Ann\""));
        assertEquals("{name:\"Ann\"}~", snapshot("{\"name\":\"Ann\","));
        assertEquals("[1,23~]~", snapshot("[1,23"));
        assertEquals("[23~]~", snapshot("[23."));
        assertEquals("[]~", snapshot("[-"));
        assertEquals("[]~", snapshot("[tru"));
        assertEquals("[true]~", snapshot("[true,"));
        assertEquals("[[{a:[1]}~]~]~", snapshot("[[{\"a\":[1]"));
        assertEquals("[1]", snapshot("[1]"));
        assertEquals("[1]", snapshot("[1] and more"));
        assertEquals("42~", snapshot("42"));
        assertEquals("\"a\"~", snapshot("\"a\""));
    }

    @Test
    void snapshotsHideHalfCharacters() {
        assertEquals("[\"a\"~]~", snapshot("[\"a\\"));
        assertEquals("[\"a\"~]~", snapshot("[\"a\\u00e"));
        assertEquals("[\"a\"~]~", snapshot("[\"a\ud83d"));
        assertEquals("[\"a\"~]~", snapshot("[\"a\\ud83d\\ude0"));
        assertEquals("[\"a\ud83d\ude00\"~]~", snapshot("[\"a\\ud83d\\ude00"));
    }

    @Test
    void strictSnapshotsKnowThatAQuoteEndsAString() {
        JsonStreamParser parser = new JsonStreamParser(RepairOptions.strict());
        assertEquals("[\"a\"]~", show(parser.feed("[\"a\"").snapshot().orElseThrow()));
    }

    @Test
    void finishedPartsAreShared() {
        JsonStreamParser parser = new JsonStreamParser(RepairOptions.lenient());
        JsonArray first = (JsonArray) parser.feed("[{\"a\":1},\"x").snapshot().orElseThrow();
        JsonArray second = (JsonArray) parser.feed("y").snapshot().orElseThrow();
        assertSame(first.get(0), second.get(0));
        assertEquals("[{\"a\":1},\"x\"]", first.toJson());
        assertEquals("[{\"a\":1},\"xy\"]", second.toJson());
    }

    @Test
    void finishTellsWhatWasCutOff() {
        assertEquals("{a:[1,\"x\"~]~}~",
                show(JsonRepair.parse("{\"a\":[1,\"x", RepairOptions.lenient()).value()));
        assertEquals("[\"x\"]~", show(JsonRepair.parse("[\"x\"", RepairOptions.lenient()).value()));
        assertEquals("42", show(JsonRepair.parse("42").value()));
    }

    @Test
    void severalTopLevelValues() {
        String lines = "{\"a\":1}\n{\"a\":2} [3]\n4\n\"x\"\n";
        assertEquals("{\"a\":1}", parse(RepairOptions.lenient().toBuilder(), lines));
        assertEquals("\"x\"", parse(
                RepairOptions.lenient().toBuilder().multipleValues(MultipleValues.LAST), lines));
        RepairOptions.Builder array = RepairOptions.lenient().toBuilder().multipleValues(MultipleValues.ARRAY);
        assertEquals("[{\"a\":1},{\"a\":2},[3],4,\"x\"]", parse(array, lines));
        assertEquals("[1]", parse(array, "[1]"));
        assertEquals("[{\"a\":1},{\"b\":2}]", parse(array, "{\"a\":1}, {\"b\":2}"));

        JsonStreamParser parser = new JsonStreamParser(array.build());
        assertEquals("[1]", show(parser.feed("[1]").snapshot().orElseThrow()));
        assertEquals("[[1],[2~]~]~", show(parser.feed("[2").snapshot().orElseThrow()));
    }

    @Test
    void nonFiniteNumbersAsStrings() {
        assertEquals("[\"NaN\",\"Infinity\",\"-Infinity\"]", parse(
                RepairOptions.lenient().toBuilder().nonFinite(NonFinite.STRING), "[NaN, inf, -Infinity]"));
    }

    @Test
    void duplicateKeys() {
        String json = "{\"a\":1,\"b\":2,\"a\":3}";
        JsonObject object = (JsonObject) JsonRepair.parse(json).value();
        assertEquals(json, object.toJson());
        assertEquals("3", object.get("a").toJson());
        assertNull(object.get("c"));
        RepairOptions reject =
                RepairOptions.lenient().toBuilder().duplicateKeys(DuplicateKeys.REJECT).build();
        assertEquals(13, assertThrows(JsonRepairException.class,
                () -> JsonRepair.parse(json, reject)).offset());
        assertEquals("[{\"a\":1},{\"a\":2}]",
                JsonRepair.parse("[{\"a\":1},{\"a\":2}]", reject).value().toJson());
    }

    @Test
    void lookupInLargeObjects() {
        StringBuilder json = new StringBuilder("{");
        for (int i = 0; i < 100; i++) {
            json.append("\"k").append(i % 50).append("\":").append(i).append(',');
        }
        JsonObject object = (JsonObject) JsonRepair.parse(json, RepairOptions.lenient()).value();
        assertEquals(100, object.size());
        assertEquals("57", object.get("k7").toJson());
        assertNull(object.get("k50"));
    }

    @Test
    void numberTextIsExact() {
        String json = "[123456789012345678901234567890,0.1000000000000000000000000000010,1E400,-0,1.0]";
        JsonArray array = (JsonArray) JsonRepair.parse(json).value();
        assertEquals(json, array.toJson());
        assertEquals(new BigDecimal("0.1000000000000000000000000000010"),
                ((JsonNumber) array.get(1)).toBigDecimal());
        assertTrue(((JsonNumber) array.get(0)).isInteger());
        assertFalse(((JsonNumber) array.get(2)).isInteger());
        assertEquals(Double.POSITIVE_INFINITY, ((JsonNumber) array.get(2)).toDouble());
    }

    @Test
    void loneSurrogatesSurvive() {
        String json = "{\"\\udc00\":\"\\ud800x\",\"\\ud83dy\":\"\\u0000\"}";
        RepairResult result = JsonRepair.parse(json, RepairOptions.strict());
        assertEquals(json, result.value().toJson());
        assertEquals("\ud800x", ((JsonString) ((JsonObject) result.value()).get("\udc00")).value());
    }

    @Test
    void limits() {
        RepairOptions options = RepairOptions.lenient().toBuilder().maxDepth(2).maxStringLength(6)
                .maxNumberLength(3).maxTotalLength(20).maxRepairs(2).build();
        for (String ok : List.of("[[1]]", "\"123456\"", "[123]", "[1,,,2]", " ".repeat(19) + "1")) {
            JsonRepair.parse(ok, options);
        }
        for (String bad : List.of("[[[", "\"1234567\"", "{\"1234567", "[abcdefg]", "[1234]", "1234",
                "[1,,,,2]", " ".repeat(20) + "1")) {
            assertThrows(JsonLimitException.class, () -> JsonRepair.parse(bad, options), bad);
        }
        assertEquals(2, assertThrows(JsonLimitException.class,
                () -> JsonRepair.parse("[[[", options)).offset());
        assertThrows(IllegalArgumentException.class, () -> RepairOptions.lenient().toBuilder().maxDepth(0));
        assertThrows(IllegalArgumentException.class, () -> RepairOptions.lenient().toBuilder().maxTotalLength(0));
    }

    @Test
    void inputWithoutAValue() {
        for (String text : List.of("", "  \n", "no json here", "```\n```", "// comment", "tru")) {
            assertThrows(JsonRepairException.class,
                    () -> JsonRepair.parse(text, RepairOptions.lenient()), text);
        }
    }

    @Test
    void aParserIsUsedOnce() {
        JsonStreamParser done = new JsonStreamParser(RepairOptions.lenient());
        done.feed("1").finish();
        assertThrows(IllegalStateException.class, () -> done.feed("2"));
        assertThrows(IllegalStateException.class, done::finish);
        assertThrows(IllegalStateException.class, done::snapshot);

        JsonStreamParser failed = new JsonStreamParser(RepairOptions.strict());
        failed.feed("[1");
        assertThrows(RepairNotAllowedException.class, () -> failed.feed(",,"));
        assertThrows(IllegalStateException.class, () -> failed.feed("2]"));
        assertThrows(IllegalStateException.class, failed::snapshot);
        assertEquals(List.of(), failed.repairs());
    }

    @Test
    void repairsAreLoggedWithOffsets() {
        JsonStreamParser parser = new JsonStreamParser(RepairOptions.lenient()).feed("[1,").feed(", 'a'");
        assertEquals(List.of(
                new Repair(RepairKind.MISSING_VALUE, 3, "Skipped empty array position"),
                new Repair(RepairKind.QUOTE_STYLE, 5, "Replaced quotes by double quotes")),
                parser.repairs());
    }

    @Test
    void equalityIncludesCompleteness() {
        Optional<JsonValue> growing = new JsonStreamParser(RepairOptions.lenient()).feed("[1").snapshot();
        JsonValue complete = JsonRepair.parse("[1]").value();
        assertEquals("[1]", growing.orElseThrow().toJson());
        assertNotEquals(growing.orElseThrow(), complete);
        assertEquals(complete, JsonRepair.parse(" [ 1 ] ").value());
        assertEquals(complete.hashCode(), JsonRepair.parse(" [ 1 ] ").value().hashCode());
        assertNotEquals(complete, JsonRepair.parse("[1.0]").value());
    }

    @Test
    void deepValuesDoNotOverflowTheStack() {
        int depth = 200_000;
        RepairOptions options =
                RepairOptions.lenient().toBuilder().maxDepth(depth).maxRepairs(depth + 1).build();
        String json = "[".repeat(depth) + "]".repeat(depth);
        JsonValue a = JsonRepair.parse(json, options).value();
        JsonValue b = JsonRepair.parse(json, options).value();
        assertEquals(json, a.toString());
        assertTrue(a.equals(b));
        assertEquals(a.hashCode(), b.hashCode());
        assertEquals(json, JsonRepair.parse("[".repeat(depth), options).value().toJson());
    }
}
