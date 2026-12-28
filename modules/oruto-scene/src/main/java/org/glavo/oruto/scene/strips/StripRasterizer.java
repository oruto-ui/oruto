package org.glavo.oruto.scene.strips;

import org.glavo.oruto.scene.FillRule;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Frame-local sparse four-row strips with repeated interiors and explicit boundary alpha.
@NotNullByDefault
public final class StripRasterizer {
    /// Reusable microtile binning state.
    private final TileBinner bins = new TileBinner();
    /// Per-lane winding and a single active 4x4 area block.
    private final double[] winding = new double[4], area = new double[16];
    /// Strip bounds, alpha offsets and sample pitches.
    private int[] x = new int[64], y = new int[64], end = new int[64], offset = new int[64], pitch = new int[64];
    /// Quantized samples.
    private byte[] alphas = new byte[1024];
    /// Live descriptors and sample count.
    private int count, used;

    /// Native font workspace, allocated only for hinted text.
    private @Nullable GlyphCoverage glyphCoverage;

    /// Scratch strips ordered by device column, allocated only for dense horizontal strokes.
    private @Nullable StripRasterizer columns;

    /// Creates reusable strip storage.
    public StripRasterizer() {}

    /// First sample byte relative to the start of the current frame.
    public int alphaOffset(int stripIndex) {
        return offset[Objects.checkIndex(stripIndex, count)];
    }

    /// Bytes per scanline, one for a repeated column or four for a boundary block.
    public int alphaPitch(int stripIndex) {
        return pitch[Objects.checkIndex(stripIndex, count)];
    }

    /// Number of live coverage bytes.
    public int alphaByteCount() {
        return used;
    }

    /// Returns an unsigned coverage byte within the live packed prefix.
    public int alphaByte(int index) {
        return alphas[Objects.checkIndex(index, used)] & 255;
    }

    /// Copies the packed sample prefix without exposing mutable storage.
    public void copyAlphasTo(MemorySegment destination, long dstOffset) {
        MemorySegment.copy(alphas, 0, destination, ValueLayout.JAVA_BYTE, dstOffset, used);
    }

    /// Discards the preceding frame.
    public void reset() {
        count = used = 0;
    }

    /// Exclusive descriptor cursor for a batch.
    public int size() {
        return count;
    }

    /// First device column.
    public int left(int i) {
        return x[i];
    }

    /// Exclusive final column.
    public int right(int i) {
        return end[i];
    }

    /// First scanline of the four-row band.
    public int top(int i) {
        return y[i];
    }

    /// Appends a complete path's strip range, preserving absolute device coordinates.
    public void append(StripRasterizer source, int first, int last) {
        Objects.checkFromToIndex(first, last, source.count);
        int n = last - first;
        if (n == 0) return;
        int base = source.offset[first];
        int bytes = (last == source.count ? source.used : source.offset[last]) - base;
        if (count + n > x.length) grow(Math.max(count + n, x.length * 2));
        if (used + bytes > alphas.length) alphas = Arrays.copyOf(alphas, Math.max(used + bytes, alphas.length * 2));
        copyRange(source, first, n, base, bytes, count, used);
        used += bytes;
        count += n;
    }

    /// Appends a complete set of bands at an integral offset in sample coordinates.
    public void appendTranslated(StripRasterizer source, int dx, int dy) {
        int first = count;
        append(source, 0, source.size());
        translate(first, dx, dy);
    }

    /// Appends an unclipped native glyph relative to the clip origin, with final LCD channels.
    /// Returns false when the caller should use the normal strip path and its LCD filter.
    public boolean appendHintedGlyph(LineBuffer lines, boolean lcd, boolean overlap) {
        if (glyphCoverage == null) glyphCoverage = new GlyphCoverage();
        return glyphCoverage.append(this, lines, lcd, overlap);
    }

    /// Packs nonempty four-by-four mask blocks in row-major strip order.
    void appendMask(byte[] samples, int left, int top, int width, int height) {
        for (int row = 0; row < height; row += 4) {
            for (int col = 0; col < width; col += 4) {
                if (used + 16 > alphas.length) alphas = Arrays.copyOf(alphas, alphas.length * 2);
                int any = 0;
                for (int i = 0; i < 4; i++) {
                    for (int j = 0; j < 4; j++) {
                        byte sample = row + i < height && col + j < width ? samples[(row + i) * width + col + j] : 0;
                        alphas[used + i * 4 + j] = sample;
                        any |= sample;
                    }
                }
                if (any != 0) commit(left + col, top + row, left + Math.min(width, col + 4), 4);
            }
        }
    }

