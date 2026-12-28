package jsonstream;

/**
 * What to return when the input holds more than one top-level value, provided that
 * {@link RepairKind#EXTRA_VALUE} is allowed. By default it is not, and such input is rejected.
 */
public enum MultipleValues {
    /** Return the first value and ignore everything after the start of the second. */
    FIRST,
    /** Return the last value. */
    LAST,
    /** Return an array of all values. A single value is returned as it is, not wrapped. */
    ARRAY
}
