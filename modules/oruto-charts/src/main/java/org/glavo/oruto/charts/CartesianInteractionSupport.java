package org.glavo.oruto.charts;

import java.util.LinkedHashMap;
import java.util.Objects;
import org.glavo.oruto.charts.data.DataDecimator;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.YAxisSlot;
import org.glavo.oruto.charts.trace.AreaTrace;
import org.glavo.oruto.charts.trace.BarTrace;
import org.glavo.oruto.charts.trace.CandlestickTrace;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.charts.trace.ScatterTrace;
import org.glavo.oruto.charts.trace.Trace;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateless math and trace-selection helpers extracted from {@link CartesianChartWidget}.
@NotNullByDefault
final class CartesianInteractionSupport {
    /// Utility holder only.
    private CartesianInteractionSupport() {}

    /// Translates first, then zooms about the new focal point in the scale's visual space.
    static AxisRange transformAxis(AxisSpec spec, AxisRange range, double focal, double delta, double factor) {
        var scale = spec.scale();
        if (delta != 0) range = scale.panNormalized(range, spec.inverted() ? -delta : delta);
        if (factor == 1) return range;
        double anchor = scale.fromNormalized(spec.inverted() ? 1 - focal : focal, range);
        return scale.zoomRange(range, anchor, factor);
    }

    /// Evaluates interior point indices inside the brushed marquee rectangle.
    static @Nullable ChartSelection computeBoxSelection(
            ChartLayout layout,
            CartesianPlotModel model,
            java.util.Set<String> hidden,
            float startX,
            float startY,
            float endX,
            float endY
    ) {
        var pr = layout.plotRect;
        float cx = Math.clamp(endX, pr.x(), pr.maxX());
        float cy = Math.clamp(endY, pr.y(), pr.maxY());
        double x0 = layout.screenToX(Math.min(startX, cx));
        double x1 = layout.screenToX(Math.max(startX, cx));
        double y0 = layout.screenToY(Math.max(startY, cy), YAxisSlot.PRIMARY);
        double y1 = layout.screenToY(Math.min(startY, cy), YAxisSlot.PRIMARY);
        if (!Double.isFinite(x0) || !Double.isFinite(x1) || !Double.isFinite(y0) || !Double.isFinite(y1)) {
            return null;
        }
        var xBounds = AxisRange.safe(Math.min(x0, x1), Math.max(x0, x1));
        var yBounds = AxisRange.safe(Math.min(y0, y1), Math.max(y0, y1));
        @Nullable AxisRange y2Bounds = null;
        if (layout.y2Range != null && layout.y2Spec != null) {
            double sy0 = layout.screenToY(Math.max(startY, cy), YAxisSlot.SECONDARY);
            double sy1 = layout.screenToY(Math.min(startY, cy), YAxisSlot.SECONDARY);
            if (Double.isFinite(sy0) && Double.isFinite(sy1)) {
                y2Bounds = AxisRange.safe(Math.min(sy0, sy1), Math.max(sy0, sy1));
            }
        }
        var map = new LinkedHashMap<String, int[]>();
        for (var trace : model.traces()) {
            if (hidden.contains(trace.id())) continue;
            AxisRange targetY = (trace.yAxis() == YAxisSlot.SECONDARY && y2Bounds != null) ? y2Bounds : yBounds;
            int[] matched = collectSelectedIndices(trace, xBounds, targetY);
            if (matched.length > 0) map.put(trace.id(), matched);
        }
        return map.isEmpty() ? null : new ChartSelection(xBounds, yBounds, y2Bounds, map);
    }

    /// Collects sorted primitive indices belonging to {@code trace} inside {@code xBounds x yBounds}.
    static int[] collectSelectedIndices(Trace trace, AxisRange xBounds, AxisRange yBounds) {
        var buf = new DataDecimator.IndexBuffer(64);
        switch (trace) {
            case ScatterTrace s -> {
                for (int i = 0; i < s.pointCount(); i++) {
                    if (xBounds.contains(s.x().get(i)) && yBounds.contains(s.y().get(i))) buf.add(i);
                }
            }
            case LineTrace l -> {
                for (int i = 0; i < l.pointCount(); i++) {
                    if (xBounds.contains(l.x().get(i)) && yBounds.contains(l.y().get(i))) buf.add(i);
                }
            }
            case AreaTrace a -> {
                for (int i = 0; i < a.pointCount(); i++) {
                    if (xBounds.contains(a.x().get(i)) && yBounds.contains(a.y().get(i))) buf.add(i);
                }
            }
            case BarTrace b -> {
                for (int i = 0; i < b.pointCount(); i++) {
                    double yv = b.y().get(i);
                    double lo = Math.min(0.0, yv), hi = Math.max(0.0, yv);
                    if (xBounds.contains(b.x().get(i)) && hi >= yBounds.min() && lo <= yBounds.max()) buf.add(i);
                }
            }
            case CandlestickTrace c -> {
                for (int i = 0; i < c.pointCount(); i++) {
                    if (xBounds.contains(c.x().get(i))
                            && c.high().get(i) >= yBounds.min() && c.low().get(i) <= yBounds.max()) buf.add(i);
                }
            }
            default -> {}
        }
        return buf.toArray();
    }

    /// Finds the ModeBar button index under local coordinates {@code (lx, ly)}, or {@code -1}.
    static int findModeBarButton(ChartLayout layout, float lx, float ly) {
        Objects.requireNonNull(layout, "layout");
        for (int i = 0; i < layout.modeBarButtons.size(); i++) {
            if (layout.modeBarButtons.get(i).bounds().contains(lx, ly)) return i;
        }
        return -1;
    }
}
