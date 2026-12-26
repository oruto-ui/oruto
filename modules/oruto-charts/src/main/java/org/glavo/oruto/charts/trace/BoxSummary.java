package org.glavo.oruto.charts.trace;

import org.glavo.oruto.charts.data.DoubleColumn;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Precomputed five-number Tukey summary with mean and out-of-fence outliers for one {@link BoxPlotTrace} group.
@NotNullByDefault
public record BoxSummary(
        String label,
        double position,
        double whiskerLow,
        double q1,
        double median,
        double q3,
        double whiskerHigh,
        double mean,
        double @Unmodifiable [] outliers,
        int sampleCount) {

    /// Defensively copies the outlier array.
    public BoxSummary {
        Objects.requireNonNull(label, "label");
        outliers = outliers.clone();
    }

    /// Computes exact quartiles, Tukey fences ({@code 1.5 * IQR}), whiskers, mean, and outliers from {@code samples}.
    public static BoxSummary fromSamples(String label, double position, DoubleColumn samples) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(samples, "samples");
        int fc = samples.finiteCount();
        if (fc == 0) {
            return new BoxSummary(label, position, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, Double.NaN, new double[0], 0);
        }
        double[] sorted = new double[fc];
        int k = 0;
        double sum = 0.0;
        for (int i = 0; i < samples.size(); i++) {
            double v = samples.get(i);
            if (Double.isFinite(v)) {
                sorted[k++] = v;
                sum += v;
            }
        }
        Arrays.sort(sorted);
        double q1 = HistogramTrace.percentile(sorted, 0.25);
        double median = HistogramTrace.percentile(sorted, 0.50);
        double q3 = HistogramTrace.percentile(sorted, 0.75);
        double iqr = q3 - q1;
        double lowFence = q1 - 1.5 * iqr;
        double highFence = q3 + 1.5 * iqr;

        double whiskerLow = sorted[0];
        double whiskerHigh = sorted[fc - 1];
        for (double v : sorted) {
            if (v >= lowFence) {
                whiskerLow = v;
                break;
            }
        }
        for (int i = fc - 1; i >= 0; i--) {
            if (sorted[i] <= highFence) {
                whiskerHigh = sorted[i];
                break;
            }
        }
        int outCount = 0;
        for (double v : sorted) {
            if (v < lowFence || v > highFence) outCount++;
        }
        double[] out = new double[outCount];
        int ok = 0;
        for (double v : sorted) {
            if (v < lowFence || v > highFence) out[ok++] = v;
        }
        return new BoxSummary(label, position, whiskerLow, q1, median, q3, whiskerHigh,
                sum / fc, out, fc);
    }

    /// Compares all numeric fields including primitive outlier array contents.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof BoxSummary b
                && label.equals(b.label)
                && Double.compare(position, b.position) == 0
                && Double.compare(whiskerLow, b.whiskerLow) == 0
                && Double.compare(q1, b.q1) == 0
                && Double.compare(median, b.median) == 0
                && Double.compare(q3, b.q3) == 0
                && Double.compare(whiskerHigh, b.whiskerHigh) == 0
                && Double.compare(mean, b.mean) == 0
                && sampleCount == b.sampleCount
                && Arrays.equals(outliers, b.outliers);
    }

    /// Hashes all summary fields including outlier contents.
    @Override
    public int hashCode() {
        return 31 * Objects.hash(label, position, whiskerLow, q1, median, q3, whiskerHigh, mean, sampleCount)
                + Arrays.hashCode(outliers);
    }
}
