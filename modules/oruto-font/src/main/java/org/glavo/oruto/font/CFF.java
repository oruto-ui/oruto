package org.glavo.oruto.font;

import static org.glavo.oruto.font.internal.Bytes.*;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.font.internal.hint.CFFHintMap;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.jetbrains.annotations.NotNullByDefault;

/// Reusable Type 2 interpreter for CFF and default-instance CFF2.
@NotNullByDefault
final class CFF {
    /// 16.16 scale from design units to 26.6 mask coordinates, or zero for ordinary outlines.
    private int rasterScale;
    /// Whether fitted points are emitted on the 26.6 grid and whether the caller uses screen Y.
    private boolean smoothGrid, flipY;
    /// Optional map shared across masks and subroutine calls.
    private @Nullable CFFHintMap hints;
    /// Current table, detached on exit.
    private MemorySegment data = MemorySegment.NULL;
    /// DICT and Type 2 operand stack.
    private final double[] s = new double[513];
    /// Type 2 transient array, scoped to the current glyph.
    private final double[] transientValues = new double[32];
    /// Per-glyph deterministic random state.
    private int seed;
    /// Byte cursor, limit and remaining instruction budget.
    private long pos, end, budget;
    /// Offsets relative to the CFF table.
    private long global, local, chars, fdArray, select, store, privateStart, privateSize;
    /// Stack height, hint count and variation data index.
    private int n, stems, vs;
    /// Current point and font-to-screen matrix.
    private double x, y, a, b, c, d, tx, ty;
    /// Contour origin before fitting.
    private double startX, startY;
    /// Device coordinates of the pending or active move.
    private float startColumn, startRow;
    /// A line back to the origin can be fitted differently after a mask change.
    private boolean pendingReturn;
    /// Format and contour state.
    private boolean modern, open, width;
    /// Last device point, including the pending origin of a new contour.
    private float lastX, lastY;
    /// Whether this contour has started and whether the glyph has any contours.
    private boolean drawing, drawn;

    /// Reads an INDEX count.
    private long count(long p) {
        return modern ? u32(data, p) : u16(data, p);
    }

    /// Absolute boundary of an INDEX element, including the sentinel.
    private long boundary(long p, long i) {
        long size = count(p);
        require(i >= 0 && i <= size);
        long start = p + (modern ? 4 : 2);
        if (size == 0) return start;
        int bytes = u8(data, start++);
        require(bytes >= 1 && bytes <= 4);
        long base = start + (size + 1) * bytes;
        long delta = 0;
        for (int j = 0; j < bytes; j++) delta = delta * 256 + u8(data, start + i * bytes + j);
        require(delta > 0 && (i != 0 || delta == 1));
        range(data, base, delta - 1);
        return base + delta - 1;
    }

    /// Selects a bounded DICT or CharString.
    private void select(long p, long i) {
        pos = boundary(p, i);
        end = boundary(p, i + 1);
        require(pos <= end);
    }

    /// Reads one byte inside the current program.
    private int read() {
        require(pos < end);
        return u8(data, pos++);
    }

    /// Reads a packed real without strings or temporary buffers.
    private double real() {
        double value = 0;
        int power = 0, exponent = 0, sign = 1, es = 1;
        boolean fraction = false, exp = false;
        for (int i = 0; i < 64; i++) {
            int pair = read();
            for (int shift = 4; shift >= 0; shift -= 4) {
                int k = (pair >> shift) & 15;
                if (k == 15) return sign * value * Math.pow(10, power + es * exponent);
                if (k == 14) sign = -1;
                else if (k == 10) fraction = true;
                else if (k == 11 || k == 12) {
                    exp = true;
                    es = k == 12 ? -1 : 1;
                } else {
                    require(k < 10 && exponent < 1000);
                    if (exp) exponent = exponent * 10 + k;
                    else {
                        value = value * 10 + k;
                        if (fraction) power--;
                    }
                }
            }
        }
        throw new CorruptFontException("Unterminated real");
    }

