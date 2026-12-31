package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.AxisTick;
import org.glavo.oruto.charts.scale.LogScale;
import org.glavo.oruto.charts.scale.YAxisSlot;
import org.glavo.oruto.charts.trace.AreaTrace;
import org.glavo.oruto.charts.trace.BarTrace;
import org.glavo.oruto.charts.trace.BoxPlotTrace;
import org.glavo.oruto.charts.trace.CandlestickTrace;
import org.glavo.oruto.charts.trace.ContourTrace;
import org.glavo.oruto.charts.trace.HeatmapTrace;
import org.glavo.oruto.charts.trace.HistogramTrace;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.charts.trace.ReferenceAnnotation;
import org.glavo.oruto.charts.trace.ScatterTrace;
import org.glavo.oruto.charts.trace.SweepTrace;
import org.glavo.oruto.charts.trace.Trace;
import org.glavo.oruto.charts.trace.WaterfallTrace;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemePalette;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.charts.ChartRenderer.Interaction;
import org.glavo.oruto.charts.ChartRenderer.PlotKey;

/// Paints axes, legends, annotations and interactive plot feedback.
@NotNullByDefault
final class ChartChromePainter {
    /// No instances.
    private ChartChromePainter() {}

    /// Font sizes in logical pixels.
    static final float TITLE_SIZE = 14.5f;
    /// Subtitle size in logical pixels.
    static final float SUBTITLE_SIZE = 11.5f;
    /// Axis title size in logical pixels.
    private static final float AXIS_TITLE_SIZE = 11.5f;
    /// Tick label size in logical pixels.
    static final float TICK_SIZE = 10.5f;
    /// Legend entry size in logical pixels.
    static final float LEGEND_SIZE = 11f;
    /// Tooltip size in logical pixels.
    private static final float TOOLTIP_SIZE = 11f;
    /// Reference annotation size in logical pixels.
    private static final float ANNOTATION_SIZE = 10f;

    /// Outer padding inside the chart frame.
    static final float OUTER_PAD = 12f;

    /// Unwrapped horizontal text constraints.
    private static final TextLayoutConstraints SINGLE_LINE = new TextLayoutConstraints(
            Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.START, 0L, 4);


    /// Draws grid lines and shaded references beneath the traces.
    static void paintGrid(Canvas plot, ChartLayout layout, PlotKey key,
                          List<AxisTick> xTicks, List<AxisTick> yTicks) {
        var model = key.model();
        var palette = key.theme().palette();
        var engine = ChartChrome.textEngine();
        var fonts = key.fonts();
        var plotRect = layout.plotRect;
        var xRange = layout.xRange;
        var yRange = layout.yRange;
        // Paint subtle grid background and gridlines inside plot area.
        var gridColor = ChartChrome.withAlpha(palette.borderSubtle(), 0.72f);
        var zeroColor = ChartChrome.withAlpha(palette.borderStrong(), 0.75f);
        var minorGridColor = ChartChrome.withAlpha(palette.borderSubtle(), 0.35f);

        // Horizontal gridlines from primary Y ticks.
        if (model.yAxis().showGridLines()) {
            for (var tick : yTicks) {
                float py = (float) layout.yToScreen(tick.value(), YAxisSlot.PRIMARY);
                if (!Float.isFinite(py) || py < plotRect.y() - 1f || py > plotRect.maxY() + 1f) continue;
                plot.fillRect(new Rect(plotRect.x(), py - 0.5f, plotRect.width(), 1f),
                        Brush.solid(tick.major() ? gridColor : minorGridColor));
            }
        }
        // Vertical gridlines from X ticks.
        if (model.xAxis().showGridLines()) {
            for (var tick : xTicks) {
                float px = (float) layout.xToScreen(tick.value());
                if (!Float.isFinite(px) || px < plotRect.x() - 1f || px > plotRect.maxX() + 1f) continue;
                plot.fillRect(new Rect(px - 0.5f, plotRect.y(), 1f, plotRect.height()),
                        Brush.solid(tick.major() ? gridColor : minorGridColor));
            }
        }
        // Emphasized zero baselines.
        if (model.yAxis().showZeroLine() && !(model.yAxis().scale() instanceof LogScale) && yRange.contains(0.0)) {
            float py = (float) layout.yToScreen(0.0, YAxisSlot.PRIMARY);
            plot.fillRect(new Rect(plotRect.x(), py - 0.5f, plotRect.width(), 1f), Brush.solid(zeroColor));
        }
        if (model.xAxis().showZeroLine() && !(model.xAxis().scale() instanceof LogScale) && xRange.contains(0.0)) {
            float px = (float) layout.xToScreen(0.0);
            plot.fillRect(new Rect(px - 0.5f, plotRect.y(), 1f, plotRect.height()), Brush.solid(zeroColor));
        }

        // Shaded reference bands behind traces.
        for (var ann : model.annotations()) {
            paintBandAnnotation(plot, layout, ann, engine, fonts);
        }

    }

