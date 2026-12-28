package jsonstream;

import static jsonstream.RepairKind.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/** Failures as language models produce them. Expected outputs were written by hand. */
class RepairCorpusTest {
    record Case(String name, String input, String expected, Set<RepairKind> kinds) {}

    private static Case c(String name, String input, String expected, RepairKind... kinds) {
        Set<RepairKind> set = EnumSet.noneOf(RepairKind.class);
        set.addAll(List.of(kinds));
        return new Case(name, input, expected, set);
    }

    static final List<Case> CASES = List.of(
        // Truncation
        c("cut in string", "{\"a\": \"hel", "{\"a\":\"hel\"}",
            TRUNCATED_INPUT,
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut after value", "{\"a\": 1, \"b\": [1, 2", "{\"a\":1,\"b\":[1,2]}",
            TRUNCATED_INPUT,
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut after comma", "{\"a\": 1,", "{\"a\":1}", TRUNCATED_INPUT, MISSING_BRACKET),
        c("cut in key", "{\"a\": 1, \"be", "{\"a\":1}", TRUNCATED_INPUT,
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut after key", "{\"a\": 1, \"b\"", "{\"a\":1}",
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut after colon", "{\"a\": 1, \"b\": ", "{\"a\":1}",
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut in literal", "[true, fal", "[true]",
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut in fraction", "[1, 2.", "[1,2]",
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut in exponent", "[1.5e+", "[1.5]",
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut after minus", "{\"a\": -", "{}",
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut in escape", "[\"a\\", "[\"a\"]",
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut in unicode escape", "[\"a\\u00", "[\"a\"]",
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut in surrogate pair", "[\"a\\ud83d", "[\"a\"]",
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET),
        c("cut after bracket", "{", "{}", TRUNCATED_INPUT, MISSING_BRACKET),
        c("cut inside fence", "```json\n{\"a\": [1, 2\n```", "{\"a\":[1,2]}",
            CODE_FENCE, TRUNCATED_INPUT, MISSING_BRACKET),

        // Brackets
        c("missing inner bracket", "{\"a\": [1, 2}", "{\"a\":[1,2]}", MISSING_BRACKET),
        c("missing brace between objects", "[{\"a\": 1, {\"b\": 2}]", "[{\"a\":1},{\"b\":2}]",
            MISSING_BRACKET),
        c("wrong closing bracket", "[1, 2}", "[1,2]",
            STRAY_CHARACTER, TRUNCATED_INPUT, MISSING_BRACKET),
        c("extra closing brace", "{\"a\": 1}}", "{\"a\":1}", EXTRA_BRACKET),
        c("template braces", "{{\"a\": 1}}", "{\"a\":1}", STRAY_CHARACTER, EXTRA_BRACKET),

        // Commas and colons
        c("trailing commas", "{\"a\": [1, 2,], }", "{\"a\":[1,2]}", EXTRA_COMMA),
        c("doubled comma", "[1,, 2]", "[1,2]", MISSING_VALUE),
        c("doubled comma in an object", "{\"a\": 1,, \"b\": 2}", "{\"a\":1,\"b\":2}", EXTRA_COMMA),
        c("leading comma", "[, 1]", "[1]", MISSING_VALUE),
        c("missing comma between members", "{\"a\": 1\n \"b\": \"x\"\n \"c\": true}",
            "{\"a\":1,\"b\":\"x\",\"c\":true}", MISSING_COMMA),
        c("missing comma between numbers", "[1\n 2\n -3]", "[1,2,-3]", MISSING_COMMA),
        c("numbers on one line", "[1 234, 5 678]", "[\"1 234\",\"5 678\"]", UNQUOTED_STRING),
        c("missing comma between strings", "[\"a\" \"b\"]", "[\"a\",\"b\"]", MISSING_COMMA),
        c("missing comma between objects", "[{\"a\": 1} {\"a\": 2}]", "[{\"a\":1},{\"a\":2}]",
            MISSING_COMMA),
        c("missing colon", "{\"a\" 1, \"b\" \"x\"}", "{\"a\":1,\"b\":\"x\"}", MISSING_COLON),
        c("equals signs", "{\"a\" = 1, \"b\"=2, c => 3, d=>\"x\"}",
            "{\"a\":1,\"b\":2,\"c\":3,\"d\":\"x\"}", MISSING_COLON, UNQUOTED_KEY),
        c("missing value", "{\"a\": , \"b\": 1, \"c\": }", "{\"a\":null,\"b\":1,\"c\":null}",
            MISSING_VALUE),
        c("set notation", "{\"a\", \"b\"}", "{\"a\":null,\"b\":null}", MISSING_VALUE),

        // Quotes
        c("python dict", "{'name': 'Ann', 'ok': True, 'x': None, 'y': False}",
            "{\"name\":\"Ann\",\"ok\":true,\"x\":null,\"y\":false}",
            QUOTE_STYLE, NONSTANDARD_LITERAL),
        c("apostrophe in single quotes", "{'a': 'it's fine'}", "{\"a\":\"it's fine\"}",
            QUOTE_STYLE, UNESCAPED_QUOTE),
        c("double quotes in single quotes", "['say \"hi\"']", "[\"say \\\"hi\\\"\"]", QUOTE_STYLE),
        c("typographic quotes", "{\u201cname\u201d: \u201cAnn\u201d}", "{\"name\":\"Ann\"}",
            QUOTE_STYLE),
        c("typographic quotes inside a string", "{\"a\": \"\u201chi\u201d, it\u2019s\"}",
            "{\"a\":\"\u201chi\u201d, it\u2019s\"}"),
        c("unquoted keys", "{name: \"Ann\", age: 5}", "{\"name\":\"Ann\",\"age\":5}", UNQUOTED_KEY),
        c("unquoted values", "{\"name\": Ann Lee, \"size\": 5 apples}",
            "{\"name\":\"Ann Lee\",\"size\":\"5 apples\"}", UNQUOTED_STRING),
        c("unquoted url and date", "{url: https://example.com/a, date: 2024-01-31}",
            "{\"url\":\"https://example.com/a\",\"date\":\"2024-01-31\"}",
            UNQUOTED_KEY, UNQUOTED_STRING),
        c("missing opening quotes", "{a\": b\", \"c\": 1}", "{\"a\":\"b\",\"c\":1}",
            UNQUOTED_STRING),
        c("unescaped quotes", "{\"a\": \"She said \"hello\" to me\", \"b\": 1}",
            "{\"a\":\"She said \\\"hello\\\" to me\",\"b\":1}", UNESCAPED_QUOTE),
        c("unescaped quotes at the end", "{\"a\": \"She said \"hello\"\"}",
            "{\"a\":\"She said \\\"hello\\\"\"}", UNESCAPED_QUOTE),
        c("missing closing quote before key", "{\"a\": \"hello, \"b\": 1}", "{\"a\":\"hello\",\"b\":1}",
            UNESCAPED_QUOTE, UNTERMINATED_STRING),
        c("missing closing quote at line end", "{\"a\": \"hello\n  \"b\": 1}",
            "{\"a\":\"hello\",\"b\":1}",
            UNESCAPED_QUOTE, UNTERMINATED_STRING, CONTROL_CHARACTER, MISSING_COMMA),

        // Ambiguous input that the documented rules resolve in a way that is sometimes wrong
        c("quote at line end closes", "{\"a\": \"x \"y\"\n z\", \"b\": 1}",
            "{\"a\":\"x \\\"y\",\"z\":null,\"b\":1}",
            UNESCAPED_QUOTE, MISSING_COMMA, UNQUOTED_STRING, MISSING_VALUE),
        c("quote before comma closes", "{\"a\": \"the \"x\", he said\"}",
            "{\"a\":\"the \\\"x\",\"he said\":null}",
            UNESCAPED_QUOTE, UNQUOTED_STRING, MISSING_VALUE),
        c("brace typed for bracket", "{\"a\": [1}, \"b\": 2}", "{\"a\":[1]}",
            MISSING_BRACKET, DISCARDED_DATA),

        // String contents
        c("raw newline and tab", "{\"a\": \"x\n\ty\"}", "{\"a\":\"x\\n\\ty\"}", CONTROL_CHARACTER),
        c("escaped apostrophe", "{\"a\": \"it\\'s\"}", "{\"a\":\"it's\"}", QUOTE_STYLE),
        c("regex", "{\"re\": \"\\d+\\.\\w\"}", "{\"re\":\"\\\\d+\\\\.\\\\w\"}", INVALID_ESCAPE),
        c("bad unicode escape", "[\"\\u12x\", \"C:\\users\"]", "[\"\\\\u12x\",\"C:\\\\users\"]",
            INVALID_ESCAPE),

        // Comments
        c("comments", "{ // first\n \"a\": 1, /* second\n */ \"b\": 2 # third\n}",
            "{\"a\":1,\"b\":2}", COMMENT, HASH_COMMENT),
        c("comments with apostrophes", "{\"a\": 1, // don't, it's fine\n \"b\": 2 /* e.g. x: y, z */}",
            "{\"a\":1,\"b\":2}", COMMENT),
        c("comment after a string", "{\"a\": \"x\" // note, \"quoted\"\n, \"b\": 1}",
            "{\"a\":\"x\",\"b\":1}", COMMENT, DISCARDED_DATA),
        c("comment before the value", "// config\n/* {\"no\": 1} */ {\"a\": 1}", "{\"a\":1}",
            COMMENT, DISCARDED_DATA),
        c("comment signs inside a string", "[\"http://x#y /* z */\"]", "[\"http://x#y /* z */\"]"),

        // Prose and fences
        c("prose around", "Sure! Here is the JSON:\n\n{\"a\": 1}\n\nLet me know if it helps.",
            "{\"a\":1}", SURROUNDING_TEXT),
        c("fence", "```json\n{\"a\": 1}\n```", "{\"a\":1}", CODE_FENCE),
        c("fence and prose", "Here you go:\n```json\n{\"a\": [\"```\"]}\n```\nEnjoy {it}!",
            "{\"a\":[\"```\"]}", SURROUNDING_TEXT, CODE_FENCE),
        c("fence on one line", "```{\"a\": 1}```", "{\"a\":1}", CODE_FENCE),
        c("scalar in a fence", "The answer is:\n```\n42\n```", "42", SURROUNDING_TEXT, CODE_FENCE),
        c("brackets in prose", "As [the docs](http://x) in [1] say, {name} is: {\"a\": 1}",
            "{\"a\":1}", SURROUNDING_TEXT),
        c("prose starting with a number", "3 results found: [1, 2, 3]", "[1,2,3]", SURROUNDING_TEXT),
        c("prose starting with a quote", "\"Quoted\" words, then [true]", "[true]", SURROUNDING_TEXT),
        c("unquoted key after prose", "Result: {ok: true}", "{\"ok\":true}",
            SURROUNDING_TEXT, UNQUOTED_KEY),
        c("byte order mark", "\ufeff{\"a\": 1}", "{\"a\":1}", NONSTANDARD_WHITESPACE),
        c("no-break spaces", "{\u00a0\"a\":\u00a01\u00a0}", "{\"a\":1}", NONSTANDARD_WHITESPACE),

        // Numbers and literals
        c("non-finite", "[NaN, Infinity, -Infinity]", "[null,null,null]", NON_FINITE_NUMBER),
        c("odd numbers", "[.5, -.5, 5.]", "[0.5,-0.5,5]", INVALID_NUMBER),
        c("plus signs", "[+1, +15551234567]", "[\"+1\",\"+15551234567\"]", UNQUOTED_STRING),
        c("leading zeros keep their digits", "[007, 0x1F, 1_000]", "[\"007\",\"0x1F\",\"1_000\"]",
            UNQUOTED_STRING),
        c("undefined", "{\"a\": undefined}", "{\"a\":null}", NONSTANDARD_LITERAL),

        // Several values
        c("json lines", "{\"a\": 1}\n{\"a\": 2}\n", "{\"a\":1}", EXTRA_VALUE),

        // Several faults at once
        c("everything", "Sure:\n```json\n{\n  name: 'Ann',  // the name\n  \"tags\": [\"x\" \"y\",],\n"
            + "  \"bio\": \"Says \"hi\" very\n often\",\n  \"score\": .5\n  \"next\": {\"id\": 1",
            "{\"name\":\"Ann\",\"tags\":[\"x\",\"y\"],\"bio\":\"Says \\\"hi\\\" very\\n often\","
            + "\"score\":0.5,\"next\":{\"id\":1}}",
            SURROUNDING_TEXT, CODE_FENCE, UNQUOTED_KEY, QUOTE_STYLE, COMMENT, MISSING_COMMA,
            EXTRA_COMMA, UNESCAPED_QUOTE, CONTROL_CHARACTER, INVALID_NUMBER,
            TRUNCATED_INPUT, TRUNCATED_VALUE, MISSING_BRACKET));

    @TestFactory
    Stream<DynamicTest> repairs() {
        return CASES.stream().map(test -> DynamicTest.dynamicTest(test.name(), () -> {
            RepairResult result = JsonRepair.parse(test.input(), RepairOptions.lenient());
            assertEquals(test.expected(), result.value().toJson());
            Set<RepairKind> kinds = EnumSet.noneOf(RepairKind.class);
            result.repairs().forEach(r -> kinds.add(r.kind()));
            assertEquals(test.kinds(), kinds);
            assertTrue(result.repairs().stream()
                    .allMatch(r -> r.offset() >= 0 && r.offset() <= test.input().length()));
            // The output is valid JSON, so it must pass through untouched.
            assertEquals(test.expected(), JsonRepair.parse(test.expected(), RepairOptions.strict())
                    .value().toJson());
        }));
    }

    @TestFactory
    Stream<DynamicTest> splits() {
        return CASES.stream().map(test -> DynamicTest.dynamicTest(test.name(), () -> {
            for (MultipleValues policy : MultipleValues.values()) {
                Checks.assertSplitAnywhere(
                        RepairOptions.lenient().toBuilder().multipleValues(policy).build(),
                        test.input());
            }
            Checks.assertSplitAnywhere(RepairOptions.defaults(), test.input());
            Checks.assertSplitAnywhere(RepairOptions.strict(), test.input());
        }));
    }

    /** Every kind that a case logs must be able to stop it, and no other kind may. */
    @TestFactory
    Stream<DynamicTest> disallowedKinds() {
        return CASES.stream().map(test -> DynamicTest.dynamicTest(test.name(), () -> {
            for (RepairKind kind : RepairKind.values()) {
                Object outcome = Checks.outcome(
                        RepairOptions.lenient().toBuilder().disallow(kind).build(), test.input());
                if (test.kinds().contains(kind)) {
                    assertTrue(outcome.toString().contains("Repair " + kind + " is not allowed"),
                            kind + " gave " + outcome);
                } else {
                    assertEquals(JsonRepair.parse(test.input(), RepairOptions.lenient()), outcome);
                }
            }
        }));
    }

    /** The defaults accept a case exactly if every repair it needs is lossless. */
    @TestFactory
    Stream<DynamicTest> defaults() {
        return CASES.stream().map(test -> DynamicTest.dynamicTest(test.name(), () -> {
            Object outcome = Checks.outcome(RepairOptions.defaults(), test.input());
            if (test.kinds().stream().allMatch(RepairKind::isLossless)) {
                assertEquals(JsonRepair.parse(test.input(), RepairOptions.lenient()), outcome);
            } else {
                assertTrue(outcome.toString().startsWith("jsonstream.RepairNotAllowedException"),
                        outcome::toString);
            }
        }));
    }
}
