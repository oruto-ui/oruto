package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DataDecimator;
import org.glavo.oruto.charts.data.DecimationMode;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisScale;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.AxisTick;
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
import org.glavo.oruto.charts.trace.ReferenceAnnotation;
import org.glavo.oruto.charts.trace.ScatterTrace;
import org.glavo.oruto.charts.trace.Trace;
import org.glavo.oruto.charts.trace.WaterfallTrace;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemePalette;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateless headless vector renderer emitting {@link DisplayList} and {@link Scene} output for any
/// {@link CartesianPlotModel}. Compatible directly with {@code :oruto-print} PDF export without an OS window.
@NotNullByDefault
public final class ChartRenderer {
    /// Per-thread reusable primitive index buffer for zero-boxing decimation.
    private static final ThreadLocal<DataDecimator.IndexBuffer> INDEX_BUF =
            ThreadLocal.withInitial(() -> new DataDecimator.IndexBuffer(2048));

    /// Font sizes in logical pixels.
    private static final float TITLE_SIZE = 14.5f;
    private static final float SUBTITLE_SIZE = 11.5f;
    private static final float AXIS_TITLE_SIZE = 11.5f;
    private static final float TICK_SIZE = 10.5f;
    private static final float LEGEND_SIZE = 11f;
    private static final float TOOLTIP_SIZE = 11f;
    private static final float ANNOTATION_SIZE = 10f;

    /// Outer padding inside the chart frame.
    private static final float OUTER_PAD = 12f;
    /// ModeBar button dimensions.
    static final float MODE_BAR_BTN = 24f;
    static final float MODE_BAR_GAP = 2f;

    /// Unwrapped horizontal text constraints.
    private static final TextLayoutConstraints SINGLE_LINE = new TextLayoutConstraints(
            Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.START, 0L, 4);

    /// Utility container only.
    private ChartRenderer() {}

    /// Renders a Cartesian plot into an immutable {@link DisplayList}.
    public static DisplayList renderDisplayList(CartesianPlotModel model, Size size, Theme theme,
                                                  FontFallbackChain fonts, Locale locale, ChartViewState viewState) {
        return DisplayList.record(canvas ->
                renderInto(canvas, model, new Rect(0f, 0f, size.width(), size.height()), theme, fonts, locale,
                        viewState, ChartTool.ZOOM_BOX, false, -1, false));
    }

    /// Renders a Cartesian plot into an immutable {@link Scene} suitable for PDF export via {@code :oruto-print}.
    public static Scene renderScene(CartesianPlotModel model, Size size, Theme theme,
                                    FontFallbackChain fonts, Locale locale, ChartViewState viewState) {
        var cleanState = viewState.showInteractiveOverlays()
                ? new ChartViewState(viewState.xRange(), viewState.yRange(), viewState.secondaryYRange(),
                        viewState.hiddenTraceIds(), null, null, null, false)
                : viewState;
        var list = renderDisplayList(model, size, theme, fonts, locale, cleanState);
        return Scene.of(0L, size, 1f, theme.palette().surface(), new DisplayListNode(1L, Point.ZERO, list));
    }

    /// Renders into an existing canvas and returns the computed {@link ChartLayout} for interactive hit-testing.
    static ChartLayout renderInto(Canvas canvas, CartesianPlotModel model, Rect area, Theme theme,
                                  FontFallbackChain fonts, Locale locale, ChartViewState viewState,
                                  ChartTool activeTool, boolean showExportPdf, int hoveredModeBarIndex,
                                  boolean pointerInsideChart) {
        var key = new PlotKey(model, area, theme, fonts, locale, viewState, showExportPdf);
        var interaction = new Interaction(viewState, activeTool, hoveredModeBarIndex, pointerInsideChart);
        return paintPlot(canvas, canvas, key, null, interaction);
    }

    /// Pointer feedback and toolbar state drawn independently of the static viewport.
    @NotNullByDefault
    private record Interaction(ChartViewState view, ChartTool tool, int hoveredButton, boolean inside) {}

    /// Inputs that affect the retained traces, legend, labels and hit geometry.
    @NotNullByDefault
    record PlotKey(CartesianPlotModel model, Rect area, Theme theme, FontFallbackChain fonts,
                   Locale locale, ChartViewState view, boolean showExportPdf) {
        /// Transient pointer coordinates do not affect the static layers.
        PlotKey {
            if (view.hoverX() != null || view.hoverY() != null) view = view.withHover(null, null);
            if (view.boxZoomRect() != null) view = view.withBoxZoomRect(null);
        }
    }

