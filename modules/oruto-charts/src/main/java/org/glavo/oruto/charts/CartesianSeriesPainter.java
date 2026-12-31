package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.charts.data.DataDecimator;
import org.glavo.oruto.charts.data.DecimationMode;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.scale.LogScale;
import org.glavo.oruto.charts.scale.YAxisSlot;
import org.glavo.oruto.charts.trace.AreaTrace;
import org.glavo.oruto.charts.trace.BarMode;
import org.glavo.oruto.charts.trace.BarTrace;
import org.glavo.oruto.charts.trace.BoxPlotTrace;
import org.glavo.oruto.charts.trace.CandlestickTrace;
import org.glavo.oruto.charts.trace.ContourTrace;
import org.glavo.oruto.charts.trace.HeatmapTrace;
import org.glavo.oruto.charts.trace.HistogramTrace;
import org.glavo.oruto.charts.trace.LineInterpolation;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.charts.trace.MarkerShape;
import org.glavo.oruto.charts.trace.ScatterTrace;
import org.glavo.oruto.charts.trace.SweepTrace;
import org.glavo.oruto.charts.trace.WaterfallTrace;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.theme.ThemePalette;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Paints Cartesian traces using reusable per-thread decimation buffers.
@NotNullByDefault
final class CartesianSeriesPainter {
    /// No instances.
    private CartesianSeriesPainter() {}

    /// Per-thread reusable primitive index buffer for zero-boxing decimation.
    private static final ThreadLocal<DataDecimator.IndexBuffer> INDEX_BUF =
            ThreadLocal.withInitial(() -> new DataDecimator.IndexBuffer(2048));

    /// Per-thread reusable scratch slots avoiding lambda capture arrays and race conditions across concurrent exports.
    private static final ThreadLocal<FrameScratch> SCRATCH = ThreadLocal.withInitial(FrameScratch::new);

    /// Thread-local mutable slots populated inside {@link Canvas#withClip} lambdas.
    @NotNullByDefault
    private static final class FrameScratch {
        /// Stats collected for the current render pass.
        ChartRenderStats stats = ChartRenderStats.EMPTY;
        /// Reusable index buffers for dual-bound area band decimation.
        final DataDecimator.IndexBuffer upperIndexBuf = new DataDecimator.IndexBuffer(2048);
        /// Decimation indices for the lower boundary.
        final DataDecimator.IndexBuffer lowerIndexBuf = new DataDecimator.IndexBuffer(2048);
    }

    /// Draws visible series in back-to-front order and records their vertex counts.
    static void paintSeries(Canvas plot, ChartLayout layout, ChartRenderer.PlotKey key) {
        paintSeries(plot, layout, key, false);
    }

