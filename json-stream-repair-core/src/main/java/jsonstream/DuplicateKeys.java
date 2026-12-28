package jsonstream;

/** What to do when an object repeats a key. RFC 8259 allows this, so it is not a repair. */
public enum DuplicateKeys {
    /** Keep every member in input order; {@link JsonObject#get(String)} returns the last one. */
    KEEP,
    /** Throw a {@link JsonRepairException}. */
    REJECT
}