    /// A single viewport's vector commands, split at the interaction layer to preserve paint order.
    @NotNullByDefault
    static final class Plot {
        /// Layout and rendering inputs excluding pointer state.
        final PlotKey key;
        /// Card, legend, clipped grid and traces.
        private final DisplayList background;
        /// Axis spines, labels and color bars above the crosshair.
        private DisplayList axes = DisplayList.EMPTY;
        /// Geometry populated while recording the two layers.
        private @Nullable ChartLayout layout;

        /// Records the static paths and glyphs once per viewport.
        Plot(PlotKey key, @Nullable CartesianPlotModel.AutoRanges auto) {
            this.key = key;
            background = DisplayList.record(back -> axes = DisplayList.record(front ->
                    layout = paintPlot(back, front, key, auto, null)));
        }

        /// Emits the cached layers with fresh pointer feedback and tool state.
        ChartLayout draw(Canvas canvas, ChartViewState view, ChartTool tool, int hoveredButton, boolean inside) {
            var geometry = Objects.requireNonNull(layout);
            if (geometry.plotRect.isEmpty()) return geometry;
            canvas.drawDisplayList(background);
            var interaction = new Interaction(view, tool, hoveredButton, inside);
            var matches = paintFeedback(canvas, key, geometry, interaction);
            canvas.drawDisplayList(axes);
            paintControls(canvas, key, geometry, interaction, matches);
            return geometry;
        }
    }

