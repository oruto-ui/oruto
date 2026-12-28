package org.glavo.oruto.font;

import org.glavo.oruto.font.internal.hint.*;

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
                decode(glyph,0,s,null);
                if (s.points > 0) {
                    float extreme = vertical ? s.ys[0] : s.xs[0];
                    for (int i=1;i<s.points;i++)
                        extreme = vertical ? Math.max(extreme,s.ys[i]) : Math.min(extreme,s.xs[i]);
                    bound = extreme - s16(glyf,p+(vertical ? 8 : 2));
                }
            } else gvar.apply(glyph,coords,s,0,0,-1,n,false);
            var work = s.work(0);
            if (vertical) return Math.round(work.y[n+2] - (bearing ? bound : work.y[n+3]));
            return Math.round((bearing ? bound : work.x[n+1]) - work.x[n]);
        } finally {
            // Release oversized scratch arrays after decoding unusually complex glyphs.
            if (s.xs.length > 4096) METRIC.remove();
        }
    }

    /// Returns the stored left edge without decoding an outline, or zero for empty glyphs.
    int xMin(int glyph) {
        long start = location(glyph);
        return location(glyph + 1) - start < 10 ? 0 : s16(glyf, start + 2);
    }

    /// Returns the gvar horizontal delta of phantom point 0 in design units.
    int leftPhantomDelta(int glyph) {
        if (gvar == null) return 0;
        var s = METRIC.get();
        try {
            long p = location(glyph), end = location(glyph + 1);
            require(p == end || p + 10 <= end);
            int paths = p == end ? 0 : s16(glyf, p);
            require(paths >= -1 && (paths <= 0 || p + 10 + 2L * paths <= end));
            int n = paths < 0 ? scanComponents(p + 10, end, false) : paths == 0 ? 0 : u16(glyf, p + 8 + 2L * paths) + 1;
            gvar.apply(glyph, coords, s, 0, 0, -1, n, false);
            return Math.round(s.work(0).x[n]);
        } finally {
            if (s.xs.length > 4096) METRIC.remove();
        }
    }

    /// Short locations count pairs of bytes.
    private long location(int glyph) {
        return format == 0 ? 2L * u16(loca, glyph * 2) : u32(loca, glyph * 4);
    }

    /// Fully validates the requested outline before exposing any callbacks.
    boolean emit(int glyph, float scale, boolean flip, GlyphOutlineSink sink, GlyphOutlineScratch s) {
        if (!loadDesign(glyph, s, false)) return false;
        s.replay(scale, flip ? -scale : scale, sink);
        return true;
    }

    /// Decodes explicit vertices without running the native glyph program.
    boolean loadDesign(int glyph, GlyphOutlineScratch s, boolean light) {
        s.points = s.contours = s.visits = 0;
        s.overlap = false;
        decode(glyph, 0, s, null, light);
        return s.contours != 0;
    }

    /// Replays fitted control points before constructing implicit quadratic midpoints.
    boolean emitLight(FontFace origin, int glyph, int cp, float size, LightMetrics metrics, boolean flip,
                      GlyphOutlineSink sink, GlyphOutlineScratch s) {
        if (!loadDesign(glyph, s, true)) return false;
        int em = origin.unitsPerEm();
        int shift = origin.leftSideBearing(s.lightSource) - s.lightLeft;
        if (shift != 0) {
            for (int i = 0; i < s.points; i++) s.xs[i] += shift;
        }
        if (s.lightHinter == null) s.lightHinter = new LightHinter();
        if (!s.lightHinter.fit(s, metrics, em, size, cp)) {
            float scale = size / em;
            s.replay(scale, flip ? -scale : scale, sink);
            return true;
        }
        if (s.overlap || coincidentContours(s)) sink.overlappingContours();
        s.replay(1 / 64f, flip ? -1 / 64f : 1 / 64f, sink);
        return true;
    }

    /// Checks only instruction lengths and component flags, leaving outline validation to decoding.
    boolean hasInstructions() {
        for (int glyph = 0; glyph < count; glyph++) {
            long p = location(glyph), end = location(glyph + 1);
            if (p + 10 > end) continue;
            int n = s16(glyf, p);
            p += 10;
            if (n >= 0) {
                p += 2L * n;
                if (p + 2 <= end && u16(glyf, p) != 0) return true;
            } else {
                while (p + 4 <= end) {
                    int flags = u16(glyf, p);
                    if ((flags & 256) != 0) return true;
                    if ((flags & 32) == 0) break;
                    p += 4 + ((flags & 1) != 0 ? 4 : 2)
                            + ((flags & 8) != 0 ? 2 : (flags & 64) != 0 ? 4 : (flags & 128) != 0 ? 8 : 0);
                }
            }
        }
        return false;
    }

    /// Scales explicit points and component offsets before constructing implicit curve midpoints.
    boolean emitUnhintedRasterOutline(FontFace face, int glyph, int scale, GlyphOutlineSink sink, GlyphOutlineScratch s) {
        if (s.hintState == null) s.hintState = new TrueTypeHintState(GlyphOutlineScratch.MAX_DEPTH);
        var hint = java.util.Objects.requireNonNull(s.hintState);
        hint.beginUnhinted(scale);
        s.points = s.contours = s.visits = 0;
        s.overlap = false;
        try {
            decode(glyph, 0, s, face);
        } finally {
            hint.release();
        }
        if (s.contours == 0) return false;
        if (s.overlap || coincidentContours(s)) sink.overlappingContours();
        s.replay(1 / 64f, -1 / 64f, sink);
        return true;
    }

    /// Returns 1 when fitted contours are emitted, 0 for a valid empty glyph, or -1 to fall back unhinted.
    int tryEmitHinted(FontFace face, int glyph, boolean flip, boolean allowUninstructed,
                      GlyphOutlineSink sink, GlyphOutlineScratch s) {
        var hint = java.util.Objects.requireNonNull(s.hintState);
        s.points = s.contours = s.visits = 0;
        s.overlap = false;
        boolean fitted;
        try {
            decode(glyph, 0, s, face);
            fitted = allowUninstructed || hint.instructed
                    || face.hasTable(TableTag.FPGM) || face.hasTable(TableTag.PREP);
        } catch (HintFailure ignored) {
            fitted = false;
        } finally {
            hint.release();
        }
        if (!fitted) return -1;
        hint.fitted = !hint.componentFallback;
        if (s.contours == 0) return 0;
        hint.originApplied = true;
        if (s.overlap || coincidentContours(s)) sink.overlappingContours();
        s.replay(1 / 64f, flip ? -1 / 64f : 1 / 64f, sink);
        return 1;
    }

    /// Detects coincident contours introduced by fitting even in fonts without overlap flags.
    private static boolean coincidentContours(GlyphOutlineScratch s) {
        // Cap comparisons on complex outlines. Explicit overlap flags always take precedence.
        int budget = 4096;
        for (int i = 1; i < s.contours; i++) {
            int start = s.endPts[i - 1] + 1, length = s.endPts[i] + 1 - start;
            // A closed path through fewer than three points cannot enclose ink.
            if (length < 3) continue;
            for (int j = 0, other = 0; j < i; other = s.endPts[j++] + 1) {
                if (--budget < 0) return false;
                if (s.endPts[j] + 1 - other != length) continue;
                int k = 0;
                while (k < length && s.xs[start + k] == s.xs[other + k] && s.ys[start + k] == s.ys[other + k]
                        && ((s.flags[start + k] ^ s.flags[other + k]) & 1) == 0) {
                    if (--budget < 0) return false;
                    k++;
                }
                if (k == length) return true;
            }
        }
        return false;
    }

    /// Hinted components round each matrix product to a signed 26.6 unit before summing.
    private static float transform(float a, float x, float b, float y, boolean hinted) {
        if (!hinted) return a * x + b * y;
        double u = (double) a * x, v = (double) b * y;
        return (float) (Math.copySign(Math.floor(Math.abs(u) + .5), u)
                + Math.copySign(Math.floor(Math.abs(v) + .5), v));
    }

    /// Bounds both recursion depth and total work on branching composite graphs.
    private void decode(int glyph, int depth, GlyphOutlineScratch s, @Nullable FontFace face) {
        decode(glyph, depth, s, face, false);
    }

    /// Propagates the automatic hinter's design grid through nested components.
    private void decode(int glyph, int depth, GlyphOutlineScratch s, @Nullable FontFace face, boolean light) {
        require(glyph < count && depth < s.stack.length && ++s.visits <= 65536);
        for (int i = 0; i < depth; i++) require(s.stack[i] != glyph);
        s.stack[depth] = glyph;
        long p = location(glyph), end = location(glyph + 1);
        if (light) {
            s.lightSource = glyph;
            s.lightLeft = 0;
        }
        if (p == end) {
            if (face != null) face.phantomPoints(java.util.Objects.requireNonNull(s.hintState), depth, glyph,
                    0, 0, null, 0);
            return;
        }
        require(p + 10 <= end);
        if (light) s.lightLeft = s16(glyf, p + 2);
        int n = s16(glyf, p), first = s.points, contour = s.contours;
        long instructions = p + 10 + 2L * n;
        Gvar.@Nullable Work deltas = null;
        if (n == -1) instructions = composite(p + 10, end, depth, s, face, light);
        else {
            require(n >= 0);
            if (n > 0) simple(p + 10, end, n, s);
            else if (instructions < end) skipInstructions(instructions, end);
            int points = s.points - first;
            if (gvar != null) {
                deltas = gvar.apply(glyph, coords, s, depth, first, contour, points, face != null || light);
                if (light) {
                    s.lightLeft += Math.round(deltas.x[points]);
                    // Autofit consumes whole font units after variation interpolation.
                    for (int j = 0; j < points; j++) {
                        s.xs[first + j] += Math.round(deltas.x[j]);
                        s.ys[first + j] += Math.round(deltas.y[j]);
                    }
                }
            }
            if (face != null) face.phantomPoints(java.util.Objects.requireNonNull(s.hintState), depth, glyph,
                    s16(glyf, p + 2), s16(glyf, p + 8), deltas, points);
        }
        if (face != null) fit(s, first, contour, depth, n == -1, deltas, instructions,
                instructions == end ? 0 : u16(glyf, instructions));
    }

    /// Converts decoder coordinates at the VM boundary, retaining the parent's completed points.
    private void fit(GlyphOutlineScratch s, int base, int contour, int depth, boolean composite,
                     Gvar.@Nullable Work deltas, long instructions, int length) {
        var hint = java.util.Objects.requireNonNull(s.hintState);
        hint.prepare(base, s.points - base, s.endPts, contour, s.contours - contour);
        loadPoints(s, hint, base, composite, deltas);
        int origin = hint.fit(glyf, instructions + 2, length, depth, composite);
        // The decoder still owns the original point positions and flags until this copy.
        if (hint.discarded) loadPoints(s, hint, base, false, deltas);
        for (int i = base; i < s.points; i++) {
            s.xs[i] = hint.x(i - base) - origin;
            s.ys[i] = hint.y(i - base);
            s.flags[i] = hint.flag(i - base);
        }
    }

    /// Loads the complete local point range, including the original curve flags.
    private static void loadPoints(GlyphOutlineScratch s, TrueTypeHintState hint, int base,
                                   boolean composite, Gvar.@Nullable Work deltas) {
        for (int i = base; i < s.points; i++) {
            int j = i - base;
            if (deltas == null) {
                hint.point(j, Math.round(s.xs[i]), Math.round(s.ys[i]), s.flags[i], composite);
            } else {
                hint.variedPoint(j, (double) s.xs[i] + deltas.x[j], (double) s.ys[i] + deltas.y[j], s.flags[i]);
            }
        }
    }

    /// Checks the instruction extent before any bytecode is consumed.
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
            if (i == s.points && (flag & 0x40) != 0) s.overlap = true;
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
    private long composite(long p, long end, int depth, GlyphOutlineScratch s, @Nullable FontFace face,
                           boolean light) {
        int base = s.points, flags, component = 0;
        int parts = gvar == null ? 0 : scanComponents(p, end, false);
        Gvar.@Nullable Work offsets = gvar == null ? null :
                gvar.apply(s.stack[depth], coords, s, depth, 0, -1, parts, light);
        @Nullable var hint = face == null ? null : s.hintState;
        if (face != null && hint != null) face.phantomPoints(hint, depth, s.stack[depth],
                s16(glyf, p - 8), s16(glyf, p - 2), offsets, parts);
        int source = s.stack[depth], left = s.lightLeft;
        if (light && offsets != null) left += Math.round(offsets.x[parts]);
        boolean instructions = false;
        do {
            require(p + 4 <= end);
            flags = u16(glyf, p);
            if ((flags & 0x400) != 0) s.overlap = true;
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
            decode(child, depth + 1, s, face, light);
            if ((flags & 0x200) != 0) {
                if (hint != null) hint.inherit(depth);
                if (light) {
                    source = s.lightSource;
                    left = s.lightLeft;
                }
            }
            float dx = arg1, dy = arg2;
            if (xy && offsets != null) {
                dx += light ? Math.round(offsets.x[component]) : offsets.x[component];
                dy += light ? Math.round(offsets.y[component]) : offsets.y[component];
            }
            component++;
            if (!xy) {
                int parentPoint = base + index(arg1, start - base);
                int childPoint = start + index(arg2, s.points - start);
                dx = s.xs[parentPoint] - transform(a, s.xs[childPoint], c, s.ys[childPoint], light || hint != null);
                dy = s.ys[parentPoint] - transform(b, s.xs[childPoint], d, s.ys[childPoint], light || hint != null);
            } else if ((flags & 0x800) != 0) {
                float tx = a * dx + c * dy;
                dy = b * dx + d * dy;
                dx = tx;
            }
            if (hint != null && xy) {
                dx = hint.offset(Math.round(dx), (flags & 4) != 0, true);
                dy = hint.offset(Math.round(dy), (flags & 4) != 0, false);
            }
            for (int i = start; i < s.points; i++) {
                float x = s.xs[i], y = s.ys[i];
                s.xs[i] = transform(a, x, c, y, light || hint != null) + dx;
                s.ys[i] = transform(b, x, d, y, light || hint != null) + dy;
            }
            instructions |= (flags & 256) != 0;
        } while ((flags & 32) != 0);
        if (light) {
            s.lightSource = source;
            s.lightLeft = left;
        }
        if (instructions) skipInstructions(p, end);
        return instructions ? p : end;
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
            decode(glyph, 0, scratch, null);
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
