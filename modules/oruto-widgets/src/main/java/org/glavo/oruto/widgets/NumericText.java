package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.DoubleFunction;
import java.util.function.IntFunction;
import java.util.function.LongFunction;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableLongSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link NumericTextWidget}.
@NotNullByDefault
public final class NumericText extends AbstractWidgetSpec<NumericText> {
    /// Static formatted text when no signal is bound.
    private final String text;
    /// Optional reactive formatted string source.
    private final @Nullable ReadableSignal<String> textSignal;
    /// Optional reactive int source.
    private final @Nullable ReadableIntSignal intSignal;
    /// Formatter for {@link #intSignal}.
    private final @Nullable IntFunction<String> intFormatter;
    /// Optional reactive long source.
    private final @Nullable ReadableLongSignal longSignal;
    /// Formatter for {@link #longSignal}.
    private final @Nullable LongFunction<String> longFormatter;
    /// Optional reactive float source.
    private final @Nullable ReadableFloatSignal floatSignal;
    /// Formatter for {@link #floatSignal}.
    private final @Nullable DoubleFunction<String> floatFormatter;
    /// Optional reactive double source.
    private final @Nullable ReadableDoubleSignal doubleSignal;
    /// Formatter for {@link #doubleSignal}.
    private final @Nullable DoubleFunction<String> doubleFormatter;
    /// Optional roll direction policy.
    private final @Nullable NumericRollDirection rollDirection;
    /// Optional animation spring parameters.
    private final @Nullable SpringSpec spring;
    /// Optional logical font size override.
    private final @Nullable Float fontSize;
    /// Optional ink color override.
    private final @Nullable Color color;
    /// Optional tabular-figures toggle.
    private final @Nullable Boolean tabularFigures;

    /// Full immutable constructor.
    private NumericText(
            WidgetModifiers modifiers,
            String text,
            @Nullable ReadableSignal<String> textSignal,
            @Nullable ReadableIntSignal intSignal,
            @Nullable IntFunction<String> intFormatter,
            @Nullable ReadableLongSignal longSignal,
            @Nullable LongFunction<String> longFormatter,
            @Nullable ReadableFloatSignal floatSignal,
            @Nullable DoubleFunction<String> floatFormatter,
            @Nullable ReadableDoubleSignal doubleSignal,
            @Nullable DoubleFunction<String> doubleFormatter,
            @Nullable NumericRollDirection rollDirection,
            @Nullable SpringSpec spring,
            @Nullable Float fontSize,
            @Nullable Color color,
            @Nullable Boolean tabularFigures
    ) {
        super(modifiers);
        this.text = text;
        this.textSignal = textSignal;
        this.intSignal = intSignal;
        this.intFormatter = intFormatter;
        this.longSignal = longSignal;
        this.longFormatter = longFormatter;
        this.floatSignal = floatSignal;
        this.floatFormatter = floatFormatter;
        this.doubleSignal = doubleSignal;
        this.doubleFormatter = doubleFormatter;
        this.rollDirection = rollDirection;
        this.spring = spring;
        this.fontSize = fontSize;
        this.color = color;
        this.tabularFigures = tabularFigures;
    }

