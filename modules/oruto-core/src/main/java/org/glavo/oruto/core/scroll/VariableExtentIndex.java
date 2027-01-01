package org.glavo.oruto.core.scroll;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ToFloatFunction;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDelta;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;

/// Keyed variable-length items with double-precision Fenwick sums, logarithmic seeks,
/// and amortized O(log N) incremental tail appends.
@NotNullByDefault
public final class VariableExtentIndex {
    /// Minimum backing array capacity allocated for mutable indices.
    private static final int MIN_CAPACITY = 16;

    /// Source order including off-screen business keys.
    private final ArrayList<Object> keys;
    /// Stable key to current document index.
    private final HashMap<Object, Integer> positions;
    /// Estimated or measured height of each row (length may exceed {@link #size}).
    private float[] extents;
    /// One-based Fenwick tree of partial sums over {@code [0, size)} (index {@code size + 1} valid).
    private double[] sums;
    /// Logical item count currently stored in this index.
    private int size;
    /// True only for {@link #EMPTY}, preventing accidental mutation of the shared sentinel.
    private final boolean immutable;

    /// Empty immutable document with no mutable slots.
    public static final VariableExtentIndex EMPTY = new VariableExtentIndex();

    /// Creates the immutable empty sentinel.
    private VariableExtentIndex() {
        this.keys = new ArrayList<>(0);
        this.positions = new HashMap<>(0);
        this.extents = new float[0];
        this.sums = new double[1];
        this.size = 0;
        this.immutable = true;
    }

    /// Builds the index in linear time, carrying extents across reorders by unique business key.
    public static <T> VariableExtentIndex rebuild(List<T> values, Function<? super T, ?> keyExtractor,
                                                  float estimatedExtent, @Nullable VariableExtentIndex previous) {
        return rebuild(values, keyExtractor, estimatedExtent, null, previous);
    }

    /// Builds the index in linear time using an optional per-item {@code heightHint}, carrying
    /// previously measured extents across reorders by unique business key.
    public static <T> VariableExtentIndex rebuild(List<T> values, Function<? super T, ?> keyExtractor,
                                                  float estimatedExtent,
                                                  @Nullable ToFloatFunction<? super T> heightHint,
                                                  @Nullable VariableExtentIndex previous) {
        Objects.requireNonNull(keyExtractor, "keyExtractor");
        if (!Float.isFinite(estimatedExtent) || estimatedExtent <= 0f) {
            throw new IllegalArgumentException("Invalid estimated extent");
        }
        return values.isEmpty() ? EMPTY
                : new VariableExtentIndex(values, keyExtractor, estimatedExtent, heightHint, previous);
    }

    /// Accumulates each completed Fenwick node into its parent once.
    private <T> VariableExtentIndex(List<T> values, Function<? super T, ?> key, float estimate,
                                    @Nullable ToFloatFunction<? super T> heightHint,
                                    @Nullable VariableExtentIndex old) {
        int n = values.size();
        int cap = Math.max(MIN_CAPACITY, n);
        this.keys = new ArrayList<>(cap);
        this.positions = HashMap.newHashMap(cap);
        this.extents = new float[cap];
        this.sums = new double[cap + 1];
        this.size = n;
        this.immutable = false;
        int i = 0;
        for (T value : values) {
            Object id = Objects.requireNonNull(key.apply(value));
            if (positions.put(id, i) != null) throw new IllegalArgumentException("Duplicate business key");
            keys.add(id);
            @Nullable Integer prior = old == null ? null : old.positions.get(id);
            float est;
            if (old != null && prior != null) {
                est = old.extents[prior];
            } else if (heightHint != null) {
                float hinted = heightHint.applyAsFloat(value);
                est = Float.isFinite(hinted) && hinted >= 0f ? hinted : estimate;
            } else {
                est = estimate;
            }
            extents[i] = est;
            sums[i + 1] = est;
            i++;
        }
        for (int slot = 1; slot < sums.length; slot++) {
            int parent = slot + Integer.lowestOneBit(slot);
            if (parent < sums.length) sums[parent] += sums[slot];
        }
    }

    /// Single-element constructor used when appending to {@link #EMPTY}.
    private VariableExtentIndex(Object businessKey, float estimatedExtent) {
        this.keys = new ArrayList<>(MIN_CAPACITY);
        this.positions = HashMap.newHashMap(MIN_CAPACITY);
        this.extents = new float[MIN_CAPACITY];
        this.sums = new double[MIN_CAPACITY + 1];
        this.size = 0;
        this.immutable = false;
        appendInPlace(businessKey, estimatedExtent);
    }

