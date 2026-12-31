package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.AxisTick;
import org.glavo.oruto.charts.trace.ContourTrace;
import org.glavo.oruto.charts.trace.HeatmapTrace;
import org.glavo.oruto.charts.trace.SweepTrace;
import org.glavo.oruto.charts.trace.Trace;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.charts.ChartChromePainter.*;

/// Stateless headless vector renderer emitting {@link DisplayList} and {@link Scene} output for any
/// {@link CartesianPlotModel}. Compatible directly with {@code :oruto-print} PDF export without an OS window.
@NotNullByDefault
public final class ChartRenderer {
    /// ModeBar button dimensions.
    static final float MODE_BAR_BTN = 24f;
    /// Horizontal gap between toolbar buttons.
    static final float MODE_BAR_GAP = 2f;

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
                                  ChartTool activeTool, boolean showExportPDF, int hoveredModeBarIndex,
                                  boolean pointerInsideChart) {
        var key = new PlotKey(model, area, theme, fonts, locale, viewState, showExportPDF);
        var interaction = new Interaction(viewState, activeTool, hoveredModeBarIndex, pointerInsideChart);
        return paintPlot(canvas, canvas, key, null, interaction, false);
    }

    /// Pointer feedback and toolbar state drawn independently of the static viewport.
    @NotNullByDefault
    record Interaction(ChartViewState view, ChartTool tool, int hoveredButton, boolean inside) {}

    /// Inputs that affect the retained traces, legend, labels and hit geometry.
    @NotNullByDefault
    record PlotKey(CartesianPlotModel model, Rect area, Theme theme, FontFallbackChain fonts,
                   Locale locale, ChartViewState view, boolean showExportPDF) {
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
        /// Card, legend, clipped grid and static traces (excluding cached sweep traces).
        private final DisplayList background;
        /// Axis spines, labels and color bars above the crosshair.
        private DisplayList axes = DisplayList.EMPTY;
        /// Per-trace bucketed DisplayList caches for visible {@link SweepTrace} instances.
        private final List<SweepCacheEntry> sweepCaches;
        /// Geometry populated while recording the two layers.
        private @Nullable ChartLayout layout;
        /// True when the latest draw only updated sweep buckets incrementally.
        private boolean lastIncrementalSweepOnly;

        /// Pairs a sweep bucket cache with its resolved trace color.
        @NotNullByDefault
        private record SweepCacheEntry(SweepTraceBucketCache cache, Color color) {}

        /// Records the static paths and glyphs once per viewport.
        Plot(PlotKey key, @Nullable CartesianPlotModel.AutoRanges auto) {
            this.key = key;
            var caches = new ArrayList<SweepCacheEntry>();
            var model = key.model();
            for (int i = 0; i < model.traces().size(); i++) {
                var trace = model.traces().get(i);
                if (key.view().hiddenTraceIds().contains(trace.id())) continue;
                if (trace instanceof SweepTrace sweep) {
                    caches.add(new SweepCacheEntry(new SweepTraceBucketCache(sweep), model.colorOf(i)));
                }
            }
            this.sweepCaches = List.copyOf(caches);
            background = DisplayList.record(back -> axes = DisplayList.record(front ->
                    layout = paintPlot(back, front, key, auto, null, !sweepCaches.isEmpty())));
        }

        /// Returns the immutable cached background (card, legend, grid, static traces) display list.
        DisplayList background() {
            return background;
        }

        /// Returns the immutable cached foreground axes display list.
        DisplayList axes() {
            return axes;
        }

        /// Reports whether the most recent {@link #draw} only refreshed sweep buckets incrementally.
        boolean lastIncrementalSweepOnly() {
            return lastIncrementalSweepOnly;
        }

        /// Emits the cached layers, bucketed sweep traces, fresh pointer feedback, and axes as
        /// separate child display lists so {@code DisplayList.diffDamage} skips unchanged regions in O(1).
        ChartLayout draw(Canvas canvas, ChartViewState view, ChartTool tool, int hoveredButton, boolean inside) {
            var geometry = Objects.requireNonNull(layout);
            if (geometry.plotRect.isEmpty()) return geometry;
            canvas.drawDisplayList(background);
            boolean incremental = !sweepCaches.isEmpty();
            if (!sweepCaches.isEmpty()) {
                for (int i = 0; i < sweepCaches.size(); i++) {
                    var entry = sweepCaches.get(i);
                    incremental &= entry.cache().syncAndDraw(canvas, geometry, entry.color());
                }
            }
            lastIncrementalSweepOnly = incremental;
            var interaction = new Interaction(view, tool, hoveredButton, inside);
            var matchesBox = new ArrayList<HoverMatch>();
            var feedbackList = DisplayList.record(fb -> matchesBox.addAll(paintFeedback(fb, key, geometry, interaction)));
            if (!feedbackList.isEmpty()) canvas.drawDisplayList(feedbackList);
            canvas.drawDisplayList(axes);
            var controlsList = DisplayList.record(ctrl -> paintControls(ctrl, key, geometry, interaction, matchesBox));
            if (!controlsList.isEmpty()) canvas.drawDisplayList(controlsList);
            return geometry;
        }
    }

    /// Draws plot content and foreground axes into separate streams or a single export canvas.
    private static ChartLayout paintPlot(Canvas canvas, Canvas axes, PlotKey key,
                                         @Nullable CartesianPlotModel.AutoRanges precomputedAuto,
                                         @Nullable Interaction interaction,
                                         boolean skipSweepTraces) {
        var area = key.area();
        var model = key.model();
        var theme = key.theme();
        var fonts = key.fonts();
        var locale = key.locale();
        var viewState = key.view();
        boolean showExportPDF = key.showExportPDF();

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
        @Nullable AxisSpec y2Spec = model.effectiveSecondaryYAxis();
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
                ? (showExportPDF ? 7 : 6) * (MODE_BAR_BTN + MODE_BAR_GAP) + 8f : 0f;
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
        float colorBarReserve = colorBarTrace != null ? StatisticalSeriesPainter.COLOR_BAR_RESERVE : 0f;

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
            var actions = showExportPDF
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
                        var rect = new Rect(lx, ly, entry.width() - 6f, legendRowH);
                        paintLegendItem(canvas, palette, entry, rect);
                        legendHits.add(new ChartLayout.LegendHit(entry.traceId(), entry.traceIndex(), rect));
                        ly += legendRowH + 2f;
                    }
                }
                case NONE -> {}
            }
        }

        var layout = new ChartLayout(area, plotRect, xRange, yRange, y2Range,
                model.xAxis(), model.yAxis(), y2Spec, legendHits, modeBarButtons, ChartRenderStats.EMPTY,
                naturalLeft, naturalRight);

        canvas.withClip(plotRect, plot -> {
            paintGrid(plot, layout, key, xTicks, yTicks);
            CartesianSeriesPainter.paintSeries(plot, layout, key, skipSweepTraces);
            // Reference threshold lines on top of traces.
            for (var ann : model.annotations()) {
                paintLineAnnotation(plot, layout, ann, engine, fonts, palette);
            }

        });

        var stats = CartesianSeriesPainter.takeStats();
        var matches = interaction == null ? List.<HoverMatch>of() : paintFeedback(canvas, key, layout, interaction);

        paintAxes(axes, layout, key, xTicks, yTicks, y2Ticks, yTickLayouts, y2TickLayouts,
                xTickH, w - OUTER_PAD - legendRightReserve - colorBarReserve, y2Reserve, colorBarTrace);

        if (interaction != null) paintControls(canvas, key, layout, interaction, matches);
        return new ChartLayout(area, plotRect, xRange, yRange, y2Range,
                model.xAxis(), model.yAxis(), y2Spec, legendHits, modeBarButtons, stats, naturalLeft, naturalRight);
    }

    /// Shapes a single line of text with the shared thread-local layout engine.
    public static TextLayoutResult shapeText(TextLayoutEngine engine, FontFallbackChain fonts,
                                      String text, float fontSize, Color color) {
        return shape(engine, fonts, text, fontSize, color);
    }
}
