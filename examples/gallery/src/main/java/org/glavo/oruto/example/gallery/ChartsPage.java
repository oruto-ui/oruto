package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.CartesianChartWidget;
import org.glavo.oruto.charts.CartesianPlotModel;
import org.glavo.oruto.charts.scene3d.Chart3DWidget;
import org.glavo.oruto.charts.ChartRenderStats;
import org.glavo.oruto.charts.ChartSelection;
import org.glavo.oruto.charts.ChartTool;
import org.glavo.oruto.charts.LegendPosition;
import org.glavo.oruto.charts.PieChartWidget;
import org.glavo.oruto.charts.PieChartModel;
import org.glavo.oruto.charts.PieSlice;
import org.glavo.oruto.charts.scene3d.Plot3DModel;
import org.glavo.oruto.charts.PolarChartWidget;
import org.glavo.oruto.charts.PolarChartModel;
import org.glavo.oruto.charts.PolarGridStyle;
import org.glavo.oruto.charts.PolarTrace;
import org.glavo.oruto.charts.SankeyChartWidget;
import org.glavo.oruto.charts.SankeyLink;
import org.glavo.oruto.charts.SankeyModel;
import org.glavo.oruto.charts.SankeyNode;
import org.glavo.oruto.charts.SubplotGridWidget;
import org.glavo.oruto.charts.TreemapChartWidget;
import org.glavo.oruto.charts.TreemapModel;
import org.glavo.oruto.charts.TreemapNode;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DecimationMode;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.data.StreamingSeries;
import org.glavo.oruto.charts.data.TimeColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.CategoryScale;
import org.glavo.oruto.charts.scale.ChartPalette;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.scale.LinearScale;
import org.glavo.oruto.charts.scale.LogScale;
import org.glavo.oruto.charts.scale.TimeScale;
import org.glavo.oruto.charts.scale.YAxisSlot;
import org.glavo.oruto.charts.trace.AreaTrace;
import org.glavo.oruto.charts.trace.BarMode;
import org.glavo.oruto.charts.trace.BarTrace;
import org.glavo.oruto.charts.trace.BinStrategy;
import org.glavo.oruto.charts.trace.BoxPlotTrace;
import org.glavo.oruto.charts.trace.CandlestickStyle;
import org.glavo.oruto.charts.trace.CandlestickTrace;
import org.glavo.oruto.charts.trace.ContourTrace;
import org.glavo.oruto.charts.trace.HeatmapTrace;
import org.glavo.oruto.charts.trace.HistogramNorm;
import org.glavo.oruto.charts.trace.HistogramTrace;
import org.glavo.oruto.charts.trace.LineInterpolation;
import org.glavo.oruto.charts.scene3d.Line3DTrace;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.charts.trace.MarkerShape;
import org.glavo.oruto.charts.trace.ReferenceAnnotation;
import org.glavo.oruto.charts.scene3d.Scatter3DTrace;
import org.glavo.oruto.charts.trace.ScatterTrace;
import org.glavo.oruto.charts.scene3d.Surface3DTrace;
import org.glavo.oruto.charts.trace.WaterfallMeasure;
import org.glavo.oruto.charts.trace.WaterfallTrace;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Seven-tab interactive charts showcase covering Slices 36A, 36B, 36C, and 3D scientific plots:
/// Telemetry/Linked/Bubble, Financial Subplots, Statistics/Heatmap, Live Streaming,
/// Polar/Waterfall/Contour, and Hierarchy/Flow (Treemap + Sankey).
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
    private static @Nullable ContourData contourCache;

    /// Utility container only.
    private ChartsPage() {}

    /// Builds the interactive charts deck embedded inside Data & Editing without nested Tabs.
    static Widget embed(GalleryState state, Consumer<Scene> exportChartPdf) {
        var m = state.messages();
        var deck = Signal.of(0);
        var switcher = SegmentedControlWidget.controlled(List.of(
                        SegmentOption.of(0, m.chTabTelemetry()),
                        SegmentOption.of(1, m.chTabFinance()),
                        SegmentOption.of(2, m.chTabStats()),
                        SegmentOption.of(3, m.chTabLive()),
                        SegmentOption.of(4, m.chTabPolar()),
                        SegmentOption.of(5, m.chTabFlow()),
                        SegmentOption.of(6, m.chTab3d())),
                deck, deck::set).size(ControlSize.S);
        switcher.testTag("charts.deck");

        var content = SwitchWidget.of(deck, selected -> switch (selected) {
            case 1 -> financeTab(m, exportChartPdf);
            case 2 -> statsTab(m, exportChartPdf);
            case 3 -> liveTab(m, exportChartPdf);
            case 4 -> polarTab(m, exportChartPdf);
            case 5 -> flowTab(m, exportChartPdf);
            case 6 -> scientific3DTab(m, exportChartPdf);
            default -> telemetryTab(m, exportChartPdf);
        });

        return ColumnWidget.create().gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.sectionHeader(m.chTitle(), m.chSubtitle(),
                        GalleryComponents.badge(m::chEyebrow, GalleryComponents.Tone.ACCENT)),
                switcher,
                content);
    }

    // -------------------------------------------------------------------------
    // Tab 0 — Telemetry, Linked Sync & Bubble Scatter (Slice 36A)
    // -------------------------------------------------------------------------

    /// Builds Tab 0 with 100k-point telemetry, linked multi-chart sync, and bubble scatter.
    private static Widget telemetryTab(StudioMessages m, Consumer<Scene> exportChartPdf) {
        return ColumnWidget.create().gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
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

        var chart = CartesianChartWidget.controlled(model).onStats(stats::set).onExportPDF(exportChartPdf);
        var decimationControl = SegmentedControlWidget.controlled(List.of(
                SegmentOption.of(DecimationMode.AUTO, m.chModeAuto()),
                SegmentOption.of(DecimationMode.LTTB, m.chModeLttb()),
                SegmentOption.of(DecimationMode.NONE, m.chModeRaw())),
                mode, mode::set).size(ControlSize.S);
        var statsBadge = GalleryComponents.badge(() -> {
            var s = stats.get();
            return String.format(Locale.ROOT, "%,d pts -> %,d vtx", s.totalDataPoints(), s.renderedVertices());
        }, GalleryComponents.Tone.INFORMATIVE);

        var header = FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chTelemetryTitle(), 15f, 600, false)),
                statsBadge, decimationControl);
        return GalleryComponents.surfaceCard(ColumnWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, BoxWidget.create().height(340f).child(chart)));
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

        var chartA = CartesianChartWidget.of(trendModel).xRange(sharedX).hoverX(sharedHover).onExportPDF(exportChartPdf);
        var chartB = CartesianChartWidget.controlled(volumeModel).xRange(sharedX).hoverX(sharedHover).onExportPDF(exportChartPdf);

        var barSwitch = SegmentedControlWidget.controlled(List.of(
                SegmentOption.of(BarMode.GROUP, m.chBarGroup()),
                SegmentOption.of(BarMode.STACK, m.chBarStack())),
                barMode, barMode::set).size(ControlSize.S);

        var header = FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chLinkedTitle(), 15f, 600, false)),
                GalleryComponents.text(m.chLinkedHint(), 12f, 400, true), barSwitch);
        var pair = RowWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexLayoutData.grow(1).applyTo(BoxWidget.create().height(260f).child(chartA)),
                FlexLayoutData.grow(1).applyTo(BoxWidget.create().height(260f).child(chartB)));
        return GalleryComponents.surfaceCard(ColumnWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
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

        var chart = CartesianChartWidget.controlled(model).onExportPDF(exportChartPdf);
        var paletteControl = SegmentedControlWidget.controlled(List.of(
                SegmentOption.of("viridis", "Viridis"),
                SegmentOption.of("plasma", "Plasma"),
                SegmentOption.of("cividis", "Cividis"),
                SegmentOption.of("rdbu", "RdBu")),
                scaleChoice, scaleChoice::set).size(ControlSize.S);
        var logToggle = ToggleSwitchWidget.controlled(m.chLogScale(), useLog, useLog::set);

        var header = FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chBubbleTitle(), 15f, 600, false)),
                logToggle, paletteControl);
        return GalleryComponents.surfaceCard(ColumnWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, BoxWidget.create().height(300f).child(chart)));
    }

    // -------------------------------------------------------------------------
    // Tab 1 — Finance & Subplots (Candlestick / OHLC + Bollinger + RangeSliderStripWidget)
    // -------------------------------------------------------------------------

    /// Builds Tab 1 featuring a pixel-aligned vertical SubplotGridWidget with Candlestick/OHLC and Volume.
    private static Widget financeTab(StudioMessages m, Consumer<Scene> exportChartPdf) {
        var f = finance();
        var candleStyle = Signal.of(CandlestickStyle.CANDLESTICK);
        var gridRef = new AtomicReference<@Nullable SubplotGridWidget>();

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
            @Nullable SubplotGridWidget g = gridRef.get();
            exportChartPdf.accept(g != null ? g.snapshotScene(new Size(960, 560)) : fallback);
        };

        var priceChart = CartesianChartWidget.controlled(priceModel).onExportPDF(exportGrid);
        var volumeChart = CartesianChartWidget.of(volModel).onExportPDF(exportGrid);
        var grid = SubplotGridWidget.vertical(priceChart, volumeChart)
                .rowWeights(0.68f, 0.32f)
                .sharedXAxes(true)
                .sharedCrosshair(true)
                .alignColumnMargins(true)
                .rangeSlider(true);
        gridRef.set(grid);

        var styleControl = SegmentedControlWidget.controlled(List.of(
                SegmentOption.of(CandlestickStyle.CANDLESTICK, m.chStyleCandle()),
                SegmentOption.of(CandlestickStyle.OHLC, m.chStyleOhlc())),
                candleStyle, candleStyle::set).size(ControlSize.S);

        var header = FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chFinanceTitle(), 15f, 600, false)),
                styleControl);
        return GalleryComponents.surfaceCard(ColumnWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, BoxWidget.create().height(540f).child(grid)));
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

        var heatChart = CartesianChartWidget.controlled(heatModel).onExportPDF(exportChartPdf);
        var scaleControl = SegmentedControlWidget.controlled(List.of(
                SegmentOption.of("viridis", "Viridis"),
                SegmentOption.of("plasma", "Plasma"),
                SegmentOption.of("rdbu", "RdBu")),
                heatScale, heatScale::set).size(ControlSize.S);
        var valToggle = ToggleSwitchWidget.controlled(m.chShowValues(), showValues, showValues::set);

        var heatHeader = FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chHeatmapTitle(), 15f, 600, false)),
                valToggle, scaleControl);
        var heatCard = GalleryComponents.surfaceCard(ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(heatHeader, BoxWidget.create().height(280f).child(heatChart)));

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

        var pair = RowWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexLayoutData.grow(1).applyTo(GalleryComponents.surfaceCard(
                        BoxWidget.create().height(290f).child(CartesianChartWidget.of(histModel).onExportPDF(exportChartPdf)))),
                FlexLayoutData.grow(1).applyTo(GalleryComponents.surfaceCard(
                        BoxWidget.create().height(290f).child(CartesianChartWidget.of(boxModel).onExportPDF(exportChartPdf)))));

        return ColumnWidget.create().gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(heatCard, pair);
    }

    // -------------------------------------------------------------------------
    // Tab 3 — Live Streaming (Paused by Default!) & Box Select Brushing
    // -------------------------------------------------------------------------

    /// Builds Tab 3 with a zero-idle-wakeup live StreamingSeries oscilloscope and BOX_SELECT scatter.
    private static Widget liveTab(StudioMessages m, Consumer<Scene> exportChartPdf) {
        return ColumnWidget.create().gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                new LiveStreamCard(m, exportChartPdf),
                buildBoxSelectCard(m, brush(), exportChartPdf));
    }

    /// Real-time oscilloscope card strictly paused by default to preserve zero idle wakeups.
    @NotNullByDefault
    private static final class LiveStreamCard extends Component {
        /// Localized strings.
        private final StudioMessages m;
        /// PDF export callback.
        private final Consumer<Scene> exportChartPdf;
        /// Batch scratch arrays avoiding per-tick allocations.
        private final double[] bx = new double[3];
        private final double[] by = new double[3];

        /// Captures presentation dependencies; reactive state is initialized inside {@link #build(BuildContext)}.
        LiveStreamCard(StudioMessages m, Consumer<Scene> exportChartPdf) {
            this.m = m;
            this.exportChartPdf = exportChartPdf;
        }

        /// Builds the live oscilloscope card and binds its paused-by-default frame ticker to the mount scope.
        @Override
        protected Widget build(BuildContext cx) {
            double[] cursor = cx.state("cursor", () -> new double[]{11.9});
            var series = cx.state("series", () -> {
                var seeded = StreamingSeries.withCapacity(600);
                double[] initX = new double[120];
                double[] initY = new double[120];
                for (int i = 0; i < initX.length; i++) {
                    double x = i * 0.1;
                    initX[i] = x;
                    initY[i] = sampleWave(x);
                    cursor[0] = x;
                }
                seeded.appendBatch(initX, initY, initX.length);
                return seeded;
            });
            // Fresh per-mount paused flag so unmount simply disposes the ticker scope without mutating signals.
            var running = Signal.of(false);
            var runtime = cx.runtime();
            var guard = cx.mountGuard();
            Runnable appendSample = () -> {
                if (!guard.isAlive() || !running.peek()) return;
                for (int i = 0; i < 3; i++) {
                    cursor[0] += 0.1;
                    bx[i] = cursor[0];
                    by[i] = sampleWave(cursor[0]);
                }
                series.appendBatch(bx, by, 3);
            };
            runtime.addTicker(cx.scope(), new FrameTicker() {
                /// Reports whether the oscilloscope is actively streaming (false at rest for zero idle wakeups).
                @Override
                public boolean isActive() {
                    return running.peek();
                }

                /// Defers batched sample writes until post-commit so reactive propagation stays mutation-free.
                @Override
                public void tick(long frameTimeNanos) {
                    if (running.peek()) runtime.scheduleAfterCommit(appendSample);
                }
            });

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

            var chart = CartesianChartWidget.controlled(model).onExportPDF(exportChartPdf);
            var toggleBtn = SwitchWidget.of(running, active ->
                    ActionButtonWidget.of(active ? m.chStreamPause() : m.chStreamStart(), () -> running.set(!running.peek()))
                            .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL));
            var clearBtn = ActionButtonWidget.of(m.clear(), () -> {
                series.clear();
                cursor[0] = 0.0;
            }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);

            var header = FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                    FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chStreamTitle(), 15f, 600, false)),
                    GalleryComponents.badge(() -> {
                        series.revision().get();
                        return series.size() + " / " + series.capacity();
                    }, GalleryComponents.Tone.NEUTRAL),
                    toggleBtn, clearBtn);
            return GalleryComponents.surfaceCard(ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(header, BoxWidget.create().height(270f).child(chart)));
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

        var chart = CartesianChartWidget.of(model)
                .tool(ChartTool.BOX_SELECT)
                .selection(selection)
                .onExportPDF(exportChartPdf);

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

        var clearBtn = ActionButtonWidget.of(m.clear(), chart::clearSelection)
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);

        var header = FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chBrushTitle(), 15f, 600, false)),
                summary, clearBtn);
        return GalleryComponents.surfaceCard(ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, BoxWidget.create().height(290f).child(chart)));
    }

    // -------------------------------------------------------------------------
    // Tab 4 — Polar, Waterfall & Contour (Slice 36C)
    // -------------------------------------------------------------------------

    /// Builds Tab 4 showcasing Pie/Donut, Radar/Polar, Frame-Time Waterfall, and Marching Squares Contour.
    private static Widget polarTab(StudioMessages m, Consumer<Scene> exportChartPdf) {
        var isDonut = Signal.ofBoolean(true);
        var circleGrid = Signal.ofBoolean(false);
        var filledContour = Signal.ofBoolean(true);
        var contourScale = Signal.of("viridis");

        var pieModel = Signal.computed(() -> PieChartModel.builder()
                .title(m.chPieTitle())
                .holeRatio(isDonut.get() ? 0.56f : 0f)
                .centerTitle(isDonut.get() ? "100%" : "")
                .centerSubtitle(isDonut.get() ? "Oruto" : "")
                .palette(ChartPalette.OKABE_ITO)
                .legendPosition(LegendPosition.RIGHT)
                .addSlice(PieSlice.of("core", "Core & Layout", 32))
                .addSlice(PieSlice.of("gpu", "GPU Backends", 28))
                .addSlice(PieSlice.of("text", "Font & Shaping", 18))
                .addSlice(PieSlice.of("widgets", "Widgets & Charts", 14))
                .addSlice(PieSlice.of("print", "Print & Web", 8))
                .build());
        var pieChart = PieChartWidget.controlled(pieModel).onExportPDF(exportChartPdf);
        var pieCard = GalleryComponents.surfaceCard(ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(
                        FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chPieTitle(), 15f, 600, false)),
                                ToggleSwitchWidget.controlled(m.chPieDonut(), isDonut, isDonut::set)),
                        BoxWidget.create().height(290f).child(pieChart)));

        var polarCats = CategoryColumn.of("Throughput", "Memory", "Latency", "Portability", "Vector AA", "Startup");
        var polarModel = Signal.computed(() -> PolarChartModel.builder()
                .title(m.chPolarTitle())
                .categories(polarCats)
                .radialRange(new AxisRange(0.0, 100.0))
                .radialTickCount(4)
                .gridStyle(circleGrid.get() ? PolarGridStyle.CIRCLE : PolarGridStyle.POLYGON)
                .palette(ChartPalette.ORUTO_MODERN)
                .legendPosition(LegendPosition.TOP)
                .addTrace(PolarTrace.of("Vulkan", DoubleColumn.of(96, 82, 95, 78, 92, 76)).id("vk"))
                .addTrace(PolarTrace.of("D3D11", DoubleColumn.of(90, 86, 92, 42, 92, 90)).id("d3d11"))
                .addTrace(PolarTrace.of("OpenGL 3.3", DoubleColumn.of(78, 84, 80, 94, 86, 88)).id("gl"))
                .addTrace(PolarTrace.of("CPU Strips", DoubleColumn.of(62, 92, 70, 100, 98, 96)).id("cpu"))
                .build());
        var polarChart = PolarChartWidget.controlled(polarModel).onExportPDF(exportChartPdf);
        var polarCard = GalleryComponents.surfaceCard(ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(
                        FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chPolarTitle(), 15f, 600, false)),
                                ToggleSwitchWidget.controlled(m.chPolarCircle(), circleGrid, circleGrid::set)),
                        BoxWidget.create().height(290f).child(polarChart)));

        var topPair = RowWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexLayoutData.grow(1).applyTo(pieCard),
                FlexLayoutData.grow(1).applyTo(polarCard));

        // Waterfall: frame-time budget attribution in milliseconds.
        var wfLabels = CategoryColumn.of("Budget", "Reactive", "Layout", "Scene", "GPU Draw", "Cache Save", "Slack");
        var wfValues = DoubleColumn.of(16.6, -1.2, -2.4, -1.8, -4.6, 0.9, 0.0);
        var wfMeasures = List.of(
                WaterfallMeasure.ABSOLUTE, WaterfallMeasure.RELATIVE, WaterfallMeasure.RELATIVE,
                WaterfallMeasure.RELATIVE, WaterfallMeasure.RELATIVE, WaterfallMeasure.RELATIVE,
                WaterfallMeasure.TOTAL);
        var wfModel = CartesianPlotModel.builder()
                .title(m.chWaterfallTitle())
                .xAxis(AxisSpec.of("Stage", CategoryScale.of(wfLabels)))
                .yAxis(AxisSpec.of("Time (ms)"))
                .legendPosition(LegendPosition.NONE)
                .addTrace(WaterfallTrace.of("Budget", wfLabels, wfValues, wfMeasures)
                        .id("wf-budget").showValues(true).showConnectors(true))
                .build();
        var wfCard = GalleryComponents.surfaceCard(ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(
                        GalleryComponents.text(m.chWaterfallTitle(), 15f, 600, false),
                        BoxWidget.create().height(280f).child(CartesianChartWidget.of(wfModel).onExportPDF(exportChartPdf))));

        // Contour: 2D analytic twin-peak scalar field with filled toggle, ColorScale selector, and PDF export.
        var cd = contourData();
        var contourModel = Signal.computed(() -> {
            ColorScale scale = switch (contourScale.get()) {
                case "plasma" -> ColorScale.PLASMA;
                case "cividis" -> ColorScale.CIVIDIS;
                default -> ColorScale.VIRIDIS;
            };
            return CartesianPlotModel.builder()
                    .title(m.chContourTitle())
                    .xAxis(AxisSpec.of("X"))
                    .yAxis(AxisSpec.of("Y"))
                    .legendPosition(LegendPosition.NONE)
                    .addTrace(ContourTrace.of("Field", cd.xs, cd.ys, cd.z)
                            .id("twin-peaks").levels(10).colorScale(scale)
                            .filled(filledContour.get()).showLines(true)
                            .showColorBar(true).colorBarTitle("Z"))
                    .build();
        });
        var contourChart = CartesianChartWidget.controlled(contourModel).onExportPDF(exportChartPdf);
        var contourControls = FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chContourTitle(), 15f, 600, false)),
                ToggleSwitchWidget.controlled(m.chContourFilled(), filledContour, filledContour::set),
                SegmentedControlWidget.controlled(List.of(
                        SegmentOption.of("viridis", "Viridis"),
                        SegmentOption.of("plasma", "Plasma"),
                        SegmentOption.of("cividis", "Cividis")),
                        contourScale, contourScale::set).size(ControlSize.S));
        var contourCard = GalleryComponents.surfaceCard(ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(contourControls, BoxWidget.create().height(310f).child(contourChart)));

        return ColumnWidget.create().gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(topPair, wfCard, contourCard);
    }

    // -------------------------------------------------------------------------
    // Tab 5 — Hierarchy & Flow (Treemap + Sankey, Slice 36C)
    // -------------------------------------------------------------------------

    /// Builds Tab 5 showcasing interactive drill-down Treemap and Sankey pipeline flow diagrams.
    private static Widget flowTab(StudioMessages m, Consumer<Scene> exportChartPdf) {
        var root = TreemapNode.branch("oruto", "Oruto", List.of(
                TreemapNode.branch("core-group", "Core Runtime", Color.argb8(0xff2563eb), List.of(
                        TreemapNode.leaf("oruto-base", "oruto-base", 42),
                        TreemapNode.leaf("oruto-core", "oruto-core", 96),
                        TreemapNode.leaf("oruto-spi", "oruto-spi", 28),
                        TreemapNode.leaf("oruto-scene", "oruto-scene", 54))),
                TreemapNode.branch("render-group", "Rendering & GPU", Color.argb8(0xff0d9488), List.of(
                        TreemapNode.leaf("gpu-vulkan", "gpu-vulkan", 88),
                        TreemapNode.leaf("gpu-d3d11", "gpu-d3d11", 64),
                        TreemapNode.leaf("gpu-gl", "gpu-gl", 72),
                        TreemapNode.leaf("render-cpu", "render-cpu", 58),
                        TreemapNode.leaf("shader", "oruto-shader", 46))),
                TreemapNode.branch("text-group", "Text & Print", Color.argb8(0xffd97706), List.of(
                        TreemapNode.leaf("oruto-font", "oruto-font", 66),
                        TreemapNode.leaf("oruto-text", "oruto-text", 74),
                        TreemapNode.leaf("oruto-print", "oruto-print", 48))),
                TreemapNode.branch("ui-group", "Widgets & Charts", Color.argb8(0xff7c3aed), List.of(
                        TreemapNode.leaf("oruto-widgets", "oruto-widgets", 92),
                        TreemapNode.leaf("oruto-charts", "oruto-charts", 84),
                        TreemapNode.leaf("platform-web", "platform-web", 52)))));

        var treemapModel = TreemapModel.builder(root)
                .title(m.chTreemapTitle())
                .valueFormatter(v -> String.format(Locale.ROOT, "%.0f KLOC", v))
                .enableDrillDown(true)
                .palette(ChartPalette.ORUTO_MODERN)
                .build();
        var treemap = TreemapChartWidget.of(treemapModel).onExportPDF(exportChartPdf);
        var treemapCard = GalleryComponents.surfaceCard(ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(
                        FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.chTreemapTitle(), 15f, 600, false)),
                                ActionButtonWidget.of(m.chTreemapReset(), treemap::resetDrillDown)
                                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE)),
                        BoxWidget.create().height(320f).child(treemap)));

        var sankeyModel = SankeyModel.builder()
                .title(m.chSankeyTitle())
                .palette(ChartPalette.ORUTO_MODERN)
                .valueFormatter(v -> String.format(Locale.ROOT, "%.0f%%", v))
                .addNode(SankeyNode.atColumn("signals", "Signals", 0))
                .addNode(SankeyNode.atColumn("events", "OS Events", 0))
                .addNode(SankeyNode.atColumn("layout", "Layout & Diff", 1))
                .addNode(SankeyNode.atColumn("scene", "Scene Graph", 2))
                .addNode(SankeyNode.atColumn("gpu", "GPU Backend", 3))
                .addNode(SankeyNode.atColumn("cpu", "CPU Strips", 3))
                .addNode(SankeyNode.atColumn("pdf", "Vector PDF", 3))
                .addNode(SankeyNode.atColumn("web", "WebGL2 / WebGPU", 3))
                .addLink(SankeyLink.of("signals", "layout", 55))
                .addLink(SankeyLink.of("events", "layout", 45))
                .addLink(SankeyLink.of("layout", "scene", 100))
                .addLink(SankeyLink.of("scene", "gpu", 48))
                .addLink(SankeyLink.of("scene", "web", 24))
                .addLink(SankeyLink.of("scene", "cpu", 18))
                .addLink(SankeyLink.of("scene", "pdf", 10))
                .build();
        var sankey = SankeyChartWidget.of(sankeyModel).onExportPDF(exportChartPdf);
        var sankeyCard = GalleryComponents.surfaceCard(ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(
                        GalleryComponents.text(m.chSankeyTitle(), 15f, 600, false),
                        BoxWidget.create().height(310f).child(sankey)));

        return ColumnWidget.create().gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(treemapCard, sankeyCard);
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

    private static ContourData contourData() {
        @Nullable ContourData c = contourCache;
        if (c != null) return c;
        int n = 32;
        double[] xs = new double[n];
        double[] ys = new double[n];
        double[] z = new double[n * n];
        for (int i = 0; i < n; i++) {
            xs[i] = -3.0 + 6.0 * ((double) i / (n - 1));
            ys[i] = -3.0 + 6.0 * ((double) i / (n - 1));
        }
        for (int r = 0; r < n; r++) {
            double y = ys[r];
            for (int col = 0; col < n; col++) {
                double x = xs[col];
                double p1 = Math.exp(-((x + 1.1) * (x + 1.1) + (y + 0.8) * (y + 0.8)) / 1.45);
                double p2 = 0.88 * Math.exp(-((x - 1.2) * (x - 1.2) + (y - 0.9) * (y - 0.9)) / 1.75);
                z[r * n + col] = p1 + p2;
            }
        }
        return contourCache = new ContourData(DoubleColumn.ofUnsafe(xs), DoubleColumn.ofUnsafe(ys),
                DoubleColumn.ofUnsafe(z));
    }

    // -------------------------------------------------------------------------
    // Tab 6 — Hardware Z-Buffered 3D Scientific Charts (Slice 37C)
    // -------------------------------------------------------------------------

    /// Builds Tab 6 showcasing intersecting 3D surfaces, Lorenz attractor trajectory, and 3D cluster bubbles.
    private static Widget scientific3DTab(StudioMessages m, Consumer<Scene> exportChartPdf) {
        var mode = Signal.of(0);
        var wireframe = Signal.ofBoolean(false);
        var floorProj = Signal.ofBoolean(true);
        var scaleIdx = Signal.of(0);
        var hoverLabel = Signal.of(m.ch3dPickNone());

        var scales = List.of(ColorScale.VIRIDIS, ColorScale.PLASMA, ColorScale.CIVIDIS, ColorScale.RDBU);
        var scaleNames = List.of("Viridis", "Plasma", "Cividis", "RdBu");

        var modelSignal = Signal.computed(() -> {
            int activeMode = mode.get();
            boolean wf = wireframe.get();
            boolean fl = floorProj.get();
            ColorScale scale = scales.get(scaleIdx.get());
            return switch (activeMode) {
                case 1 -> buildLorenzModel(m, scale);
                case 2 -> buildClustersModel(m, scale);
                default -> buildIntersectingSurfacesModel(m, scale, wf, fl);
            };
        });

        var chart = Chart3DWidget.controlled(modelSignal)
                .onExportPDF(exportChartPdf)
                .onHover(info -> {
                    if (info == null) {
                        hoverLabel.set(m.ch3dPickNone());
                    } else {
                        String tag = info.pointLabel() != null ? info.traceName() + " - " + info.pointLabel() : info.traceName();
                        hoverLabel.set(m.ch3dPickHit(tag, info.x(), info.y(), info.z()));
                    }
                });

        var modeSwitch = SegmentedControlWidget.controlled(
                List.of(
                        SegmentOption.of(0, m.ch3dModeSurface()),
                        SegmentOption.of(1, m.ch3dModeLorenz()),
                        SegmentOption.of(2, m.ch3dModeClusters())),
                mode, mode::set);

        var scaleChips = FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        var chipList = new ArrayList<Widget>();
        for (int i = 0; i < scaleNames.size(); i++) {
            int idx = i;
            chipList.add(new GalleryComponents.FilterChip(
                    Signal.computed(() -> scaleIdx.get() == idx),
                    scaleNames.get(idx),
                    () -> scaleIdx.set(idx)));
        }
        scaleChips.children(chipList.toArray(Widget[]::new));

        var toggles = FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ToggleSwitchWidget.controlled(m.ch3dWireframe(), wireframe, wireframe::set),
                ToggleSwitchWidget.controlled(m.ch3dFloor(), floorProj, floorProj::set),
                scaleChips);

        var toolbar = FlexWidget.create(FlexDirection.INLINE).gap(14f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                modeSwitch,
                FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                GalleryComponents.badge(hoverLabel::get, GalleryComponents.Tone.INFORMATIVE));

        return GalleryComponents.surfaceCard(
                ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.ch3dTitle(), null, null),
                        toolbar,
                        toggles,
                        BoxWidget.create().height(460f).child(chart)));
    }

    /// Damped radial sinc wave intersected by a translucent coral horizontal threshold plane.
    private static Plot3DModel buildIntersectingSurfacesModel(StudioMessages m, ColorScale scale,
                                                            boolean wireframe, boolean floor) {
        int n = 36;
        double[] coords = new double[n];
        double[] wave = new double[n * n];
        double[] plane = new double[n * n];
        for (int i = 0; i < n; i++) coords[i] = -6.0 + 12.0 * i / (n - 1);
        for (int r = 0; r < n; r++) {
            double y = coords[r];
            for (int c = 0; c < n; c++) {
                double x = coords[c];
                double rad = Math.hypot(x, y);
                wave[r * n + c] = rad < 1e-6 ? 1.0 : Math.sin(rad) / rad;
                plane[r * n + c] = 0.08;
            }
        }
        return Plot3DModel.builder()
                .title(m.ch3dModeSurface())
                .xAxis(AxisSpec.of("X").tickCountHint(5))
                .yAxis(AxisSpec.of("Y").tickCountHint(5))
                .zAxis(AxisSpec.of("Z").tickCountHint(5))
                .aspectRatio(1.15f, 1.15f, 0.72f)
                .addTrace(Surface3DTrace.of("sin(r)/r", DoubleColumn.of(coords), DoubleColumn.of(coords), DoubleColumn.of(wave))
                        .colorScale(scale)
                        .colorBarTitle("Z")
                        .showWireframe(wireframe)
                        .wireframeStride(3)
                        .projectContourFloor(floor))
                .addTrace(Surface3DTrace.of("Threshold z=0.08", DoubleColumn.of(coords), DoubleColumn.of(coords), DoubleColumn.of(plane))
                        .solidColor(Color.argb8(0xfff43f5e))
                        .opacity(0.55f)
                        .specularStrength(0.45f)
                        .showColorBar(false))
                .build();
    }

    /// 2,500-step Lorenz chaotic attractor trajectory colored continuously by speed plus wing markers.
    private static Plot3DModel buildLorenzModel(StudioMessages m, ColorScale scale) {
        int steps = 2500;
        double[] xs = new double[steps];
        double[] ys = new double[steps];
        double[] zs = new double[steps];
        double[] speed = new double[steps];
        double x = 0.1, y = 0.0, z = 0.0;
        double sigma = 10.0, rho = 28.0, beta = 8.0 / 3.0, dt = 0.008;
        for (int i = 0; i < steps; i++) {
            double dx = sigma * (y - x);
            double dy = x * (rho - z) - y;
            double dz = x * y - beta * z;
            xs[i] = x; ys[i] = y; zs[i] = z;
            speed[i] = Math.sqrt(dx * dx + dy * dy + dz * dz);
            x += dx * dt; y += dy * dt; z += dz * dt;
        }
        double eq = Math.sqrt(beta * (rho - 1.0));
        return Plot3DModel.builder()
                .title(m.ch3dModeLorenz())
                .xAxis(AxisSpec.of("X").tickCountHint(5))
                .yAxis(AxisSpec.of("Y").tickCountHint(5))
                .zAxis(AxisSpec.of("Z").tickCountHint(5))
                .aspectRatio(1.1f, 1.1f, 0.9f)
                .addTrace(Line3DTrace.of("Trajectory", DoubleColumn.of(xs), DoubleColumn.of(ys), DoubleColumn.of(zs))
                        .colorColumn(DoubleColumn.of(speed), scale)
                        .colorBarTitle("Speed"))
                .addTrace(Scatter3DTrace.of("Fixed Points",
                        DoubleColumn.of(-eq, eq),
                        DoubleColumn.of(-eq, eq),
                        DoubleColumn.of(rho - 1.0, rho - 1.0))
                        .markerRadius(0.055f)
                        .color(Color.argb8(0xfff59e0b))
                        .labels(CategoryColumn.of("C-", "C+")))
                .build();
    }

    /// Three distinct labeled 3D Gaussian bubble clusters.
    private static Plot3DModel buildClustersModel(StudioMessages m, ColorScale scale) {
        int perCluster = 45;
        int total = perCluster * 3;
        double[] xs = new double[total];
        double[] ys = new double[total];
        double[] zs = new double[total];
        double[] sz = new double[total];
        double[] cv = new double[total];
        String[] labels = new String[total];
        double[][] centers = {{-2.2, -1.6, 1.4}, {2.0, -0.8, 3.8}, {0.1, 2.3, 2.6}};
        String[] names = {"Alpha", "Beta", "Gamma"};
        var rng = new Random(37L);
        int idx = 0;
        for (int g = 0; g < 3; g++) {
            for (int i = 0; i < perCluster; i++) {
                xs[idx] = centers[g][0] + rng.nextGaussian() * 0.72;
                ys[idx] = centers[g][1] + rng.nextGaussian() * 0.72;
                zs[idx] = centers[g][2] + rng.nextGaussian() * 0.65;
                sz[idx] = 0.4 + rng.nextDouble() * 1.6;
                cv[idx] = g * 1.0 + rng.nextDouble() * 0.35;
                labels[idx] = names[g] + "-" + (i + 1);
                idx++;
            }
        }
        return Plot3DModel.builder()
                .title(m.ch3dModeClusters())
                .xAxis(AxisSpec.of("X").tickCountHint(5))
                .yAxis(AxisSpec.of("Y").tickCountHint(5))
                .zAxis(AxisSpec.of("Z").tickCountHint(5))
                .aspectRatio(1.1f, 1.1f, 0.9f)
                .addTrace(Scatter3DTrace.of("Clusters", DoubleColumn.of(xs), DoubleColumn.of(ys), DoubleColumn.of(zs))
                        .sizeColumn(DoubleColumn.of(sz), 0.025f, 0.068f)
                        .colorColumn(DoubleColumn.of(cv), scale)
                        .colorBarTitle("Group")
                        .labels(CategoryColumn.of(labels)))
                .build();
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
    @NotNullByDefault
    private record ContourData(DoubleColumn xs, DoubleColumn ys, DoubleColumn z) {}
}
