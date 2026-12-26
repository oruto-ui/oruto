package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import java.util.Arrays;

/// Case-insensitive subsequence ranking with UTF-16 highlight offsets.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FuzzyMatcher {
    /// Matches with no visible highlights.
    private static final Match EMPTY = new Match(0, new int[0]);
    /// Utility methods only.
    private FuzzyMatcher() {}

    /// Higher scores rank first. Offsets refer to the original primary label.
    @NotNullByDefault
    public record Match(int score, int @Unmodifiable [] indices) {
        /// Protects the supplied offsets.
        public Match { indices = indices.clone(); }
        /// Returns a defensive copy.
        @Override public int @Unmodifiable [] indices() { return indices.clone(); }
    }

    /// Returns null when the query cannot be consumed in order.
    public static @Nullable Match match(String text, String query) {
        if (query.isBlank()) return EMPTY;
        int[] hits = new int[Math.min(query.length(), text.length())];
        int score = -text.length() / 4, count = 0, q = 0, lastEnd = -1;
        boolean prefix = true;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i), next = i + Character.charCount(cp);
            int wanted = query.codePointAt(q);
            if (Character.toLowerCase(cp) == Character.toLowerCase(wanted)) {
                hits[count++] = i;
                if (i == 0) score += 20;
                else {
                    int before = text.codePointBefore(i);
                    if (" -_/.".indexOf(before) >= 0 || Character.isLowerCase(before) && Character.isUpperCase(cp))
                        score += 18;
                    if (lastEnd == i) score += 14;
                }
                prefix &= i == q;
                lastEnd = next;
                q += Character.charCount(wanted);
                if (q == query.length()) return new Match(score + (prefix ? 60 : 0), Arrays.copyOf(hits, count));
            }
            i = next;
        }
        return null;
    }

    /// Searches the visible label before group, description and alternate names.
    public static @Nullable Match matchCommand(CommandItem item, String query) {
        @Nullable var primary = match(item.label(), query);
        if (primary != null) return primary;
        @Nullable Match secondary = item.group() == null ? null : match(item.group() + " " + item.label(), query);
        if (secondary == null && item.description() != null) secondary = match(item.description(), query);
        for (String word : item.keywords()) {
            if (secondary != null) break;
            secondary = match(word, query);
        }
        return secondary == null ? null : new Match(secondary.score() - 200, EMPTY.indices);
    }
}
