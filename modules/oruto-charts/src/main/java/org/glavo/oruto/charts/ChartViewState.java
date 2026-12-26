package org.glavo.oruto.charts;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.charts.scale.AxisRange;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable transient viewport, visibility, and hover state passed to {@link ChartRenderer}.
@NotNullByDefault
public record ChartViewState(
        @Nullable AxisRange xRange,
        @Nullable AxisRange yRange,
        @Nullable AxisRange secondaryYRange,
        @Unmodifiable Set<String> hiddenTraceIds,
        @Nullable Double hoverX,
        @Nullable Double hoverY,
        @Nullable Rect boxZoomRect,
        boolean showInteractiveOverlays,
        @Nullable ChartSelection selection,
        float minLeftMargin,
        float minRightMargin) {

    /// Default autoscaled view with all traces visible and no hover or drag overlays.
    public static final ChartViewState DEFAULT = new ChartViewState(
            null, null, null, Set.of(), null, null, null, false, null, 0f, 0f);

    /// Convenience constructor matching Slice 36A callers without selection or margin overrides.
    public ChartViewState(@Nullable AxisRange xRange, @Nullable AxisRange yRange, @Nullable AxisRange secondaryYRange,
                          Set<String> hiddenTraceIds, @Nullable Double hoverX, @Nullable Double hoverY,
                          @Nullable Rect boxZoomRect, boolean showInteractiveOverlays) {
        this(xRange, yRange, secondaryYRange, hiddenTraceIds, hoverX, hoverY, boxZoomRect,
                showInteractiveOverlays, null, 0f, 0f);
    }

    /// Freezes the hidden trace ID set.
    public ChartViewState {
        hiddenTraceIds = Set.copyOf(Objects.requireNonNull(hiddenTraceIds, "hiddenTraceIds"));
    }

    /// Returns a copy with explicit axis range overrides.
    public ChartViewState withRanges(@Nullable AxisRange x, @Nullable AxisRange y, @Nullable AxisRange y2) {
        return new ChartViewState(x, y, y2, hiddenTraceIds, hoverX, hoverY, boxZoomRect,
                showInteractiveOverlays, selection, minLeftMargin, minRightMargin);
    }

    /// Returns a copy with the specified hidden trace IDs.
    public ChartViewState withHiddenTraceIds(Set<String> hidden) {
        return new ChartViewState(xRange, yRange, secondaryYRange, hidden, hoverX, hoverY, boxZoomRect,
                showInteractiveOverlays, selection, minLeftMargin, minRightMargin);
    }

    /// Returns a copy with hover coordinates.
    public ChartViewState withHover(@Nullable Double x, @Nullable Double y) {
        return new ChartViewState(xRange, yRange, secondaryYRange, hiddenTraceIds, x, y, boxZoomRect,
                showInteractiveOverlays, selection, minLeftMargin, minRightMargin);
    }

    /// Returns a copy with an active box-zoom rectangle overlay.
    public ChartViewState withBoxZoomRect(@Nullable Rect rect) {
        return new ChartViewState(xRange, yRange, secondaryYRange, hiddenTraceIds, hoverX, hoverY, rect,
                showInteractiveOverlays, selection, minLeftMargin, minRightMargin);
    }

    /// Returns a copy with active point selection brushing state.
    public ChartViewState withSelection(@Nullable ChartSelection sel) {
        return new ChartViewState(xRange, yRange, secondaryYRange, hiddenTraceIds, hoverX, hoverY, boxZoomRect,
                showInteractiveOverlays, sel, minLeftMargin, minRightMargin);
    }

    /// Returns a copy enforcing minimum left/right axis margins for subplot alignment.
    public ChartViewState withMinMargins(float leftPx, float rightPx) {
        return new ChartViewState(xRange, yRange, secondaryYRange, hiddenTraceIds, hoverX, hoverY, boxZoomRect,
                showInteractiveOverlays, selection, Math.max(0f, leftPx), Math.max(0f, rightPx));
    }
}
