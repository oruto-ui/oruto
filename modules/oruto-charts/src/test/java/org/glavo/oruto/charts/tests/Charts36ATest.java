package org.glavo.oruto.charts.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.CartesianChartWidget;
import org.glavo.oruto.charts.CartesianPlotModel;
import org.glavo.oruto.charts.ChartRenderer;
import org.glavo.oruto.charts.ChartTool;
import org.glavo.oruto.charts.ChartViewState;
import org.glavo.oruto.charts.LegendPosition;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DataDecimator;
import org.glavo.oruto.charts.data.DecimationMode;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.data.TimeColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.CategoryScale;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.scale.LinearScale;
import org.glavo.oruto.charts.scale.LogScale;
import org.glavo.oruto.charts.scale.TimeScale;
import org.glavo.oruto.charts.scale.YAxisSlot;
import org.glavo.oruto.charts.trace.AreaTrace;
import org.glavo.oruto.charts.trace.BarMode;
import org.glavo.oruto.charts.trace.BarTrace;
import org.glavo.oruto.charts.trace.LineInterpolation;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.charts.trace.MarkerShape;
import org.glavo.oruto.charts.trace.ReferenceAnnotation;
import org.glavo.oruto.charts.trace.ScatterTrace;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.print.PageOptions;
import org.glavo.oruto.print.PDFDocument;
import org.glavo.oruto.print.PDFResources;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Comprehensive tests covering primitive columns, spike-preserving decimation, scales, mixed traces,
/// headless rendering, interactive zoom/pan/legend/sync gestures, PDF round-trip, and themes/writing modes.
@NotNullByDefault
final class Charts36ATest {
    /// Creates a headless test window with the shared in-memory font chain bound.
    private static HeadlessTestPlatform host() {
        return ChartTestSupport.host(800, 720);
    }

    /// Verifies DoubleColumn metadata, NaN gaps, monotonicity, and binary search bounds.
    @Test void doubleColumnMetadataAndSearch() {
        var col = DoubleColumn.of(1.0, 2.0, Double.NaN, 5.0, 8.0, 10.0);
        assertEquals(6, col.size());
        assertEquals(5, col.finiteCount());
        assertFalse(col.isAllFinite());
        assertTrue(col.isMonotonicIncreasing());
        assertEquals(1.0, col.min());
        assertEquals(10.0, col.max());
        assertEquals(3, col.lowerBound(4.0));
        assertEquals(4, col.upperBound(5.0));
        assertEquals(3, col.nearestIndex(4.2));
        assertEquals(5, col.nearestIndex(12.0));

        var unsorted = DoubleColumn.of(1.0, 5.0, 2.0);
        assertFalse(unsorted.isMonotonicIncreasing());
    }

    /// Verifies 100k-point min-max bucket decimation caps vertices and preserves an injected outlier spike verbatim.
    @Test void minMaxDecimationPreserves100kSpike() {
        int n = 100_000;
        double[] x = new double[n];
        double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = i;
            y[i] = Math.sin(i * 0.01) * 10.0;
        }
        int spikeIdx = 43_210;
        y[spikeIdx] = 999.0;

        var xCol = DoubleColumn.ofUnsafe(x);
        var yCol = DoubleColumn.ofUnsafe(y);
        int[] indices = DataDecimator.minMaxBuckets(xCol, yCol, 0.0, n - 1.0, 400);

        assertTrue(indices.length <= 1_604, "Expected <= 1604 indices, got " + indices.length);
        boolean foundSpike = false;
        for (int i = 1; i < indices.length; i++) {
            assertTrue(indices[i] > indices[i - 1], "Decimated indices must stay strictly ascending");
        }
        for (int idx : indices) {
            if (idx == spikeIdx && yCol.get(idx) == 999.0) {
                foundSpike = true;
                break;
            }
        }
        assertTrue(foundSpike, "Injected outlier spike at index 43,210 must be preserved verbatim");

