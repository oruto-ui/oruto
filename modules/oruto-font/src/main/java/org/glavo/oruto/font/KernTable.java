package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.MemorySegment;

import static org.glavo.oruto.font.internal.Bytes.*;

/// Reads legacy horizontal kerning pairs from the optional kern table.
@NotNullByDefault
final class KernTable {
    /// Static table reader.
    private KernTable() {
    }

    /// Combines format-zero subtables in order, honoring the override bit.
    static int kerning(@Nullable MemorySegment kern, int leftGlyphId, int rightGlyphId) {
        if (kern == null || u16(kern, 0) != 0) return 0;
        int target = leftGlyphId << 16 | rightGlyphId;
        int count = u16(kern, 2), result = 0;
        long p = 4;
        for (int i = 0; i < count; i++) {
            int length = u16(kern, p + 2), coverage = u16(kern, p + 4);
            boolean horizontalPairs = (coverage & 0xff07) == 1;
            int pairs = horizontalPairs ? u16(kern, p + 6) : 0;
            int required = horizontalPairs ? 14 + 6 * pairs : 6;
            // Some fonts wrap or saturate the final subtable's 16-bit length.
            if (required > 0xffff && i + 1 == count && (length == (required & 0xffff) || length == 0xffff)) {
                length = required;
            }
            require(length >= required);
            range(kern, p, length);
            if (horizontalPairs) {
                int lo = 0, hi = pairs;
                while (lo < hi) {
                    int mid = (lo + hi) >>> 1;
                    long pair = p + 14 + mid * 6;
                    int order = Integer.compareUnsigned(word(kern, pair), target);
                    if (order < 0) lo = mid + 1;
                    else if (order > 0) hi = mid;
                    else {
                        result = ((coverage & 8) == 0 ? result : 0) + s16(kern, pair + 4);
                        break;
                    }
                }
            }
            p += length;
        }
        return result;
    }
}