    /// Draws visible series, optionally omitting {@link SweepTrace} entries handled by bucketed caches.
    static void paintSeries(Canvas plot, ChartLayout layout, ChartRenderer.PlotKey key, boolean skipSweep) {
        var model = key.model();
        var viewState = key.view();
        var palette = key.theme().palette();
        var engine = ChartChrome.textEngine();
        var fonts = key.fonts();
        var locale = key.locale();
        // Precompute bar group/stack metadata.
        int totalDataPoints = 0;
        int renderedVertices = 0;
        int visibleTraces = 0;

        var barTraces = new ArrayList<IndexedBar>();
        for (int i = 0; i < model.traces().size(); i++) {
            var trace = model.traces().get(i);
            if (viewState.hiddenTraceIds().contains(trace.id())) continue;
            totalDataPoints += trace.pointCount();
            visibleTraces++;
            if (trace instanceof BarTrace bar) {
                barTraces.add(new IndexedBar(i, bar, model.colorOf(i)));
            }
        }

        // Pass 0: Heatmap and Contour traces sit beneath gridlines and overlays.
        for (int i = 0; i < model.traces().size(); i++) {
            var trace = model.traces().get(i);
            if (viewState.hiddenTraceIds().contains(trace.id())) continue;
            if (trace instanceof HeatmapTrace heatTrace) {
                renderedVertices += StatisticalSeriesPainter.paintHeatmap(plot, layout, heatTrace, engine, fonts, locale);
            } else if (trace instanceof ContourTrace contourTrace) {
                renderedVertices += StatisticalSeriesPainter.paintContour(plot, layout, contourTrace, palette);
            }
        }

        // Pass 1: Area traces (bands & fills sit cleanly behind lines/markers).
        var indexBuf = INDEX_BUF.get();
        var scratch = SCRATCH.get();
        for (int i = 0; i < model.traces().size(); i++) {
            var trace = model.traces().get(i);
            if (viewState.hiddenTraceIds().contains(trace.id())) continue;
            if (trace instanceof AreaTrace areaTrace) {
                renderedVertices += paintAreaTrace(plot, layout, areaTrace, model.colorOf(i),
                        indexBuf, scratch.upperIndexBuf, scratch.lowerIndexBuf);
            }
        }

        // Pass 2: Bar & Histogram traces.
        if (!barTraces.isEmpty()) {
            renderedVertices += paintBars(plot, layout, barTraces, model.barMode(), viewState.selection());
        }
        for (int i = 0; i < model.traces().size(); i++) {
            var trace = model.traces().get(i);
            if (viewState.hiddenTraceIds().contains(trace.id())) continue;
            if (trace instanceof HistogramTrace histTrace) {
                renderedVertices += StatisticalSeriesPainter.paintHistogram(plot, layout, histTrace, model.colorOf(i), palette);
            } else if (!skipSweep && trace instanceof SweepTrace sweepTrace) {
                SweepTraceBucketCache.renderDirect(plot, sweepTrace, layout, model.colorOf(i));
            }
        }

        // Pass 2b: Financial candlesticks, waterfall bars & statistical box plots.
        for (int i = 0; i < model.traces().size(); i++) {
            var trace = model.traces().get(i);
            if (viewState.hiddenTraceIds().contains(trace.id())) continue;
            if (trace instanceof CandlestickTrace candle) {
                renderedVertices += StatisticalSeriesPainter.paintCandlestick(plot, layout, candle, palette, viewState.selection());
            } else if (trace instanceof WaterfallTrace wf) {
                renderedVertices += StatisticalSeriesPainter.paintWaterfall(plot, layout, wf, engine, fonts, locale, palette);
            } else if (trace instanceof BoxPlotTrace boxTrace) {
                renderedVertices += StatisticalSeriesPainter.paintBoxPlot(plot, layout, boxTrace, model.colorOf(i), palette);
            }
        }

        // Pass 3: Line traces.
        for (int i = 0; i < model.traces().size(); i++) {
            var trace = model.traces().get(i);
            if (viewState.hiddenTraceIds().contains(trace.id())) continue;
            if (trace instanceof LineTrace lineTrace) {
                renderedVertices += paintLineTrace(plot, layout, lineTrace, model.colorOf(i), indexBuf);
            }
        }

        // Pass 4: Scatter / bubble traces.
        for (int i = 0; i < model.traces().size(); i++) {
            var trace = model.traces().get(i);
            if (viewState.hiddenTraceIds().contains(trace.id())) continue;
            if (trace instanceof ScatterTrace scatterTrace) {
                renderedVertices += paintScatterTrace(plot, layout, scatterTrace, model.colorOf(i), palette, viewState.selection());
            }
        }

        // Store computed stats via thread-local scratch slots.
        scratch.stats = new ChartRenderStats(totalDataPoints, renderedVertices, visibleTraces);
    }

    /// Retrieves and clears the statistics for the completed clip.
    static ChartRenderStats takeStats() {
        var scratch = SCRATCH.get();
        ChartRenderStats stats = scratch.stats;
        scratch.stats = ChartRenderStats.EMPTY;
        return stats;
    }

