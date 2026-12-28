package jsonstream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Seeded random tests. A failure message always holds the input that caused it. */
class RandomizedTest {
    private static final String[] TOKENS = {
        "{", "}", "[", "]", "{", "}", "[", "]", ",", ",", ":", ":", "\"", "\"", "\"", "'", "\\", "\\u",
        "\\\"", "\\ud83d", "\ud83d", "\ude00", "\u201c", "\u201d", "\u2019", "`", "```", "```json\n",
        "/", "//", "/*", "*/", "#", "\n", "\n", " ", " ", "\t", "\r", "\u00a0", "\ufeff", "\u0000",
        "true", "false", "null", "True", "None", "tru", "NaN", "-Infinity", "undefined", "a", "key",
        "some words", "0", "1", "-", "+", ".", "e", "12", "1.5e3", "007", "\"a\":", "\"b\": 1",
        "\"x\"", "{\"a\": \"b\"}", "...", "\u00e9", "(", "=", ";"
    };

    private static String soup(Random random) {
        StringBuilder text = new StringBuilder();
        for (int i = random.nextInt(25); i >= 0; i--) {
            text.append(TOKENS[random.nextInt(TOKENS.length)]);
        }
        return text.toString();
    }

    /** Valid JSON with random white space, escapes and number forms. */
    private static void json(Random random, int depth, StringBuilder out) {
        space(random, out);
        int kind = random.nextInt(depth > 5 ? 6 : 10);
        switch (kind) {
            case 0 -> out.append(random.nextBoolean());
            case 1 -> out.append("null");
            case 2, 3 -> number(random, out);
            case 4, 5 -> string(random, out, true);
            default -> {
                boolean object = kind < 8;
                out.append(object ? '{' : '[');
                int size = random.nextInt(5);
                for (int i = 0; i < size; i++) {
                    if (i > 0) {
                        out.append(',');
                    }
                    if (object) {
                        space(random, out);
                        string(random, out, false);
                        space(random, out);
                        out.append(':');
                    }
                    json(random, depth + 1, out);
                }
                space(random, out);
                out.append(object ? '}' : ']');
            }
        }
        space(random, out);
    }

    private static void space(Random random, StringBuilder out) {
        while (random.nextInt(4) == 0) {
            out.append(" \n\r\t".charAt(random.nextInt(4)));
        }
    }

    private static void number(Random random, StringBuilder out) {
        out.append(random.nextBoolean() ? "-" : "");
        out.append(random.nextInt(4) == 0 ? "0" : "" + (1 + random.nextInt(9)));
        if (out.charAt(out.length() - 1) != '0') {
            digits(random, out, random.nextInt(30));
        }
        if (random.nextInt(3) == 0) {
            out.append('.');
            digits(random, out, 1 + random.nextInt(30));
        }
        if (random.nextInt(3) == 0) {
            out.append(random.nextBoolean() ? 'e' : 'E').append(List.of("", "+", "-")
                    .get(random.nextInt(3)));
            digits(random, out, 1 + random.nextInt(3));
        }
    }

    private static void digits(Random random, StringBuilder out, int count) {
        for (int i = 0; i < count; i++) {
            out.append((char) ('0' + random.nextInt(10)));
        }
    }

    private static void string(Random random, StringBuilder out, boolean loneSurrogates) {
        String plain = "ab,:{}[]'`/#* \u00e9\u201c\u201d\u2019\u00a0\ufeff\u2028\u007f";
        String escapes = "\"\\/bfnrt";
        out.append('"');
        for (int i = random.nextInt(12); i > 0; i--) {
            switch (random.nextInt(8)) {
                case 0 -> out.append('\\').append(escapes.charAt(random.nextInt(escapes.length())));
                case 1 -> out.append(String.format("\\u%04x", random.nextInt(0xD800)));
                case 2 -> out.append(loneSurrogates
                        ? String.format("\\u%04X", 0xD800 + random.nextInt(0x800))
                        : "\\uD83D\\uDE00");
                case 3 -> out.append("\ud83d\ude00");
                default -> out.append(plain.charAt(random.nextInt(plain.length())));
            }
        }
        out.append('"');
    }

