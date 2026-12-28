package jsonstream;

/**
 * The kinds of deviation from RFC 8259 that can be repaired. Each can be allowed or disallowed on its
 * own.
 *
 * <p>The kinds fall into two groups. <em>Lossless</em> repairs show no sign of losing or guessing data;
 * {@link RepairOptions#defaults()} allows them. This is a heuristic: loose words outside the value count
 * as prose, and plain words in a comment as a comment, even if they were data once. <em>Lossy</em>
 * repairs discard data, choose between candidates or guess; only {@link RepairOptions#lenient()} allows
 * them all.
 */
public enum RepairKind {
    /** Lossless: prose before, between or after JSON values was skipped. */
    SURROUNDING_TEXT(true),
    /** Lossless: a Markdown code fence ({@code ```}) was skipped. */
    CODE_FENCE(true),
    /**
     * Lossless: a {@code //} or block comment was skipped. If it holds what looks like data,
     * {@link #DISCARDED_DATA} is logged as well.
     */
    COMMENT(true),
    /** Lossless: a byte order mark, or white space that JSON does not allow, was skipped. */
    NONSTANDARD_WHITESPACE(true),
    /** Lossless: a comma between two elements or members was inserted. */
    MISSING_COMMA(true),
    /** Lossless: a comma that separates nothing was skipped, except between array elements. */
    EXTRA_COMMA(true),
    /** Lossless: a colon was inserted between a key and its value, or put for {@code =}. */
    MISSING_COLON(true),
    /**
     * Lossless: an object or array without its own closing bracket was closed, because a bracket
     * further out closed. At the end of input, {@link #TRUNCATED_INPUT} is logged as well.
     */
    MISSING_BRACKET(true),
    /**
     * Lossless: single or typographic quotes were accepted as string delimiters, or the needless
     * backslash in {@code \'} was skipped.
     */
    QUOTE_STYLE(true),
    /** Lossless: a key without quotes that is a single word was accepted. */
    UNQUOTED_KEY(true),
    /** Lossless: a raw control character, such as a newline, inside a string was kept. */
    CONTROL_CHARACTER(true),
    /** Lossless: a literal such as {@code True}, {@code None} or {@code undefined} was translated. */
    NONSTANDARD_LITERAL(true),
    /** Lossless: a number such as {@code .5} or {@code 5.} was rewritten. */
    INVALID_NUMBER(true),
    /** Lossless: one superfluous closing bracket at the very end of the input was skipped. */
    EXTRA_BRACKET(true),

    /**
     * Lossy: the input ended, or its code fence was closed, inside a value. Members or elements may be
     * missing without any other trace.
     */
    TRUNCATED_INPUT(false),
    /** Lossy: the last string, number or member was, or may have been, cut off. */
    TRUNCATED_VALUE(false),
    /**
     * Lossy: something outside the value, or in a comment, looks like data that belongs to the value,
     * such as {@code , "b": 2} after its closing bracket, and was skipped.
     */
    DISCARDED_DATA(false),
    /** Lossy: a line from {@code #} on was skipped as a comment, but it may be text, like #1. */
    HASH_COMMENT(false),
    /**
     * Lossy: an escape sequence that JSON does not define was read as text. Other backslashes in the
     * same string were then probably not meant as escapes either, as in {@code C:\Users\new}.
     */
    INVALID_ESCAPE(false),
    /** Lossy: more than one top-level value was found; see {@link MultipleValues}. */
    EXTRA_VALUE(false),
    /** Lossy: a colon or bracket with no meaning at its position was skipped. */
    STRAY_CHARACTER(false),
    /** Lossy: a key without a value was given {@code null}, or an empty array position skipped. */
    MISSING_VALUE(false),
    /** Lossy: text without quotes was read as a string or, if not a single word, as a key. */
    UNQUOTED_STRING(false),
    /** Lossy: a quote was taken for text inside the string, not for its end. */
    UNESCAPED_QUOTE(false),
    /** Lossy: a string without closing quote was ended before what looks like the next key. */
    UNTERMINATED_STRING(false),
    /** Lossy: {@code NaN} or an infinity was replaced; see {@link NonFinite}. */
    NON_FINITE_NUMBER(false);

    private final boolean lossless;

    RepairKind(boolean lossless) {
        this.lossless = lossless;
    }

    /**
     * Returns whether this kind is classed as lossless.
     *
     * @return true if {@link RepairOptions#defaults()} allows it
     */
    public boolean isLossless() {
        return lossless;
    }
}
