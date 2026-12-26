package org.glavo.oruto.charts.data;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable timestamp column backed by epoch milliseconds ({@code long[]}) with a numeric {@link DoubleColumn} view.
@NotNullByDefault
public final class TimeColumn {
    /// Shared empty timestamp column.
    public static final TimeColumn EMPTY = new TimeColumn(new long[0]);

    /// Defensive epoch millisecond storage.
    private final long[] epochMillis;
    /// Numeric projection in epoch milliseconds for shared slicing and decimation.
    private final DoubleColumn numeric;

    /// Projects epoch milliseconds once for fast shared axis operations.
    private TimeColumn(long[] owned) {
        this.epochMillis = owned;
        if (owned.length == 0) {
            this.numeric = DoubleColumn.EMPTY;
        } else {
            double[] ms = new double[owned.length];
            for (int i = 0; i < owned.length; i++) {
                ms[i] = owned[i];
            }
            this.numeric = DoubleColumn.ofUnsafe(ms);
        }
    }

    /// Creates a column by defensively copying epoch millisecond timestamps.
    public static TimeColumn ofEpochMillis(long... epochMillis) {
        Objects.requireNonNull(epochMillis, "epochMillis");
        return epochMillis.length == 0 ? EMPTY : new TimeColumn(epochMillis.clone());
    }

    /// Creates a column from an array of instants.
    public static TimeColumn ofInstants(Instant... instants) {
        Objects.requireNonNull(instants, "instants");
        if (instants.length == 0) return EMPTY;
        long[] ms = new long[instants.length];
        for (int i = 0; i < instants.length; i++) {
            ms[i] = Objects.requireNonNull(instants[i], "instant").toEpochMilli();
        }
        return new TimeColumn(ms);
    }

    /// Creates a column from a list of instants.
    public static TimeColumn ofInstants(List<Instant> instants) {
        Objects.requireNonNull(instants, "instants");
        if (instants.isEmpty()) return EMPTY;
        long[] ms = new long[instants.size()];
        for (int i = 0; i < instants.size(); i++) {
            ms[i] = Objects.requireNonNull(instants.get(i), "instant").toEpochMilli();
        }
        return new TimeColumn(ms);
    }

    /// Number of timestamps in this column.
    public int size() {
        return epochMillis.length;
    }

    /// Returns the raw epoch millisecond value at {@code index}.
    public long epochMillis(int index) {
        return epochMillis[index];
    }

    /// Returns the timestamp at {@code index} as an {@link Instant}.
    public Instant instant(int index) {
        return Instant.ofEpochMilli(epochMillis[index]);
    }

    /// Numeric epoch-millisecond column view sharing slicing and decimation pipelines.
    public DoubleColumn asDoubleColumn() {
        return numeric;
    }

    /// True when timestamps appear in non-decreasing order.
    public boolean isMonotonicIncreasing() {
        return numeric.isMonotonicIncreasing();
    }

    /// Returns a defensive copy of the epoch millisecond array.
    public long[] toEpochMillisArray() {
        return epochMillis.clone();
    }

    /// Returns value equality across timestamps.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof TimeColumn t && Arrays.equals(epochMillis, t.epochMillis);
    }

    /// Hashes the timestamp array.
    @Override
    public int hashCode() {
        return Arrays.hashCode(epochMillis);
    }
}
