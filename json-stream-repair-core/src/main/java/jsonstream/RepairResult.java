package jsonstream;

import java.util.List;
import java.util.Objects;

/**
 * The outcome of a finished parse.
 *
 * @param value the value; parts of it that the end of input cut off report
 *     {@link JsonValue#isComplete()} {@code false}
 * @param repairs every repair, in the order in which it was decided; empty if and only if the
 *     input was valid JSON
 */
public record RepairResult(JsonValue value, List<Repair> repairs) {
    /**
     * Checks that no component is null and copies the list.
     *
     * @param value the value
     * @param repairs every repair
     */
    public RepairResult {
        Objects.requireNonNull(value, "value");
        repairs = List.copyOf(repairs);
    }

    /**
     * Returns whether the input was valid JSON as it stood.
     *
     * @return true if no repair was made
     */
    public boolean wasValid() {
        return repairs.isEmpty();
    }
}
