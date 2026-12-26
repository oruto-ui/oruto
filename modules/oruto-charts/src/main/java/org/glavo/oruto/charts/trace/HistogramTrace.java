package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable histogram trace with precomputed bin edges and heights so frames perform zero re-binning.
/// Also provides {@link #gaussianKde} using Silverman's rule-of-thumb bandwidth.
@NotNullByDefault
public final class HistogramTrace implements Trace {
    /// Monotonic fallback ID generator.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);
    /// Upper cap on fixed-width bin allocation to prevent accidental OOM on huge spans.
    private static final int MAX_FIXED_WIDTH_BINS = 100_000;

    /// Stable trace identifier.
    private final String id;
    /// Display name.
    private final String name;
    /// Backing sample column.
    private final DoubleColumn samples;
    /// Binning strategy.
    private final BinStrategy binStrategy;
    /// Normalization mode.
    private final HistogramNorm normalization;
    /// Optional explicit binning range lower bound ({@code NaN} for auto).
    private final double rangeMinOverride;
    /// Optional explicit binning range upper bound ({@code NaN} for auto).
    private final double rangeMaxOverride;
    /// Gap fraction between adjacent bars.
    private final float barGapFraction;
    /// Tip corner radius in logical pixels.
    private final float cornerRadius;
    /// Optional explicit series color.
    private final @Nullable Color color;
    /// Target vertical axis slot.
    private final YAxisSlot yAxis;
    /// Initial visibility flag.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;
    /// Fill opacity (defaults to {@code 0.78f} for crisp overlapping histograms).
    private final float opacity;

    /// Precomputed sorted bin edges (length {@code binCount + 1}).
    private final double[] binEdges;
    /// Precomputed normalized bin heights (length {@code binCount}).
    private final double[] binHeights;

    /// Freezes configuration and computes histogram bins once.
    private HistogramTrace(String id, String name, DoubleColumn samples, BinStrategy binStrategy,
                           HistogramNorm normalization, double rangeMinOverride, double rangeMaxOverride,
                           float barGapFraction, float cornerRadius, @Nullable Color color,
                           YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend, float opacity) {
        this(id, name, samples, binStrategy, normalization, rangeMinOverride, rangeMaxOverride,
                barGapFraction, cornerRadius, color, yAxis, initiallyVisible, showInLegend, opacity,
                computeBins(samples, binStrategy, normalization, rangeMinOverride, rangeMaxOverride));
    }

