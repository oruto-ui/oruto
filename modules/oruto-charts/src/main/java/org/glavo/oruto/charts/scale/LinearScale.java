package org.glavo.oruto.charts.scale;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Linear coordinate scale using Heckbert/Wilkinson nice numbers ({@code 1, 2, 2.5, 5 * 10^k}).
@NotNullByDefault
public final class LinearScale implements AxisScale {
    /// Shared singleton linear scale.
    public static final LinearScale INSTANCE = new LinearScale();

    /// Use {@link #INSTANCE}.
    private LinearScale() {}

    /// Maps linearly onto {@code [0, 1]}.
    @Override
    public double toNormalized(double value, AxisRange range) {
        if (!Double.isFinite(value)) return Double.NaN;
        return (value - range.min()) / range.span();
    }

    /// Inverts linearly from normalized coordinates.
    @Override
    public double fromNormalized(double t, AxisRange range) {
        return range.min() + t * range.span();
    }

    /// Generates evenly spaced nice ticks covering {@code range}.
    @Override
    public @Unmodifiable List<AxisTick> generateTicks(AxisRange range, int targetCount, Locale locale,
                                                      @Nullable DoubleFunction<String> customFormatter) {
        int count = Math.max(2, targetCount);
        double span = range.span();
        double rawStep = span / (count - 1);
        double step = niceStep(rawStep);
        if (!(step > 0.0) || !Double.isFinite(step)) {
            return List.of(new AxisTick(range.min(), format(range.min(), span, locale, customFormatter), true));
        }

        double first = Math.ceil((range.min() - step * 1e-9) / step) * step;
        double last = range.max() + step * 1e-9;
        var ticks = new ArrayList<AxisTick>(count + 4);
        int safety = 0;
        for (double v = first; v <= last && safety < 256; v += step, safety++) {
            double clean = Math.abs(v) < step * 1e-10 ? 0.0 : v;
            ticks.add(new AxisTick(clean, format(clean, step, locale, customFormatter), true));
        }
        if (ticks.isEmpty()) {
            double mid = range.center();
            ticks.add(new AxisTick(mid, format(mid, span, locale, customFormatter), true));
        }
        return List.copyOf(ticks);
    }

    /// Formats a value using {@code customFormatter} or compact locale-independent trimming.
    private static String format(double value, double step, Locale locale,
                                 @Nullable DoubleFunction<String> customFormatter) {
        return customFormatter != null ? customFormatter.apply(value) : formatCompact(value, step, locale);
    }

    /// Rounds {@code rawStep} to the nearest pleasing multiple in {@code {1, 2, 2.5, 5, 10} * 10^k}.
    public static double niceStep(double rawStep) {
        if (!(rawStep > 0.0) || !Double.isFinite(rawStep)) return 1.0;
        double exp = Math.floor(Math.log10(rawStep));
        double pow = Math.pow(10.0, exp);
        double frac = rawStep / pow;
        double nice;
        if (frac <= 1.2) nice = 1.0;
        else if (frac <= 2.2) nice = 2.0;
        else if (frac <= 3.0) nice = 2.5;
        else if (frac <= 7.0) nice = 5.0;
        else nice = 10.0;
        return nice * pow;
    }

    /// Formats numeric tick labels compactly, trimming trailing zeros and using scientific notation for extremes.
    public static String formatCompact(double value, double stepHint, Locale locale) {
        if (!Double.isFinite(value)) return "";
        if (value == 0.0) return "0";
        double abs = Math.abs(value);
        if (abs >= 1e6 || abs < 1e-4) {
            return String.format(Locale.ROOT, "%.2e", value)
                    .replaceAll("(\\.\\d*?[1-9])0+e", "$1e")
                    .replaceAll("\\.0+e", "e");
        }
        double ref = Math.max(Math.abs(stepHint), 1e-9);
        int decimals = 0;
        if (ref < 1.0) {
            decimals = Math.min(6, (int) Math.ceil(-Math.log10(ref)) + 1);
        } else if (Math.abs(value - Math.rint(value)) > 1e-6) {
            decimals = abs < 10.0 ? 2 : 1;
        }
        String formatted = String.format(Locale.ROOT, "%." + decimals + "f", value);
        if (formatted.indexOf('.') >= 0) {
            int end = formatted.length();
            while (end > 0 && formatted.charAt(end - 1) == '0') end--;
            if (end > 0 && formatted.charAt(end - 1) == '.') end--;
            formatted = formatted.substring(0, end);
        }
        if ("-0".equals(formatted)) return "0";
        return formatted;
    }
}
