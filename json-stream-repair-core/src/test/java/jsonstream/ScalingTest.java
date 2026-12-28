package jsonstream;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * Detects quadratic cost. Input that is 16 times as long may take at most 80 times as long;
 * quadratic cost would take 256 times as long. Measures CPU time, so that a busy machine does not
 * distort the result.
 */
class ScalingTest {
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final int SMALL = 40_000;
    private static final int FACTOR = 16;
    private static final int MAX_RATIO = 80;

    private static final RepairOptions UNLIMITED = RepairOptions.lenient().toBuilder()
            .maxDepth(Integer.MAX_VALUE).maxNumberLength(Integer.MAX_VALUE)
            .maxStringLength(Integer.MAX_VALUE).maxRepairs(Integer.MAX_VALUE)
            .maxTotalLength(Long.MAX_VALUE).multipleValues(MultipleValues.ARRAY).build();

    /** A prefix, and a unit that is repeated. */
    private record Shape(String prefix, String unit) {
        String ofLength(int length) {
            return prefix + unit.repeat(length / unit.length());
        }
    }

    private static final List<Shape> SHAPES = List.of(
            new Shape("[", "{\"id\": 1, \"name\": \"Ann\"}, "),
            new Shape("{", "\"key\": \"value\", "),
            new Shape("", "["),
            new Shape("", "{\"a\":"),
            new Shape("", "[{\"a\":1,"),
            new Shape("[\"", "a"),
            new Shape("[\"", "\\u0041"),
            new Shape("[\"", "\\q"),
            new Shape("[\"", "\n"),
            new Shape("[\"", "\"x"),
            new Shape("{\"a\":\"", "\" x"),
            new Shape("{\"a\":\"", ",\"x"),
            new Shape("{\"a\":\"", ",\"x\":\""),
            new Shape("{\"a\":\"", "\"   x"),
            new Shape("[\"a\"", " "),
            new Shape("[", "1"),
            new Shape("[1", " "),
            new Shape("[1.", "1"),
            new Shape("[", "a "),
            new Shape("[", "1 a"),
            new Shape("[", ","),
            new Shape("[", "1 "),
            new Shape("[", "]"),
            new Shape("[", "}"),
            new Shape("{", ":"),
            new Shape("{", "{"),
            new Shape("{", "a"),
            new Shape("[", "/"),
            new Shape("[", "/**/"),
            new Shape("[/*", "*"),
            new Shape("[", "`"),
            new Shape("", "`"),
            new Shape("", "```\n"),
            new Shape("```\n[", "` "),
            new Shape("", "x "),
            new Shape("x ", "{"),
            new Shape("x ", "{a "),
            new Shape("x [", " "),
            new Shape("x [", "a"),
            new Shape("", "1\n"),
            new Shape("", "\"a\"\n"),
            new Shape("", "{}"),
            new Shape("{}x", "\"  "),
            new Shape("{}x", "{a"),
            new Shape("{}", ","),
            new Shape("{}", "}"),
            new Shape("{\"a\"", "="),
            new Shape("{", "a=1,"),
            new Shape("[//", ", "),
            new Shape("[/*", "a'"),
            new Shape("[", "#\n"),
            new Shape("{}}", " "));

    private static void feed(String input, int chunk, boolean snapshots) {
        JsonStreamParser parser = new JsonStreamParser(UNLIMITED);
        for (int i = 0; i < input.length(); i += chunk) {
            parser.feed(input.substring(i, Math.min(input.length(), i + chunk)));
            if (snapshots) {
                parser.snapshot();
            }
        }
        try {
            parser.finish().value().toJson();
        } catch (JsonRepairException e) {
            // Some shapes hold no value.
        }
    }

    private static long nanos(IntConsumer work, int length) {
        long best = Long.MAX_VALUE;
        for (int i = 0; i < 5; i++) {
            long start = THREADS.getCurrentThreadCpuTime();
            work.accept(length);
            best = Math.min(best, THREADS.getCurrentThreadCpuTime() - start);
        }
        return best;
    }

    private static void assertNotQuadratic(IntConsumer work) {
        for (int i = 0; i < 20; i++) {
            work.accept(SMALL / 4);
        }
        // The floor keeps timer noise on very fast shapes from mattering.
        long small = Math.max(nanos(work, SMALL), 200_000);
        long large = nanos(work, SMALL * FACTOR);
        assertTrue(large < small * MAX_RATIO, "took " + small + " ns, then " + large + " ns");
    }

    @TestFactory
    Stream<DynamicTest> feedingIsLinear() {
        return SHAPES.stream().map(shape -> DynamicTest.dynamicTest(shape.toString(),
                () -> assertNotQuadratic(length -> feed(shape.ofLength(length), 7, false))));
    }

    /** Takes a snapshot every 7 characters. Shapes that nest are left out: see the next test. */
    @TestFactory
    Stream<DynamicTest> snapshotsDoNotDependOnTheSizeOfTheDocument() {
        List<Shape> flat = List.of(
                new Shape("[", "{\"id\": 1, \"name\": \"Ann\"}, "),
                new Shape("{", "\"key\": \"value\", "),
                new Shape("[\"", "a"),
                new Shape("[\"", "\\u0041"),
                new Shape("{\"a\":\"", "\" x"),
                new Shape("{\"a\":\"", ",\"x\":\""),
                new Shape("[", "1, "),
                new Shape("[", "a "),
                new Shape("", "{}"));
        return flat.stream().map(shape -> DynamicTest.dynamicTest(shape.toString(),
                () -> assertNotQuadratic(length -> feed(shape.ofLength(length), 7, true))));
    }

    /** In strict mode a quoted string is complete at once, although its text is still shared. */
    @Test
    void strictSnapshotsAfterALongString() {
        RepairOptions options = RepairOptions.defaults();
        assertNotQuadratic(length -> {
            JsonStreamParser parser = new JsonStreamParser(options);
            parser.feed("[\"" + "a".repeat(length / 2) + "\"");
            for (int i = 0; i < length / 14; i++) {
                parser.feed("       ").snapshot();
            }
        });
    }

    /** A number or a deep document costs more per snapshot, but the default limits bound that. */
    @TestFactory
    Stream<DynamicTest> snapshotsWithinTheDefaultLimits() {
        return Stream.of(new Shape("[".repeat(500), "1, "), new Shape("[", "1".repeat(999) + ","))
                .map(shape -> DynamicTest.dynamicTest(shape.unit().substring(0, 2), () ->
                        assertNotQuadratic(length -> feed(shape.ofLength(length), 7, true))));
    }
}
