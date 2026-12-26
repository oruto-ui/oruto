package org.glavo.oruto.charts.data;

import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Zero-boxing decimation utilities emitting exact original point indices into reusable primitive buffers.
/// Both {@link #minMaxBuckets} and {@link #lttb} preserve {@code NaN}/infinite gap breaks cleanly.
@NotNullByDefault
public final class DataDecimator {
    /// Utility container only.
    private DataDecimator() {}

    /// Reusable primitive index buffer avoiding per-frame allocations on chart hot paths.
    @NotNullByDefault
    public static final class IndexBuffer {
        /// Backing primitive index storage.
        private int[] data;
        /// Number of valid entries at the front of {@link #data}.
        private int length;

        /// Allocates an empty buffer with the requested initial capacity.
        public IndexBuffer(int initialCapacity) {
            this.data = new int[Math.max(16, initialCapacity)];
        }

        /// Resets the write cursor to zero without releasing the backing array.
        public void clear() {
            length = 0;
        }

        /// Appends one index, growing geometrically if required.
        public void add(int index) {
            if (length == data.length) {
                data = Arrays.copyOf(data, data.length * 2);
            }
            data[length++] = index;
        }

        /// Number of emitted indices.
        public int size() {
            return length;
        }

        /// Returns the emitted index at {@code position}.
        public int get(int position) {
            return data[position];
        }

        /// Returns the most recently emitted index, or {@code -1} if empty.
        public int last() {
            return length > 0 ? data[length - 1] : -1;
        }

        /// Appends {@code index} only when it differs from the previous entry.
        void addUnique(int index) {
            if (length == 0 || data[length - 1] != index) {
                add(index);
            }
        }

        /// Copies emitted indices into a tight array.
        public int[] toArray() {
            return Arrays.copyOf(data, length);
        }
    }

    /// Computes the half-open slice {@code [start, end)} covering {@code [minX, maxX]} plus one neighbor on each side.
    public static long visibleSlice(DoubleColumn x, int pointCount, double minX, double maxX) {
        if (pointCount <= 0) return pack(0, 0);
        if (!x.isMonotonicIncreasing() || !Double.isFinite(minX) || !Double.isFinite(maxX)) {
            return pack(0, pointCount);
        }
        int start = Math.max(0, x.lowerBound(minX) - 1);
        int end = Math.min(pointCount, x.upperBound(maxX) + 1);
        if (start >= end) return pack(0, 0);
        return pack(start, end);
    }

    /// Packs two nonnegative slice bounds into one {@code long}.
    private static long pack(int start, int end) {
        return ((long) start << 32) | (end & 0xFFFF_FFFFL);
    }

    /// Extracts the inclusive start bound from {@link #visibleSlice}.
    public static int sliceStart(long packed) {
        return (int) (packed >>> 32);
    }

    /// Extracts the exclusive end bound from {@link #visibleSlice}.
    public static int sliceEnd(long packed) {
        return (int) packed;
    }

    /// Convenience overload returning a fresh array of decimated point indices.
    public static int[] minMaxBuckets(DoubleColumn x, DoubleColumn y, double minX, double maxX, int bucketCount) {
        var out = new IndexBuffer(Math.max(16, bucketCount * 4));
        minMaxBuckets(x, y, minX, maxX, bucketCount, out);
        return out.toArray();
    }

