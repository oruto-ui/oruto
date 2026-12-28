package org.glavo.oruto.conformance;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;

/// Line-oriented unified diff formatter for regularized {@link PathElement} sequences.
@NotNullByDefault
public final class PathDiff {
    /// Maximum DP table cells before falling back to a mismatch window.
    private static final long MAX_CELLS = 250_000L;
    /// Maximum output lines before truncating long diffs.
    private static final int MAX_LINES = 120;

    /// Utility class.
    private PathDiff() {}

    /// Produces a unified line diff with {@code -} for FreeType and {@code +} for Oruto.
    public static String unified(List<PathElement> expected, List<PathElement> actual) {
        int prefix = 0;
        int minLen = Math.min(expected.size(), actual.size());
        while (prefix < minLen && expected.get(prefix).equals(actual.get(prefix))) prefix++;
        int suffix = 0;
        while (suffix < minLen - prefix
                && expected.get(expected.size() - 1 - suffix).equals(actual.get(actual.size() - 1 - suffix))) {
            suffix++;
        }
        int midA = expected.size() - prefix - suffix;
        int midB = actual.size() - prefix - suffix;
        var lines = new ArrayList<String>();
        for (int i = 0; i < prefix; i++) lines.add("  " + expected.get(i));
        if ((long) midA * midB <= MAX_CELLS) {
            appendLcs(expected, actual, prefix, midA, midB, lines);
        } else {
            appendWindow(expected, actual, prefix, midA, midB, lines);
        }
        for (int i = suffix; i > 0; i--) lines.add("  " + expected.get(expected.size() - i));
        var out = new StringBuilder();
        int limit = Math.min(lines.size(), MAX_LINES);
        for (int i = 0; i < limit; i++) out.append(lines.get(i)).append('\n');
        if (lines.size() > limit) {
            out.append("... (").append(lines.size() - limit).append(" more lines omitted)\n");
        }
        return out.toString();
    }

    /// Computes an exact LCS diff over the trimmed middle slices.
    private static void appendLcs(List<PathElement> expected, List<PathElement> actual,
                                  int offset, int lenA, int lenB, List<String> lines) {
        int[][] dp = new int[lenA + 1][lenB + 1];
        for (int i = lenA - 1; i >= 0; i--) {
            var a = expected.get(offset + i);
            for (int j = lenB - 1; j >= 0; j--) {
                if (a.equals(actual.get(offset + j))) dp[i][j] = dp[i + 1][j + 1] + 1;
                else dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
            }
        }
        int i = 0, j = 0;
        while (i < lenA && j < lenB) {
            if (expected.get(offset + i).equals(actual.get(offset + j))) {
                lines.add("  " + expected.get(offset + i));
                i++;
                j++;
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                lines.add("- " + expected.get(offset + i));
                i++;
            } else {
                lines.add("+ " + actual.get(offset + j));
                j++;
            }
        }
        while (i < lenA) lines.add("- " + expected.get(offset + i++));
        while (j < lenB) lines.add("+ " + actual.get(offset + j++));
    }

    /// Emits a bounded mismatch window when the middle slice is too large for LCS DP.
    private static void appendWindow(List<PathElement> expected, List<PathElement> actual,
                                     int offset, int lenA, int lenB, List<String> lines) {
        int sampleA = Math.min(lenA, 40);
        int sampleB = Math.min(lenB, 40);
        for (int i = 0; i < sampleA; i++) lines.add("- " + expected.get(offset + i));
        if (lenA > sampleA) lines.add("- ... (" + (lenA - sampleA) + " more expected elements)");
        for (int j = 0; j < sampleB; j++) lines.add("+ " + actual.get(offset + j));
        if (lenB > sampleB) lines.add("+ ... (" + (lenB - sampleB) + " more actual elements)");
    }
}
