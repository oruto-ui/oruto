package org.glavo.oruto.benchmarks;

import org.glavo.oruto.charts.data.DataDecimator;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.geometry.StrokeExpander;
import org.glavo.oruto.scene.strips.LineBuffer;
import org.glavo.oruto.scene.strips.StripRasterizer;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.openjdk.jmh.annotations.*;

/// Measures uncached strip rasterization of the gallery's oscillating telemetry stroke.
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 2, time = 2)
@Measurement(iterations = 3, time = 2)
@Fork(1)
@NotNullByDefault
public class ChartStrokeBenchmark {
    /// Gallery orientation, transposed control and a short series below the decimation threshold.
    @Param({"horizontal", "vertical", "small"})
    public String series = "horizontal";
    /// Reused workspace for the measured operation.
    private final StripRasterizer strips = new StripRasterizer();
    /// Device edges prepared outside the timed loop.
    private final LineBuffer lines = new LineBuffer();

    /// Reproduces the 803-bucket plot at 150% scale, including its five latency spikes.
    @Setup
    public void prepare() {
        int n = series.equals("small") ? 64 : 100_000;
        double[] xs = new double[n], ys = new double[n];
        var random = new Random(36_001L);
        for (int i = 0; i < n; i++) {
            double t = i * (1000.0 / n);
            xs[i] = t;
            ys[i] = 42 + Math.sin(t * 0.07) * 14 + Math.cos(t * 0.29) * 6.5 + (random.nextDouble() - 0.5) * 4.5;
        }
        if (n == 100_000) {
            ys[14_250] = 94.5;
            ys[31_880] = 86;
            ys[48_900] = 102;
            ys[72_410] = 89.2;
            ys[88_120] = 97.4;
        }
        var x = DoubleColumn.ofUnsafe(xs);
        var y = DoubleColumn.ofUnsafe(ys);
        var xr = AxisRange.safe(0, 1000).padded(0.06);
        var yr = AxisRange.safe(y.min(), y.max()).padded(0.06);
        int @Unmodifiable [] indices = DataDecimator.minMaxBuckets(x, y, xr.min(), xr.max(), 803);
        var path = Path.builder();
        for (int i : indices) {
            float px = (float) (62 + (x.get(i) - xr.min()) / (xr.max() - xr.min()) * 802.6667f);
            float py = (float) (292 - (y.get(i) - yr.min()) / (yr.max() - yr.min()) * 210.8f);
            if (i == indices[0]) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        var flat = new PathFlattener();
        if (series.equals("vertical")) {
            lines.reset(0, 0, 1230, 1860);
            flat.begin(0, 1.5, 320, 1.5, 0, 400, 0.003f, true, lines);
        } else {
            lines.reset(0, 0, 1860, 1230);
            flat.begin(1.5, 0, 400, 0, 1.5, 320, 0.003f, true, lines);
        }
        var curve = path.build();
        lines.enableAdaptiveSweep(curve.verbCount());
        StrokeExpander.expand(curve, Stroke.width(1.5f).capRound().joinRound(), 0.05f / 1.5f, flat);
        flat.finish();
    }

    /// Resolves the stroke's nonzero winding and integrates its coverage.
    @Benchmark
    public int rasterize() {
        strips.reset();
        strips.append(lines, FillRule.NON_ZERO);
        return strips.alphaByteCount();
    }
}
