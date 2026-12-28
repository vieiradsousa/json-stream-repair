package jsonstream;

import java.util.Objects;

/**
 * One repair that was made.
 *
 * @param kind what was repaired
 * @param offset zero-based offset, in UTF-16 code units from the start of the stream, of the
 *     character the repair is about
 * @param message a short English description; it never quotes the input
 */
public record Repair(RepairKind kind, long offset, String message) {
    /**
     * Checks that no component is null.
     *
     * @param kind what was repaired
     * @param offset where
     * @param message a short description
     */
    public Repair {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(message, "message");
    }
}