    /// Paints an area or upper/lower confidence band trace, returning the emitted vertex count.
    private static int paintAreaTrace(Canvas canvas, ChartLayout layout, AreaTrace trace, Color color,
                                      DataDecimator.IndexBuffer indexBuf,
                                      DataDecimator.IndexBuffer upperBuf,
                                      DataDecimator.IndexBuffer lowerBuf) {
        int n = trace.pointCount();
        if (n < 2) return 0;
        var xs = trace.x();
        var ys = trace.y();
        @Nullable var lower = trace.yLower();
        double minX = layout.xRange.min();
        double maxX = layout.xRange.max();

        DecimationMode mode = trace.decimation();
        int buckets = Math.max(64, (int) Math.ceil(layout.plotRect.width()));
        if (mode == DecimationMode.AUTO) {
            mode = (xs.isMonotonicIncreasing() && n > buckets * 2) ? DecimationMode.MIN_MAX : DecimationMode.NONE;
        }
        if (mode == DecimationMode.MIN_MAX) {
            if (lower != null) {
                DataDecimator.minMaxBuckets(xs, ys, minX, maxX, buckets, upperBuf);
                DataDecimator.minMaxBuckets(xs, lower, minX, maxX, buckets, lowerBuf);
                mergeSortedIndices(upperBuf, lowerBuf, indexBuf);
            } else {
                DataDecimator.minMaxBuckets(xs, ys, minX, maxX, buckets, indexBuf);
            }
        } else if (mode == DecimationMode.LTTB) {
            DataDecimator.lttb(xs, ys, minX, maxX, buckets * 2, indexBuf);
        } else {
            indexBuf.clear();
            long slice = DataDecimator.visibleSlice(xs, n, minX, maxX);
            int s = DataDecimator.sliceStart(slice);
            int e = DataDecimator.sliceEnd(slice);
            for (int i = s; i < e; i++) indexBuf.add(i);
        }

        int m = indexBuf.size();
        if (m < 2) return 0;

        float basePy = (float) layout.yToScreen(trace.baseline(), trace.yAxis());
        if (!Float.isFinite(basePy)) basePy = layout.plotRect.maxY();

        float alpha = Math.clamp(trace.opacity() * trace.fillAlpha(), 0f, 1f);
        Brush fillBrush;
        if (trace.gradientFill()) {
            fillBrush = Gradient.linear(0f, layout.plotRect.y(), 0f, layout.plotRect.maxY(),
                    ChartChrome.withAlpha(color, alpha), ChartChrome.withAlpha(color, alpha * 0.08f));
        } else {
            fillBrush = Brush.solid(ChartChrome.withAlpha(color, alpha));
        }

        int vertices = 0;
        var strokePath = trace.strokeLine() ? Path.builder() : null;
        int pos = 0;
        while (pos < m) {
            // Skip invalid/gap points.
            int idx = indexBuf.get(pos);
            float sx = (float) layout.xToScreen(xs.get(idx));
            float sy = (float) layout.yToScreen(ys.get(idx), trace.yAxis());
            float sl = lower != null ? (float) layout.yToScreen(lower.get(idx), trace.yAxis()) : basePy;
            if (!Float.isFinite(sx) || !Float.isFinite(sy) || !Float.isFinite(sl)) {
                pos++;
                continue;
            }
            int segStart = pos;
            var poly = Path.builder();
            poly.moveTo(sx, sy);
            if (strokePath != null) strokePath.moveTo(sx, sy);
            int segEnd = pos + 1;
            while (segEnd < m) {
                int nextIdx = indexBuf.get(segEnd);
                float nx = (float) layout.xToScreen(xs.get(nextIdx));
                float ny = (float) layout.yToScreen(ys.get(nextIdx), trace.yAxis());
                float nl = lower != null ? (float) layout.yToScreen(lower.get(nextIdx), trace.yAxis()) : basePy;
                if (!Float.isFinite(nx) || !Float.isFinite(ny) || !Float.isFinite(nl)) break;
                poly.lineTo(nx, ny);
                if (strokePath != null) strokePath.lineTo(nx, ny);
                segEnd++;
            }
            if (segEnd - segStart >= 2) {
                for (int back = segEnd - 1; back >= segStart; back--) {
                    int bIdx = indexBuf.get(back);
                    float bx = (float) layout.xToScreen(xs.get(bIdx));
                    float bl = lower != null ? (float) layout.yToScreen(lower.get(bIdx), trace.yAxis()) : basePy;
                    poly.lineTo(bx, bl);
                }
                poly.closePath();
                canvas.fillPath(poly.build(), FillRule.NON_ZERO, fillBrush);
                vertices += (segEnd - segStart) * 2;
            }
            pos = segEnd;
        }

        if (strokePath != null) {
            Path sp = strokePath.build();
            if (!sp.isEmpty()) {
                canvas.strokePath(sp,
                        Stroke.width(trace.lineWidth()).capRound().joinRound(),
                        Brush.solid(ChartChrome.withAlpha(color, trace.opacity())));
            }
        }
        return vertices;
    }