    /// Draws plot content and foreground axes into separate streams or a single export canvas.
    private static ChartLayout paintPlot(Canvas canvas, Canvas axes, PlotKey key,
                                         @Nullable CartesianPlotModel.AutoRanges precomputedAuto,
                                         @Nullable Interaction interaction) {
        var area = key.area();
        var model = key.model();
        var theme = key.theme();
        var fonts = key.fonts();
        var locale = key.locale();
        var viewState = key.view();
        boolean showExportPdf = key.showExportPdf();

        float w = Math.max(0f, area.width());
        float h = Math.max(0f, area.height());
        if (w < 40f || h < 40f) {
            return new ChartLayout(area, Rect.EMPTY, AxisRange.safe(0, 1), AxisRange.safe(0, 1), null,
                    model.xAxis(), model.yAxis(), model.effectiveSecondaryYAxis(),
                    List.of(), List.of(), ChartRenderStats.EMPTY);
        }

        var palette = theme.palette();
        var engine = ChartChrome.textEngine();
        var cardRect = RoundedRect.of(0f, 0f, w, h, 8f);
        canvas.fillRoundedRect(cardRect, Brush.solid(palette.surface()));
        canvas.strokeRoundedRect(cardRect, 1f, Brush.solid(palette.borderSubtle()));

        // Resolve active axis ranges, reusing cached auto-ranges when available.
        var auto = precomputedAuto != null ? precomputedAuto : model.computeAutoRanges(viewState.hiddenTraceIds());
        AxisRange xRange = viewState.xRange() != null ? viewState.xRange() : auto.x();
        AxisRange yRange = viewState.yRange() != null ? viewState.yRange() : auto.y();
        AxisSpec y2Spec = model.effectiveSecondaryYAxis();
        @Nullable AxisRange y2Range = y2Spec == null ? null
                : (viewState.secondaryYRange() != null ? viewState.secondaryYRange() : auto.secondaryY());

        // Compute ticks once so margin measurement and grid/label rendering agree verbatim.
        var xTicks = model.xAxis().scale().generateTicks(xRange,
                Math.max(2, Math.min(model.xAxis().tickCountHint(), Math.max(3, (int) (w / 90f)))),
                locale, model.xAxis().tickFormatter());
        var yTicks = model.yAxis().scale().generateTicks(yRange,
                Math.max(2, Math.min(model.yAxis().tickCountHint(), Math.max(3, (int) (h / 52f)))),
                locale, model.yAxis().tickFormatter());
        var y2Ticks = y2Spec != null && y2Range != null
                ? y2Spec.scale().generateTicks(y2Range,
                        Math.max(2, Math.min(y2Spec.tickCountHint(), Math.max(3, (int) (h / 52f)))),
                        locale, y2Spec.tickFormatter())
                : List.<AxisTick>of();

        // Measure header (title + subtitle).
        @Nullable TextLayoutResult titleLayout = model.title().isEmpty() ? null
                : shape(engine, fonts, model.title(), TITLE_SIZE, palette.textPrimary());
        @Nullable TextLayoutResult subtitleLayout = model.subtitle().isEmpty() ? null
                : shape(engine, fonts, model.subtitle(), SUBTITLE_SIZE, palette.textSecondary());

        float topCursor = OUTER_PAD;
        float titleReserveRight = viewState.showInteractiveOverlays() && model.showModeBar()
                ? (showExportPdf ? 7 : 6) * (MODE_BAR_BTN + MODE_BAR_GAP) + 8f : 0f;
        if (titleLayout != null) {
            canvas.drawGlyphRuns(titleLayout.glyphRuns(), OUTER_PAD, topCursor, Brush.solid(palette.textPrimary()));
            topCursor += titleLayout.extent().height() + 2f;
        }
        if (subtitleLayout != null) {
            canvas.drawGlyphRuns(subtitleLayout.glyphRuns(), OUTER_PAD, topCursor, Brush.solid(palette.textSecondary()));
            topCursor += subtitleLayout.extent().height() + 6f;
        } else if (titleLayout != null) {
            topCursor += 4f;
        }

        // Measure legend items and determine space reservation.
        var legendEntries = new ArrayList<LegendMeasure>();
        float maxLegendItemW = 0f;
        float legendRowH = 18f;
        if (model.legendPosition() != LegendPosition.NONE) {
            for (int i = 0; i < model.traces().size(); i++) {
                var trace = model.traces().get(i);
                if (!trace.showInLegend()) continue;
                boolean hidden = viewState.hiddenTraceIds().contains(trace.id());
                Color ink = hidden ? palette.textDisabled() : palette.textSecondary();
                var textLayout = shape(engine, fonts, trace.name(), LEGEND_SIZE, ink);
                float itemW = 14f + 5f + textLayout.extent().width() + 14f;
                legendRowH = Math.max(legendRowH, textLayout.extent().height() + 4f);
                legendEntries.add(new LegendMeasure(trace.id(), i, model.colorOf(i), hidden, textLayout, itemW));
                maxLegendItemW = Math.max(maxLegendItemW, itemW);
            }
        }

        float legendRightReserve = 0f;
        float legendTopH = 0f;
        float legendBottomH = 0f;
        if (!legendEntries.isEmpty()) {
            switch (model.legendPosition()) {
                case TOP -> {
                    float avail = Math.max(80f, w - OUTER_PAD * 2f - titleReserveRight);
                    int rows = countLegendRows(legendEntries, avail);
                    legendTopH = rows * legendRowH + 6f;
                }
                case BOTTOM -> {
                    float avail = Math.max(80f, w - OUTER_PAD * 2f);
                    int rows = countLegendRows(legendEntries, avail);
                    legendBottomH = rows * legendRowH + 6f;
                }
                case RIGHT -> legendRightReserve = Math.min(w * 0.30f, Math.max(90f, maxLegendItemW + 12f));
                case NONE -> {}
            }
        }

        // Measure dynamic axis tick widths and cache layouts for reuse during tick rendering.
        float maxYLabelW = 0f;
        var yTickLayouts = new @Nullable TextLayoutResult[yTicks.size()];
        for (int i = 0; i < yTicks.size(); i++) {
            var tick = yTicks.get(i);
            if (!tick.major() || tick.label().isEmpty()) continue;
            var tl = shape(engine, fonts, tick.label(), TICK_SIZE, palette.textSecondary());
            yTickLayouts[i] = tl;
            maxYLabelW = Math.max(maxYLabelW, tl.extent().width());
        }
        float maxY2LabelW = 0f;
        var y2TickLayouts = new @Nullable TextLayoutResult[y2Ticks.size()];
        for (int i = 0; i < y2Ticks.size(); i++) {
            var tick = y2Ticks.get(i);
            if (!tick.major() || tick.label().isEmpty()) continue;
            var tl = shape(engine, fonts, tick.label(), TICK_SIZE, palette.textSecondary());
            y2TickLayouts[i] = tl;
            maxY2LabelW = Math.max(maxY2LabelW, tl.extent().width());
        }

        // Detect whether any visible HeatmapTrace or ContourTrace needs a vertical ColorBar reserved.
        @Nullable Trace colorBarTrace = null;
        for (var trace : model.traces()) {
            if (viewState.hiddenTraceIds().contains(trace.id())) continue;
            if ((trace instanceof HeatmapTrace ht && ht.showColorBar())
                    || (trace instanceof ContourTrace ct && ct.showColorBar())) {
                colorBarTrace = trace;
                break;
            }
        }
        float colorBarReserve = colorBarTrace != null ? ExtendedTracePainter.COLOR_BAR_RESERVE : 0f;

        float yTitleReserve = model.yAxis().title().isEmpty() ? 0f : 18f;
        float y2TitleReserve = (y2Spec != null && !y2Spec.title().isEmpty()) ? 18f : 0f;
        float xTitleReserve = model.xAxis().title().isEmpty() ? 0f : 18f;
        float xTickH = 18f;

        float naturalLeft = OUTER_PAD + yTitleReserve + Math.max(24f, maxYLabelW) + 8f;
        float y2Reserve = y2Spec != null ? (Math.max(24f, maxY2LabelW) + 8f + y2TitleReserve) : 6f;
        float naturalRight = OUTER_PAD + legendRightReserve + y2Reserve + colorBarReserve;

        float leftPad = Math.max(naturalLeft, viewState.minLeftMargin());
        float rightPad = Math.max(naturalRight, viewState.minRightMargin());
        float topPad = topCursor + legendTopH + 6f;
        float bottomPad = OUTER_PAD + xTickH + xTitleReserve + legendBottomH;

        float plotW = Math.max(20f, w - leftPad - rightPad);
        float plotH = Math.max(20f, h - topPad - bottomPad);
        var plotRect = new Rect(leftPad, topPad, plotW, plotH);

        // Place ModeBar buttons in the top-right corner.
        var modeBarButtons = new ArrayList<ChartLayout.ModeBarButton>();
        if (viewState.showInteractiveOverlays() && model.showModeBar()) {
            var actions = showExportPdf
                    ? new ChartLayout.ModeBarAction[]{
                            ChartLayout.ModeBarAction.ZOOM_BOX,
                            ChartLayout.ModeBarAction.PAN,
                            ChartLayout.ModeBarAction.BOX_SELECT,
                            ChartLayout.ModeBarAction.ZOOM_IN,
                            ChartLayout.ModeBarAction.ZOOM_OUT,
                            ChartLayout.ModeBarAction.RESET_AXES,
                            ChartLayout.ModeBarAction.EXPORT_PDF}
                    : new ChartLayout.ModeBarAction[]{
                            ChartLayout.ModeBarAction.ZOOM_BOX,
                            ChartLayout.ModeBarAction.PAN,
                            ChartLayout.ModeBarAction.BOX_SELECT,
                            ChartLayout.ModeBarAction.ZOOM_IN,
                            ChartLayout.ModeBarAction.ZOOM_OUT,
                            ChartLayout.ModeBarAction.RESET_AXES};
            float totalBarW = actions.length * MODE_BAR_BTN + (actions.length - 1) * MODE_BAR_GAP;
            float bx = w - OUTER_PAD - totalBarW;
            float by = OUTER_PAD - 2f;
            for (var action : actions) {
                modeBarButtons.add(new ChartLayout.ModeBarButton(action,
                        new Rect(bx, by, MODE_BAR_BTN, MODE_BAR_BTN)));
                bx += MODE_BAR_BTN + MODE_BAR_GAP;
            }
        }

        // Render and record legend item hit boxes.
        var legendHits = new ArrayList<ChartLayout.LegendHit>(legendEntries.size());
        if (!legendEntries.isEmpty()) {
            switch (model.legendPosition()) {
                case TOP -> layoutHorizontalLegend(canvas, palette, legendEntries, OUTER_PAD, topCursor,
                        Math.max(80f, w - OUTER_PAD * 2f - titleReserveRight), legendRowH, legendHits);
                case BOTTOM -> layoutHorizontalLegend(canvas, palette, legendEntries, OUTER_PAD,
                        h - OUTER_PAD - legendBottomH + 4f, Math.max(80f, w - OUTER_PAD * 2f), legendRowH, legendHits);
                case RIGHT -> {
                    float lx = w - OUTER_PAD - legendRightReserve + 10f;
                    float ly = plotRect.y();
                    for (var entry : legendEntries) {
                        var rect = new Rect(lx, ly, entry.width - 6f, legendRowH);
                        paintLegendItem(canvas, palette, entry, rect);
                        legendHits.add(new ChartLayout.LegendHit(entry.traceId, entry.traceIndex, rect));
                        ly += legendRowH + 2f;
                    }
                }
                case NONE -> {}
            }
        }

        var layout = new ChartLayout(area, plotRect, xRange, yRange, y2Range,
                model.xAxis(), model.yAxis(), y2Spec, legendHits, modeBarButtons, ChartRenderStats.EMPTY,
                naturalLeft, naturalRight);

        // Paint subtle grid background and gridlines inside plot area.
        var gridColor = ChartChrome.withAlpha(palette.borderSubtle(), 0.72f);
        var zeroColor = ChartChrome.withAlpha(palette.borderStrong(), 0.75f);
        var minorGridColor = ChartChrome.withAlpha(palette.borderSubtle(), 0.35f);

        canvas.withClip(plotRect, plot -> {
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
                    renderedVertices += ExtendedTracePainter.paintHeatmap(plot, layout, heatTrace, engine, fonts, locale);
                } else if (trace instanceof ContourTrace contourTrace) {
                    renderedVertices += ExtendedTracePainter.paintContour(plot, layout, contourTrace, palette);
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
                    renderedVertices += ExtendedTracePainter.paintHistogram(plot, layout, histTrace, model.colorOf(i), palette);
                }
            }

            // Pass 2b: Financial candlesticks, waterfall bars & statistical box plots.
            for (int i = 0; i < model.traces().size(); i++) {
                var trace = model.traces().get(i);
                if (viewState.hiddenTraceIds().contains(trace.id())) continue;
                if (trace instanceof CandlestickTrace candle) {
                    renderedVertices += ExtendedTracePainter.paintCandlestick(plot, layout, candle, palette, viewState.selection());
                } else if (trace instanceof WaterfallTrace wf) {
                    renderedVertices += ExtendedTracePainter.paintWaterfall(plot, layout, wf, engine, fonts, locale, palette);
                } else if (trace instanceof BoxPlotTrace boxTrace) {
                    renderedVertices += ExtendedTracePainter.paintBoxPlot(plot, layout, boxTrace, model.colorOf(i), palette);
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

            // Reference threshold lines on top of traces.
            for (var ann : model.annotations()) {
                paintLineAnnotation(plot, layout, ann, engine, fonts, palette);
            }

            // Store computed stats via thread-local scratch slots.
            scratch.stats = new ChartRenderStats(totalDataPoints, renderedVertices, visibleTraces);
        });

        var scratch = SCRATCH.get();
        ChartRenderStats stats = scratch.stats;
        scratch.stats = ChartRenderStats.EMPTY;

        var matches = interaction == null ? List.<HoverMatch>of() : paintFeedback(canvas, key, layout, interaction);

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
            float cx = w - OUTER_PAD - legendRightReserve - colorBarReserve - 7f;
            float cy = plotRect.centerY();
            axes.withTransform(new Affine(0f, -1f, cx, 1f, 0f, cy), c ->
                    c.drawGlyphRuns(y2t.glyphRuns(), -y2t.extent().width() * 0.5f,
                            -y2t.extent().height() * 0.5f, Brush.solid(palette.textSecondary())));
        }

