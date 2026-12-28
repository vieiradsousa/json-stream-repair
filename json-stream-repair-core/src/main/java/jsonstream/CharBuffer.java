package jsonstream;

import java.util.Arrays;

/** An append-only character buffer whose prefix can be shared with a growing {@link JsonString}. */
final class CharBuffer {
    private char[] chars = new char[32];
    private int length;
    private boolean shared;

    void append(char c) {
        if (length == chars.length) {
            chars = Arrays.copyOf(chars, length * 2);
            shared = false;
        }
        chars[length++] = c;
    }

    int length() {
        return length;
    }

    char charAt(int index) {
        return chars[index];
    }

    String substring(int start, int end) {
        return new String(chars, start, end - start);
    }

    @Override
    public String toString() {
        return substring(0, length);
    }

    /** Returns the current text as a string, in constant time. */
    JsonString share(boolean complete) {
        shared = true;
        return new JsonString(chars, complete ? length : lengthWithoutHalfPair(), complete);
    }

    /** The length, less a final high surrogate whose partner may still come. */
    int lengthWithoutHalfPair() {
        return length > 0 && Character.isHighSurrogate(chars[length - 1]) ? length - 1 : length;
    }

    void clear() {
        // A huge array is dropped as well, so that one long string does not pin its memory.
        if (shared || chars.length > 8192) {
            chars = new char[32];
            shared = false;
        }
        length = 0;
    }
}