    /// Creates a static numeric text spec.
    public static NumericText of(String text) {
        return new NumericText(WidgetModifiers.EMPTY, Objects.requireNonNull(text, "text"),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a reactive numeric text spec bound to a formatted string signal.
    public static NumericText of(ReadableSignal<String> signal) {
        return new NumericText(WidgetModifiers.EMPTY, "", Objects.requireNonNull(signal, "signal"),
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a reactive numeric text spec bound to an unboxed {@link ReadableIntSignal}.
    public static NumericText of(ReadableIntSignal signal) {
        return of(signal, Integer::toString);
    }

    /// Creates a reactive numeric text spec bound to an unboxed {@link ReadableIntSignal} and formatter.
    public static NumericText of(ReadableIntSignal signal, IntFunction<String> formatter) {
        return new NumericText(WidgetModifiers.EMPTY, "", null,
                Objects.requireNonNull(signal, "signal"), Objects.requireNonNull(formatter, "formatter"),
                null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a reactive numeric text spec bound to an unboxed {@link ReadableLongSignal}.
    public static NumericText of(ReadableLongSignal signal) {
        return of(signal, Long::toString);
    }

    /// Creates a reactive numeric text spec bound to an unboxed {@link ReadableLongSignal} and formatter.
    public static NumericText of(ReadableLongSignal signal, LongFunction<String> formatter) {
        return new NumericText(WidgetModifiers.EMPTY, "", null, null, null,
                Objects.requireNonNull(signal, "signal"), Objects.requireNonNull(formatter, "formatter"),
                null, null, null, null, null, null, null, null, null);
    }

    /// Creates a reactive numeric text spec bound to an unboxed {@link ReadableFloatSignal}.
    public static NumericText of(ReadableFloatSignal signal) {
        return of(signal, v -> Float.toString((float) v));
    }

    /// Creates a reactive numeric text spec bound to an unboxed {@link ReadableFloatSignal} and formatter.
    public static NumericText of(ReadableFloatSignal signal, DoubleFunction<String> formatter) {
        return new NumericText(WidgetModifiers.EMPTY, "", null, null, null, null, null,
                Objects.requireNonNull(signal, "signal"), Objects.requireNonNull(formatter, "formatter"),
                null, null, null, null, null, null, null);
    }

    /// Creates a reactive numeric text spec bound to an unboxed {@link ReadableDoubleSignal}.
    public static NumericText of(ReadableDoubleSignal signal) {
        return of(signal, Double::toString);
    }

    /// Creates a reactive numeric text spec bound to an unboxed {@link ReadableDoubleSignal} and formatter.
    public static NumericText of(ReadableDoubleSignal signal, DoubleFunction<String> formatter) {
        return new NumericText(WidgetModifiers.EMPTY, "", null, null, null, null, null, null, null,
                Objects.requireNonNull(signal, "signal"), Objects.requireNonNull(formatter, "formatter"),
                null, null, null, null, null);
    }

    @Override
    protected NumericText withModifiers(WidgetModifiers next) {
        return new NumericText(next, text, textSignal, intSignal, intFormatter, longSignal, longFormatter,
                floatSignal, floatFormatter, doubleSignal, doubleFormatter,
                rollDirection, spring, fontSize, color, tabularFigures);
    }

    /// Returns a copy setting the roll direction policy.
    public NumericText rollDirection(NumericRollDirection direction) {
        return new NumericText(modifiers, text, textSignal, intSignal, intFormatter, longSignal, longFormatter,
                floatSignal, floatFormatter, doubleSignal, doubleFormatter,
                Objects.requireNonNull(direction, "direction"), spring, fontSize, color, tabularFigures);
    }

    /// Returns a copy setting the spring parameters for rolling digits.
    public NumericText spring(SpringSpec spring) {
        return new NumericText(modifiers, text, textSignal, intSignal, intFormatter, longSignal, longFormatter,
                floatSignal, floatFormatter, doubleSignal, doubleFormatter,
                rollDirection, Objects.requireNonNull(spring, "spring"), fontSize, color, tabularFigures);
    }

    /// Returns a copy setting logical font size before text scaling.
    public NumericText fontSize(float dp) {
        return new NumericText(modifiers, text, textSignal, intSignal, intFormatter, longSignal, longFormatter,
                floatSignal, floatFormatter, doubleSignal, doubleFormatter,
                rollDirection, spring, dp, color, tabularFigures);
    }

    /// Returns a copy setting an explicit foreground color.
    public NumericText color(@Nullable Color color) {
        return new NumericText(modifiers, text, textSignal, intSignal, intFormatter, longSignal, longFormatter,
                floatSignal, floatFormatter, doubleSignal, doubleFormatter,
                rollDirection, spring, fontSize, color, tabularFigures);
    }

    /// Returns a copy enabling or disabling OpenType `tnum` tabular figures.
    public NumericText tabularFigures(boolean enabled) {
        return new NumericText(modifiers, text, textSignal, intSignal, intFormatter, longSignal, longFormatter,
                floatSignal, floatFormatter, doubleSignal, doubleFormatter,
                rollDirection, spring, fontSize, color, enabled);
    }

    @Override
    protected Widget createWidget() {
        NumericTextWidget widget;
        if (intSignal != null) {
            var s = intSignal;
            var f = Objects.requireNonNull(intFormatter);
            widget = NumericTextWidget.bindNumber(s::get, n -> f.apply(n.intValue()));
        } else if (longSignal != null) {
            var s = longSignal;
            var f = Objects.requireNonNull(longFormatter);
            widget = NumericTextWidget.bindNumber(s::get, n -> f.apply(n.longValue()));
        } else if (floatSignal != null) {
            var s = floatSignal;
            var f = Objects.requireNonNull(floatFormatter);
            widget = NumericTextWidget.bindNumber(s::get, n -> f.apply(n.doubleValue()));
        } else if (doubleSignal != null) {
            var s = doubleSignal;
            var f = Objects.requireNonNull(doubleFormatter);
            widget = NumericTextWidget.bindNumber(s::get, n -> f.apply(n.doubleValue()));
        } else if (textSignal != null) {
            widget = NumericTextWidget.bind(textSignal::get);
        } else {
            widget = NumericTextWidget.of(text);
        }
        if (rollDirection != null) widget.rollDirection(rollDirection);
        if (spring != null) widget.spring(spring);
        if (fontSize != null) widget.fontSize(fontSize);
        if (color != null) widget.color(color);
        if (tabularFigures != null) widget.tabularFigures(tabularFigures);
        return widget;
    }
}
