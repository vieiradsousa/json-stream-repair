package jsonstream.jackson2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import jsonstream.JsonRepair;
import jsonstream.JsonStreamParser;
import jsonstream.JsonValue;
import jsonstream.RepairOptions;
import org.junit.jupiter.api.Test;

class Jackson2BinderTest {
    record Item(String name, Integer count) {}

    record Order(String id, BigDecimal total, List<Item> items) {}

    record Whole(BigInteger n) {}

    private final ObjectMapper mapper = new ObjectMapper();
    private final Jackson2Binder binder = new Jackson2Binder(mapper);

    private static JsonValue snapshot(String input) {
        return new JsonStreamParser(RepairOptions.lenient()).feed(input).snapshot().orElseThrow();
    }

    @Test
    void treeEqualsThatOfJackson() throws JsonProcessingException {
        String json = "{\"a\":[1,-2147483649,123456789012345678901234567890,true,false,null],"
                + "\"b\":{\"c\":\"\\u00e9\\n\",\"d\":{},\"e\":[]},\"a2\":\"\"}";
        assertEquals(mapper.readTree(json), binder.toNode(JsonRepair.parse(json).value()));
        for (String scalar : List.of("1", "true", "null", "\"x\"")) {
            assertEquals(mapper.readTree(scalar), binder.toNode(JsonRepair.parse(scalar).value()));
        }
    }

    @Test
    void decimalsKeepEveryDigit() {
        String text = "0.10000000000000000000000000000001000";
        JsonNode node = binder.toNode(JsonRepair.parse("[" + text + "]").value()).get(0);
        assertEquals(new BigDecimal(text), node.decimalValue());
        assertEquals(text, node.asText());
    }

    @Test
    void negativeZeroIsTheSameAsInJackson() throws JsonProcessingException {
        for (String text : List.of("-0", "-0.0", "-0e3")) {
            JsonValue value = JsonRepair.parse(text).value();
            assertEquals(mapper.readValue(text, Double.class), binder.bind(value, Double.class), text);
        }
        assertEquals(-0.0, binder.bind(JsonRepair.parse("-0.0").value(), Double.class));
    }

    /** Jackson 2 rounds a tree's number to infinity, Jackson 3 refuses to. */
    @Test
    void aNumberTooLargeForDouble() throws JsonProcessingException {
        JsonValue value = JsonRepair.parse("1e400").value();
        assertEquals(Double.POSITIVE_INFINITY, binder.bind(value, Double.class));
        assertEquals(new BigDecimal("1e400"), binder.toNode(value).decimalValue());
    }

    @Test
    void lastDuplicateWins() {
        assertEquals(2, binder.toNode(JsonRepair.parse("{\"a\":1,\"a\":2}").value()).get("a").intValue());
    }

    @Test
    void bindsRepairedTextToARecord() throws JsonProcessingException {
        JsonValue value = JsonRepair.parse(
                "Here:\n```json\n{id: 'A1', \"total\": 12.50, \"items\": [{\"name\": \"pen\", \"count\": 2,}]}\n```")
                .value();
        assertEquals(new Order("A1", new BigDecimal("12.50"), List.of(new Item("pen", 2))),
                binder.bind(value, Order.class));
    }

    @Test
    void bindsToAGenericType() throws JsonProcessingException {
        assertEquals(Map.of("a", List.of(1, 2)), binder.bind(JsonRepair.parse("{a: [1, 2]}").value(),
                new TypeReference<Map<String, List<Integer>>>() {}));
    }

    @Test
    void bindsPartialValues() throws JsonProcessingException {
        JsonValue value = snapshot("{\"id\":\"A1\",\"items\":[{\"name\":\"pen\",\"count\":12},{\"name\":\"pap");
        assertEquals(new Order("A1", null, List.of(new Item("pen", 12), new Item("pap", null))),
                binder.bind(value, Order.class));
        assertEquals(new Order("A1", null, List.of(new Item("pen", 12), new Item(null, null))),
                binder.omittingIncompleteScalars().bind(value, Order.class));
    }

    @Test
    void omitsIncompleteScalars() throws JsonProcessingException {
        Jackson2Binder complete = binder.omittingIncompleteScalars();
        assertEquals("[1]", complete.toNode(snapshot("[1,2")).toString());
        assertEquals("[1,2]", complete.toNode(snapshot("[1,2,")).toString());
        assertEquals(JsonNodeType.MISSING, complete.toNode(snapshot("42")).getNodeType());
        assertNull(complete.bind(snapshot("42"), Integer.class));
        assertEquals(42, binder.bind(snapshot("42"), Integer.class));
    }

    @Test
    void reportsATypeMismatch() {
        JsonValue value = JsonRepair.parse("{\"items\": 5}").value();
        assertThrows(JsonProcessingException.class, () -> binder.bind(value, Order.class));
    }

    @Test
    void hugeExponentsDoNotExpand() {
        JsonValue value = JsonRepair.parse("{\"n\": 1e999999999}").value();
        assertTimeoutPreemptively(Duration.ofSeconds(20),
                () -> assertThrows(JsonProcessingException.class, () -> binder.bind(value, Whole.class)));
        assertThrows(NumberFormatException.class,
                () -> binder.toNode(JsonRepair.parse("1e99999999999").value()));
    }

    @Test
    void convertsDeepValuesWithoutRecursion() {
        int depth = 100_000;
        JsonNode node = binder.toNode(JsonRepair.parse("[".repeat(depth) + "]".repeat(depth),
                RepairOptions.builder().maxDepth(depth).build()).value());
        for (int i = 1; i < depth; i++) {
            node = node.get(0);
        }
        assertTrue(node.isArray() && node.isEmpty());
    }
}
