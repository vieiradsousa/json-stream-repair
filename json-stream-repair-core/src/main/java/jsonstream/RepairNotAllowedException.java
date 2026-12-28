package jsonstream;

/** Thrown when input needs a repair of a kind that {@link RepairOptions} disallows. */
public final class RepairNotAllowedException extends JsonRepairException {
    private static final long serialVersionUID = 1L;

    /** The repair that was needed. */
    private final RepairKind kind;

    RepairNotAllowedException(RepairKind kind, String message, long offset) {
        super("Repair " + kind + " is not allowed: " + message, offset);
        this.kind = kind;
    }

    /**
     * Returns the kind of repair that was needed.
     *
     * @return the disallowed kind
     */
    public RepairKind kind() {
        return kind;
    }
}
