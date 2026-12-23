package cloud.oruto.font;

import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import static cloud.oruto.font.internal.Bytes.*;

/// Validated loca addressing and bounded decoding of individual glyf records.
@NotNullByDefault
final class TrueType {
    /// Borrowed glyph and location tables.
    private final MemorySegment glyf, loca;
    /// Offset width and glyph limit.
    private final int format, count;

    /// Validates monotonic offsets without materializing a location array.
    TrueType(MemorySegment glyf, MemorySegment loca, int format, int count) {
        this.glyf = glyf;
        this.loca = loca;
        this.format = format;
        this.count = count;
        require(format == 0 || format == 1);
        long previous = 0;
        for (int i = 0; i <= count; i++) {
            long next = location(i);
            require(previous <= next && next <= glyf.byteSize());
            previous = next;
        }
    }

    /// Short locations count pairs of bytes.
    private long location(int glyph) {
        return format == 0 ? 2L * u16(loca, glyph * 2) : u32(loca, glyph * 4);
    }

    /// Fully validates the requested outline before exposing any callbacks.
    boolean emit(int glyph, float scale, boolean flip, GlyphOutlineSink sink, GlyphOutlineScratch s) {
        s.points = s.contours = s.visits = 0;
        decode(glyph, 0, s);
        if (s.contours == 0) return false;
        s.replay(scale, flip ? -scale : scale, sink);
        return true;
    }

    /// Bounds both recursion depth and total work on branching composite graphs.
    private void decode(int glyph, int depth, GlyphOutlineScratch s) {
        require(glyph < count && depth < s.stack.length && ++s.visits <= 65536);
        for (int i = 0; i < depth; i++) require(s.stack[i] != glyph);
        s.stack[depth] = glyph;
        long p = location(glyph), end = location(glyph + 1);
        if (p == end) return;
        require(p + 10 <= end);
        int n = s16(glyf, p);
        if (n > 0) simple(p + 10, end, n, s);
        else if (n == -1) composite(p + 10, end, depth, s);
        else {
            require(n == 0);
            if (p + 10 < end) skipInstructions(p + 10, end);
        }
    }

    /// Instructions are bounded but never executed.
    private long skipInstructions(long p, long end) {
        require(p + 2 <= end);
        long next = p + 2 + u16(glyf, p);
        require(next <= end);
        return next;
    }

    /// Expands repeated flags and decodes the separate X and Y delta streams.
    private void simple(long p, long end, int paths, GlyphOutlineScratch s) {
        require(p + 2L * paths <= end);
        int n = u16(glyf, p + (paths - 1) * 2) + 1;
        s.reserve(n, paths);
        int previous = -1;
        for (int i = 0; i < paths; i++, p += 2) {
            int last = u16(glyf, p);
            require(last > previous && last < n);
            s.endPts[s.contours++] = s.points + last;
            previous = last;
        }
        p = skipInstructions(p, end);
        int limit = s.points + n;
        for (int i = s.points; i < limit; ) {
            require(p < end);
            int flag = u8(glyf, p++);
            require((flag & 128) == 0);
            int copies = 1;
            if ((flag & 8) != 0) {
                require(p < end);
                copies += u8(glyf, p++);
                require(i + copies <= limit);
            }
            Arrays.fill(s.flags, i, i + copies, (byte) flag);
            i += copies;
        }
        p = coordinates(p, end, s, limit, 2, s.xs);
        coordinates(p, end, s, limit, 4, s.ys);
        s.points = limit;
    }

    /// Short deltas use the same bit for positive sign as long deltas use for zero.
    private long coordinates(long p, long end, GlyphOutlineScratch s, int limit, int bit, float[] values) {
        int value = 0;
        for (int i = s.points; i < limit; i++) {
            int flags = s.flags[i];
            boolean same = (flags & (bit << 3)) != 0;
            if ((flags & bit) != 0) {
                require(p < end);
                int magnitude = u8(glyf, p++);
                value += same ? magnitude : -magnitude;
            } else if (!same) {
                require(p + 2 <= end);
                value += s16(glyf, p);
                p += 2;
            }
            values[i] = value;
        }
        return p;
    }

    /// Reads signed translation arguments or unsigned attachment point indices.
    private int argument(long p, boolean words, boolean xy) {
        if (words) return xy ? s16(glyf, p) : u16(glyf, p);
        return xy ? (byte) u8(glyf, p) : u8(glyf, p);
    }

    /// Appends child points, then maps them into the current parent's coordinate system.
    private void composite(long p, long end, int depth, GlyphOutlineScratch s) {
        int base = s.points, flags;
        boolean instructions = false;
        do {
            require(p + 4 <= end);
            flags = u16(glyf, p);
            int child = u16(glyf, p + 2);
            p += 4;
            boolean words = (flags & 1) != 0, xy = (flags & 2) != 0;
            int size = words ? 2 : 1;
            require(p + 2 * size <= end && Integer.bitCount(flags & 0xc8) <= 1 && (flags & 0x1800) != 0x1800);
            int arg1 = argument(p, words, xy), arg2 = argument(p + size, words, xy);
            p += 2 * size;
            float a = 1, b = 0, c = 0, d = 1;
            if ((flags & 8) != 0) {
                require(p + 2 <= end);
                a = d = s16(glyf, p) / 16384f;
                p += 2;
            } else if ((flags & 64) != 0) {
                require(p + 4 <= end);
                a = s16(glyf, p) / 16384f;
                d = s16(glyf, p + 2) / 16384f;
                p += 4;
            } else if ((flags & 128) != 0) {
                require(p + 8 <= end);
                a = s16(glyf, p) / 16384f;
                b = s16(glyf, p + 2) / 16384f;
                c = s16(glyf, p + 4) / 16384f;
                d = s16(glyf, p + 6) / 16384f;
                p += 8;
            }
            int start = s.points;
            decode(child, depth + 1, s);
            float dx = arg1, dy = arg2;
            if (!xy) {
                int parentPoint = base + index(arg1, start - base);
                int childPoint = start + index(arg2, s.points - start);
                dx = s.xs[parentPoint] - (a * s.xs[childPoint] + c * s.ys[childPoint]);
                dy = s.ys[parentPoint] - (b * s.xs[childPoint] + d * s.ys[childPoint]);
            } else if ((flags & 0x800) != 0) {
                dx = a * arg1 + c * arg2;
                dy = b * arg1 + d * arg2;
            }
            for (int i = start; i < s.points; i++) {
                float x = s.xs[i], y = s.ys[i];
                s.xs[i] = a * x + c * y + dx;
                s.ys[i] = b * x + d * y + dy;
            }
            instructions |= (flags & 256) != 0;
        } while ((flags & 32) != 0);
        if (instructions) skipInstructions(p, end);
    }
}
