package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable financial/budget waterfall trace with precomputed cumulative bar spans and running totals.
@NotNullByDefault
public final class WaterfallTrace implements Trace {
    /// Monotonic fallback ID generator.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /// Stable trace identifier.
    private final String id;
    /// Series display name.
    private final String name;
    /// Bar X coordinates.
    private final DoubleColumn x;
    /// Optional categorical labels matching {@link #x}.
    private final @Nullable CategoryColumn labels;
    /// Input delta/absolute values.
    private final DoubleColumn values;
    /// Per-bar accumulation rules.
    private final @Unmodifiable List<WaterfallMeasure> measures;
    /// Optional bullish/increase color override (defaults to theme positive).
    private final @Nullable Color increasingColor;
    /// Optional bearish/decrease color override (defaults to theme negative).
    private final @Nullable Color decreasingColor;
    /// Optional total/summary color override (defaults to theme accent).
    private final @Nullable Color totalColor;
    /// Whether dashed horizontal connector lines join sequential bars.
    private final boolean showConnectors;
    /// Whether numeric delta/total captions render above or below bars.
    private final boolean showValues;
    /// Bar width fraction relative to slot spacing.
    private final float barWidthFraction;
    /// Rounded tip corner radius in logical pixels.
    private final float cornerRadius;
    /// Target vertical axis slot.
    private final YAxisSlot yAxis;
    /// Initial visibility.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;
    /// Opacity in {@code [0, 1]}.
    private final float opacity;

    /// Precomputed bar start values.
    private final double[] barStarts;
    /// Precomputed bar end values.
    private final double[] barEnds;
    /// Precomputed cumulative running totals after each bar.
    private final double[] runningTotals;