    /// Merges two ascending index buffers into {@code out} without duplicates.
    private static void mergeSortedIndices(DataDecimator.IndexBuffer a, DataDecimator.IndexBuffer b,
                                           DataDecimator.IndexBuffer out) {
        out.clear();
        int ia = 0, ib = 0, na = a.size(), nb = b.size();
        while (ia < na && ib < nb) {
            int va = a.get(ia), vb = b.get(ib);
            if (va < vb) {
                appendUnique(out, va);
                ia++;
            } else if (vb < va) {
                appendUnique(out, vb);
                ib++;
            } else {
                appendUnique(out, va);
                ia++;
                ib++;
            }
        }
        while (ia < na) appendUnique(out, a.get(ia++));
        while (ib < nb) appendUnique(out, b.get(ib++));
    }

    /// Appends {@code index} only when it differs from the previous entry in {@code out}.
    private static void appendUnique(DataDecimator.IndexBuffer out, int index) {
        if (out.size() == 0 || out.last() != index) {
            out.add(index);
        }
    }

    /// Paints grouped, stacked, or overlaid bar traces, returning the emitted bar vertex count.
    private static int paintBars(Canvas canvas, ChartLayout layout, List<IndexedBar> bars, BarMode barMode,
                                 @Nullable ChartSelection selection) {
        int seriesCount = bars.size();
        if (seriesCount == 0) return 0;
        boolean hasSelection = selection != null && !selection.isEmpty();

        double slotWidth = estimateBarSlotWidth(bars, layout.xRange);
        float pxPerUnit = (float) (layout.plotRect.width() / layout.xRange.span());
        @Nullable LongDoubleMap posStack = null, negStack = null;
        @Nullable LongDoubleMap posStack2 = null, negStack2 = null;
        int vertices = 0;

        for (int s = 0; s < seriesCount; s++) {
            var item = bars.get(s);
            var bar = item.trace;
            float alpha = bar.opacity();
            var brush = Brush.solid(ChartChrome.withAlpha(item.color, alpha));
            float fullSlotPx = Math.max(2f, (float) (slotWidth * pxPerUnit) * bar.barWidthFraction());
            float barW = barMode == BarMode.GROUP ? Math.max(1.5f, (fullSlotPx - (seriesCount - 1) * 1.5f) / seriesCount)
                    : fullSlotPx;
            float groupOffset = barMode == BarMode.GROUP
                    ? -fullSlotPx * 0.5f + s * (barW + 1.5f)
                    : -barW * 0.5f;
            float radius = Math.min(bar.cornerRadius(), barW * 0.45f);
            boolean secondary = bar.yAxis() == YAxisSlot.SECONDARY;
            AxisSpec targetYSpec = secondary && layout.y2Spec != null ? layout.y2Spec : layout.ySpec;
            boolean targetLog = targetYSpec.scale() instanceof LogScale;

            int n = bar.pointCount();
            for (int i = 0; i < n; i++) {
                boolean selected = !hasSelection || selection.contains(bar.id(), i);
                var barBrush = selected ? brush : Brush.solid(ChartChrome.withAlpha(item.color, alpha * 0.28f));
                double xv = bar.x().get(i);
                double yv = bar.y().get(i);
                if (!Double.isFinite(xv) || !Double.isFinite(yv)) continue;
                float cx = (float) layout.xToScreen(xv);
                if (!Float.isFinite(cx) || cx + barW < layout.plotRect.x() || cx - barW > layout.plotRect.maxX()) {
                    continue;
                }

                double y0, y1;
                if (barMode == BarMode.STACK && !targetLog) {
                    long key = Math.round(xv * 1e4);
                    boolean positive = yv >= 0.0;
                    @Nullable LongDoubleMap stack = secondary
                            ? (positive ? posStack2 : negStack2)
                            : (positive ? posStack : negStack);
                    if (stack == null) {
                        stack = new LongDoubleMap(Math.clamp(n, 16, 1024));
                        if (secondary) {
                            if (positive) posStack2 = stack;
                            else negStack2 = stack;
                        } else {
                            if (positive) posStack = stack;
                            else negStack = stack;
                        }
                    }
                    y0 = stack.getAndAdd(key, yv);
                    y1 = y0 + yv;
                } else {
                    y0 = targetLog
                            ? (secondary && layout.y2Range != null ? layout.y2Range.min() : layout.yRange.min())
                            : 0.0;
                    y1 = yv;
                }

                float py0 = (float) layout.yToScreen(y0, bar.yAxis());
                float py1 = (float) layout.yToScreen(y1, bar.yAxis());
                if (!Float.isFinite(py0) || !Float.isFinite(py1)) continue;
                float top = Math.min(py0, py1);
                float bot = Math.max(py0, py1);
                float bh = Math.max(1f, bot - top);
                float bx = cx + groupOffset;
                if (radius > 0.5f && bh > 2f && barMode != BarMode.STACK) {
                    canvas.fillRoundedRect(RoundedRect.of(bx, top, barW, bh, Math.min(radius, bh * 0.45f)), barBrush);
                } else {
                    canvas.fillRect(new Rect(bx, top, barW, bh), barBrush);
                }
                vertices += 4;
            }
        }
        return vertices;
    }

