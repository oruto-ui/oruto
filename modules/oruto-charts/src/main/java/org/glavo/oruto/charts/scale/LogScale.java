package org.glavo.oruto.charts.scale;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Logarithmic coordinate scale returning {@code NaN} for non-positive domain values.
@NotNullByDefault
public final class LogScale implements AxisScale {
    /// Shared base-10 logarithmic scale.
    private static final LogScale BASE_10 = new LogScale(10.0);

    /// Logarithm base ({@code > 1}).
    private final double base;
    /// Cached {@code Math.log(base)}.
    private final double lnBase;

    /// Constructs a validated logarithmic scale.
    private LogScale(double base) {
        if (!Double.isFinite(base) || !(base > 1.0)) {
            throw new IllegalArgumentException("Log base must be finite and > 1: " + base);
        }
        this.base = base;
        this.lnBase = Math.log(base);
    }

    /// Returns the shared base-10 logarithmic scale.
    public static LogScale base10() {
        return BASE_10;
    }

    /// Creates a logarithmic scale with the requested base ({@code > 1}).
    public static LogScale of(double base) {
        return base == 10.0 ? BASE_10 : new LogScale(base);
    }

    /// Returns the logarithm base.
    public double base() {
        return base;
    }

    /// Maps positive domain values logarithmically onto {@code [0, 1]}; returns {@code NaN} for {@code <= 0}.
    @Override
    public double toNormalized(double value, AxisRange range) {
        if (!(value > 0.0) || !Double.isFinite(value) || !(range.min() > 0.0) || !(range.max() > 0.0)) {
            return Double.NaN;
        }
        double lo = Math.log(range.min());
        double hi = Math.log(range.max());
        double span = hi - lo;
        return span > 0.0 ? (Math.log(value) - lo) / span : Double.NaN;
    }

    /// Inverts a normalized position exponentially into positive domain coordinates.
    @Override
    public double fromNormalized(double t, AxisRange range) {
        double safeMin = range.min() > 0.0 ? range.min() : 1e-6;
        double safeMax = range.max() > safeMin ? range.max() : safeMin * base;
        double lo = Math.log(safeMin);
        double hi = Math.log(safeMax);
        return Math.exp(lo + t * (hi - lo));
    }

    /// Emits integer powers of {@link #base} as major ticks, with decade-subdivision minor ticks for base 10.
    @Override
    public @Unmodifiable List<AxisTick> generateTicks(AxisRange range, int targetCount, Locale locale,
                                                      @Nullable DoubleFunction<String> customFormatter) {
        double safeMin = Math.max(1e-300, range.min());
        double safeMax = Math.max(safeMin * 1.0001, range.max());
        int expMin = (int) Math.floor(Math.log(safeMin) / lnBase);
        int expMax = (int) Math.ceil(Math.log(safeMax) / lnBase);
        int totalDecades = Math.max(1, expMax - expMin);
        int stride = Math.max(1, (int) Math.ceil((double) totalDecades / Math.max(2, targetCount)));

        var ticks = new ArrayList<AxisTick>(totalDecades * 4 + 4);
        for (int e = expMin; e <= expMax && ticks.size() < 256; e++) {
            double majorVal = Math.pow(base, e);
            if (!Double.isFinite(majorVal) || majorVal <= 0.0) continue;
            if ((e - expMin) % stride == 0 && majorVal >= safeMin * (1.0 - 1e-9) && majorVal <= safeMax * (1.0 + 1e-9)) {
                String label = customFormatter != null ? customFormatter.apply(majorVal) : formatPower(majorVal, e);
                ticks.add(new AxisTick(majorVal, label, true));
            }
            if (base == 10.0 && totalDecades <= 8) {
                for (int m = 2; m <= 9; m++) {
                    double minorVal = majorVal * m;
                    if (minorVal > safeMin && minorVal < safeMax && Double.isFinite(minorVal)) {
                        ticks.add(new AxisTick(minorVal, "", false));
                    }
                }
            }
        }
        if (ticks.isEmpty()) {
            double mid = Math.sqrt(safeMin * safeMax);
            String label = customFormatter != null ? customFormatter.apply(mid) : LinearScale.formatCompact(mid, safeMax - safeMin, locale);
            ticks.add(new AxisTick(mid, label, true));
        }
        return List.copyOf(ticks);
    }

    /// Formats a logarithmic tick value concisely.
    private String formatPower(double value, int exp) {
        if (base == 10.0) {
            if (exp >= -3 && exp <= 5) {
                return LinearScale.formatCompact(value, value, Locale.ROOT);
            }
            return "1e" + exp;
        }
        return LinearScale.formatCompact(value, value, Locale.ROOT);
    }

    /// Zooms logarithmically around {@code anchor} while guaranteeing positive bounds.
    @Override
    public AxisRange zoomRange(AxisRange range, double anchor, double factor) {
        double safeMin = range.min() > 0.0 ? range.min() : 1e-6;
        double safeMax = range.max() > safeMin ? range.max() : safeMin * base;
        var safe = new AxisRange(safeMin, safeMax);
        double a = toNormalized(anchor, safe);
        if (!Double.isFinite(a)) a = 0.5;
        double lo = fromNormalized(a + (0.0 - a) * factor, safe);
        double hi = fromNormalized(a + (1.0 - a) * factor, safe);
        if (!Double.isFinite(lo) || !Double.isFinite(hi) || !(lo > 0.0) || !(hi > lo)) return safe;
        return new AxisRange(lo, hi);
    }
}