        // Companion ColorBar for active HeatmapTrace or ContourTrace.
        if (colorBarTrace != null) {
            Rect barRect = ExtendedTracePainter.colorBarRect(plotRect, y2Spec != null ? y2Reserve : 4f);
            if (colorBarTrace instanceof HeatmapTrace ht) {
                ExtendedTracePainter.paintColorBar(axes, barRect, ht, engine, fonts, locale, palette);
            } else if (colorBarTrace instanceof ContourTrace ct) {
                ExtendedTracePainter.paintColorBar(axes, barRect, ct.effectiveZMin(), ct.effectiveZMax(),
                        ct.colorScale(), ct.colorBarTitle(), null, engine, fonts, locale, palette);
            }
        }

        if (interaction != null) paintControls(canvas, key, layout, interaction, matches);
        return new ChartLayout(area, plotRect, xRange, yRange, y2Range,
                model.xAxis(), model.yAxis(), y2Spec, legendHits, modeBarButtons, stats, naturalLeft, naturalRight);
    }

    /// Draws transient marks under the axis spines and returns matches for the tooltip.
    private static List<HoverMatch> paintFeedback(Canvas canvas, PlotKey key, ChartLayout layout, Interaction interaction) {
        var view = interaction.view();
        var palette = key.theme().palette();
        var bounds = layout.plotRect;
        @Nullable Rect box = view.boxZoomRect();
        @Nullable Double hx = view.hoverX();
        boolean hover = view.showInteractiveOverlays() && key.model().showCrosshair() && hx != null && Double.isFinite(hx);
        var matches = hover ? findHoverMatches(key.model(), view, layout, hx, view.hoverY(), key.locale(), palette)
                : List.<HoverMatch>of();
        if (hover || box != null) {
            canvas.withClip(bounds, plot -> {
                if (box != null && !box.isEmpty()) {
                    plot.fillRect(box, Brush.solid(ChartChrome.withAlpha(palette.selectionFill(), 0.35f)));
                    var marquee = interaction.tool() == ChartTool.BOX_SELECT
                            ? Stroke.width(1.25f).dashed(4f, 3f) : Stroke.width(1.2f);
                    plot.strokePath(Path.builder().addRect(box).build(), marquee, Brush.solid(palette.accent()));
                }
                if (hover) {
                    float px = (float) layout.xToScreen(hx);
                    if (Float.isFinite(px) && px >= bounds.x() && px <= bounds.maxX()) {
                        var crossPath = Path.builder();
                        crossPath.moveTo(px, bounds.y());
                        crossPath.lineTo(px, bounds.maxY());
                        plot.strokePath(crossPath.build(), Stroke.width(1f).dashed(4f, 3f),
                                Brush.solid(ChartChrome.withAlpha(palette.textSecondary(), 0.55f)));
                    }
                    for (var match : matches) {
                        plot.fillCircle(match.px, match.py, 5.5f, Brush.solid(ChartChrome.withAlpha(match.color, 0.25f)));
                        plot.fillCircle(match.px, match.py, 3.5f, Brush.solid(match.color));
                        plot.strokeCircle(match.px, match.py, 3.5f, 1.5f, Brush.solid(palette.surface()));
                    }
                }
            });
        }
        return matches;
    }

    /// Draws the tooltip and toolbar over the axes.
    private static void paintControls(Canvas canvas, PlotKey key, ChartLayout layout, Interaction interaction,
                                      List<HoverMatch> matches) {
        var palette = key.theme().palette();
        @Nullable Double hx = interaction.view().hoverX();
        if (hx != null && !matches.isEmpty()) {
            paintTooltipCard(canvas, key.model(), layout, hx, matches, ChartChrome.textEngine(), key.fonts(),
                    key.locale(), palette, key.area().width(), key.area().height());
        }
        if (!layout.modeBarButtons.isEmpty()) {
            paintModeBar(canvas, layout.modeBarButtons, interaction.tool(), interaction.hoveredButton(),
                    interaction.inside(), palette, key.theme());
        }
    }

    /// Per-thread reusable scratch slots avoiding lambda capture arrays and race conditions across concurrent exports.
    private static final ThreadLocal<FrameScratch> SCRATCH = ThreadLocal.withInitial(FrameScratch::new);

    /// Thread-local mutable slots populated inside {@link Canvas#withClip} lambdas.
    @NotNullByDefault
    private static final class FrameScratch {
        /// Stats collected for the current render pass.
        ChartRenderStats stats = ChartRenderStats.EMPTY;
        /// Reusable index buffers for dual-bound area band decimation.
        final DataDecimator.IndexBuffer upperIndexBuf = new DataDecimator.IndexBuffer(2048);
        final DataDecimator.IndexBuffer lowerIndexBuf = new DataDecimator.IndexBuffer(2048);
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
    private static void paintLineAnnotation(Canvas canvas, ChartLayout layout, ReferenceAnnotation ann,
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
                            String text = ExtendedTracePainter.formatCandlestickTooltip(candle, idx, locale);
                            matches.add(new HoverMatch(candle.name(), c, xv, cv, candle.yAxis(), px, py, null, text));
                        }
                    }
                }
                case HeatmapTrace heat -> {
                    if (hoverY != null) {
                        int @Nullable [] cell = ExtendedTracePainter.hitHeatmapCell(heat, hoverX, hoverY);
                        if (cell != null) {
                            int col = cell[0], row = cell[1];
                            double val = heat.valueAt(col, row);
                            if (Double.isFinite(val)) {
                                double xc = heat.xCenters().get(col), yc = heat.yCenters().get(row);
                                double zSpan = Math.max(1e-12, heat.effectiveZMax() - heat.effectiveZMin());
                                Color c = heat.colorScale().sample((val - heat.effectiveZMin()) / zSpan);
                                float px = (float) layout.xToScreen(xc);
                                float py = (float) layout.yToScreen(yc, heat.yAxis());
                                String text = ExtendedTracePainter.formatHeatmapTooltip(heat, col, row, locale);
                                matches.add(new HoverMatch(heat.name(), c, xc, val, heat.yAxis(), px, py, null, text));
                            }
                        }
                    }
                }
                case HistogramTrace hist -> {
                    int bin = ExtendedTracePainter.hitHistogramBin(hist, hoverX);
                    if (bin >= 0) {
                        double center = (hist.binLeft(bin) + hist.binRight(bin)) * 0.5;
                        double val = hist.binValue(bin);
                        float px = (float) layout.xToScreen(center);
                        float py = (float) layout.yToScreen(val, hist.yAxis());
                        String text = ExtendedTracePainter.formatHistogramTooltip(hist, bin, locale);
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
                            String text = ExtendedTracePainter.formatBoxTooltip(bt, s, locale);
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
                            String text = ExtendedTracePainter.formatWaterfallTooltip(wf, idx, locale);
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
                            String text = ExtendedTracePainter.formatContourTooltip(ct, hoverX, hoverY, val, locale);
                            matches.add(new HoverMatch(ct.name(), c, hoverX, val, ct.yAxis(), px, py, null, text));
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
            case EXPORT_PDF -> ChartChrome.paintExportPdfIcon(canvas, b, color);
        }
    }

    /// Counts wrapped legend rows inside {@code availWidth}.
    private static int countLegendRows(List<LegendMeasure> items, float availWidth) {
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
    private static void layoutHorizontalLegend(Canvas canvas, ThemePalette palette, List<LegendMeasure> items,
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
    private static void paintLegendItem(Canvas canvas, ThemePalette palette, LegendMeasure item, Rect rect) {
        Color swatch = item.hidden ? ChartChrome.withAlpha(item.color, 0.25f) : item.color;
        Color ink = item.hidden ? palette.textDisabled() : palette.textSecondary();
        canvas.fillRoundedRect(RoundedRect.of(rect.x(), rect.centerY() - 4f, 12f, 8f, 2f), Brush.solid(swatch));
        canvas.drawGlyphRuns(item.text.glyphRuns(), rect.x() + 17f,
                rect.centerY() - item.text.extent().height() * 0.5f, Brush.solid(ink));
    }

    /// Shapes a single line of text with the shared thread-local layout engine.
    static TextLayoutResult shapeText(TextLayoutEngine engine, FontFallbackChain fonts,
                                      String text, float fontSize, Color color) {
        return shape(engine, fonts, text, fontSize, color);
    }

    /// Shapes a single line of text with the shared thread-local layout engine.
    private static TextLayoutResult shape(TextLayoutEngine engine, FontFallbackChain fonts,
                                          String text, float fontSize, Color color) {
        var style = TextStyle.builder(fonts, fontSize).color(color).build();
        return engine.layout(TextParagraph.of(text, style), SINGLE_LINE);
    }

    /// Pre-measured legend item metadata.
    @NotNullByDefault
    private record LegendMeasure(String traceId, int traceIndex, Color color, boolean hidden,
                                 TextLayoutResult text, float width) {}

    /// Paired bar trace and its resolved palette color.
    @NotNullByDefault
    private record IndexedBar(int index, BarTrace trace, Color color) {}

    /// Matched trace vertex surfaced in the unified hover tooltip.
    @NotNullByDefault
    private record HoverMatch(String name, Color color, double x, double y, YAxisSlot slot,
                              float px, float py, @Nullable String pointLabel, @Nullable String overrideText) {}
}