    /// Freezes configuration reusing precomputed bin arrays for style-only copies.
    private HistogramTrace(String id, String name, DoubleColumn samples, BinStrategy binStrategy,
                           HistogramNorm normalization, double rangeMinOverride, double rangeMaxOverride,
                           float barGapFraction, float cornerRadius, @Nullable Color color,
                           YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend, float opacity,
                           double[][] precomputed) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.samples = Objects.requireNonNull(samples, "samples");
        this.binStrategy = Objects.requireNonNull(binStrategy, "binStrategy");
        this.normalization = Objects.requireNonNull(normalization, "normalization");
        this.rangeMinOverride = rangeMinOverride;
        this.rangeMaxOverride = rangeMaxOverride;
        this.barGapFraction = Math.clamp(barGapFraction, 0f, 0.5f);
        this.cornerRadius = Math.max(0f, cornerRadius);
        this.color = color;
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);
        this.binEdges = precomputed[0];
        this.binHeights = precomputed[1];
    }

    /// Creates a histogram trace using Freedman-Diaconis auto binning and raw counts.
    public static HistogramTrace of(String name, DoubleColumn samples) {
        return new HistogramTrace("hist-" + NEXT_ID.getAndIncrement(), name, samples,
                BinStrategy.auto(), HistogramNorm.COUNT, Double.NaN, Double.NaN,
                0.06f, 2f, null, YAxisSlot.PRIMARY, true, true, 0.78f);
    }

    /// Computes a smooth Gaussian Kernel Density Estimate curve using Silverman's rule-of-thumb bandwidth.
    public static LineTrace gaussianKde(String name, DoubleColumn samples, int gridPoints) {
        Objects.requireNonNull(samples, "samples");
        int points = Math.max(8, gridPoints);
        double[] finite = extractFiniteSorted(samples);
        int n = finite.length;
        if (n < 2) {
            return LineTrace.of(name, DoubleColumn.EMPTY, DoubleColumn.EMPTY);
        }
        double mean = 0.0;
        for (double v : finite) mean += v;
        mean /= n;
        double var = 0.0;
        for (double v : finite) {
            double d = v - mean;
            var += d * d;
        }
        double std = Math.sqrt(var / (n - 1));
        if (!(std > 1e-12)) {
            std = Math.max(1e-6, (finite[n - 1] - finite[0]) * 0.25);
        }
        double h = 1.06 * std * Math.pow(n, -0.2);
        if (!(h > 1e-12)) h = 1.0;
        double invH = 1.0 / h;
        double coeff = 1.0 / (n * h * Math.sqrt(2.0 * Math.PI));

        double min = finite[0] - 2.0 * h;
        double max = finite[n - 1] + 2.0 * h;
        double step = (max - min) / (points - 1);
        double[] xs = new double[points];
        double[] ys = new double[points];
        for (int i = 0; i < points; i++) {
            double x = min + i * step;
            xs[i] = x;
            double sum = 0.0;
            for (int j = 0; j < n; j++) {
                double u = (x - finite[j]) * invH;
                if (u < -5.0 || u > 5.0) continue;
                sum += Math.exp(-0.5 * u * u);
            }
            ys[i] = coeff * sum;
        }
        return LineTrace.of(name, DoubleColumn.ofUnsafe(xs), DoubleColumn.ofUnsafe(ys))
                .interpolation(LineInterpolation.SMOOTH_MONOTONE);
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return color; }
    @Override public YAxisSlot yAxis() { return yAxis; }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return opacity; }
    @Override public int pointCount() { return binHeights.length; }

    /// Backing observation column.
    public DoubleColumn samples() { return samples; }
    /// Binning rule.
    public BinStrategy binStrategy() { return binStrategy; }
    /// Normalization mode.
    public HistogramNorm normalization() { return normalization; }
    /// Bar gap fraction between adjacent bins.
    public float barGapFraction() { return barGapFraction; }
    /// Rounded bar corner radius in logical pixels.
    public float cornerRadius() { return cornerRadius; }
    /// Number of computed bins.
    public int binCount() { return binHeights.length; }
    /// Lower edge of bin {@code index}.
    public double binLeft(int index) { return binEdges[index]; }
    /// Upper edge of bin {@code index}.
    public double binRight(int index) { return binEdges[index + 1]; }
    /// Normalized height of bin {@code index}.
    public double binValue(int index) { return binHeights[index]; }

    /// Minimum binned X edge, or {@code NaN} if empty.
    public double minEdge() { return binEdges.length > 0 ? binEdges[0] : Double.NaN; }
    /// Maximum binned X edge, or {@code NaN} if empty.
    public double maxEdge() { return binEdges.length > 0 ? binEdges[binEdges.length - 1] : Double.NaN; }

    /// Returns a copy with an explicit stable trace ID.
    public HistogramTrace id(String value) {
        return new HistogramTrace(value, name, samples, binStrategy, normalization, rangeMinOverride, rangeMaxOverride,
                barGapFraction, cornerRadius, color, yAxis, initiallyVisible, showInLegend, opacity, cachedBins());
    }

    /// Returns a copy using the requested binning strategy.
    public HistogramTrace bins(BinStrategy strategy) {
        return new HistogramTrace(id, name, samples, strategy, normalization, rangeMinOverride, rangeMaxOverride,
                barGapFraction, cornerRadius, color, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy using the requested normalization mode.
    public HistogramTrace normalization(HistogramNorm value) {
        return new HistogramTrace(id, name, samples, binStrategy, value, rangeMinOverride, rangeMaxOverride,
                barGapFraction, cornerRadius, color, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy clamping binning to {@code [min, max]}.
    public HistogramTrace range(double min, double max) {
        if (!Double.isFinite(min) || !Double.isFinite(max) || !(max > min)) {
            throw new IllegalArgumentException("Invalid histogram range: [" + min + ", " + max + "]");
        }
        return new HistogramTrace(id, name, samples, binStrategy, normalization, min, max,
                barGapFraction, cornerRadius, color, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy adjusting inter-bar gap fraction in {@code [0, 0.5]}.
    public HistogramTrace barGapFraction(float fraction) {
        return new HistogramTrace(id, name, samples, binStrategy, normalization, rangeMinOverride, rangeMaxOverride,
                fraction, cornerRadius, color, yAxis, initiallyVisible, showInLegend, opacity, cachedBins());
    }

    /// Returns a copy adjusting rounded bar corner radius in logical pixels.
    public HistogramTrace cornerRadius(float px) {
        return new HistogramTrace(id, name, samples, binStrategy, normalization, rangeMinOverride, rangeMaxOverride,
                barGapFraction, px, color, yAxis, initiallyVisible, showInLegend, opacity, cachedBins());
    }

    /// Returns a copy overriding the series color.
    public HistogramTrace color(@Nullable Color value) {
        return new HistogramTrace(id, name, samples, binStrategy, normalization, rangeMinOverride, rangeMaxOverride,
                barGapFraction, cornerRadius, value, yAxis, initiallyVisible, showInLegend, opacity, cachedBins());
    }

    /// Returns a copy binding to {@code slot}.
    public HistogramTrace yAxis(YAxisSlot slot) {
        return new HistogramTrace(id, name, samples, binStrategy, normalization, rangeMinOverride, rangeMaxOverride,
                barGapFraction, cornerRadius, color, slot, initiallyVisible, showInLegend, opacity, cachedBins());
    }

    /// Returns a copy setting initial visibility.
    public HistogramTrace visible(boolean value) {
        return new HistogramTrace(id, name, samples, binStrategy, normalization, rangeMinOverride, rangeMaxOverride,
                barGapFraction, cornerRadius, color, yAxis, value, showInLegend, opacity, cachedBins());
    }

    /// Returns a copy controlling legend inclusion.
    public HistogramTrace showInLegend(boolean value) {
        return new HistogramTrace(id, name, samples, binStrategy, normalization, rangeMinOverride, rangeMaxOverride,
                barGapFraction, cornerRadius, color, yAxis, initiallyVisible, value, opacity, cachedBins());
    }

    /// Returns a copy setting opacity clamped to {@code [0, 1]}.
    public HistogramTrace opacity(float value) {
        return new HistogramTrace(id, name, samples, binStrategy, normalization, rangeMinOverride, rangeMaxOverride,
                barGapFraction, cornerRadius, color, yAxis, initiallyVisible, showInLegend, value, cachedBins());
    }

    /// Wraps immutable precomputed bin arrays for zero-recompute style copies.
    private double[][] cachedBins() {
        return new double[][]{binEdges, binHeights};
    }

    /// Computes bin edges and normalized heights from finite samples in a single sort pass.
    private static double[][] computeBins(DoubleColumn samples, BinStrategy strategy, HistogramNorm norm,
                                          double minOverride, double maxOverride) {
        double[] finite = extractFiniteSorted(samples);
        int n = finite.length;
        if (n == 0) {
            return new double[][]{new double[0], new double[0]};
        }
        double min = Double.isFinite(minOverride) ? minOverride : finite[0];
        double max = Double.isFinite(maxOverride) ? maxOverride : finite[n - 1];
        if (!(max > min)) {
            double pad = min == 0.0 ? 0.5 : Math.abs(min) * 0.05;
            min -= pad;
            max += pad;
        }
        double span = max - min;
        int binCount = switch (strategy) {
            case BinStrategy.FixedCount fc -> fc.binCount();
            case BinStrategy.FixedWidth fw -> {
                double rawCount = Math.ceil(span / fw.binWidth());
                if (!Double.isFinite(rawCount) || rawCount > MAX_FIXED_WIDTH_BINS) {
                    yield MAX_FIXED_WIDTH_BINS;
                }
                yield Math.max(1, (int) rawCount);
            }
            case BinStrategy.Sturges ignored -> Math.max(1, (int) Math.ceil(Math.log(n) / Math.log(2.0) + 1.0));
            case BinStrategy.Auto ignored -> {
                double q1 = percentile(finite, 0.25);
                double q3 = percentile(finite, 0.75);
                double iqr = q3 - q1;
                if (iqr > 1e-12 && n > 1) {
                    double width = 2.0 * iqr * Math.pow(n, -1.0 / 3.0);
                    int est = (int) Math.ceil(span / width);
                    yield Math.clamp(est, 4, 200);
                }
                int sturges = (int) Math.ceil(Math.log(n) / Math.log(2.0) + 1.0);
                yield Math.clamp(sturges, 4, 200);
            }
        };

        double width = (strategy instanceof BinStrategy.FixedWidth fw && span / fw.binWidth() <= MAX_FIXED_WIDTH_BINS)
                ? fw.binWidth()
                : span / binCount;
        double[] edges = new double[binCount + 1];
        for (int i = 0; i <= binCount; i++) {
            edges[i] = min + i * width;
        }
        double[] counts = new double[binCount];
        int included = 0;
        for (double v : finite) {
            if (v < min || v > max) continue;
            int idx = (int) Math.floor((v - min) / width);
            if (idx < 0) idx = 0;
            else if (idx >= binCount) idx = binCount - 1;
            counts[idx] += 1.0;
            included++;
        }

        if (included > 0 && norm != HistogramNorm.COUNT) {
            double denom = norm == HistogramNorm.PROBABILITY ? included : (included * width);
            for (int i = 0; i < binCount; i++) {
                counts[i] /= denom;
            }
        }
        return new double[][]{edges, counts};
    }

    /// Extracts all finite observations into a sorted primitive array.
    private static double[] extractFiniteSorted(DoubleColumn samples) {
        int fc = samples.finiteCount();
        if (fc == 0) return new double[0];
        double[] out = new double[fc];
        int k = 0;
        for (int i = 0; i < samples.size(); i++) {
            double v = samples.get(i);
            if (Double.isFinite(v)) out[k++] = v;
        }
        Arrays.sort(out);
        return out;
    }

    /// Linearly interpolated percentile over a non-empty sorted array.
    static double percentile(double[] sorted, double p) {
        if (sorted.length == 1) return sorted[0];
        double pos = p * (sorted.length - 1);
        int lo = (int) Math.floor(pos);
        int hi = Math.min(sorted.length - 1, lo + 1);
        double f = pos - lo;
        return sorted[lo] + (sorted[hi] - sorted[lo]) * f;
    }
}
