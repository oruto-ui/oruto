package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable slice entry for a {@link PieChartModel}.
@NotNullByDefault
public record PieSlice(String id, String label, double value, @Nullable Color color) {
    /// Validates non-null identifiers and finite non-negative slice value.
    public PieSlice {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException("PieSlice value must be finite and >= 0: " + value);
        }
    }

    /// Creates a slice using the chart's fallback palette color.
    public static PieSlice of(String id, String label, double value) {
        return new PieSlice(id, label, value, null);
    }

    /// Creates a slice with an explicit color override.
    public static PieSlice of(String id, String label, double value, Color color) {
        return new PieSlice(id, label, value, Objects.requireNonNull(color, "color"));
    }
}
