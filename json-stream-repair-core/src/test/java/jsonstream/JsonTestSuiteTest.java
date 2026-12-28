package jsonstream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** The parsing cases of JSONTestSuite (MIT, see NOTICE): y_ must pass, n_ must fail, i_ may do either. */
class JsonTestSuiteTest {
    /** Files that are not UTF-8 never reach a parser that reads characters. */
    private static final int NOT_UTF8 = 25;

    private static List<Path> files(String prefix) throws IOException {
        try (Stream<Path> files = Files.list(Path.of(
                JsonTestSuiteTest.class.getResource("/jsontestsuite").toURI()))) {
            return files.filter(f -> f.getFileName().toString().startsWith(prefix)).sorted().toList();
        } catch (URISyntaxException e) {
            throw new IOException(e);
        }
    }

    /** Returns null if the file is not valid UTF-8. */
    private static String read(Path file) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .decode(ByteBuffer.wrap(Files.readAllBytes(file))).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    @Test
    void corpusIsWhole() throws IOException {
        assertEquals(95, files("y_").size());
        assertEquals(188, files("n_").size());
        assertEquals(35, files("i_").size());
        int notUtf8 = 0;
        for (Path file : files("")) {
            notUtf8 += read(file) == null ? 1 : 0;
        }
        assertEquals(NOT_UTF8, notUtf8);
    }

    @TestFactory
    Stream<DynamicTest> validIsAcceptedUnchanged() throws IOException {
        return files("y_").stream().map(f -> DynamicTest.dynamicTest(f.getFileName().toString(), () -> {
            String json = read(f);
            RepairResult result = JsonRepair.parse(json);
            assertTrue(result.wasValid(), () -> result.repairs().toString());
            assertTrue(result.value().isComplete());
            assertEquals(result, JsonRepair.parse(json, RepairOptions.strict()));
            assertEquals(json, JsonRepair.repair(json));
            assertEquals(Checks.jacksonTokens(json), Checks.jacksonTokens(result.value().toJson()));
        }));
    }

    @TestFactory
    Stream<DynamicTest> strictRejectsInvalid() throws IOException {
        return files("n_").stream().map(f -> DynamicTest.dynamicTest(f.getFileName().toString(), () -> {
            String json = read(f);
            if (json != null) {
                assertInstanceOf(String.class, Checks.outcome(RepairOptions.strict(), json));
                Object lenient = Checks.outcome(RepairOptions.lenient(), json);
                if (lenient instanceof RepairResult result) {
                    assertFalse(result.wasValid());
                }
            }
        }));
    }

    @Test
    void implementationDefinedCasesThatStrictModeRejects() throws IOException {
        Set<String> rejected = new TreeSet<>();
        for (Path file : files("i_")) {
            String json = read(file);
            if (json != null && Checks.outcome(RepairOptions.strict(), json) instanceof String) {
                rejected.add(file.getFileName().toString());
            }
        }
        assertEquals(Set.of("i_structure_UTF-8_BOM_empty_object.json"), rejected);
    }

    @TestFactory
    Stream<DynamicTest> splits() throws IOException {
        Random random = new Random(1);
        return files("").stream().map(f -> DynamicTest.dynamicTest(f.getFileName().toString(), () -> {
            String json = read(f);
            if (json == null) {
                return;
            }
            for (RepairOptions options : Checks.PRESETS) {
                if (json.length() < 1000) {
                    Checks.assertSplitAnywhere(options, json);
                } else {
                    assertEquals(Checks.outcome(options, json),
                            Checks.outcome(options, Checks.randomChunks(json, random, 9)));
                }
            }
        }));
    }
}
