package jsonstream;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Parses JSON as it arrives, repairing it where needed.
 *
 * <p>Call {@link #feed} for each chunk, {@link #snapshot} whenever the value so far is of interest,
 * and {@link #finish} once at the end. How the input is split into chunks never affects the result.
 *
 * <p>The parser is a state machine that handles one character at a time and keeps open containers on
 * a heap-allocated stack. Feeding takes amortised linear time. A snapshot takes time proportional to
 * the number of containers open at that moment, not to the size of the document, because it shares
 * finished parts and the text of growing strings with the parser.
 *
 * <p>A repair that the options do not allow makes {@code feed} or {@code finish} throw. Until
 * {@code finish} returns, the input has not been accepted, even if a snapshot is complete: later text
 * may still show that the value was only one of several, or that its closing bracket came too early.
 *
 * <p>If a method throws a {@link JsonRepairException}, the parser cannot be used any more. Not
 * thread-safe, but the values it returns are.
 */
public final class JsonStreamParser {
    /** What the next character means. T_ states are outside, C_ states inside any container. */
    private enum State {
        /** Before a top-level value; scalars are recognised. */
        T_START,
        /** In a top-level word that may turn out to be a scalar. */
        T_WORD,
        /** After a top-level scalar that shares its line with nothing else so far. */
        T_AFTER_SCALAR,
        /** In prose. */
        T_PROSE,
        /** In prose, after a bracket that may start a value. */
        T_CANDIDATE,
        /** In a run of backticks. */
        T_TICKS,
        /** After the backticks that open a fence, before the end of the line. */
        T_FENCE_INFO,
        /** The result is settled; the rest is ignored. */
        T_IGNORE,
        /** In an array, before an element or the end. */
        C_ELEMENT,
        /** In an object, before a key or the end. */
        C_KEY,
        /** After a key. */
        C_COLON,
        /** After an equals sign that stands for a colon; {@code >} may follow. */
        C_EQUALS,
        /** After a colon. */
        C_VALUE,
        /** After an element or member. */
        C_AFTER,
        /** In a run of backticks between tokens, which may close the fence. */
        C_TICKS,
        /** In a token without quotes. */
        BARE,
        /** After white space that follows an unquoted number or literal. */
        BARE_GAP,
        STRING,
        STRING_ESCAPE,
        STRING_UNICODE,
        /** After a quote that may have closed the string. */
        STRING_QUOTE,
        SLASH,
        LINE_COMMENT,
        BLOCK_COMMENT,
        BLOCK_COMMENT_STAR
    }

    /** An open container. */
    private static final class Frame {
        final GrowingList<JsonValue> elements;
        final GrowingList<JsonObject.Member> members;
        Set<String> names;
        /** The key whose value is awaited, or null. */
        String key;

        Frame(boolean object) {
            this.elements = object ? null : new GrowingList<>();
            this.members = object ? new GrowingList<>() : null;
        }

        boolean isObject() {
            return members != null;
        }

        boolean isEmpty() {
            return (isObject() ? members.size() : elements.size()) == 0;
        }

        /** Returns the container, with a growing last child unless that is null. */
        JsonValue toValue(JsonValue child, boolean complete) {
            if (isObject()) {
                JsonObject.Member tail =
                        child == null ? null : new JsonObject.Member(key, child);
                return new JsonObject(members.view(tail), complete);
            }
            return new JsonArray(elements.view(child), complete);
        }
    }

    private final RepairOptions options;
    private final List<Repair> repairs = new ArrayList<>();
    private final Deque<Frame> stack = new ArrayDeque<>();
    private int openObjects;

    private State state = State.T_START;
    /** Offset of the character being handled. */
    private long offset;
    private boolean finished;
    private boolean failed;

    /** Finished top-level values: all of them for ARRAY, else the one to return. */
    private GrowingList<JsonValue> roots = new GrowingList<>();
    /** A top-level scalar that may yet turn out to be part of a sentence. */
    private JsonValue tentative;
    private boolean inFence;
    private boolean fenceHasLanguage;
    private int ticks;
    /** Where a run of backticks, a slash or a comment returns to. */
    private State resume;
    private long resumeOffset;

    /** Offset of a comma that nothing has followed yet, or -1. */
    private long pendingComma = -1;
    /** The same for a comma after a top-level value. */
    private long topComma = -1;
    /** Whether a word stood on the line, or in the fence, before the value. */
    private boolean proseBefore;
    /** Offset of a closing bracket after the value that nothing has followed yet, or -1. */
    private long extraBracket = -1;
    private boolean extraBracketSeen;
    /** Whether the comment was already logged as discarded data, and its last characters. */
    private boolean commentDiscarded;
    private char commentLast;
    /** Whether an element could start here: at the start of the comment, or after a comma. */
    private boolean commentItem;
    /** Brackets that opened in the current prose and have not closed. */
    private final StringBuilder proseBrackets = new StringBuilder();
    /** Whether the prose, other than white space, ends in a quote, or in a quote and a comma. */
    private boolean proseQuote;
    private boolean proseQuoteComma;
    /** Whether the current prose was already logged as discarded data. */
    private boolean proseDiscarded;
    /** The first bracket that was taken for prose, or -1. */
    private long skippedBracket = -1;

    private long tokenOffset;
    private boolean tokenIsKey;
    /** Text of the current string, bare token, or candidate. */
    private final CharBuffer text = new CharBuffer();
    /** White space held back until the next character shows what it belongs to. */
    private final StringBuilder gap = new StringBuilder();
    private int numberState;
    private int numberLength;

    private char openingQuote;
    /** The quote that may have closed the string, and where it was. */
    private char closingQuote;
    private long quoteOffset;
    private boolean gapHasNewline;
    private final StringBuilder unicode = new StringBuilder(4);
    /** End of the value and start of the key, if an inner quote in fact opened the next key. */
    private int splitValueEnd;
    private int splitKeyStart;
    private boolean splitAtComma;

    /** Creates a parser with the default options. */
    public JsonStreamParser() {
        this(RepairOptions.defaults());
    }

    /**
     * Creates a parser.
     *
     * @param options what to allow
     */
    public JsonStreamParser(RepairOptions options) {
        this.options = Objects.requireNonNull(options, "options");
    }

    /**
     * Handles the next part of the input.
     *
     * @param chunk any number of characters; may split escapes and surrogate pairs
     * @return this parser
     * @throws JsonRepairException if the input exceeds a limit, needs a repair that is not allowed,
     *     or repeats a key although that is rejected
     * @throws IllegalStateException if the parser has finished or failed
     */
    public JsonStreamParser feed(CharSequence chunk) {
        requireUsable();
        Objects.requireNonNull(chunk, "chunk");
        failed = true; // until the whole chunk has been handled
        for (int i = 0; i < chunk.length(); i++) {
            if (offset >= options.maxTotalLength()) {
                throw new JsonLimitException("maxTotalLength", options.maxTotalLength(), offset);
            }
            step(chunk.charAt(i));
            offset++;
        }
        failed = false;
        return this;
    }

    /**
     * Returns the value so far. Later calls to {@link #feed} do not change it.
     *
     * <ul>
     *   <li>A member appears once its value has begun.
     *   <li>A growing string is shown without an unfinished escape or surrogate pair at its end.
     *   <li>A growing number is shown up to its longest prefix that is a valid number.
     *   <li>Other growing tokens without quotes are left out, as their type is not known yet.
     * </ul>
     *
     * <p>Growing values may change in type or shrink if a later character shows that the input is
     * malformed. Complete ones stay as they are.
     *
     * @return the value, or empty if none has begun
     * @throws IllegalStateException if the parser has finished or failed
     */
    public Optional<JsonValue> snapshot() {
        requireUsable();
        if (options.multipleValues() == MultipleValues.FIRST && roots.size() > 0) {
            return Optional.of(roots.view(null).get(0));
        }
        JsonValue value = growingToken();
        for (Frame frame : stack) {
            value = frame.toValue(value, false);
        }
        List<JsonValue> all = roots.view(value);
        if (all.isEmpty()) {
            return Optional.empty();
        }
        if (all.size() > 1 && options.multipleValues() == MultipleValues.ARRAY) {
            return Optional.of(new JsonArray(all, false));
        }
        return Optional.of(all.get(all.size() - 1));
    }

    /**
     * Ends the input and returns the result. Anything still open is closed.
     *
     * @return the value and all repairs
     * @throws JsonRepairException if the input holds no JSON value, or needs a repair that is not
     *     allowed
     * @throws IllegalStateException if the parser has finished or failed
     */
    public RepairResult finish() {
        requireUsable();
        failed = true;
        if (!stack.isEmpty() || state == State.STRING || state == State.STRING_ESCAPE
                || state == State.STRING_UNICODE) {
            log(RepairKind.TRUNCATED_INPUT, offset, "The input ended inside the value");
        }
        finishToken();
        skipTopComma();
        while (!stack.isEmpty()) {
            Frame frame = stack.peek();
            if (frame.key != null) {
                log(RepairKind.TRUNCATED_VALUE, offset, "Dropped key whose value never came");
                frame.key = null;
            }
            closeUnclosed(false);
        }
        List<JsonValue> all = roots.view(null);
        if (all.isEmpty()) {
            throw new JsonRepairException(skippedBracket < 0
                    ? "No JSON value found"
                    : "No JSON value found; the bracket at offset " + skippedBracket
                            + " was taken for prose, as is a short number in brackets, like [1],"
                            + " that has text before it", offset);
        }
        JsonValue last = all.get(all.size() - 1);
        JsonValue value = all.size() > 1 ? new JsonArray(all, last.isComplete()) : last;
        failed = false;
        finished = true;
        return new RepairResult(value, repairs);
    }

    /**
     * Returns the repairs made so far. Copies the log, so the time taken is proportional to it.
     *
     * @return an unmodifiable list, in the order in which the repairs were decided
     */
    public List<Repair> repairs() {
        return List.copyOf(repairs);
    }

    private void requireUsable() {
        if (failed) {
            throw new IllegalStateException("The parser has failed");
        }
        if (finished) {
            throw new IllegalStateException("The parser has finished");
        }
    }

    private boolean allows(RepairKind kind) {
        return !options.disallowed().contains(kind);
    }

    private void log(RepairKind kind, long at, String message) {
        if (!allows(kind)) {
            throw new RepairNotAllowedException(kind, message, at);
        }
        if (repairs.size() >= options.maxRepairs()) {
            throw new JsonLimitException("maxRepairs", options.maxRepairs(), at);
        }
        repairs.add(new Repair(kind, at, message));
    }

    private void step(char c) {
        switch (state) {
            case T_START -> topStart(c);
            case T_WORD -> topWord(c);
            case T_AFTER_SCALAR -> topAfterScalar(c);
            case T_PROSE -> topProse(c);
            case T_CANDIDATE -> topCandidate(c);
            case T_TICKS -> topTicks(c);
            case T_FENCE_INFO -> topFenceInfo(c);
            case T_IGNORE -> { }
            case C_ELEMENT, C_KEY, C_COLON, C_VALUE, C_AFTER -> between(c);
            case C_EQUALS -> {
                state = State.C_VALUE;
                if (c != '>') {
                    step(c);
                }
            }
            case C_TICKS -> ticksInContainer(c);
            case BARE -> bare(c);
            case BARE_GAP -> bareGap(c);
            case STRING -> string(c);
            case STRING_ESCAPE -> escape(c);
            case STRING_UNICODE -> unicode(c);
            case STRING_QUOTE -> afterQuote(c);
            case SLASH -> slash(c);
            case LINE_COMMENT -> {
                comment(c);
                if (c == '\n') {
                    state = resume;
                    step(c);
                }
            }
            case BLOCK_COMMENT, BLOCK_COMMENT_STAR -> {
                comment(c);
                if (state == State.BLOCK_COMMENT_STAR && c == '/') {
                    state = resume;
                } else {
                    state = c == '*' ? State.BLOCK_COMMENT_STAR : State.BLOCK_COMMENT;
                }
            }
        }
    }

    /** Handles held-back characters again, the first of which was at {@code from}. */
    private void replay(CharSequence chars, long from) {
        long current = offset;
        for (int i = 0; i < chars.length(); i++) {
            offset = from + i;
            step(chars.charAt(i));
        }
        offset = current;
    }

    // ---------------------------------------------------------------- outside any container

    private void topStart(char c) {
        if (isSpace(c) || skipOddSpace(c)) {
            return;
        }
        if (c != '`') {
            rejectExtraBracket();
        }
        tokenOffset = offset;
        if (c == '{' || c == '[') {
            openTopLevel(c);
        } else if (c == '"' && topComma < 0) {
            startString(c, false);
        } else if (c == ',' && roots.size() > 0 && topComma < 0) {
            topComma = offset;
        } else if ((c == '}' || c == ']') && roots.size() > 0) {
            extraBracket = offset;
            if (topComma >= 0 || extraBracketSeen || proseBefore) {
                skipTopComma();
                rejectExtraBracket();
            }
            extraBracketSeen = true;
        } else if (c == '/') {
            startSlash();
        } else if (c == '`') {
            startTicks(State.T_TICKS);
        } else if (topComma < 0 && (c == '-' || Character.isLetterOrDigit(c))) {
            startBareText();
            state = State.T_WORD;
            topWord(c);
        } else {
            startProse(offset);
            step(c);
        }
    }

    /** Something follows the superfluous bracket, so that bracket may have been misplaced. */
    private void rejectExtraBracket() {
        if (extraBracket >= 0) {
            log(RepairKind.STRAY_CHARACTER, extraBracket, "Skipped bracket after the value");
            extraBracket = -1;
        }
    }

    /** Logs a comma after a top-level value that no data followed. */
    private void skipTopComma() {
        if (topComma >= 0) {
            log(RepairKind.EXTRA_COMMA, topComma, "Skipped comma after the value");
            topComma = -1;
        }
    }

    private void openTopLevel(char c) {
        skipTopComma();
        if (roots.size() > 0) {
            logExtraValue(offset);
        }
        if (state != State.T_IGNORE) {
            open(c);
        }
    }

    private void logExtraValue(long at) {
        log(RepairKind.EXTRA_VALUE, at, "Found another top-level value");
        if (options.multipleValues() == MultipleValues.FIRST) {
            state = State.T_IGNORE;
        }
    }

    /** Starts prose, or logs it as lost data if a comma joins it to the value before. */
    private void startProse(long at) {
        tentative = null;
        state = State.T_PROSE;
        proseBrackets.setLength(0);
        proseQuote = false;
        proseQuoteComma = false;
        proseDiscarded = false;
        proseBefore = true;
        if (topComma >= 0) {
            discard(topComma);
            topComma = -1;
        } else {
            log(RepairKind.SURROUNDING_TEXT, at, "Skipped text around the JSON value");
        }
    }

    private void discard(long at) {
        if (!proseDiscarded) {
            proseDiscarded = true;
            log(RepairKind.DISCARDED_DATA, at, "Skipped what looks like data outside the value");
        }
    }

    /** A top-level scalar turned out not to be alone on its line. */
    private void scalarToProse(char c) {
        boolean value = tentative != null;
        String string = tentative instanceof JsonString t ? t.value() : null;
        startProse(tokenOffset);
        // Prose may well start with "3 results", but not with 3, or with 3 {. A string that holds a
        // bracket was probably meant to end elsewhere.
        if (value && ("{[,\"`".indexOf(c) >= 0 || Scalars.isDigit(c))
                || string != null
                        && (c == ':' || string.indexOf('{') >= 0 || string.indexOf('[') >= 0)) {
            discard(tokenOffset);
        }
        step(c);
    }

    private void topWord(char c) {
        if (c == '\n' || c == '`' && inFence) {
            if (isTopLevelScalar()) {
                tentative = bareScalar(text.toString(), true);
                commitScalar();
            } else {
                startProse(tokenOffset);
            }
            step(c);
        } else if (isSpace(c)) {
            if (isTopLevelScalar()) {
                tentative = bareScalar(text.toString(), true);
                state = State.T_AFTER_SCALAR;
            } else {
                startProse(tokenOffset);
            }
        } else if ("{[}],\"`".indexOf(c) >= 0) {
            tentative = isTopLevelScalar() ? bareScalar(text.toString(), true) : null;
            scalarToProse(c);
        } else {
            appendBare(c);
            if (numberState == Scalars.BAD && text.length() > "-Infinity".length()) {
                startProse(tokenOffset);
            }
        }
    }

    private boolean isTopLevelScalar() {
        return Scalars.accepts(numberState)
                || numberState == Scalars.BAD && Scalars.literal(text.toString()) != null;
    }

    private void topAfterScalar(char c) {
        if (c == '\n' || c == '`' && inFence || c == '/') {
            commitScalar();
            step(c);
        } else if (!isSpace(c) && !skipOddSpace(c)) {
            scalarToProse(c);
        }
    }

    private void commitScalar() {
        JsonValue value = tentative;
        tentative = null;
        state = State.T_START;
        if (roots.size() > 0) {
            logExtraValue(tokenOffset);
        }
        if (state != State.T_IGNORE) {
            addRoot(value);
        }
    }

    private void addRoot(JsonValue value) {
        if (options.multipleValues() != MultipleValues.ARRAY) {
            roots = new GrowingList<>();
        }
        roots.add(value);
        state = State.T_START;
    }

    private void topProse(char c) {
        if (isSpace(c)) {
            return;
        }
        boolean afterQuote = proseQuote;
        proseQuote = isQuote(c);
        boolean afterQuoteComma = proseQuoteComma;
        proseQuoteComma = afterQuote && c == ',' || afterQuoteComma && (c == '{' || c == '[');
        int open = proseBrackets.length();
        if (c == '}' || c == ']') {
            boolean matches = open > 0 && proseBrackets.charAt(open - 1) == (c == '}' ? '{' : '[');
            if (matches) {
                proseBrackets.setLength(open - 1);
            } else if (open > 0 || roots.size() > 0) {
                discard(offset);
            }
        } else if (c == ':' && (afterQuote || open > 0 && proseBrackets.charAt(open - 1) == '{')
                || c == '"' && open > 0) {
            // A key, or a string in brackets, looks like data that a misplaced bracket has shut out.
            discard(offset);
        } else if (c == '{' || c == '[') {
            if (c == '{' && afterQuote && roots.size() > 0) {
                discard(offset); // "b" {2} after the value
            }
            tokenOffset = offset;
            text.clear();
            text.append(c);
            gap.setLength(0);
            state = State.T_CANDIDATE;
        } else if (c == '`') {
            startTicks(State.T_TICKS);
        }
    }

    /**
     * Decides whether a bracket in prose starts a value, from the first token after it. {@code text}
     * holds everything since the bracket and {@code gap} the first word.
     */
    private void topCandidate(char c) {
        boolean object = text.charAt(0) == '{';
        boolean wordChar = Character.isLetterOrDigit(c) || "_-+.$".indexOf(c) >= 0;
        boolean afterWord = gap.length() > 0 && isSpace(text.charAt(text.length() - 1));
        if (isSpace(c)) {
            text.append(c);
            return;
        }
        if (wordChar && !afterWord) {
            text.append(c);
            gap.append(c);
            return;
        }
        boolean accept;
        if (gap.length() == 0) {
            accept = isQuote(c)
                    || (object
                            ? c == '}' || c == '/'
                            : c == '{' || c == '[' || c == ']' && text.length() == 1);
        } else if (object) {
            accept = c == ':';
        } else {
            String word = gap.toString();
            // "[1]" in prose is more likely a citation than an array.
            boolean citation = word.length() <= 3 && word.chars().allMatch(Character::isDigit);
            accept = (Scalars.isNumber(word) || Scalars.literal(word) != null)
                    && (c == ',' || c == ']' && !citation);
        }
        if (accept) {
            if (proseBrackets.length() > 0 || proseQuoteComma) {
                // The value is inside something that could not be read, or follows a string.
                discard(tokenOffset);
            }
            String held = text.toString();
            state = State.T_START;
            replay(held, tokenOffset);
        } else {
            state = State.T_PROSE;
            proseQuoteComma = false;
            proseBrackets.append(object ? '{' : '[');
            if (skippedBracket < 0) {
                skippedBracket = tokenOffset;
            }
        }
        step(c);
    }

    private void startTicks(State ticksState) {
        ticks = 1;
        resume = state;
        resumeOffset = offset;
        state = ticksState;
    }

    private void topTicks(char c) {
        if (c == '`') {
            ticks++;
            return;
        }
        endTopTicks();
        step(c);
    }

    private void endTopTicks() {
        if (ticks >= 3) {
            if (!inFence) {
                rejectExtraBracket();
                proseBefore = false;
            }
            toggleFence();
            return;
        }
        rejectExtraBracket();
        if (resume == State.T_PROSE) {
            state = State.T_PROSE;
        } else {
            startProse(resumeOffset);
        }
    }

    private void toggleFence() {
        if (inFence) {
            skipTopComma();
        }
        log(RepairKind.CODE_FENCE, resumeOffset, "Skipped code fence");
        inFence = !inFence;
        fenceHasLanguage = false;
        state = inFence ? State.T_FENCE_INFO : State.T_START;
    }

    private void topFenceInfo(char c) {
        // The language is one word that starts with a letter; anything else belongs to the content.
        boolean word = Character.isLetter(c)
                || fenceHasLanguage && (Character.isDigit(c) || "+-_.".indexOf(c) >= 0);
        if (word) {
            fenceHasLanguage = true;
        } else {
            state = State.T_START;
            step(c);
        }
    }

    // ---------------------------------------------------------------- between tokens

    private void between(char c) {
        if (isSpace(c) || skipOddSpace(c)) {
            return;
        }
        if (c == '/') {
            startSlash();
        } else if (c == '#' && state != State.C_VALUE) {
            log(RepairKind.HASH_COMMENT, offset, "Skipped the line from # on");
            resume = state;
            startComment(State.LINE_COMMENT);
        } else if (c == '`' && inFence) {
            startTicks(State.C_TICKS);
        } else {
            token(c);
        }
    }

    /** Handles a character that is neither white space nor the start of a comment. */
    private void token(char c) {
        if (c == '}' || c == ']') {
            closeBracket(c);
            return;
        }
        if (c == ':' && state != State.C_COLON) {
            log(RepairKind.STRAY_CHARACTER, offset, "Skipped stray colon");
            return;
        }
        switch (state) {
            case C_ELEMENT -> {
                if (c == ',') {
                    log(RepairKind.MISSING_VALUE, offset, "Skipped empty array position");
                    pendingComma = pendingComma < 0 ? -1 : offset;
                } else {
                    startValue(c);
                }
            }
            case C_KEY -> key(c);
            case C_COLON -> {
                if (c == ':') {
                    state = State.C_VALUE;
                } else if (c == '=') {
                    log(RepairKind.MISSING_COLON, offset, "Read equals sign as a colon");
                    state = State.C_EQUALS;
                } else if (c == ',') {
                    missingValue();
                    token(c);
                } else {
                    log(RepairKind.MISSING_COLON, offset, "Inserted missing colon");
                    state = State.C_VALUE;
                    startValue(c);
                }
            }
            case C_VALUE -> {
                if (c == ',') {
                    missingValue();
                    token(c);
                } else {
                    startValue(c);
                }
            }
            case C_AFTER -> {
                if (c == ',') {
                    pendingComma = offset;
                    expectNext();
                } else {
                    log(RepairKind.MISSING_COMMA, offset, "Inserted missing comma");
                    expectNext();
                    token(c);
                }
            }
            default -> throw new AssertionError(state);
        }
    }

    private void expectNext() {
        state = stack.element().isObject() ? State.C_KEY : State.C_ELEMENT;
    }

    private void missingValue() {
        log(RepairKind.MISSING_VALUE, offset, "Inserted null for missing value");
        add(new JsonNull(true));
    }

    private void key(char c) {
        if (c == ',') {
            log(RepairKind.EXTRA_COMMA, offset, "Skipped extra comma");
        } else if (isQuote(c)) {
            startString(c, true);
        } else if (c == '{' || c == '[') {
            Frame object = stack.pop();
            Frame parent = stack.peek();
            stack.push(object);
            if (c == '{' && !object.isEmpty() && parent != null && !parent.isObject()) {
                // [{"a": 1, {"b": 2}]: the first object was not closed.
                pendingComma = -1;
                closeUnclosed(true);
                expectNext();
                startValue(c);
            } else {
                log(RepairKind.STRAY_CHARACTER, offset, "Skipped bracket where a key belongs");
            }
        } else {
            startBare(c, true);
        }
    }

    private void closeBracket(char c) {
        boolean object = c == '}';
        if ((object ? openObjects : stack.size() - openObjects) == 0) {
            log(RepairKind.STRAY_CHARACTER, offset, "Skipped bracket that closes nothing");
            return;
        }
        if (state == State.C_COLON || state == State.C_VALUE) {
            missingValue();
        }
        if (pendingComma >= 0) {
            log(RepairKind.EXTRA_COMMA, pendingComma, "Skipped trailing comma");
            pendingComma = -1;
        }
        while (stack.element().isObject() != object) {
            closeUnclosed(true);
        }
        close(true);
    }

    private void closeUnclosed(boolean complete) {
        log(RepairKind.MISSING_BRACKET, offset,
                stack.element().isObject() ? "Closed object" : "Closed array");
        close(complete);
    }

    private void close(boolean complete) {
        Frame frame = stack.pop();
        if (frame.isObject()) {
            openObjects--;
        }
        add(frame.toValue(null, complete));
    }

    private void open(char c) {
        if (stack.size() >= options.maxDepth()) {
            throw new JsonLimitException("maxDepth", options.maxDepth(), offset);
        }
        boolean object = c == '{';
        stack.push(new Frame(object));
        if (object) {
            openObjects++;
        }
        state = object ? State.C_KEY : State.C_ELEMENT;
    }

    private void add(JsonValue value) {
        Frame frame = stack.peek();
        if (frame == null) {
            addRoot(value);
            return;
        }
        if (frame.isObject()) {
            frame.members.add(new JsonObject.Member(frame.key, value));
            frame.key = null;
        } else {
            frame.elements.add(value);
        }
        state = State.C_AFTER;
    }

    private void setKey(String key) {
        Frame frame = stack.element();
        if (options.duplicateKeys() == DuplicateKeys.REJECT) {
            if (frame.names == null) {
                frame.names = new HashSet<>();
            }
            if (!frame.names.add(key)) {
                throw new JsonRepairException("Duplicate key", tokenOffset);
            }
        }
        frame.key = key;
        state = State.C_COLON;
    }

    private void startValue(char c) {
        pendingComma = -1;
        if (c == '{' || c == '[') {
            open(c);
        } else if (isQuote(c)) {
            startString(c, false);
        } else {
            startBare(c, false);
        }
    }

    private void startSlash() {
        resume = state;
        resumeOffset = offset;
        state = State.SLASH;
    }

    private void slash(char c) {
        if (c == '/' || c == '*') {
            log(RepairKind.COMMENT, resumeOffset, "Skipped comment");
            startComment(c == '/' ? State.LINE_COMMENT : State.BLOCK_COMMENT);
            return;
        }
        endSlash();
        step(c);
    }

    private void startComment(State commentState) {
        state = commentState;
        commentDiscarded = false;
        commentLast = ' ';
        commentItem = true;
    }

    /**
     * Looks for signs that a comment is in fact data: a double quote, a single one that is no
     * apostrophe inside a word, a bracket, or a number at the start or after a comma. The last also
     * catches the division 10 // 3.
     */
    private void comment(char c) {
        boolean apostrophe = commentLast == '\'' || commentLast == '\u2019';
        if (!apostrophe && isQuote(c) && (c == '\'' || c == '\u2019')
                && Character.isLetter(commentLast)) {
            commentLast = c; // decided by the next character
            commentItem = false;
            return;
        }
        if (apostrophe && !Character.isLetter(c) || isQuote(c) || "{}[]".indexOf(c) >= 0
                || commentItem && (c == '-' || c == '+' || Scalars.isDigit(c))) {
            discardComment();
        }
        commentItem = c == ',' || commentItem && isSpace(c);
        commentLast = c;
    }

    private void discardComment() {
        if (!commentDiscarded) {
            commentDiscarded = true;
            log(RepairKind.DISCARDED_DATA, offset, "Skipped what looks like data in a comment");
        }
    }

    /** Handles a slash that did not start a comment. */
    private void endSlash() {
        state = resume;
        if (state == State.T_START) {
            startProse(resumeOffset);
        } else if (state == State.C_VALUE || state == State.C_ELEMENT) {
            long current = offset;
            offset = resumeOffset;
            startValue('/');
            offset = current;
        } else {
            log(RepairKind.STRAY_CHARACTER, resumeOffset, "Skipped stray slash");
        }
    }

    private void ticksInContainer(char c) {
        if (c != '`') {
            long current = offset;
            state = resume;
            offset = resumeOffset;
            token('`');
            replay("`".repeat(ticks - 1), resumeOffset + 1);
            offset = current;
            step(c);
        } else if (++ticks == 3) {
            closeAtFence();
        }
    }

    /** The fence ends although containers are open: the value was cut off. */
    private void closeAtFence() {
        log(RepairKind.TRUNCATED_INPUT, resumeOffset, "The code fence ended inside the value");
        while (!stack.isEmpty()) {
            Frame frame = stack.element();
            if (frame.key != null) {
                log(RepairKind.TRUNCATED_VALUE, resumeOffset, "Dropped key whose value never came");
                frame.key = null;
            }
            closeUnclosed(false);
        }
        pendingComma = -1;
        toggleFence();
    }

    // ---------------------------------------------------------------- tokens without quotes

    private void startBareText() {
        text.clear();
        gap.setLength(0);
        numberState = Scalars.START;
        numberLength = 0;
    }

    private void startBare(char c, boolean key) {
        pendingComma = -1;
        tokenOffset = offset;
        tokenIsKey = key;
        startBareText();
        state = State.BARE;
        appendBare(c);
    }

    private void appendBare(char c) {
        numberState = Scalars.next(numberState, c);
        if (numberState != Scalars.BAD && text.length() >= options.maxNumberLength()) {
            throw new JsonLimitException("maxNumberLength", options.maxNumberLength(), offset);
        }
        appendText(c);
        if (Scalars.accepts(numberState)) {
            numberLength = text.length();
        }
    }

    private void appendText(char c) {
        if (text.length() >= options.maxStringLength()) {
            throw new JsonLimitException("maxStringLength", options.maxStringLength(), offset);
        }
        text.append(c);
    }

    private void bare(char c) {
        if (c == ',' || c == '}' || c == ']' || c == '\n'
                || tokenIsKey && (c == ':' || c == '=' || c == '{' || c == '[')) {
            endBare();
            step(c);
        } else if (tokenIsKey) {
            appendBare(c);
        } else if (isSpace(c) || isOddSpace(c)) {
            if (bareIsScalar()) {
                state = State.BARE_GAP;
                bareGap(c);
            } else {
                appendBare(c);
            }
        } else if ((c == '{' || c == '[') && bareIsScalar()) {
            endBare();
            step(c);
        } else {
            appendBare(c);
        }
    }

    /** Whether the token so far is a number or literal. Cheap for long tokens. */
    private boolean bareIsScalar() {
        return Scalars.accepts(numberState)
                || text.length() <= "-Infinity".length()
                        && (Scalars.literal(text.toString()) != null
                                || Scalars.fixNumber(text.toString()) != null);
    }

    private void bareGap(char c) {
        if (c != '\n' && (isSpace(c) || isOddSpace(c))) {
            gap.append(c);
            return;
        }
        // In an array, 5 "x" is no more certain than 5 x or 1 234.
        if (c == '\n' || ",}]{[/#".indexOf(c) >= 0 || isQuote(c) && stack.element().isObject()
                || c == '`' && inFence) {
            String spaces = gap.toString();
            long from = offset - spaces.length();
            endBare();
            replay(spaces, from); // logs odd spaces
        } else {
            // 5 apples: the number was the start of unquoted text.
            for (int i = 0; i < gap.length(); i++) {
                appendBare(gap.charAt(i));
            }
            gap.setLength(0);
            state = State.BARE;
        }
        step(c);
    }

    private void endBare() {
        int end = text.length();
        while (end > 0 && (isSpace(text.charAt(end - 1)) || isOddSpace(text.charAt(end - 1)))) {
            end--;
        }
        String token = text.substring(0, end);
        if (tokenIsKey) {
            log(isWord(token) ? RepairKind.UNQUOTED_KEY : RepairKind.UNQUOTED_STRING, tokenOffset,
                    "Quoted key");
            setKey(withoutClosingQuote(token));
        } else {
            add(bareScalar(token, true));
        }
    }

    /** Converts a token without quotes, which becomes a string if it is nothing else. */
    private JsonValue bareScalar(String token, boolean complete) {
        if (token.length() == numberLength) {
            return new JsonNumber(token, complete);
        }
        Scalars.Literal literal = Scalars.literal(token);
        if (literal != null) {
            return literal(token, literal, complete);
        }
        // Only a short token can be a number here, so this does not get around maxNumberLength.
        String fixed = token.length() <= options.maxNumberLength() ? Scalars.fixNumber(token) : null;
        if (fixed != null) {
            log(RepairKind.INVALID_NUMBER, tokenOffset, "Rewrote number as valid JSON");
            return new JsonNumber(fixed, complete);
        }
        log(RepairKind.UNQUOTED_STRING, tokenOffset, "Quoted text");
        return new JsonString(withoutClosingQuote(token), complete);
    }

    private JsonValue literal(String token, Scalars.Literal literal, boolean complete) {
        String nonFinite = switch (literal) {
            case NAN -> "NaN";
            case INFINITY -> "Infinity";
            case NEGATIVE_INFINITY -> "-Infinity";
            default -> null;
        };
        if (nonFinite != null) {
            boolean asNull = options.nonFinite() == NonFinite.NULL;
            log(RepairKind.NON_FINITE_NUMBER, tokenOffset,
                    asNull ? "Replaced non-finite number by null" : "Quoted non-finite number");
            return asNull ? new JsonNull(complete) : new JsonString(nonFinite, complete);
        }
        if (!Scalars.isStandard(token)) {
            log(RepairKind.NONSTANDARD_LITERAL, tokenOffset, "Translated literal");
        }
        return literal == Scalars.Literal.NULL
                ? new JsonNull(complete)
                : new JsonBoolean(literal == Scalars.Literal.TRUE, complete);
    }

    private static boolean isWord(String token) {
        return token.chars().allMatch(
                c -> Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '$' || c == '.');
    }

    /** {@code name": 1} lacks only its opening quote. */
    private static String withoutClosingQuote(String token) {
        int last = token.length() - 1;
        return last > 0 && token.indexOf('"') == last ? token.substring(0, last) : token;
    }

    // ---------------------------------------------------------------- strings

    private void startString(char quote, boolean key) {
        pendingComma = -1;
        tokenOffset = offset;
        tokenIsKey = key;
        openingQuote = quote;
        splitKeyStart = -1;
        text.clear();
        gap.setLength(0);
        state = State.STRING;
        if (quote != '"') {
            log(RepairKind.QUOTE_STYLE, offset, "Replaced quotes by double quotes");
        }
    }

    private void string(char c) {
        if (c == '\\') {
            state = State.STRING_ESCAPE;
        } else if (closes(c)) {
            closingQuote = c;
            quoteOffset = offset;
            gapHasNewline = false;
            state = State.STRING_QUOTE;
            if (stack.isEmpty()) {
                tentative = new JsonString(text.toString(), true);
                state = State.T_AFTER_SCALAR;
            }
        } else {
            if (c < 0x20) {
                log(RepairKind.CONTROL_CHARACTER, offset, "Escaped raw control character");
            }
            appendText(c);
        }
    }

    private void escape(char c) {
        state = State.STRING;
        switch (c) {
            case '"', '\\', '/' -> appendText(c);
            case 'b' -> appendText('\b');
            case 'f' -> appendText('\f');
            case 'n' -> appendText('\n');
            case 'r' -> appendText('\r');
            case 't' -> appendText('\t');
            case 'u' -> {
                unicode.setLength(0);
                state = State.STRING_UNICODE;
            }
            case '\'' -> {
                log(RepairKind.QUOTE_STYLE, offset - 1, "Skipped backslash before a single quote");
                appendText(c);
            }
            default -> {
                log(RepairKind.INVALID_ESCAPE, offset - 1, "Read invalid escape as text");
                if (!isQuote(c) && c != '`' && c != '\n') {
                    appendText('\\');
                }
                appendText(c);
            }
        }
    }

    private void unicode(char c) {
        if (c < 0x80 && Character.digit(c, 16) >= 0) {
            unicode.append(c);
            if (unicode.length() == 4) {
                state = State.STRING;
                appendText((char) Integer.parseInt(unicode.toString(), 16));
            }
            return;
        }
        log(RepairKind.INVALID_ESCAPE, offset - 2 - unicode.length(), "Read invalid escape as text");
        appendText('\\');
        appendText('u');
        for (int i = 0; i < unicode.length(); i++) {
            appendText(unicode.charAt(i));
        }
        state = State.STRING;
        step(c);
    }

    private boolean closes(char c) {
        return switch (openingQuote) {
            case '"' -> c == '"';
            case '\'' -> c == '\'';
            case '\u2018', '\u2019' -> c == '\'' || c == '\u2018' || c == '\u2019';
            default -> c == '"' || c == '\u201c' || c == '\u201d' || c == '\u201e';
        };
    }

    /** Decides, from the next character, whether the last quote closed the string. */
    private void afterQuote(char c) {
        if (isSpace(c) || isOddSpace(c)) {
            gap.append(c);
            gapHasNewline |= c == '\n';
            return;
        }
        boolean inObject = stack.element().isObject();
        if (c == ':' && inObject && !tokenIsKey) {
            if (splitKeyStart >= 0) {
                splitAtKey();
                step(c);
                return;
            }
            innerQuote();
        } else if (c == ':' || c == ',' || c == '}' || c == ']' || gapHasNewline
                || c == '=' && tokenIsKey
                || gap.length() > 0 && startsTokenAfterString(c)) {
            endString();
        } else {
            innerQuote();
        }
        step(c);
    }

    private boolean startsTokenAfterString(char c) {
        return closes(c) || c == '"' || "{[/#".indexOf(c) >= 0
                || tokenIsKey && (isQuote(c) || c == '-' || Scalars.isDigit(c));
    }

    private void endString() {
        String value = text.toString();
        String spaces = gap.toString();
        if (tokenIsKey) {
            setKey(value);
        } else {
            add(new JsonString(value, true));
        }
        replay(spaces, quoteOffset + 1); // logs odd spaces
    }

    private void innerQuote() {
        log(RepairKind.UNESCAPED_QUOTE, quoteOffset, "Escaped quote inside string");
        if (!tokenIsKey && stack.element().isObject()) {
            markSplit();
        }
        appendText(closingQuote);
        String spaces = gap.toString();
        gap.setLength(0);
        state = State.STRING;
        replay(spaces, quoteOffset + 1);
    }

    /**
     * Remembers a quote that follows a comma or newline: if a colon follows the next quote, this one
     * opened a key and the string before it was never closed.
     */
    private void markSplit() {
        int end = text.length();
        boolean newline = false;
        while (end > 0 && isSpace(text.charAt(end - 1))) {
            newline |= text.charAt(--end) == '\n';
        }
        boolean comma = end > 0 && text.charAt(end - 1) == ',';
        if (comma || newline) {
            splitValueEnd = comma ? end - 1 : end;
            splitKeyStart = text.length() + 1;
            splitAtComma = comma;
        }
    }

    private void splitAtKey() {
        String value = text.substring(0, splitValueEnd);
        String key = text.substring(splitKeyStart, text.length());
        log(RepairKind.UNTERMINATED_STRING, tokenOffset, "Closed string before the next key");
        add(new JsonString(value, true));
        if (!splitAtComma) {
            log(RepairKind.MISSING_COMMA, quoteOffset, "Inserted missing comma");
        }
        String spaces = gap.toString();
        setKey(key);
        replay(spaces, quoteOffset + 1);
    }

    // ---------------------------------------------------------------- end of input and snapshots

    /** Ends whatever token the input stopped in. Afterwards only containers can be open. */
    private void finishToken() {
        switch (state) {
            case T_WORD -> {
                if (isTopLevelScalar()) {
                    tentative = bareScalar(text.toString(), true);
                    commitScalar();
                } else {
                    startProse(tokenOffset);
                }
            }
            case T_AFTER_SCALAR -> commitScalar();
            case T_PROSE -> {
                if (roots.size() > 0 && proseBrackets.length() > 0) {
                    discard(offset);
                }
            }
            case T_CANDIDATE -> {
                if (roots.size() > 0) {
                    discard(tokenOffset); // It may be another value, cut off.
                } else if (skippedBracket < 0) {
                    skippedBracket = tokenOffset;
                }
            }
            case T_TICKS -> endTopTicks();
            case C_TICKS -> {
                state = resume;
                log(RepairKind.STRAY_CHARACTER, resumeOffset, "Skipped stray backtick");
            }
            case SLASH -> {
                state = resume;
                log(RepairKind.STRAY_CHARACTER, resumeOffset, "Skipped stray slash");
            }
            case STRING, STRING_ESCAPE, STRING_UNICODE -> finishString();
            case STRING_QUOTE -> endString();
            case BARE, BARE_GAP -> finishBare();
            case BLOCK_COMMENT, BLOCK_COMMENT_STAR -> discardComment(); // It never ended.
            case LINE_COMMENT -> comment('\n');
            default -> { }
        }
        if (extraBracket >= 0) {
            log(RepairKind.EXTRA_BRACKET, extraBracket, "Skipped one closing bracket too many");
        }
    }

    private void finishString() {
        log(RepairKind.TRUNCATED_VALUE, tokenOffset,
                tokenIsKey ? "Dropped unfinished key" : "Closed string at end of input");
        if (tokenIsKey) {
            return;
        }
        JsonValue value = new JsonString(text.substring(0, text.lengthWithoutHalfPair()), false);
        if (stack.isEmpty()) {
            tentative = value;
            commitScalar();
        } else {
            add(value);
        }
    }

    private void finishBare() {
        if (tokenIsKey) {
            log(RepairKind.TRUNCATED_VALUE, tokenOffset, "Dropped unfinished key");
            return;
        }
        String token = text.toString().stripTrailing();
        boolean number = numberState != Scalars.BAD;
        if (number && numberLength == 0
                || Scalars.literal(token) == null && Scalars.isLiteralPrefix(token)) {
            log(RepairKind.TRUNCATED_VALUE, tokenOffset, "Dropped unfinished value");
            stack.element().key = null;
            return;
        }
        log(RepairKind.TRUNCATED_VALUE, tokenOffset, "The last value may be cut off");
        add(number
                ? new JsonNumber(text.substring(0, numberLength), false)
                : bareScalar(token, false));
        String spaces = gap.toString();
        replay(spaces, offset - spaces.length()); // logs odd spaces
    }

    /** Returns the token that is being read as far as it is known, or null. */
    private JsonValue growingToken() {
        return switch (state) {
            case STRING, STRING_ESCAPE, STRING_UNICODE -> tokenIsKey ? null : text.share(false);
            case STRING_QUOTE -> {
                if (tokenIsKey) {
                    yield null;
                }
                // Without this repair, the quote can only have closed the string.
                yield text.share(!allows(RepairKind.UNESCAPED_QUOTE));
            }
            case T_WORD, BARE, BARE_GAP -> tokenIsKey && state != State.T_WORD
                            || numberState == Scalars.BAD || numberLength == 0
                    ? null
                    : new JsonNumber(text.substring(0, numberLength), false);
            case T_AFTER_SCALAR -> growingScalar();
            default -> null;
        };
    }

    /** The tentative scalar, which is not complete while it may turn out to be prose. */
    private JsonValue growingScalar() {
        boolean complete = !allows(RepairKind.SURROUNDING_TEXT);
        if (tentative instanceof JsonString string) {
            return new JsonString(string.value(), complete);
        }
        if (tentative instanceof JsonNumber number) {
            return new JsonNumber(number.text(), complete);
        }
        if (tentative instanceof JsonBoolean bool) {
            return new JsonBoolean(bool.value(), complete);
        }
        return new JsonNull(complete);
    }

    // ---------------------------------------------------------------- characters

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\n' || c == '\r' || c == '\t';
    }

    /** White space that JSON does not allow between tokens, and the byte order mark. */
    private static boolean isOddSpace(char c) {
        return c == '\ufeff' || c == '\u000b' || c == '\f' || c == '\u0085'
                || c > 0x7f && (Character.isSpaceChar(c) || c == '\u200b');
    }

    private boolean skipOddSpace(char c) {
        if (!isOddSpace(c)) {
            return false;
        }
        log(RepairKind.NONSTANDARD_WHITESPACE, offset,
                "Skipped white space that JSON does not allow");
        return true;
    }

    private static boolean isQuote(char c) {
        return c == '"' || c == '\'' || c >= '\u2018' && c <= '\u2019'
                || c >= '\u201c' && c <= '\u201e';
    }
}
