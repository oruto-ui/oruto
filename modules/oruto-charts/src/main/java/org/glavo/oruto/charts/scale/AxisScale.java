package org.glavo.oruto.charts.scale;

import java.util.List;
import java.util.Locale;
import java.util.function.DoubleFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Maps numeric domain values onto normalized {@code [0, 1]} axis positions and generates readable ticks.
@NotNullByDefault
public sealed interface AxisScale permits LinearScale, LogScale, TimeScale, CategoryScale {
    /// Maps a domain value into normalized coordinates relative to {@code range}.
    /// Returns {@code NaN} when {@code value} lies outside the scale's mathematical domain.
    double toNormalized(double value, AxisRange range);

    /// Inverts a normalized position back into domain coordinates.
    double fromNormalized(double t, AxisRange range);

    /// Generates ordered major and optional minor ticks inside {@code range}.
    @Unmodifiable List<AxisTick> generateTicks(AxisRange range, int targetCount, Locale locale,
                                               @Nullable DoubleFunction<String> customFormatter);

    /// Formats a single domain coordinate for hover tooltips or cursor readouts.
    default String formatValue(double value, AxisRange range, Locale locale,
                               @Nullable DoubleFunction<String> customFormatter) {
        if (customFormatter != null) return customFormatter.apply(value);
        return LinearScale.formatCompact(value, range.span(), locale);
    }

    /// Computes a zoomed range in this scale's visual space around {@code anchor}.
    default AxisRange zoomRange(AxisRange range, double anchor, double factor) {
        double a = toNormalized(anchor, range);
        if (!Double.isFinite(a)) a = 0.5;
        double lo = fromNormalized(a + (0.0 - a) * factor, range);
        double hi = fromNormalized(a + (1.0 - a) * factor, range);
        if (!Double.isFinite(lo) || !Double.isFinite(hi) || !(hi - lo > 1e-12)) return range;
        return new AxisRange(lo, hi);
    }

    /// Translates a range by {@code deltaNormalized} fraction of its visual span.
    default AxisRange panNormalized(AxisRange range, double deltaNormalized) {
        double lo = fromNormalized(deltaNormalized, range);
        double hi = fromNormalized(1.0 + deltaNormalized, range);
        if (!Double.isFinite(lo) || !Double.isFinite(hi) || !(hi > lo)) return range;
        return new AxisRange(lo, hi);
    }
}
