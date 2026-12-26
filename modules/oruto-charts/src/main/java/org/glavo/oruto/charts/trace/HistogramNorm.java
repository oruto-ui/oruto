package org.glavo.oruto.charts.trace;

import org.jetbrains.annotations.NotNullByDefault;

/// Normalization mode applied to histogram bin counts.
@NotNullByDefault
public enum HistogramNorm {
    /// Raw observation count per bin.
    COUNT,
    /// Relative frequency summing to {@code 1.0}.
    PROBABILITY,
    /// Probability density whose integral {@code sum(height * width)} equals {@code 1.0}.
    DENSITY
}
