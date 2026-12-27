package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Independent document travel, painted area and consumed layout space of a section.
@SuppressWarnings("exports")
@NotNullByDefault
public record SliverGeometry(
        double scrollExtent,
        double paintExtent,
        double layoutExtent,
        double paintOrigin,
        double maxPaintExtent,
        double scrollOffsetCorrection,
        boolean visible,
        boolean hasVisualOverflow) {
    /// Empty zero-extent sliver geometry.
    public static final SliverGeometry ZERO = new SliverGeometry(0d, 0d, 0d, 0d, 0d, 0d, false, false);

    /// Extents are finite and nonnegative. Origins and corrections may be signed.
    public SliverGeometry {
        if (!Double.isFinite(scrollExtent) || scrollExtent < 0 || !Double.isFinite(paintExtent) || paintExtent < 0
                || !Double.isFinite(layoutExtent) || layoutExtent < 0
                || !Double.isFinite(maxPaintExtent) || maxPaintExtent < 0
                || !Double.isFinite(paintOrigin) || !Double.isFinite(scrollOffsetCorrection)) {
            throw new IllegalArgumentException("Invalid sliver geometry");
        }
    }

    /// Normal flow with no overlap or correction.
    public static SliverGeometry of(double scrollExtent, double paintExtent, double layoutExtent) {
        return new SliverGeometry(scrollExtent, paintExtent, layoutExtent, 0, Math.max(scrollExtent, paintExtent),
                0, paintExtent > 0, paintExtent < scrollExtent);
    }

    /// Requests another geometry pass at an adjusted offset without remeasuring children.
    public static SliverGeometry correction(double scrollOffsetCorrection) {
        return new SliverGeometry(0, 0, 0, 0, 0, scrollOffsetCorrection, false, false);
    }
}
