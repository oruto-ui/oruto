package org.glavo.oruto.scene.strips;

import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.geometry.LineSegmentSink;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;

/// Per-renderer coverage for dense strokes, independent of the brush and current attachment.
@NotNullByDefault
public final class StrokeCoverageCache implements LineSegmentSink {
    /// Four slots at up to 20 descriptor bytes and 16 alpha bytes per strip.
    private static final int MAX_STRIPS = 16_384;
    /// Most recently used entry first.
    private final @Nullable Entry[] entries = new Entry[4];
    /// Original rasterizer input.
    private final LineBuffer lines;
    /// Device extent before applying draw scissors.
    private int clipLeft, clipTop, clipRight, clipBottom;
    /// Viewport edges that may have discarded part of the expanded stroke.
    private boolean left, top, right, bottom;

    /// Only the covered part of a clipped outline may be reused.
    @NotNullByDefault
    private static final class Entry {
        /// Immutable source geometry.
        Path path = Path.EMPTY;
        /// Stroke parameters compared by value.
        @Nullable Stroke stroke;
        /// Device transform at rasterization.
        final double[] transform = new double[6];
        /// Valid portion of the device plane, extending indefinitely across unclipped edges.
        int left, top, right, bottom;
        /// Packed descriptors and alpha bytes with offsets local to this entry.
        final StripRasterizer mask = new StripRasterizer();
    }

    /// Forwards observed edges to the renderer's line buffer.
    public StrokeCoverageCache(LineBuffer lines) {
        this.lines = lines;
    }

    /// Bypasses small paths and limits retained geometry and dash storage.
    public static boolean accepts(Path path, Stroke stroke) {
        return path.verbCount() >= 256 && path.verbCount() <= 16_384 && stroke.dashCount() <= 128;
    }

    /// Records viewport clipping independently of the scissor used to draw the resulting strips.
    public LineSegmentSink observe(int l, int t, int r, int b) {
        clipLeft = l;
        clipTop = t;
        clipRight = r;
        clipBottom = b;
        left = top = right = bottom = false;
        return this;
    }

    /// Includes joins and caps, even when the rasterizer discards the whole edge.
    @Override public void accept(float ax, float ay, float bx, float by) {
        left |= ax < clipLeft || bx < clipLeft;
        top |= ay < clipTop || by < clipTop;
        right |= ax > clipRight || bx > clipRight;
        bottom |= ay > clipBottom || by > clipBottom;
        lines.accept(ax, ay, bx, by);
    }

    /// Reuses a sample grid only when the complete visible part has the same subpixel phase.
    public boolean restore(Path path, Stroke stroke, double @Unmodifiable [] matrix, int m,
                           int l, int t, int r, int b, StripRasterizer output) {
        for (int i = 0; i < entries.length; i++) {
            @Nullable Entry entry = entries[i];
            if (entry == null) break;
            if (entry.path != path || !stroke.equals(entry.stroke)) continue;
            double[] a = entry.transform;
            if (matrix[m] != a[0] || matrix[m + 1] != a[1] || matrix[m + 3] != a[3] || matrix[m + 4] != a[4]) {
                continue;
            }
            double dx = matrix[m + 2] - a[2], dy = matrix[m + 5] - a[5];
            // Reject displacements too large for exact integer strip coordinates in the shader.
            if (Math.abs(dx) >= (1 << 23) || Math.abs(dy) >= (1 << 23)) continue;
            if (dx != (int) dx || dy != (int) dy || a[2] + dx != matrix[m + 2] || a[5] + dy != matrix[m + 5]) {
                continue;
            }
            if (l < entry.left + dx || t < entry.top + dy
                    || r > entry.right + dx || b > entry.bottom + dy) continue;
            output.appendTranslated(entry.mask, (int) dx, (int) dy);
            promote(i, entry);
            return true;
        }
        return false;
    }

    /// Saves a complete range only after successful rasterization.
    public void store(Path path, Stroke stroke, double @Unmodifiable [] matrix, int m,
                      StripRasterizer source, int first) {
        int count = source.size() - first;
        if (count == 0 || count > MAX_STRIPS) return;
        int last = entries.length - 1;
        @Nullable Entry entry = entries[last];
        if (entry == null) entry = new Entry();
        entry.path = path;
        entry.stroke = stroke;
        System.arraycopy(matrix, m, entry.transform, 0, 6);
        entry.left = left ? clipLeft : Integer.MIN_VALUE;
        entry.top = top ? clipTop : Integer.MIN_VALUE;
        entry.right = right ? clipRight : Integer.MAX_VALUE;
        entry.bottom = bottom ? clipBottom : Integer.MAX_VALUE;
        entry.mask.reset();
        entry.mask.append(source, first, source.size());
        promote(last, entry);
    }

    /// Keeps frequently drawn paths resident during zoom and scrolling.
    private void promote(int index, Entry entry) {
        if (index == 0) return;
        System.arraycopy(entries, 0, entries, 1, index);
        entries[0] = entry;
    }

    /// Releases all retained paths and strip storage on renderer purge.
    public void clear() {
        Arrays.fill(entries, null);
    }
}
