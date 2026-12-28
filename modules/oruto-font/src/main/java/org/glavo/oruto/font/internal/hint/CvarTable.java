package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.font.internal.PackedTuple;
import static org.glavo.oruto.font.internal.Bytes.*;
import static org.glavo.oruto.font.internal.hint.FixedMath.*;

/// Applies embedded peak tuples to unscaled control values before prep.
@NotNullByDefault
final class CvarTable {
    /// No instances.
    private CvarTable() {}

    /// Computes the 16.16 contribution of one axis.
    private static int support(int value, int lo, int peak, int hi) {
        if (peak == 0 || value == peak || lo > peak || peak > hi || lo < 0 && hi > 0) return 65536;
        if (value <= lo || value >= hi) return 0;
        return value < peak ? divFix(value - lo, peak - lo) : divFix(hi - value, hi - peak);
    }

    /// Accumulates deltas before rounding once per CVT entry.
    static void apply(MemorySegment data, int axes, VariationCoordinates coords, int[] cvt) {
        require(word(data, 0) == 0x10000);
        int flags = u16(data, 4), n = cvt.length;
        long header = 8, payload = u16(data, 6), end = data.byteSize();
        require((flags & 0x7000) == 0 && payload >= header && payload <= end);
        var reader = new PackedTuple();
        int[] common = new int[n], local = new int[n];
        long[] sums = new long[n];
        int[] raw = new int[n];
        reader.pos = payload;
        int shared = (flags & 0x8000) == 0 ? 0 : reader.points(data, common, n, end);
        long pos = reader.pos;
        require((long) (flags & 4095) * n <= 16_777_216);
        for (int t = 0; t < (flags & 4095); t++) {
            int size = u16(data, header), kind = u16(data, header + 2);
            boolean intermediate = (kind & 0x4000) != 0;
            long peak = header + 4;
            header = peak + (intermediate ? 6L : 2L) * axes;
            require((kind & 0x8000) != 0 && header <= payload && pos + size <= end);
            int weight = 65536;
            for (int i = 0; i < axes; i++) {
                long p = peak + 2L * i;
                int mid = s16(data, p);
                int lo = intermediate ? s16(data, p + 2L * axes) : Math.min(0, mid);
                int hi = intermediate ? s16(data, p + 4L * axes) : Math.max(0, mid);
                weight = mulFix(weight, support(coords.coordF2Dot14(i), lo, mid, hi));
            }
            reader.pos = pos;
            pos += size;
            if (weight == 0) continue;
            boolean own = (kind & 0x2000) != 0;
            int count = own ? reader.points(data, local, n, pos) : shared;
            reader.deltas(data, raw, own ? local : common, count, n, pos);
            for (int i = 0; i < n; i++) sums[i] += (long) raw[i] * weight;
        }
        for (int i = 0; i < n; i++) cvt[i] += (int) ((sums[i] + 32768) >> 16);
    }
}