    /// Paints spines, labels and the optional color scale over the data layer.
    static void paintAxes(Canvas axes, ChartLayout layout, PlotKey key, List<AxisTick> xTicks,
                          List<AxisTick> yTicks, List<AxisTick> y2Ticks,
                          @Nullable TextLayoutResult[] yTickLayouts, @Nullable TextLayoutResult[] y2TickLayouts,
                          float xTickH, float rightReserve, float y2Reserve, @Nullable Trace colorBarTrace) {
        var model = key.model();
        var palette = key.theme().palette();
        var engine = ChartChrome.textEngine();
        var fonts = key.fonts();
        var locale = key.locale();
        var plotRect = layout.plotRect;
        @Nullable var y2Spec = layout.y2Spec;
        @Nullable var y2Range = layout.y2Range;
        float w = key.area().width();
        // Draw crisp axis spines and tick labels.
        var spineBrush = Brush.solid(palette.border());
        axes.fillRect(new Rect(plotRect.x(), plotRect.maxY(), plotRect.width(), 1f), spineBrush);
        axes.fillRect(new Rect(plotRect.x() - 1f, plotRect.y(), 1f, plotRect.height() + 1f), spineBrush);
        if (y2Spec != null && y2Range != null) {
            axes.fillRect(new Rect(plotRect.maxX(), plotRect.y(), 1f, plotRect.height() + 1f), spineBrush);
        }

        // X-axis ticks & labels.
        float lastLabelEnd = Float.NEGATIVE_INFINITY;
        for (var tick : xTicks) {
            if (!tick.major()) continue;
            float px = (float) layout.xToScreen(tick.value());
            if (!Float.isFinite(px) || px < plotRect.x() - 1f || px > plotRect.maxX() + 1f) continue;
            axes.fillRect(new Rect(px - 0.5f, plotRect.maxY(), 1f, 4f), spineBrush);
            if (!tick.label().isEmpty()) {
                var tl = shape(engine, fonts, tick.label(), TICK_SIZE, palette.textSecondary());
                float tw = tl.extent().width();
                float lx = Math.clamp(px - tw * 0.5f, 2f, Math.max(2f, w - tw - 2f));
                if (lx > lastLabelEnd + 6f) {
                    axes.drawGlyphRuns(tl.glyphRuns(), lx, plotRect.maxY() + 6f, Brush.solid(palette.textSecondary()));
                    lastLabelEnd = lx + tw;
                }
            }
        }

        // Primary Y-axis ticks & labels (reusing measured TextLayoutResult instances).
        for (int i = 0; i < yTicks.size(); i++) {
            var tick = yTicks.get(i);
            if (!tick.major()) continue;
            float py = (float) layout.yToScreen(tick.value(), YAxisSlot.PRIMARY);
            if (!Float.isFinite(py) || py < plotRect.y() - 1f || py > plotRect.maxY() + 1f) continue;
            axes.fillRect(new Rect(plotRect.x() - 4f, py - 0.5f, 4f, 1f), spineBrush);
            @Nullable var tl = yTickLayouts[i];
            if (tl != null) {
                axes.drawGlyphRuns(tl.glyphRuns(), plotRect.x() - 7f - tl.extent().width(),
                        py - tl.extent().height() * 0.5f, Brush.solid(palette.textSecondary()));
            }
        }

        // Secondary Y-axis ticks & labels (reusing measured TextLayoutResult instances).
        if (y2Spec != null && y2Range != null) {
            for (int i = 0; i < y2Ticks.size(); i++) {
                var tick = y2Ticks.get(i);
                if (!tick.major()) continue;
                float py = (float) layout.yToScreen(tick.value(), YAxisSlot.SECONDARY);
                if (!Float.isFinite(py) || py < plotRect.y() - 1f || py > plotRect.maxY() + 1f) continue;
                axes.fillRect(new Rect(plotRect.maxX(), py - 0.5f, 4f, 1f), spineBrush);
                @Nullable var tl = y2TickLayouts[i];
                if (tl != null) {
                    axes.drawGlyphRuns(tl.glyphRuns(), plotRect.maxX() + 7f,
                            py - tl.extent().height() * 0.5f, Brush.solid(palette.textSecondary()));
                }
            }
        }

        // Axis titles.
        if (!model.xAxis().title().isEmpty()) {
            var xt = shape(engine, fonts, model.xAxis().title(), AXIS_TITLE_SIZE, palette.textSecondary());
            axes.drawGlyphRuns(xt.glyphRuns(), plotRect.centerX() - xt.extent().width() * 0.5f,
                    plotRect.maxY() + xTickH + 3f, Brush.solid(palette.textSecondary()));
        }
        if (!model.yAxis().title().isEmpty()) {
            var yt = shape(engine, fonts, model.yAxis().title(), AXIS_TITLE_SIZE, palette.textSecondary());
            float cx = OUTER_PAD + 7f;
            float cy = plotRect.centerY();
            axes.withTransform(new Affine(0f, 1f, cx, -1f, 0f, cy), c ->
                    c.drawGlyphRuns(yt.glyphRuns(), -yt.extent().width() * 0.5f,
                            -yt.extent().height() * 0.5f, Brush.solid(palette.textSecondary())));
        }
        if (y2Spec != null && !y2Spec.title().isEmpty()) {
            var y2t = shape(engine, fonts, y2Spec.title(), AXIS_TITLE_SIZE, palette.textSecondary());
            float cx = rightReserve - 7f;
            float cy = plotRect.centerY();
            axes.withTransform(new Affine(0f, -1f, cx, 1f, 0f, cy), c ->
                    c.drawGlyphRuns(y2t.glyphRuns(), -y2t.extent().width() * 0.5f,
                            -y2t.extent().height() * 0.5f, Brush.solid(palette.textSecondary())));
        }

        // Companion ColorBar for active HeatmapTrace or ContourTrace.
        if (colorBarTrace != null) {
            Rect barRect = StatisticalSeriesPainter.colorBarRect(plotRect, y2Spec != null ? y2Reserve : 4f);
            if (colorBarTrace instanceof HeatmapTrace ht) {
                StatisticalSeriesPainter.paintColorBar(axes, barRect, ht, engine, fonts, locale, palette);
            } else if (colorBarTrace instanceof ContourTrace ct) {
                StatisticalSeriesPainter.paintColorBar(axes, barRect, ct.effectiveZMin(), ct.effectiveZMax(),
                        ct.colorScale(), ct.colorBarTitle(), null, engine, fonts, locale, palette);
            }
        }

    }

