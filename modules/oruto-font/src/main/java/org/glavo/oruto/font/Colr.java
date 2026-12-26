package org.glavo.oruto.font;

import org.glavo.oruto.base.resource.VariationCoordinates;
import static org.glavo.oruto.font.internal.Bytes.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.font.color.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Bounded depth-first traversal of immutable COLR tables.
@NotNullByDefault
final class Colr {
    /// Normalized coordinates for variable paint records.
    private final VariationCoordinates coords;

    /// Adds deltas in the encoded units before conversion to floating point.
    private int delta(long base, int field) {
        if (base == 0xffffffffL || coords.isDefault()) return 0;
        long store = u32(t, 30);
        return store == 0 ? 0 : VariationStore.mappedDelta(t, store, u32(t, 26), base + field, coords);
    }

    /// Shared source and palette selection.
    private final MemorySegment t;
    /// Total glyph count from maxp for validating referenced layer and clip glyph IDs.
    private final int glyphCount;
    /// Optional palette for foreground-only fonts.
    private final @Nullable ColorPalette palette;
    /// Caller-selected palette.
    private final int choice;
    /// Current text color.
    private final Color foreground;
    /// Visitor for this traversal.
    private final ColrPainter out;
    /// Active paint offsets for cycle detection.
    private final long[] stack = new long[64];
    /// Caps exponential DAG expansion.
    private int remaining = 100_000;

    /// Starts an independent traversal.
    Colr(MemorySegment t, VariationCoordinates coords, int glyphCount, @Nullable ColorPalette palette, int choice, Color foreground, ColrPainter out) {
        this.t = t;
        this.coords = coords;
        this.glyphCount = glyphCount;
        this.palette = palette;
        this.choice = choice;
        this.foreground = foreground;
        this.out = out;
    }

    /// Returns a positive v1 paint address or a negated v0 record address.
    static long find(MemorySegment t, int id) {
        int version = u16(t, 0);
        require(version <= 1);
        for (int v = version; v >= 0; v--) {
            long base = u32(t, v == 1 ? 14 : 4);
            if (base == 0) continue;
            long lo = 0, hi = v == 1 ? u32(t, base) : u16(t, 2);
            long start = base + v * 4;
            range(t, start, hi * 6);
            while (lo < hi) {
                long mid = (lo + hi) >>> 1, p = start + 6 * mid;
                int key = u16(t, p);
                if (key < id) lo = mid + 1;
                else if (key > id) hi = mid;
                else {
                    if (v == 1) {
                        long delta = u32(t, p + 2);
                        require(delta > 0);
                        return base + delta;
                    }
                    return -p;
                }
            }
        }
        return 0;
    }

    /// Resolves an optional v1 clip box.
    private boolean clip(int id) {
        long base = u32(t, 22);
        if (base == 0) return false;
        require(u8(t, base) == 1);
        long count = u32(t, base+1);
        range(t, base+5, count * 7);
        long lo = 0, hi = count;
        while (lo < hi) {
            long mid = (lo + hi) >>> 1;
            long p = base + 5 + mid * 7;
            if (id < u16(t, p)) hi = mid;
            else if (id > u16(t, p + 2)) lo = mid + 1;
            else {
                long b = p24(base, p + 4);
                require(u8(t, b) == 1 || u8(t, b) == 2);
                int x = s16(t, b + 1), y = s16(t, b + 3), r = s16(t, b + 5), h = s16(t, b + 7);
                if (u8(t, b) == 2) {
                    long baseIndex = u32(t, b + 9);
                    x += delta(baseIndex, 0);
                    y += delta(baseIndex, 1);
                    r += delta(baseIndex, 2);
                    h += delta(baseIndex, 3);
                }
                require(r >= x && h >= y);
                out.pushClipRect(Rect.ofLTRB(x, y, r, h));
                return true;
            }
        }
        return false;
    }

    /// Paints either a layer sequence or a paint graph.
    boolean glyph(int id, int depth) {
        long p = find(t, id);
        if (p == 0) return false;
        if (p < 0) {
            if (depth > 0) return false;
            int first = u16(t, 2-p), n = u16(t, 4-p);
            require(first + n <= u16(t, 12));
            for (int i = 0; i < n; i++) {
                long q = u32(t, 8) + 4L * (first+i);
                out.pushClipGlyph(index(u16(t, q), glyphCount));
                try { out.fillSolid(color(u16(t, q+2), 1)); }
                finally { out.popClip(); }
            }
        } else {
            boolean clipped = depth == 0 && clip(id);
            try { paint(p, depth); }
            finally { if (clipped) out.popClip(); }
        }
        return true;
    }

    /// Reads a required unsigned relative address.
    private long p24(long base, long field) {
        int delta = u24(t, field);
        require(delta > 0);
        return base + delta;
    }

    /// Reads F2Dot14.
    private float fraction(long p, long base, int field) {
        return (s16(t, p) + delta(base, field)) / 16384f;
    }

    /// Reads a variable 16.16 transform coefficient.
    private float fixed(long p, long base, int field) {
        return (float) ((word(t, p + 4L * field) + (double) delta(base, field)) / 65536);
    }

    /// Reads a variable coordinate pair.
    private Point point(long p, long base, int field) {
        return new Point(s16(t, p) + delta(base, field), s16(t, p + 2) + delta(base, field + 1));
    }

    /// Resolves a foreground or palette color.
    private Color color(int i, float alpha) {
        require(i == 65535 || palette != null);
        Color c = i == 65535 ? foreground : palette.color(choice, i);
        return alpha >= 1 ? c : Color.of(c.space(), c.c0(), c.c1(), c.c2(), c.alpha() * Math.max(0, alpha));
    }

