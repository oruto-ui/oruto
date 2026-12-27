package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/// Keyed variable-length items with double-precision Fenwick sums and logarithmic seeks.
@SuppressWarnings("exports")
@NotNullByDefault
public final class VariableExtentIndex {
    /// Source order including off-screen business keys.
    private final @Unmodifiable List<Object> keys;
    /// Stable key to current document index.
    private final @Unmodifiable Map<Object, Integer> positions;
    /// Estimated or measured height of each row.
    private final float[] extents;
    /// One-based tree of partial sums in logical units.
    private final double[] sums;

    /// Empty document with no mutable slots.
    public static final VariableExtentIndex EMPTY = new VariableExtentIndex(List.of(), Function.identity(), 1f, null);

    /// Builds the index in linear time, carrying extents across reorders by unique business key.
    public static <T> VariableExtentIndex rebuild(List<T> values, Function<? super T, ?> keyExtractor,
                                                   float estimatedExtent, @Nullable VariableExtentIndex previous) {
        Objects.requireNonNull(keyExtractor);
        if (!Float.isFinite(estimatedExtent) || estimatedExtent <= 0) {
            throw new IllegalArgumentException("Invalid estimated extent");
        }
        return values.isEmpty() ? EMPTY : new VariableExtentIndex(values, keyExtractor, estimatedExtent, previous);
    }

    /// Accumulates each completed Fenwick node into its parent once.
    private <T> VariableExtentIndex(List<T> values, Function<? super T, ?> key, float estimate,
                                    @Nullable VariableExtentIndex old) {
        var order = new ArrayList<Object>(values.size());
        var byKey = HashMap.<Object, Integer>newHashMap(values.size());
        extents = new float[values.size()];
        sums = new double[values.size() + 1];
        int i = 0;
        for (T value : values) {
            Object id = Objects.requireNonNull(key.apply(value));
            if (byKey.put(id, i) != null) throw new IllegalArgumentException("Duplicate business key");
            order.add(id);
            @Nullable Integer prior = old == null ? null : old.positions.get(id);
            extents[i] = old == null || prior == null ? estimate : old.extents[prior];
            int slot = i + 1;
            sums[slot] += extents[i];
            int parent = slot + Integer.lowestOneBit(slot);
            if (parent < sums.length) sums[parent] += sums[slot];
            i++;
        }
        keys = List.copyOf(order);
        positions = Map.copyOf(byKey);
    }

    /// Number of indexed items.
    public int size() { return extents.length; }

    /// Whether the document contains no items.
    public boolean isEmpty() { return extents.length == 0; }

    /// Stable business identity at a document index.
    public Object keyAt(int index) { return keys.get(index); }

    /// Current index of a business key, or null if absent.
    public @Nullable Integer indexOf(Object businessKey) { return positions.get(businessKey); }

    /// Measured or estimated logical length of one item.
    public float extentAt(int index) { return extents[index]; }

    /// Sum of all measured and estimated lengths.
    public double totalExtent() { return top(size()); }

    /// Returns the logical top of a row or the end of the document for the trailing sentinel.
    public double top(int index) {
        Objects.checkIndex(index, sums.length);
        double sum = 0;
        for (int i = index; i > 0; i &= i - 1) sum += sums[i];
        return sum;
    }

    /// Finds the first row whose bottom is strictly beyond the supplied coordinate.
    public int indexAt(double coordinate) {
        if (coordinate <= 0) return 0;
        int index = 0;
        for (int step = Integer.highestOneBit(extents.length); step != 0; step >>>= 1) {
            int next = index + step;
            if (next < sums.length && sums[next] <= coordinate) {
                index = next;
                coordinate -= sums[next];
            }
        }
        return index;
    }

    /// Finds a nearest (zero), previous (negative) or next (positive) aligned stop in logarithmic time.
    /// Returns the reference if no stop exists in the requested direction.
    public double findSnapStop(double reference, int direction, double alignFraction,
                               double viewportExtent, double maxScroll) {
        return findSnapStop(reference, direction, alignFraction, viewportExtent, maxScroll, 0);
    }

    /// Finds an absolute stop within a section starting at the given document coordinate.
    public double findSnapStop(double reference, int direction, double fraction, double viewportExtent,
                               double maxScroll, double documentStart) {
        int count = 0;
        double bottom = documentStart;
        for (int step = Integer.highestOneBit(extents.length); step != 0; step >>>= 1) {
            int next = count + step;
            if (next >= sums.length) continue;
            double end = bottom + sums[next];
            double point = Math.clamp(end - (1 - fraction) * extents[next - 1]
                    - fraction * viewportExtent, 0, maxScroll);
            if (point < reference || direction > 0 && point == reference) {
                count = next;
                bottom = end;
            }
        }
        double before = count == 0 ? reference : Math.clamp(bottom - (1 - fraction) * extents[count - 1]
                - fraction * viewportExtent, 0, maxScroll);
        double after = count == extents.length ? reference
                : Math.clamp(bottom + fraction * (extents[count] - viewportExtent), 0, maxScroll);
        if (direction < 0 || direction == 0 && count == extents.length) return before;
        if (direction > 0 || count == 0) return after;
        return reference - before <= after - reference ? before : after;
    }

    /// Updates one measured extent without walking the suffix.
    public boolean setMeasuredExtent(int index, float extent) {
        if (!Float.isFinite(extent) || extent < 0) throw new IllegalArgumentException("Invalid measured extent");
        double delta = (double) extent - extents[index];
        if (delta == 0) return false;
        extents[index] = extent;
        for (int i = index + 1; i < sums.length; i += Integer.lowestOneBit(i)) sums[i] += delta;
        return true;
    }
}
