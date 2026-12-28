package jsonstream;

import java.util.List;

/** The number grammar as a state machine, and the table of literals. */
final class Scalars {
    static final int START = 0;
    static final int BAD = 9;

    private static final int MINUS = 1;
    private static final int ZERO = 2;
    private static final int INT = 3;
    private static final int DOT = 4;
    private static final int FRACTION = 5;
    private static final int E = 6;
    private static final int E_SIGN = 7;
    private static final int EXPONENT = 8;

    private static final List<String> LITERALS = List.of(
            "true", "false", "null", "True", "False", "None", "NaN", "Infinity", "-Infinity");

    private Scalars() {}

    /** What a literal means. */
    enum Literal {
        TRUE,
        FALSE,
        NULL,
        NAN,
        INFINITY,
        NEGATIVE_INFINITY
    }

    static int next(int state, char c) {
        boolean digit = isDigit(c);
        return switch (state) {
            case START -> c == '-' ? MINUS : firstDigit(c);
            case MINUS -> firstDigit(c);
            case ZERO -> afterInteger(c);
            case INT -> digit ? INT : afterInteger(c);
            case DOT, FRACTION -> digit
                    ? FRACTION
                    : state == FRACTION && (c == 'e' || c == 'E') ? E : BAD;
            case E -> digit ? EXPONENT : c == '+' || c == '-' ? E_SIGN : BAD;
            case E_SIGN, EXPONENT -> digit ? EXPONENT : BAD;
            default -> BAD;
        };
    }

    private static int firstDigit(char c) {
        return c == '0' ? ZERO : isDigit(c) ? INT : BAD;
    }

    private static int afterInteger(char c) {
        return c == '.' ? DOT : c == 'e' || c == 'E' ? E : BAD;
    }

    static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    /** Whether text that led to this state is a whole number. */
    static boolean accepts(int state) {
        return state == ZERO || state == INT || state == FRACTION || state == EXPONENT;
    }

    private static int scan(String text) {
        int state = START;
        for (int i = 0; i < text.length() && state != BAD; i++) {
            state = next(state, text.charAt(i));
        }
        return state;
    }

    static boolean isNumber(String text) {
        return accepts(scan(text));
    }

    /** Rewrites .5 and 5. as JSON; returns null if the text is no such number. */
    static String fixNumber(String text) {
        String sign = text.startsWith("-") ? "-" : "";
        String digits = text.substring(sign.length());
        if (digits.length() > 1 && digits.startsWith(".")) {
            digits = "0" + digits;
        } else if (digits.length() > 1 && digits.indexOf('.') == digits.length() - 1) {
            digits = digits.substring(0, digits.length() - 1);
        }
        return isNumber(sign + digits) ? sign + digits : null;
    }

    static boolean isStandard(String text) {
        return text.equals("true") || text.equals("false") || text.equals("null");
    }

    /** Returns the meaning of a literal, or null if the text is none. */
    static Literal literal(String text) {
        return switch (text) {
            case "true", "True", "TRUE" -> Literal.TRUE;
            case "false", "False", "FALSE" -> Literal.FALSE;
            case "null", "Null", "NULL", "None", "undefined" -> Literal.NULL;
            case "NaN", "nan" -> Literal.NAN;
            case "Infinity", "+Infinity", "inf" -> Literal.INFINITY;
            case "-Infinity", "-inf" -> Literal.NEGATIVE_INFINITY;
            default -> null;
        };
    }

    /** Whether the input may have ended inside a literal. */
    static boolean isLiteralPrefix(String text) {
        return LITERALS.stream().anyMatch(l -> l.length() > text.length() && l.startsWith(text));
    }
}
