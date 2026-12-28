package jsonstream;

/** Repairs whole documents. A thin layer over {@link JsonStreamParser}: feed once, then finish. */
public final class JsonRepair {
    private JsonRepair() {}

    /**
     * Repairs a document with the default options, which fail if there are signs that data
     * would be lost or guessed.
     *
     * <p>This discards the log of repairs. Use {@link #parse(CharSequence)} to get it.
     *
     * @param text the text to repair
     * @return the text itself, character for character, if it is valid JSON; otherwise the repaired
     *     document in compact form
     * @throws JsonRepairException if the text holds no JSON value, exceeds a limit, or needs a
     *     repair that is not {@linkplain RepairKind#isLossless() lossless}
     */
    public static String repair(String text) {
        RepairResult result = parse(text, RepairOptions.defaults());
        return result.wasValid() ? text : result.value().toJson();
    }

    /**
     * Parses a document with the default options, repairing it where needed.
     *
     * @param text the text to parse
     * @return the value and the repairs
     * @throws JsonRepairException if the text holds no JSON value, exceeds a limit, or needs a
     *     repair that is not {@linkplain RepairKind#isLossless() lossless}
     */
    public static RepairResult parse(CharSequence text) {
        return parse(text, RepairOptions.defaults());
    }

    /**
     * Parses a document, repairing it where needed and allowed.
     *
     * @param text the text to parse
     * @param options what to allow
     * @return the value and the repairs
     * @throws JsonRepairException if the text holds no JSON value, exceeds a limit, or needs a
     *     repair that is not allowed
     */
    public static RepairResult parse(CharSequence text, RepairOptions options) {
        return new JsonStreamParser(options).feed(text).finish();
    }
}
