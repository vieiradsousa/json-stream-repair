package jsonstream;

/** Thrown when input cannot, or may not, be repaired. */
public class JsonRepairException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** Offset at which the problem was found. */
    private final long offset;

    JsonRepairException(String message, long offset) {
        super(message + " (at offset " + offset + ")");
        this.offset = offset;
    }

    /**
     * Returns where the problem was found.
     *
     * @return a zero-based offset in UTF-16 code units from the start of the stream
     */
    public long offset() {
        return offset;
    }
}
