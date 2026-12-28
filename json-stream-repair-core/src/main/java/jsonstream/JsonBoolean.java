package jsonstream;

/** A JSON {@code true} or {@code false}. */
public final class JsonBoolean extends JsonValue {
    private final boolean value;

    JsonBoolean(boolean value, boolean complete) {
        super(complete);
        this.value = value;
    }

    /**
     * Returns the value.
     *
     * @return the value
     */
    public boolean value() {
        return value;
    }
}
