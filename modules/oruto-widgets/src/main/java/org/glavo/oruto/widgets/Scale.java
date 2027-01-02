package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.DoubleFunction;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link ScaleWidget}.
@NotNullByDefault
public final class Scale extends AbstractWidgetSpec<Scale> {
    /// Inclusive lower bound.
    private final double min;
    /// Inclusive upper bound.
    private final double max;
    /// Optional orientation mode.
    private final @Nullable ScaleMode mode;
    /// Optional arc start angle in degrees for circular scales.
    private final @Nullable Float startDegrees;
    /// Optional arc sweep angle in degrees for circular scales.
    private final @Nullable Float sweepDegrees;
    /// Optional explicit major tick count.
    private final @Nullable Integer majorTicks;
    /// Optional explicit major tick spacing.
    private final @Nullable Double majorStep;
    /// Optional minor tick count per major interval.
    private final @Nullable Integer minorTicksPerMajor;
    /// Optional label visibility toggle.
    private final @Nullable Boolean showLabels;
    /// Optional major tick label formatter.
    private final @Nullable DoubleFunction<String> labelFormatter;
    /// Immutable list of colored/toned range sections.
    private final @Unmodifiable List<ScaleSection> sections;
    /// Immutable list of reactive value indicators.
    private final @Unmodifiable List<ScaleIndicator> indicators;
    /// Optional base track stroke width in logical dp.
    private final @Nullable Float trackWidth;
    /// Optional control size tier.
    private final @Nullable ControlSize size;

    /// Full immutable constructor.
    private Scale(
            WidgetModifiers modifiers,
            double min,
            double max,
            @Nullable ScaleMode mode,
            @Nullable Float startDegrees,
            @Nullable Float sweepDegrees,
            @Nullable Integer majorTicks,
            @Nullable Double majorStep,
            @Nullable Integer minorTicksPerMajor,
            @Nullable Boolean showLabels,
            @Nullable DoubleFunction<String> labelFormatter,
            @Unmodifiable List<ScaleSection> sections,
            @Unmodifiable List<ScaleIndicator> indicators,
            @Nullable Float trackWidth,
            @Nullable ControlSize size
    ) {
        super(modifiers);
        this.min = min;
        this.max = max;
        this.mode = mode;
        this.startDegrees = startDegrees;
        this.sweepDegrees = sweepDegrees;
        this.majorTicks = majorTicks;
        this.majorStep = majorStep;
        this.minorTicksPerMajor = minorTicksPerMajor;
        this.showLabels = showLabels;
        this.labelFormatter = labelFormatter;
        this.sections = sections;
        this.indicators = indicators;
        this.trackWidth = trackWidth;
        this.size = size;
    }

    /// Creates a scale spec covering {@code [min, max]}.
    public static Scale of(double min, double max) {
        if (!(max > min) || !Double.isFinite(max - min)) {
            throw new IllegalArgumentException("Invalid scale range: [" + min + ", " + max + "]");
        }
        return new Scale(WidgetModifiers.EMPTY, min, max, null, null, null, null, null,
                null, null, null, List.of(), List.of(), null, null);
    }

    @Override
    protected Scale withModifiers(WidgetModifiers next) {
        return new Scale(next, min, max, mode, startDegrees, sweepDegrees, majorTicks, majorStep,
                minorTicksPerMajor, showLabels, labelFormatter, sections, indicators, trackWidth, size);
    }

    /// Returns a copy selecting the layout and tick placement mode.
    public Scale mode(ScaleMode mode) {
        return new Scale(modifiers, min, max, Objects.requireNonNull(mode, "mode"), startDegrees, sweepDegrees,
                majorTicks, majorStep, minorTicksPerMajor, showLabels, labelFormatter, sections, indicators,
                trackWidth, size);
    }