    /// Estimates the spacing between adjacent bar slots in domain X units.
    private static double estimateBarSlotWidth(List<IndexedBar> bars, AxisRange xRange) {
        double minStep = Double.POSITIVE_INFINITY;
        for (var item : bars) {
            var xs = item.trace.x();
            int n = xs.size();
            for (int i = 1; i < n; i++) {
                double d = Math.abs(xs.get(i) - xs.get(i - 1));
                if (d > 1e-9 && d < minStep) minStep = d;
            }
        }
        return Double.isFinite(minStep) ? minStep : Math.max(0.1, xRange.span() / 6.0);
    }

    /// Paints a line trace with decimation, optional Fritsch-Carlson monotone cubic smoothing, and markers.
    private static int paintLineTrace(Canvas canvas, ChartLayout layout, LineTrace trace, Color color,
                                      DataDecimator.IndexBuffer indexBuf) {
        int n = trace.pointCount();
        if (n == 0) return 0;
        var xs = trace.x();
        var ys = trace.y();
        double minX = layout.xRange.min();
        double maxX = layout.xRange.max();

        DecimationMode mode = trace.decimation();
        int buckets = Math.max(64, (int) Math.ceil(layout.plotRect.width()));
        if (mode == DecimationMode.AUTO) {
            mode = (xs.isMonotonicIncreasing() && n > buckets * 2) ? DecimationMode.MIN_MAX : DecimationMode.NONE;
        }
        if (mode == DecimationMode.MIN_MAX) {
            DataDecimator.minMaxBuckets(xs, ys, minX, maxX, buckets, indexBuf);
        } else if (mode == DecimationMode.LTTB) {
            DataDecimator.lttb(xs, ys, minX, maxX, buckets * 2, indexBuf);
        } else {
            indexBuf.clear();
            long slice = DataDecimator.visibleSlice(xs, n, minX, maxX);
            int s = DataDecimator.sliceStart(slice);
            int e = DataDecimator.sliceEnd(slice);
            for (int i = s; i < e; i++) indexBuf.add(i);
        }

        int m = indexBuf.size();
        if (m == 0) return 0;

        var pathBuilder = Path.builder();
        int vertices = 0;
        var brush = Brush.solid(ChartChrome.withAlpha(color, trace.opacity()));
        var interp = trace.interpolation();

        int pos = 0;
        while (pos < m) {
            int firstIdx = indexBuf.get(pos);
            float fx = (float) layout.xToScreen(xs.get(firstIdx));
            float fy = (float) layout.yToScreen(ys.get(firstIdx), trace.yAxis());
            if (!Float.isFinite(fx) || !Float.isFinite(fy)) {
                pos++;
                continue;
            }
            int segStart = pos;
            int segEnd = pos + 1;
            while (segEnd < m) {
                int idx = indexBuf.get(segEnd);
                float px = (float) layout.xToScreen(xs.get(idx));
                float py = (float) layout.yToScreen(ys.get(idx), trace.yAxis());
                if (!Float.isFinite(px) || !Float.isFinite(py)) break;
                segEnd++;
            }
            int segLen = segEnd - segStart;
            if (interp == LineInterpolation.SMOOTH_MONOTONE && segLen >= 3) {
                appendMonotoneCubic(pathBuilder, xs, ys, indexBuf, segStart, segLen, layout, trace.yAxis());
                vertices += segLen;
            } else {
                pathBuilder.moveTo(fx, fy);
                float prevX = fx, prevY = fy;
                vertices++;
                for (int k = segStart + 1; k < segEnd; k++) {
                    int idx = indexBuf.get(k);
                    float px = (float) layout.xToScreen(xs.get(idx));
                    float py = (float) layout.yToScreen(ys.get(idx), trace.yAxis());
                    if (interp == LineInterpolation.STEP_AFTER) {
                        pathBuilder.lineTo(px, prevY);
                        pathBuilder.lineTo(px, py);
                    } else if (interp == LineInterpolation.STEP_BEFORE) {
                        pathBuilder.lineTo(prevX, py);
                        pathBuilder.lineTo(px, py);
                    } else {
                        pathBuilder.lineTo(px, py);
                    }
                    prevX = px;
                    prevY = py;
                    vertices++;
                }
            }
            pos = segEnd;
        }

        var path = pathBuilder.build();
        if (!path.isEmpty()) {
            Stroke stroke = Stroke.width(trace.lineWidth()).capRound().joinRound();
            if (trace.isDashed()) {
                stroke = stroke.dashed(trace.dashPattern());
            }
            canvas.strokePath(path, stroke, brush);
        }

        if (trace.markerShape() != MarkerShape.NONE && trace.markerSize() > 0f && m <= 2000) {
            float radius = trace.markerSize() * 0.5f;
            for (int k = 0; k < m; k++) {
                int idx = indexBuf.get(k);
                float px = (float) layout.xToScreen(xs.get(idx));
                float py = (float) layout.yToScreen(ys.get(idx), trace.yAxis());
                if (!Float.isFinite(px) || !Float.isFinite(py)) continue;
                paintMarker(canvas, trace.markerShape(), px, py, radius, brush, null, 0f);
            }
        }
        return vertices;
    }