    /// Decodes a DICT integer or real, or a Type 2 integer or fixed-point value.
    private void number(int op, boolean dict) {
        require(n < (modern ? s.length : 48));
        double v;
        if (op == 28) v = (short) (read() << 8 | read());
        else if (dict && op == 30) v = real();
        else if (op == (dict ? 29 : 255)) {
            v = read() << 24 | read() << 16 | read() << 8 | read();
            if (!dict) v /= 65536;
        } else if (op <= 246) v = op - 139;
        else if (op <= 250) v = (op - 247) * 256 + read() + 108;
        else v = -(op - 251) * 256 - read() - 108;
        require(Double.isFinite(v));
        s[n++] = v;
    }

    /// Validates integral operands before using them as indices.
    private int integer(int i) {
        require(i >= 0 && i < n && s[i] == (int) s[i]);
        return (int) s[i];
    }

    /// Coordinates for the current invocation.
    private VariationCoordinates coords = VariationCoordinates.DEFAULT;

    /// Blends consecutive delta sets with the current vsindex region list.
    private void blend() {
        int size = integer(n - 1);
        require(store > 0 && size > 0);
        long p = store + 2;
        require(u16(data, p) == 1);
        index(vs, u16(data, p + 6));
        long off = u32(data, p + 8L + 4L * vs);
        long item = p + off;
        int regions = off == 0 ? 0 : u16(data, item + 4);
        long extra = 1L + (long) size * regions;
        require(extra + size <= n);
        n -= (int) extra;
        if (!coords.isDefault() && regions > 0) {
            for (int j = 0; j < regions; j++) {
                float weight = VariationStore.scalar(data, p, item, j, coords);
                for (int i = 0; i < size; i++) s[n - size + i] += weight * s[n + i * regions + j];
            }
        }
    }

    /// Collects addressing operators and composes a per-FD matrix with the top matrix.
    private void dict() {
        n = 0;
        while (pos < end) {
            int op = read();
            if (op >= 28) {
                require(op != 31 && op != 255);
                number(op, true);
                continue;
            }
            if (op == 12) op = 1200 + read();
            if (hints != null) hints.parameter(op, s, n);
            switch (op) {
                case 17 -> chars = integer(0);
                case 18 -> {
                    privateSize = integer(0);
                    privateStart = integer(1);
                    range(data, privateStart, privateSize);
                }
                case 19 -> {
                    int offset = integer(0);
                    require(offset >= 0);
                    local = privateStart + offset;
                    boundary(local, count(local));
                }
                case 22 -> vs = integer(0);
                case 23 -> {
                    blend();
                    continue;
                }
                case 24 -> {
                    store = integer(0);
                    range(data, store, 10);
                }
                case 1236 -> fdArray = integer(0);
                case 1237 -> select = integer(0);
                case 1207 -> {
                    require(n == 6);
                    double aa = a, bb = b;
                    tx += a * s[4] + c * s[5];
                    ty += b * s[4] + d * s[5];
                    a = a * s[0] + c * s[1];
                    b = b * s[0] + d * s[1];
                    c = aa * s[2] + c * s[3];
                    d = bb * s[2] + d * s[3];
                    matrix = true;
                }
                default -> { }
            }
            n = 0;
        }
        require(n == 0);
    }

    /// Whether the top or selected font dictionary supplied an explicit matrix.
    private boolean matrix;

    /// Locates the CID font dictionary by glyph range.
    private int fd(int glyph) {
        if (select == 0) return 0;
        int format = u8(data, select);
        if (format == 0) return u8(data, select + 1 + glyph);
        require(format == 3 || format == 4);
        boolean wide = format == 4;
        long hi = wide ? u32(data, select + 1) : u16(data, select + 1);
        int stride = wide ? 6 : 3;
        long start = select + (wide ? 5 : 3), lo = 0;
        long sentinel = start + hi * stride;
        require((wide ? u32(data, sentinel) : u16(data, sentinel)) > glyph);
        while (lo < hi) {
            long mid = (lo + hi) >>> 1, r = start + mid * stride;
            if ((wide ? u32(data, r) : u16(data, r)) <= glyph) lo = mid + 1;
            else hi = mid;
        }
        require(lo > 0);
        long p = start + (lo - 1) * stride;
        return wide ? u16(data, p + 4) : u8(data, p + 2);
    }