    /// Emits up to four exact indices per x-bucket ({@code first, minY, maxY, last}) in ascending index order.
    /// Non-finite gap points are preserved so renderers break polyline segments faithfully.
    public static void minMaxBuckets(DoubleColumn x, DoubleColumn y, double minX, double maxX,
                                     int bucketCount, IndexBuffer out) {
        Objects.requireNonNull(x, "x");
        Objects.requireNonNull(y, "y");
        Objects.requireNonNull(out, "out");
        out.clear();
        int n = Math.min(x.size(), y.size());
        if (n == 0) return;

        long slice = visibleSlice(x, n, minX, maxX);
        int start = sliceStart(slice);
        int end = sliceEnd(slice);
        int count = end - start;
        if (count <= 0) return;

        int buckets = Math.max(1, bucketCount);
        if (!x.isMonotonicIncreasing() || count <= buckets * 4) {
            for (int i = start; i < end; i++) {
                out.add(i);
            }
            return;
        }

        double domainMin = x.isFinite(start) ? x.get(start) : minX;
        double domainMax = x.isFinite(end - 1) ? x.get(end - 1) : maxX;
        if (Double.isFinite(minX) && Double.isFinite(maxX) && maxX > minX) {
            // Clamp bucket bounds to the requested window so far sentinel neighbors do not compress visible buckets.
            domainMin = Math.max(domainMin, minX);
            domainMax = Math.min(domainMax, maxX);
        }
        if (!Double.isFinite(domainMin)) domainMin = minX;
        if (!Double.isFinite(domainMax)) domainMax = maxX;
        double span = domainMax - domainMin;
        if (!(span > 0.0) || !Double.isFinite(span)) {
            emitRangeExtrema(y, start, end, out);
            return;
        }

        double invSpan = buckets / span;
        int i = start;
        while (i < end) {
            double xi = x.get(i);
            if (!Double.isFinite(xi) || !Double.isFinite(y.get(i))) {
                out.addUnique(i);
                i++;
                continue;
            }
            int bucket = (int) Math.floor((xi - domainMin) * invSpan);
            if (bucket < 0) bucket = 0;
            else if (bucket >= buckets) bucket = buckets - 1;

            int bStart = i;
            int minIdx = i;
            int maxIdx = i;
            double minY = y.get(i);
            double maxY = minY;
            int lastFinite = i;
            int gapIdx = -1;
            i++;

            while (i < end) {
                double xk = x.get(i);
                double yk = y.get(i);
                if (!Double.isFinite(xk) || !Double.isFinite(yk)) {
                    gapIdx = i;
                    i++;
                    break;
                }
                int bk = (int) Math.floor((xk - domainMin) * invSpan);
                if (bk < 0) bk = 0;
                else if (bk >= buckets) bk = buckets - 1;
                if (bk != bucket) break;
                if (yk < minY) {
                    minY = yk;
                    minIdx = i;
                }
                if (yk > maxY) {
                    maxY = yk;
                    maxIdx = i;
                }
                lastFinite = i;
                i++;
            }

            emitOrderedFour(bStart, minIdx, maxIdx, lastFinite, out);
            if (gapIdx >= 0) {
                out.addUnique(gapIdx);
            }
        }
    }

    /// Emits up to four distinct indices sorted in ascending order without allocating.
    private static void emitOrderedFour(int a, int b, int c, int d, IndexBuffer out) {
        // Simple 4-element sorting network.
        int t;
        if (a > b) { t = a; a = b; b = t; }
        if (c > d) { t = c; c = d; d = t; }
        if (a > c) { t = a; a = c; c = t; }
        if (b > d) { t = b; b = d; d = t; }
        if (b > c) { t = b; b = c; c = t; }
        out.addUnique(a);
        out.addUnique(b);
        out.addUnique(c);
        out.addUnique(d);
    }

    /// Fallback for degenerate zero-span x slices: emits first, minY, maxY, and last while keeping gaps.
    private static void emitRangeExtrema(DoubleColumn y, int start, int end, IndexBuffer out) {
        int i = start;
        while (i < end) {
            if (!Double.isFinite(y.get(i))) {
                out.addUnique(i++);
                continue;
            }
            int first = i, minIdx = i, maxIdx = i, last = i;
            double minY = y.get(i), maxY = minY;
            i++;
            while (i < end && Double.isFinite(y.get(i))) {
                double v = y.get(i);
                if (v < minY) { minY = v; minIdx = i; }
                if (v > maxY) { maxY = v; maxIdx = i; }
                last = i++;
            }
            emitOrderedFour(first, minIdx, maxIdx, last, out);
        }
    }

    /// Convenience overload returning a fresh array of LTTB-downsampled point indices.
    public static int[] lttb(DoubleColumn x, DoubleColumn y, double minX, double maxX, int threshold) {
        var out = new IndexBuffer(Math.max(16, threshold + 16));
        lttb(x, y, minX, maxX, threshold, out);
        return out.toArray();
    }