    /// Draws transient marks under the axis spines and returns matches for the tooltip.
    static List<HoverMatch> paintFeedback(Canvas canvas, PlotKey key, ChartLayout layout, Interaction interaction) {
        var view = interaction.view();
        var palette = key.theme().palette();
        var bounds = layout.plotRect;
        @Nullable Rect box = view.boxZoomRect();
        @Nullable Double hx = view.hoverX();
        boolean hover = view.showInteractiveOverlays() && key.model().showCrosshair() && hx != null && Double.isFinite(hx);
        var matches = hover ? findHoverMatches(key.model(), view, layout, hx, view.hoverY(), key.locale(), palette)
                : List.<HoverMatch>of();
        if (hover || box != null) {
            if (box != null && !box.isEmpty()) {
                var marqueeList = org.glavo.oruto.scene.DisplayList.record(target -> target.withClip(bounds, plot -> {
                    plot.fillRect(box, Brush.solid(ChartChrome.withAlpha(palette.selectionFill(), 0.35f)));
                    var marquee = interaction.tool() == ChartTool.BOX_SELECT
                            ? Stroke.width(1.25f).dashed(4f, 3f) : Stroke.width(1.2f);
                    plot.strokePath(Path.builder().addRect(box).build(), marquee, Brush.solid(palette.accent()));
                }));
                if (!marqueeList.isEmpty()) canvas.drawDisplayList(marqueeList);
            }
            if (hover) {
                float px = (float) layout.xToScreen(hx);
                if (Float.isFinite(px) && px >= bounds.x() && px <= bounds.maxX()) {
                    var lineList = org.glavo.oruto.scene.DisplayList.record(target -> target.withClip(bounds, plot -> {
                        var crossPath = Path.builder();
                        crossPath.moveTo(px, bounds.y());
                        crossPath.lineTo(px, bounds.maxY());
                        plot.strokePath(crossPath.build(), Stroke.width(1f).dashed(4f, 3f),
                                Brush.solid(ChartChrome.withAlpha(palette.textSecondary(), 0.55f)));
                    }));
                    if (!lineList.isEmpty()) canvas.drawDisplayList(lineList);
                }
                for (var match : matches) {
                    var dotList = org.glavo.oruto.scene.DisplayList.record(target -> target.withClip(bounds, plot -> {
                        plot.fillCircle(match.px, match.py, 5.5f, Brush.solid(ChartChrome.withAlpha(match.color, 0.25f)));
                        plot.fillCircle(match.px, match.py, 3.5f, Brush.solid(match.color));
                        plot.strokeCircle(match.px, match.py, 3.5f, 1.5f, Brush.solid(palette.surface()));
                    }));
                    if (!dotList.isEmpty()) canvas.drawDisplayList(dotList);
                }
            }
        }
        return matches;
    }

    /// Draws the tooltip and toolbar over the axes as separate child display lists so the
    /// ModeBar's opacity layer does not force a conservative full-chart fallback on crosshair moves.
    static void paintControls(Canvas canvas, PlotKey key, ChartLayout layout, Interaction interaction,
                                      List<HoverMatch> matches) {
        var palette = key.theme().palette();
        @Nullable Double hx = interaction.view().hoverX();
        if (hx != null && !matches.isEmpty()) {
            var tooltipList = org.glavo.oruto.scene.DisplayList.record(target ->
                    paintTooltipCard(target, key.model(), layout, hx, matches, ChartChrome.textEngine(), key.fonts(),
                            key.locale(), palette, key.area().width(), key.area().height()));
            if (!tooltipList.isEmpty()) canvas.drawDisplayList(tooltipList);
        }
        if (!layout.modeBarButtons.isEmpty()) {
            var modeBarList = org.glavo.oruto.scene.DisplayList.record(target ->
                    paintModeBar(target, layout.modeBarButtons, interaction.tool(), interaction.hoveredButton(),
                            interaction.inside(), palette, key.theme()));
            if (!modeBarList.isEmpty()) canvas.drawDisplayList(modeBarList);
        }
    }