    /// Opens an outline, resolving subroutine indices without creating table slices.
    boolean emit(MemorySegment table, int glyph, float size, boolean flip, GlyphOutlineSink sink,
                 VariationCoordinates coords, @Nullable CFFHintMap map, OutlineHinting hinting, int rasterScale) {
        this.rasterScale = rasterScale;
        flipY = flip;
        smoothGrid = false;
        this.coords = coords;
        data = table;
        try {
            modern = u8(data, 0) == 2;
            require(modern || u8(data, 0) == 1);
            long header = u8(data, 2);
            require(header >= (modern ? 5 : 4));
            global = local = chars = fdArray = select = store = privateStart = privateSize = 0;
            a = size;
            d = flip ? -size : size;
            x = y = tx = ty = b = c = 0;
            vs = stems = 0;
            seed = glyph + 1;
            java.util.Arrays.fill(transientValues, 0);
            open = drawing = drawn = pendingReturn = matrix = false;
            width = !modern;
            if (modern) {
                pos = header;
                global = end = header + u16(data, 3);
            } else {
                int off = u8(data, 3);
                require(off >= 1 && off <= 4 && count(header) == 1);
                long top = boundary(header, 1);
                select(top, 0);
                long strings = boundary(top, count(top));
                global = boundary(strings, count(strings));
            }
            boundary(global, count(global));
            dict();
            require(fdArray >= 0 && select >= 0 && (select == 0 || fdArray != 0));
            if (fdArray != 0) {
                select(fdArray, fd(glyph));
                dict();
            }
            // A subfont can supply the entire transform when the top dictionary omits it.
            if (!matrix) {
                a /= 1000;
                d /= 1000;
            }
            pos = privateStart;
            end = pos + privateSize;
            if (map != null && b == 0 && d != 0) {
                hints = map;
                smoothGrid = hinting == OutlineHinting.AUTO_LIGHT && c == 0;
                map.reset(Math.abs(d), d < 0 ? -ty : ty, hinting != OutlineHinting.STRONG);
                if (smoothGrid) map.useDeviceScale();
            }
            dict();
            require(chars > 0);
            select(chars, glyph);
            budget = 1_000_000;
            run(sink, 0);
            if (drawing) sink.closePath();
            return drawn;
        } finally {
            hints = null;
            data = MemorySegment.NULL;
            coords = VariationCoordinates.DEFAULT;
        }
    }

    /// Keeps design and hinted geometry independent of mask quantization.
    private float coordinate(float value) {
        require(Float.isFinite(value));
        if (rasterScale == 0) return value;
        double rounded = Math.copySign(Math.floor(Math.abs(value) + .5), value);
        double magnitude = Math.abs(rounded) * rasterScale / 65536;
        return (float) Math.copySign(Math.floor(magnitude + .5) / 64, value);
    }

    /// Transformed horizontal position.
    private float px(double x, double y) {
        float v = (float) (a * x + c * y + tx);
        return coordinate(v);
    }

    /// Transformed vertical position.
    private float py(double x, double y) {
        float v = hints == null ? (float) (b * x + d * y + ty)
                : (float) (d < 0 ? -hints.mapY(y) : hints.mapY(y));
        return coordinate(v);
    }

    /// Quantizes after comparing segments so nearby points keep their original topology.
    private float outputCoordinate(float value) {
        return smoothGrid ? (float) (Math.floor(value * 64.0) / 64) : value;
    }

