package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.DoubleConsumer;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link RatingWidget}.
@NotNullByDefault
public final class Rating extends AbstractWidgetSpec<Rating> {
    private final double initial;
    private final @Nullable ReadableDoubleSignal valueSignal;
    private final @Nullable DoubleConsumer onChange;
    private final int maxRating;
    private final RatingPrecision precision;
    private final double placeholderValue;
    private final boolean clearable;
    private final boolean readOnly;
    private final @Nullable String caption;
    private final ControlSize size;

    private Rating(
            WidgetModifiers modifiers,
            double initial,
            @Nullable ReadableDoubleSignal valueSignal,
            @Nullable DoubleConsumer onChange,
            int maxRating,
            RatingPrecision precision,
            double placeholderValue,
            boolean clearable,
            boolean readOnly,
            @Nullable String caption,
            ControlSize size
    ) {
        super(modifiers);
        this.initial = initial;
        this.valueSignal = valueSignal;
        this.onChange = onChange;
        this.maxRating = maxRating;
        this.precision = precision;
        this.placeholderValue = placeholderValue;
        this.clearable = clearable;
        this.readOnly = readOnly;
        this.caption = caption;
        this.size = size;
    }

    /// Creates an uncontrolled star rating spec initialized to {@code initial}.
    public static Rating of(double initial) {
        return new Rating(WidgetModifiers.EMPTY, initial, null, null, 5, RatingPrecision.FULL,
                Double.NaN, false, false, null, ControlSize.M);
    }

    /// Creates a controlled star rating spec bound to {@code value}.
    public static Rating controlled(ReadableDoubleSignal value, DoubleConsumer onChange) {
        return new Rating(WidgetModifiers.EMPTY, 0.0,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"),
                5, RatingPrecision.FULL, Double.NaN, false, false, null, ControlSize.M);
    }

    @Override
    protected Rating withModifiers(WidgetModifiers next) {
        return new Rating(next, initial, valueSignal, onChange, maxRating, precision,
                placeholderValue, clearable, readOnly, caption, size);
    }

    /// Returns a copy setting star count.
    public Rating maxRating(int stars) {
        return new Rating(modifiers, initial, valueSignal, onChange, stars, precision,
                placeholderValue, clearable, readOnly, caption, size);
    }

    /// Returns a copy setting full or half precision.
    public Rating precision(RatingPrecision value) {
        return new Rating(modifiers, initial, valueSignal, onChange, maxRating,
                Objects.requireNonNull(value, "value"), placeholderValue, clearable, readOnly, caption, size);
    }

    /// Returns a copy setting an aggregate placeholder value.
    public Rating placeholderValue(double value) {
        return new Rating(modifiers, initial, valueSignal, onChange, maxRating, precision,
                value, clearable, readOnly, caption, size);
    }

    /// Returns a copy allowing clicking the active value to clear to `0`.
    public Rating clearable(boolean value) {
        return new Rating(modifiers, initial, valueSignal, onChange, maxRating, precision,
                placeholderValue, value, readOnly, caption, size);
    }

    /// Returns a copy toggling read-only mode.
    public Rating readOnly(boolean value) {
        return new Rating(modifiers, initial, valueSignal, onChange, maxRating, precision,
                placeholderValue, clearable, value, caption, size);
    }

    /// Returns a copy setting an optional trailing caption.
    public Rating caption(@Nullable String text) {
        return new Rating(modifiers, initial, valueSignal, onChange, maxRating, precision,
                placeholderValue, clearable, readOnly, text, size);
    }

    /// Returns a copy setting star size tier.
    public Rating size(ControlSize value) {
        return new Rating(modifiers, initial, valueSignal, onChange, maxRating, precision,
                placeholderValue, clearable, readOnly, caption, Objects.requireNonNull(value, "value"));
    }

    /// Returns a copy attaching a change listener.
    public Rating onChange(DoubleConsumer listener) {
        return new Rating(modifiers, initial, valueSignal, Objects.requireNonNull(listener, "listener"),
                maxRating, precision, placeholderValue, clearable, readOnly, caption, size);
    }

    @Override
    protected Widget createWidget() {
        RatingWidget widget = valueSignal != null
                ? RatingWidget.controlled(valueSignal, Objects.requireNonNull(onChange))
                : RatingWidget.of(initial);
        widget.maxRating(maxRating)
                .precision(precision)
                .placeholderValue(placeholderValue)
                .clearable(clearable)
                .readOnly(readOnly)
                .caption(caption)
                .size(size);
        if (onChange != null && valueSignal == null) widget.onChange(onChange);
        return widget;
    }
}