    /// Appends one keyed item at the tail in amortized O(log N) time.
    /// Returns {@code this} for mutable indices or a new mutable index when called on {@link #EMPTY}.
    public VariableExtentIndex append(Object businessKey, float estimatedExtent) {
        Objects.requireNonNull(businessKey, "businessKey");
        if (!Float.isFinite(estimatedExtent) || estimatedExtent < 0f) {
            throw new IllegalArgumentException("Invalid estimated extent");
        }
        if (immutable) {
            return new VariableExtentIndex(businessKey, estimatedExtent);
        }
        appendInPlace(businessKey, estimatedExtent);
        return this;
    }

    /// Appends multiple keyed items at the tail in amortized O(k log N) time.
    public VariableExtentIndex appendAll(List<?> businessKeys, float[] estimatedExtents) {
        Objects.requireNonNull(businessKeys, "businessKeys");
        Objects.requireNonNull(estimatedExtents, "estimatedExtents");
        if (businessKeys.size() != estimatedExtents.length) {
            throw new IllegalArgumentException("Key and extent counts must match");
        }
        if (businessKeys.isEmpty()) return this;
        VariableExtentIndex target = this;
        for (int i = 0; i < businessKeys.size(); i++) {
            target = target.append(businessKeys.get(i), estimatedExtents[i]);
        }
        return target;
    }

    /// Internal mutable tail append with capacity doubling.
    private void appendInPlace(Object businessKey, float estimatedExtent) {
        if (positions.containsKey(businessKey)) {
            throw new IllegalArgumentException("Duplicate business key");
        }
        int idx = size;
        if (idx == extents.length) {
            int nextCap = Math.max(MIN_CAPACITY, extents.length * 2);
            extents = Arrays.copyOf(extents, nextCap);
            sums = new double[nextCap + 1];
            size = idx + 1;
            extents[idx] = estimatedExtent;
            keys.add(businessKey);
            positions.put(businessKey, idx);
            rebuildTree();
            return;
        }
        size = idx + 1;
        extents[idx] = estimatedExtent;
        keys.add(businessKey);
        positions.put(businessKey, idx);
        for (int i = idx + 1; i < sums.length; i += Integer.lowestOneBit(i)) {
            sums[i] += estimatedExtent;
        }
    }

    /// Inserts {@code newKeys} with {@code newExtents} at {@code index}, preserving measured extents
    /// of untouched rows. Delegates to {@link #appendAll} when inserting at the tail.
    public VariableExtentIndex insertAt(int index, List<?> newKeys, float[] newExtents) {
        Objects.checkIndex(index, size + 1);
        Objects.requireNonNull(newKeys, "newKeys");
        Objects.requireNonNull(newExtents, "newExtents");
        int add = newKeys.size();
        if (add != newExtents.length) {
            throw new IllegalArgumentException("Key and extent counts must match");
        }
        if (add == 0) return this;
        if (index == size) return appendAll(newKeys, newExtents);
        var seen = HashMap.<Object, Boolean>newHashMap(add);
        for (int i = 0; i < add; i++) {
            Object id = Objects.requireNonNull(newKeys.get(i), "businessKey");
            float ext = newExtents[i];
            if (!Float.isFinite(ext) || ext < 0f) {
                throw new IllegalArgumentException("Invalid estimated extent");
            }
            if (positions.containsKey(id) || seen.put(id, Boolean.TRUE) != null) {
                throw new IllegalArgumentException("Duplicate business key");
            }
        }
        int nextSize = size + add;
        ensureCapacity(nextSize);
        System.arraycopy(extents, index, extents, index + add, size - index);
        System.arraycopy(newExtents, 0, extents, index, add);
        keys.addAll(index, newKeys);
        size = nextSize;
        for (int i = index; i < size; i++) {
            positions.put(keys.get(i), i);
        }
        rebuildTree();
        return this;
    }

    /// Removes {@code count} contiguous items starting at {@code index}, preserving measured extents
    /// of untouched rows.
    public VariableExtentIndex removeRange(int index, int count) {
        Objects.checkFromIndexSize(index, count, size);
        if (count == 0) return this;
        if (count == size) return EMPTY;
        for (int i = 0; i < count; i++) {
            positions.remove(keys.get(index + i));
        }
        int tail = size - (index + count);
        if (tail > 0) {
            System.arraycopy(extents, index + count, extents, index, tail);
        }
        keys.subList(index, index + count).clear();
        size -= count;
        for (int i = index; i < size; i++) {
            positions.put(keys.get(i), i);
        }
        rebuildTree();
        return this;
    }

