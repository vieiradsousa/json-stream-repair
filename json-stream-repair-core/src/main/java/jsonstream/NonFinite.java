package jsonstream;

/**
 * What replaces {@code NaN}, {@code Infinity} and {@code -Infinity}, which JSON cannot express,
 * provided that {@link RepairKind#NON_FINITE_NUMBER} is allowed. By default it is not.
 */
public enum NonFinite {
    /** Replace with {@code null}. */
    NULL,
    /** Replace with one of the strings {@code "NaN"}, {@code "Infinity"}, {@code "-Infinity"}. */
    STRING
}
