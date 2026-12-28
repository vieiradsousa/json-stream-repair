package jsonstream;

import static jsonstream.RepairKind.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** The defaults must be safe to act on: they never lose data, choose between values or guess. */
class SafeDefaultsTest {
    private record Rejected(String input, RepairKind reason, String lenient) {}

    private static final List<Rejected> REJECTED = List.of(
        // Values that would be wrong
        new Rejected("{\"price\": 1,000, \"x\": 2}", MISSING_VALUE,
            "{\"price\":1,\"000\":null,\"x\":2}"),
        new Rejected("[1,000, 2]", UNQUOTED_STRING, "[1,\"000\",2]"),
        new Rejected("{\"t\": \"the \"x\", he said\"}", UNESCAPED_QUOTE,
            "{\"t\":\"the \\\"x\",\"he said\":null}"),
        new Rejected("{\"a\": 1; \"b\": 2}", UNQUOTED_STRING, "{\"a\":\"1; \\\"b\\\": 2\"}"),
        new Rejected("{\"a\": hello, to: bob}", UNQUOTED_STRING, "{\"a\":\"hello\",\"to\":\"bob\"}"),
        new Rejected("{\"a\": \"x\", he said: 1}", UNQUOTED_STRING, "{\"a\":\"x\",\"he said\":1}"),
        new Rejected("[1,,3]", MISSING_VALUE, "[1,3]"),
        new Rejected("{\"max\": Infinity}", NON_FINITE_NUMBER, "{\"max\":null}"),
        new Rejected("[\"a\": 1]", STRAY_CHARACTER, "[\"a\",1]"),

        new Rejected("{\"path\": \"C:\\Users\\new\\temp\"}", INVALID_ESCAPE,
            "{\"path\":\"C:\\\\Users\\new\\temp\"}"),
        new Rejected("[\"\\bfoo\\d+\\b\"]", INVALID_ESCAPE, "[\"\\bfoo\\\\d+\\b\"]"),
        new Rejected("[1 234, 5 678]", UNQUOTED_STRING, "[\"1 234\",\"5 678\"]"),
        new Rejected("[5\", 6\"]", UNQUOTED_STRING, "[\"5\",\"6\"]"),
        new Rejected("[5 \", 6 \"]", UNQUOTED_STRING, "[\"5 \",\"6 \"]"),
        new Rejected("{\"tel\": +15551234567}", UNQUOTED_STRING, "{\"tel\":\"+15551234567\"}"),

        // Data in comments
        new Rejected("{\"tags\": [\n#ai,\n#ml\n]}", HASH_COMMENT, "{\"tags\":[]}"),
        new Rejected("{\"title\": \"Album\" #1 pick\", \"n\": 2\n}", HASH_COMMENT,
            "{\"title\":\"Album\"}"),
        new Rejected("{\"a\": \"x\" // y\", \"b\": 2\n}", DISCARDED_DATA, "{\"a\":\"x\"}"),
        new Rejected("{'a': 'x' // y', 'b': 2\n}", DISCARDED_DATA, "{\"a\":\"x\"}"),
        new Rejected("[10 // 3\n]", DISCARDED_DATA, "[10]"),
        new Rejected("[1 // x, 7\n]", DISCARDED_DATA, "[1]"),
        new Rejected("{\"a\": {\"b\": 1 // }, c: 2\n}}", DISCARDED_DATA, "{\"a\":{\"b\":1}}"),
        new Rejected("[1] /* 2", DISCARDED_DATA, "[1]"),

        // Data outside the value
        new Rejected("{\"a\": [1}, \"b\": 2}", DISCARDED_DATA, "{\"a\":[1]}"),
        new Rejected("{\"a\": 1}, \"c\": 2}", DISCARDED_DATA, "{\"a\":1}"),
        new Rejected("{\"a\": 1}, // more\n c: 2}", DISCARDED_DATA, "{\"a\":1}"),
        new Rejected("{\"a\": 1} \"c\": 2", DISCARDED_DATA, "{\"a\":1}"),
        new Rejected("{\"a\": 1} c: 2}", DISCARDED_DATA, "{\"a\":1}"),
        new Rejected("{\"a\": 1} and \"c\" : 2", DISCARDED_DATA, "{\"a\":1}"),
        new Rejected("{\"a\": 1}}, \"c\": 2}", STRAY_CHARACTER, "{\"a\":1}"),
        new Rejected("{\"a\": 1} or {b", DISCARDED_DATA, "{\"a\":1}"),
        new Rejected("\"a\", {\"b\": 1}", DISCARDED_DATA, "{\"b\":1}"),
        new Rejected("\"a\": {\"b\": 1}", DISCARDED_DATA, "{\"b\":1}"),
        new Rejected("1, 2, {\"b\": 1}", DISCARDED_DATA, "{\"b\":1}"),
        new Rejected("42 {\"b\": 1}", DISCARDED_DATA, "{\"b\":1}"),
        new Rejected("x: {foo bar: 1, \"y\": {\"a\": 1}", DISCARDED_DATA, "{\"a\":1}"),
        new Rejected("foo(\"rm\", {\"a\": 1})", DISCARDED_DATA, "{\"a\":1}"),
        new Rejected("{\"a\": 1}}}", STRAY_CHARACTER, "{\"a\":1}"),
        new Rejected("{\"a\": 1}} x", STRAY_CHARACTER, "{\"a\":1}"),
        new Rejected("{\"a\": 1},}", STRAY_CHARACTER, "{\"a\":1}"),
        new Rejected("x: 1, y: {\"a\": 1}}", STRAY_CHARACTER, "{\"a\":1}"),

        // Found by RandomizedTest.defaultsNeverLoseData
        new Rejected("[1, {\"a\": 2}] 3]", DISCARDED_DATA, "[1,{\"a\":2}]"),
        new Rejected("} \"a\": \"b\"{}", DISCARDED_DATA, "{}"),
        new Rejected("[1], ```\"a\"]", DISCARDED_DATA, "[1]"),
        new Rejected("\"a\"```\n[1]", DISCARDED_DATA, "[1]"),
        new Rejected("{} a[: 1}", DISCARDED_DATA, "{}"),
        new Rejected("{} a{: 1}", DISCARDED_DATA, "{}"),
        new Rejected("{} a\"{ 1}", DISCARDED_DATA, "{}"),
        new Rejected("[]a{]", DISCARDED_DATA, "[]"),
        new Rejected("x [the \"a\"] []", DISCARDED_DATA, "[]"),
        new Rejected("\"[\"a\"[]", DISCARDED_DATA, "[]"),

        // Several values
        new Rejected("<think>maybe {\"cmd\":\"rm\"} no</think>\n{\"cmd\":\"ls\"}", EXTRA_VALUE,
            "{\"cmd\":\"rm\"}"),
        new Rejected("As noted in [1, 2], the config is {\"a\": 1}", DISCARDED_DATA, "[1,2]"),
        new Rejected("In [2024], {\"a\": 1}", EXTRA_VALUE, "[2024]"),
        new Rejected("{\"cmd\":\"ls\"}\nNote: {} means nothing.", EXTRA_VALUE, "{\"cmd\":\"ls\"}"),
        new Rejected("```json\n{\"a\":1}\n```\nor\n```json\n{\"a\":2}\n```", EXTRA_VALUE, "{\"a\":1}"),

        // Truncation
        new Rejected("{\"amount\": 10", TRUNCATED_INPUT, "{\"amount\":10}"),
        new Rejected("{\"cmd\": \"rm\"", TRUNCATED_INPUT, "{\"cmd\":\"rm\"}"),
        new Rejected("{\"confirm\": t", TRUNCATED_INPUT, "{}"),
        new Rejected("\"abc", TRUNCATED_INPUT, "\"abc\""),
        new Rejected("```\n{\"a\": 1\n```", TRUNCATED_INPUT, "{\"a\":1}"));