    /// Moves {@code count} contiguous items from {@code fromIndex} to post-removal index {@code toIndex},
    /// preserving every measured extent.
    public VariableExtentIndex moveRange(int fromIndex, int toIndex, int count) {
        if (count <= 0) throw new IllegalArgumentException("count must be positive");
        Objects.checkFromIndexSize(fromIndex, count, size);
        Objects.checkFromIndexSize(toIndex, count, size);
        if (fromIndex == toIndex) return this;
        float[] movedExtents = Arrays.copyOfRange(extents, fromIndex, fromIndex + count);
        var movedKeys = new ArrayList<Object>(keys.subList(fromIndex, fromIndex + count));
        if (fromIndex < toIndex) {
            int shift = toIndex - fromIndex;
            System.arraycopy(extents, fromIndex + count, extents, fromIndex, shift);
        } else {
            int shift = fromIndex - toIndex;
            System.arraycopy(extents, toIndex, extents, toIndex + count, shift);
        }
        System.arraycopy(movedExtents, 0, extents, toIndex, count);
        keys.subList(fromIndex, fromIndex + count).clear();
        keys.addAll(toIndex, movedKeys);
        int lo = Math.min(fromIndex, toIndex);
        int hi = Math.max(fromIndex, toIndex) + count;
        for (int i = lo; i < hi; i++) {
            positions.put(keys.get(i), i);
        }
        rebuildTree();
        return this;
    }

    /// Grows backing arrays to accommodate at least {@code required} items.
    private void ensureCapacity(int required) {
        if (required <= extents.length) return;
        int nextCap = Math.max(MIN_CAPACITY, extents.length);
        while (nextCap < required) nextCap *= 2;
        extents = Arrays.copyOf(extents, nextCap);
        sums = new double[nextCap + 1];
    }

    /// Recomputes Fenwick partial sums across the full capacity so future tail appends stay O(log N).
    private void rebuildTree() {
        Arrays.fill(sums, 0d);
        for (int i = 0; i < size; i++) {
            sums[i + 1] = extents[i];
        }
        for (int slot = 1; slot < sums.length; slot++) {
            int parent = slot + Integer.lowestOneBit(slot);
            if (parent < sums.length) sums[parent] += sums[slot];
        }
    }

    /// Number of indexed items.
    public int size() { return size; }

    /// Whether the document contains no items.
    public boolean isEmpty() { return size == 0; }

    /// Read-only view of business keys in document order.
    public @UnmodifiableView List<Object> keys() { return Collections.unmodifiableList(keys); }

    /// Stable business identity at a document index.
    public Object keyAt(int index) {
        Objects.checkIndex(index, size);
        return keys.get(index);
    }

    /// Current index of a business key, or null if absent.
    public @Nullable Integer indexOf(Object businessKey) { return positions.get(businessKey); }

    /// Measured or estimated logical length of one item.
    public float extentAt(int index) {
        Objects.checkIndex(index, size);
        return extents[index];
    }

    /// Sum of all measured and estimated lengths.
    public double totalExtent() { return top(size); }

    /// Returns the logical top of a row or the end of the document for the trailing sentinel.
    public double top(int index) {
        Objects.checkIndex(index, size + 1);
        double sum = 0;
        for (int i = index; i > 0; i &= i - 1) sum += sums[i];
        return sum;
    }

