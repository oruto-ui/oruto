package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable statistical box-and-whisker trace displaying quartiles, Tukey whiskers, mean markers, and outliers.
@NotNullByDefault
public final class BoxPlotTrace implements Trace {
    /// Monotonic fallback ID generator.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /// Stable trace identifier.
    private final String id;
    /// Display name.
    private final String name;
    /// Ordered group summaries.
    private final @Unmodifiable List<BoxSummary> boxes;
    /// Width fraction relative to slot spacing.
    private final float boxWidthFraction;
    /// Whether mean diamond markers are drawn inside each box.
    private final boolean showMean;
    /// Whether out-of-fence outlier circles are drawn.
    private final boolean showOutliers;
    /// Fill alpha multiplier inside the IQR box.
    private final float fillAlpha;
    /// Optional explicit series color.
    private final @Nullable Color color;
    /// Target vertical axis slot.
    private final YAxisSlot yAxis;
    /// Initial visibility flag.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;
    /// Overall opacity in {@code [0, 1]}.
    private final float opacity;

    /// Constructs a frozen box plot trace.
    private BoxPlotTrace(String id, String name, List<BoxSummary> boxes, float boxWidthFraction,
                         boolean showMean, boolean showOutliers, float fillAlpha, @Nullable Color color,
                         YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend, float opacity) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.boxes = List.copyOf(Objects.requireNonNull(boxes, "boxes"));
        this.boxWidthFraction = Math.clamp(boxWidthFraction, 0.1f, 0.9f);
        this.showMean = showMean;
        this.showOutliers = showOutliers;
        this.fillAlpha = Math.clamp(fillAlpha, 0f, 1f);
        this.color = color;
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);
    }

    /// Creates a box plot trace from precomputed {@link BoxSummary} entries.
    public static BoxPlotTrace of(String name, List<BoxSummary> boxes) {
        return new BoxPlotTrace("box-" + NEXT_ID.getAndIncrement(), name, boxes,
                0.52f, true, true, 0.28f, null, YAxisSlot.PRIMARY, true, true, 1f);
    }

    /// Creates a box plot trace by computing Tukey summaries from parallel label and sample-group lists.
    public static BoxPlotTrace fromGroups(String name, List<String> labels, List<DoubleColumn> sampleGroups) {
        Objects.requireNonNull(labels, "labels");
        Objects.requireNonNull(sampleGroups, "sampleGroups");
        if (labels.size() != sampleGroups.size()) {
            throw new IllegalArgumentException("labels and sampleGroups must have identical lengths");
        }
        var list = new ArrayList<BoxSummary>(labels.size());
        for (int i = 0; i < labels.size(); i++) {
            list.add(BoxSummary.fromSamples(labels.get(i), i, sampleGroups.get(i)));
        }
        return of(name, list);
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return color; }
    @Override public YAxisSlot yAxis() { return yAxis; }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return opacity; }
    @Override public int pointCount() { return boxes.size(); }

    /// Immutable list of box summaries.
    public @Unmodifiable List<BoxSummary> boxes() { return boxes; }
    /// Box width fraction.
    public float boxWidthFraction() { return boxWidthFraction; }
    /// Whether mean diamonds are shown.
    public boolean showMean() { return showMean; }
    /// Whether outlier dots are shown.
    public boolean showOutliers() { return showOutliers; }
    /// IQR box fill alpha multiplier.
    public float fillAlpha() { return fillAlpha; }

    /// Returns a copy with an explicit stable trace ID.
    public BoxPlotTrace id(String value) {
        return new BoxPlotTrace(value, name, boxes, boxWidthFraction, showMean, showOutliers, fillAlpha,
                color, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy adjusting box width fraction in {@code [0.1, 0.9]}.
    public BoxPlotTrace boxWidthFraction(float fraction) {
        return new BoxPlotTrace(id, name, boxes, fraction, showMean, showOutliers, fillAlpha,
                color, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy toggling mean diamond markers.
    public BoxPlotTrace showMean(boolean show) {
        return new BoxPlotTrace(id, name, boxes, boxWidthFraction, show, showOutliers, fillAlpha,
                color, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy toggling outlier markers.
    public BoxPlotTrace showOutliers(boolean show) {
        return new BoxPlotTrace(id, name, boxes, boxWidthFraction, showMean, show, fillAlpha,
                color, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy adjusting IQR box fill alpha.
    public BoxPlotTrace fillAlpha(float alpha) {
        return new BoxPlotTrace(id, name, boxes, boxWidthFraction, showMean, showOutliers, alpha,
                color, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy overriding the series color.
    public BoxPlotTrace color(@Nullable Color value) {
        return new BoxPlotTrace(id, name, boxes, boxWidthFraction, showMean, showOutliers, fillAlpha,
                value, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy binding to {@code slot}.
    public BoxPlotTrace yAxis(YAxisSlot slot) {
        return new BoxPlotTrace(id, name, boxes, boxWidthFraction, showMean, showOutliers, fillAlpha,
                color, slot, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy setting initial visibility.
    public BoxPlotTrace visible(boolean value) {
        return new BoxPlotTrace(id, name, boxes, boxWidthFraction, showMean, showOutliers, fillAlpha,
                color, yAxis, value, showInLegend, opacity);
    }

    /// Returns a copy controlling legend inclusion.
    public BoxPlotTrace showInLegend(boolean value) {
        return new BoxPlotTrace(id, name, boxes, boxWidthFraction, showMean, showOutliers, fillAlpha,
                color, yAxis, initiallyVisible, value, opacity);
    }

    /// Returns a copy setting opacity clamped to {@code [0, 1]}.
    public BoxPlotTrace opacity(float value) {
        return new BoxPlotTrace(id, name, boxes, boxWidthFraction, showMean, showOutliers, fillAlpha,
                color, yAxis, initiallyVisible, showInLegend, value);
    }
}