    /// Floors in font coordinates before applying the requested Y direction.
    private float outputY(float value) {
        return flipY ? -outputCoordinate(-value) : outputCoordinate(value);
    }

    /// Whether the current contour explicitly repeats its first point before device quantization.
    boolean repeatsStart() {
        return !pendingReturn && lastX == startColumn && lastY == startRow;
    }

    /// Defers a move until the first segment and keeps intermediate returns to the origin.
    private void prepareSegment(GlyphOutlineSink sink) {
        if (!drawing) {
            sink.moveTo(outputCoordinate(lastX), outputY(lastY));
            drawn = drawing = true;
        } else if (pendingReturn) {
            sink.lineTo(outputCoordinate(lastX), outputY(lastY));
            pendingReturn = false;
        }
    }

    /// Emits one relative cubic.
    private void curve(GlyphOutlineSink sink, double u, double v, double w, double h, double dx, double dy) {
        prepareSegment(sink);
        double x1 = x + u, y1 = y + v, x2 = x1 + w, y2 = y1 + h;
        x = x2 + dx;
        y = y2 + dy;
        lastX = px(x, y);
        lastY = py(x, y);
        sink.cubicTo(outputCoordinate(px(x1, y1)), outputY(py(x1, y1)),
                outputCoordinate(px(x2, y2)), outputY(py(x2, y2)), outputCoordinate(lastX), outputY(lastY));
    }

    /// Emits a six-operand cubic.
    private void cubic(GlyphOutlineSink sink, int i) {
        curve(sink, s[i], s[i+1], s[i+2], s[i+3], s[i+4], s[i+5]);
    }

    /// Emits a relative line.
    private void line(GlyphOutlineSink sink, double dx, double dy) {
        x += dx;
        y += dy;
        float u = px(x, y), v = py(x, y);
        // A mask change can separate identical design points or collapse distinct ones.
        if (u == lastX && v == lastY) return;
        prepareSegment(sink);
        lastX = u;
        lastY = v;
        // A closing line uses the original move's hint map. Let closePath join it to that point.
        pendingReturn = x == startX && y == startY && v != startRow;
        if (!pendingReturn) sink.lineTo(outputCoordinate(u), outputY(v));
    }

    /// A subroutine shares operands and hints with its caller. True propagates endchar.
    private boolean run(GlyphOutlineSink sink, int depth) {
        require(depth <= 10);
        while (pos < end) {
            require(--budget >= 0);
            int op = read();
            if (op == 28 || op >= 32) {
                number(op, false);
                continue;
            }
            if (op == 12) {
                int escape = read();
                if (escape < 34) {
                    require(!modern);
                    calculate(escape);
                    continue;
                }
                require(open);
                flex(escape, sink);
                n = 0;
                continue;
            }
            if (op == 10 || op == 29) {
                long sub = op == 10 ? local : global;
                require(sub > 0);
                long count = count(sub);
                long id = integer(n - 1) + (count < 1240 ? 107L : count < 33900 ? 1131L : 32768L);
                n--;
                long resume = pos, limit = end;
                select(sub, id);
                if (run(sink, depth + 1)) return true;
                pos = resume;
                end = limit;
                continue;
            }
            if (op == 11) {
                require(depth > 0);
                return false;
            }
            if (modern && op == 16) {
                blend();
                continue;
            }
            if (op == 14) {
                require(n == 0 || width && n == 1);
                return true;
            }
            if (op == 1 || op == 3 || op == 18 || op == 23 || op == 19 || op == 20) {
                require(width || n % 2 == 0);
                if (hints != null) hints.declare(stems, s, n, op == 1 || op == 18);
                stems += n / 2;
                if (op == 19 || op == 20) {
                    int bytes = (stems + 7) / 8;
                    require(pos + bytes <= end);
                    if (hints != null) {
                        if (op == 19) hints.mask(data, pos);
                        else hints.counter(data, pos);
                    }
                    pos += bytes;
                }
            } else if (op == 4 || op == 21 || op == 22) {
                int args = op == 21 ? 2 : 1;
                require(n == args || width && n == args + 1);
                // The first move follows the stem declarations, including those in subroutines.
                if (!open && hints != null && c == 0) {
                    smoothGrid |= hints.usesSmoothGrid();
                    if (smoothGrid) a = CFFHintMap.fixedScale(a);
                }
                if (drawing) sink.closePath();
                drawing = pendingReturn = false;
                if (op != 4) x += s[n - args];
                if (op != 22) y += s[n - 1];
                startX = x;
                startY = y;
                startColumn = lastX = px(x, y);
                startRow = lastY = py(x, y);
                open = true;
            } else if (modern && op == 15) {
                require(n == 1);
                vs = integer(0);
                n = 0;
                continue;
            } else {
                require(open && n > 0);
                draw(op, sink);
            }
            n = 0;
            width = false;
        }
        require(modern && (depth > 0 || n == 0));
        return false;
    }

