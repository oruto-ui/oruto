package cloud.oruto.charts;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.charts.scale.AxisRange;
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
        boolean showInteractiveOverlays) {

    /// Default autoscaled view with all traces visible and no hover or drag overlays.
    public static final ChartViewState DEFAULT = new ChartViewState(
            null, null, null, Set.of(), null, null, null, false);

    /// Freezes the hidden trace ID set.
    public ChartViewState {
        hiddenTraceIds = Set.copyOf(Objects.requireNonNull(hiddenTraceIds, "hiddenTraceIds"));
    }

    /// Returns a copy with explicit axis range overrides.
    public ChartViewState withRanges(@Nullable AxisRange x, @Nullable AxisRange y, @Nullable AxisRange y2) {
        return new ChartViewState(x, y, y2, hiddenTraceIds, hoverX, hoverY, boxZoomRect, showInteractiveOverlays);
    }

    /// Returns a copy with the specified hidden trace IDs.
    public ChartViewState withHiddenTraceIds(Set<String> hidden) {
        return new ChartViewState(xRange, yRange, secondaryYRange, hidden, hoverX, hoverY, boxZoomRect, showInteractiveOverlays);
    }

    /// Returns a copy with hover coordinates.
    public ChartViewState withHover(@Nullable Double x, @Nullable Double y) {
        return new ChartViewState(xRange, yRange, secondaryYRange, hiddenTraceIds, x, y, boxZoomRect, showInteractiveOverlays);
    }

    /// Returns a copy with an active box-zoom rectangle overlay.
    public ChartViewState withBoxZoomRect(@Nullable Rect rect) {
        return new ChartViewState(xRange, yRange, secondaryYRange, hiddenTraceIds, hoverX, hoverY, rect, showInteractiveOverlays);
    }
}