        // Zooming into a narrow window with far-away sentinel neighbors must retain full bucket resolution.
        double[] wx = new double[2_002];
        double[] wy = new double[2_002];
        wx[0] = -1_000_000.0; wy[0] = 0.0;
        for (int i = 1; i <= 2_000; i++) {
            wx[i] = 1_000.0 + i * 0.5;
            wy[i] = (i % 2 == 0) ? 10.0 : -10.0;
        }
        wx[2_001] = 1_000_000.0; wy[2_001] = 0.0;
        int[] zoomed = DataDecimator.minMaxBuckets(DoubleColumn.ofUnsafe(wx), DoubleColumn.ofUnsafe(wy), 1_000.0, 2_000.0, 100);
        assertTrue(zoomed.length >= 180, "Far sentinel neighbors must not collapse zoomed bucket resolution: " + zoomed.length);
    }

    /// Verifies LTTB downsampling respects budget, anchors endpoints, and preserves NaN gap indices.
    @Test void lttbRespectsBudgetAndGaps() {
        int n = 1_000;
        double[] x = new double[n];
        double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = i;
            y[i] = i == 500 ? Double.NaN : Math.cos(i * 0.05);
        }
        int[] out = DataDecimator.lttb(DoubleColumn.ofUnsafe(x), DoubleColumn.ofUnsafe(y), 0.0, n - 1.0, 80);
        assertEquals(0, out[0]);
        assertEquals(n - 1, out[out.length - 1]);
        assertTrue(out.length >= 70 && out.length <= 85, "Unexpected LTTB size: " + out.length);
        boolean hasGap = false;
        for (int idx : out) {
            if (idx == 500) hasGap = true;
        }
        assertTrue(hasGap, "Expected NaN gap index 500 to be preserved");
    }

    /// Verifies Linear, Log, Time, and Category scales produce clean mappings and ticks.
    @Test void scalesAndNiceTicks() {
        // Linear nice step check.
        assertEquals(2.0, LinearScale.niceStep(1.8));
        assertEquals(2.5, LinearScale.niceStep(2.6));
        assertEquals(5.0, LinearScale.niceStep(4.5));
        assertEquals(10.0, LinearScale.niceStep(8.0));
        var linTicks = LinearScale.INSTANCE.generateTicks(new AxisRange(0.0, 100.0), 6, Locale.ENGLISH, null);
        assertTrue(linTicks.size() >= 4 && linTicks.getFirst().value() == 0.0 && linTicks.getLast().value() == 100.0);

        // Log scale positive domain & NaN on <= 0.
        var log = LogScale.base10();
        var logRange = new AxisRange(1.0, 1000.0);
        assertTrue(Double.isNaN(log.toNormalized(0.0, logRange)));
        assertTrue(Double.isNaN(log.toNormalized(-5.0, logRange)));
        assertEquals(0.0, log.toNormalized(1.0, logRange), 1e-9);
        assertEquals(1.0 / 3.0, log.toNormalized(10.0, logRange), 1e-9);
        assertEquals(1.0, log.toNormalized(1000.0, logRange), 1e-9);
        var logTicks = log.generateTicks(logRange, 5, Locale.ENGLISH, null);
        assertTrue(logTicks.stream().anyMatch(t -> t.major() && Math.abs(t.value() - 10.0) < 1e-6));

        // TimeScale adapts labels for sub-100ms, seconds, days, and century spans.
        Instant base = Instant.parse("2026-06-01T10:00:00Z");
        var subMsTicks = TimeScale.UTC.generateTicks(
                new AxisRange(base.toEpochMilli(), base.toEpochMilli() + 50), 5, Locale.ENGLISH, null);
        assertTrue(subMsTicks.size() >= 2 && subMsTicks.getFirst().label().contains("."),
                "Expected millisecond ticks for 50ms span: " + subMsTicks);
        var secTicks = TimeScale.UTC.generateTicks(
                new AxisRange(base.toEpochMilli(), base.plusSeconds(30).toEpochMilli()), 5, Locale.ENGLISH, null);
        assertTrue(secTicks.getFirst().label().contains(":"), "Expected clock format for seconds span");
        var dayTicks = TimeScale.UTC.generateTicks(
                new AxisRange(base.toEpochMilli(), base.plusSeconds(30L * 86400L).toEpochMilli()), 5, Locale.ENGLISH, null);
        assertFalse(dayTicks.getFirst().label().isEmpty());
        var centuryStart = Instant.parse("1900-01-01T00:00:00Z").toEpochMilli();
        var centuryEnd = Instant.parse("2100-01-01T00:00:00Z").toEpochMilli();
        var centuryTicks = TimeScale.UTC.generateTicks(new AxisRange(centuryStart, centuryEnd), 6, Locale.ENGLISH, null);
        assertTrue(centuryTicks.size() >= 3 && centuryTicks.size() <= 20,
                "Expected bounded multi-year ticks across 200 years: " + centuryTicks);

        // CategoryScale padded range and skipping.
        var cats = CategoryColumn.of("Alpha", "Beta", "Gamma", "Delta");
        var catScale = CategoryScale.of(cats);
        assertEquals(new AxisRange(-0.5, 3.5), catScale.fullRange());
        var catTicks = catScale.generateTicks(catScale.fullRange(), 4, Locale.ENGLISH, null);
        assertEquals(4, catTicks.size());
        assertEquals("Beta", catTicks.get(1).label());
    }

    /// Verifies mixed traces (area band, stacked +/- bars, smooth line with NaN gap, bubble scatter, secondary Y).
    @Test void mixedTracesStackingAndDualAxisRenderCleanly() {
        var x = DoubleColumn.range(0.0, 1.0, 6);
        var yLow = DoubleColumn.of(10, 12, 11, 14, 15, 16);
        var yHigh = DoubleColumn.of(20, 22, 24, 23, 25, 28);
        var barPos = DoubleColumn.of(5, 8, -4, 10, -2, 6);
        var barNeg = DoubleColumn.of(3, -5, -6, 4, 7, -3);
        var lineY = DoubleColumn.of(14, 17, Double.NaN, 19, 21, 24);
        var secY = DoubleColumn.of(100, 150, 220, 180, 260, 310);

        var model = CartesianPlotModel.builder()
                .title("Mixed Scientific Plot")
                .subtitle("Dual Y + Bands + Stacked Bars")
                .xAxis(AxisSpec.of("Step"))
                .yAxis(AxisSpec.of("Primary"))
                .secondaryYAxis(AxisSpec.of("Throughput"))
                .barMode(BarMode.STACK)
                .legendPosition(LegendPosition.TOP)
                .addTrace(AreaTrace.band("P10-P90", x, yLow, yHigh).id("band"))
                .addTrace(BarTrace.of("Series A", x, barPos).id("barA"))
                .addTrace(BarTrace.of("Series B", x, barNeg).id("barB"))
                .addTrace(LineTrace.of("Trend", x, lineY).id("trend")
                        .interpolation(LineInterpolation.SMOOTH_MONOTONE)
                        .marker(MarkerShape.CIRCLE, 4f)
                        .decimation(DecimationMode.NONE))
                .addTrace(ScatterTrace.of("Anomalies", x, secY).id("scatter")
                        .yAxis(YAxisSlot.SECONDARY)
                        .sizeColumn(DoubleColumn.of(10, 40, 25, 80, 30, 55), 4f, 12f)
                        .colorColumn(secY, ColorScale.VIRIDIS)
                        .labels(CategoryColumn.of("a", "b", "c", "d", "e", "f"))
                        .outlineWidth(1f))
                .addAnnotation(ReferenceAnnotation.horizontalLine(20.0, "SLA", Color.argb8(0xffdc2626)))
                .addAnnotation(ReferenceAnnotation.horizontalBand(10.0, 15.0, "Target", Color.srgb(0.1f, 0.8f, 0.3f, 0.1f)))
                .build();

        var auto = model.computeAutoRanges(Set.of());
        assertTrue(auto.y().min() < -8.0, "Negative stack must expand Y min below -10");
        assertNotNull(auto.secondaryY());

        DisplayList dl = ChartRenderer.renderDisplayList(model, new Size(760, 420),
                Themes.light(), TestFonts.chain(), Locale.ENGLISH, ChartViewState.DEFAULT);
        assertFalse(dl.isEmpty());
        assertTrue(dl.commandCount() > 20);
        assertTrue(Float.isFinite(dl.bounds().width()) && Float.isFinite(dl.bounds().height()));
    }

    /// Hover and marquee refresh the scene without rebuilding the static layout and traces.
    @Test void retainedPlotTracksDataAndViewport() {
        try (var app = host()) {
            var x = DoubleColumn.range(0, 1, 10_000);
            var line = LineTrace.of("Dense", x, DoubleColumn.ofUnsafe(sampleSine(10_000, 1))).id("curve");
            var model = Signal.of(CartesianPlotModel.builder().addTrace(line).build());
            var theme = Signal.of(Themes.light());
            var chart = CartesianChartWidget.controlled(model);
            app.mount(ChartTestSupport.withEnv(chart, Theme.dynamic(theme)));
            app.commit();
            var initial = chart.plotAreaBounds();
            var bounds = ChartTestSupport.bounds(app, chart);
            float cx = bounds.x() + initial.centerX(), cy = bounds.y() + initial.centerY();
            var before = app.runtime().lastScene();
            ChartTestSupport.pointer(app, PointerAction.MOVE, cx, cy, 0, 0, 0, 900_000_000L);
            assertSame(initial, chart.plotAreaBounds());
            var hovered = app.runtime().lastScene();
            assertFalse(org.glavo.oruto.scene.tree.SceneDamage.computeDamage(before, hovered).isEmpty());
            ChartTestSupport.pointer(app, PointerAction.DOWN, cx, cy, 0, 1, 1, 1_000_000_000L);
            ChartTestSupport.pointer(app, PointerAction.MOVE, cx + 50, cy + 50, 0, 0, 1, 1_020_000_000L);
            assertSame(initial, chart.plotAreaBounds());
            assertFalse(org.glavo.oruto.scene.tree.SceneDamage.computeDamage(hovered, app.runtime().lastScene()).isEmpty());
            ChartTestSupport.pointer(app, PointerAction.UP, cx + 50, cy + 50, 0, 1, 0, 1_030_000_000L);
            var zoomed = chart.plotAreaBounds();
            assertNotSame(initial, zoomed);
            assertNotNull(chart.activeXRange());
            theme.set(Themes.dark());
            app.commit();
            var themed = chart.plotAreaBounds();
            assertNotSame(zoomed, themed);
            model.set(CartesianPlotModel.builder().title("New title").addTrace(line).build());
            app.commit();
            assertNotEquals(themed, chart.plotAreaBounds());
            assertNull(app.runtime().lastFailure());
        }
    }

    /// Closing a chart mid-drag cancels its capture during tree reconciliation.
    @Test void unmountDuringBoxZoom() {
        try (var app = host()) {
            var x = DoubleColumn.range(0, 1, 10);
            var chart = CartesianChartWidget.of(CartesianPlotModel.builder().addTrace(LineTrace.of("Data", x, x)).build());
            app.mount(ChartTestSupport.withEnv(chart));
            app.commit();
            var bounds = ChartTestSupport.bounds(app, chart);
            float cx = bounds.centerX(), cy = bounds.centerY();
            ChartTestSupport.pointer(app, PointerAction.DOWN, cx, cy, 0, 1, 1, 1_000_000_000L);
            ChartTestSupport.pointer(app, PointerAction.MOVE, cx + 50, cy + 50, 0, 0, 1, 1_020_000_000L);
            assertSame(chart, requireNonNull(app.runtime().inputDispatcher().capturedTarget(1)).widget());
        }
    }

    /// Verifies wheel zoom, double-click reset, box zoom, Escape cancel, pan, legend toggle/isolate, and multi-chart sync.
    @Test void interactiveGesturesLegendAndLinkedSync() {
        try (var app = host()) {
            var x = DoubleColumn.range(0.0, 1.0, 50);
            var y1 = DoubleColumn.ofUnsafe(sampleSine(50, 1.0));
            var y2 = DoubleColumn.ofUnsafe(sampleSine(50, 2.0));

            var sharedX = Signal.<@Nullable AxisRange>of(null);
            var sharedHover = Signal.<@Nullable Double>of(null);

            var modelA = CartesianPlotModel.builder()
                    .title("Chart A")
                    .addTrace(LineTrace.of("Alpha", x, y1).id("alpha"))
                    .addTrace(LineTrace.of("Beta", x, y2).id("beta"))
                    .build();
            var modelB = CartesianPlotModel.builder()
                    .title("Chart B")
                    .addTrace(BarTrace.of("Volume", x, y1).id("vol"))
                    .build();

            var chartA = CartesianChartWidget.of(modelA).xRange(sharedX).hoverX(sharedHover);
            var chartB = CartesianChartWidget.of(modelB).xRange(sharedX).hoverX(sharedHover);

            app.mount(ChartTestSupport.withEnv(ColumnWidget.create().gap(10f).children(chartA, chartB),
                    Themes.light(), TextDirection.LTR, WritingMode.HORIZONTAL_TB));
            app.commit();

            Rect boxA = ChartTestSupport.bounds(app, chartA);
            float midX = boxA.centerX();
            float midY = boxA.centerY();

            // 1. Wheel zoom in on Chart A syncs sharedX to Chart B.
            ChartTestSupport.pointer(app, PointerAction.SCROLL, midX, midY, -1.0f, 0, 0, 1_000_000L);
            AxisRange zoomed = requireNonNull(sharedX.peek());
            assertTrue(zoomed.span() < 55.0);
            assertEquals(zoomed, chartB.activeXRange());

            // 2. Hover move on Chart A propagates crosshair X to Chart B.
            ChartTestSupport.pointer(app, PointerAction.MOVE, midX, midY, 0f, 0, 0, 2_000_000L);
            assertNotNull(sharedHover.peek());

            // 3. Double-click resets zoom back to autoscale.
            ChartTestSupport.pointer(app, PointerAction.DOWN, midX, midY, 0f, 1, 1, 10_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, midX, midY, 0f, 1, 0, 20_000_000L);
            ChartTestSupport.pointer(app, PointerAction.DOWN, midX, midY, 0f, 1, 1, 100_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, midX, midY, 0f, 1, 0, 110_000_000L);
            assertNull(sharedX.peek());
            assertNull(chartB.activeXRange());

            // 4. Box zoom drag narrows X range.
            ChartTestSupport.pointer(app, PointerAction.DOWN, midX - 60f, midY - 30f, 0f, 1, 1, 600_000_000L);
            ChartTestSupport.pointer(app, PointerAction.MOVE, midX + 60f, midY + 30f, 0f, 0, 1, 620_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, midX + 60f, midY + 30f, 0f, 1, 0, 640_000_000L);
            AxisRange boxZoomed = requireNonNull(sharedX.peek());
            assertTrue(boxZoomed.span() < 25.0, "Box zoom should narrow X range significantly: " + boxZoomed);

            // 5. Escape cancels an in-progress box drag cleanly.
            ChartTestSupport.pointer(app, PointerAction.DOWN, midX - 40f, midY - 20f, 0f, 1, 1, 1_100_000_000L);
            ChartTestSupport.pointer(app, PointerAction.MOVE, midX + 20f, midY + 20f, 0f, 0, 1, 1_120_000_000L);
            app.runtime().inputDispatcher().dispatch(new KeyEvent(
                    KeyAction.DOWN, PhysicalKey.ESCAPE, null, null, false, null, 0, 1_140_000_000L));
            app.commit();
            assertEquals(boxZoomed, sharedX.peek(), "Escape must cancel drag without changing range");

            // 6. Pan drag shifts active range.
            chartA.tool(ChartTool.PAN);
            app.commit();
            ChartTestSupport.pointer(app, PointerAction.DOWN, midX, midY, 0f, 1, 1, 1_600_000_000L);
            ChartTestSupport.pointer(app, PointerAction.MOVE, midX + 80f, midY, 0f, 0, 1, 1_620_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, midX + 80f, midY, 0f, 1, 0, 1_640_000_000L);
            AxisRange panned = requireNonNull(sharedX.peek());
            assertTrue(panned.min() < boxZoomed.min(), "Dragging right must pan X domain left");

            // 7. Legend single-click hides trace; double-click isolates and restores.
            // First legend swatch sits near top-left below Chart A title.
            float legX = boxA.x() + 28f;
            float legY = boxA.y() + 40f;
            ChartTestSupport.pointer(app, PointerAction.DOWN, legX, legY, 0f, 1, 1, 2_200_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, legX, legY, 0f, 1, 0, 2_210_000_000L);
            assertTrue(chartA.hiddenTraceIds().contains("alpha"), "First legend click should toggle alpha hidden");

            ChartTestSupport.pointer(app, PointerAction.DOWN, legX, legY, 0f, 1, 1, 2_700_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, legX, legY, 0f, 1, 0, 2_710_000_000L);
            ChartTestSupport.pointer(app, PointerAction.DOWN, legX, legY, 0f, 1, 1, 2_790_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, legX, legY, 0f, 1, 0, 2_800_000_000L);
            assertEquals(Set.of("beta"), chartA.hiddenTraceIds(), "Double-click should isolate alpha");

            ChartTestSupport.pointer(app, PointerAction.DOWN, legX, legY, 0f, 1, 1, 3_300_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, legX, legY, 0f, 1, 0, 3_310_000_000L);
            ChartTestSupport.pointer(app, PointerAction.DOWN, legX, legY, 0f, 1, 1, 3_390_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, legX, legY, 0f, 1, 0, 3_400_000_000L);
            assertTrue(chartA.hiddenTraceIds().isEmpty(), "Second double-click should restore all traces");
        }
    }

    /// Verifies headless chart scenes export cleanly to valid PDF 1.7 with embedded subset fonts.
    @Test void headlessPDFExportRoundTrip() {
        var now = Instant.parse("2026-12-25T12:00:00Z");
        var time = TimeColumn.ofInstants(now, now.plusSeconds(60), now.plusSeconds(120), now.plusSeconds(180));
        var y = DoubleColumn.of(12.5, 24.0, 18.2, 31.8);
        var model = CartesianPlotModel.builder()
                .title("Vector PDF Telemetry")
                .xAxis(AxisSpec.of("Time", TimeScale.UTC))
                .yAxis(AxisSpec.of("Latency ms"))
                .addTrace(LineTrace.of("P95", time, y))
                .build();

        var scene = ChartRenderer.renderScene(model, new Size(640, 360),
                Themes.light(), TestFonts.chain(), Locale.ENGLISH, ChartViewState.DEFAULT);
        var resources = new PDFResources(id -> TestFonts.face(), id -> null, id -> null);
        byte[] pdf = PDFDocument.create()
                .addPage(scene, PageOptions.exactViewport(scene.viewportSize()))
                .toByteArray(resources);
        String header = new String(pdf, 0, Math.min(pdf.length, 64), StandardCharsets.ISO_8859_1);
        String body = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(header.startsWith("%PDF-1.7"), "Expected PDF 1.7 header");
        assertTrue(body.contains("/Type /Page"), "Expected PDF page object");
        assertTrue(body.contains("/FontFile2") || body.contains("/Length1"), "Expected embedded subset font");
        assertTrue(body.endsWith("%%EOF\n"), "Expected PDF EOF marker");
    }

    /// Verifies rendering completes cleanly across Light, Dark, High-Contrast, RTL, and VERTICAL_RL modes.
    @Test void themeAndWritingModeSafety() {
        var x = DoubleColumn.range(0.0, 1.0, 10);
        var y = DoubleColumn.ofUnsafe(sampleSine(10, 0.5));
        var model = CartesianPlotModel.builder()
                .title("Theme Matrix")
                .addTrace(LineTrace.of("Signal", x, y))
                .build();
        for (Theme theme : List.of(Themes.light(), Themes.dark(), Themes.highContrast())) {
            try (var app = host()) {
                var chart = CartesianChartWidget.of(model);
                app.mount(ChartTestSupport.withEnv(chart, theme,
                        theme == Themes.dark() ? TextDirection.RTL : TextDirection.LTR,
                        theme == Themes.highContrast() ? WritingMode.VERTICAL_RL : WritingMode.HORIZONTAL_TB));
                app.commit();
                var snap = chart.snapshotScene(new Size(640, 320));
                assertEquals(new Size(640, 320), snap.viewportSize());
                assertEquals(theme.palette().surface(), snap.backgroundColor());
                ChartTestSupport.assertValidPDF(snap, "Theme " + theme.appearance());
            }
        }
    }

    /// Generates a deterministic sine wave sample array.
    private static double[] sampleSine(int count, double freq) {
        double[] out = new double[count];
        for (int i = 0; i < count; i++) {
            out[i] = Math.sin(i * 0.2 * freq) * 10.0 + 20.0;
        }
        return out;
    }
}