    /// Returns a copy updating the value bounds {@code [min, max]}.
    public Scale range(double min, double max) {
        if (!(max > min) || !Double.isFinite(max - min)) {
            throw new IllegalArgumentException("Invalid scale range: [" + min + ", " + max + "]");
        }
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, majorTicks, majorStep,
                minorTicksPerMajor, showLabels, labelFormatter, sections, indicators, trackWidth, size);
    }

    /// Returns a copy configuring the circular arc start and sweep angles in degrees.
    public Scale angleRange(float startDegrees, float sweepDegrees) {
        if (!Float.isFinite(startDegrees) || !Float.isFinite(sweepDegrees)
                || sweepDegrees == 0f || Math.abs(sweepDegrees) > 360f) {
            throw new IllegalArgumentException("Invalid angle range: start=" + startDegrees + ", sweep=" + sweepDegrees);
        }
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, majorTicks, majorStep,
                minorTicksPerMajor, showLabels, labelFormatter, sections, indicators, trackWidth, size);
    }

    /// Returns a copy setting the total major tick count (at least {@code 2}).
    public Scale majorTicks(int count) {
        if (count < 2) throw new IllegalArgumentException("majorTicks must be >= 2: " + count);
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, count, null,
                minorTicksPerMajor, showLabels, labelFormatter, sections, indicators, trackWidth, size);
    }

    /// Returns a copy computing major tick positions at {@code min + k * step}.
    public Scale majorStep(double step) {
        if (!Double.isFinite(step) || step <= 0.0) {
            throw new IllegalArgumentException("majorStep must be finite and > 0: " + step);
        }
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, null, step,
                minorTicksPerMajor, showLabels, labelFormatter, sections, indicators, trackWidth, size);
    }

    /// Returns a copy setting the number of minor ticks rendered between adjacent major ticks.
    public Scale minorTicksPerMajor(int count) {
        if (count < 0) throw new IllegalArgumentException("minorTicksPerMajor must be >= 0: " + count);
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, majorTicks, majorStep,
                count, showLabels, labelFormatter, sections, indicators, trackWidth, size);
    }

    /// Returns a copy toggling major tick label visibility.
    public Scale showLabels(boolean show) {
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, majorTicks, majorStep,
                minorTicksPerMajor, show, labelFormatter, sections, indicators, trackWidth, size);
    }

    /// Returns a copy customizing the major tick label formatter.
    public Scale labelFormatter(DoubleFunction<String> formatter) {
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, majorTicks, majorStep,
                minorTicksPerMajor, showLabels, Objects.requireNonNull(formatter, "formatter"),
                sections, indicators, trackWidth, size);
    }

    /// Returns a copy replacing the colored/toned alert sections.
    public Scale sections(List<ScaleSection> sections) {
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, majorTicks, majorStep,
                minorTicksPerMajor, showLabels, labelFormatter, List.copyOf(sections), indicators, trackWidth, size);
    }

    /// Returns a copy binding a single reactive needle indicator.
    public Scale indicator(ReadableDoubleSignal value) {
        return indicators(List.of(ScaleIndicator.needle(value)));
    }

    /// Returns a copy replacing the reactive indicator list.
    public Scale indicators(List<ScaleIndicator> indicators) {
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, majorTicks, majorStep,
                minorTicksPerMajor, showLabels, labelFormatter, sections, List.copyOf(indicators), trackWidth, size);
    }

    /// Returns a copy setting the base track stroke width in logical dp.
    public Scale trackWidth(float width) {
        if (!Float.isFinite(width) || width <= 0f) {
            throw new IllegalArgumentException("trackWidth must be finite and > 0: " + width);
        }
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, majorTicks, majorStep,
                minorTicksPerMajor, showLabels, labelFormatter, sections, indicators, width, size);
    }

    /// Returns a copy selecting the control size tier.
    public Scale size(ControlSize size) {
        return new Scale(modifiers, min, max, mode, startDegrees, sweepDegrees, majorTicks, majorStep,
                minorTicksPerMajor, showLabels, labelFormatter, sections, indicators, trackWidth,
                Objects.requireNonNull(size, "size"));
    }

    /// Returns the configured lower bound.
    double min() { return min; }

    /// Returns the configured upper bound.
    double max() { return max; }

    /// Materializes a {@link ScaleWidget} matching this immutable spec.
    public ScaleWidget createScaleWidget() {
        var widget = ScaleWidget.of(min, max);
        if (mode != null) widget.mode(mode);
        if (startDegrees != null && sweepDegrees != null) widget.angleRange(startDegrees, sweepDegrees);
        if (majorTicks != null) widget.majorTicks(majorTicks);
        if (majorStep != null) widget.majorStep(majorStep);
        if (minorTicksPerMajor != null) widget.minorTicksPerMajor(minorTicksPerMajor);
        if (showLabels != null) widget.showLabels(showLabels);
        if (labelFormatter != null) widget.labelFormatter(labelFormatter);
        if (!sections.isEmpty()) widget.sections(sections);
        if (!indicators.isEmpty()) widget.indicators(indicators);
        if (trackWidth != null) widget.trackWidth(trackWidth);
        if (size != null) widget.size(size);
        return widget;
    }

    @Override
    protected Widget createWidget() {
        return createScaleWidget();
    }
}