    /// Freezes configuration and precomputes exact cumulative bar geometry in one linear pass.
    private WaterfallTrace(String id, String name, DoubleColumn x, @Nullable CategoryColumn labels,
                           DoubleColumn values, List<WaterfallMeasure> measures,
                           @Nullable Color increasingColor, @Nullable Color decreasingColor, @Nullable Color totalColor,
                           boolean showConnectors, boolean showValues, float barWidthFraction, float cornerRadius,
                           YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend, float opacity) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.x = Objects.requireNonNull(x, "x");
        this.labels = labels;
        this.values = Objects.requireNonNull(values, "values");
        this.measures = List.copyOf(Objects.requireNonNull(measures, "measures"));
        int n = x.size();
        if (values.size() != n || this.measures.size() != n) {
            throw new IllegalArgumentException("Waterfall columns and measures must have identical lengths");
        }
        this.increasingColor = increasingColor;
        this.decreasingColor = decreasingColor;
        this.totalColor = totalColor;
        this.showConnectors = showConnectors;
        this.showValues = showValues;
        this.barWidthFraction = Math.clamp(barWidthFraction, 0.1f, 0.95f);
        this.cornerRadius = Math.max(0f, cornerRadius);
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);

        this.barStarts = new double[n];
        this.barEnds = new double[n];
        this.runningTotals = new double[n];
        double running = 0.0;
        for (int i = 0; i < n; i++) {
            double v = Double.isFinite(values.get(i)) ? values.get(i) : 0.0;
            switch (this.measures.get(i)) {
                case RELATIVE -> {
                    barStarts[i] = running;
                    running += v;
                    barEnds[i] = running;
                }
                case TOTAL -> {
                    barStarts[i] = 0.0;
                    barEnds[i] = running;
                }
                case ABSOLUTE -> {
                    barStarts[i] = 0.0;
                    running = v;
                    barEnds[i] = running;
                }
            }
            runningTotals[i] = running;
        }
    }

    /// Creates a waterfall trace over categorical labels.
    public static WaterfallTrace of(String name, CategoryColumn labels, DoubleColumn values,
                                    List<WaterfallMeasure> measures) {
        Objects.requireNonNull(labels, "labels");
        return new WaterfallTrace("wf-" + NEXT_ID.getAndIncrement(), name, labels.asDoubleColumn(), labels,
                values, measures, null, null, null, true, false, 0.62f, 3f,
                YAxisSlot.PRIMARY, true, true, 1f);
    }

    /// Creates a waterfall trace over numeric X coordinates.
    public static WaterfallTrace of(String name, DoubleColumn x, DoubleColumn values,
                                    List<WaterfallMeasure> measures) {
        return new WaterfallTrace("wf-" + NEXT_ID.getAndIncrement(), name, x, null,
                values, measures, null, null, null, true, false, 0.62f, 3f,
                YAxisSlot.PRIMARY, true, true, 1f);
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return totalColor; }
    @Override public YAxisSlot yAxis() { return yAxis; }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return opacity; }
    @Override public int pointCount() { return barStarts.length; }

    /// X coordinate column.
    public DoubleColumn x() { return x; }
    /// Optional category labels.
    public @Nullable CategoryColumn labels() { return labels; }
    /// Raw input values column.
    public DoubleColumn values() { return values; }
    /// Immutable accumulation measures.
    public @Unmodifiable List<WaterfallMeasure> measures() { return measures; }
    /// Optional positive delta color override.
    public @Nullable Color increasingColor() { return increasingColor; }
    /// Optional negative delta color override.
    public @Nullable Color decreasingColor() { return decreasingColor; }
    /// Optional summary total color override.
    public @Nullable Color totalColor() { return totalColor; }
    /// Whether dashed connectors link adjacent bars.
    public boolean showConnectors() { return showConnectors; }
    /// Whether formatted bar delta/total labels render on bars.
    public boolean showValues() { return showValues; }
    /// Bar width fraction.
    public float barWidthFraction() { return barWidthFraction; }
    /// Bar corner radius in logical pixels.
    public float cornerRadius() { return cornerRadius; }

    /// Precomputed start value of bar {@code index}.
    public double barStart(int index) { return barStarts[index]; }
    /// Precomputed end value of bar {@code index}.
    public double barEnd(int index) { return barEnds[index]; }
    /// Precomputed cumulative running total after bar {@code index}.
    public double runningTotal(int index) { return runningTotals[index]; }
    /// Accumulation measure of bar {@code index}.
    public WaterfallMeasure measure(int index) { return measures.get(index); }

    /// Freezes configuration reusing precomputed cumulative bar spans for style-only copies.
    private WaterfallTrace(String id, String name, DoubleColumn x, @Nullable CategoryColumn labels,
                           DoubleColumn values, @Unmodifiable List<WaterfallMeasure> measures,
                           @Nullable Color increasingColor, @Nullable Color decreasingColor, @Nullable Color totalColor,
                           boolean showConnectors, boolean showValues, float barWidthFraction, float cornerRadius,
                           YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend, float opacity,
                           double[] barStarts, double[] barEnds, double[] runningTotals) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.x = x;
        this.labels = labels;
        this.values = values;
        this.measures = measures;
        this.increasingColor = increasingColor;
        this.decreasingColor = decreasingColor;
        this.totalColor = totalColor;
        this.showConnectors = showConnectors;
        this.showValues = showValues;
        this.barWidthFraction = Math.clamp(barWidthFraction, 0.1f, 0.95f);
        this.cornerRadius = Math.max(0f, cornerRadius);
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);
        this.barStarts = barStarts;
        this.barEnds = barEnds;
        this.runningTotals = runningTotals;
    }

    /// Returns a copy with an explicit stable trace ID.
    public WaterfallTrace id(String value) {
        return new WaterfallTrace(value, name, x, labels, values, measures, increasingColor, decreasingColor,
                totalColor, showConnectors, showValues, barWidthFraction, cornerRadius,
                yAxis, initiallyVisible, showInLegend, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy overriding the increasing delta color.
    public WaterfallTrace increasingColor(@Nullable Color value) {
        return new WaterfallTrace(id, name, x, labels, values, measures, value, decreasingColor,
                totalColor, showConnectors, showValues, barWidthFraction, cornerRadius,
                yAxis, initiallyVisible, showInLegend, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy overriding the decreasing delta color.
    public WaterfallTrace decreasingColor(@Nullable Color value) {
        return new WaterfallTrace(id, name, x, labels, values, measures, increasingColor, value,
                totalColor, showConnectors, showValues, barWidthFraction, cornerRadius,
                yAxis, initiallyVisible, showInLegend, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy overriding the summary total color.
    public WaterfallTrace totalColor(@Nullable Color value) {
        return new WaterfallTrace(id, name, x, labels, values, measures, increasingColor, decreasingColor,
                value, showConnectors, showValues, barWidthFraction, cornerRadius,
                yAxis, initiallyVisible, showInLegend, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy toggling dashed horizontal connectors.
    public WaterfallTrace showConnectors(boolean show) {
        return new WaterfallTrace(id, name, x, labels, values, measures, increasingColor, decreasingColor,
                totalColor, show, showValues, barWidthFraction, cornerRadius,
                yAxis, initiallyVisible, showInLegend, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy toggling bar value labels.
    public WaterfallTrace showValues(boolean show) {
        return new WaterfallTrace(id, name, x, labels, values, measures, increasingColor, decreasingColor,
                totalColor, showConnectors, show, barWidthFraction, cornerRadius,
                yAxis, initiallyVisible, showInLegend, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy adjusting bar width fraction.
    public WaterfallTrace barWidthFraction(float fraction) {
        return new WaterfallTrace(id, name, x, labels, values, measures, increasingColor, decreasingColor,
                totalColor, showConnectors, showValues, fraction, cornerRadius,
                yAxis, initiallyVisible, showInLegend, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy adjusting tip corner radius.
    public WaterfallTrace cornerRadius(float px) {
        return new WaterfallTrace(id, name, x, labels, values, measures, increasingColor, decreasingColor,
                totalColor, showConnectors, showValues, barWidthFraction, px,
                yAxis, initiallyVisible, showInLegend, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy binding to {@code slot}.
    public WaterfallTrace yAxis(YAxisSlot slot) {
        return new WaterfallTrace(id, name, x, labels, values, measures, increasingColor, decreasingColor,
                totalColor, showConnectors, showValues, barWidthFraction, cornerRadius,
                slot, initiallyVisible, showInLegend, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy setting initial visibility.
    public WaterfallTrace visible(boolean value) {
        return new WaterfallTrace(id, name, x, labels, values, measures, increasingColor, decreasingColor,
                totalColor, showConnectors, showValues, barWidthFraction, cornerRadius,
                yAxis, value, showInLegend, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy controlling legend inclusion.
    public WaterfallTrace showInLegend(boolean value) {
        return new WaterfallTrace(id, name, x, labels, values, measures, increasingColor, decreasingColor,
                totalColor, showConnectors, showValues, barWidthFraction, cornerRadius,
                yAxis, initiallyVisible, value, opacity, barStarts, barEnds, runningTotals);
    }

    /// Returns a copy setting opacity clamped to {@code [0, 1]}.
    public WaterfallTrace opacity(float value) {
        return new WaterfallTrace(id, name, x, labels, values, measures, increasingColor, decreasingColor,
                totalColor, showConnectors, showValues, barWidthFraction, cornerRadius,
                yAxis, initiallyVisible, showInLegend, value, barStarts, barEnds, runningTotals);
    }
}
