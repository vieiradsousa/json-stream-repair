package jsonstream;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Helpers shared by the tests. */
final class Checks {
    /**
     * What {@link #jacksonTokens} returns if Jackson refuses a lone surrogate in a name, which the
     * grammar of RFC 8259 allows, and which it accepts in other strings.
     */
    static final List<String> NOT_JUDGED = List.of("not judged");

    /**
     * Without the table of names that all parsers of a factory share: millions of random names make
     * Jackson rehash it on every parse, which takes most of the time of the tests.
     */
    static final List<RepairOptions> PRESETS =
            List.of(RepairOptions.strict(), RepairOptions.defaults(), RepairOptions.lenient());

    private static final JsonFactory JACKSON = JsonFactory.builder()
            .disable(JsonFactory.Feature.CANONICALIZE_FIELD_NAMES)
            .disable(JsonFactory.Feature.INTERN_FIELD_NAMES)
            .build();

    private Checks() {}

    /** What parsing did: the result, or the exception with its message, which has the offset. */
    static Object outcome(RepairOptions options, List<? extends CharSequence> chunks) {
        try {
            JsonStreamParser parser = new JsonStreamParser(options);
            chunks.forEach(parser::feed);
            return parser.finish();
        } catch (JsonRepairException e) {
            return e.toString();
        }
    }

    static Object outcome(RepairOptions options, String input) {
        return outcome(options, List.of(input));
    }

    static void assertSplitAnywhere(RepairOptions options, String input) {
        Object whole = outcome(options, input);
        for (int i = 1; i < input.length(); i++) {
            Object split = outcome(options, List.of(input.substring(0, i), input.substring(i)));
            assertEquals(whole, split, "split at " + i + " of " + input);
        }
        assertEquals(whole, outcome(options, input.chars()
                .mapToObj(c -> String.valueOf((char) c)).toList()), input);
    }

    static List<String> randomChunks(String input, Random random, int max) {
        List<String> chunks = new ArrayList<>();
        for (int i = 0; i < input.length(); ) {
            int end = Math.min(input.length(), i + random.nextInt(max + 1));
            chunks.add(input.substring(i, end));
            i = end;
        }
        return chunks;
    }

    /** Tokens as Jackson sees them, or null if Jackson rejects the text as strict JSON. */
    static List<String> jacksonTokens(String json) throws IOException {
        List<String> tokens = new ArrayList<>();
        int roots = 0;
        int depth = 0;
        try (JsonParser parser = JACKSON.createParser(json)) {
            for (JsonToken t = parser.nextToken(); t != null; t = parser.nextToken()) {
                if (depth == 0 && ++roots > 1) {
                    return null;
                }
                depth += t.isStructStart() ? 1 : t.isStructEnd() ? -1 : 0;
                tokens.add(t + " " + parser.getText());
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return e.getOriginalMessage().contains("surrogate") ? NOT_JUDGED : null;
        }
        return roots == 1 ? tokens : null;
    }
}