    @Test
    void validJsonIsNeverChanged() throws IOException {
        Random random = new Random(20260101);
        for (int i = 0; i < 40_000; i++) {
            StringBuilder out = new StringBuilder();
            json(random, 0, out);
            String text = out.toString();
            List<String> expected = Checks.jacksonTokens(text);
            assertNotNull(expected, text);
            RepairResult result = JsonRepair.parse(text);
            assertEquals(List.of(), result.repairs(), text);
            assertTrue(result.value().isComplete(), text);
            assertEquals(expected, Checks.jacksonTokens(result.value().toJson()), text);
            assertEquals(text, JsonRepair.repair(text));
            for (RepairOptions options : Checks.PRESETS) {
                assertEquals(result, Checks.outcome(options, text), text);
                assertEquals(result, Checks.outcome(
                        options, Checks.randomChunks(text, random, 5)), text);
            }
        }
    }

    /** Jackson, too, accepts exactly RFC 8259 by default, once extra top-level values are ruled out. */
    @Test
    void strictModeAgreesWithJacksonOnNearlyValidJson() throws IOException {
        Random random = new Random(20260102);
        int notJudged = 0;
        int valid = 0;
        int invalid = 0;
        for (int i = 0; i < 60_000; i++) {
            StringBuilder out = new StringBuilder();
            json(random, 2, out);
            for (int edits = random.nextInt(3); edits >= 0; edits--) {
                int at = random.nextInt(out.length() + 1);
                if (random.nextBoolean() && at < out.length()) {
                    out.deleteCharAt(at);
                } else {
                    out.insert(at, TOKENS[random.nextInt(TOKENS.length)]);
                }
            }
            String text = out.toString();
            List<String> expected = Checks.jacksonTokens(text);
            if (expected == Checks.NOT_JUDGED) {
                notJudged++;
                continue;
            }
            Object strict = Checks.outcome(RepairOptions.strict(), text);
            Object lenient = Checks.outcome(RepairOptions.lenient(), text);
            if (expected == null) {
                invalid++;
                assertInstanceOf(String.class, strict, text);
                assertTrue(!(lenient instanceof RepairResult r) || !r.wasValid(), text);
            } else {
                valid++;
                RepairResult result = assertInstanceOf(RepairResult.class, strict, text);
                assertEquals(strict, lenient, text);
                assertEquals(strict, Checks.outcome(RepairOptions.defaults(), text), text);
                List<String> written = Checks.jacksonTokens(result.value().toJson());
                if (written == Checks.NOT_JUDGED) {
                    // A raw lone surrogate in a name, which Jackson accepts, was written escaped.
                    notJudged++;
                    continue;
                }
                assertEquals(expected, written, text);
            }
        }
        assertTrue(notJudged < 6_000, notJudged + " not judged");
        assertTrue(valid > 5_000 && invalid > 5_000, valid + " valid, " + invalid + " invalid");
    }

    /** Any input gives valid JSON or a JsonRepairException, however it is split. */
    @Test
    void fuzz() {
        Random random = new Random(20260103);
        assertTimeoutPreemptively(Duration.ofSeconds(90), () -> {
            int repaired = 0;
            for (int i = 0; i < 200_000; i++) {
                String text = soup(random);
                RepairOptions options = randomOptions(random);
                Object outcome;
                try {
                    outcome = Checks.outcome(options, text);
                } catch (RuntimeException | StackOverflowError e) {
                    throw new AssertionError("Input: " + text, e);
                }
                assertEquals(outcome, Checks.outcome(options, Checks.randomChunks(text, random, 4)),
                        text);
                if (outcome instanceof RepairResult result) {
                    repaired++;
                    String json = result.value().toJson();
                    assertNotNull(Checks.jacksonTokens(json), text);
                    assertEquals(json, JsonRepair.parse(json, RepairOptions.strict())
                            .value().toJson(), text);
                }
            }
            assertTrue(repaired > 30_000, "Only " + repaired + " inputs held a value");
        });
    }

