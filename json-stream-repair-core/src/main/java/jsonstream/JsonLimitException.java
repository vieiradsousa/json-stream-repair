package jsonstream;

/** Thrown when input exceeds one of the limits in {@link RepairOptions}. */
public final class JsonLimitException extends JsonRepairException {
    private static final long serialVersionUID = 1L;

    JsonLimitException(String limit, long max, long offset) {
        super("Input exceeds " + limit + " = " + max, offset);
    }
}
