package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

import java.util.Objects;

/// Section-local logical offsets and paint and cache budgets for one layout pass.
@SuppressWarnings("exports")
@NotNullByDefault
public record SliverConstraints(
        ScrollAxis axis,
        double scrollOffset,
        float crossAxisExtent,
        float viewportExtent,
        double remainingPaintExtent,
        double cacheOrigin,
        double remainingCacheExtent,
        double overlap,
        SliverScrollDirection scrollDirection) {
    /// Extents are nonnegative. Only the cache origin and overlap may be negative.
    public SliverConstraints {
        Objects.requireNonNull(axis);
        Objects.requireNonNull(scrollDirection);
        if (!Double.isFinite(scrollOffset) || scrollOffset < 0
                || !Float.isFinite(crossAxisExtent) || crossAxisExtent < 0
                || !Float.isFinite(viewportExtent) || viewportExtent < 0
                || !Double.isFinite(remainingPaintExtent) || remainingPaintExtent < 0
                || !Double.isFinite(cacheOrigin) || cacheOrigin > 0
                || !Double.isFinite(remainingCacheExtent) || remainingCacheExtent < 0
                || !Double.isFinite(overlap)) {
            throw new IllegalArgumentException("Invalid sliver constraints");
        }
    }

    /// Inclusive start of the section-local realization window.
    public double cacheStart() { return Math.max(0, scrollOffset + cacheOrigin); }

    /// Exclusive end of the section-local realization window.
    public double cacheEnd() { return scrollOffset + cacheOrigin + remainingCacheExtent; }
}
