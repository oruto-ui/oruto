package org.glavo.oruto.core.layout;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Absolute geometry in the current scroll content space, before and after snapping.
@SuppressWarnings("exports")
@NotNullByDefault
public record LayoutGeometry(Rect logicalBounds, Rect snappedLogicalBounds, IntRect devicePixelBounds,
                             LayoutMetrics metrics, boolean relayoutBoundary) {
    /// Requires a complete measurement.
    public LayoutGeometry {
        Objects.requireNonNull(logicalBounds);
        Objects.requireNonNull(snappedLogicalBounds);
        Objects.requireNonNull(devicePixelBounds);
        Objects.requireNonNull(metrics);
    }
}