    /// Emits Fritsch-Carlson monotone cubic Hermite segments with zero overshoot.
    private static void appendMonotoneCubic(Path.Builder path, DoubleColumn xs, DoubleColumn ys,
                                            DataDecimator.IndexBuffer buf, int segStart, int segLen,
                                            ChartLayout layout, YAxisSlot ySlot) {
        float[] px = new float[segLen];
        float[] py = new float[segLen];
        for (int i = 0; i < segLen; i++) {
            int idx = buf.get(segStart + i);
            px[i] = (float) layout.xToScreen(xs.get(idx));
            py[i] = (float) layout.yToScreen(ys.get(idx), ySlot);
        }

        float[] dx = new float[segLen - 1];
        float[] slope = new float[segLen - 1];
        for (int i = 0; i < segLen - 1; i++) {
            dx[i] = px[i + 1] - px[i];
            slope[i] = Math.abs(dx[i]) > 1e-6f ? (py[i + 1] - py[i]) / dx[i] : 0f;
        }

        float[] m = new float[segLen];
        m[0] = slope[0];
        m[segLen - 1] = slope[segLen - 2];
        for (int i = 1; i < segLen - 1; i++) {
            if (slope[i - 1] * slope[i] <= 0f) {
                m[i] = 0f;
            } else {
                m[i] = 0.5f * (slope[i - 1] + slope[i]);
            }
        }

        // Fritsch-Carlson monotonicity limiter.
        for (int i = 0; i < segLen - 1; i++) {
            if (Math.abs(slope[i]) < 1e-6f) {
                m[i] = 0f;
                m[i + 1] = 0f;
            } else {
                float a = m[i] / slope[i];
                float b = m[i + 1] / slope[i];
                float mag = a * a + b * b;
                if (mag > 9f) {
                    float scale = 3f / (float) Math.sqrt(mag);
                    m[i] = scale * a * slope[i];
                    m[i + 1] = scale * b * slope[i];
                }
            }
        }

        path.moveTo(px[0], py[0]);
        for (int i = 0; i < segLen - 1; i++) {
            float third = dx[i] / 3f;
            path.cubicTo(px[i] + third, py[i] + m[i] * third,
                    px[i + 1] - third, py[i + 1] - m[i + 1] * third,
                    px[i + 1], py[i + 1]);
        }
    }