    @TestFactory
    Stream<DynamicTest> lossyRepairsAreRejected() {
        return REJECTED.stream().map(test -> DynamicTest.dynamicTest(test.input(), () -> {
            assertFalse(test.reason().isLossless());
            assertEquals(test.reason(), assertThrows(RepairNotAllowedException.class,
                    () -> JsonRepair.parse(test.input())).kind());
            assertThrows(RepairNotAllowedException.class, () -> JsonRepair.repair(test.input()));
            RepairResult lenient = JsonRepair.parse(test.input(), RepairOptions.lenient());
            assertEquals(test.lenient(), lenient.value().toJson());
            assertTrue(lenient.repairs().stream().anyMatch(r -> r.kind() == test.reason()));
            for (RepairOptions options : Checks.PRESETS) {
                Checks.assertSplitAnywhere(options, test.input());
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> losslessRepairsAreMade() {
        return Stream.of(
            List.of("Here (see [1] and [docs](x)):\n```json\n{'ok': True, n: None,}\n```\nDone [now]: \"bye\"!",
                "{\"ok\":true,\"n\":null}"),
            List.of("{\"a\" => 1, \"b\": 2}", "{\"a\":1,\"b\":2}"),
            List.of("{\"a\" = 1}", "{\"a\":1}"),
            List.of("{\"a\": 1 /* x */ \"b\": [1, 2}", "{\"a\":1,\"b\":[1,2]}"),
            List.of("{\"a\": 1},", "{\"a\":1}"),
            List.of("{\"a\": 1}}", "{\"a\":1}"),
            List.of("{\"a\": [1}] \n", "{\"a\":[1]}"),
            List.of("Sure:\n```json\n{\"a\": 1}\n}\n```\n", "{\"a\":1}"),
            List.of("{\"a\": 1} // it's done, x", "{\"a\":1}"),
            List.of("{\"a\": 'it\\'s'}", "{\"a\":\"it's\"}"),
            List.of("The answer is [1.5]", "[1.5]"),
            List.of("```c++\n[1]```", "[1]"),
            List.of("{\"a\": 1}, // end", "{\"a\":1}")
        ).map(test -> DynamicTest.dynamicTest(test.get(0), () -> {
            assertEquals(test.get(1), JsonRepair.repair(test.get(0)));
            for (RepairOptions options : Checks.PRESETS) {
                Checks.assertSplitAnywhere(options, test.get(0));
            }
        }));
    }

    @Test
    void aCutNumberIsLoggedAsSuch() {
        List<RepairKind> kinds = JsonRepair.parse("{\"amount\": 10", RepairOptions.lenient())
                .repairs().stream().map(Repair::kind).toList();
        assertEquals(List.of(TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET), kinds);
    }

    @Test
    void truncationCanBeAllowedOnItsOwn() {
        RepairOptions options =
                RepairOptions.builder().allow(TRUNCATED_INPUT, TRUNCATED_VALUE).build();
        RepairResult result = JsonRepair.parse("{\"a\": [1, 2", options);
        assertEquals("{\"a\":[1,2]}", result.value().toJson());
        assertFalse(result.value().isComplete());
        assertThrows(RepairNotAllowedException.class, () -> JsonRepair.parse("[a b", options));
    }

    @Test
    void snapshotsStillShowPartialValues() {
        JsonStreamParser parser = new JsonStreamParser().feed("{\"a\": \"hel");
        assertEquals("{\"a\":\"hel\"}", parser.snapshot().orElseThrow().toJson());
        assertThrows(RepairNotAllowedException.class, parser::finish);
    }

    @Test
    void choosingAPolicyAllowsWhatItIsAbout() {
        assertEquals("[1,2]", JsonRepair.parse("1\n2", RepairOptions.builder()
                .multipleValues(MultipleValues.ARRAY).build()).value().toJson());
        assertEquals("[null]", JsonRepair.parse("[NaN]", RepairOptions.builder()
                .nonFinite(NonFinite.NULL).build()).value().toJson());
        RepairOptions lenient = RepairOptions.lenient().toBuilder().build();
        assertEquals(RepairOptions.lenient().disallowed(), lenient.disallowed());
        assertEquals(RepairOptions.lenient().maxTotalLength(), lenient.maxTotalLength());
    }

    @Test
    void aBracketTakenForProseIsExplained() {
        String message = assertThrows(JsonRepairException.class,
                () -> JsonRepair.parse("The answer is [1]")).getMessage();
        assertTrue(message.contains("the bracket at offset 14 was taken for prose"), message);
        assertEquals("[1]", JsonRepair.repair("[1]"));
        assertEquals("[1]", JsonRepair.repair("The answer is\n```\n[1]\n```"));
    }
}