    /// Bins a glyph in local coordinates and positions the resulting strips in the viewport.
    /// The line buffer's clip origin is the device origin expressed in the same local grid.
    public void appendGlyph(LineBuffer lines, boolean lcd) {
        if (lines.size == 0) return;
        lines.finishGlyph(lcd);
        int dx = -lines.left, dy = -lines.top;
        // The microtile grid has nonnegative indices. Only unusually large contours need rebasing.
        if (dx > 0 || dy > 0) {
            for (int i = 0; i < lines.size; i++) {
                if (lines.x0[i] < 0 || lines.x1[i] < 0 || lines.y0[i] < 0 || lines.y1[i] < 0) {
                    lines.rebaseGlyph();
                    append(lines, FillRule.NON_ZERO);
                    return;
                }
            }
            lines.left = Math.max(0, lines.left);
            lines.top = Math.max(0, lines.top);
        }
        int first = count;
        append(lines, FillRule.NON_ZERO);
        if (dx != 0 || dy != 0) translate(first, dx, dy);
    }

    /// Moves the last complete range without resampling its coverage.
    private void translate(int first, int dx, int dy) {
        for (int i = first; i < count; i++) {
            x[i] += dx;
            end[i] += dx;
            y[i] += dy;
        }
    }

    /// Keeps selected consecutive path ranges in their original order, compacting storage in place.
    /// The first count + 1 offsets must partition all live descriptors.
    public void retain(int[] offsets, boolean[] keep, int count) {
        if (count < 0 || count >= offsets.length || count > keep.length
                || offsets[0] != 0 || offsets[count] != this.count)
            throw new IllegalArgumentException("Invalid strip partition");
        for (int i = 0; i < count; i++) {
            if (offsets[i] > offsets[i + 1]) throw new IllegalArgumentException("Unordered strip offsets");
        }
        int items = 0, samples = 0;
        for (int i = 0; i < count; i++) {
            if (!keep[i]) continue;
            int first = offsets[i], last = offsets[i + 1];
            if (first == last) continue;
            int base = offset[first];
            int bytes = (last == this.count ? used : offset[last]) - base;
            if (items != first) copyRange(this, first, last - first, base, bytes, items, samples);
            items += last - first;
            samples += bytes;
        }
        this.count = items;
        used = samples;
    }

    /// Copies into free space or an earlier overlapping range and rebases the packed alpha offsets.
    private void copyRange(StripRasterizer source, int first, int n, int base, int bytes, int dst, int samples) {
        System.arraycopy(source.x, first, x, dst, n);
        System.arraycopy(source.y, first, y, dst, n);
        System.arraycopy(source.end, first, end, dst, n);
        System.arraycopy(source.pitch, first, pitch, dst, n);
        System.arraycopy(source.alphas, base, alphas, samples, bytes);
        for (int i = 0; i < n; i++) offset[dst + i] = samples + (source.offset[first + i] - base);
    }

    /// Extends all descriptor columns together.
    private void grow(int capacity) {
        x = Arrays.copyOf(x, capacity);
        y = Arrays.copyOf(y, capacity);
        end = Arrays.copyOf(end, capacity);
        offset = Arrays.copyOf(offset, capacity);
        pitch = Arrays.copyOf(pitch, capacity);
    }

    /// Appends coverage for one filled path.
    public void append(LineBuffer edges, FillRule rule) {
        edges.prepare();
        if (edges.size == 0) return;
        if (edges.transposed) {
            if (columns == null) columns = new StripRasterizer();
            columns.reset();
            columns.integrate(edges, rule);
            transpose(columns, edges.clipTop, edges.bottom);
        } else {
            integrate(edges, rule);
        }
    }

    /// Integrates four-row bands in the selected coordinate system.
    private void integrate(LineBuffer edges, FillRule rule) {
        bins.bin(edges, rule);
        int item = 0;
        for (int top = edges.minRow & ~3; top < edges.maxRow; top += 4) {
            System.arraycopy(bins.backdrop, top, winding, 0, 4);
            int cursor = edges.left & ~3;
            int band = (top >>> 2) * bins.pitch;
            while (item < bins.size) {
                int key = (int) (bins.keys[item] >>> 32);
                int column = key - band;
                if (Integer.compareUnsigned(column, bins.pitch) >= 0) break;
                int left = column * 4;
                if (cursor < left) emit(cursor, top, left, 1, winding);
                for (int i = 0; i < 4; i++) Arrays.fill(area, i * 4, i * 4 + 4, winding[i]);
                do {
                    int fragment = (int) bins.keys[item++];
                    int index = fragment >>> 2, lane = fragment & 3;
                    double l = bins.lo[index] - left, r = bins.hi[index] - left, h = bins.height[index];
                    winding[lane] += h;
                    int p = 4 * lane;
                    int first = (int) l;
                    if (r <= first + 1) {
                        // A fragment confined to one column has a trapezoid there
                        // and contributes its full signed height to every later column.
                        area[p + first] += h * (first + 1 - (l + r) * 0.5);
                        for (int col = first + 1; col < 4; col++) area[p + col] += h;
                    } else {
                        // The two ends are triangles. Complete columns between them
                        // sample the straight boundary at the column midpoint.
                        double rate = h / (r - l);
                        double leading = first + 1 - l;
                        area[p + first] += 0.5 * rate * leading * leading;
                        int last = (int) r;
                        for (int col = first + 1; col < last; col++) area[p + col] += rate * (col + 0.5 - l);
                        if (last < 4) {
                            double trailing = r - last;
                            area[p + last] += h - 0.5 * rate * trailing * trailing;
                            for (int col = last + 1; col < 4; col++) area[p + col] += h;
                        }
                    }
                } while (item < bins.size && (int) (bins.keys[item] >>> 32) == key);
                emit(left, top, Math.min(left + 4, edges.right), 4, area);
                cursor = left + 4;
            }
            if (cursor < edges.right) emit(cursor, top, edges.right, 1, winding);
        }
    }

