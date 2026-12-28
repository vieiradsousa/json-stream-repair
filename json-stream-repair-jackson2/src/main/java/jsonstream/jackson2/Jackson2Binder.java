package jsonstream.jackson2;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.DecimalNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import jsonstream.JsonArray;
import jsonstream.JsonBoolean;
import jsonstream.JsonNumber;
import jsonstream.JsonObject;
import jsonstream.JsonString;
import jsonstream.JsonValue;

/**
 * Converts finished and partial {@link JsonValue}s to Jackson 2 trees and to typed objects.
 *
 * <p>Integers become {@code int}, {@code long} or {@link BigInteger} nodes, whichever is the
 * smallest that fits. All other numbers become {@code BigDecimal} nodes, so no digit is lost; this
 * also means that they reach untyped targets such as {@code Map<String, Object>} as
 * {@code BigDecimal} rather than {@code Double}. A negative zero with a fraction or exponent becomes
 * a {@code double} node, as {@code BigDecimal} would drop its sign. If an object repeats a name, the last value wins.
 *
 * <p>Members that a partial value does not have yet are absent, and Jackson treats them as it
 * always treats absent members. Immutable, and as thread-safe as the mapper.
 */
public final class Jackson2Binder {
    private final ObjectMapper mapper;
    private final boolean omitIncomplete;

    /**
     * Creates a binder that includes scalars that are still growing.
     *
     * @param mapper the mapper that creates typed objects
     */
    public Jackson2Binder(ObjectMapper mapper) {
        this(mapper, false);
    }

    private Jackson2Binder(ObjectMapper mapper, boolean omitIncomplete) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.omitIncomplete = omitIncomplete;
    }

    /**
     * Returns a binder that leaves out strings, numbers and literals that are not
     * {@linkplain JsonValue#isComplete() complete}, so that nothing acts on half of one. Growing
     * objects and arrays are still included.
     *
     * @return a binder with the same mapper
     */
    public Jackson2Binder omittingIncompleteScalars() {
        return new Jackson2Binder(mapper, true);
    }

    /**
     * Converts a value to a tree.
     *
     * @param value the value
     * @return the tree; a missing node if the value itself is left out
     * @throws NumberFormatException if a number's exponent is too large for {@code BigDecimal}
     */
    public JsonNode toNode(JsonValue value) {
        Objects.requireNonNull(value, "value");
        if (isOmitted(value)) {
            return MissingNode.getInstance();
        }
        Deque<Level> stack = new ArrayDeque<>();
        JsonNode root = open(value, stack);
        while (!stack.isEmpty()) {
            Level level = stack.element();
            int i = level.next++;
            if (level.source instanceof JsonObject object) {
                if (i == object.size()) {
                    stack.pop();
                    continue;
                }
                JsonObject.Member member = object.members().get(i);
                if (!isOmitted(member.value())) {
                    ((ObjectNode) level.target).set(member.name(), open(member.value(), stack));
                }
            } else {
                JsonArray array = (JsonArray) level.source;
                if (i == array.size()) {
                    stack.pop();
                } else if (!isOmitted(array.get(i))) {
                    ((ArrayNode) level.target).add(open(array.get(i), stack));
                }
            }
        }
        return root;
    }

    /**
     * Converts a value to a typed object.
     *
     * @param <T> the target type
     * @param value the value
     * @param type the target type
     * @return the object; null if the value itself is left out
     * @throws JsonProcessingException if the value does not fit the type
     * @throws NumberFormatException if a number's exponent is too large for {@code BigDecimal}
     */
    public <T> T bind(JsonValue value, Class<T> type) throws JsonProcessingException {
        JsonNode node = toNode(value);
        return node.isMissingNode() ? null : mapper.treeToValue(node, type);
    }

    /**
     * Converts a value to a typed object of a generic type.
     *
     * @param <T> the target type
     * @param value the value
     * @param type the target type
     * @return the object; null if the value itself is left out
     * @throws JsonProcessingException if the value does not fit the type
     * @throws NumberFormatException if a number's exponent is too large for {@code BigDecimal}
     */
    public <T> T bind(JsonValue value, TypeReference<T> type) throws JsonProcessingException {
        JsonNode node = toNode(value);
        return node.isMissingNode() ? null : mapper.treeToValue(node, type);
    }

    private boolean isOmitted(JsonValue value) {
        return omitIncomplete
                && !value.isComplete()
                && !(value instanceof JsonObject)
                && !(value instanceof JsonArray);
    }

    /** Converts a scalar, or creates an empty container, which is pushed to be filled. */
    private static JsonNode open(JsonValue value, Deque<Level> stack) {
        JsonNodeFactory nodes = JsonNodeFactory.instance;
        if (value instanceof JsonObject || value instanceof JsonArray) {
            JsonNode target = value instanceof JsonObject ? nodes.objectNode() : nodes.arrayNode();
            stack.push(new Level(value, target));
            return target;
        }
        if (value instanceof JsonString string) {
            return nodes.textNode(string.value());
        }
        if (value instanceof JsonNumber number) {
            return number(number, nodes);
        }
        return value instanceof JsonBoolean bool
                ? nodes.booleanNode(bool.value())
                : nodes.nullNode();
    }

    private static JsonNode number(JsonNumber number, JsonNodeFactory nodes) {
        if (!number.isInteger()) {
            BigDecimal decimal = number.toBigDecimal();
            // BigDecimal has no negative zero. Not nodes.numberNode(), which may strip zeros.
            return decimal.signum() == 0 && number.text().startsWith("-")
                    ? nodes.numberNode(-0.0)
                    : DecimalNode.valueOf(decimal);
        }
        BigInteger integer = new BigInteger(number.text());
        if (integer.bitLength() < Integer.SIZE) {
            return nodes.numberNode(integer.intValue());
        }
        return integer.bitLength() < Long.SIZE
                ? nodes.numberNode(integer.longValue())
                : nodes.numberNode(integer);
    }

    /** A container that is being filled, and the index of its next child. */
    private static final class Level {
        final JsonValue source;
        final JsonNode target;
        int next;

        Level(JsonValue source, JsonNode target) {
            this.source = source;
            this.target = target;
        }
    }
}
