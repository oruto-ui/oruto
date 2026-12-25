package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.charts.CartesianChart;
import cloud.oruto.charts.CartesianPlotModel;
import cloud.oruto.charts.ChartRenderStats;
import cloud.oruto.charts.LegendPosition;
import cloud.oruto.charts.data.CategoryColumn;
import cloud.oruto.charts.data.DecimationMode;
import cloud.oruto.charts.data.DoubleColumn;
import cloud.oruto.charts.data.TimeColumn;
import cloud.oruto.charts.scale.AxisRange;
import cloud.oruto.charts.scale.AxisSpec;
import cloud.oruto.charts.scale.ChartPalette;
import cloud.oruto.charts.scale.ColorScale;
import cloud.oruto.charts.scale.LinearScale;
import cloud.oruto.charts.scale.LogScale;
import cloud.oruto.charts.scale.TimeScale;
import cloud.oruto.charts.scale.YAxisSlot;
import cloud.oruto.charts.trace.AreaTrace;
import cloud.oruto.charts.trace.BarMode;
import cloud.oruto.charts.trace.BarTrace;
import cloud.oruto.charts.trace.LineInterpolation;
import cloud.oruto.charts.trace.LineTrace;
import cloud.oruto.charts.trace.MarkerShape;
import cloud.oruto.charts.trace.ReferenceAnnotation;
import cloud.oruto.charts.trace.ScatterTrace;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.widgets.SegmentOption;
import cloud.oruto.widgets.SegmentedControl;
import cloud.oruto.widgets.ToggleSwitch;
import cloud.oruto.widgets.theme.ControlSize;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Interactive Plotly-style charts showcase demonstrating 100,000-point decimation,
/// multi-trace composition with dual Y-axis, linked multi-chart synchronization,
/// continuous color-scale bubble scatter with Log/Linear switching, and direct vector PDF export.
@NotNullByDefault
final class ChartsPage {
    /// Sample count for the dense telemetry waveform.
    private static final int DENSE_COUNT = 100_000;
    /// Sample count for the raw (un-decimated) comparison mode.
    private static final int RAW_COUNT = 10_000;

    /// Precomputed deterministic telemetry arrays initialized once lazily.
    private static @Nullable TelemetryData telemetryCache;
    /// Precomputed linked multi-chart dataset.
    private static @Nullable LinkedData linkedCache;
    /// Precomputed scientific bubble scatter dataset.
    private static @Nullable BubbleData bubbleCache;

    /// Utility container only.
    private ChartsPage() {}

    /// Builds the Charts gallery room with three interactive showcase sections.
    static Widget build(GalleryState state, Consumer<Scene> exportChartPdf) {
        var m = state.messages();
        var telemetry = telemetry();
        var linked = linked();
        var bubbles = bubbles();

        var root = Column.create().gap(18f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        root.children(
                GalleryComponents.pageHeader(m.chTitle(), m.chSubtitle(),
                        GalleryComponents.badge(m::chEyebrow, GalleryComponents.Tone.ACCENT)),
                buildTelemetryCard(m, telemetry, exportChartPdf),
                buildLinkedSyncCard(m, linked, exportChartPdf),
                buildBubbleScatterCard(m, bubbles, exportChartPdf));
        return root;
    }

    /// Section 1: 100,000-point telemetry waveform with envelope band, anomalies, secondary Y, SLA line, and ModeBar PDF export.
    private static Widget buildTelemetryCard(StudioMessages m, TelemetryData d, Consumer<Scene> exportChartPdf) {
        var mode = Signal.of(DecimationMode.AUTO);
        var stats = Signal.of(ChartRenderStats.EMPTY);

        var model = Signal.computed(() -> {
            var activeMode = mode.get();
            boolean raw10k = activeMode == DecimationMode.NONE;
            DoubleColumn x = raw10k ? d.rawX : d.x;
            DoubleColumn y = raw10k ? d.rawY : d.y;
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
                    .addTrace(LineTrace.of(raw10k ? "Latency (10k)" : "Latency (100k)", x, y)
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

        var chart = CartesianChart.controlled(model)
                .onStats(stats::set)
                .onExportPdf(exportChartPdf);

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
                statsBadge,
                decimationControl);

        var chartBox = Box.create().height(340f).child(chart);
        return GalleryComponents.surfaceCard(Column.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, chartBox));
    }

    /// Section 2: Linked time-series and grouped/stacked bar volume charts sharing zoom X and crosshair signals.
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
                GalleryComponents.text(m.chLinkedHint(), 12f, 400, true),
                barSwitch);

        var pair = Row.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(Box.create().height(260f).child(chartA)),
                FlexItem.grow(1).applyTo(Box.create().height(260f).child(chartB)));