    /// Paints shaded horizontal/vertical reference bands behind traces.
    private static void paintBandAnnotation(Canvas canvas, ChartLayout layout, ReferenceAnnotation ann,
                                            TextLayoutEngine engine, FontFallbackChain fonts) {
        if (ann.kind() != ReferenceAnnotation.Kind.HORIZONTAL_BAND
                && ann.kind() != ReferenceAnnotation.Kind.VERTICAL_BAND) return;
        var rect = layout.plotRect;
        if (ann.kind() == ReferenceAnnotation.Kind.HORIZONTAL_BAND) {
            float y1 = (float) layout.yToScreen(ann.start(), ann.yAxis());
            float y2 = (float) layout.yToScreen(ann.end(), ann.yAxis());
            if (!Float.isFinite(y1) || !Float.isFinite(y2)) return;
            float top = Math.min(y1, y2);
            canvas.fillRect(new Rect(rect.x(), top, rect.width(), Math.max(1f, Math.abs(y2 - y1))),
                    Brush.solid(ann.color()));
            if (!ann.label().isEmpty()) {
                var tl = shape(engine, fonts, ann.label(), ANNOTATION_SIZE, ChartChrome.withAlpha(ann.color(), 0.95f));
                canvas.drawGlyphRuns(tl.glyphRuns(), rect.x() + 6f, top + 3f,
                        Brush.solid(ChartChrome.withAlpha(ann.color(), 0.9f)));
            }
        } else {
            float x1 = (float) layout.xToScreen(ann.start());
            float x2 = (float) layout.xToScreen(ann.end());
            if (!Float.isFinite(x1) || !Float.isFinite(x2)) return;
            float left = Math.min(x1, x2);
            canvas.fillRect(new Rect(left, rect.y(), Math.max(1f, Math.abs(x2 - x1)), rect.height()),
                    Brush.solid(ann.color()));
            if (!ann.label().isEmpty()) {
                var tl = shape(engine, fonts, ann.label(), ANNOTATION_SIZE, ChartChrome.withAlpha(ann.color(), 0.95f));
                canvas.drawGlyphRuns(tl.glyphRuns(), left + 4f, rect.y() + 3f,
                        Brush.solid(ChartChrome.withAlpha(ann.color(), 0.9f)));
            }
        }
    }

    /// Paints dashed horizontal/vertical threshold lines with compact pill labels.
    static void paintLineAnnotation(Canvas canvas, ChartLayout layout, ReferenceAnnotation ann,
                                            TextLayoutEngine engine, FontFallbackChain fonts, ThemePalette palette) {
        if (ann.kind() != ReferenceAnnotation.Kind.HORIZONTAL_LINE
                && ann.kind() != ReferenceAnnotation.Kind.VERTICAL_LINE) return;
        var rect = layout.plotRect;
        var stroke = Stroke.width(1.4f).dashed(5f, 4f);
        var brush = Brush.solid(ann.color());
        if (ann.kind() == ReferenceAnnotation.Kind.HORIZONTAL_LINE) {
            float py = (float) layout.yToScreen(ann.start(), ann.yAxis());
            if (!Float.isFinite(py) || py < rect.y() - 2f || py > rect.maxY() + 2f) return;
            var p = Path.builder();
            p.moveTo(rect.x(), py);
            p.lineTo(rect.maxX(), py);
            canvas.strokePath(p.build(), stroke, brush);
            if (!ann.label().isEmpty()) {
                var tl = shape(engine, fonts, ann.label(), ANNOTATION_SIZE, palette.surface());
                float pw = tl.extent().width() + 10f;
                float ph = tl.extent().height() + 4f;
                float lx = rect.maxX() - pw - 6f;
                float ly = Math.max(rect.y() + 2f, py - ph - 3f);
                canvas.fillRoundedRect(RoundedRect.of(lx, ly, pw, ph, 4f), Brush.solid(ann.color()));
                canvas.drawGlyphRuns(tl.glyphRuns(), lx + 5f, ly + 2f, Brush.solid(Color.WHITE));
            }
        } else {
            float px = (float) layout.xToScreen(ann.start());
            if (!Float.isFinite(px) || px < rect.x() - 2f || px > rect.maxX() + 2f) return;
            var p = Path.builder();
            p.moveTo(px, rect.y());
            p.lineTo(px, rect.maxY());
            canvas.strokePath(p.build(), stroke, brush);
            if (!ann.label().isEmpty()) {
                var tl = shape(engine, fonts, ann.label(), ANNOTATION_SIZE, Color.WHITE);
                float pw = tl.extent().width() + 10f;
                float ph = tl.extent().height() + 4f;
                float lx = Math.min(rect.maxX() - pw - 2f, px + 4f);
                float ly = rect.y() + 4f;
                canvas.fillRoundedRect(RoundedRect.of(lx, ly, pw, ph, 4f), Brush.solid(ann.color()));
                canvas.drawGlyphRuns(tl.glyphRuns(), lx + 5f, ly + 2f, Brush.solid(Color.WHITE));
            }
        }
    }