    /// Supports legacy CFF1 stack, logic, arithmetic and transient-array operators.
    private void calculate(int op) {
        switch (op) {
            case 0 -> { }
            case 3, 4, 10, 11, 12, 15, 24 -> {
                require(n >= 2);
                double right = s[--n], left = s[n-1];
                s[n-1] = switch (op) {
                    case 3 -> left != 0 && right != 0 ? 1 : 0;
                    case 4 -> left != 0 || right != 0 ? 1 : 0;
                    case 10 -> left + right;
                    case 11 -> left - right;
                    case 12 -> left / right;
                    case 15 -> left == right ? 1 : 0;
                    default -> left * right;
                };
            }
            case 5, 9, 14, 26 -> {
                require(n > 0);
                double value = s[n-1];
                s[n-1] = switch (op) {
                    case 5 -> value == 0 ? 1 : 0;
                    case 9 -> Math.abs(value);
                    case 14 -> -value;
                    default -> Math.sqrt(value);
                };
            }
            case 18 -> {
                require(n > 0);
                n--;
            }
            case 20 -> {
                require(n >= 2);
                transientValues[index(integer(n-1), 32)] = s[n-2];
                n -= 2;
            }
            case 21 -> {
                int i = index(integer(n-1), 32);
                s[n-1] = transientValues[i];
            }
            case 22 -> {
                require(n >= 4);
                if (s[n-2] > s[n-1]) s[n-4] = s[n-3];
                n -= 3;
            }
            case 23 -> {
                require(n < 48);
                seed = 1664525 * seed + 1013904223;
                s[n++] = ((seed >>> 16) + 1) / 65536.0;
            }
            case 27 -> {
                require(n > 0 && n < 48);
                s[n] = s[n-1];
                n++;
            }
            case 28 -> {
                require(n >= 2);
                double tmp = s[n-1];
                s[n-1] = s[n-2];
                s[n-2] = tmp;
            }
            case 29 -> {
                require(n >= 2);
                int i = Math.max(0, integer(n-1));
                s[n-1] = s[n-2-index(i, n-1)];
            }
            case 30 -> {
                int size = integer(n-2), shift = integer(n-1);
                n -= 2;
                require(size > 0 && size <= n);
                int start = n-size, pivot = n-Math.floorMod(shift, size);
                reverse(start, pivot);
                reverse(pivot, n);
                reverse(start, n);
            }
            default -> throw new CorruptFontException("Invalid Type 2 calculation");
        }
        require(n == 0 || Double.isFinite(s[n-1]));
    }

    /// Reverses a stack interval for roll.
    private void reverse(int from, int to) {
        while (from < --to) {
            double temp = s[from];
            s[from++] = s[to];
            s[to] = temp;
        }
    }

