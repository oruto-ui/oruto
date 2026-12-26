package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
import java.util.*;
import java.util.regex.Pattern;

/// Immutable, inclusive CSS unicode-range intervals.
@SuppressWarnings("exports")
@NotNullByDefault
public final class UnicodeRangeSet {
    /// All Unicode code points, including unassigned values.
    public static final UnicodeRangeSet ALL = of(0, Character.MAX_CODE_POINT);
    private static final Pattern TOKEN = Pattern.compile("(?i)U\\+([0-9a-f]{0,6})(\\?{1,6}|-[0-9a-f]{1,6})?");
    private final int @Unmodifiable [] ranges;

    private UnicodeRangeSet(int[] ranges) { this.ranges = ranges; }

    /// A single inclusive interval, validated against the Unicode limit.
    public static UnicodeRangeSet of(int start, int end) { return builder().add(start, end).build(); }
    /// Starts an empty set.
    public static Builder builder() { return new Builder(); }

    /// Parses scalar values, closed intervals and trailing wildcard nibbles.
    public static UnicodeRangeSet parse(String cssUnicodeRange) {
        var builder = builder();
        for (String item : cssUnicodeRange.split(",", -1)) {
            var match = TOKEN.matcher(item.strip());
            if (!match.matches()) throw new IllegalArgumentException("Invalid unicode-range: " + item);
            String digits = match.group(1);
            @Nullable String suffix = match.group(2);
            if (suffix != null && suffix.startsWith("?")) {
                if (digits.length() + suffix.length() > 6) throw new IllegalArgumentException("Too many digits");
                builder.add(Integer.parseInt(digits + "0".repeat(suffix.length()), 16),
                        Integer.parseInt(digits + "f".repeat(suffix.length()), 16));
            } else {
                int start = Integer.parseInt(digits, 16);
                builder.add(start, suffix == null ? start : Integer.parseInt(suffix.substring(1), 16));
            }
        }
        return builder.build();
    }

    /// Returns false outside the supported intervals.
    public boolean contains(int cp) { return intersects(cp, cp); }

    /// Finds the first interval ending at or after start.
    public boolean intersects(int start, int end) {
        int lo = 0, hi = ranges.length / 2;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (ranges[mid * 2 + 1] < start) lo = mid + 1;
            else hi = mid;
        }
        return start <= end && lo * 2 < ranges.length && ranges[lo * 2] <= end;
    }

    /// Accepts overlapping or adjacent intervals in arbitrary order.
    @NotNullByDefault
    public static final class Builder {
        private final TreeMap<Integer, Integer> intervals = new TreeMap<>();

        private Builder() {}

        /// Adds both endpoints and all code points between them.
        public Builder add(int start, int end) {
            if (start < 0 || start > end || end > Character.MAX_CODE_POINT)
                throw new IllegalArgumentException("Invalid Unicode interval");
            intervals.merge(start, end, Math::max);
            return this;
        }

        /// Creates an independent coalesced snapshot.
        public UnicodeRangeSet build() {
            int[] data = new int[intervals.size() * 2];
            int n = 0;
            for (var entry : intervals.entrySet()) {
                if (n != 0 && entry.getKey() <= data[n - 1] + 1) data[n - 1] = Math.max(data[n - 1], entry.getValue());
                else {
                    data[n++] = entry.getKey();
                    data[n++] = entry.getValue();
                }
            }
            return new UnicodeRangeSet(Arrays.copyOf(data, n));
        }
    }
}