    /// Paints scatter and bubble markers culled to the plot rectangle.
    private static int paintScatterTrace(Canvas canvas, ChartLayout layout, ScatterTrace trace,
                                         Color defaultColor, ThemePalette palette, @Nullable ChartSelection selection) {
        int n = trace.pointCount();
        if (n == 0) return 0;
        boolean hasSelection = selection != null && !selection.isEmpty();
        var xs = trace.x();
        var ys = trace.y();
        @Nullable var sizes = trace.sizeColumn();
        @Nullable var colors = trace.colorColumn();
        @Nullable ColorScale scale = trace.colorScale();

        double sMin = 0.0, sSpan = 1.0;
        if (sizes != null && sizes.finiteCount() > 0) {
            sMin = sizes.min();
            sSpan = Math.max(1e-12, sizes.max() - sMin);
        }
        double cMin = 0.0, cSpan = 1.0;
        if (colors != null && colors.finiteCount() > 0) {
            cMin = colors.min();
            cSpan = Math.max(1e-12, colors.max() - cMin);
        }

        float baseRadius = trace.markerSize() * 0.5f;
        float pad = sizes != null ? trace.maxRadiusPx() : baseRadius + trace.outlineWidth() + 2f;
        float left = layout.plotRect.x() - pad;
        float right = layout.plotRect.maxX() + pad;
        float top = layout.plotRect.y() - pad;
        float bot = layout.plotRect.maxY() + pad;
        @Nullable Brush outline = trace.outlineWidth() > 0f
                ? Brush.solid(ChartChrome.withAlpha(palette.surface(), 0.85f)) : null;

        int vertices = 0;
        for (int i = 0; i < n; i++) {
            float px = (float) layout.xToScreen(xs.get(i));
            float py = (float) layout.yToScreen(ys.get(i), trace.yAxis());
            if (!Float.isFinite(px) || !Float.isFinite(py) || px < left || px > right || py < top || py > bot) {
                continue;
            }
            float r = baseRadius;
            if (sizes != null && i < sizes.size() && sizes.isFinite(i)) {
                double t = Math.clamp((sizes.get(i) - sMin) / sSpan, 0.0, 1.0);
                // Area-proportional radius scaling.
                r = (float) (trace.minRadiusPx() + Math.sqrt(t) * (trace.maxRadiusPx() - trace.minRadiusPx()));
            }
            Color ptColor = defaultColor;
            if (colors != null && scale != null && i < colors.size() && colors.isFinite(i)) {
                ptColor = scale.sample((colors.get(i) - cMin) / cSpan);
            }
            boolean selected = !hasSelection || selection.contains(trace.id(), i);
            float alpha = trace.opacity() * (selected ? 1f : 0.28f);
            @Nullable Brush ptOutline = (hasSelection && selected) ? Brush.solid(palette.accent()) : outline;
            float ptOutlineW = (hasSelection && selected) ? Math.max(1.6f, trace.outlineWidth()) : trace.outlineWidth();
            paintMarker(canvas, trace.markerShape(), px, py, r,
                    Brush.solid(ChartChrome.withAlpha(ptColor, alpha)), ptOutline, ptOutlineW);
            vertices++;
        }
        return vertices;
    }

