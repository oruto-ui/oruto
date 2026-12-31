package org.glavo.oruto.example.benchmark.scenes;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.CartesianChart;
import org.glavo.oruto.charts.CartesianPlotModel;
import org.glavo.oruto.charts.data.StreamingSeries;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.trace.SweepTrace;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Full-viewport telemetry chart with two live 600-point circular SweepTraces exercising
/// Slice 127C X-bucketed sub-DisplayList damage caching.
@NotNullByDefault
public final class SweepChartTelemetryScene implements BenchmarkScene {
    private static final int CAPACITY = 600;
    private static final int GAP_SLOTS = 24;

    private @Nullable StreamingSeries ch1;
    private @Nullable StreamingSeries ch2;
    private int sampleCursor;

    @Override public String id() { return "sweep_chart_telemetry"; }
    @Override public String title() { return "Sweep Telemetry Chart (2×600 pts)"; }
    @Override public String category() { return "Damage"; }
    @Override public float weight() { return 1.25f; }
    @Override public String description() { return "CartesianChart with two 600-point circular SweepTraces appending 2 samples/frame"; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        var s1 = StreamingSeries.sweep(CAPACITY, 0.0, CAPACITY - 1.0, GAP_SLOTS);
        var s2 = StreamingSeries.sweep(CAPACITY, 0.0, CAPACITY - 1.0, GAP_SLOTS);
        // Pre-fill 480 points so initial frames already have rich waveforms across the plot.
        for (int i = 0; i < 480; i++) {
            s1.appendY(Math.sin(i * 0.05) * 0.75 + Math.cos(i * 0.17) * 0.15);
            s2.appendY(Math.cos(i * 0.04) * 0.65 - Math.sin(i * 0.13) * 0.20);
        }
        ch1 = s1;
        ch2 = s2;
        sampleCursor = 480;

        var fixedX = new AxisRange(0.0, CAPACITY - 1.0);
        var fixedY = new AxisRange(-1.25, 1.25);
        var model = CartesianPlotModel.builder()
                .title("Live Sweep Telemetry")
                .xAxis(AxisSpec.of("Sample").fixedRange(fixedX).showGridLines(true))
                .yAxis(AxisSpec.of("Amplitude").fixedRange(fixedY).showGridLines(true))
                .addTrace(SweepTrace.of("ch1", "CH1", s1)
                        .withColor(Color.argb8(0xFF38BDF8))
                        .withStrokeWidth(2f)
                        .withYRange(fixedY))
                .addTrace(SweepTrace.of("ch2", "CH2", s2)
                        .withColor(Color.argb8(0xFFF472B6))
                        .withStrokeWidth(2f)
                        .withYRange(fixedY))
                .build();
        return CartesianChart.of(model);
    }

    @Override
    public void step(int frameIndex, long simTimeNanos) {
        @Nullable var s1 = ch1;
        @Nullable var s2 = ch2;
        if (s1 == null || s2 == null) return;
        for (int k = 0; k < 2; k++) {
            int i = sampleCursor++;
            s1.appendY(Math.sin(i * 0.05) * 0.75 + Math.cos(i * 0.17) * 0.15);
            s2.appendY(Math.cos(i * 0.04) * 0.65 - Math.sin(i * 0.13) * 0.20);
        }
    }

    @Override
    public void reset() {
        ch1 = null;
        ch2 = null;
        sampleCursor = 0;
    }
}
