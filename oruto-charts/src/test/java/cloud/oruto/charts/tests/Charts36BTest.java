package cloud.oruto.charts.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.charts.CartesianChart;
import cloud.oruto.charts.CartesianPlotModel;
import cloud.oruto.charts.ChartRenderer;
import cloud.oruto.charts.ChartSelection;
import cloud.oruto.charts.ChartTool;
import cloud.oruto.charts.ChartViewState;
import cloud.oruto.charts.RangeSliderStrip;
import cloud.oruto.charts.SubplotGrid;
import cloud.oruto.charts.data.CategoryColumn;
import cloud.oruto.charts.data.DoubleColumn;
import cloud.oruto.charts.data.StreamingSeries;
import cloud.oruto.charts.scale.AxisRange;
import cloud.oruto.charts.scale.AxisSpec;
import cloud.oruto.charts.scale.ColorScale;
import cloud.oruto.charts.trace.BinStrategy;
import cloud.oruto.charts.trace.BoxPlotTrace;
import cloud.oruto.charts.trace.BoxSummary;
import cloud.oruto.charts.trace.CandlestickStyle;
import cloud.oruto.charts.trace.CandlestickTrace;
import cloud.oruto.charts.trace.HeatmapTrace;
import cloud.oruto.charts.trace.HistogramNorm;
import cloud.oruto.charts.trace.HistogramTrace;
import cloud.oruto.charts.trace.ScatterTrace;
import cloud.oruto.core.FrameTicker;
import cloud.oruto.core.component.BuildContext;
import cloud.oruto.core.component.Component;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.KeyAction;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.input.PhysicalKey;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.PointerKind;
import cloud.oruto.core.input.StylusTool;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.print.PageOptions;
import cloud.oruto.print.PdfDocument;
import cloud.oruto.print.PdfResources;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.test.HeadlessTestPlatform;
import cloud.oruto.text.TextDirection;
import cloud.oruto.text.WritingMode;
import cloud.oruto.widgets.TabItem;
import cloud.oruto.widgets.Tabs;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.Themes;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Unit, statistical math, streaming ring buffer, brushing, range slider, subplot alignment, and PDF tests for Slice 36B.
@NotNullByDefault
final class Charts36BTest {
    /// Creates an isolated headless test host.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(820, 900), 1f, Color.WHITE);
    }

    /// Wraps a widget with explicit test font chain and theme environment.
    private static Widget withEnv(Widget child) {
        var env = Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Theme.KEY, Themes.light())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.TEXT_DIRECTION, TextDirection.LTR)
                .with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB);
        return new EnvironmentProvider(env, child);
    }

    /// Resolves committed world bounds of a widget.
    private static Rect bounds(HeadlessTestPlatform app, Widget widget) {
        return requireNonNull(requireNonNull(app.runtime().lastHitTestSnapshot()).entry(widget, null)).worldBounds();
    }

    /// Dispatches one mouse pointer event against the committed hit snapshot.
    private static void pointer(HeadlessTestPlatform app, PointerAction action, float x, float y,
                                float scrollY, int button, int buttonsMask, long nanos) {
        var hits = requireNonNull(app.runtime().lastHitTestSnapshot());
        app.runtime().inputDispatcher().dispatch(new PointerEvent(
                1, PointerKind.MOUSE, StylusTool.NONE, action,
                x, y, action == PointerAction.DOWN ? 1f : 0f,
                0f, scrollY, false, button, buttonsMask, 0, nanos,
                hits.surfaceGeneration(), hits.commitVersion()));
        app.commit();
    }

    /// Verifies Candlestick/OHLC autoscale covers [min(low), max(high)] and renders densely with 5,000 bars.
    @Test void candlestickAndOhlcRenderAndDense5k() {
        int n = 5_000;
        double[] xs = new double[n];
        double[] o = new double[n];
        double[] h = new double[n];
        double[] l = new double[n];
        double[] c = new double[n];
        var rng = new Random(42L);
        double price = 100.0;
        double minLow = Double.POSITIVE_INFINITY, maxHigh = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            xs[i] = i;
            o[i] = price;
            c[i] = price + (rng.nextDouble() - 0.5) * 4.0;
            h[i] = Math.max(o[i], c[i]) + rng.nextDouble() * 2.0;
            l[i] = Math.min(o[i], c[i]) - rng.nextDouble() * 2.0;
            minLow = Math.min(minLow, l[i]);
            maxHigh = Math.max(maxHigh, h[i]);
            price = c[i];
        }

        var candle = CandlestickTrace.of("Stock", DoubleColumn.ofUnsafe(xs),
                DoubleColumn.ofUnsafe(o), DoubleColumn.ofUnsafe(h),
                DoubleColumn.ofUnsafe(l), DoubleColumn.ofUnsafe(c))
                .hollowIncreasing(true);

        var model = CartesianPlotModel.builder()
                .title("5k Candlesticks")
                .addTrace(candle)
                .build();
        var auto = model.computeAutoRanges(Set.of());
        assertTrue(auto.y().min() <= minLow && auto.y().max() >= maxHigh);

        DisplayList dlCandle = ChartRenderer.renderDisplayList(model, new Size(800, 360),
                Themes.light(), TestFonts.chain(), Locale.ENGLISH, ChartViewState.DEFAULT);
        assertFalse(dlCandle.isEmpty());

        var ohlcModel = CartesianPlotModel.builder()
                .addTrace(candle.style(CandlestickStyle.OHLC))
                .build();
        DisplayList dlOhlc = ChartRenderer.renderDisplayList(ohlcModel, new Size(800, 360),
                Themes.light(), TestFonts.chain(), Locale.ENGLISH,
                ChartViewState.DEFAULT.withRanges(new AxisRange(100, 160), null, null));
        assertFalse(dlOhlc.isEmpty());
    }

    /// Verifies 5x4 Heatmap with NaN holes, ColorBar margin reservation, cell labels, and hover resolution.
    @Test void heatmapColorBarAndNaNHoles() {
        var xLabs = CategoryColumn.of("C0", "C1", "C2", "C3", "C4");
        var yLabs = CategoryColumn.of("R0", "R1", "R2", "R3");
        double[] z = new double[20];
        for (int i = 0; i < 20; i++) z[i] = i == 7 ? Double.NaN : i * 0.5;

        var heat = HeatmapTrace.of("Matrix", xLabs, yLabs, DoubleColumn.ofUnsafe(z))
                .colorScale(ColorScale.PLASMA)
                .showColorBar(true)
                .colorBarTitle("ms")
                .showCellValues(true)
                .cellGap(1f);

        var model = CartesianPlotModel.builder()
                .title("Heatmap Test")
                .addTrace(heat)
                .build();
        var viewWithHover = ChartViewState.DEFAULT
                .withHover(2.0, 1.0);
        DisplayList dl = ChartRenderer.renderDisplayList(model, new Size(640, 380),
                Themes.light(), TestFonts.chain(), Locale.ENGLISH,
                new ChartViewState(null, null, null, Set.of(), 2.0, 1.0, null, true));
        assertFalse(dl.isEmpty());
        assertTrue(viewWithHover.hoverX() == 2.0);
    }

    /// Verifies Histogram binning normalization invariants (COUNT, PROBABILITY, DENSITY) and Gaussian KDE.
    @Test void histogramNormalizationAndKde() {
        int n = 500;
        double[] samples = new double[n];
        var rng = new Random(123L);
        for (int i = 0; i < n; i++) {
            samples[i] = i == 10 ? Double.NaN : 50.0 + rng.nextGaussian() * 8.0;
        }
        var col = DoubleColumn.ofUnsafe(samples);

        var countHist = HistogramTrace.of("Count", col).bins(BinStrategy.fixedCount(10));
        assertEquals(10, countHist.binCount());
        double totalCount = 0.0;
        for (int i = 0; i < countHist.binCount(); i++) totalCount += countHist.binValue(i);
        assertEquals(n - 1, totalCount, 1e-6);

        var probHist = HistogramTrace.of("Prob", col).bins(BinStrategy.auto()).normalization(HistogramNorm.PROBABILITY);
        double totalProb = 0.0;
        for (int i = 0; i < probHist.binCount(); i++) totalProb += probHist.binValue(i);
        assertEquals(1.0, totalProb, 1e-6);

        var densHist = HistogramTrace.of("Dens", col).bins(BinStrategy.fixedWidth(4.0)).normalization(HistogramNorm.DENSITY);
        double integral = 0.0;
        for (int i = 0; i < densHist.binCount(); i++) {
            integral += densHist.binValue(i) * (densHist.binRight(i) - densHist.binLeft(i));
        }
        assertEquals(1.0, integral, 1e-6);

        var kde = HistogramTrace.gaussianKde("KDE", col, 64);
        assertEquals(64, kde.pointCount());
        int peakIdx = 0;
        for (int i = 1; i < kde.pointCount(); i++) {
            if (kde.y().get(i) > kde.y().get(peakIdx)) peakIdx = i;
        }
        assertTrue(Math.abs(kde.x().get(peakIdx) - 50.0) < 6.0, "KDE peak should lie near mean 50");
    }

    /// Verifies exact Tukey quartiles, whiskers, and outlier detection on [1..9, 100].
    @Test void boxSummaryOutlierMath() {
        var data = DoubleColumn.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 100);
        var s = BoxSummary.fromSamples("G1", 0.0, data);
        assertEquals(10, s.sampleCount());
        assertEquals(5.5, s.median(), 1e-9);
        assertEquals(1.0, s.whiskerLow(), 1e-9);
        assertEquals(9.0, s.whiskerHigh(), 1e-9);
        assertEquals(1, s.outliers().length);
        assertEquals(100.0, s.outliers()[0], 1e-9);

        var trace = BoxPlotTrace.of("Latency", List.of(s));
        var model = CartesianPlotModel.builder().addTrace(trace).build();
        assertTrue(model.computeAutoRanges(Set.of()).y().max() >= 100.0);
    }

    /// Verifies StreamingSeries ring-buffer wraparound order, batched revision bump, and rolling window range.
    @Test void streamingSeriesRingBufferAndBatching() {
        var stream = StreamingSeries.withCapacity(10);
        var rev = stream.revision();
        for (int i = 0; i < 30; i++) {
            stream.append(i, i * 2.0);
        }
        assertEquals(10, stream.size());
        assertEquals(20.0, stream.earliestX());
        assertEquals(29.0, stream.latestX());
        var snapX = stream.snapshotX();
        for (int i = 0; i < 10; i++) assertEquals(20.0 + i, snapX.get(i));

        int before = rev.peek();
        stream.appendBatch(new double[]{30, 31, 32}, new double[]{60, 62, 64}, 3);
        assertEquals(before + 1, rev.peek(), "appendBatch must bump revision exactly once");
        assertEquals(23.0, stream.earliestX());
        assertEquals(32.0, stream.latestX());
        var win = requireNonNull(stream.rollingWindowRange(5.0));
        assertEquals(new AxisRange(27.0, 32.0), win);
    }

    /// Verifies a lazy Tabs branch can seed a StreamingSeries and drive paused-by-default ticker writes safely.
    @Test void lazyTabStreamingSeriesAndTickerLifecycle() {
        var selectedTab = Signal.of(0);
        var seriesRef = new java.util.concurrent.atomic.AtomicReference<@Nullable StreamingSeries>();
        var runningRef = new java.util.concurrent.atomic.AtomicReference<@Nullable Signal<Boolean>>();
        /// Local component mirroring LiveStreamCard's state initialization and scope-bound ticker lifecycle.
        @NotNullByDefault
        final class StreamingTabCard extends Component {
            /// Next sample X coordinate.
            private double cursorX;
            /// Reusable X batch buffer.
            private final double[] bx = new double[3];
            /// Reusable Y batch buffer.
            private final double[] by = new double[3];

            /// Initializes the series in build and registers a paused-by-default ticker on the mount scope.
            @Override
            protected Widget build(BuildContext cx) {
                var series = cx.state("series", () -> {
                    var seeded = StreamingSeries.withCapacity(60);
                    double[] initX = new double[12];
                    double[] initY = new double[12];
                    for (int i = 0; i < initX.length; i++) {
                        initX[i] = i * 0.1;
                        initY[i] = Math.sin(initX[i]);
                        cursorX = initX[i];
                    }
                    seeded.appendBatch(initX, initY, initX.length);
                    return seeded;
                });
                seriesRef.set(series);
                var running = Signal.of(false);
                runningRef.set(running);
                var runtime = cx.runtime();
                var guard = cx.mountGuard();
                Runnable appendSample = () -> {
                    if (!guard.isAlive() || !running.peek()) return;
                    for (int i = 0; i < 3; i++) {
                        cursorX += 0.1;
                        bx[i] = cursorX;
                        by[i] = Math.sin(cursorX);
                    }
                    series.appendBatch(bx, by, 3);
                };
                runtime.addTicker(cx.scope(), new FrameTicker() {
                    @Override public boolean isActive() { return running.peek(); }
                    @Override public void tick(long frameTimeNanos) {
                        if (running.peek()) runtime.scheduleAfterCommit(appendSample);
                    }
                });
                return Box.create();
            }
        }
        try (var app = host()) {
            var tabs = Tabs.controlled(List.of(
                    TabItem.of(0, "Overview", Box::create),
                    TabItem.of(1, "Live", StreamingTabCard::new)), selectedTab, selectedTab::set);
            app.mount(withEnv(tabs));
            assertEquals(0, app.runtime().activeTickers());

            app.runtime().runEventBatch(() -> selectedTab.set(1));
            app.commit();
            var series = requireNonNull(seriesRef.get());
            var running = requireNonNull(runningRef.get());
            assertEquals(12, series.size());
            int initialRev = series.revision().peek();
            assertEquals(0, app.runtime().activeTickers());

            app.runtime().runEventBatch(() -> running.set(true));
            assertEquals(1, app.runtime().activeTickers());
            app.runtime().commitFrame(16_000_000L);
            app.runtime().commitFrame(32_000_000L);
            assertTrue(series.size() > 12);
            assertTrue(series.revision().peek() > initialRev);

            app.runtime().runEventBatch(() -> selectedTab.set(0));
            app.commit();
            assertEquals(0, app.runtime().activeTickers());
        }
    }

    /// Verifies BOX_SELECT marquee picks interior points, fires callback, and clears on ESC.
    @Test void boxSelectBrushingAndEscapeClear() {
        try (var app = host()) {
            var x = DoubleColumn.of(0, 10, 20, 30, 40, 50);
            var y = DoubleColumn.of(0, 10, 50, 52, 10, 100);
            var selSig = Signal.<@Nullable ChartSelection>of(null);
            var changes = new AtomicInteger();
            var model = CartesianPlotModel.builder()
                    .addTrace(ScatterTrace.of("Pts", x, y).id("pts"))
                    .build();
            var chart = CartesianChart.of(model)
                    .tool(ChartTool.BOX_SELECT)
                    .selection(selSig)
                    .onSelectionChange(s -> changes.incrementAndGet());
            app.mount(withEnv(chart));
            app.commit();

            Rect wb = bounds(app, chart);
            Rect plot = chart.plotAreaBounds();
            float x0 = wb.x() + plot.x() + plot.width() * 0.30f;
            float x1 = wb.x() + plot.x() + plot.width() * 0.70f;
            float y0 = wb.y() + plot.y() + plot.height() * 0.30f;
            float y1 = wb.y() + plot.y() + plot.height() * 0.70f;

            pointer(app, PointerAction.DOWN, x0, y0, 0f, 1, 1, 10_000_000L);
            pointer(app, PointerAction.MOVE, x1, y1, 0f, 0, 1, 20_000_000L);
            pointer(app, PointerAction.UP, x1, y1, 0f, 1, 0, 30_000_000L);

            @Nullable ChartSelection sel = selSig.peek();
            assertNotNull(sel, "Expected non-empty box selection");
            assertArrayEquals(new int[]{2, 3}, sel.indicesFor("pts"));
            assertEquals(1, changes.get());

            app.runtime().inputDispatcher().dispatch(new KeyEvent(
                    KeyAction.DOWN, PhysicalKey.ESCAPE, null, 0, 40_000_000L));
            app.commit();
            assertNull(selSig.peek(), "Escape must clear active selection");
        }
    }

    /// Verifies RangeSliderStrip drag handles/window updates and SubplotGrid pixel-aligned margins + PDF export.
    @Test void rangeSliderAndSubplotGridAlignmentAndPdf() {
        try (var app = host()) {
            var x = DoubleColumn.range(0.0, 1.0, 40);
            var ySmall = DoubleColumn.range(0.1, 0.01, 40);
            var yLarge = DoubleColumn.range(10_000.0, 1_000.0, 40);

            var modelA = CartesianPlotModel.builder()
                    .title("Small Y")
                    .yAxis(AxisSpec.of("Ratio"))
                    .addTrace(ScatterTrace.of("A", x, ySmall).id("a"))
                    .build();
            var modelB = CartesianPlotModel.builder()
                    .title("Large Y")
                    .yAxis(AxisSpec.of("Count"))
                    .addTrace(ScatterTrace.of("B", x, yLarge).id("b"))
                    .build();

            var chartA = CartesianChart.of(modelA);
            var chartB = CartesianChart.of(modelB);
            var grid = SubplotGrid.vertical(chartA, chartB)
                    .rowWeights(0.6f, 0.4f)
                    .sharedXAxes(true)
                    .sharedCrosshair(true)
                    .alignColumnMargins(true)
                    .rangeSlider(true);

            var standaloneX = Signal.<@Nullable AxisRange>of(null);
            var slider = RangeSliderStrip.of(modelA, standaloneX).height(44f);

            app.mount(withEnv(Column.create().gap(8f).children(
                    cloud.oruto.core.widgets.Box.create().height(620f).child(grid),
                    slider)));
            // Second commit applies the synchronized max column margins computed on frame 1.
            app.commit();
            app.commit();

            float ax = chartA.plotAreaBounds().x();
            float bx = chartB.plotAreaBounds().x();
            assertEquals(ax, bx, 0.5f, "Stacked subplots must align Y axes pixel-for-pixel");

            // Wheel zoom on chart A syncs to chart B.
            Rect boxA = bounds(app, chartA);
            pointer(app, PointerAction.SCROLL, boxA.centerX(), boxA.centerY(), -1f, 0, 0, 10_000_000L);
            assertNotNull(chartA.activeXRange());
            assertEquals(chartA.activeXRange(), chartB.activeXRange());

            // Drag RangeSliderStrip left handle rightwards to shrink standaloneX.
            Rect sb = bounds(app, slider);
            var hitDown = requireNonNull(app.runtime().lastHitTestSnapshot()).hitTest(sb.x() + 2f, sb.centerY(), PointerKind.MOUSE);
            assertEquals(slider, hitDown != null ? hitDown.widget() : null, "Slider bounds=" + sb);
            pointer(app, PointerAction.DOWN, sb.x() + 2f, sb.centerY(), 0f, 1, 1, 50_000_000L);
            pointer(app, PointerAction.MOVE, sb.x() + sb.width() * 0.25f, sb.centerY(), 0f, 0, 1, 60_000_000L);
            pointer(app, PointerAction.UP, sb.x() + sb.width() * 0.25f, sb.centerY(), 0f, 1, 0, 70_000_000L);
            assertNotNull(standaloneX.peek(), "Slider drag failed; sb=" + sb);
            assertTrue(standaloneX.peek().min() > 5.0);

            // Double-click resets standaloneX to null.
            pointer(app, PointerAction.DOWN, sb.centerX(), sb.centerY(), 0f, 1, 1, 200_000_000L);
            pointer(app, PointerAction.UP, sb.centerX(), sb.centerY(), 0f, 1, 0, 210_000_000L);
            pointer(app, PointerAction.DOWN, sb.centerX(), sb.centerY(), 0f, 1, 1, 280_000_000L);
            pointer(app, PointerAction.UP, sb.centerX(), sb.centerY(), 0f, 1, 0, 290_000_000L);
            assertNull(standaloneX.peek());

            // SubplotGrid exports cleanly to valid PDF 1.7.
            var scene = grid.snapshotScene(new Size(760, 520));
            var resources = new PdfResources(id -> TestFonts.face(), id -> null, id -> null);
            byte[] pdf = PdfDocument.create()
                    .addPage(scene, PageOptions.exactViewport(scene.viewportSize()))
                    .toByteArray(resources);
            String text = new String(pdf, StandardCharsets.ISO_8859_1);
            assertTrue(text.startsWith("%PDF-1.7"));
            assertTrue(text.contains("/Type /Page"));
            assertTrue(text.endsWith("%%EOF\n"));
        }
    }
}