    private static RepairOptions randomOptions(Random random) {
        if (random.nextInt(4) == 0) {
            return RepairOptions.defaults();
        }
        RepairOptions.Builder options = RepairOptions.lenient().toBuilder()
                .multipleValues(MultipleValues.values()[random.nextInt(3)])
                .nonFinite(NonFinite.values()[random.nextInt(2)])
                .duplicateKeys(DuplicateKeys.values()[random.nextInt(2)]);
        if (random.nextInt(4) == 0) {
            options.disallow(RepairKind.values()[random.nextInt(RepairKind.values().length)]);
        }
        if (random.nextInt(4) == 0) {
            options.maxDepth(1 + random.nextInt(4)).maxNumberLength(1 + random.nextInt(4))
                    .maxStringLength(1 + random.nextInt(8)).maxTotalLength(1 + random.nextInt(60))
                    .maxRepairs(1 + random.nextInt(5));
        }
        return options.build();
    }

    /** Writes JSON in which every key and scalar is unique. */
    private static void marked(Random random, int depth, int[] next, StringBuilder out) {
        int kind = random.nextInt(depth > 3 ? 2 : 5);
        if (kind == 0) {
            out.append(next[0]++);
        } else if (kind == 1) {
            out.append("\"s").append(next[0]++).append(List.of("", "", "", ", or so", " #1 pick",
                    " // see x", "/* y").get(random.nextInt(7))).append('"');
        } else {
            boolean object = kind < 4;
            out.append(object ? '{' : '[');
            for (int i = 0, size = 1 + random.nextInt(3); i < size; i++) {
                out.append(i > 0 ? ", " : "");
                if (object) {
                    out.append("\"k").append(next[0]++).append("\": ");
                }
                marked(random, depth + 1, next, out);
            }
            out.append(object ? '}' : ']');
        }
    }

    /**
     * Damages the structure of documents. If the defaults accept the result, then every key and scalar
     * must have come through, in the same order, except loose words outside the value.
     */
    @Test
    void defaultsNeverLoseData() {
        Random random = new Random(20260105);
        Pattern marker = Pattern.compile("[sk]?[0-9]{4}");
        int accepted = 0;
        int prose = 0;
        for (int i = 0; i < 200_000; i++) {
            StringBuilder out = new StringBuilder();
            marked(random, 0, new int[] {1000}, out);
            for (int edits = 1 + random.nextInt(3); edits > 0 && out.length() > 0; edits--) {
                int at = random.nextInt(out.length());
                boolean structural = "{}[],:\" ".indexOf(out.charAt(at)) >= 0;
                String insert = List.of("{", "}", "[", "]", ",", ":", "\"", "'", "=", "=>", ";", "\n", " ",
                        "\\", "} ", "```", "x ", "#", " # ", " // ", "/*", "*/", "\n#", ",\n")
                        .get(random.nextInt(24));
                switch (random.nextInt(5)) {
                    case 0, 1 -> out.insert(at, structural ? insert : "");
                    case 2 -> out.replace(at, at + 1, structural ? insert : "" + out.charAt(at));
                    case 3 -> out.replace(at, at + 1, structural ? "" : "" + out.charAt(at));
                    default -> out.setLength(random.nextInt(4) == 0 ? at : out.length());
                }
            }
            String text = out.toString();
            if (Checks.outcome(RepairOptions.defaults(), text) instanceof RepairResult result) {
                accepted++;
                assertTrue(result.value().isComplete(), text);
                boolean scalar = !result.value().toJson().matches("(?s)[{\\[].*");
                if (scalar && !result.repairs().isEmpty()) {
                    continue; // Loose words around a scalar cannot be told from prose either.
                }
                String kept = scalar ? text : withoutProse(text);
                prose += kept.equals(text) ? 0 : 1;
                List<String> found = marker.matcher(result.value().toJson()).results()
                        .map(MatchResult::group).toList();
                String comments = String.join(" ",
                        PLAIN_COMMENT.matcher(text).results().map(MatchResult::group).toList());
                assertEquals(marker.matcher(kept).results().map(MatchResult::group)
                        .filter(m -> found.contains(m) || !comments.contains(m)).toList(),
                        found, text);
            }
        }
        assertTrue(accepted > 20_000, "Only " + accepted + " inputs were accepted");
        assertTrue(prose < accepted / 20, prose + " of " + accepted + " had words outside");
    }

