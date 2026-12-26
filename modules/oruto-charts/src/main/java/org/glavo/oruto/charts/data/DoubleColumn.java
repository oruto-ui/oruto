package org.glavo.oruto.charts.data;

import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable numeric column backed by a primitive {@code double[]} with precomputed domain metadata.
/// Non-finite entries ({@code NaN}, infinities) are treated as missing gaps.
@NotNullByDefault
public final class DoubleColumn {
    /// Shared empty column.
    public static final DoubleColumn EMPTY = new DoubleColumn(new double[0]);

    /// Defensive primitive value storage.
    private final double[] values;
    /// Count of finite values in {@link #values}.
    private final int finiteCount;
    /// Minimum finite value, or {@code NaN} when {@link #finiteCount} is zero.
    private final double min;
    /// Maximum finite value, or {@code NaN} when {@link #finiteCount} is zero.
    private final double max;
    /// True when finite values appear in non-decreasing order.
    private final boolean monotonicIncreasing;
    /// True when no non-finite gap values exist.
    private final boolean allFinite;

    /// Computes range and monotonicity metadata in a single linear pass.
    private DoubleColumn(double[] owned) {
        this.values = owned;
        int finite = 0;
        double lo = Double.POSITIVE_INFINITY;
        double hi = Double.NEGATIVE_INFINITY;
        double prev = Double.NEGATIVE_INFINITY;
        boolean mono = true;
        for (int i = 0; i < owned.length; i++) {
            double v = owned[i];
            if (Double.isFinite(v)) {
                finite++;
                if (v < lo) lo = v;
                if (v > hi) hi = v;
                if (v < prev) mono = false;
                prev = v;
            }
        }
        this.finiteCount = finite;
        this.min = finite > 0 ? lo : Double.NaN;
        this.max = finite > 0 ? hi : Double.NaN;
        this.monotonicIncreasing = mono;
        this.allFinite = finite == owned.length;
    }

    /// Creates a column by defensively copying {@code values}.
    public static DoubleColumn of(double... values) {
        Objects.requireNonNull(values, "values");
        return values.length == 0 ? EMPTY : new DoubleColumn(values.clone());
    }

    /// Creates a column by widening {@code values} from {@code float} to {@code double}.
    public static DoubleColumn of(float... values) {
        Objects.requireNonNull(values, "values");
        if (values.length == 0) return EMPTY;
        double[] copy = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            copy[i] = values[i];
        }
        return new DoubleColumn(copy);
    }

    /// Takes ownership of {@code owned} without copying. Callers must not mutate the array afterward.
    public static DoubleColumn ofUnsafe(double[] owned) {
        Objects.requireNonNull(owned, "owned");
        return owned.length == 0 ? EMPTY : new DoubleColumn(owned);
    }

    /// Creates a uniformly spaced arithmetic progression starting at {@code start}.
    public static DoubleColumn range(double start, double step, int count) {
        if (count < 0) throw new IllegalArgumentException("count must be >= 0");
        if (count == 0) return EMPTY;
        double[] data = new double[count];
        for (int i = 0; i < count; i++) {
            data[i] = start + i * step;
        }
        return new DoubleColumn(data);
    }

    /// Number of elements in this column, including non-finite gaps.
    public int size() {
        return values.length;
    }

    /// True when {@link #size()} is zero.
    public boolean isEmpty() {
        return values.length == 0;
    }

    /// Returns the raw primitive value at {@code index}.
    public double get(int index) {
        return values[index];
    }

    /// Returns true when the value at {@code index} is finite (neither {@code NaN} nor infinite).
    public boolean isFinite(int index) {
        return Double.isFinite(values[index]);
    }

    /// Number of finite entries in this column.
    public int finiteCount() {
        return finiteCount;
    }

    /// True when every entry in this column is finite.
    public boolean isAllFinite() {
        return allFinite;
    }

    /// Minimum finite value, or {@code NaN} if no finite entries exist.
    public double min() {
        return min;
    }

    /// Maximum finite value, or {@code NaN} if no finite entries exist.
    public double max() {
        return max;
    }

    /// True when finite values are in non-decreasing order.
    public boolean isMonotonicIncreasing() {
        return monotonicIncreasing;
    }

    /// Returns a defensive copy of the backing primitive array.
    public double[] toArray() {
        return values.clone();
    }

    /// Returns the first index whose finite value is {@code >= target}, or {@link #size()} if none.
    /// Requires {@link #isMonotonicIncreasing()}.
    public int lowerBound(double target) {
        if (!monotonicIncreasing) {
            throw new IllegalStateException("lowerBound requires a monotonic increasing column");
        }
        if (values.length == 0) return 0;
        if (allFinite) {
            int lo = 0, hi = values.length;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (values[mid] < target) lo = mid + 1;
                else hi = mid;
            }
            return lo;
        }
        // Binary search skipping non-finite gap slots safely.
        int lo = 0, hi = values.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            int probe = mid;
            while (probe < hi && !Double.isFinite(values[probe])) probe++;
            if (probe == hi) {
                hi = mid;
                continue;
            }
            if (values[probe] < target) lo = probe + 1;
            else hi = mid;
        }
        while (lo < values.length && !Double.isFinite(values[lo])) lo++;
        return lo;
    }

    /// Returns the first index whose finite value is {@code > target}, or {@link #size()} if none.
    /// Requires {@link #isMonotonicIncreasing()}.
    public int upperBound(double target) {
        if (!monotonicIncreasing) {
            throw new IllegalStateException("upperBound requires a monotonic increasing column");
        }
        if (values.length == 0) return 0;
        if (allFinite) {
            int lo = 0, hi = values.length;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (values[mid] <= target) lo = mid + 1;
                else hi = mid;
            }
            return lo;
        }
        int lo = 0, hi = values.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            int probe = mid;
            while (probe < hi && !Double.isFinite(values[probe])) probe++;
            if (probe == hi) {
                hi = mid;
                continue;
            }
            if (values[probe] <= target) lo = probe + 1;
            else hi = mid;
        }
        while (lo < values.length && !Double.isFinite(values[lo])) lo++;
        return lo;
    }

    /// Finds the finite index closest to {@code target} in a monotonic increasing column, or {@code -1} if empty.
    public int nearestIndex(double target) {
        if (!monotonicIncreasing || finiteCount == 0) return -1;
        int idx = lowerBound(target);
        int right = idx;
        while (right < values.length && !Double.isFinite(values[right])) right++;
        int left = idx - 1;
        while (left >= 0 && !Double.isFinite(values[left])) left--;
        if (left < 0) return right < values.length ? right : -1;
        if (right >= values.length) return left;
        return Math.abs(target - values[left]) <= Math.abs(values[right] - target) ? left : right;
    }

    /// Returns content equality across primitive values.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof DoubleColumn c && Arrays.equals(values, c.values);
    }

    /// Hashes the backing primitive values.
    @Override
    public int hashCode() {
        return Arrays.hashCode(values);
    }
}
