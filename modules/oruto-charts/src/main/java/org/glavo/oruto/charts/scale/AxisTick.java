package org.glavo.oruto.charts.scale;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Single labeled or minor tick mark along an axis domain.
@NotNullByDefault
public record AxisTick(double value, String label, boolean major) {
    /// Rejects non-finite positions and null labels.
    public AxisTick {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Tick value must be finite: " + value);
        }
        Objects.requireNonNull(label, "label");
    }
}