    /// Restores row-major strip order without materializing a rectangular coverage mask.
    private void transpose(StripRasterizer source, int clipTop, int clipRight) {
        // Each source strip spans four device columns and one or more four-row bands.
        // Reuse the consumed bin keys. A stable sort preserves left-to-right order.
        long[] keys = source.bins.keys;
        int n = 0;
        for (int i = 0; i < source.count; i++) {
            for (int top = source.x[i]; top < source.end[i]; top += 4) {
                if (n == keys.length) keys = Arrays.copyOf(keys, n * 2);
                keys[n++] = ((long) top << 32) | i;
            }
        }
        source.bins.keys = keys;
        source.bins.order.sort(keys, n);
        for (int k = 0; k < n; k++) {
            int i = (int) keys[k], top = (int) (keys[k] >>> 32);
            int first = source.y[i], last = Math.min(first + 4, clipRight);
            int stride = source.pitch[i], base = source.offset[i];
            if (used + 16 > alphas.length) alphas = Arrays.copyOf(alphas, alphas.length * 2);
            int any = 0;
            for (int row = 0; row < 4; row++) {
                int pos = used + 4 * row;
                if (top + row < clipTop || top + row >= source.end[i]) {
                    Arrays.fill(alphas, pos, pos + 4, (byte) 0);
                    continue;
                }
                int p = base + (stride == 1 ? 0 : row);
                for (int col = 0; col < 4; col++) {
                    byte value = source.alphas[p + col * stride];
                    alphas[pos + col] = value;
                    any |= value;
                }
            }
            if (any != 0) commit(first, top, last, 4);
        }
    }

    /// Stores one repeated interior column or a complete boundary microtile.
    private void emit(int left, int top, int right, int stride, double[] values) {
        int n = 4 * stride;
        if (used + n > alphas.length) alphas = Arrays.copyOf(alphas, alphas.length * 2);
        int any = 0;
        for (int i = 0; i < n; i++) {
            int alpha = (int) Math.round(Math.clamp(values[i], 0, 1) * 255);
            alphas[used + i] = (byte) alpha;
            any |= alpha;
        }
        if (any != 0) commit(left, top, right, stride);
    }

    /// Publishes a nonempty microtile or repeated span.
    private void commit(int left, int top, int right, int stride) {
        if (count == x.length) grow(count * 2);
        x[count] = left;
        y[count] = top;
        end[count] = right;
        offset[count] = used;
        pitch[count++] = stride;
        used += 4 * stride;
    }

    /// Returns the first descriptor in the range intersecting a half-open pixel rectangle, or last.
    public int next(int first, int last, int left, int top, int right, int bottom) {
        while (first < last && y[first] < bottom) {
            if (y[first] + 4 > top && x[first] < right && end[first] > left) return first;
            if (last - first <= 8) {
                first++;
                continue;
            }
            // An entire band can be skipped once its remaining columns lie to the right.
            if (x[first] >= right) top = Math.max(top, y[first] + 4);
            else top = Math.max(top, y[first]);
            int high = last;
            first++;
            while (first < high) {
                int mid = (first + high) >>> 1;
                if (y[mid] + 4 <= top || (y[mid] <= top && end[mid] <= left)) first = mid + 1;
                else high = mid;
            }
        }
        return last;
    }

    /// Intersects a descriptor range with a tile, writing coverage into a cleared mask.
    public void copy(int first, int last, int left, int top, int width, int height, float[] mask) {
        Arrays.fill(mask, 0, width * height, 0);
        for (int i = next(first, last, left, top, left + width, top + height); i < last;
             i = next(i + 1, last, left, top, left + width, top + height)) {
            int l = Math.max(left, x[i]), r = Math.min(left + width, end[i]);
            for (int j = Math.max(top, y[i]); j < Math.min(top + height, y[i] + 4); j++) {
                int p = offset[i] + (j - y[i]) * pitch[i];
                int dst = (j - top) * width + l - left;
                if (pitch[i] == 1) {
                    Arrays.fill(mask, dst, dst + r - l, (alphas[p] & 255) / 255f);
                } else {
                    for (int k = l; k < r; k++) mask[dst++] = (alphas[p + k - x[i]] & 255) / 255f;
                }
            }
        }
    }
}
