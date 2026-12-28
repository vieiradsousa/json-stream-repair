package jsonstream;

/** A JSON string, decoded. */
public final class JsonString extends JsonValue {
    /** Set for strings in snapshots only. Shared with the parser, which never rewrites this prefix. */
    private final char[] chars;

    private final int length;
    private String value;

    JsonString(String value, boolean complete) {
        super(complete);
        this.chars = null;
        this.length = value.length();
        this.value = value;
    }

    JsonString(char[] chars, int length, boolean complete) {
        super(complete);
        this.chars = chars;
        this.length = length;
    }

    /**
     * Returns the text. For a string that was still growing when the snapshot was taken, the first
     * call copies it, which takes time proportional to its length.
     *
     * @return the decoded text; it may contain lone surrogates if the input did
     */
    public String value() {
        String v = value;
        if (v == null) {
            v = new String(chars, 0, length);
            value = v;
        }
        return v;
    }

    /**
     * Returns the length without copying the text.
     *
     * @return the number of UTF-16 code units
     */
    public int length() {
        return length;
    }
}