    /// Expands compact line and cubic sequences.
    private void draw(int op, GlyphOutlineSink sink) {
        switch (op) {
            case 5, 25 -> {
                int limit = n - (op == 25 ? 6 : 0);
                require(limit >= 2 && limit % 2 == 0);
                for (int i = 0; i < limit; i += 2) line(sink, s[i], s[i+1]);
                if (op == 25) cubic(sink, limit);
            }
            case 6, 7 -> {
                boolean horizontal = op == 6;
                for (int i = 0; i < n; i++) {
                    line(sink, horizontal ? s[i] : 0, horizontal ? 0 : s[i]);
                    horizontal = !horizontal;
                }
            }
            case 8, 24 -> {
                int limit = n - (op == 24 ? 2 : 0);
                require(limit >= 6 && limit % 6 == 0);
                for (int i = 0; i < limit; i += 6) cubic(sink, i);
                if (op == 24) line(sink, s[limit], s[limit + 1]);
            }
            case 26, 27, 30, 31 -> {
                require(n >= 4 && n % 4 <= 1);
                boolean h = op == 27 || op == 31, alternate = op >= 30;
                int i = alternate ? 0 : n % 4;
                double first = i == 0 ? 0 : s[0];
                for (; i + 4 <= n; i += 4) {
                    double last = i + 5 == n ? s[i+4] : 0;
                    curve(sink, h ? s[i] : first, h ? first : s[i], s[i+1], s[i+2],
                            h != alternate ? s[i+3] : last, h != alternate ? last : s[i+3]);
                    first = 0;
                    if (alternate) h = !h;
                }
            }
            default -> throw new CorruptFontException("Invalid Type 2 drawing operator");
        }
    }

    /// Flex pairs are unhinted cubics at every resolution.
    private void flex(int op, GlyphOutlineSink sink) {
        switch (op) {
            case 34 -> {
                require(n == 7);
                curve(sink, s[0], 0, s[1], s[2], s[3], 0);
                curve(sink, s[4], 0, s[5], -s[2], s[6], 0);
            }
            case 35 -> {
                require(n == 13);
                cubic(sink, 0);
                cubic(sink, 6);
            }
            case 36 -> {
                require(n == 9);
                curve(sink, s[0], s[1], s[2], s[3], s[4], 0);
                curve(sink, s[5], 0, s[6], s[7], s[8], -s[1]-s[3]-s[7]);
            }
            case 37 -> {
                require(n == 11);
                double dx = s[0]+s[2]+s[4]+s[6]+s[8], dy = s[1]+s[3]+s[5]+s[7]+s[9];
                boolean h = Math.abs(dx) > Math.abs(dy);
                cubic(sink, 0);
                curve(sink, s[6], s[7], s[8], s[9], h ? s[10] : -dx, h ? -dy : s[10]);
            }
            default -> throw new CorruptFontException("Invalid Type 2 escape");
        }
    }

    /// Keeps absolute DICT offsets stable, shortening the table only for a terminal INDEX.
    byte[] subset(byte[] source, int[] keep) {
        data = MemorySegment.ofArray(source);
        require(u8(data, 0) == 1);
        select(boundary(u8(data, 2), 1), 0);
        dict();
        require(chars > 0 && count(chars) == keep.length);
        int width = u8(data, chars + 2);
        int base = (int)boundary(chars, 0), dst = base;
        int limit = (int)boundary(chars, keep.length), start = base;
        for (int i = 0; i < keep.length; i++) {
            int stop = (int)boundary(chars, i + 1);
            require(stop > start && stop <= limit);
            if (keep[i] == 0) source[dst++] = 14;
            else {
                System.arraycopy(source, start, source, dst, stop - start);
                dst += stop - start;
            }
            start = stop;
            int offset = dst - base + 1;
            for (int j = 0; j < width; j++)
                source[(int)chars + 3 + (i + 2) * width - 1 - j] = (byte)(offset >>> (8 * j));
        }
        java.util.Arrays.fill(source, dst, limit, (byte)0);
        return limit == source.length ? java.util.Arrays.copyOf(source, dst) : source;
    }
}
