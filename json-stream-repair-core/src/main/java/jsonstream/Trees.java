package jsonstream;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** Operations on whole trees, all with an explicit stack. */
final class Trees {
    private Trees() {}

    /** A container that is being written, and the index of its next child. */
    private static final class Cursor {
        final JsonValue container;
        int next;

        Cursor(JsonValue container) {
            this.container = container;
        }
    }

    static String write(JsonValue root) {
        StringBuilder out = new StringBuilder();
        Deque<Cursor> stack = new ArrayDeque<>();
        open(root, out, stack);
        while (!stack.isEmpty()) {
            Cursor cursor = stack.peek();
            int i = cursor.next++;
            if (cursor.container instanceof JsonObject object) {
                if (i == object.size()) {
                    out.append('}');
                    stack.pop();
                    continue;
                }
                if (i > 0) {
                    out.append(',');
                }
                JsonObject.Member member = object.members().get(i);
                quote(member.name(), out);
                out.append(':');
                open(member.value(), out, stack);
            } else {
                JsonArray array = (JsonArray) cursor.container;
                if (i == array.size()) {
                    out.append(']');
                    stack.pop();
                    continue;
                }
                if (i > 0) {
                    out.append(',');
                }
                open(array.get(i), out, stack);
            }
        }
        return out.toString();
    }

    /** Writes a scalar, or the opening bracket of a container, which is then pushed. */
    private static void open(JsonValue value, StringBuilder out, Deque<Cursor> stack) {
        if (value instanceof JsonObject) {
            out.append('{');
            stack.push(new Cursor(value));
        } else if (value instanceof JsonArray) {
            out.append('[');
            stack.push(new Cursor(value));
        } else if (value instanceof JsonString string) {
            quote(string.value(), out);
        } else if (value instanceof JsonNumber number) {
            out.append(number.text());
        } else if (value instanceof JsonBoolean bool) {
            out.append(bool.value());
        } else {
            out.append("null");
        }
    }

    private static void quote(String s, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) {
                        escape(c, out);
                    } else if (!Character.isSurrogate(c)) {
                        out.append(c);
                    } else if (Character.isHighSurrogate(c)
                            && i + 1 < s.length()
                            && Character.isLowSurrogate(s.charAt(i + 1))) {
                        out.append(c).append(s.charAt(++i));
                    } else {
                        escape(c, out);
                    }
                }
            }
        }
        out.append('"');
    }

    private static void escape(char c, StringBuilder out) {
        out.append("\\u");
        for (int shift = 12; shift >= 0; shift -= 4) {
            out.append(Character.forDigit((c >> shift) & 0xF, 16));
        }
    }

    static boolean equal(JsonValue left, JsonValue right) {
        Deque<JsonValue> stack = new ArrayDeque<>();
        stack.push(left);
        stack.push(right);
        while (!stack.isEmpty()) {
            JsonValue b = stack.pop();
            JsonValue a = stack.pop();
            if (a == b) {
                continue;
            }
            if (a.getClass() != b.getClass() || a.isComplete() != b.isComplete()) {
                return false;
            }
            if (a instanceof JsonObject object) {
                List<JsonObject.Member> as = object.members();
                List<JsonObject.Member> bs = ((JsonObject) b).members();
                if (as.size() != bs.size()) {
                    return false;
                }
                for (int i = 0; i < as.size(); i++) {
                    if (!as.get(i).name().equals(bs.get(i).name())) {
                        return false;
                    }
                    stack.push(as.get(i).value());
                    stack.push(bs.get(i).value());
                }
            } else if (a instanceof JsonArray array) {
                List<JsonValue> bs = ((JsonArray) b).values();
                if (array.size() != bs.size()) {
                    return false;
                }
                for (int i = 0; i < bs.size(); i++) {
                    stack.push(array.get(i));
                    stack.push(bs.get(i));
                }
            } else if (!scalar(a).equals(scalar(b))) {
                return false;
            }
        }
        return true;
    }

    static int hash(JsonValue root) {
        int hash = 1;
        Deque<JsonValue> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            JsonValue value = stack.pop();
            hash = 31 * hash + Boolean.hashCode(value.isComplete());
            if (value instanceof JsonObject object) {
                hash = 31 * hash + object.size();
                for (JsonObject.Member member : object.members()) {
                    hash = 31 * hash + member.name().hashCode();
                    stack.push(member.value());
                }
            } else if (value instanceof JsonArray array) {
                hash = 31 * hash - array.size();
                array.values().forEach(stack::push);
            } else {
                hash = 31 * hash + scalar(value).hashCode();
            }
        }
        return hash;
    }

    private static Object scalar(JsonValue value) {
        if (value instanceof JsonString string) {
            return string.value();
        }
        if (value instanceof JsonNumber number) {
            return number.text();
        }
        return value instanceof JsonBoolean bool ? (Object) bool.value() : "null";
    }
}
