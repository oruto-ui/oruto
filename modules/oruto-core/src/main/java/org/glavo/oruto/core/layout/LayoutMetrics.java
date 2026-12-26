package org.glavo.oruto.core.layout;

import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Measured physical size in logical units. A missing baseline is NaN.
@SuppressWarnings("exports")
@NotNullByDefault
public record LayoutMetrics(float width, float height, float alphabeticBaseline, float centralBaseline) {
    /// Baselines can lie outside the box but cannot be infinite.
    public LayoutMetrics {
        if (!(width >= 0 && height >= 0) || !Float.isFinite(width) || !Float.isFinite(height)
                || Float.isInfinite(alphabeticBaseline) || Float.isInfinite(centralBaseline)) {
            throw new IllegalArgumentException("Invalid layout metrics");
        }
    }

    /// A box with no exported baseline.
    public static LayoutMetrics of(float width, float height) {
        return new LayoutMetrics(width, height, Float.NaN, Float.NaN);
    }

    /// Whether alignment on this axis is defined.
    public boolean hasBaseline(BaselineKind kind) {
        return !Float.isNaN(baseline(kind));
    }

    /// Offset in the physical box.
    public float baseline(BaselineKind kind) {
        return kind == BaselineKind.CENTRAL ? centralBaseline : alphabeticBaseline;
    }

    /// Extent of a line.
    public float inlineSize(WritingMode mode) {
        return mode.isVertical() ? height : width;
    }

    /// Extent across lines.
    public float blockSize(WritingMode mode) {
        return mode.isVertical() ? width : height;
    }
}
