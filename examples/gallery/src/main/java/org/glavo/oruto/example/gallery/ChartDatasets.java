package org.glavo.oruto.example.gallery;

import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.data.TimeColumn;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Deterministic sample columns shared by the gallery charts.
@NotNullByDefault
final class ChartDatasets {
    /// Static helpers only.
    private ChartDatasets() {}

    /// Sample count for the dense telemetry waveform.
    private static final int DENSE_COUNT = 100_000;
    /// Sample count for the raw comparison waveform.
    private static final int RAW_COUNT = 10_000;

    /// Cached telemetry dataset.
    private static @Nullable TelemetryData telemetryCache;
    /// Cached linked dataset.
    private static @Nullable LinkedData linkedCache;
    /// Cached bubble dataset.
    private static @Nullable BubbleData bubbleCache;
    /// Cached finance dataset.
    private static @Nullable FinanceData financeCache;
    /// Cached stats dataset.
    private static @Nullable StatsData statsCache;
    /// Cached brush dataset.
    private static @Nullable BrushData brushCache;
    /// Cached contour dataset.
    private static @Nullable ContourData contourCache;

    /// Returns the shared waveforms and their overlays.
    static TelemetryData telemetry() {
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
        int @Unmodifiable [] spikeIdx = {14_250, 31_880, 48_900, 72_410, 88_120};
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

    /// Returns hourly samples over a single UTC day.
    static LinkedData linked() {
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

    /// Returns 72 labeled nodes for the bubble chart.
    static BubbleData bubbles() {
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

    /// Returns the price series and its derived indicators.
    static FinanceData finance() {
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

    /// Returns the sample distributions, including two outliers per backend.
    static StatsData stats() {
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
        @Unmodifiable List<String> names = List.of("CPU", "D3D11", "Vulkan", "Metal", "OpenGL", "WebGL2");
        double @Unmodifiable [] base = {14.2, 4.1, 3.8, 3.9, 5.4, 7.6};
        var groups = new ArrayList<DoubleColumn>(names.size());
        for (int g = 0; g < names.size(); g++) {
            double[] arr = new double[42];
            for (int i = 0; i < 40; i++) arr[i] = Math.max(1.0, base[g] + rng.nextGaussian() * (base[g] * 0.18));
            arr[40] = base[g] * 2.0;
            arr[41] = base[g] * 2.25;
            groups.add(DoubleColumn.ofUnsafe(arr));
        }
        return statsCache = new StatsData(cols, rows, DoubleColumn.ofUnsafe(z),
                DoubleColumn.ofUnsafe(ga), DoubleColumn.ofUnsafe(gb), names, List.copyOf(groups));
    }

    /// Returns two clusters for the linked selection demo.
    static BrushData brush() {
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

    /// Returns the surface values in row-major order.
    static ContourData contourData() {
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

    /// Dense and raw telemetry waveforms with anomaly markers.
    @NotNullByDefault
    record TelemetryData(DoubleColumn x, DoubleColumn y, DoubleColumn rawX, DoubleColumn rawY,
            DoubleColumn bandX, DoubleColumn bandLow, DoubleColumn bandHigh,
            DoubleColumn secX, DoubleColumn secY,
            DoubleColumn anomX, DoubleColumn anomY) {}

    /// Linked latency and request series.
    @NotNullByDefault
    record LinkedData(TimeColumn time, DoubleColumn p50, DoubleColumn p95,
            DoubleColumn reqGet, DoubleColumn reqPost) {}

    /// Workload samples and their dimensions.
    @NotNullByDefault
    record BubbleData(DoubleColumn x, DoubleColumn y, DoubleColumn size,
            DoubleColumn energy, CategoryColumn labels) {}

    /// Time series with price bands and volume.
    @NotNullByDefault
    record FinanceData(TimeColumn time, DoubleColumn open, DoubleColumn high,
            DoubleColumn low, DoubleColumn close, DoubleColumn volume,
            DoubleColumn sma20, DoubleColumn bbLow, DoubleColumn bbHigh) {}

    /// Heatmap, group and backend samples.
    @NotNullByDefault
    record StatsData(CategoryColumn heatCols, CategoryColumn heatRows, DoubleColumn heatZ,
            DoubleColumn groupA, DoubleColumn groupB,
            @Unmodifiable List<String> backendNames, @Unmodifiable List<DoubleColumn> backendSamples) {}

    /// Point pairs for linked brush selection.
    @NotNullByDefault
    record BrushData(DoubleColumn ax, DoubleColumn ay, DoubleColumn bx, DoubleColumn by) {}

    /// Samples of the contour grid.
    @NotNullByDefault
    record ContourData(DoubleColumn xs, DoubleColumn ys, DoubleColumn z) {}
}
