package cloud.oruto.scene.strips;

import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;

/// Splits edges at scanline and four-column boundaries, then sorts by microtile.
@NotNullByDefault
final class TileBinner {
    /// Row-major microtile and fragment index.
    long[] keys = new long[256];
    /// Horizontal limits and signed vertical extent of each trapezoid.
    double[] lo = new double[256], hi = new double[256], height = new double[256];
    /// Scanline within the four-row band.
    int[] lane = new int[256];
    /// Initial winding per scanline.
    double[] backdrop = new double[64];
    /// Live fragments and row pitch in tiles.
    int size, pitch;

    /// Bins each directed edge without allocating fragment objects.
    void bin(LineBuffer edges) {
        size = 0;
        pitch = Math.ceilDiv(edges.right, 4);
        int n = Math.ceilDiv(edges.maxRow, 4) * 4;
        if (backdrop.length < n) backdrop = new double[n];
        Arrays.fill(backdrop, edges.minRow & ~3, n, 0);
        for (int i = 0; i < edges.size; i++) {
            double x = edges.x0[i], y = edges.y0[i], end = edges.y1[i];
            if (y == end) continue;
            double slope = (edges.x1[i] - x) / (end - y);
            double low = Math.min(y, end), high = Math.max(y, end);
            for (int row = (int) low; row < high; row++) {
                double a = Math.max(row, low), b = Math.min(row + 1, high);
                double l = x + (a - y) * slope, r = x + (b - y) * slope;
                split(row, Math.min(l, r), Math.max(l, r), y < end ? b - a : a - b, edges);
            }
        }
        // In-place heapsort avoids temporary merge buffers on nearly sorted inputs.
        for (int i = size / 2 - 1; i >= 0; i--) sift(i, size);
        for (int i = size - 1; i > 0; i--) {
            long head = keys[0];
            keys[0] = keys[i];
            keys[i] = head;
            sift(0, i);
        }
    }

    /// Advances horizontally by one microtile per DDA step.
    private void split(int row, double l, double r, double dy, LineBuffer edges) {
        int left = edges.left & ~3;
        if (r <= left) {
            backdrop[row] += dy;
            return;
        }
        if (l >= edges.right) return;
        if (l == r) {
            add(row, l, r, dy);
            return;
        }
        double rate = dy / (r - l);
        if (l < left) {
            backdrop[row] += (left - l) * rate;
            l = left;
        }
        r = Math.min(r, edges.right);
        while (l < r) {
            double to = Math.min(r, ((long) l & ~3L) + 4);
            add(row, l, to, (to - l) * rate);
            l = to;
        }
    }

    /// Adds a fragment with a stable secondary index.
    private void add(int row, double l, double r, double h) {
        if (size == keys.length) {
            int n = size * 2;
            keys = Arrays.copyOf(keys, n);
            lo = Arrays.copyOf(lo, n);
            hi = Arrays.copyOf(hi, n);
            height = Arrays.copyOf(height, n);
            lane = Arrays.copyOf(lane, n);
        }
        int tile = (row >>> 2) * pitch + ((int) l >>> 2);
        keys[size] = ((long) tile << 32) | size;
        lo[size] = l;
        hi[size] = r;
        height[size] = h;
        lane[size++] = row & 3;
    }

    /// Restores the max-heap below the specified node.
    private void sift(int i, int end) {
        long key = keys[i];
        while (i < end / 2) {
            int child = i * 2 + 1;
            if (child + 1 < end && keys[child] < keys[child + 1]) child++;
            if (keys[child] <= key) break;
            keys[i] = keys[child];
            i = child;
        }
        keys[i] = key;
    }
}
