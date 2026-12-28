package jsonstream;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/** Immutable settings of a parser. */
public final class RepairOptions {
    private static final RepairOptions DEFAULTS = builder().build();
    private static final RepairOptions STRICT =
            builder().disallow(EnumSet.allOf(RepairKind.class)).build();
    private static final RepairOptions LENIENT =
            builder().allow(EnumSet.allOf(RepairKind.class)).build();

    private final Set<RepairKind> disallowed;
    private final MultipleValues multipleValues;
    private final NonFinite nonFinite;
    private final DuplicateKeys duplicateKeys;
    private final int maxDepth;
    private final long maxTotalLength;
    private final int maxStringLength;
    private final int maxNumberLength;
    private final int maxRepairs;

    private RepairOptions(Builder b) {
        disallowed = Collections.unmodifiableSet(EnumSet.copyOf(b.disallowed));
        multipleValues = b.multipleValues;
        nonFinite = b.nonFinite;
        duplicateKeys = b.duplicateKeys;
        maxDepth = b.maxDepth;
        maxTotalLength = b.maxTotalLength;
        maxStringLength = b.maxStringLength;
        maxNumberLength = b.maxNumberLength;
        maxRepairs = b.maxRepairs;
    }

    /**
     * Returns the default options, which allow only {@linkplain RepairKind#isLossless() lossless}
     * repairs. Input that is cut off, ambiguous, or holds several values is rejected. Duplicate keys
     * are valid JSON and are kept.
     *
     * @return the defaults
     */
    public static RepairOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns options that allow every repair, including those that discard or guess data. Meant for
     * display. Do not act on the result without checking {@link RepairResult#repairs()}.
     *
     * <p>The first of several top-level values wins, and non-finite numbers become {@code null}.
     *
     * @return the lenient options
     */
    public static RepairOptions lenient() {
        return LENIENT;
    }

    /**
     * Returns options that disallow every repair, so that exactly the documents of RFC 8259 are
     * accepted, as far as the limits permit.
     *
     * @return the strict options
     */
    public static RepairOptions strict() {
        return STRICT;
    }

    /**
     * Returns a builder that starts from the defaults.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns a builder that starts from these options.
     *
     * @return a new builder
     */
    public Builder toBuilder() {
        Builder b = new Builder();
        b.disallowed.clear();
        b.disallowed.addAll(disallowed);
        b.multipleValues = multipleValues;
        b.nonFinite = nonFinite;
        b.duplicateKeys = duplicateKeys;
        b.maxDepth = maxDepth;
        b.maxTotalLength = maxTotalLength;
        b.maxStringLength = maxStringLength;
        b.maxNumberLength = maxNumberLength;
        b.maxRepairs = maxRepairs;
        return b;
    }

    /**
     * Returns the kinds of repair that make parsing fail.
     *
     * @return an unmodifiable set
     */
    public Set<RepairKind> disallowed() {
        return disallowed;
    }

    /**
     * Returns the policy for several top-level values.
     *
     * @return the policy
     */
    public MultipleValues multipleValues() {
        return multipleValues;
    }

    /**
     * Returns the policy for NaN and infinities.
     *
     * @return the policy
     */
    public NonFinite nonFinite() {
        return nonFinite;
    }

    /**
     * Returns the policy for repeated keys.
     *
     * @return the policy
     */
    public DuplicateKeys duplicateKeys() {
        return duplicateKeys;
    }

    /**
     * Returns the most containers that may be open at once.
     *
     * @return the limit
     */
    public int maxDepth() {
        return maxDepth;
    }

    /**
     * Returns the most UTF-16 code units that may be fed.
     *
     * @return the limit
     */
    public long maxTotalLength() {
        return maxTotalLength;
    }

    /**
     * Returns the most UTF-16 code units in one decoded string, key or unquoted token.
     *
     * @return the limit
     */
    public int maxStringLength() {
        return maxStringLength;
    }

    /**
     * Returns the most characters in one number.
     *
     * @return the limit
     */
    public int maxNumberLength() {
        return maxNumberLength;
    }

    /**
     * Returns the most repairs that are made, which bounds the memory of the log.
     *
     * @return the limit
     */
    public int maxRepairs() {
        return maxRepairs;
    }

    /** Builds {@link RepairOptions}. Not thread-safe. */
    public static final class Builder {
        private final Set<RepairKind> disallowed = EnumSet.noneOf(RepairKind.class);
        private MultipleValues multipleValues = MultipleValues.FIRST;
        private NonFinite nonFinite = NonFinite.NULL;
        private DuplicateKeys duplicateKeys = DuplicateKeys.KEEP;
        private int maxDepth = 512;
        private long maxTotalLength = 4L * 1024 * 1024;
        private int maxStringLength = 4 * 1024 * 1024;
        private int maxNumberLength = 1000;
        private int maxRepairs = 100_000;

        private Builder() {
            for (RepairKind kind : RepairKind.values()) {
                if (!kind.isLossless()) {
                    disallowed.add(kind);
                }
            }
        }

        /**
         * Allows kinds of repair, in addition to those already allowed.
         *
         * @param kinds the kinds
         * @return this builder
         */
        public Builder allow(RepairKind... kinds) {
            return allow(Set.of(kinds));
        }

        /**
         * Allows kinds of repair, in addition to those already allowed.
         *
         * @param kinds the kinds
         * @return this builder
         */
        public Builder allow(Set<RepairKind> kinds) {
            disallowed.removeAll(kinds);
            return this;
        }

        /**
         * Disallows kinds of repair, in addition to those already disallowed.
         *
         * @param kinds the kinds
         * @return this builder
         */
        public Builder disallow(RepairKind... kinds) {
            return disallow(Set.of(kinds));
        }

        /**
         * Disallows kinds of repair, in addition to those already disallowed.
         *
         * @param kinds the kinds
         * @return this builder
         */
        public Builder disallow(Set<RepairKind> kinds) {
            disallowed.addAll(kinds);
            return this;
        }

        /**
         * Accepts several top-level values: sets the policy and allows
         * {@link RepairKind#EXTRA_VALUE}.
         *
         * @param policy the policy
         * @return this builder
         */
        public Builder multipleValues(MultipleValues policy) {
            multipleValues = Objects.requireNonNull(policy);
            return allow(RepairKind.EXTRA_VALUE);
        }

        /**
         * Accepts NaN and infinities: sets the policy and allows
         * {@link RepairKind#NON_FINITE_NUMBER}.
         *
         * @param policy the policy
         * @return this builder
         */
        public Builder nonFinite(NonFinite policy) {
            nonFinite = Objects.requireNonNull(policy);
            return allow(RepairKind.NON_FINITE_NUMBER);
        }

        /**
         * Sets the policy for repeated keys. Default: {@link DuplicateKeys#KEEP}.
         *
         * @param policy the policy
         * @return this builder
         */
        public Builder duplicateKeys(DuplicateKeys policy) {
            duplicateKeys = Objects.requireNonNull(policy);
            return this;
        }

        /**
         * Sets the most containers that may be open at once. Default: 512.
         *
         * @param max a positive limit
         * @return this builder
         */
        public Builder maxDepth(int max) {
            maxDepth = positive(max);
            return this;
        }

        /**
         * Sets the most UTF-16 code units that may be fed. Default: 4 Mi.
         *
         * @param max a positive limit
         * @return this builder
         */
        public Builder maxTotalLength(long max) {
            if (max < 1) {
                throw new IllegalArgumentException("Limit must be positive");
            }
            maxTotalLength = max;
            return this;
        }

        /**
         * Sets the most UTF-16 code units in one string, key or unquoted token. Default: 4 Mi.
         *
         * @param max a positive limit
         * @return this builder
         */
        public Builder maxStringLength(int max) {
            maxStringLength = positive(max);
            return this;
        }

        /**
         * Sets the most characters in one number. Default: 1000.
         *
         * @param max a positive limit
         * @return this builder
         */
        public Builder maxNumberLength(int max) {
            maxNumberLength = positive(max);
            return this;
        }

        /**
         * Sets the most repairs that are made before parsing fails. Default: 100,000.
         *
         * @param max a positive limit
         * @return this builder
         */
        public Builder maxRepairs(int max) {
            maxRepairs = positive(max);
            return this;
        }

        /**
         * Builds the options.
         *
         * @return immutable options
         */
        public RepairOptions build() {
            return new RepairOptions(this);
        }

        private static int positive(int max) {
            if (max < 1) {
                throw new IllegalArgumentException("Limit must be positive");
            }
            return max;
        }
    }
}
