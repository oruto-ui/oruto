package org.glavo.oruto.core.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.RangeSlider.Range;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link org.glavo.oruto.core.control.RangeSlider}.
@NotNullByDefault
public final class RangeSlider extends AbstractWidgetSpec<RangeSlider> {
    /// Domain bounds, quantization step, and uncontrolled initial endpoints.
    private final double min, max, step, initialLower, initialUpper;
    /// Optional external reactive range source.
    private final @Nullable ReadableSignal<Range> source;
    /// Optional unboxed external lower endpoint signal.
    private final @Nullable ReadableDoubleSignal lowerSource;
    /// Optional unboxed external upper endpoint signal.
    private final @Nullable ReadableDoubleSignal upperSource;
    /// Optional range change listener.
    private final @Nullable Consumer<Range> onChange;

    /// Full immutable constructor.
    private RangeSlider(
            WidgetModifiers modifiers,
            double min,
            double max,
            double step,
            double initialLower,
            double initialUpper,
            @Nullable ReadableSignal<Range> source,
            @Nullable ReadableDoubleSignal lowerSource,
            @Nullable ReadableDoubleSignal upperSource,
            @Nullable Consumer<Range> onChange
    ) {
        super(modifiers);
        this.min = min;
        this.max = max;
        this.step = step;
        this.initialLower = initialLower;
        this.initialUpper = initialUpper;
        this.source = source;
        this.lowerSource = lowerSource;
        this.upperSource = upperSource;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled range slider spec.
    public static RangeSlider of(double min, double max, double step, double lower, double upper) {
        return new RangeSlider(WidgetModifiers.EMPTY, min, max, step, lower, upper, null, null, null, null);
    }

    /// Creates a controlled range slider spec backed by a {@link Range} signal.
    public static RangeSlider controlled(
            double min,
            double max,
            double step,
            ReadableSignal<Range> source,
            Consumer<Range> onChange
    ) {
        return new RangeSlider(WidgetModifiers.EMPTY, min, max, step, 0, 0,
                Objects.requireNonNull(source, "source"), null, null, Objects.requireNonNull(onChange, "onChange"));
    }

    /// Creates a controlled range slider spec backed by unboxed lower and upper {@link ReadableDoubleSignal}s.
    /// Callers updating both endpoints should batch writes with {@link Signal#batch(Runnable)}.
    public static RangeSlider controlled(
            double min,
            double max,
            double step,
            ReadableDoubleSignal lowerSource,
            ReadableDoubleSignal upperSource,
            Consumer<Range> onChange
    ) {
        return new RangeSlider(WidgetModifiers.EMPTY, min, max, step, 0, 0,
                null,
                Objects.requireNonNull(lowerSource, "lowerSource"),
                Objects.requireNonNull(upperSource, "upperSource"),
                Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected RangeSlider withModifiers(WidgetModifiers next) {
        return new RangeSlider(next, min, max, step, initialLower, initialUpper,
                source, lowerSource, upperSource, onChange);
    }

    /// Returns a copy attaching a range change listener.
    public RangeSlider onChange(Consumer<Range> listener) {
        return new RangeSlider(modifiers, min, max, step, initialLower, initialUpper,
                source, lowerSource, upperSource, Objects.requireNonNull(listener, "listener"));
    }

    @Override
    protected Widget createWidget() {
        org.glavo.oruto.core.control.RangeSlider slider;
        if (source != null) {
            slider = org.glavo.oruto.core.control.RangeSlider.controlled(
                    min, max, step, source, Objects.requireNonNull(onChange));
        } else if (lowerSource != null && upperSource != null) {
            ReadableSignal<Range> combined = Signal.computed(() -> new Range(lowerSource.get(), upperSource.get()));
            slider = org.glavo.oruto.core.control.RangeSlider.controlled(
                    min, max, step, combined, Objects.requireNonNull(onChange));
        } else {
            slider = org.glavo.oruto.core.control.RangeSlider.of(min, max, step, initialLower, initialUpper);
            if (onChange != null) slider.onChange(onChange);
        }
        return slider;
    }
}
