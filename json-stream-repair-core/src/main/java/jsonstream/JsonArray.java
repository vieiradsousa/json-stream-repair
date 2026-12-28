package jsonstream;

import java.util.List;

/** A JSON array. */
public final class JsonArray extends JsonValue {
    private final List<JsonValue> values;

    JsonArray(List<JsonValue> values, boolean complete) {
        super(complete);
        this.values = values;
    }

    /**
     * Returns the elements.
     *
     * @return an unmodifiable list with constant-time access
     */
    public List<JsonValue> values() {
        return values;
    }

    /**
     * Returns one element.
     *
     * @param index a zero-based index
     * @return the element
     * @throws IndexOutOfBoundsException if there is no such element
     */
    public JsonValue get(int index) {
        return values.get(index);
    }

    /**
     * Returns the number of elements.
     *
     * @return the size
     */
    public int size() {
        return values.size();
    }
}
