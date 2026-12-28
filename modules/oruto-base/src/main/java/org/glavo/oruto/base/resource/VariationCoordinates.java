package org.glavo.oruto.base.resource;

import org.jetbrains.annotations.*;
import java.util.Arrays;

/// Normalized axis tuple with an F2Dot14 view for OpenType tables. Omitted trailing axes are zero.
@NotNullByDefault
public final class VariationCoordinates {
    /// Shared default instance.
    public static final VariationCoordinates DEFAULT = new VariationCoordinates(new float[0]);
    /// Snapshot without trailing zeroes.
    private final float @Unmodifiable [] values;
    /// Precomputed cache hash.
    private final int hash;

    /// Takes ownership of the trimmed tuple.
    private VariationCoordinates(float[] tuple) {
        values = tuple;
        hash = Arrays.hashCode(tuple);
    }

    /// Validates and snapshots normalized coordinates.
    public static VariationCoordinates ofF2Dot14(short... tuple) {
        int n = tuple.length;
        while (n > 0 && tuple[n-1] == 0) n--;
        for (int i = 0; i < n; i++) {
            if (Math.abs(tuple[i]) > 16384) throw new IllegalArgumentException("Axis outside [-1,1]");
        }
        if (n == 0) return DEFAULT;
        float[] values = new float[n];
        for (int i = 0; i < n; i++) values[i] = tuple[i] / 16384f;
        return new VariationCoordinates(values);
    }

    /// Snapshots normalized axes before table-specific rounding. Distinct positions have distinct cache keys.
    public static VariationCoordinates ofNormalized(float... tuple) {
        int n = tuple.length;
        while (n > 0 && tuple[n - 1] == 0) n--;
        if (n == 0) return DEFAULT;
        float[] values = Arrays.copyOf(tuple, n);
        for (int i = 0; i < n; i++) {
            if (!(Math.abs(values[i]) <= 1)) throw new IllegalArgumentException("Axis outside [-1,1]");
            if (values[i] == 0) values[i] = 0;
        }
        return new VariationCoordinates(values);
    }

    /// Whether the design lies at the default origin.
    public boolean isDefault() { return values.length == 0; }
    /// Number of stored axes.
    public int axisCount() { return values.length; }
    /// Normalized fixed point value, including implicit zeros.
    public short coordF2Dot14(int axis) { return (short) Math.round(coordFloat(axis) * 16384); }
    /// Normalized floating point value.
    public float coordFloat(int axis) { return axis >= values.length ? 0 : values[axis]; }
    /// Compares by normalized position.
    @Override public boolean equals(@Nullable Object other) {
        return this == other || other instanceof VariationCoordinates c && Arrays.equals(values, c.values);
    }
    /// Stable cache hash.
    @Override public int hashCode() { return hash; }
    /// Normalized coordinates.
    @Override public String toString() { return Arrays.toString(values); }
}
