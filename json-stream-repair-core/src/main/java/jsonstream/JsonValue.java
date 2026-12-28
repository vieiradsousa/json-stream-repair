package jsonstream;

/**
 * An immutable JSON value, safe to share between threads.
 *
 * <p>Two values are equal if they have the same structure, the same strings, the same number text,
 * the same member order and the same completeness throughout. Hence {@code 1.0} differs from
 * {@code 1.00}, and a half-received string differs from the finished one.
 *
 * <p>No operation here recurses, so deep values cannot overflow the stack.
 */
public abstract sealed class JsonValue
        permits JsonObject, JsonArray, JsonString, JsonNumber, JsonBoolean, JsonNull {
    private final boolean complete;

    JsonValue(boolean complete) {
        this.complete = complete;
    }

    /**
     * Returns whether the input has shown the end of this value.
     *
     * <p>In a snapshot, {@code false} means that the value may still grow or change. In a finished
     * result, it means that the input ended before the value did. A container is incomplete until
     * its closing bracket arrives, even if everything in it so far is complete.
     *
     * @return true if more input cannot change this value
     */
    public final boolean isComplete() {
        return complete;
    }

    /**
     * Writes this value as compact, valid JSON. Completeness is not represented. Lone surrogates are
     * escaped, so the text can be encoded as UTF-8 without loss.
     *
     * @return the JSON text
     */
    public final String toJson() {
        return Trees.write(this);
    }

    /**
     * Same as {@link #toJson()}.
     *
     * @return the JSON text
     */
    @Override
    public final String toString() {
        return toJson();
    }

    @Override
    public final boolean equals(Object other) {
        return other instanceof JsonValue value && Trees.equal(this, value);
    }

    @Override
    public final int hashCode() {
        return Trees.hash(this);
    }
}