    /// Finds nearest matched points across visible traces at domain {@code hoverX} (and optional {@code hoverY}).
    private static List<HoverMatch> findHoverMatches(CartesianPlotModel model, ChartViewState viewState,
                                                     ChartLayout layout, double hoverX, @Nullable Double hoverY,
                                                     Locale locale, ThemePalette palette) {
        var matches = new ArrayList<HoverMatch>();
        float refPy = hoverY != null ? (float) layout.yToScreen(hoverY, YAxisSlot.PRIMARY) : layout.plotRect.centerY();
        float refPx = (float) layout.xToScreen(hoverX);

        for (int i = 0; i < model.traces().size(); i++) {
            var trace = model.traces().get(i);
            if (viewState.hiddenTraceIds().contains(trace.id())) continue;
            Color color = model.colorOf(i);
            switch (trace) {
                case LineTrace line -> matchMonotonicOrNearest(matches, line.name(), color, line.x(), line.y(),
                        line.yAxis(), null, layout, hoverX, refPx, refPy);
                case AreaTrace area -> matchMonotonicOrNearest(matches, area.name(), color, area.x(), area.y(),
                        area.yAxis(), null, layout, hoverX, refPx, refPy);
                case BarTrace bar -> matchMonotonicOrNearest(matches, bar.name(), color, bar.x(), bar.y(),
                        bar.yAxis(), bar.categories(), layout, hoverX, refPx, refPy);
                case ScatterTrace scatter -> matchMonotonicOrNearest(matches, scatter.name(), color, scatter.x(), scatter.y(),
                        scatter.yAxis(), scatter.labels(), layout, hoverX, refPx, refPy);
                case CandlestickTrace candle -> {
                    if (candle.pointCount() == 0) continue;
                    int idx = nearestXIndex(candle.x(), hoverX);
                    if (idx >= 0 && idx < candle.pointCount() && candle.close().isFinite(idx)) {
                        double xv = candle.x().get(idx);
                        double cv = candle.close().get(idx);
                        float px = (float) layout.xToScreen(xv);
                        float py = (float) layout.yToScreen(cv, candle.yAxis());
                        if (Float.isFinite(px) && Float.isFinite(py) && px >= layout.plotRect.x() - 2f && px <= layout.plotRect.maxX() + 2f) {
                            Color c = cv >= candle.open().get(idx)
                                    ? (candle.increasingColor() != null ? candle.increasingColor() : palette.positive())
                                    : (candle.decreasingColor() != null ? candle.decreasingColor() : palette.negative());
                            String text = StatisticalSeriesPainter.formatCandlestickTooltip(candle, idx, locale);
                            matches.add(new HoverMatch(candle.name(), c, xv, cv, candle.yAxis(), px, py, null, text));
                        }
                    }
                }
                case HeatmapTrace heat -> {
                    if (hoverY != null) {
                        int @Nullable [] cell = StatisticalSeriesPainter.hitHeatmapCell(heat, hoverX, hoverY);
                        if (cell != null) {
                            int col = cell[0], row = cell[1];
                            double val = heat.valueAt(col, row);
                            if (Double.isFinite(val)) {
                                double xc = heat.xCenters().get(col), yc = heat.yCenters().get(row);
                                double zSpan = Math.max(1e-12, heat.effectiveZMax() - heat.effectiveZMin());
                                Color c = heat.colorScale().sample((val - heat.effectiveZMin()) / zSpan);
                                float px = (float) layout.xToScreen(xc);
                                float py = (float) layout.yToScreen(yc, heat.yAxis());
                                String text = StatisticalSeriesPainter.formatHeatmapTooltip(heat, col, row, locale);
                                matches.add(new HoverMatch(heat.name(), c, xc, val, heat.yAxis(), px, py, null, text));
                            }
                        }
                    }
                }
                case HistogramTrace hist -> {
                    int bin = StatisticalSeriesPainter.hitHistogramBin(hist, hoverX);
                    if (bin >= 0) {
                        double center = (hist.binLeft(bin) + hist.binRight(bin)) * 0.5;
                        double val = hist.binValue(bin);
                        float px = (float) layout.xToScreen(center);
                        float py = (float) layout.yToScreen(val, hist.yAxis());
                        String text = StatisticalSeriesPainter.formatHistogramTooltip(hist, bin, locale);
                        matches.add(new HoverMatch(hist.name(), color, center, val, hist.yAxis(), px, py, null, text));
                    }
                }
                case BoxPlotTrace box -> {
                    BoxPlotTrace bt = box;
                    double minSpacing = Double.POSITIVE_INFINITY;
                    for (int b = 1; b < bt.boxes().size(); b++) {
                        double d = Math.abs(bt.boxes().get(b).position() - bt.boxes().get(b - 1).position());
                        if (d > 1e-9 && d < minSpacing) minSpacing = d;
                    }
                    double tol = Double.isFinite(minSpacing)
                            ? minSpacing * 0.6
                            : Math.max(1e-9, layout.xRange.span() * 0.12);
                    int best = -1;
                    double bestDist = Double.POSITIVE_INFINITY;
                    for (int b = 0; b < bt.boxes().size(); b++) {
                        double d = Math.abs(bt.boxes().get(b).position() - hoverX);
                        if (d < bestDist && d <= tol) {
                            bestDist = d;
                            best = b;
                        }
                    }
                    if (best >= 0) {
                        var s = bt.boxes().get(best);
                        if (s.sampleCount() > 0) {
                            float px = (float) layout.xToScreen(s.position());
                            float py = (float) layout.yToScreen(s.median(), bt.yAxis());
                            String text = StatisticalSeriesPainter.formatBoxTooltip(bt, s, locale);
                            matches.add(new HoverMatch(bt.name(), color, s.position(), s.median(), bt.yAxis(), px, py, null, text));
                        }
                    }
                }
                case WaterfallTrace wf -> {
                    if (wf.pointCount() == 0) continue;
                    int idx = nearestXIndex(wf.x(), hoverX);
                    if (idx >= 0 && idx < wf.pointCount()) {
                        double xv = wf.x().get(idx);
                        double ev = wf.barEnd(idx);
                        float px = (float) layout.xToScreen(xv);
                        float py = (float) layout.yToScreen(ev, wf.yAxis());
                        if (Float.isFinite(px) && Float.isFinite(py) && px >= layout.plotRect.x() - 2f && px <= layout.plotRect.maxX() + 2f) {
                            String text = StatisticalSeriesPainter.formatWaterfallTooltip(wf, idx, locale);
                            matches.add(new HoverMatch(wf.name(), color, xv, ev, wf.yAxis(), px, py, null, text));
                        }
                    }
                }
                case ContourTrace ct -> {
                    if (hoverY != null) {
                        double val = ct.interpolateAt(hoverX, hoverY);
                        if (Double.isFinite(val)) {
                            double zSpan = Math.max(1e-12, ct.effectiveZMax() - ct.effectiveZMin());
                            Color c = ct.colorScale().sample((val - ct.effectiveZMin()) / zSpan);
                            float px = (float) layout.xToScreen(hoverX);
                            float py = (float) layout.yToScreen(hoverY, ct.yAxis());
                            String text = StatisticalSeriesPainter.formatContourTooltip(ct, hoverX, hoverY, val, locale);
                            matches.add(new HoverMatch(ct.name(), c, hoverX, val, ct.yAxis(), px, py, null, text));
                        }
                    }
                }
                case SweepTrace st -> {
                    var s = st.series();
                    int cap = s.capacity();
                    int best = -1;
                    double bestDist = Double.POSITIVE_INFINITY;
                    for (int slotIdx = 0; slotIdx < cap; slotIdx++) {
                        if (!s.isSlotVisible(slotIdx)) continue;
                        double xv = s.xAtSlot(slotIdx);
                        double yv = s.yAtSlot(slotIdx);
                        if (!Double.isFinite(xv) || !Double.isFinite(yv)) continue;
                        double d = Math.abs(xv - hoverX);
                        if (d < bestDist) {
                            bestDist = d;
                            best = slotIdx;
                        }
                    }
                    if (best >= 0) {
                        double xv = s.xAtSlot(best);
                        double yv = s.yAtSlot(best);
                        float px = (float) layout.xToScreen(xv);
                        float py = (float) layout.yToScreen(yv, st.yAxis());
                        if (Float.isFinite(px) && Float.isFinite(py)
                                && px >= layout.plotRect.x() - 2f && px <= layout.plotRect.maxX() + 2f) {
                            matches.add(new HoverMatch(st.name(), color, xv, yv, st.yAxis(), px, py, null, null));
                        }
                    }
                }
            }
        }
        return matches;
    }

