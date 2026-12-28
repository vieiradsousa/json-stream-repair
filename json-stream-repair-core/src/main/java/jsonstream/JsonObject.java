package jsonstream;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** A JSON object: its members in input order, including any with repeated names. */
public final class JsonObject extends JsonValue {
    private static final int INDEX_THRESHOLD = 8;

    private final List<Member> members;

    /** Built on first use; a race only repeats the work. */
    private volatile Map<String, JsonValue> index;

    JsonObject(List<Member> members, boolean complete) {
        super(complete);
        this.members = members;
    }

    /**
     * A name and its value.
     *
     * @param name the decoded name
     * @param value the value
     */
    public record Member(String name, JsonValue value) {
        /**
         * Checks that no component is null.
         *
         * @param name the decoded name
         * @param value the value
         */
        public Member {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Returns the members in input order.
     *
     * @return an unmodifiable list with constant-time access
     */
    public List<Member> members() {
        return members;
    }

    /**
     * Returns the value of a member; the last one if the name is repeated.
     *
     * @param name the name
     * @return the value, or null if there is no such member
     */
    public JsonValue get(String name) {
        if (members.size() > INDEX_THRESHOLD) {
            Map<String, JsonValue> map = index;
            if (map == null) {
                map = new HashMap<>();
                for (Member member : members) {
                    map.put(member.name(), member.value());
                }
                index = map;
            }
            return map.get(name);
        }
        for (int i = members.size() - 1; i >= 0; i--) {
            if (members.get(i).name().equals(name)) {
                return members.get(i).value();
            }
        }
        return null;
    }

    /**
     * Returns the number of members, counting repeated names.
     *
     * @return the size
     */
    public int size() {
        return members.size();
    }
}
