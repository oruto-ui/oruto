package org.glavo.oruto.text;

import org.jetbrains.annotations.*;
import org.glavo.oruto.font.table.GdefTable;
import org.glavo.oruto.font.table.OpenTypeLayout;

/// Shared filtered GSUB and GPOS rule walker. Each nested lookup owns a scratch row.
@NotNullByDefault
final class ContextMatcher {
    /// Maximum recursion depth, also bounding cyclic lookup graphs.
    static final int LIMIT = 16;
    /// Logical matches per recursion depth.
    private final int[] @Nullable [] positions = new int[LIMIT][];
    /// Bounds branching cycles independently of stack depth.
    private long budget;

    /// Applies one nested lookup and returns its next logical position.
    @NotNullByDefault
    interface Action {
        /// Returns the next position or -1 if no subtable matched.
        int applyAt(int lookup, int index, int depth);
    }

    /// Initializes work limits for one shaping pass.
    void reset(int length) { budget = 4096L + length * 128L; }

    /// Matches one subtable, including the reverse-chain coverage format.
    int match(OpenTypeLayout t, int sub, boolean chain, boolean reverse, ShapingBuffer b,
              int start, ShapingPlan plan, @Nullable GdefTable gdef, int depth, Action action) {
        if (depth >= LIMIT || budget <= 0) return -1;
        int format = t.wordAt(sub), glyph = b.glyphIds[start];
        if (format < 1 || format > 3 || (reverse && format != 1)) return -1;
        int coverage = format == 3 ? 0 : t.coverage(t.reference(sub, sub + 2), glyph);
        if (coverage < 0) return -1;
        int back = 0, input = 0, ahead = 0, set = 0, rules = 1;
        if (format != 3 && !reverse) {
            int p = sub + 4, key = coverage;
            if (format == 2) {
                if (chain) {
                    int off = t.wordAt(p);
                    back = off == 0 ? 0 : t.reference(sub, p);
                    p += 2;
                }
                input = t.reference(sub, p);
                key = t.classify(input, glyph);
                p += 2;
                if (chain) {
                    int off = t.wordAt(p);
                    ahead = off == 0 ? 0 : t.reference(sub, p);
                    p += 2;
                }
            }
            if (key >= t.wordAt(p) || t.wordAt(p + 2 + key * 2) == 0) return -1;
            set = t.reference(sub, p + 2 + key * 2);
            rules = t.wordAt(set);
        }
        rules:
        for (int r = 0; r < rules; r++) {
            int p = reverse ? sub + 4 : format == 3 ? sub + 2 : t.reference(set, set + 2 + 2 * r);
            int last = start, records = 0, n = 1;
            for (int part = chain ? 0 : 1; part <= (chain ? 2 : 1); part++) {
                if (reverse && part == 1) continue;
                int count = t.wordAt(p);
                p += 2;
                if (count > b.size) continue rules;
                if (part == 1) {
                    if (count == 0) continue rules;
                    n = count;
                    if (!chain) { records = t.wordAt(p); p += 2; }
                    if (positions[depth] == null || positions[depth].length < n) positions[depth] = new int[n];
                    positions[depth][0] = start;
                }
                int index = part == 2 ? last : start;
                for (int j = part == 1 && format != 3 ? 1 : 0; j < count; j++, p += 2) {
                    if (part == 0) index = plan.previous(b, index, gdef);
                    else if (part != 1 || j != 0) index = plan.next(b, index, gdef);
                    if (index < 0) continue rules;
                    int id = b.glyphIds[index];
                    if (reverse || format == 3) {
                        if (t.coverage(t.reference(sub, p), id) < 0) continue rules;
                    } else {
                        int cls = part == 0 ? back : part == 1 ? input : ahead;
                        int actual = format == 1 ? id : cls == 0 ? 0 : t.classify(cls, id);
                        if (actual != t.wordAt(p)) continue rules;
                    }
                    if (part == 1) positions[depth][j] = last = index;
                }
            }
            if (reverse) {
                if (coverage >= t.wordAt(p)) return -1;
                b.glyphIds[start] = t.wordAt(p + 2 + 2 * coverage);
                return start + 1;
            }
            if (chain) { records = t.wordAt(p); p += 2; }
            int flags = plan.flags, markSet = plan.markSet, type = plan.type, count = plan.count;
            int[] row = positions[depth];
            for (int j = 0; j < records && --budget >= 0; j++, p += 4) {
                int seq = t.wordAt(p), lookup = t.wordAt(p + 2);
                if (seq >= n || lookup >= t.lookupCount() || row[seq] < 0 || row[seq] >= b.size) continue;
                int size = b.size, at = row[seq];
                action.applyAt(lookup, at, depth + 1);
                plan.type = type;
                plan.count = count;
                plan.flags = flags;
                plan.markSet = markSet;
                int delta = b.size - size;
                if (delta != 0) {
                    last += delta;
                    for (int k = seq + 1; k < n; k++) {
                        if (row[k] >= 0 && (row[k] += delta) <= at) row[k] = -1;
                    }
                }
            }
            return Math.max(start + 1, last + 1);
        }
        return -1;
    }
}
