package org.glavo.oruto.charts.trace;

import org.jetbrains.annotations.NotNullByDefault;

/// Binning rule selecting histogram bin edges from finite numeric samples.
@NotNullByDefault
public sealed interface BinStrategy permits BinStrategy.Auto, BinStrategy.Sturges,
        BinStrategy.FixedCount, BinStrategy.FixedWidth {
    /// Freedman-Diaconis rule falling back to Sturges when IQR is zero, clamped to {@code [4, 200]} bins.
    @NotNullByDefault
    record Auto() implements BinStrategy {}

    /// Sturges' rule {@code ceil(log2(n) + 1)}.
    @NotNullByDefault
    record Sturges() implements BinStrategy {}

    /// Fixed number of equal-width bins.
    @NotNullByDefault
    record FixedCount(int binCount) implements BinStrategy {
        /// Requires at least one bin.
        public FixedCount {
            if (binCount <= 0) throw new IllegalArgumentException("binCount must be > 0");
        }
    }

    /// Fixed width per bin.
    @NotNullByDefault
    record FixedWidth(double binWidth) implements BinStrategy {
        /// Requires a strictly positive finite width.
        public FixedWidth {
            if (!Double.isFinite(binWidth) || !(binWidth > 0.0)) {
                throw new IllegalArgumentException("binWidth must be finite and > 0");
            }
        }
    }

    /// Shared Freedman-Diaconis auto strategy.
    BinStrategy AUTO = new Auto();
    /// Shared Sturges strategy.
    BinStrategy STURGES = new Sturges();

    /// Returns the Freedman-Diaconis auto strategy.
    static BinStrategy auto() {
        return AUTO;
    }

    /// Returns Sturges' rule strategy.
    static BinStrategy sturges() {
        return STURGES;
    }

    /// Creates a fixed bin-count strategy.
    static BinStrategy fixedCount(int binCount) {
        return new FixedCount(binCount);
    }

    /// Creates a fixed bin-width strategy.
    static BinStrategy fixedWidth(double binWidth) {
        return new FixedWidth(binWidth);
    }
}