    /** Comments without anything that suggests hidden data. */
    private static final Pattern PLAIN_COMMENT = Pattern.compile(
            "//(?! *[-+0-9])(?:(?!, *[-+0-9])[^\\n\"'{}\\[\\]])*|/\\*(?! *[-+0-9])(?:(?!, *[-+0-9]|\\*/)[^\"'{}\\[\\]])*\\*/");

    /** Backslashes that nobody escaped: accepted text must be exact, or valid JSON by accident. */
    @Test
    void defaultsNeverMisreadBackslashes() {
        Random random = new Random(20260106);
        List<String> parts = List.of("C:", "Users", "new", "temp", "bin", "dev", "foo", "'s", "u12",
                "u0041", "\\", "/", "\"", "report", "d+", "bfoo", " x");
        int accepted = 0;
        for (int i = 0; i < 50_000; i++) {
            StringBuilder raw = new StringBuilder();
            for (int n = 1 + random.nextInt(4); n > 0; n--) {
                raw.append(raw.length() > 0 ? "\\" : "").append(parts.get(random.nextInt(parts.size())));
            }
            String text = "{\"path\": \"" + raw + "\"}";
            if (!(Checks.outcome(RepairOptions.defaults(), text) instanceof RepairResult result)) {
                continue;
            }
            accepted++;
            if (!JsonRepair.parse(text, RepairOptions.lenient()).wasValid()) {
                // The only repair that can be needed is for \', which stands for itself.
                assertTrue(raw.toString().matches(
                        "(?s)([^\\\\]|\\\\['\"\\\\/bfnrt]|\\\\u[0-9a-fA-F]{4})*"), text);
            }
            assertEquals(1, ((JsonObject) result.value()).size(), text);
        }
        assertTrue(accepted > 2_000, "Only " + accepted + " inputs were accepted");
    }

    /** Tokens such as 1 234, 5" and +1555 must come through as they are, or not at all. */
    @Test
    void defaultsNeverSplitOrChangeTokens() {
        Random random = new Random(20260107);
        List<String> forms = List.of("%d", "%d", "%d", "%d", "\"%d\"", "%d 234", "%d,234", "%d\"",
                "%d \"", "+%d", "%d'", "%d '", "%d #", "%d // 2", "#%d", "%d%%", "0%d", "%d-%<d", "%d.%<d.1");
        int accepted = 0;
        for (int i = 0; i < 100_000; i++) {
            boolean object = random.nextBoolean();
            List<String> tokens = new ArrayList<>();
            StringBuilder out = new StringBuilder(object ? "{" : "[");
            for (int n = 1 + random.nextInt(4); n > 0; n--) {
                String token = String.format(forms.get(random.nextInt(forms.size())),
                        1 + random.nextInt(999));
                out.append(tokens.isEmpty() ? "" : random.nextInt(8) == 0 ? ",\n" : ", ");
                out.append(object ? "\"k" + tokens.size() + "\": " : "").append(token);
                tokens.add(token);
            }
            String text = out.append(random.nextInt(4) == 0 ? "\n" : "").append(object ? '}' : ']')
                    .toString();
            if (Checks.outcome(RepairOptions.defaults(), text) instanceof RepairResult result
                    && !result.wasValid()) {
                List<JsonValue> values = result.value() instanceof JsonObject o
                        ? o.members().stream().map(JsonObject.Member::value).toList()
                        : ((JsonArray) result.value()).values();
                List<String> plain = tokens.stream()
                        // [1,234] is valid JSON with two elements.
                        .flatMap(t -> object ? Stream.of(t) : Stream.of(t.split(","))).toList();
                assertEquals(plain, values.stream().map(JsonValue::toJson).toList(), text);
            }
            accepted += Checks.outcome(RepairOptions.defaults(), text) instanceof RepairResult ? 1 : 0;
        }
        assertTrue(accepted > 5_000, "Only " + accepted + " inputs were accepted");
    }

