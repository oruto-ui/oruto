package org.glavo.oruto.charts;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Computed plot geometry, active axis domains, and legend hit rectangles shared between rendering and input handling.
@NotNullByDefault
final class ChartLayout {
    /// Interactive legend item bounding box mapped to a trace ID.
    @NotNullByDefault
    record LegendHit(String traceId, int traceIndex, Rect bounds) {}

    /// Overall chart dimensions.
    final Rect bounds;
    /// Inner clipped plot rectangle where traces render.
    final Rect plotRect;
    /// Active X domain.
    final AxisRange xRange;
    /// Active primary Y domain.
    final AxisRange yRange;
    /// Active secondary Y domain when present.
    final @Nullable AxisRange y2Range;
    /// X axis specification.
    final AxisSpec xSpec;
    /// Primary Y axis specification.
    final AxisSpec ySpec;
    /// Optional secondary Y axis specification.
    final @Nullable AxisSpec y2Spec;
    /// Clickable legend entry boxes.
    final @Unmodifiable List<LegendHit> legendHits;
    /// ModeBar button rectangles (empty when ModeBar is hidden).
    final @Unmodifiable List<ModeBarButton> modeBarButtons;
    /// Vertex and visibility statistics from the frame.
    final ChartRenderStats stats;
    /// Computed natural left axis margin before applying {@code minLeftMargin}.
    final float naturalLeftMargin;
    /// Computed natural right axis margin before applying {@code minRightMargin}.
    final float naturalRightMargin;

    /// One ModeBar action button hit box.
    @NotNullByDefault
    record ModeBarButton(ModeBarAction action, Rect bounds) {}

    /// Built-in Plotly-style ModeBar actions.
    @NotNullByDefault
    enum ModeBarAction {
        ZOOM_BOX,
        PAN,
        BOX_SELECT,
        ZOOM_IN,
        ZOOM_OUT,
        RESET_AXES,
        EXPORT_PDF
    }

    /// Initializes an immutable layout snapshot.
    ChartLayout(Rect bounds, Rect plotRect, AxisRange xRange, AxisRange yRange, @Nullable AxisRange y2Range,
                AxisSpec xSpec, AxisSpec ySpec, @Nullable AxisSpec y2Spec,
                List<LegendHit> legendHits, List<ModeBarButton> modeBarButtons, ChartRenderStats stats) {
        this(bounds, plotRect, xRange, yRange, y2Range, xSpec, ySpec, y2Spec,
                legendHits, modeBarButtons, stats, plotRect.x(), bounds.width() - plotRect.maxX());
    }

    /// Initializes an immutable layout snapshot preserving natural margins for subplot alignment.
    ChartLayout(Rect bounds, Rect plotRect, AxisRange xRange, AxisRange yRange, @Nullable AxisRange y2Range,
                AxisSpec xSpec, AxisSpec ySpec, @Nullable AxisSpec y2Spec,
                List<LegendHit> legendHits, List<ModeBarButton> modeBarButtons, ChartRenderStats stats,
                float naturalLeftMargin, float naturalRightMargin) {
        this.bounds = bounds;
        this.plotRect = plotRect;
        this.xRange = xRange;
        this.yRange = yRange;
        this.y2Range = y2Range;
        this.xSpec = xSpec;
        this.ySpec = ySpec;
        this.y2Spec = y2Spec;
        this.legendHits = List.copyOf(legendHits);
        this.modeBarButtons = List.copyOf(modeBarButtons);
        this.stats = stats;
        this.naturalLeftMargin = naturalLeftMargin;
        this.naturalRightMargin = naturalRightMargin;
    }

    /// Projects a domain X value onto local pixel X (returns {@code NaN} if invalid for scale).
    double xToScreen(double xValue) {
        double t = xSpec.scale().toNormalized(xValue, xRange);
        if (!Double.isFinite(t)) return Double.NaN;
        if (xSpec.inverted()) t = 1.0 - t;
        return plotRect.x() + t * plotRect.width();
    }

    /// Inverts a local pixel X back to domain X.
    double screenToX(double px) {
        if (plotRect.width() <= 0f) return xRange.center();
        double t = (px - plotRect.x()) / plotRect.width();
        if (xSpec.inverted()) t = 1.0 - t;
        return xSpec.scale().fromNormalized(t, xRange);
    }

    /// Projects a domain Y value onto local pixel Y (top-down) for the given vertical axis slot.
    double yToScreen(double yValue, YAxisSlot slot) {
        boolean sec = slot == YAxisSlot.SECONDARY && y2Range != null && y2Spec != null;
        AxisSpec spec = sec ? y2Spec : ySpec;
        AxisRange range = sec ? y2Range : yRange;
        double t = spec.scale().toNormalized(yValue, range);
        if (!Double.isFinite(t)) return Double.NaN;
        if (spec.inverted()) t = 1.0 - t;
        return plotRect.maxY() - t * plotRect.height();
    }

    /// Inverts a local pixel Y back to domain Y on the specified axis slot.
    double screenToY(double py, YAxisSlot slot) {
        boolean sec = slot == YAxisSlot.SECONDARY && y2Range != null && y2Spec != null;
        AxisSpec spec = sec ? y2Spec : ySpec;
        AxisRange range = sec ? y2Range : yRange;
        if (plotRect.height() <= 0f) return range.center();
        double t = (plotRect.maxY() - py) / plotRect.height();
        if (spec.inverted()) t = 1.0 - t;
        return spec.scale().fromNormalized(t, range);
    }
}
