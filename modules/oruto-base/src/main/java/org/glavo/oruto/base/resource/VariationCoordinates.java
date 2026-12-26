package org.glavo.oruto.base.resource;

import org.jetbrains.annotations.*;
import java.util.Arrays;

/// Canonical normalized F2Dot14 tuple. Omitted trailing axes are zero.
@NotNullByDefault
@SuppressWarnings("exports")
public final class VariationCoordinates {
    /// Shared default instance.
    public static final VariationCoordinates DEFAULT = new VariationCoordinates(new short[0]);
    /// Snapshot without trailing zeroes.
    private final short @Unmodifiable [] values;
    /// Precomputed cache hash.
    private final int hash;

    /// Takes ownership of the trimmed tuple.
    private VariationCoordinates(short[] tuple) {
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
        return n == 0 ? DEFAULT : new VariationCoordinates(Arrays.copyOf(tuple, n));
    }

    /// Whether the design lies at the default origin.
    public boolean isDefault() { return values.length == 0; }
    /// Number of stored axes.
    public int axisCount() { return values.length; }
    /// Normalized fixed point value, including implicit zeros.
    public short coordF2Dot14(int axis) { return axis >= values.length ? 0 : values[axis]; }
    /// Normalized floating point value.
    public float coordFloat(int axis) { return coordF2Dot14(axis) / 16384f; }
    /// Compares by normalized position.
    @Override public boolean equals(@Nullable Object other) {
        return this == other || other instanceof VariationCoordinates c && Arrays.equals(values, c.values);
    }
    /// Stable cache hash.
    @Override public int hashCode() { return hash; }
    /// Fixed point coordinates.
    @Override public String toString() { return Arrays.toString(values); }
}