    /// Renders one vector marker glyph centered at {@code (cx, cy)}.
    private static void paintMarker(Canvas canvas, MarkerShape shape, float cx, float cy, float r,
                                    Brush fill, @Nullable Brush outline, float outlineWidth) {
        switch (shape) {
            case NONE -> {}
            case CIRCLE -> {
                canvas.fillCircle(cx, cy, r, fill);
                if (outline != null && outlineWidth > 0f) canvas.strokeCircle(cx, cy, r, outlineWidth, outline);
            }
            case SQUARE -> {
                var box = new Rect(cx - r, cy - r, r * 2f, r * 2f);
                canvas.fillRect(box, fill);
                if (outline != null && outlineWidth > 0f) {
                    canvas.strokeRoundedRect(RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 0f), outlineWidth, outline);
                }
            }
            case DIAMOND -> {
                var p = Path.builder();
                p.moveTo(cx, cy - r);
                p.lineTo(cx + r, cy);
                p.lineTo(cx, cy + r);
                p.lineTo(cx - r, cy);
                p.closePath();
                var path = p.build();
                canvas.fillPath(path, FillRule.NON_ZERO, fill);
                if (outline != null && outlineWidth > 0f) canvas.strokePath(path, Stroke.width(outlineWidth), outline);
            }
            case TRIANGLE_UP -> {
                var p = Path.builder();
                p.moveTo(cx, cy - r);
                p.lineTo(cx + r * 0.95f, cy + r * 0.85f);
                p.lineTo(cx - r * 0.95f, cy + r * 0.85f);
                p.closePath();
                var path = p.build();
                canvas.fillPath(path, FillRule.NON_ZERO, fill);
                if (outline != null && outlineWidth > 0f) canvas.strokePath(path, Stroke.width(outlineWidth), outline);
            }
            case CROSS -> {
                var p = Path.builder();
                p.moveTo(cx - r, cy);
                p.lineTo(cx + r, cy);
                p.moveTo(cx, cy - r);
                p.lineTo(cx, cy + r);
                canvas.strokePath(p.build(), Stroke.width(Math.max(1.4f, r * 0.4f)).capRound(), fill);
            }
            case RING -> canvas.strokeCircle(cx, cy, r, Math.max(1.5f, r * 0.45f), fill);
        }
    }

    /// Paired bar trace and its resolved palette color.
    @NotNullByDefault
    private record IndexedBar(int index, BarTrace trace, Color color) {}
}