    /// Static design coordinates of either constant or variable stops.
    @NotNullByDefault
    private final class Stops implements ColrColorLine {
        /// First stop address.
        private final long p;
        /// Record width in bytes.
        private final int stride;

        /// Resolves immutable colors once for allocation-free random access.
        private final Color @Unmodifiable [] colors;

        /// Validates the complete array.
        Stops(long line, int stride) {
            p = line + 3;
            this.stride = stride;
            int count = stopCount();
            range(t, p, (long) stride * count);
            remaining -= count;
            require(remaining >= 0);
            colors = new Color[count];
            for (int i = 0; i < count; i++) {
                long q = p + i * stride;
                colors[i] = color(u16(t, q+2), fraction(q+4, stride == 10 ? u32(t, q+6) : 0xffffffffL, 1));
            }
        }

        /// Number of entries.
        public int stopCount() { return u16(t, p-2); }

        /// Position of one stop.
        public float stopOffset(int i) {
            long q = p + index(i, stopCount()) * stride;
            return fraction(q, stride == 10 ? u32(t, q+6) : 0xffffffffL, 0);
        }

        /// Resolved color.
        public Color stopColor(int i) {
            return colors[index(i, colors.length)];
        }
    }

    /// Decodes all affine paint variants at the current design position.
    private Affine transform(int op, long p, boolean variable) {
        if (op == 12) {
            long q = p24(p-4, p);
            long base = variable ? u32(t, q + 24) : 0xffffffffL;
            return new Affine(fixed(q, base, 0), fixed(q, base, 2), fixed(q, base, 4),
                    fixed(q, base, 1), fixed(q, base, 3), fixed(q, base, 5));
        }
        boolean pair = op < 20 || op >= 28;
        int fields = (pair ? 2 : 1) + (op != 14 && op % 4 != 0 ? 2 : 0);
        long base = variable ? u32(t, p + 2 * fields) : 0xffffffffL;
        if (op == 14) return Affine.translate(s16(t, p) + delta(base, 0), s16(t, p+2) + delta(base, 1));
        Affine m;
        if (op < 24) m = Affine.scale(fraction(p, base, 0), pair ? fraction(p+2, base, 1) : fraction(p, base, 0));
        else if (op < 28) m = Affine.rotate((float) (fraction(p, base, 0) * Math.PI));
        else m = Affine.skew((float) -Math.tan(fraction(p, base, 0) * Math.PI), (float) Math.tan(fraction(p+2, base, 1) * Math.PI));
        if (op % 4 == 0) return m;
        Point center = point(p + (pair ? 4 : 2), base, fields - 2);
        return Affine.translate(center.x(), center.y()).multiply(m)
                .multiply(Affine.translate(-center.x(), -center.y()));
    }

    /// Dispatches a paint and always balances visitor scopes on failure.
    private void paint(long p, int depth) {
        require(depth < stack.length && --remaining >= 0);
        for (int i = 0; i < depth; i++) require(stack[i] != p);
        stack[depth++] = p;
        int format = u8(t, p);
        int op = format == 1 || format == 11 ? format : format & ~1;
        require(format <= 32);
        switch (op) {
            case 1 -> {
                long list = u32(t, 18), first = u32(t, p+2);
                int n = u8(t, p+1);
                require(list > 0 && first + n <= u32(t, list));
                for (int i = 0; i < n; i++) {
                    long delta = u32(t, list + 4 + (first + i) * 4);
                    require(delta > 0);
                    paint(list + delta, depth);
                }
            }
            case 2 -> out.fillSolid(color(u16(t, p+1), fraction(p+3, format == 3 ? u32(t, p+5) : 0xffffffffL, 0)));
            case 4, 6, 8 -> {
                long q = p24(p, p+1);
                ColrExtend extend = ColrExtend.values()[index(u8(t, q), 3)];
                var line = new Stops(q, format == op ? 6 : 10);
                long base = format == op ? 0xffffffffL : u32(t, p + (op == 8 ? 12 : 16));
                if (op == 4) out.fillLinearGradient(point(p+4, base, 0), point(p+8, base, 2), point(p+12, base, 4), extend, line);
                else if (op == 6) out.fillRadialGradient(point(p+4, base, 0), Math.max(0, u16(t, p+8) + delta(base, 2)), point(p+10, base, 3),
                        Math.max(0, u16(t, p+14) + delta(base, 5)), extend, line);
                else out.fillSweepGradient(point(p+4, base, 0), (1+fraction(p+8, base, 2))*180, (1+fraction(p+10, base, 3))*180, extend, line);
            }
            case 10 -> {
                out.pushClipGlyph(index(u16(t, p + 4), glyphCount));
                try { paint(p24(p, p+1), depth); }
                finally { out.popClip(); }
            }
            case 11 -> require(glyph(u16(t, p+1), depth));
            case 32 -> {
                var modes = ColrCompositeMode.values();
                var mode = modes[index(u8(t, p+4), modes.length)];
                out.pushLayer(ColrCompositeMode.SRC_OVER);
                try {
                    paint(p24(p, p+5), depth);
                    out.pushLayer(mode);
                    try { paint(p24(p, p+1), depth); }
                    finally { out.popLayer(); }
                } finally { out.popLayer(); }
            }
            default -> {
                require(op >= 12 && op <= 30);
                out.pushTransform(transform(op, p+4, format != op));
                try { paint(p24(p, p+1), depth); }
                finally { out.popTransform(); }
            }
        }
    }
}