    /// Finds the first row whose bottom is strictly beyond the supplied coordinate.
    public int indexAt(double coordinate) {
        if (coordinate <= 0 || size == 0) return 0;
        int index = 0;
        for (int step = Integer.highestOneBit(size); step != 0; step >>>= 1) {
            int next = index + step;
            if (next <= size && sums[next] <= coordinate) {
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
        if (size == 0) return reference;
        int count = 0;
        double bottom = documentStart;
        for (int step = Integer.highestOneBit(size); step != 0; step >>>= 1) {
            int next = count + step;
            if (next > size) continue;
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
        double after = count == size ? reference
                : Math.clamp(bottom + fraction * (extents[count] - viewportExtent), 0, maxScroll);
        if (direction < 0 || direction == 0 && count == size) return before;
        if (direction > 0 || count == 0) return after;
        return reference - before <= after - reference ? before : after;
    }

    /// Outcome of applying a {@link ListDelta} incrementally to a {@link VariableExtentIndex}.
    @NotNullByDefault
    public record DeltaPatch(VariableExtentIndex index, boolean updatesOnly, boolean tailOnly) {}

    /// Validates and applies an incremental {@link ListDelta} to {@code extents}.
    /// Pre-validates bounds, non-null keys, and duplicate keys across both {@code tailOnly} appends
    /// and structural changes so incompatible deltas return {@code null} without mutating {@code extents}.
    public static <T> @Nullable DeltaPatch applyDelta(
            VariableExtentIndex extents,
            ListDelta<T> delta,
            List<T> nextValues,
            Function<? super T, ?> keyExtractor,
            float estimatedExtent
    ) {
        if (delta.changes().isEmpty()) return null;
        boolean tailOnly = true;
        boolean updatesOnly = true;
        int simSize = extents.size();
        for (var change : delta.changes()) {
            switch (change) {
                case ListChange.Inserted<T> ins -> {
                    updatesOnly = false;
                    if (ins.index() != simSize) tailOnly = false;
                    if (ins.index() > simSize) return null;
                    simSize += ins.items().size();
                }
                case ListChange.Removed<T> rem -> {
                    updatesOnly = false;
                    tailOnly = false;
                    if (rem.index() + rem.count() > simSize) return null;
                    simSize -= rem.count();
                }
                case ListChange.Moved<T> mov -> {
                    updatesOnly = false;
                    tailOnly = false;
                    if (mov.fromIndex() + mov.count() > simSize || mov.toIndex() + mov.count() > simSize) return null;
                }
                case ListChange.Replaced<T> rep -> {
                    tailOnly = false;
                    if (rep.index() + rep.items().size() > simSize) return null;
                }
                case ListChange.Updated<T> upd -> {
                    tailOnly = false;
                    if (upd.index() + upd.count() > simSize) return null;
                }
                default -> {
                    return null;
                }
            }
        }
        if (simSize != nextValues.size()) return null;
        if (updatesOnly) {
            return new DeltaPatch(extents, true, false);
        }
        // Pre-validate every inserted key before mutating extents so duplicate or null keys fall back atomically.
        var seen = new HashMap<Object, Boolean>();
        for (var change : delta.changes()) {
            if (change instanceof ListChange.Replaced<T>) return null;
            if (change instanceof ListChange.Inserted<T> ins) {
                for (T item : ins.items()) {
                    Object id = Objects.requireNonNull(keyExtractor.apply(item));
                    if (extents.indexOf(id) != null || seen.put(id, Boolean.TRUE) != null) return null;
                }
            }
        }
        VariableExtentIndex updated = extents;
        if (tailOnly) {
            for (var change : delta.changes()) {
                if (change instanceof ListChange.Inserted<T> ins) {
                    for (T item : ins.items()) {
                        updated = updated.append(Objects.requireNonNull(keyExtractor.apply(item)), estimatedExtent);
                    }
                }
            }
            return new DeltaPatch(updated, false, true);
        }
        for (var change : delta.changes()) {
            switch (change) {
                case ListChange.Inserted<T> ins -> {
                    int n = ins.items().size();
                    var newKeys = new ArrayList<Object>(n);
                    var newExtents = new float[n];
                    for (int i = 0; i < n; i++) {
                        newKeys.add(Objects.requireNonNull(keyExtractor.apply(ins.items().get(i))));
                        newExtents[i] = estimatedExtent;
                    }
                    updated = updated.insertAt(ins.index(), newKeys, newExtents);
                }
                case ListChange.Removed<T> rem -> updated = updated.removeRange(rem.index(), rem.count());
                case ListChange.Moved<T> mov -> updated = updated.moveRange(mov.fromIndex(), mov.toIndex(), mov.count());
                case ListChange.Updated<T> _ -> {}
                default -> {
                    return null;
                }
            }
        }
        return new DeltaPatch(updated, false, false);
    }

    /// Updates one measured extent without walking the suffix.
    public boolean setMeasuredExtent(int index, float extent) {
        Objects.checkIndex(index, size);
        if (immutable) throw new UnsupportedOperationException("Cannot mutate empty sentinel");
        if (!Float.isFinite(extent) || extent < 0) throw new IllegalArgumentException("Invalid measured extent");
        double delta = (double) extent - extents[index];
        if (delta == 0) return false;
        extents[index] = extent;
        for (int i = index + 1; i < sums.length; i += Integer.lowestOneBit(i)) sums[i] += delta;
        return true;
    }
}