    /// Runs Largest-Triangle-Three-Buckets downsampling on each contiguous finite run within {@code [minX, maxX]}.
    /// Gap indices are preserved verbatim so broken segments remain broken.
    public static void lttb(DoubleColumn x, DoubleColumn y, double minX, double maxX,
                            int threshold, IndexBuffer out) {
        Objects.requireNonNull(x, "x");
        Objects.requireNonNull(y, "y");
        Objects.requireNonNull(out, "out");
        out.clear();
        int n = Math.min(x.size(), y.size());
        if (n == 0) return;

        long slice = visibleSlice(x, n, minX, maxX);
        int start = sliceStart(slice);
        int end = sliceEnd(slice);
        int count = end - start;
        if (count <= 0) return;

        int target = Math.max(2, threshold);
        if (count <= target) {
            for (int i = start; i < end; i++) {
                out.add(i);
            }
            return;
        }

        // Count finite points so each contiguous run receives a proportional share of the target budget.
        int totalFinite = 0;
        for (int i = start; i < end; i++) {
            if (x.isFinite(i) && y.isFinite(i)) totalFinite++;
        }
        if (totalFinite <= target) {
            for (int i = start; i < end; i++) {
                out.add(i);
            }
            return;
        }

        int i = start;
        while (i < end) {
            if (!x.isFinite(i) || !y.isFinite(i)) {
                out.addUnique(i);
                i++;
                continue;
            }
            int segStart = i;
            while (i < end && x.isFinite(i) && y.isFinite(i)) i++;
            int segEnd = i;
            int segLen = segEnd - segStart;
            int segBudget = Math.max(2, (int) Math.round((double) target * segLen / totalFinite));
            lttbSegment(x, y, segStart, segEnd, segBudget, out);
        }
    }

    /// Applies classic LTTB to one contiguous finite range {@code [segStart, segEnd)}.
    private static void lttbSegment(DoubleColumn x, DoubleColumn y, int segStart, int segEnd,
                                    int threshold, IndexBuffer out) {
        int segLen = segEnd - segStart;
        if (segLen <= threshold || threshold <= 2) {
            if (segLen <= threshold) {
                for (int i = segStart; i < segEnd; i++) out.addUnique(i);
            } else {
                out.addUnique(segStart);
                out.addUnique(segEnd - 1);
            }
            return;
        }

        out.addUnique(segStart);
        int innerBuckets = threshold - 2;
        double every = (double) (segLen - 2) / innerBuckets;
        int prevSelected = segStart;

        for (int bucket = 0; bucket < innerBuckets; bucket++) {
            // Compute centroid of the look-ahead bucket.
            int avgStart = segStart + 1 + (int) Math.floor((bucket + 1) * every);
            int avgEnd = segStart + 1 + (int) Math.floor((bucket + 2) * every);
            if (avgEnd > segEnd) avgEnd = segEnd;
            if (avgStart >= avgEnd) {
                avgStart = segEnd - 1;
                avgEnd = segEnd;
            }
            double avgX = 0.0, avgY = 0.0;
            int avgCount = avgEnd - avgStart;
            for (int k = avgStart; k < avgEnd; k++) {
                avgX += x.get(k);
                avgY += y.get(k);
            }
            avgX /= avgCount;
            avgY /= avgCount;

            int rangeStart = segStart + 1 + (int) Math.floor(bucket * every);
            int rangeEnd = segStart + 1 + (int) Math.floor((bucket + 1) * every);
            if (rangeEnd > segEnd - 1) rangeEnd = segEnd - 1;
            if (rangeStart >= rangeEnd) rangeStart = Math.max(segStart + 1, rangeEnd - 1);

            double ax = x.get(prevSelected);
            double ay = y.get(prevSelected);
            double acx = ax - avgX;
            double acy = avgY - ay;

            double maxArea = -1.0;
            int chosen = rangeStart;
            for (int k = rangeStart; k < rangeEnd; k++) {
                double area = Math.abs(acx * (y.get(k) - ay) - (ax - x.get(k)) * acy);
                if (area > maxArea) {
                    maxArea = area;
                    chosen = k;
                }
            }
            out.addUnique(chosen);
            prevSelected = chosen;
        }

        out.addUnique(segEnd - 1);
    }
}