    /// Finds the nearest finite X index using binary search when monotonic or linear scan otherwise.
    private static int nearestXIndex(DoubleColumn xs, double target) {
        if (xs.isEmpty()) return -1;
        if (xs.isMonotonicIncreasing()) return xs.nearestIndex(target);
        int best = -1;
        double bestDist = Double.POSITIVE_INFINITY;
        for (int i = 0; i < xs.size(); i++) {
            double v = xs.get(i);
            if (!Double.isFinite(v)) continue;
            double d = Math.abs(v - target);
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }

    /// Resolves the closest finite vertex using O(log n) binary search for monotonic X or Euclidean scan otherwise.
    private static void matchMonotonicOrNearest(List<HoverMatch> out, String name, Color color,
                                                DoubleColumn xs, DoubleColumn ys, YAxisSlot slot,
                                                @Nullable CategoryColumn labels, ChartLayout layout,
                                                double hoverX, float refPx, float refPy) {
        int n = Math.min(xs.size(), ys.size());
        if (n == 0) return;
        int best = -1;
        if (xs.isMonotonicIncreasing()) {
            int candidate = xs.nearestIndex(hoverX);
            if (candidate >= 0 && candidate < n && ys.isFinite(candidate)) {
                best = candidate;
            }
        } else {
            float bestDistSq = 28f * 28f;
            for (int i = 0; i < n; i++) {
                float px = (float) layout.xToScreen(xs.get(i));
                float py = (float) layout.yToScreen(ys.get(i), slot);
                if (!Float.isFinite(px) || !Float.isFinite(py)) continue;
                float dx = px - refPx;
                float dy = py - refPy;
                float d2 = dx * dx + dy * dy;
                if (d2 <= bestDistSq) {
                    bestDistSq = d2;
                    best = i;
                }
            }
        }
        if (best < 0) return;
        double xv = xs.get(best);
        double yv = ys.get(best);
        float px = (float) layout.xToScreen(xv);
        float py = (float) layout.yToScreen(yv, slot);
        if (!Float.isFinite(px) || !Float.isFinite(py)) return;
        if (px < layout.plotRect.x() - 2f || px > layout.plotRect.maxX() + 2f) return;
        @Nullable String ptLabel = (labels != null && best < labels.size()) ? labels.label(best) : null;
        out.add(new HoverMatch(name, color, xv, yv, slot, px, py, ptLabel, null));
    }

    /// Paints the elevated unified hover card, automatically flipping to stay inside chart bounds.
    private static void paintTooltipCard(Canvas canvas, CartesianPlotModel model, ChartLayout layout,
                                         double hoverX, List<HoverMatch> matches, TextLayoutEngine engine,
                                         FontFallbackChain fonts, Locale locale, ThemePalette palette,
                                         float chartW, float chartH) {
        String header = model.xAxis().scale().formatValue(hoverX, layout.xRange, locale, model.xAxis().tickFormatter());
        var headerLayout = shape(engine, fonts, header, TOOLTIP_SIZE, palette.textPrimary());
        var rowLayouts = new ArrayList<TextLayoutResult>(matches.size());
        float maxW = headerLayout.extent().width();
        float rowH = 16f;
        for (var m : matches) {
            AxisSpec ySpec = m.slot == YAxisSlot.SECONDARY && layout.y2Spec != null ? layout.y2Spec : layout.ySpec;
            AxisRange yRange = m.slot == YAxisSlot.SECONDARY && layout.y2Range != null ? layout.y2Range : layout.yRange;
            String val = ySpec.scale().formatValue(m.y, yRange, locale, ySpec.tickFormatter());
            String label = m.overrideText != null ? m.overrideText
                    : (m.pointLabel != null ? m.name + " (" + m.pointLabel + "): " + val : m.name + ": " + val);
            var tl = shape(engine, fonts, label, TOOLTIP_SIZE, palette.textSecondary());
            rowLayouts.add(tl);
            maxW = Math.max(maxW, 12f + tl.extent().width());
            rowH = Math.max(rowH, tl.extent().height() + 2f);
        }

        float padX = 10f, padY = 7f;
        float cardW = maxW + padX * 2f;
        float cardH = headerLayout.extent().height() + 5f + rowLayouts.size() * rowH + padY * 2f;
        float anchorX = (float) layout.xToScreen(hoverX);
        float tx = anchorX + 12f;
        if (tx + cardW > chartW - 6f) tx = anchorX - cardW - 12f;
        tx = Math.clamp(tx, 6f, Math.max(6f, chartW - cardW - 6f));
        float ty = Math.clamp(layout.plotRect.y() + 10f, 6f, Math.max(6f, chartH - cardH - 6f));

        var card = RoundedRect.of(tx, ty, cardW, cardH, 6f);
        ChartChrome.paintTooltipBox(canvas, card, palette);

        float cy = ty + padY;
        canvas.drawGlyphRuns(headerLayout.glyphRuns(), tx + padX, cy, Brush.solid(palette.textPrimary()));
        cy += headerLayout.extent().height() + 4f;
        for (int i = 0; i < matches.size(); i++) {
            var m = matches.get(i);
            var tl = rowLayouts.get(i);
            canvas.fillCircle(tx + padX + 4f, cy + rowH * 0.45f, 3.2f, Brush.solid(m.color));
            canvas.drawGlyphRuns(tl.glyphRuns(), tx + padX + 12f, cy + (rowH - tl.extent().height()) * 0.5f,
                    Brush.solid(palette.textSecondary()));
            cy += rowH;
        }
    }

    /// Paints the floating Plotly-style ModeBar with custom vector icons.
    private static void paintModeBar(Canvas canvas, List<ChartLayout.ModeBarButton> buttons,
                                     ChartTool activeTool, int hoveredIdx, boolean pointerInsideChart,
                                     ThemePalette palette, Theme theme) {
        if (buttons.isEmpty()) return;
        float barAlpha = pointerInsideChart || hoveredIdx >= 0 ? 0.94f : 0.45f;
        var first = buttons.getFirst().bounds();
        var last = buttons.getLast().bounds();
        var barBox = RoundedRect.of(first.x() - 3f, first.y() - 3f,
                last.maxX() - first.x() + 6f, first.height() + 6f, 6f);
        canvas.withLayer(LayerSpec.opacity(barAlpha), layer -> {
            layer.fillRoundedRect(barBox, Brush.solid(palette.surfaceElevated()));
            layer.strokeRoundedRect(barBox, 1f, Brush.solid(palette.borderSubtle()));
            for (int i = 0; i < buttons.size(); i++) {
                var btn = buttons.get(i);
                var b = btn.bounds();
                boolean selected = (btn.action() == ChartLayout.ModeBarAction.ZOOM_BOX && activeTool == ChartTool.ZOOM_BOX)
                        || (btn.action() == ChartLayout.ModeBarAction.PAN && activeTool == ChartTool.PAN)
                        || (btn.action() == ChartLayout.ModeBarAction.BOX_SELECT && activeTool == ChartTool.BOX_SELECT);
                boolean hovered = i == hoveredIdx;
                if (selected || hovered) {
                    layer.fillRoundedRect(RoundedRect.of(b.x(), b.y(), b.width(), b.height(), 4f),
                            Brush.solid(selected ? palette.selectionFill() : palette.surfaceHover()));
                }
                Color ink = selected ? palette.accent() : hovered ? palette.textPrimary() : palette.textSecondary();
                paintModeIcon(layer, btn.action(), b, ink);
            }
        });
    }

    /// Paints crisp 16x16 stroke icons inside a ModeBar button.
    private static void paintModeIcon(Canvas canvas, ChartLayout.ModeBarAction action, Rect b, Color color) {
        float cx = b.centerX();
        float cy = b.centerY();
        var stroke = Stroke.width(1.35f).capRound().joinRound();
        var brush = Brush.solid(color);
        var p = Path.builder();
        switch (action) {
            case ZOOM_BOX -> {
                p.moveTo(cx - 5f, cy - 2f); p.lineTo(cx - 5f, cy - 5f); p.lineTo(cx - 2f, cy - 5f);
                p.moveTo(cx + 2f, cy - 5f); p.lineTo(cx + 5f, cy - 5f); p.lineTo(cx + 5f, cy - 2f);
                p.moveTo(cx + 5f, cy + 2f); p.lineTo(cx + 5f, cy + 5f); p.lineTo(cx + 2f, cy + 5f);
                p.moveTo(cx - 2f, cy + 5f); p.lineTo(cx - 5f, cy + 5f); p.lineTo(cx - 5f, cy + 2f);
                canvas.strokePath(p.build(), stroke, brush);
            }
            case PAN -> {
                p.moveTo(cx - 5f, cy); p.lineTo(cx + 5f, cy);
                p.moveTo(cx, cy - 5f); p.lineTo(cx, cy + 5f);
                p.moveTo(cx - 5f, cy); p.lineTo(cx - 3.2f, cy - 1.8f);
                p.moveTo(cx - 5f, cy); p.lineTo(cx - 3.2f, cy + 1.8f);
                p.moveTo(cx + 5f, cy); p.lineTo(cx + 3.2f, cy - 1.8f);
                p.moveTo(cx + 5f, cy); p.lineTo(cx + 3.2f, cy + 1.8f);
                p.moveTo(cx, cy - 5f); p.lineTo(cx - 1.8f, cy - 3.2f);
                p.moveTo(cx, cy - 5f); p.lineTo(cx + 1.8f, cy - 3.2f);
                p.moveTo(cx, cy + 5f); p.lineTo(cx - 1.8f, cy + 3.2f);
                p.moveTo(cx, cy + 5f); p.lineTo(cx + 1.8f, cy + 3.2f);
                canvas.strokePath(p.build(), stroke, brush);
            }
            case BOX_SELECT -> {
                p.addRect(new Rect(cx - 4.5f, cy - 4.5f, 9f, 9f));
                canvas.strokePath(p.build(), Stroke.width(1.25f).dashed(2.2f, 1.8f), brush);
            }
            case ZOOM_IN -> {
                p.moveTo(cx - 4.5f, cy); p.lineTo(cx + 4.5f, cy);
                p.moveTo(cx, cy - 4.5f); p.lineTo(cx, cy + 4.5f);
                canvas.strokePath(p.build(), stroke, brush);
            }
            case ZOOM_OUT -> {
                p.moveTo(cx - 4.5f, cy); p.lineTo(cx + 4.5f, cy);
                canvas.strokePath(p.build(), stroke, brush);
            }
            case RESET_AXES -> {
                p.moveTo(cx - 4.5f, cy - 1f); p.lineTo(cx, cy - 5f); p.lineTo(cx + 4.5f, cy - 1f);
                p.moveTo(cx - 3.2f, cy - 1f); p.lineTo(cx - 3.2f, cy + 4.5f);
                p.lineTo(cx + 3.2f, cy + 4.5f); p.lineTo(cx + 3.2f, cy - 1f);
                canvas.strokePath(p.build(), stroke, brush);
            }
            case EXPORT_PDF -> ChartChrome.paintExportPDFIcon(canvas, b, color);
        }
    }

    /// Counts wrapped legend rows inside {@code availWidth}.
    static int countLegendRows(List<LegendMeasure> items, float availWidth) {
        int rows = 1;
        float x = 0f;
        for (var item : items) {
            if (x > 0f && x + item.width > availWidth) {
                rows++;
                x = 0f;
            }
            x += item.width;
        }
        return rows;
    }

    /// Lays out and draws wrapping horizontal legend entries while recording hit boxes.
    static void layoutHorizontalLegend(Canvas canvas, ThemePalette palette, List<LegendMeasure> items,
                                                 float startX, float startY, float availWidth, float rowH,
                                                 List<ChartLayout.LegendHit> hits) {
        float x = startX;
        float y = startY;
        for (var item : items) {
            if (x > startX && x + item.width > startX + availWidth) {
                x = startX;
                y += rowH;
            }
            var rect = new Rect(x, y, item.width - 6f, rowH);
            paintLegendItem(canvas, palette, item, rect);
            hits.add(new ChartLayout.LegendHit(item.traceId, item.traceIndex, rect));
            x += item.width;
        }
    }

    /// Draws one legend color swatch and series label.
    static void paintLegendItem(Canvas canvas, ThemePalette palette, LegendMeasure item, Rect rect) {
        Color swatch = item.hidden ? ChartChrome.withAlpha(item.color, 0.25f) : item.color;
        Color ink = item.hidden ? palette.textDisabled() : palette.textSecondary();
        canvas.fillRoundedRect(RoundedRect.of(rect.x(), rect.centerY() - 4f, 12f, 8f, 2f), Brush.solid(swatch));
        canvas.drawGlyphRuns(item.text.glyphRuns(), rect.x() + 17f,
                rect.centerY() - item.text.extent().height() * 0.5f, Brush.solid(ink));
    }

    /// Shapes a single line of text with the shared thread-local layout engine.
    static TextLayoutResult shape(TextLayoutEngine engine, FontFallbackChain fonts,
                                          String text, float fontSize, Color color) {
        var style = TextStyle.builder(fonts, fontSize).color(color).build();
        return engine.layout(TextParagraph.of(text, style), SINGLE_LINE);
    }

    /// Pre-measured legend item metadata.
    @NotNullByDefault
    record LegendMeasure(String traceId, int traceIndex, Color color, boolean hidden,
                                 TextLayoutResult text, float width) {}

    /// Matched trace vertex surfaced in the unified hover tooltip.
    @NotNullByDefault
    record HoverMatch(String name, Color color, double x, double y, YAxisSlot slot,
                              float px, float py, @Nullable String pointLabel, @Nullable String overrideText) {}
}
