package org.glavo.oruto.charts.scene3d;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Readout produced by hovering or ray-picking a trace inside {@link Chart3DWidget}.
@NotNullByDefault
public record Hover3DInfo(String traceId, String traceName, double x, double y, double z,
                          @Nullable Integer pointIndex, @Nullable String pointLabel, @Nullable Color color) {
    /// Validates non-null identifiers.
    public Hover3DInfo {
        Objects.requireNonNull(traceId, "traceId");
        Objects.requireNonNull(traceName, "traceName");
    }
}
