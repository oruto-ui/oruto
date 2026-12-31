package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link SliderWidget}.
@NotNullByDefault
public final class Slider extends AbstractWidgetSpec<Slider> {
    /// Range bounds, step, and uncontrolled initial value.
    private final double min, max, step, initial;
    /// Optional external unboxed reactive value signal.
    private final @Nullable ReadableDoubleSignal doubleSource;
    /// Optional external boxed reactive value signal.
    private final @Nullable ReadableSignal<Double> boxedSource;
    /// Optional change listener (uncontrolled or controlled).
    private final @Nullable Consumer<Double> onChange;
    /// Optional tick marks visibility.
    private final @Nullable Boolean showTicks;
    /// Optional floating value bubble visibility.
    private final @Nullable Boolean showValueBubble;
    /// Optional value formatter.
    private final @Nullable DoubleFunction<String> formatValue;
    /// Optional mouse-wheel adjustment toggle.
    private final @Nullable Boolean wheelEnabled;

    /// Full immutable constructor.
    private Slider(
            WidgetModifiers modifiers,
            double min,
            double max,
            double step,
            double initial,
            @Nullable ReadableDoubleSignal doubleSource,
            @Nullable ReadableSignal<Double> boxedSource,
            @Nullable Consumer<Double> onChange,
            @Nullable Boolean showTicks,
            @Nullable Boolean showValueBubble,
            @Nullable DoubleFunction<String> formatValue,
            @Nullable Boolean wheelEnabled
    ) {
        super(modifiers);
        this.min = min;
        this.max = max;
        this.step = step;
        this.initial = initial;
        this.doubleSource = doubleSource;
        this.boxedSource = boxedSource;
        this.onChange = onChange;
        this.showTicks = showTicks;
        this.showValueBubble = showValueBubble;
        this.formatValue = formatValue;
        this.wheelEnabled = wheelEnabled;
    }

    /// Creates an uncontrolled slider spec.
    public static Slider of(double min, double max, double step, double initial) {
        return new Slider(WidgetModifiers.EMPTY, min, max, step, initial,
                null, null, null, null, null, null, null);
    }

    /// Creates a controlled slider spec backed by an unboxed {@link ReadableDoubleSignal}.
    public static Slider controlled(double min, double max, double step,
                                    ReadableDoubleSignal source, DoubleConsumer onChange) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(onChange, "onChange");
        return new Slider(WidgetModifiers.EMPTY, min, max, step, 0,
                source, null, onChange::accept, null, null, null, null);
    }

    /// Creates a controlled slider spec backed by a boxed {@link ReadableSignal}.
    public static Slider controlled(double min, double max, double step,
                                    ReadableSignal<Double> source, Consumer<Double> onChange) {
        return new Slider(WidgetModifiers.EMPTY, min, max, step, 0,
                null, Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null);
    }

    @Override
    protected Slider withModifiers(WidgetModifiers next) {
        return new Slider(next, min, max, step, initial, doubleSource, boxedSource, onChange,
                showTicks, showValueBubble, formatValue, wheelEnabled);
    }

    /// Returns a copy attaching a primitive value change listener.
    public Slider onChange(DoubleConsumer listener) {
        Objects.requireNonNull(listener, "listener");
        return new Slider(modifiers, min, max, step, initial, doubleSource, boxedSource, listener::accept,
                showTicks, showValueBubble, formatValue, wheelEnabled);
    }

    /// Returns a copy toggling tick mark display.
    public Slider showTicks(boolean enabled) {
        return new Slider(modifiers, min, max, step, initial, doubleSource, boxedSource, onChange,
                enabled, showValueBubble, formatValue, wheelEnabled);
    }

    /// Returns a copy toggling the floating value bubble.
    public Slider showValueBubble(boolean enabled) {
        return new Slider(modifiers, min, max, step, initial, doubleSource, boxedSource, onChange,
                showTicks, enabled, formatValue, wheelEnabled);
    }

    /// Returns a copy customizing formatted readout text.
    public Slider formatValue(DoubleFunction<String> formatter) {
        return new Slider(modifiers, min, max, step, initial, doubleSource, boxedSource, onChange,
                showTicks, showValueBubble, Objects.requireNonNull(formatter, "formatter"), wheelEnabled);
    }

    /// Returns a copy toggling mouse-wheel adjustments.
    public Slider wheelEnabled(boolean enabled) {
        return new Slider(modifiers, min, max, step, initial, doubleSource, boxedSource, onChange,
                showTicks, showValueBubble, formatValue, enabled);
    }

    @Override
    protected Widget createWidget() {
        SliderWidget slider;
        if (doubleSource != null) {
            var s = doubleSource;
            ReadableSignal<Double> bridged = new ReadableSignal<>() {
                @Override public Double get() { return s.get(); }
                @Override public Double peek() { return s.peek(); }
            };
            slider = SliderWidget.controlled(min, max, step, bridged, Objects.requireNonNull(onChange));
        } else if (boxedSource != null) {
            slider = SliderWidget.controlled(min, max, step, boxedSource, Objects.requireNonNull(onChange));
        } else {
            slider = SliderWidget.of(min, max, step, initial);
            if (onChange != null) slider.onChange(onChange);
        }
        if (showTicks != null) slider.showTicks(showTicks);
        if (showValueBubble != null) slider.showValueBubble(showValueBubble);
        if (formatValue != null) slider.formatValue(formatValue);
        if (wheelEnabled != null) slider.wheelEnabled(wheelEnabled);
        return slider;
    }
}