    /**
     * Cuts off words before the first bracket and after the last, which nothing tells from prose. A
     * comma next to the value, or a quoted key, does tell, so such text stays.
     */
    private static String withoutProse(String text) {
        Matcher outer = Pattern.compile("([^{\\[]*)([{\\[].*[}\\]])([^}\\]]*)", Pattern.DOTALL)
                .matcher(text);
        if (!outer.matches()) {
            return text;
        }
        String key = "(?s).*[\"']\\s*:.*";
        String before = outer.group(1).matches(key) ? outer.group(1) : "";
        String after = outer.group(3).matches(key) || outer.group(3).matches("(?s)\\s*,.*[a-z0-9].*")
                ? outer.group(3) : "";
        return before + outer.group(2) + after;
    }

    /** Snapshots after every character never change later, and what they call complete is final. */
    @Test
    void snapshotsAreImmutableAndCompleteNodesAreFinal() {
        Random random = new Random(20260104);
        for (int i = 0; i < 30_000; i++) {
            String text = i % 2 == 0 ? soup(random) : validText(random);
            JsonStreamParser parser = new JsonStreamParser(RepairOptions.lenient().toBuilder()
                    .multipleValues(random.nextBoolean() ? MultipleValues.FIRST : MultipleValues.LAST)
                    .build());
            List<JsonValue> snapshots = new ArrayList<>();
            List<String> written = new ArrayList<>();
            for (int at = 0; at < text.length(); at++) {
                parser.feed(text.substring(at, at + 1));
                parser.snapshot().ifPresent(value -> {
                    snapshots.add(value);
                    written.add(value.toJson());
                });
            }
            Map<String, JsonValue> complete = new HashMap<>();
            for (int s = 0; s < snapshots.size(); s++) {
                assertEquals(written.get(s), snapshots.get(s).toJson(), text);
                assertNotNull(jackson(written.get(s)), text);
            }
            RepairResult result;
            try {
                result = parser.finish();
            } catch (JsonRepairException e) {
                continue; // No value: a scalar turned out to be prose.
            }
            if (result.repairs().stream().anyMatch(r -> r.kind() == RepairKind.EXTRA_VALUE)) {
                continue; // With LAST, a later value takes the place of a complete one.
            }
            for (JsonValue snapshot : snapshots) {
                collectComplete("$", snapshot, complete, text);
            }
            Map<String, JsonValue> last = new HashMap<>();
            collectComplete("$", result.value(), last, text);
            complete.forEach((path, value) -> assertEquals(value, last.get(path), path + " in " + text));
        }
    }

    private static List<String> jackson(String json) {
        try {
            return Checks.jacksonTokens(json);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static String validText(Random random) {
        StringBuilder out = new StringBuilder();
        json(random, 2, out);
        return out.toString();
    }

    /** Records complete nodes by position, and checks that none changes from one snapshot to the next. */
    private static void collectComplete(
            String path, JsonValue value, Map<String, JsonValue> found, String text) {
        if (value.isComplete()) {
            JsonValue before = found.put(path, value);
            assertTrue(before == null || before.equals(value), path + " changed in " + text);
        }
        if (value instanceof JsonArray array) {
            for (int i = 0; i < array.size(); i++) {
                collectComplete(path + "/" + i, array.get(i), found, text);
            }
        } else if (value instanceof JsonObject object) {
            for (int i = 0; i < object.size(); i++) {
                JsonObject.Member member = object.members().get(i);
                collectComplete(path + "/" + i + member.name(), member.value(), found, text);
            }
        }
    }
}
