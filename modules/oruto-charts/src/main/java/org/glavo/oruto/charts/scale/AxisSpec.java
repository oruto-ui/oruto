package org.glavo.oruto.charts.scale;

import java.util.Objects;
import java.util.function.DoubleFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable configuration describing one Cartesian axis scale, range policy, grid visibility, and labels.
@NotNullByDefault
public final class AxisSpec {
    /// Optional axis title string.
    private final String title;
    /// Coordinate scale implementation.
    private final AxisScale scale;
    /// Optional fixed domain range overriding autoscale.
    private final @Nullable AxisRange fixedRange;
    /// Fractional padding applied on both ends when autoscaling.
    private final double autoscalePadding;
    /// Whether major grid lines extend across the plot area.
    private final boolean showGridLines;
    /// Whether the zero baseline is emphasized when inside the domain.
    private final boolean showZeroLine;
    /// Whether coordinate direction is flipped relative to standard screen axes.
    private final boolean inverted;
    /// Optional custom tick and tooltip label formatter.
    private final @Nullable DoubleFunction<String> tickFormatter;
    /// Approximate target number of major ticks.
    private final int tickCountHint;

    /// Freezes all axis attributes.
    private AxisSpec(String title, AxisScale scale, @Nullable AxisRange fixedRange, double autoscalePadding,
                     boolean showGridLines, boolean showZeroLine, boolean inverted,
                     @Nullable DoubleFunction<String> tickFormatter, int tickCountHint) {
        this.title = Objects.requireNonNull(title, "title");
        this.scale = Objects.requireNonNull(scale, "scale");
        this.fixedRange = fixedRange;
        this.autoscalePadding = Math.max(0.0, autoscalePadding);
        this.showGridLines = showGridLines;
        this.showZeroLine = showZeroLine;
        this.inverted = inverted;
        this.tickFormatter = tickFormatter;
        this.tickCountHint = Math.max(2, tickCountHint);
    }

    /// Creates a default linear axis with the supplied title.
    public static AxisSpec of(String title) {
        return new AxisSpec(title, LinearScale.INSTANCE, null, 0.06, true, true, false, null, 6);
    }

    /// Creates a default untitled linear axis.
    public static AxisSpec linear() {
        return of("");
    }

    /// Creates a default axis using the supplied scale.
    public static AxisSpec of(String title, AxisScale scale) {
        return new AxisSpec(title, scale, null, 0.06, true, true, false, null, 6);
    }

    /// Axis title string (empty if none).
    public String title() { return title; }
    /// Coordinate scale.
    public AxisScale scale() { return scale; }
    /// Fixed domain range override, or null when autoscaling.
    public @Nullable AxisRange fixedRange() { return fixedRange; }
    /// Fractional padding added during autoscale.
    public double autoscalePadding() { return autoscalePadding; }
    /// Whether major grid lines are drawn.
    public boolean showGridLines() { return showGridLines; }
    /// Whether the zero baseline is highlighted.
    public boolean showZeroLine() { return showZeroLine; }
    /// Whether axis direction is inverted.
    public boolean inverted() { return inverted; }
    /// Optional custom tick formatter.
    public @Nullable DoubleFunction<String> tickFormatter() { return tickFormatter; }
    /// Hint for target major tick count.
    public int tickCountHint() { return tickCountHint; }

    /// Returns a copy with a new title.
    public AxisSpec title(String value) {
        return new AxisSpec(value, scale, fixedRange, autoscalePadding, showGridLines, showZeroLine, inverted, tickFormatter, tickCountHint);
    }

    /// Returns a copy with a new coordinate scale.
    public AxisSpec scale(AxisScale value) {
        return new AxisSpec(title, value, fixedRange, autoscalePadding, showGridLines, showZeroLine, inverted, tickFormatter, tickCountHint);
    }

    /// Returns a copy with an explicit fixed domain range (or {@code null} for autoscale).
    public AxisSpec fixedRange(@Nullable AxisRange value) {
        return new AxisSpec(title, scale, value, autoscalePadding, showGridLines, showZeroLine, inverted, tickFormatter, tickCountHint);
    }

    /// Returns a copy with a new autoscale padding fraction.
    public AxisSpec autoscalePadding(double value) {
        return new AxisSpec(title, scale, fixedRange, value, showGridLines, showZeroLine, inverted, tickFormatter, tickCountHint);
    }

    /// Returns a copy toggling major grid lines.
    public AxisSpec showGridLines(boolean value) {
        return new AxisSpec(title, scale, fixedRange, autoscalePadding, value, showZeroLine, inverted, tickFormatter, tickCountHint);
    }

    /// Returns a copy toggling the zero line.
    public AxisSpec showZeroLine(boolean value) {
        return new AxisSpec(title, scale, fixedRange, autoscalePadding, showGridLines, value, inverted, tickFormatter, tickCountHint);
    }

    /// Returns a copy toggling axis inversion.
    public AxisSpec inverted(boolean value) {
        return new AxisSpec(title, scale, fixedRange, autoscalePadding, showGridLines, showZeroLine, value, tickFormatter, tickCountHint);
    }

    /// Returns a copy using {@code formatter} for tick and tooltip labels.
    public AxisSpec tickFormatter(@Nullable DoubleFunction<String> formatter) {
        return new AxisSpec(title, scale, fixedRange, autoscalePadding, showGridLines, showZeroLine, inverted, formatter, tickCountHint);
    }

    /// Returns a copy adjusting the target major tick count hint.
    public AxisSpec tickCountHint(int count) {
        return new AxisSpec(title, scale, fixedRange, autoscalePadding, showGridLines, showZeroLine, inverted, tickFormatter, count);
    }
}
