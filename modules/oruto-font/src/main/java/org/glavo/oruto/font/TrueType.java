package org.glavo.oruto.font;

import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Validated loca addressing and bounded decoding of individual glyf records.
@NotNullByDefault
final class TrueType {
    /// Borrowed glyph and location tables.
    private final MemorySegment glyf, loca;
    /// Offset width and glyph limit.
    private final int format, count;

    /// Optional variation data for a non-default instance.
    private final @Nullable Gvar gvar;
    /// Normalized position shared by child components.
    private final VariationCoordinates coords;
    /// Per-thread metric decoding storage never retains the face.
    private static final ThreadLocal<GlyphOutlineScratch> METRIC = ThreadLocal.withInitial(GlyphOutlineScratch::new);

    /// Reuses the validated location directory.
    TrueType(TrueType source, Gvar gvar, VariationCoordinates coords) {
        glyf = source.glyf;
        loca = source.loca;
        format = source.format;
        count = source.count;
        this.gvar = gvar;
        this.coords = coords;
    }

    /// Validates monotonic offsets without materializing a location array.
    TrueType(MemorySegment glyf, MemorySegment loca, int format, int count) {
        gvar = null;
        coords = VariationCoordinates.DEFAULT;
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

    /// Resolves the last USE_MY_METRICS component at each level, without decoding any points.
    int advanceSource(int glyph) {
        for (int depth = 0; depth < GlyphOutlineScratch.MAX_DEPTH; depth++) {
            long start = location(glyph), end = location(glyph + 1);
            if (end - start < 10 || s16(glyf, start) != -1) return glyph;
            int child = scanComponents(start + 10, end, true);
            if (child == -1) return glyph;
            glyph = index(child, count);
        }
        throw new CorruptFontException("Excessive composite metric depth");
    }

    /// Returns the number of component origins or the selected metric source (-1 if absent).
    private int scanComponents(long p, long end, boolean findSource) {
        int flags, n = 0, source = -1;
        do {
            require(p + 4 <= end && ++n <= 65536);
            flags = u16(glyf, p);
            require(Integer.bitCount(flags & 0xc8) <= 1);
            if ((flags & 0x0200) != 0) source = u16(glyf, p + 2);
            p += 4 + ((flags & 1) != 0 ? 4 : 2)
                    + ((flags & 8) != 0 ? 2 : (flags & 64) != 0 ? 4 : (flags & 128) != 0 ? 8 : 0);
            require(p <= end);
        } while ((flags & 32) != 0);
        return findSource ? source : n;
    }

    /// Phantom-point changes relative to the unmodified hmtx or vmtx values.
    int metric(int glyph, boolean vertical, boolean bearing) {
        if (gvar == null) return 0;
        var s = METRIC.get();
        try {
            long p = location(glyph), end = location(glyph+1);
            require(p == end || p+10 <= end);
            int paths = p == end ? 0 : s16(glyf,p);
            require(paths >= -1 && (paths <= 0 || p+10+2L*paths <= end));
            int n = paths < 0 ? scanComponents(p + 10, end, false) : paths == 0 ? 0 : u16(glyf,p+8+2L*paths)+1;
            float bound = 0;
            if (bearing && paths != 0) {
                s.points = s.contours = s.visits = 0;
                decode(glyph,0,s);
                if (s.points > 0) {
                    float extreme = vertical ? s.ys[0] : s.xs[0];
                    for (int i=1;i<s.points;i++)
                        extreme = vertical ? Math.max(extreme,s.ys[i]) : Math.min(extreme,s.xs[i]);
                    bound = extreme - s16(glyf,p+(vertical ? 8 : 2));
                }
            } else gvar.apply(glyph,coords,s,0,0,-1,n);
            var work = s.work(0);
            if (vertical) return Math.round(work.y[n+2] - (bearing ? bound : work.y[n+3]));
            return Math.round((bearing ? bound : work.x[n+1]) - work.x[n]);
        } finally {
            // Release oversized scratch arrays after decoding unusually complex glyphs.
            if (s.xs.length > 4096) METRIC.remove();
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
        if (n > 0) {
            int first = s.points, contour = s.contours;
            simple(p + 10, end, n, s);
            if (gvar != null) gvar.apply(glyph, coords, s, depth, first, contour, s.points-first);
        }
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
            // Some installed fonts set the reserved high bit. It carries no point or delta data.
            int flag = u8(glyf, p++) & 0x7f;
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
        int base = s.points, flags, component = 0;
        Gvar.@Nullable Work offsets = gvar == null ? null :
                gvar.apply(s.stack[depth], coords, s, depth, 0, -1, scanComponents(p, end, false));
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
            if (xy && offsets != null) {
                dx += offsets.x[component];
                dy += offsets.y[component];
            }
            component++;
            if (!xy) {
                int parentPoint = base + index(arg1, start - base);
                int childPoint = start + index(arg2, s.points - start);
                dx = s.xs[parentPoint] - (a * s.xs[childPoint] + c * s.ys[childPoint]);
                dy = s.ys[parentPoint] - (b * s.xs[childPoint] + d * s.ys[childPoint]);
            } else if ((flags & 0x800) != 0) {
                float tx = a * dx + c * dy;
                dy = b * dx + d * dy;
                dx = tx;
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

    /// Conservatively tests a font-unit band before decoding the outline.
    boolean intersects(int glyph, float bottom, float top) {
        if (gvar != null) return true;
        long p = location(glyph);
        return location(glyph + 1) - p >= 10 && s16(glyf, p + 4) <= top && s16(glyf, p + 8) >= bottom;
    }

    /// Centers the control box within a synthesized vertical advance.
    int centeredOrigin(int glyph, int advance, int fallback) {
        long start = location(glyph);
        if (location(glyph + 1) - start < 10 || s16(glyf, start) == 0) return fallback;
        if (gvar == null) {
            int bottom = s16(glyf, start + 4), top = s16(glyf, start + 8);
            return (advance + top + bottom) >> 1;
        }

        // The glyf header describes only the default instance.
        var scratch = METRIC.get();
        try {
            scratch.points = scratch.contours = scratch.visits = 0;
            decode(glyph, 0, scratch);
            if (scratch.points == 0) return fallback;
            float bottom = scratch.ys[0], top = bottom;
            for (int i = 1; i < scratch.points; i++) {
                bottom = Math.min(bottom, scratch.ys[i]);
                top = Math.max(top, scratch.ys[i]);
            }
            return (advance + Math.round(top) + Math.round(bottom)) >> 1;
        } finally {
            if (scratch.xs.length > 4096) METRIC.remove();
        }
    }

    /// Returns the stored top edge without decoding an outline.
    int yMax(int glyph, int fallback) {
        long start = location(glyph);
        return location(glyph + 1) - start >= 10 && s16(glyf, start) != 0 ? s16(glyf, start + 8) : fallback;
    }

}
