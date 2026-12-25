package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.charts.CartesianChart;
import cloud.oruto.charts.CartesianPlotModel;
import cloud.oruto.charts.ChartRenderStats;
import cloud.oruto.charts.ChartSelection;
import cloud.oruto.charts.ChartTool;
import cloud.oruto.charts.LegendPosition;
import cloud.oruto.charts.SubplotGrid;
import cloud.oruto.charts.data.CategoryColumn;
import cloud.oruto.charts.data.DecimationMode;
import cloud.oruto.charts.data.DoubleColumn;
import cloud.oruto.charts.data.StreamingSeries;
import cloud.oruto.charts.data.TimeColumn;
import cloud.oruto.charts.scale.AxisRange;
import cloud.oruto.charts.scale.AxisSpec;
import cloud.oruto.charts.scale.CategoryScale;
import cloud.oruto.charts.scale.ChartPalette;
import cloud.oruto.charts.scale.ColorScale;
import cloud.oruto.charts.scale.LinearScale;
import cloud.oruto.charts.scale.LogScale;
import cloud.oruto.charts.scale.TimeScale;
import cloud.oruto.charts.scale.YAxisSlot;
import cloud.oruto.charts.trace.AreaTrace;
import cloud.oruto.charts.trace.BarMode;
import cloud.oruto.charts.trace.BarTrace;
import cloud.oruto.charts.trace.BinStrategy;
import cloud.oruto.charts.trace.BoxPlotTrace;
import cloud.oruto.charts.trace.CandlestickStyle;
import cloud.oruto.charts.trace.CandlestickTrace;
import cloud.oruto.charts.trace.HeatmapTrace;
import cloud.oruto.charts.trace.HistogramNorm;
import cloud.oruto.charts.trace.HistogramTrace;
import cloud.oruto.charts.trace.LineInterpolation;
import cloud.oruto.charts.trace.LineTrace;
import cloud.oruto.charts.trace.MarkerShape;
import cloud.oruto.charts.trace.ReferenceAnnotation;
import cloud.oruto.charts.trace.ScatterTrace;
import cloud.oruto.core.FrameTicker;
import cloud.oruto.core.component.BuildContext;
import cloud.oruto.core.component.Component;
import cloud.oruto.core.component.Switch;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.SegmentOption;
import cloud.oruto.widgets.SegmentedControl;
import cloud.oruto.widgets.TabItem;
import cloud.oruto.widgets.Tabs;
import cloud.oruto.widgets.ToggleSwitch;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Four-tab interactive charts showcase covering Slice 36A and 36B:
/// Telemetry/Linked/Bubble, Financial Subplots/RangeSlider, Statistics/Heatmap, and Streaming/Box Select.
@NotNullByDefault
final class ChartsPage {
    /// Sample count for the dense telemetry waveform.
    private static final int DENSE_COUNT = 100_000;
    /// Sample count for the raw comparison waveform.
    private static final int RAW_COUNT = 10_000;

    /// Lazily cached deterministic datasets.
    private static @Nullable TelemetryData telemetryCache;
    private static @Nullable LinkedData linkedCache;
    private static @Nullable BubbleData bubbleCache;
    private static @Nullable FinanceData financeCache;
    private static @Nullable StatsData statsCache;
    private static @Nullable BrushData brushCache;

    /// Utility container only.
    private ChartsPage() {}

