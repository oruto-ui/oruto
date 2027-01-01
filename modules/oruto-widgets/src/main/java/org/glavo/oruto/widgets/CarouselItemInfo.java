package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Live masked-geometry telemetry exposed per realized item inside {@link CarouselWidget}.
///
/// Item builders can bind overlay opacity, parallax offsets, or badges to {@link #revealFraction()}
/// without forcing child relayout during scroll.
@NotNullByDefault
public record CarouselItemInfo(
        int index,
        float currentExtent,
        float minExtent,
        float maxExtent,
        float revealFraction,
        boolean focal) {
    /// Clamps reveal fraction to `[0, 1]` and rejects negative extents.
    public CarouselItemInfo {
        if (index < 0) throw new IllegalArgumentException("index < 0: " + index);
        currentExtent = Math.max(0f, currentExtent);
        minExtent = Math.max(0f, minExtent);
        maxExtent = Math.max(minExtent, maxExtent);
        revealFraction = Math.clamp(revealFraction, 0f, 1f);
    }
}
