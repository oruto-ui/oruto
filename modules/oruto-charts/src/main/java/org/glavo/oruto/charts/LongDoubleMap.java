package org.glavo.oruto.charts;

import org.jetbrains.annotations.NotNullByDefault;

/// Insert-only sums for one sign and Y axis of a stacked bar plot.
@NotNullByDefault
final class LongDoubleMap {
    /// Nonzero X keys, with zero denoting an unused slot.
    private long[] keys;
    /// Cumulative heights for occupied slots.
    private double[] values;
    /// Wraps linear probes.
    private int mask;
    /// Occupied slots excluding the separate zero key.
    private int size;
    /// Occupancy at which to grow the table.
    private int threshold;
    /// Whether a bar at zero has been seen.
    private boolean hasZero;
    /// Sum for the zero key.
    private double zeroValue;

    /// Reserves space for the expected distinct nonzero coordinates.
    LongDoubleMap(int expectedEntries) {
        int capacity = 16;
        while (capacity * 5L < expectedEntries * 8L) capacity = Math.multiplyExact(capacity, 2);
        allocate(capacity);
    }

    /// Leaves at least three eighths of the table available for probing.
    private void allocate(int capacity) {
        keys = new long[capacity];
        values = new double[capacity];
        mask = capacity - 1;
        threshold = (capacity >>> 3) * 5;
    }

    /// Finds an existing key or its first available slot.
    private int slot(long key) {
        long h = key * 0x9E3779B97F4A7C15L;
        h ^= h >>> 32;
        int index = (int) (h ^ (h >>> 16)) & mask;
        while (keys[index] != 0 && keys[index] != key) index = (index + 1) & mask;
        return index;
    }

    /// Returns the sum without inserting a missing key.
    double getOrDefault(long key, double defaultValue) {
        if (key == 0) return hasZero ? zeroValue : defaultValue;
        int index = slot(key);
        return keys[index] == 0 ? defaultValue : values[index];
    }

    /// Adds a height and returns the previous sum, starting at zero.
    double getAndAdd(long key, double delta) {
        return add(key, delta, true);
    }

    /// Adds a height and returns the resulting cumulative value.
    double addAndGet(long key, double delta) {
        return add(key, delta, false);
    }

    /// Updates either endpoint with a single probe sequence.
    private double add(long key, double delta, boolean returnPrevious) {
        if (key == 0) {
            hasZero = true;
            double previous = zeroValue;
            zeroValue += delta;
            return returnPrevious ? previous : zeroValue;
        }
        int index = slot(key);
        double previous = values[index];
        double sum = previous + delta;
        values[index] = sum;
        if (keys[index] == 0) {
            keys[index] = key;
            if (++size >= threshold) rehash();
        }
        return returnPrevious ? previous : sum;
    }

    /// Preserves accumulated heights when doubling the table.
    private void rehash() {
        var oldKeys = keys;
        var oldValues = values;
        allocate(Math.multiplyExact(oldKeys.length, 2));
        for (int i = 0; i < oldKeys.length; i++) {
            long key = oldKeys[i];
            if (key == 0) continue;
            int index = slot(key);
            keys[index] = key;
            values[index] = oldValues[i];
        }
    }
}
