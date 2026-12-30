package org.glavo.oruto.core.scroll;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Configuration for a bubbling {@link BringIntoViewEvent} reveal request.
///
/// Alignment ratios use {@link Float#NaN} for minimal scrolling to make the target visible,
/// or a finite value in `[0, 1]` where `0` aligns leading edges, `0.5` centers, and `1`
/// aligns trailing edges.
@NotNullByDefault
public record BringIntoViewOptions(
        @Nullable Rect targetRect,
        float horizontalAlignmentRatio,
        float verticalAlignmentRatio,
        boolean animate) {
    /// Minimal animated scroll keeping the target within enclosing viewports.
    public static final BringIntoViewOptions MINIMAL = new BringIntoViewOptions(null, Float.NaN, Float.NaN, true);
    /// Minimal immediate scroll without animation.
    public static final BringIntoViewOptions MINIMAL_INSTANT = new BringIntoViewOptions(null, Float.NaN, Float.NaN, false);
    /// Animated scroll centering the target along both axes.
    public static final BringIntoViewOptions CENTERED = new BringIntoViewOptions(null, 0.5f, 0.5f, true);

    /// Validates alignment ratios.
    public BringIntoViewOptions {
        validateRatio(horizontalAlignmentRatio, "horizontalAlignmentRatio");
        validateRatio(verticalAlignmentRatio, "verticalAlignmentRatio");
    }

    /// Rejects infinite or out-of-range ratios while preserving {@link Float#NaN}.
    private static void validateRatio(float ratio, String name) {
        if (!Float.isNaN(ratio) && (!Float.isFinite(ratio) || ratio < 0f || ratio > 1f)) {
            throw new IllegalArgumentException(name + " must be NaN or in [0, 1]: " + ratio);
        }
    }

    /// Returns options targeting {@code rect} in the source widget's local coordinates.
    public BringIntoViewOptions withTargetRect(@Nullable Rect rect) {
        return new BringIntoViewOptions(rect, horizontalAlignmentRatio, verticalAlignmentRatio, animate);
    }

    /// Returns options with the given horizontal alignment ratio.
    public BringIntoViewOptions withHorizontalAlignmentRatio(float ratio) {
        return new BringIntoViewOptions(targetRect, ratio, verticalAlignmentRatio, animate);
    }

    /// Returns options with the given vertical alignment ratio.
    public BringIntoViewOptions withVerticalAlignmentRatio(float ratio) {
        return new BringIntoViewOptions(targetRect, horizontalAlignmentRatio, ratio, animate);
    }

    /// Returns options with the given animation preference.
    public BringIntoViewOptions withAnimate(boolean enabled) {
        return new BringIntoViewOptions(targetRect, horizontalAlignmentRatio, verticalAlignmentRatio, enabled);
    }

    /// Computes the unclamped scroll delta along a single axis for a target interval
    /// `[start, start + size]` inside a viewport interval `[0, viewportExtent]`.
    public static double computeAxisDelta(double start, double size, double viewportExtent, float alignmentRatio) {
        if (!(viewportExtent > 0d) || !Double.isFinite(start) || !Double.isFinite(size)) return 0d;
        if (Float.isNaN(alignmentRatio)) {
            if (size >= viewportExtent) return start;
            if (start < 0d) return start;
            double end = start + size;
            if (end > viewportExtent) return end - viewportExtent;
            return 0d;
        }
        return start + alignmentRatio * (size - viewportExtent);
    }
}
