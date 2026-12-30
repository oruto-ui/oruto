package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.Slider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link Slider}.
@NotNullByDefault
public final class SliderSpec extends AbstractWidgetSpec<SliderSpec> {
    /// Range bounds and step.
    private final double min, max, step, initial;
    /// Optional external reactive value signal.
    private final @Nullable ReadableSignal<Double> source;
    /// Optional change listener.
    private final @Nullable Consumer<Double> onChange;

    /// Constructs a slider spec.
    private SliderSpec(WidgetModifiers modifiers, double min, double max, double step, double initial,
                       @Nullable ReadableSignal<Double> source, @Nullable Consumer<Double> onChange) {
        super(modifiers);
        this.min = min;
        this.max = max;
        this.step = step;
        this.initial = initial;
        this.source = source;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled slider spec.
    public static SliderSpec of(double min, double max, double step, double initial) {
        return new SliderSpec(WidgetModifiers.EMPTY, min, max, step, initial, null, null);
    }

    /// Creates a controlled slider spec.
    public static SliderSpec controlled(double min, double max, double step,
                                        ReadableSignal<Double> source, Consumer<Double> onChange) {
        return new SliderSpec(WidgetModifiers.EMPTY, min, max, step, 0,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected SliderSpec withModifiers(WidgetModifiers next) {
        return new SliderSpec(next, min, max, step, initial, source, onChange);
    }

    @Override
    protected Widget createWidget() {
        return source != null
                ? Slider.controlled(min, max, step, source, Objects.requireNonNull(onChange))
                : Slider.of(min, max, step, initial);
    }
}
