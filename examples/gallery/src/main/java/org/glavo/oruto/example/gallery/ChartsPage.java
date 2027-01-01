package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.CartesianChart;
import org.glavo.oruto.charts.CartesianChartWidget;
import org.glavo.oruto.charts.CartesianPlotModel;
import org.glavo.oruto.charts.scene3d.Chart3D;
import org.glavo.oruto.charts.ChartRenderStats;
import org.glavo.oruto.charts.ChartSelection;
import org.glavo.oruto.charts.ChartTool;
import org.glavo.oruto.charts.LegendPosition;
import org.glavo.oruto.charts.PieChart;
import org.glavo.oruto.charts.PieChartModel;
import org.glavo.oruto.charts.PieSlice;
import org.glavo.oruto.charts.scene3d.Plot3DModel;
import org.glavo.oruto.charts.PolarChart;
import org.glavo.oruto.charts.PolarChartModel;
import org.glavo.oruto.charts.PolarGridStyle;
import org.glavo.oruto.charts.PolarTrace;
import org.glavo.oruto.charts.SankeyChart;
import org.glavo.oruto.charts.SankeyLink;
import org.glavo.oruto.charts.SankeyModel;
import org.glavo.oruto.charts.SankeyNode;
import org.glavo.oruto.charts.SubplotGrid;
import org.glavo.oruto.charts.SubplotGridWidget;
import org.glavo.oruto.charts.TreemapChartWidget;
import org.glavo.oruto.charts.TreemapModel;
import org.glavo.oruto.charts.TreemapNode;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DecimationMode;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.data.StreamingSeries;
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
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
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
    /// Utility container only.
    private ChartsPage() {}

    /// Builds the interactive charts deck embedded inside Data & Editing without nested Tabs.
    static WidgetSpec embed(GalleryState state, Consumer<Scene> exportChartPdf) {
        var m = state.messages();
        var deck = Signal.of(0);
        var switcher = SegmentedControl.controlled(List.of(
                        SegmentOption.of(0, m.chTabTelemetry()),
                        SegmentOption.of(1, m.chTabFinance()),
                        SegmentOption.of(2, m.chTabStats()),
                        SegmentOption.of(3, m.chTabLive()),
                        SegmentOption.of(4, m.chTabPolar()),
                        SegmentOption.of(5, m.chTabFlow()),
                        SegmentOption.of(6, m.chTab3d())),
                deck, deck::set)
                .size(ControlSize.S)
                .testTag("charts.deck");

        var content = Switch.of(deck, selected -> switch (selected) {
            case 1 -> financeTab(state, m, exportChartPdf);
            case 2 -> statsTab(state, m, exportChartPdf);
            case 3 -> liveTab(state, m, exportChartPdf);
            case 4 -> polarTab(state, m, exportChartPdf);
            case 5 -> flowTab(state, m, exportChartPdf);
            case 6 -> scientific3DTab(state, m, exportChartPdf);
            default -> telemetryTab(state, m, exportChartPdf);
        });

        return Flex.column(
                GalleryComponents.sectionHeader(state.theme, m.chTitle(), m.chSubtitle(),
                        GalleryComponents.badge(m::chEyebrow, GalleryComponents.Tone.ACCENT)),
                switcher,
                content)
                .gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    // -------------------------------------------------------------------------
    // Tab 0 — Telemetry, Linked Sync & Bubble Scatter (Slice 36A)
    // -------------------------------------------------------------------------

    /// Builds Tab 0 with 100k-point telemetry, linked multi-chart sync, and bubble scatter.
    private static WidgetSpec telemetryTab(GalleryState state, StudioMessages m, Consumer<Scene> exportChartPdf) {
        return Flex.column(
                buildTelemetryCard(state, m, ChartDatasets.telemetry(), exportChartPdf),
                buildLinkedSyncCard(state, m, ChartDatasets.linked(), exportChartPdf),
                buildBubbleScatterCard(state, m, ChartDatasets.bubbles(), exportChartPdf))
                .gap(16f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// 100k-point telemetry waveform with envelope band, anomalies, secondary Y, SLA line, and PDF export.
    private static WidgetSpec buildTelemetryCard(GalleryState state, StudioMessages m, ChartDatasets.TelemetryData d,
                                                 Consumer<Scene> exportChartPdf) {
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
                    .addTrace(AreaTrace.band("P10-P90", d.bandX(), d.bandLow(), d.bandHigh())
                            .id("band").fillAlpha(0.18f).color(Color.argb8(0xff0284c7)))
                    .addTrace(LineTrace.of(raw10k ? "Latency (10k)" : "Latency (100k)",
                                    raw10k ? d.rawX() : d.x(), raw10k ? d.rawY() : d.y())
                            .id("latency").lineWidth(1.5f).decimation(activeMode)
                            .color(Color.argb8(0xff2563eb)))
                    .addTrace(LineTrace.of("Throughput", d.secX(), d.secY())
                            .id("throughput").yAxis(YAxisSlot.SECONDARY)
                            .interpolation(LineInterpolation.SMOOTH_MONOTONE)
                            .lineWidth(2f).color(Color.argb8(0xff10b981)))
                    .addTrace(ScatterTrace.of("Anomalies", d.anomX(), d.anomY())
                            .id("anomalies").markerShape(MarkerShape.DIAMOND).markerSize(8f)
                            .outlineWidth(1.2f).color(Color.argb8(0xffdc2626)))
                    .addAnnotation(ReferenceAnnotation.horizontalLine(78.0, "SLA 78 ms", Color.argb8(0xffdc2626)))
                    .build();
        });

        var chart = CartesianChart.controlled(model).onStats(stats::set).onExportPDF(exportChartPdf);
        var decimationControl = SegmentedControl.controlled(List.of(
                SegmentOption.of(DecimationMode.AUTO, m.chModeAuto()),
                SegmentOption.of(DecimationMode.LTTB, m.chModeLttb()),
                SegmentOption.of(DecimationMode.NONE, m.chModeRaw())),
                mode, mode::set).size(ControlSize.S);
        var statsBadge = GalleryComponents.badge(() -> {
            var s = stats.get();
            return String.format(Locale.ROOT, "%,d pts -> %,d vtx", s.totalDataPoints(), s.renderedVertices());
        }, GalleryComponents.Tone.INFORMATIVE);

        var header = Flex.inline(
                Flex.grow(1f, GalleryComponents.text(state.theme, m.chTelemetryTitle(), 15f, 600, false)),
                statsBadge, decimationControl)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        return GalleryComponents.surfaceCard(Flex.column(header, Box.of(chart).height(340f))
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Linked time-series latency trend + grouped/stacked bar request volume sharing zoom and crosshair.
    private static WidgetSpec buildLinkedSyncCard(GalleryState state, StudioMessages m, ChartDatasets.LinkedData d,
                                                  Consumer<Scene> exportChartPdf) {
        var sharedX = Signal.<@Nullable AxisRange>of(null);
        var sharedHover = Signal.<@Nullable Double>of(null);
        var barMode = Signal.of(BarMode.GROUP);

        var trendModel = CartesianPlotModel.builder()
                .title(m.chLinkedTrend())
                .xAxis(AxisSpec.of(m.chAxisTime(), TimeScale.UTC))
                .yAxis(AxisSpec.of(m.chAxisLatency()))
                .palette(ChartPalette.ORUTO_MODERN)
                .legendPosition(LegendPosition.TOP)
                .addTrace(AreaTrace.of("P95 Latency", d.time(), d.p95()).id("p95")
                        .fillAlpha(0.16f).gradientFill(true).color(Color.argb8(0xff6366f1)))
                .addTrace(LineTrace.of("Median", d.time(), d.p50()).id("p50")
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
                .addTrace(BarTrace.of("GET", d.time(), d.reqGet()).id("get").color(Color.argb8(0xff10b981)))
                .addTrace(BarTrace.of("POST", d.time(), d.reqPost()).id("post").color(Color.argb8(0xfff59e0b)))
                .build());

        var chartA = CartesianChart.of(trendModel).xRange(sharedX).hoverX(sharedHover).onExportPDF(exportChartPdf);
        var chartB = CartesianChart.controlled(volumeModel).xRange(sharedX).hoverX(sharedHover).onExportPDF(exportChartPdf);

        var barSwitch = SegmentedControl.controlled(List.of(
                SegmentOption.of(BarMode.GROUP, m.chBarGroup()),
                SegmentOption.of(BarMode.STACK, m.chBarStack())),
                barMode, barMode::set).size(ControlSize.S);

        var header = Flex.inline(
                Flex.grow(1f, GalleryComponents.text(state.theme, m.chLinkedTitle(), 15f, 600, false)),
                GalleryComponents.text(state.theme, m.chLinkedHint(), 12f, 400, true), barSwitch)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        var pair = Flex.row(
                Flex.grow(1f, Box.of(chartA).height(260f)),
                Flex.grow(1f, Box.of(chartB).height(260f)))
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        return GalleryComponents.surfaceCard(Flex.column(header, pair)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Scientific bubble scatter with continuous ColorScale switcher and Linear/Log toggle.
    private static WidgetSpec buildBubbleScatterCard(GalleryState state, StudioMessages m, ChartDatasets.BubbleData d,
                                                     Consumer<Scene> exportChartPdf) {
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
                    .addTrace(ScatterTrace.of("Workloads", d.x(), d.y())
                            .id("workloads")
                            .sizeColumn(d.size(), 4f, 18f)
                            .colorColumn(d.energy(), scale)
                            .labels(d.labels())
                            .outlineWidth(1.2f)
                            .opacity(0.88f))
                    .build();
        });

        var chart = CartesianChart.controlled(model).onExportPDF(exportChartPdf);
        var paletteControl = SegmentedControl.controlled(List.of(
                SegmentOption.of("viridis", "Viridis"),
                SegmentOption.of("plasma", "Plasma"),
                SegmentOption.of("cividis", "Cividis"),
                SegmentOption.of("rdbu", "RdBu")),
                scaleChoice, scaleChoice::set).size(ControlSize.S);
        var logToggle = ToggleSwitch.controlled(m.chLogScale(), useLog, useLog::set);

        var header = Flex.inline(
                Flex.grow(1f, GalleryComponents.text(state.theme, m.chBubbleTitle(), 15f, 600, false)),
                logToggle, paletteControl)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        return GalleryComponents.surfaceCard(Flex.column(header, Box.of(chart).height(300f))
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    // -------------------------------------------------------------------------
    // Tab 1 — Finance & Subplots (Candlestick / OHLC + Bollinger + RangeSliderStripWidget)
    // -------------------------------------------------------------------------

    /// Builds Tab 1 featuring a pixel-aligned vertical SubplotGrid with Candlestick/OHLC and Volume.
    private static WidgetSpec financeTab(GalleryState state, StudioMessages m, Consumer<Scene> exportChartPdf) {
        var f = ChartDatasets.finance();
        var candleStyle = Signal.of(CandlestickStyle.CANDLESTICK);
        var gridRef = new AtomicReference<@Nullable SubplotGridWidget>();

        var priceModel = Signal.computed(() -> CartesianPlotModel.builder()
                .title(m.chFinancePrice())
                .subtitle(m.chFinanceHint())
                .xAxis(AxisSpec.of("", TimeScale.UTC))
                .yAxis(AxisSpec.of("Price"))
                .legendPosition(LegendPosition.TOP)
                .addTrace(AreaTrace.band("Bollinger 20", f.time(), f.bbLow(), f.bbHigh())
                        .id("bb").fillAlpha(0.14f).color(Color.argb8(0xff64748b)))
                .addTrace(CandlestickTrace.of("ORUT", f.time(), f.open(), f.high(), f.low(), f.close())
                        .id("ohlc").style(candleStyle.get()))
                .addTrace(LineTrace.of("SMA 20", f.time(), f.sma20())
                        .id("sma20").lineWidth(1.6f).color(Color.argb8(0xff2563eb)))
                .build());

        var volModel = CartesianPlotModel.builder()
                .title(m.chFinanceVolume())
                .xAxis(AxisSpec.of(m.chAxisTime(), TimeScale.UTC))
                .yAxis(AxisSpec.of("Volume"))
                .legendPosition(LegendPosition.NONE)
                .addTrace(BarTrace.of("Vol", f.time(), f.volume()).id("vol")
                        .color(Color.argb8(0xff64748b)).opacity(0.65f))
                .build();

        Consumer<Scene> exportGrid = fallback -> {
            @Nullable SubplotGridWidget g = gridRef.get();
            exportChartPdf.accept(g != null ? g.snapshotScene(new Size(960, 560)) : fallback);
        };

        var priceChart = CartesianChart.controlled(priceModel).onExportPDF(exportGrid);
        var volumeChart = CartesianChart.of(volModel).onExportPDF(exportGrid);
        var gridSpec = SubplotGrid.vertical(priceChart, volumeChart)
                .rowWeights(0.68f, 0.32f)
                .sharedXAxes(true)
                .sharedCrosshair(true)
                .alignColumnMargins(true)
                .rangeSlider(true);
        WidgetSpec grid = () -> {
            var widget = (SubplotGridWidget) gridSpec.materialize();
            gridRef.set(widget);
            return widget;
        };

        var styleControl = SegmentedControl.controlled(List.of(
                SegmentOption.of(CandlestickStyle.CANDLESTICK, m.chStyleCandle()),
                SegmentOption.of(CandlestickStyle.OHLC, m.chStyleOhlc())),
                candleStyle, candleStyle::set).size(ControlSize.S);

        var header = Flex.inline(
                Flex.grow(1f, GalleryComponents.text(state.theme, m.chFinanceTitle(), 15f, 600, false)),
                styleControl)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        return GalleryComponents.surfaceCard(Flex.column(header, Box.of(grid).height(540f))
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    // -------------------------------------------------------------------------
    // Tab 2 — Statistics & Heatmap
    // -------------------------------------------------------------------------

    /// Builds Tab 2 with Heatmap (+ ColorBar), overlapping Histograms + KDE, and Tukey BoxPlot.
    private static WidgetSpec statsTab(GalleryState state, StudioMessages m, Consumer<Scene> exportChartPdf) {
        var s = ChartDatasets.stats();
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
                    .xAxis(AxisSpec.of("", CategoryScale.of(s.heatCols())))
                    .yAxis(AxisSpec.of("", CategoryScale.of(s.heatRows())))
                    .legendPosition(LegendPosition.NONE)
                    .addTrace(HeatmapTrace.of("Latency", s.heatCols(), s.heatRows(), s.heatZ())
                            .id("heat").colorScale(scale).showColorBar(true)
                            .colorBarTitle("ms").showCellValues(showValues.get()).cellGap(1f))
                    .build();
        });

        var heatChart = CartesianChart.controlled(heatModel).onExportPDF(exportChartPdf);
        var scaleControl = SegmentedControl.controlled(List.of(
                SegmentOption.of("viridis", "Viridis"),
                SegmentOption.of("plasma", "Plasma"),
                SegmentOption.of("rdbu", "RdBu")),
                heatScale, heatScale::set).size(ControlSize.S);
        var valToggle = ToggleSwitch.controlled(m.chShowValues(), showValues, showValues::set);

        var heatHeader = Flex.inline(
                Flex.grow(1f, GalleryComponents.text(state.theme, m.chHeatmapTitle(), 15f, 600, false)),
                valToggle, scaleControl)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        var heatCard = GalleryComponents.surfaceCard(Flex.column(heatHeader, Box.of(heatChart).height(280f))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));

        // Overlapping A/B Histograms + Gaussian KDE curves.
        var histModel = CartesianPlotModel.builder()
                .title(m.chHistTitle())
                .xAxis(AxisSpec.of(m.chAxisLatency()))
                .yAxis(AxisSpec.of("Density"))
                .legendPosition(LegendPosition.TOP)
                .addTrace(HistogramTrace.of("Baseline A", s.groupA()).id("histA")
                        .bins(BinStrategy.fixedCount(18)).normalization(HistogramNorm.DENSITY)
                        .opacity(0.45f).color(Color.argb8(0xff2563eb)))
                .addTrace(HistogramTrace.of("Candidate B", s.groupB()).id("histB")
                        .bins(BinStrategy.fixedCount(18)).normalization(HistogramNorm.DENSITY)
                        .opacity(0.45f).color(Color.argb8(0xfff59e0b)))
                .addTrace(HistogramTrace.gaussianKde("KDE A", s.groupA(), 80).id("kdeA")
                        .lineWidth(2f).color(Color.argb8(0xff1d4ed8)))
                .addTrace(HistogramTrace.gaussianKde("KDE B", s.groupB(), 80).id("kdeB")
                        .lineWidth(2f).color(Color.argb8(0xffd97706)))
                .build();

        // Tukey BoxPlot comparing backends.
        var boxModel = CartesianPlotModel.builder()
                .title(m.chBoxTitle())
                .xAxis(AxisSpec.of("Backend", CategoryScale.of(CategoryColumn.of(s.backendNames()))))
                .yAxis(AxisSpec.of(m.chAxisLatency()))
                .legendPosition(LegendPosition.TOP)
                .addTrace(BoxPlotTrace.fromGroups("Frame Time", s.backendNames(), s.backendSamples())
                        .id("boxes").color(Color.argb8(0xff0d9488)))
                .build();

        var pair = Flex.row(
                Flex.grow(1f, GalleryComponents.surfaceCard(
                        Box.of(CartesianChart.of(histModel).onExportPDF(exportChartPdf)).height(290f))),
                Flex.grow(1f, GalleryComponents.surfaceCard(
                        Box.of(CartesianChart.of(boxModel).onExportPDF(exportChartPdf)).height(290f))))
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        return Flex.column(heatCard, pair).gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    // -------------------------------------------------------------------------
    // Tab 3 — Live Streaming (Paused by Default!) & Box Select Brushing
    // -------------------------------------------------------------------------

    /// Builds Tab 3 with a zero-idle-wakeup live StreamingSeries oscilloscope and BOX_SELECT scatter.
    private static WidgetSpec liveTab(GalleryState state, StudioMessages m, Consumer<Scene> exportChartPdf) {
        return Flex.column(
                () -> new LiveStreamCard(state, m, exportChartPdf),
                buildBoxSelectCard(state, m, ChartDatasets.brush(), exportChartPdf))
                .gap(16f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Real-time oscilloscope card strictly paused by default to preserve zero idle wakeups.
    @NotNullByDefault
    private static final class LiveStreamCard extends Component {
        /// Shared gallery state.
        private final GalleryState state;
        /// Localized strings.
        private final StudioMessages m;
        /// PDF export callback.
        private final Consumer<Scene> exportChartPdf;
        /// Batch scratch arrays avoiding per-tick allocations.
        private final double[] bx = new double[3];
        private final double[] by = new double[3];

        /// Captures presentation dependencies; reactive state is initialized inside {@link #build(BuildContext)}.
        LiveStreamCard(GalleryState state, StudioMessages m, Consumer<Scene> exportChartPdf) {
            this.state = state;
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

            var chart = CartesianChart.controlled(model).onExportPDF(exportChartPdf);
            var toggleBtn = Switch.of(running, active ->
                    ActionButton.of(active ? m.chStreamPause() : m.chStreamStart(), () -> running.set(!running.peek()))
                            .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL));
            var clearBtn = ActionButton.of(m.clear(), () -> {
                series.clear();
                cursor[0] = 0.0;
            }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);

            var header = Flex.inline(
                    Flex.grow(1f, GalleryComponents.text(state.theme, m.chStreamTitle(), 15f, 600, false)),
                    GalleryComponents.badge(() -> {
                        series.revision().get();
                        return series.size() + " / " + series.capacity();
                    }, GalleryComponents.Tone.NEUTRAL),
                    toggleBtn, clearBtn)
                    .gap(10f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER);
            return GalleryComponents.surfaceCard(Flex.column(header, Box.of(chart).height(270f))
                    .gap(10f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)).materialize();
        }

        /// Deterministic composite harmonic signal for oscilloscope demo.
        private static double sampleWave(double x) {
            return Math.sin(x * 1.4) * 1.15 + Math.cos(x * 3.7) * 0.45 + Math.sin(x * 0.45) * 0.35;
        }
    }

    /// Interactive BOX_SELECT scatter plot with live summary statistics and clear button.
    private static WidgetSpec buildBoxSelectCard(GalleryState state, StudioMessages m, ChartDatasets.BrushData d,
                                                 Consumer<Scene> exportChartPdf) {
        var selection = Signal.<@Nullable ChartSelection>of(null);
        var model = CartesianPlotModel.builder()
                .title(m.chBrushTitle())
                .subtitle(m.chBrushHint())
                .xAxis(AxisSpec.of("X Metric"))
                .yAxis(AxisSpec.of("Y Metric"))
                .legendPosition(LegendPosition.TOP)
                .addTrace(ScatterTrace.of("Cluster A", d.ax(), d.ay()).id("clusterA")
                        .markerSize(7f).outlineWidth(1f).color(Color.argb8(0xff2563eb)))
                .addTrace(ScatterTrace.of("Cluster B", d.bx(), d.by()).id("clusterB")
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
                sx += d.ax().get(idx); sy += d.ay().get(idx); count++;
            }
            for (int idx : sel.indicesFor("clusterB")) {
                sx += d.bx().get(idx); sy += d.by().get(idx); count++;
            }
            return count == 0 ? m.chBrushNone()
                    : String.format(Locale.ROOT, "%d pts · avg (%.1f, %.1f)", count, sx / count, sy / count);
        }, GalleryComponents.Tone.ACCENT);

        var clearBtn = ActionButton.of(m.clear(), chart::clearSelection)
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);

        var header = Flex.inline(
                Flex.grow(1f, GalleryComponents.text(state.theme, m.chBrushTitle(), 15f, 600, false)),
                summary, clearBtn)
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        return GalleryComponents.surfaceCard(Flex.column(header, Box.of(() -> chart).height(290f))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    // -------------------------------------------------------------------------
    // Tab 4 — Polar, Waterfall & Contour (Slice 36C)
    // -------------------------------------------------------------------------

    /// Builds Tab 4 showcasing Pie/Donut, Radar/Polar, Frame-Time Waterfall, and Marching Squares Contour.
    private static WidgetSpec polarTab(GalleryState state, StudioMessages m, Consumer<Scene> exportChartPdf) {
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
        var pieChart = PieChart.controlled(pieModel).onExportPDF(exportChartPdf);
        var pieCard = GalleryComponents.surfaceCard(Flex.column(
                Flex.inline(
                        Flex.grow(1f, GalleryComponents.text(state.theme, m.chPieTitle(), 15f, 600, false)),
                        ToggleSwitch.controlled(m.chPieDonut(), isDonut, isDonut::set))
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER),
                Box.of(pieChart).height(290f))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));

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
        var polarChart = PolarChart.controlled(polarModel).onExportPDF(exportChartPdf);
        var polarCard = GalleryComponents.surfaceCard(Flex.column(
                Flex.inline(
                        Flex.grow(1f, GalleryComponents.text(state.theme, m.chPolarTitle(), 15f, 600, false)),
                        ToggleSwitch.controlled(m.chPolarCircle(), circleGrid, circleGrid::set))
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER),
                Box.of(polarChart).height(290f))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));

        var topPair = Flex.row(Flex.grow(1f, pieCard), Flex.grow(1f, polarCard))
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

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
        var wfCard = GalleryComponents.surfaceCard(Flex.column(
                GalleryComponents.text(state.theme, m.chWaterfallTitle(), 15f, 600, false),
                Box.of(CartesianChart.of(wfModel).onExportPDF(exportChartPdf)).height(280f))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));

        // Contour: 2D analytic twin-peak scalar field with filled toggle, ColorScale selector, and PDF export.
        var cd = ChartDatasets.contourData();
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
                    .addTrace(ContourTrace.of("Field", cd.xs(), cd.ys(), cd.z())
                            .id("twin-peaks").levels(10).colorScale(scale)
                            .filled(filledContour.get()).showLines(true)
                            .showColorBar(true).colorBarTitle("Z"))
                    .build();
        });
        var contourChart = CartesianChart.controlled(contourModel).onExportPDF(exportChartPdf);
        var contourControls = Flex.inline(
                Flex.grow(1f, GalleryComponents.text(state.theme, m.chContourTitle(), 15f, 600, false)),
                ToggleSwitch.controlled(m.chContourFilled(), filledContour, filledContour::set),
                SegmentedControl.controlled(List.of(
                        SegmentOption.of("viridis", "Viridis"),
                        SegmentOption.of("plasma", "Plasma"),
                        SegmentOption.of("cividis", "Cividis")),
                        contourScale, contourScale::set).size(ControlSize.S))
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        var contourCard = GalleryComponents.surfaceCard(Flex.column(contourControls, Box.of(contourChart).height(310f))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));

        return Flex.column(topPair, wfCard, contourCard)
                .gap(16f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    // -------------------------------------------------------------------------
    // Tab 5 — Hierarchy & Flow (Treemap + Sankey, Slice 36C)
    // -------------------------------------------------------------------------

    /// Builds Tab 5 showcasing interactive drill-down Treemap and Sankey pipeline flow diagrams.
    private static WidgetSpec flowTab(GalleryState state, StudioMessages m, Consumer<Scene> exportChartPdf) {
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
        var treemapCard = GalleryComponents.surfaceCard(Flex.column(
                Flex.inline(
                        Flex.grow(1f, GalleryComponents.text(state.theme, m.chTreemapTitle(), 15f, 600, false)),
                        ActionButton.of(m.chTreemapReset(), treemap::resetDrillDown)
                                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE))
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER),
                Box.of(() -> treemap).height(320f))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));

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
        var sankey = SankeyChart.of(sankeyModel).onExportPDF(exportChartPdf);
        var sankeyCard = GalleryComponents.surfaceCard(Flex.column(
                GalleryComponents.text(state.theme, m.chSankeyTitle(), 15f, 600, false),
                Box.of(sankey).height(310f))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH));

        return Flex.column(treemapCard, sankeyCard).gap(16f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    // -------------------------------------------------------------------------
    // Tab 6 — Hardware Z-Buffered 3D Scientific Charts (Slice 37C)
    // -------------------------------------------------------------------------

    /// Builds Tab 6 showcasing intersecting 3D surfaces, Lorenz attractor trajectory, and 3D cluster bubbles.
    private static WidgetSpec scientific3DTab(GalleryState state, StudioMessages m, Consumer<Scene> exportChartPdf) {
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

        var chart = Chart3D.controlled(modelSignal)
                .onExportPDF(exportChartPdf)
                .onHover(info -> {
                    if (info == null) {
                        hoverLabel.set(m.ch3dPickNone());
                    } else {
                        String tag = info.pointLabel() != null ? info.traceName() + " - " + info.pointLabel() : info.traceName();
                        hoverLabel.set(m.ch3dPickHit(tag, info.x(), info.y(), info.z()));
                    }
                });

        var modeSwitch = SegmentedControl.controlled(
                List.of(
                        SegmentOption.of(0, m.ch3dModeSurface()),
                        SegmentOption.of(1, m.ch3dModeLorenz()),
                        SegmentOption.of(2, m.ch3dModeClusters())),
                mode, mode::set);

        var chipList = new ArrayList<WidgetSpec>();
        for (int i = 0; i < scaleNames.size(); i++) {
            int idx = i;
            chipList.add(new GalleryComponents.FilterChip(
                    Signal.computed(() -> scaleIdx.get() == idx),
                    scaleNames.get(idx),
                    () -> scaleIdx.set(idx)));
        }
        var scaleChips = Flex.inline(chipList).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        var toggles = Flex.inline(
                ToggleSwitch.controlled(m.ch3dWireframe(), wireframe, wireframe::set),
                ToggleSwitch.controlled(m.ch3dFloor(), floorProj, floorProj::set),
                scaleChips)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var toolbar = Flex.inline(
                modeSwitch,
                Flex.grow(1f, Box.create()),
                GalleryComponents.badge(hoverLabel::get, GalleryComponents.Tone.INFORMATIVE))
                .gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.column(
                        GalleryComponents.sectionHeader(state.theme, m.ch3dTitle(), null, null),
                        toolbar,
                        toggles,
                        Box.of(chart).height(460f))
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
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
}