    /// Builds the four-tab Charts gallery room.
    static Widget build(GalleryState state, Consumer<Scene> exportChartPdf) {
        var m = state.messages();
        var tabs = Tabs.of(List.of(
                TabItem.of(0, m.chTabTelemetry(), () -> telemetryTab(m, exportChartPdf)),
                TabItem.of(1, m.chTabFinance(), () -> financeTab(m, exportChartPdf)),
                TabItem.of(2, m.chTabStats(), () -> statsTab(m, exportChartPdf)),
                TabItem.of(3, m.chTabLive(), () -> liveTab(m, exportChartPdf))), 0);

        return Column.create().gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.pageHeader(m.chTitle(), m.chSubtitle(),
                        GalleryComponents.badge(m::chEyebrow, GalleryComponents.Tone.ACCENT)),
                tabs);
    }

    // -------------------------------------------------------------------------
    // Tab 0 — Telemetry, Linked Sync & Bubble Scatter (Slice 36A)
    // -------------------------------------------------------------------------

    /// Builds Tab 0 with 100k-point telemetry, linked multi-chart sync, and bubble scatter.
    private static Widget telemetryTab(StudioMessages m, Consumer<Scene> exportChartPdf) {
        return Column.create().gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                buildTelemetryCard(m, telemetry(), exportChartPdf),
                buildLinkedSyncCard(m, linked(), exportChartPdf),
                buildBubbleScatterCard(m, bubbles(), exportChartPdf));
    }

    /// 100k-point telemetry waveform with envelope band, anomalies, secondary Y, SLA line, and PDF export.
    private static Widget buildTelemetryCard(StudioMessages m, TelemetryData d, Consumer<Scene> exportChartPdf) {
        var mode = Signal.of(DecimationMode.AUTO);
        var stats = Signal.of(ChartRenderStats.EMPTY);

        var model = Signal.computed(() -> {
            var activeMode = mode.get();
            boolean raw10k = activeMode == DecimationMode.NONE;
            return CartesianPlotModel.builder()
                    .title(m.chTelemetryTitle())
                    .subtitle(m.chTelemetryHint())
                    .palette(ChartPalette.OKABE_ITO)
                    .xAxis(AxisSpec.of(m.chAxisSample()))
                    .yAxis(AxisSpec.of(m.chAxisLatency()))
                    .secondaryYAxis(AxisSpec.of(m.chAxisThroughput()).showGridLines(false))
                    .legendPosition(LegendPosition.TOP)
                    .addTrace(AreaTrace.band("P10-P90", d.bandX, d.bandLow, d.bandHigh)
                            .id("band").fillAlpha(0.18f).color(Color.argb8(0xff0284c7)))
                    .addTrace(LineTrace.of(raw10k ? "Latency (10k)" : "Latency (100k)",
                                    raw10k ? d.rawX : d.x, raw10k ? d.rawY : d.y)
                            .id("latency").lineWidth(1.5f).decimation(activeMode)
                            .color(Color.argb8(0xff2563eb)))
                    .addTrace(LineTrace.of("Throughput", d.secX, d.secY)
                            .id("throughput").yAxis(YAxisSlot.SECONDARY)
                            .interpolation(LineInterpolation.SMOOTH_MONOTONE)
                            .lineWidth(2f).color(Color.argb8(0xff10b981)))
                    .addTrace(ScatterTrace.of("Anomalies", d.anomX, d.anomY)
                            .id("anomalies").markerShape(MarkerShape.DIAMOND).markerSize(8f)
                            .outlineWidth(1.2f).color(Color.argb8(0xffdc2626)))
                    .addAnnotation(ReferenceAnnotation.horizontalLine(78.0, "SLA 78 ms", Color.argb8(0xffdc2626)))
                    .build();
        });

        var chart = CartesianChart.controlled(model).onStats(stats::set).onExportPdf(exportChartPdf);
        var decimationControl = SegmentedControl.controlled(List.of(
                SegmentOption.of(DecimationMode.AUTO, m.chModeAuto()),
                SegmentOption.of(DecimationMode.LTTB, m.chModeLttb()),
                SegmentOption.of(DecimationMode.NONE, m.chModeRaw())),
                mode, mode::set).size(ControlSize.S);
        var statsBadge = GalleryComponents.badge(() -> {
            var s = stats.get();
            return String.format(Locale.ROOT, "%,d pts -> %,d vtx", s.totalDataPoints(), s.renderedVertices());
        }, GalleryComponents.Tone.INFORMATIVE);

        var header = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(GalleryComponents.text(m.chTelemetryTitle(), 15f, 600, false)),
                statsBadge, decimationControl);
        return GalleryComponents.surfaceCard(Column.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, Box.create().height(340f).child(chart)));
    }

    /// Linked time-series latency trend + grouped/stacked bar request volume sharing zoom and crosshair.
    private static Widget buildLinkedSyncCard(StudioMessages m, LinkedData d, Consumer<Scene> exportChartPdf) {
        var sharedX = Signal.<@Nullable AxisRange>of(null);
        var sharedHover = Signal.<@Nullable Double>of(null);
        var barMode = Signal.of(BarMode.GROUP);

        var trendModel = CartesianPlotModel.builder()
                .title(m.chLinkedTrend())
                .xAxis(AxisSpec.of(m.chAxisTime(), TimeScale.UTC))
                .yAxis(AxisSpec.of(m.chAxisLatency()))
                .palette(ChartPalette.ORUTO_MODERN)
                .legendPosition(LegendPosition.TOP)
                .addTrace(AreaTrace.of("P95 Latency", d.time, d.p95).id("p95")
                        .fillAlpha(0.16f).gradientFill(true).color(Color.argb8(0xff6366f1)))
                .addTrace(LineTrace.of("Median", d.time, d.p50).id("p50")
                        .interpolation(LineInterpolation.SMOOTH_MONOTONE).lineWidth(2f)
                        .color(Color.argb8(0xff0ea5e9)))
                .build();

        var volumeModel = Signal.computed(() -> CartesianPlotModel.builder()
                .title(m.chLinkedVolume())
                .xAxis(AxisSpec.of(m.chAxisTime(), TimeScale.UTC))
                .yAxis(AxisSpec.of(m.chAxisRequests()))
                .barMode(barMode.get())
                .palette(ChartPalette.ORUTO_MODERN)
                .legendPosition(LegendPosition.TOP)
                .addTrace(BarTrace.of("GET", d.time, d.reqGet).id("get").color(Color.argb8(0xff10b981)))
                .addTrace(BarTrace.of("POST", d.time, d.reqPost).id("post").color(Color.argb8(0xfff59e0b)))
                .build());

        var chartA = CartesianChart.of(trendModel).xRange(sharedX).hoverX(sharedHover).onExportPdf(exportChartPdf);
        var chartB = CartesianChart.controlled(volumeModel).xRange(sharedX).hoverX(sharedHover).onExportPdf(exportChartPdf);

        var barSwitch = SegmentedControl.controlled(List.of(
                SegmentOption.of(BarMode.GROUP, m.chBarGroup()),
                SegmentOption.of(BarMode.STACK, m.chBarStack())),
                barMode, barMode::set).size(ControlSize.S);

        var header = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(GalleryComponents.text(m.chLinkedTitle(), 15f, 600, false)),
                GalleryComponents.text(m.chLinkedHint(), 12f, 400, true), barSwitch);
        var pair = Row.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(Box.create().height(260f).child(chartA)),
                FlexItem.grow(1).applyTo(Box.create().height(260f).child(chartB)));
        return GalleryComponents.surfaceCard(Column.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, pair));
    }

    /// Scientific bubble scatter with continuous ColorScale switcher and Linear/Log toggle.
    private static Widget buildBubbleScatterCard(StudioMessages m, BubbleData d, Consumer<Scene> exportChartPdf) {
        var scaleChoice = Signal.of("viridis");
        var useLog = Signal.ofBoolean(false);

        var model = Signal.computed(() -> {
            ColorScale scale = switch (scaleChoice.get()) {
                case "plasma" -> ColorScale.PLASMA;
                case "cividis" -> ColorScale.CIVIDIS;
                case "rdbu" -> ColorScale.RDBU;
                default -> ColorScale.VIRIDIS;
            };
            boolean log = useLog.get();
            return CartesianPlotModel.builder()
                    .title(m.chBubbleTitle())
                    .subtitle(m.chBubbleHint())
                    .xAxis(AxisSpec.of(m.chAxisThroughput(), log ? LogScale.base10() : LinearScale.INSTANCE))
                    .yAxis(AxisSpec.of(m.chAxisLatency(), log ? LogScale.base10() : LinearScale.INSTANCE))
                    .legendPosition(LegendPosition.TOP)
                    .addTrace(ScatterTrace.of("Workloads", d.x, d.y)
                            .id("workloads")
                            .sizeColumn(d.size, 4f, 18f)
                            .colorColumn(d.energy, scale)
                            .labels(d.labels)
                            .outlineWidth(1.2f)
                            .opacity(0.88f))
                    .build();
        });

        var chart = CartesianChart.controlled(model).onExportPdf(exportChartPdf);
        var paletteControl = SegmentedControl.controlled(List.of(
                SegmentOption.of("viridis", "Viridis"),
                SegmentOption.of("plasma", "Plasma"),
                SegmentOption.of("cividis", "Cividis"),
                SegmentOption.of("rdbu", "RdBu")),
                scaleChoice, scaleChoice::set).size(ControlSize.S);
        var logToggle = ToggleSwitch.controlled(m.chLogScale(), useLog, useLog::set);

        var header = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(GalleryComponents.text(m.chBubbleTitle(), 15f, 600, false)),
                logToggle, paletteControl);
        return GalleryComponents.surfaceCard(Column.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, Box.create().height(300f).child(chart)));
    }

    // -------------------------------------------------------------------------
    // Tab 1 — Finance & Subplots (Candlestick / OHLC + Bollinger + RangeSliderStrip)
    // -------------------------------------------------------------------------

    /// Builds Tab 1 featuring a pixel-aligned vertical SubplotGrid with Candlestick/OHLC and Volume.
    private static Widget financeTab(StudioMessages m, Consumer<Scene> exportChartPdf) {
        var f = finance();
        var candleStyle = Signal.of(CandlestickStyle.CANDLESTICK);
        var gridRef = new AtomicReference<@Nullable SubplotGrid>();

        var priceModel = Signal.computed(() -> CartesianPlotModel.builder()
                .title(m.chFinancePrice())
                .subtitle(m.chFinanceHint())
                .xAxis(AxisSpec.of("", TimeScale.UTC))
                .yAxis(AxisSpec.of("Price"))
                .legendPosition(LegendPosition.TOP)
                .addTrace(AreaTrace.band("Bollinger 20", f.time, f.bbLow, f.bbHigh)
                        .id("bb").fillAlpha(0.14f).color(Color.argb8(0xff64748b)))
                .addTrace(CandlestickTrace.of("ORUT", f.time, f.open, f.high, f.low, f.close)
                        .id("ohlc").style(candleStyle.get()))
                .addTrace(LineTrace.of("SMA 20", f.time, f.sma20)
                        .id("sma20").lineWidth(1.6f).color(Color.argb8(0xff2563eb)))
                .build());

        var volModel = CartesianPlotModel.builder()
                .title(m.chFinanceVolume())
                .xAxis(AxisSpec.of(m.chAxisTime(), TimeScale.UTC))
                .yAxis(AxisSpec.of("Volume"))
                .legendPosition(LegendPosition.NONE)
                .addTrace(BarTrace.of("Vol", f.time, f.volume).id("vol")
                        .color(Color.argb8(0xff64748b)).opacity(0.65f))
                .build();

        Consumer<Scene> exportGrid = fallback -> {
            @Nullable SubplotGrid g = gridRef.get();
            exportChartPdf.accept(g != null ? g.snapshotScene(new Size(960, 560)) : fallback);
        };

        var priceChart = CartesianChart.controlled(priceModel).onExportPdf(exportGrid);
        var volumeChart = CartesianChart.of(volModel).onExportPdf(exportGrid);
        var grid = SubplotGrid.vertical(priceChart, volumeChart)
                .rowWeights(0.68f, 0.32f)
                .sharedXAxes(true)
                .sharedCrosshair(true)
                .alignColumnMargins(true)
                .rangeSlider(true);
        gridRef.set(grid);

        var styleControl = SegmentedControl.controlled(List.of(
                SegmentOption.of(CandlestickStyle.CANDLESTICK, m.chStyleCandle()),
                SegmentOption.of(CandlestickStyle.OHLC, m.chStyleOhlc())),
                candleStyle, candleStyle::set).size(ControlSize.S);

        var header = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(GalleryComponents.text(m.chFinanceTitle(), 15f, 600, false)),
                styleControl);
        return GalleryComponents.surfaceCard(Column.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, Box.create().height(540f).child(grid)));
    }

    // -------------------------------------------------------------------------
    // Tab 2 — Statistics & Heatmap
    // -------------------------------------------------------------------------

    /// Builds Tab 2 with Heatmap (+ ColorBar), overlapping Histograms + KDE, and Tukey BoxPlot.
    private static Widget statsTab(StudioMessages m, Consumer<Scene> exportChartPdf) {
        var s = stats();
        var showValues = Signal.ofBoolean(true);
        var heatScale = Signal.of("viridis");

        var heatModel = Signal.computed(() -> {
            ColorScale scale = switch (heatScale.get()) {
                case "plasma" -> ColorScale.PLASMA;
                case "rdbu" -> ColorScale.RDBU;
                default -> ColorScale.VIRIDIS;
            };
            return CartesianPlotModel.builder()
                    .title(m.chHeatmapTitle())
                    .xAxis(AxisSpec.of("", CategoryScale.of(s.heatCols)))
                    .yAxis(AxisSpec.of("", CategoryScale.of(s.heatRows)))
                    .legendPosition(LegendPosition.NONE)
                    .addTrace(HeatmapTrace.of("Latency", s.heatCols, s.heatRows, s.heatZ)
                            .id("heat").colorScale(scale).showColorBar(true)
                            .colorBarTitle("ms").showCellValues(showValues.get()).cellGap(1f))
                    .build();
        });

        var heatChart = CartesianChart.controlled(heatModel).onExportPdf(exportChartPdf);
        var scaleControl = SegmentedControl.controlled(List.of(
                SegmentOption.of("viridis", "Viridis"),
                SegmentOption.of("plasma", "Plasma"),
                SegmentOption.of("rdbu", "RdBu")),
                heatScale, heatScale::set).size(ControlSize.S);
        var valToggle = ToggleSwitch.controlled(m.chShowValues(), showValues, showValues::set);

        var heatHeader = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(GalleryComponents.text(m.chHeatmapTitle(), 15f, 600, false)),
                valToggle, scaleControl);
        var heatCard = GalleryComponents.surfaceCard(Column.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(heatHeader, Box.create().height(280f).child(heatChart)));

        // Overlapping A/B Histograms + Gaussian KDE curves.
        var histModel = CartesianPlotModel.builder()
                .title(m.chHistTitle())
                .xAxis(AxisSpec.of(m.chAxisLatency()))
                .yAxis(AxisSpec.of("Density"))
                .legendPosition(LegendPosition.TOP)
                .addTrace(HistogramTrace.of("Baseline A", s.groupA).id("histA")
                        .bins(BinStrategy.fixedCount(18)).normalization(HistogramNorm.DENSITY)
                        .opacity(0.45f).color(Color.argb8(0xff2563eb)))
                .addTrace(HistogramTrace.of("Candidate B", s.groupB).id("histB")
                        .bins(BinStrategy.fixedCount(18)).normalization(HistogramNorm.DENSITY)
                        .opacity(0.45f).color(Color.argb8(0xfff59e0b)))
                .addTrace(HistogramTrace.gaussianKde("KDE A", s.groupA, 80).id("kdeA")
                        .lineWidth(2f).color(Color.argb8(0xff1d4ed8)))
                .addTrace(HistogramTrace.gaussianKde("KDE B", s.groupB, 80).id("kdeB")
                        .lineWidth(2f).color(Color.argb8(0xffd97706)))
                .build();

        // Tukey BoxPlot comparing backends.
        var boxModel = CartesianPlotModel.builder()
                .title(m.chBoxTitle())
                .xAxis(AxisSpec.of("Backend", CategoryScale.of(CategoryColumn.of(s.backendNames))))
                .yAxis(AxisSpec.of(m.chAxisLatency()))
                .legendPosition(LegendPosition.TOP)
                .addTrace(BoxPlotTrace.fromGroups("Frame Time", s.backendNames, s.backendSamples)
                        .id("boxes").color(Color.argb8(0xff0d9488)))
                .build();

        var pair = Row.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(GalleryComponents.surfaceCard(
                        Box.create().height(290f).child(CartesianChart.of(histModel).onExportPdf(exportChartPdf)))),
                FlexItem.grow(1).applyTo(GalleryComponents.surfaceCard(
                        Box.create().height(290f).child(CartesianChart.of(boxModel).onExportPdf(exportChartPdf)))));

        return Column.create().gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(heatCard, pair);
    }

    // -------------------------------------------------------------------------
    // Tab 3 — Live Streaming (Paused by Default!) & Box Select Brushing
    // -------------------------------------------------------------------------

    /// Builds Tab 3 with a zero-idle-wakeup live StreamingSeries oscilloscope and BOX_SELECT scatter.
    private static Widget liveTab(StudioMessages m, Consumer<Scene> exportChartPdf) {
        return Column.create().gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                new LiveStreamCard(m, exportChartPdf),
                buildBoxSelectCard(m, brush(), exportChartPdf));
    }

    /// Real-time oscilloscope card strictly paused by default to preserve zero idle wakeups.
    @NotNullByDefault
    private static final class LiveStreamCard extends Component implements FrameTicker {
        /// Localized strings.
        private final StudioMessages m;
        /// PDF export callback.
        private final Consumer<Scene> exportChartPdf;
        /// Fixed-capacity ring buffer backing the oscilloscope.
        private final StreamingSeries series = StreamingSeries.withCapacity(600);
        /// Whether the ticker is actively appending samples (false by default!).
        private final Signal<Boolean> running = Signal.of(false);
        /// Sample X cursor.
        private double cursorX;
        /// Batch scratch arrays avoiding per-tick allocations.
        private final double[] bx = new double[3];
        private final double[] by = new double[3];

        /// Seeds initial static waveform samples without starting any ticker.
        LiveStreamCard(StudioMessages m, Consumer<Scene> exportChartPdf) {
            this.m = m;
            this.exportChartPdf = exportChartPdf;
            for (int i = 0; i < 120; i++) {
                double x = i * 0.1;
                series.append(x, sampleWave(x));
                cursorX = x;
            }
        }

        /// Registers the ticker scoped to this component's mount lifetime.
        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
        }

        /// Ensures streaming stops when detached.
        @Override
        protected void onUnmount() {
            running.set(false);
            super.onUnmount();
        }

        /// Reports whether the oscilloscope is actively streaming (false at rest for zero idle wakeups).
        @Override
        public boolean isActive() {
            return running.peek();
        }

        /// Appends a small batch of waveform samples per frame while active.
        @Override
        public void tick(long frameTimeNanos) {
            if (!running.peek()) return;
            for (int i = 0; i < 3; i++) {
                cursorX += 0.1;
                bx[i] = cursorX;
                by[i] = sampleWave(cursorX);
            }
            series.appendBatch(bx, by, 3);
        }

        /// Toggles active streaming state.
        private void toggleRunning() {
            running.set(!running.peek());
        }

        /// Builds the live oscilloscope card.
        @Override
        protected Widget build(BuildContext cx) {
            var model = Signal.computed(() -> {
                series.revision().get();
                var xs = series.snapshotX();
                var ys = series.snapshotY();
                @Nullable AxisRange win = series.rollingWindowRange(30.0);
                return CartesianPlotModel.builder()
                        .title(m.chStreamTitle())
                        .subtitle(m.chStreamHint())
                        .xAxis(AxisSpec.of("Time (s)").fixedRange(win))
                        .yAxis(AxisSpec.of("Amplitude").fixedRange(new AxisRange(-2.5, 2.5)))
                        .legendPosition(LegendPosition.TOP)
                        .addTrace(LineTrace.of("Live Signal", xs, ys).id("live")
                                .lineWidth(1.8f).color(Color.argb8(0xff2563eb)))
                        .build();
            });

            var chart = CartesianChart.controlled(model).onExportPdf(exportChartPdf);
            var toggleBtn = Switch.of(running, active ->
                    ActionButton.of(active ? m.chStreamPause() : m.chStreamStart(), this::toggleRunning)
                            .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL));
            var clearBtn = ActionButton.of(m.clear(), () -> {
                series.clear();
                cursorX = 0.0;
            }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);

            var header = Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                    FlexItem.grow(1).applyTo(GalleryComponents.text(m.chStreamTitle(), 15f, 600, false)),
                    GalleryComponents.badge(() -> series.size() + " / " + series.capacity(), GalleryComponents.Tone.NEUTRAL),
                    toggleBtn, clearBtn);
            return GalleryComponents.surfaceCard(Column.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(header, Box.create().height(270f).child(chart)));
        }

        /// Deterministic composite harmonic signal for oscilloscope demo.
        private static double sampleWave(double x) {
            return Math.sin(x * 1.4) * 1.15 + Math.cos(x * 3.7) * 0.45 + Math.sin(x * 0.45) * 0.35;
        }
    }

    /// Interactive BOX_SELECT scatter plot with live summary statistics and clear button.
    private static Widget buildBoxSelectCard(StudioMessages m, BrushData d, Consumer<Scene> exportChartPdf) {
        var selection = Signal.<@Nullable ChartSelection>of(null);
        var model = CartesianPlotModel.builder()
                .title(m.chBrushTitle())
                .subtitle(m.chBrushHint())
                .xAxis(AxisSpec.of("X Metric"))
                .yAxis(AxisSpec.of("Y Metric"))
                .legendPosition(LegendPosition.TOP)
                .addTrace(ScatterTrace.of("Cluster A", d.ax, d.ay).id("clusterA")
                        .markerSize(7f).outlineWidth(1f).color(Color.argb8(0xff2563eb)))
                .addTrace(ScatterTrace.of("Cluster B", d.bx, d.by).id("clusterB")
                        .markerShape(MarkerShape.TRIANGLE_UP).markerSize(8f).outlineWidth(1f)
                        .color(Color.argb8(0xff10b981)))
                .build();

        var chart = CartesianChart.of(model)
                .tool(ChartTool.BOX_SELECT)
                .selection(selection)
                .onExportPdf(exportChartPdf);

        var summary = GalleryComponents.badge(() -> {
            @Nullable ChartSelection sel = selection.get();
            if (sel == null || sel.isEmpty()) return m.chBrushNone();
            int count = 0;
            double sx = 0.0, sy = 0.0;
            for (int idx : sel.indicesFor("clusterA")) {
                sx += d.ax.get(idx); sy += d.ay.get(idx); count++;
            }
            for (int idx : sel.indicesFor("clusterB")) {
                sx += d.bx.get(idx); sy += d.by.get(idx); count++;
            }
            return count == 0 ? m.chBrushNone()
                    : String.format(Locale.ROOT, "%d pts · avg (%.1f, %.1f)", count, sx / count, sy / count);
        }, GalleryComponents.Tone.ACCENT);

        var clearBtn = ActionButton.of(m.clear(), chart::clearSelection)
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);

        var header = Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(GalleryComponents.text(m.chBrushTitle(), 15f, 600, false)),
                summary, clearBtn);
        return GalleryComponents.surfaceCard(Column.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, Box.create().height(290f).child(chart)));
    }

    // -------------------------------------------------------------------------
    // Deterministic Datasets
    // -------------------------------------------------------------------------

    private static TelemetryData telemetry() {
        @Nullable TelemetryData c = telemetryCache;
        if (c != null) return c;
        double[] xs = new double[DENSE_COUNT], ys = new double[DENSE_COUNT];
        double[] rawXs = new double[RAW_COUNT], rawYs = new double[RAW_COUNT];
        var rng = new Random(36_001L);
        for (int i = 0; i < DENSE_COUNT; i++) {
            double t = i * 0.01;
            xs[i] = t;
            ys[i] = 42.0 + Math.sin(t * 0.07) * 14.0 + Math.cos(t * 0.29) * 6.5 + (rng.nextDouble() - 0.5) * 4.5;
        }
        int[] spikeIdx = {14_250, 31_880, 48_900, 72_410, 88_120};
        double[] spikeVal = {94.5, 86.0, 102.0, 89.2, 97.4};
        double[] ax = new double[spikeIdx.length], ay = new double[spikeIdx.length];
        for (int k = 0; k < spikeIdx.length; k++) {
            ys[spikeIdx[k]] = spikeVal[k];
            ax[k] = xs[spikeIdx[k]]; ay[k] = spikeVal[k];
        }
        for (int i = 0; i < RAW_COUNT; i++) {
            int src = i * (DENSE_COUNT / RAW_COUNT);
            rawXs[i] = xs[src]; rawYs[i] = ys[src];
        }
        double[] bx = new double[80], bl = new double[80], bh = new double[80];
        for (int i = 0; i < 80; i++) {
            double t = i * (DENSE_COUNT * 0.01) / 79.0;
            double mid = 42.0 + Math.sin(t * 0.07) * 14.0;
            bx[i] = t; bl[i] = mid - 12.0; bh[i] = mid + 14.0;
        }
        double[] sx = new double[60], sy = new double[60];
        for (int i = 0; i < 60; i++) {
            double t = i * (DENSE_COUNT * 0.01) / 59.0;
            sx[i] = t; sy[i] = 280.0 + Math.sin(t * 0.09 + 0.8) * 110.0 + Math.cos(t * 0.21) * 35.0;
        }
        return telemetryCache = new TelemetryData(
                DoubleColumn.ofUnsafe(xs), DoubleColumn.ofUnsafe(ys),
                DoubleColumn.ofUnsafe(rawXs), DoubleColumn.ofUnsafe(rawYs),
                DoubleColumn.ofUnsafe(bx), DoubleColumn.ofUnsafe(bl), DoubleColumn.ofUnsafe(bh),
                DoubleColumn.ofUnsafe(sx), DoubleColumn.ofUnsafe(sy),
                DoubleColumn.ofUnsafe(ax), DoubleColumn.ofUnsafe(ay));
    }

    private static LinkedData linked() {
        @Nullable LinkedData c = linkedCache;
        if (c != null) return c;
        int n = 24;
        long base = Instant.parse("2026-12-25T00:00:00Z").toEpochMilli();
        long[] ms = new long[n];
        double[] p50 = new double[n], p95 = new double[n], get = new double[n], post = new double[n];
        var rng = new Random(36_002L);
        for (int i = 0; i < n; i++) {
            ms[i] = base + i * 3_600_000L;
            double wave = Math.sin(i * 0.35) * 9.0 + Math.cos(i * 0.17) * 5.0;
            p50[i] = 22.0 + wave; p95[i] = 38.0 + wave * 1.4 + rng.nextDouble() * 6.0;
            get[i] = 420.0 + Math.max(0.0, Math.sin(i * 0.3)) * 340.0 + rng.nextDouble() * 80.0;
            post[i] = 160.0 + Math.max(0.0, Math.cos(i * 0.4)) * 180.0 + rng.nextDouble() * 60.0;
        }
        return linkedCache = new LinkedData(TimeColumn.ofEpochMillis(ms),
                DoubleColumn.ofUnsafe(p50), DoubleColumn.ofUnsafe(p95),
                DoubleColumn.ofUnsafe(get), DoubleColumn.ofUnsafe(post));
    }

    private static BubbleData bubbles() {
        @Nullable BubbleData c = bubbleCache;
        if (c != null) return c;
        int n = 72;
        double[] x = new double[n], y = new double[n], size = new double[n], energy = new double[n];
        String[] labels = new String[n];
        var rng = new Random(36_003L);
        for (int i = 0; i < n; i++) {
            double u = 1.0 + Math.pow(10.0, rng.nextDouble() * 2.5);
            x[i] = u; y[i] = 4.0 + Math.sqrt(u) * (2.5 + rng.nextDouble() * 3.0) + rng.nextDouble() * 12.0;
            size[i] = 10.0 + rng.nextDouble() * 90.0;
            energy[i] = 20.0 + Math.log10(u) * 35.0 + rng.nextDouble() * 18.0;
            labels[i] = "Node-" + (i + 1);
        }
        return bubbleCache = new BubbleData(DoubleColumn.ofUnsafe(x), DoubleColumn.ofUnsafe(y),
                DoubleColumn.ofUnsafe(size), DoubleColumn.ofUnsafe(energy), CategoryColumn.of(labels));
    }

    private static FinanceData finance() {
        @Nullable FinanceData c = financeCache;
        if (c != null) return c;
        int n = 180;
        long base = Instant.parse("2026-06-01T00:00:00Z").toEpochMilli();
        long[] ms = new long[n];
        double[] open = new double[n], high = new double[n], low = new double[n], close = new double[n];
        double[] vol = new double[n], sma = new double[n], bbLo = new double[n], bbHi = new double[n];
        var rng = new Random(36_004L);
        double price = 142.0;
        for (int i = 0; i < n; i++) {
            ms[i] = base + i * 86_400_000L;
            open[i] = price;
            double drift = Math.sin(i * 0.08) * 1.1 + (rng.nextDouble() - 0.48) * 3.6;
            close[i] = Math.max(40.0, price + drift);
            high[i] = Math.max(open[i], close[i]) + rng.nextDouble() * 2.8;
            low[i] = Math.min(open[i], close[i]) - rng.nextDouble() * 2.8;
            vol[i] = 18_000 + Math.abs(drift) * 9_500 + rng.nextDouble() * 14_000;
            price = close[i];
        }
        for (int i = 0; i < n; i++) {
            int start = Math.max(0, i - 19);
            int cnt = i - start + 1;
            double sum = 0.0;
            for (int k = start; k <= i; k++) sum += close[k];
            double mean = sum / cnt;
            double var = 0.0;
            for (int k = start; k <= i; k++) {
                double d = close[k] - mean;
                var += d * d;
            }
            double std = Math.sqrt(var / cnt);
            sma[i] = mean;
            bbLo[i] = mean - 2.0 * std;
            bbHi[i] = mean + 2.0 * std;
        }
        return financeCache = new FinanceData(TimeColumn.ofEpochMillis(ms),
                DoubleColumn.ofUnsafe(open), DoubleColumn.ofUnsafe(high),
                DoubleColumn.ofUnsafe(low), DoubleColumn.ofUnsafe(close),
                DoubleColumn.ofUnsafe(vol), DoubleColumn.ofUnsafe(sma),
                DoubleColumn.ofUnsafe(bbLo), DoubleColumn.ofUnsafe(bbHi));
    }

    private static StatsData stats() {
        @Nullable StatsData c = statsCache;
        if (c != null) return c;
        var cols = CategoryColumn.of("00h", "04h", "08h", "12h", "16h", "20h");
        var rows = CategoryColumn.of("Mon", "Tue", "Wed", "Thu", "Fri");
        double[] z = new double[cols.size() * rows.size()];
        var rng = new Random(36_005L);
        for (int r = 0; r < rows.size(); r++) {
            for (int col = 0; col < cols.size(); col++) {
                double peak = (col == 3 || col == 4) ? 18.0 : 6.0;
                z[r * cols.size() + col] = Math.round((peak + r * 1.4 + rng.nextDouble() * 9.0) * 10.0) / 10.0;
            }
        }
        double[] ga = new double[220], gb = new double[220];
        for (int i = 0; i < 220; i++) {
            ga[i] = 16.0 + rng.nextGaussian() * 3.8;
            gb[i] = 11.5 + rng.nextGaussian() * 2.6;
        }
        var names = List.of("CPU", "D3D11", "Vulkan", "Metal", "OpenGL", "WebGL2");
        double[] base = {14.2, 4.1, 3.8, 3.9, 5.4, 7.6};
        var groups = new ArrayList<DoubleColumn>(names.size());
        for (int g = 0; g < names.size(); g++) {
            double[] arr = new double[42];
            for (int i = 0; i < 40; i++) arr[i] = Math.max(1.0, base[g] + rng.nextGaussian() * (base[g] * 0.18));
            arr[40] = base[g] * 2.0;
            arr[41] = base[g] * 2.25;
            groups.add(DoubleColumn.ofUnsafe(arr));
        }
        return statsCache = new StatsData(cols, rows, DoubleColumn.ofUnsafe(z),
                DoubleColumn.ofUnsafe(ga), DoubleColumn.ofUnsafe(gb), names, groups);
    }

    private static BrushData brush() {
        @Nullable BrushData c = brushCache;
        if (c != null) return c;
        int n = 65;
        double[] ax = new double[n], ay = new double[n], bx = new double[n], by = new double[n];
        var rng = new Random(36_006L);
        for (int i = 0; i < n; i++) {
            ax[i] = 28.0 + rng.nextGaussian() * 11.0;
            ay[i] = 42.0 + rng.nextGaussian() * 13.0;
            bx[i] = 68.0 + rng.nextGaussian() * 12.0;
            by[i] = 64.0 + rng.nextGaussian() * 10.0;
        }
        return brushCache = new BrushData(DoubleColumn.ofUnsafe(ax), DoubleColumn.ofUnsafe(ay),
                DoubleColumn.ofUnsafe(bx), DoubleColumn.ofUnsafe(by));
    }

    @NotNullByDefault
    private record TelemetryData(DoubleColumn x, DoubleColumn y, DoubleColumn rawX, DoubleColumn rawY,
                                 DoubleColumn bandX, DoubleColumn bandLow, DoubleColumn bandHigh,
                                 DoubleColumn secX, DoubleColumn secY,
                                 DoubleColumn anomX, DoubleColumn anomY) {}
    @NotNullByDefault
    private record LinkedData(TimeColumn time, DoubleColumn p50, DoubleColumn p95,
                              DoubleColumn reqGet, DoubleColumn reqPost) {}
    @NotNullByDefault
    private record BubbleData(DoubleColumn x, DoubleColumn y, DoubleColumn size,
                              DoubleColumn energy, CategoryColumn labels) {}
    @NotNullByDefault
    private record FinanceData(TimeColumn time, DoubleColumn open, DoubleColumn high,
                               DoubleColumn low, DoubleColumn close, DoubleColumn volume,
                               DoubleColumn sma20, DoubleColumn bbLow, DoubleColumn bbHigh) {}
    @NotNullByDefault
    private record StatsData(CategoryColumn heatCols, CategoryColumn heatRows, DoubleColumn heatZ,
                             DoubleColumn groupA, DoubleColumn groupB,
                             List<String> backendNames, List<DoubleColumn> backendSamples) {}
    @NotNullByDefault
    private record BrushData(DoubleColumn ax, DoubleColumn ay, DoubleColumn bx, DoubleColumn by) {}
}
