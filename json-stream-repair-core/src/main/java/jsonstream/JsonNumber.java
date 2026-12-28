package jsonstream;

import java.math.BigDecimal;

/** A JSON number, held as its exact text. */
public final class JsonNumber extends JsonValue {
    private final String text;

    JsonNumber(String text, boolean complete) {
        super(complete);
        this.text = text;
    }

    /**
     * Returns the number as written in the input.
     *
     * @return text that matches the number grammar of RFC 8259
     */
    public String text() {
        return text;
    }

    /**
     * Returns whether the text has neither a fraction nor an exponent.
     *
     * @return true for text such as {@code -12}, false for {@code 1.0} and {@code 1e2}
     */
    public boolean isInteger() {
        return text.indexOf('.') < 0 && text.indexOf('e') < 0 && text.indexOf('E') < 0;
    }

    /**
     * Converts to a {@link BigDecimal} without loss. Beware that expanding the result, for example
     * with {@link BigDecimal#toBigInteger()}, can use a lot of memory if the exponent is large.
     *
     * @return the exact value
     * @throws NumberFormatException if the exponent does not fit a {@code BigDecimal}
     */
    public BigDecimal toBigDecimal() {
        return new BigDecimal(text);
    }

    /**
     * Converts to the nearest {@code double}, which may be infinite.
     *
     * @return the approximate value
     */
    public double toDouble() {
        return Double.parseDouble(text);
    }
}
