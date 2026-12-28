package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Logical and physical extents with device scale and safe insets.
/// The x, y, width and height of safeInsets give left, top, right and bottom logical inset distances.
@SuppressWarnings("exports")
@NotNullByDefault
public record SurfaceMetrics(Size logicalSize, IntSize physicalSize, float scaleFactor, Rect safeInsets) {
    /// Requires positive finite device pixels per logical unit.
    public SurfaceMetrics {
        Objects.requireNonNull(logicalSize);
        Objects.requireNonNull(physicalSize);
        Objects.requireNonNull(safeInsets);
        if (!Float.isFinite(scaleFactor) || scaleFactor <= 0) {
            throw new IllegalArgumentException("Expected a finite positive scale");
        }
    }
}