        return GalleryComponents.surfaceCard(Column.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, pair));
    }

    /// Section 3: Scientific bubble scatter with switchable continuous ColorScale and Linear/Log axes.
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
                logToggle,
                paletteControl);

        var chartBox = Box.create().height(300f).child(chart);
        return GalleryComponents.surfaceCard(Column.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, chartBox));
    }

    /// Generates the deterministic 100,000-point telemetry waveform with envelope band and anomaly spikes.
    private static TelemetryData telemetry() {
        @Nullable TelemetryData cached = telemetryCache;
        if (cached != null) return cached;

        double[] xs = new double[DENSE_COUNT];
        double[] ys = new double[DENSE_COUNT];
        double[] rawXs = new double[RAW_COUNT];
        double[] rawYs = new double[RAW_COUNT];
        var rng = new Random(36_001L);

        for (int i = 0; i < DENSE_COUNT; i++) {
            double t = i * 0.01;
            double v = 42.0 + Math.sin(t * 0.07) * 14.0 + Math.cos(t * 0.29) * 6.5 + (rng.nextDouble() - 0.5) * 4.5;
            xs[i] = t;
            ys[i] = v;
        }
        // Inject sharp outlier spikes to demonstrate min-max decimation fidelity.
        int[] spikeIdx = {14_250, 31_880, 48_900, 72_410, 88_120};
        double[] spikeVal = {94.5, 86.0, 102.0, 89.2, 97.4};
        double[] anomX = new double[spikeIdx.length];
        double[] anomY = new double[spikeIdx.length];
        for (int k = 0; k < spikeIdx.length; k++) {
            ys[spikeIdx[k]] = spikeVal[k];
            anomX[k] = xs[spikeIdx[k]];
            anomY[k] = spikeVal[k];
        }
        for (int i = 0; i < RAW_COUNT; i++) {
            int src = i * (DENSE_COUNT / RAW_COUNT);
            rawXs[i] = xs[src];
            rawYs[i] = ys[src];
        }

        int bandCount = 80;
        double[] bx = new double[bandCount];
        double[] bl = new double[bandCount];
        double[] bh = new double[bandCount];
        for (int i = 0; i < bandCount; i++) {
            double t = i * (DENSE_COUNT * 0.01) / (bandCount - 1);
            double mid = 42.0 + Math.sin(t * 0.07) * 14.0;
            bx[i] = t;
            bl[i] = mid - 12.0;
            bh[i] = mid + 14.0;
        }

        int secCount = 60;
        double[] sx = new double[secCount];
        double[] sy = new double[secCount];
        for (int i = 0; i < secCount; i++) {
            double t = i * (DENSE_COUNT * 0.01) / (secCount - 1);
            sx[i] = t;
            sy[i] = 280.0 + Math.sin(t * 0.09 + 0.8) * 110.0 + Math.cos(t * 0.21) * 35.0;
        }

        cached = new TelemetryData(
                DoubleColumn.ofUnsafe(xs), DoubleColumn.ofUnsafe(ys),
                DoubleColumn.ofUnsafe(rawXs), DoubleColumn.ofUnsafe(rawYs),
                DoubleColumn.ofUnsafe(bx), DoubleColumn.ofUnsafe(bl), DoubleColumn.ofUnsafe(bh),
                DoubleColumn.ofUnsafe(sx), DoubleColumn.ofUnsafe(sy),
                DoubleColumn.ofUnsafe(anomX), DoubleColumn.ofUnsafe(anomY));
        telemetryCache = cached;
        return cached;
    }

    /// Generates the deterministic linked multi-chart time-series dataset.
    private static LinkedData linked() {
        @Nullable LinkedData cached = linkedCache;
        if (cached != null) return cached;

        int n = 24;
        long base = Instant.parse("2026-12-25T00:00:00Z").toEpochMilli();
        long[] ms = new long[n];
        double[] p50 = new double[n];
        double[] p95 = new double[n];
        double[] get = new double[n];
        double[] post = new double[n];
        var rng = new Random(36_002L);
        for (int i = 0; i < n; i++) {
            ms[i] = base + i * 3_600_000L;
            double wave = Math.sin(i * 0.35) * 9.0 + Math.cos(i * 0.17) * 5.0;
            p50[i] = 22.0 + wave;
            p95[i] = 38.0 + wave * 1.4 + rng.nextDouble() * 6.0;
            get[i] = 420.0 + Math.max(0.0, Math.sin(i * 0.3)) * 340.0 + rng.nextDouble() * 80.0;
            post[i] = 160.0 + Math.max(0.0, Math.cos(i * 0.4)) * 180.0 + rng.nextDouble() * 60.0;
        }
        cached = new LinkedData(TimeColumn.ofEpochMillis(ms),
                DoubleColumn.ofUnsafe(p50), DoubleColumn.ofUnsafe(p95),
                DoubleColumn.ofUnsafe(get), DoubleColumn.ofUnsafe(post));
        linkedCache = cached;
        return cached;
    }

    /// Generates the deterministic scientific bubble scatter dataset.
    private static BubbleData bubbles() {
        @Nullable BubbleData cached = bubbleCache;
        if (cached != null) return cached;

        int n = 72;
        double[] x = new double[n];
        double[] y = new double[n];
        double[] size = new double[n];
        double[] energy = new double[n];
        String[] labels = new String[n];
        var rng = new Random(36_003L);
        for (int i = 0; i < n; i++) {
            double u = 1.0 + Math.pow(10.0, rng.nextDouble() * 2.5);
            x[i] = u;
            y[i] = 4.0 + Math.sqrt(u) * (2.5 + rng.nextDouble() * 3.0) + rng.nextDouble() * 12.0;
            size[i] = 10.0 + rng.nextDouble() * 90.0;
            energy[i] = 20.0 + Math.log10(u) * 35.0 + rng.nextDouble() * 18.0;
            labels[i] = "Node-" + (i + 1);
        }
        cached = new BubbleData(DoubleColumn.ofUnsafe(x), DoubleColumn.ofUnsafe(y),
                DoubleColumn.ofUnsafe(size), DoubleColumn.ofUnsafe(energy), CategoryColumn.of(labels));
        bubbleCache = cached;
        return cached;
    }

    /// Cached 100k-point telemetry dataset.
    @NotNullByDefault
    private record TelemetryData(DoubleColumn x, DoubleColumn y, DoubleColumn rawX, DoubleColumn rawY,
                                 DoubleColumn bandX, DoubleColumn bandLow, DoubleColumn bandHigh,
                                 DoubleColumn secX, DoubleColumn secY,
                                 DoubleColumn anomX, DoubleColumn anomY) {}

    /// Cached linked time-series dataset.
    @NotNullByDefault
    private record LinkedData(TimeColumn time, DoubleColumn p50, DoubleColumn p95,
                              DoubleColumn reqGet, DoubleColumn reqPost) {}

    /// Cached bubble scatter dataset.
    @NotNullByDefault
    private record BubbleData(DoubleColumn x, DoubleColumn y, DoubleColumn size,
                              DoubleColumn energy, CategoryColumn labels) {}
}
