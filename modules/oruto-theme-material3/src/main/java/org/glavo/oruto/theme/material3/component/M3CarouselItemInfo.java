package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Live masked-geometry telemetry exposed per realized item inside {@link M3CarouselWidget}.
///
/// Item builders can bind overlay opacity, parallax offsets, or badges to {@link #revealFraction()}
/// without forcing child relayout during scroll.
/// @deprecated Use {@link org.glavo.oruto.widgets.CarouselItemInfo} directly.
@Deprecated(forRemoval = true)
@NotNullByDefault
public record M3CarouselItemInfo(
        int index,
        float currentExtent,
        float minExtent,
        float maxExtent,
        float revealFraction,
        boolean focal) {
    /// Clamps reveal fraction to `[0, 1]` and rejects negative extents.
    public M3CarouselItemInfo {
        if (index < 0) throw new IllegalArgumentException("index < 0: " + index);
        currentExtent = Math.max(0f, currentExtent);
        minExtent = Math.max(0f, minExtent);
        maxExtent = Math.max(minExtent, maxExtent);
        revealFraction = Math.clamp(revealFraction, 0f, 1f);
    }
}
