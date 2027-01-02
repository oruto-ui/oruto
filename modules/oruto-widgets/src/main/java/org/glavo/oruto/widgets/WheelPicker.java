package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link WheelPickerWidget}.
@NotNullByDefault
public final class WheelPicker<T> extends AbstractWidgetSpec<WheelPicker<T>> {
    /// Backing items for list mode, or {@code null} for zero-allocation integer range mode.
    private final @Nullable @Unmodifiable List<T> items;
    /// Label extractor for list mode.
    private final @Nullable Function<T, String> labelFn;
    /// Inclusive minimum value for integer range mode.
    private final int rangeMin;
    /// Inclusive maximum value for integer range mode.
    private final int rangeMax;
    /// Formatter for integer range mode.
    private final @Nullable IntFunction<String> rangeFormatter;
    /// Initial index for uncontrolled list mode.
    private final int initialIndex;
    /// Controlled signal (index in list mode, integer value in range mode).
    private final @Nullable ReadableIntSignal controlledSignal;
    /// Change callback (index in list mode, integer value in range mode).
    private final @Nullable IntConsumer onChange;
    /// Number of visible rows (odd integer `>= 3`).
    private final int visibleCount;
    /// Explicit row height in dp, or {@code Float.NaN} for density-aware default.
    private final float itemHeight;
    /// Minimum preferred width in dp.
    private final float minWidth;
    /// Whether scrolling wraps seamlessly modulo item count.
    private final boolean wrapAround;
    /// Whether perspective scale and opacity attenuation are applied.
    private final boolean perspective;
    /// Whether the center selection band is visible.
    private final boolean showSelectionBand;
    /// Control size tier.
    private final ControlSize size;
    /// Mouse-wheel focus policy.
    private final WheelFocusPolicy wheelFocusPolicy;

    /// Constructs a declarative wheel picker specification.
    private WheelPicker(WidgetModifiers modifiers,
                        @Nullable @Unmodifiable List<T> items,
                        @Nullable Function<T, String> labelFn,
                        int rangeMin,
                        int rangeMax,
                        @Nullable IntFunction<String> rangeFormatter,
                        int initialIndex,
                        @Nullable ReadableIntSignal controlledSignal,
                        @Nullable IntConsumer onChange,
                        int visibleCount,
                        float itemHeight,
                        float minWidth,
                        boolean wrapAround,
                        boolean perspective,
                        boolean showSelectionBand,
                        ControlSize size,
                        WheelFocusPolicy wheelFocusPolicy) {
        super(modifiers);
        this.items = items;
        this.labelFn = labelFn;
        this.rangeMin = rangeMin;
        this.rangeMax = rangeMax;
        this.rangeFormatter = rangeFormatter;
        this.initialIndex = initialIndex;
        this.controlledSignal = controlledSignal;
        this.onChange = onChange;
        this.visibleCount = visibleCount;
        this.itemHeight = itemHeight;
        this.minWidth = minWidth;
        this.wrapAround = wrapAround;
        this.perspective = perspective;
        this.showSelectionBand = showSelectionBand;
        this.size = size;
        this.wheelFocusPolicy = wheelFocusPolicy;
    }

    /// Creates an uncontrolled wheel picker over {@code items} starting at {@code initialIndex}.
    public static <T> WheelPicker<T> of(List<T> items, Function<T, String> label, int initialIndex) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(label, "label");
        if (items.isEmpty()) throw new IllegalArgumentException("items must not be empty");
        return new WheelPicker<>(WidgetModifiers.EMPTY, List.copyOf(items), label, 0, 0, null,
                initialIndex, null, null, WheelPickerWidget.DEFAULT_VISIBLE_COUNT, Float.NaN, 72f,
                false, true, true, ControlSize.M, WheelFocusPolicy.STRONG_FOCUS);
    }

    /// Creates a controlled wheel picker bound to zero-based {@code selectedIndex}.
    public static <T> WheelPicker<T> controlled(List<T> items, Function<T, String> label,
                                                ReadableIntSignal selectedIndex, IntConsumer onSelect) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(selectedIndex, "selectedIndex");
        Objects.requireNonNull(onSelect, "onSelect");
        if (items.isEmpty()) throw new IllegalArgumentException("items must not be empty");
        return new WheelPicker<>(WidgetModifiers.EMPTY, List.copyOf(items), label, 0, 0, null,
                0, selectedIndex, onSelect, WheelPickerWidget.DEFAULT_VISIBLE_COUNT, Float.NaN, 72f,
                false, true, true, ControlSize.M, WheelFocusPolicy.STRONG_FOCUS);
    }

    /// Creates a zero-list-allocation wheel picker over inclusive integer range `[min, max]`.
    public static WheelPicker<Integer> range(int min, int max,
                                             ReadableIntSignal value, IntConsumer onChange) {
        return range(min, max, value, onChange, Integer::toString);
    }

    /// Creates a zero-list-allocation wheel picker over inclusive integer range `[min, max]`
    /// with a custom label {@code formatter}.
    public static WheelPicker<Integer> range(int min, int max,
                                             ReadableIntSignal value, IntConsumer onChange,
                                             IntFunction<String> formatter) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(onChange, "onChange");
        Objects.requireNonNull(formatter, "formatter");
        if (max < min) {
            throw new IllegalArgumentException("max must be >= min: " + min + ".." + max);
        }
        long countLong = (long) max - (long) min + 1L;
        if (countLong > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Integer range exceeds Integer.MAX_VALUE entries: " + countLong);
        }
        return new WheelPicker<>(WidgetModifiers.EMPTY, null, null, min, max, formatter,
                0, value, onChange, WheelPickerWidget.DEFAULT_VISIBLE_COUNT, Float.NaN, 72f,
                false, true, true, ControlSize.M, WheelFocusPolicy.STRONG_FOCUS);
    }

    @Override
    protected WheelPicker<T> withModifiers(WidgetModifiers next) {
        return new WheelPicker<>(next, items, labelFn, rangeMin, rangeMax, rangeFormatter,
                initialIndex, controlledSignal, onChange, visibleCount, itemHeight, minWidth,
                wrapAround, perspective, showSelectionBand, size, wheelFocusPolicy);
    }

    /// Returns a copy setting the number of visible symmetrical rows (odd integer `>= 3`).
    public WheelPicker<T> visibleCount(int oddCount) {
        if (oddCount < 3 || (oddCount & 1) == 0) {
            throw new IllegalArgumentException("visibleCount must be an odd integer >= 3: " + oddCount);
        }
        return new WheelPicker<>(modifiers, items, labelFn, rangeMin, rangeMax, rangeFormatter,
                initialIndex, controlledSignal, onChange, oddCount, itemHeight, minWidth,
                wrapAround, perspective, showSelectionBand, size, wheelFocusPolicy);
    }

    /// Returns a copy setting row height in dp.
    public WheelPicker<T> itemHeight(float dp) {
        if (!Float.isNaN(dp) && (!Float.isFinite(dp) || dp <= 0f)) {
            throw new IllegalArgumentException("itemHeight must be finite and > 0 (or NaN): " + dp);
        }
        return new WheelPicker<>(modifiers, items, labelFn, rangeMin, rangeMax, rangeFormatter,
                initialIndex, controlledSignal, onChange, visibleCount, dp, minWidth,
                wrapAround, perspective, showSelectionBand, size, wheelFocusPolicy);
    }

    /// Returns a copy setting minimum preferred width in dp.
    public WheelPicker<T> minWidth(float dp) {
        if (!Float.isFinite(dp) || dp <= 0f) {
            throw new IllegalArgumentException("minWidth must be finite and > 0: " + dp);
        }
        return new WheelPicker<>(modifiers, items, labelFn, rangeMin, rangeMax, rangeFormatter,
                initialIndex, controlledSignal, onChange, visibleCount, itemHeight, dp,
                wrapAround, perspective, showSelectionBand, size, wheelFocusPolicy);
    }

    /// Returns a copy enabling or disabling seamless circular wrap-around.
    public WheelPicker<T> wrapAround(boolean value) {
        return new WheelPicker<>(modifiers, items, labelFn, rangeMin, rangeMax, rangeFormatter,
                initialIndex, controlledSignal, onChange, visibleCount, itemHeight, minWidth,
                value, perspective, showSelectionBand, size, wheelFocusPolicy);
    }

    /// Returns a copy enabling or disabling perspective scaling and opacity fade.
    public WheelPicker<T> perspective(boolean value) {
        return new WheelPicker<>(modifiers, items, labelFn, rangeMin, rangeMax, rangeFormatter,
                initialIndex, controlledSignal, onChange, visibleCount, itemHeight, minWidth,
                wrapAround, value, showSelectionBand, size, wheelFocusPolicy);
    }

    /// Returns a copy showing or hiding the center selection band.
    public WheelPicker<T> showSelectionBand(boolean value) {
        return new WheelPicker<>(modifiers, items, labelFn, rangeMin, rangeMax, rangeFormatter,
                initialIndex, controlledSignal, onChange, visibleCount, itemHeight, minWidth,
                wrapAround, perspective, value, size, wheelFocusPolicy);
    }

    /// Returns a copy setting control size tier.
    public WheelPicker<T> size(ControlSize value) {
        return new WheelPicker<>(modifiers, items, labelFn, rangeMin, rangeMax, rangeFormatter,
                initialIndex, controlledSignal, onChange, visibleCount, itemHeight, minWidth,
                wrapAround, perspective, showSelectionBand, Objects.requireNonNull(value, "value"),
                wheelFocusPolicy);
    }

    /// Returns a copy setting the mouse-wheel focus policy.
    public WheelPicker<T> wheelFocusPolicy(WheelFocusPolicy value) {
        return new WheelPicker<>(modifiers, items, labelFn, rangeMin, rangeMax, rangeFormatter,
                initialIndex, controlledSignal, onChange, visibleCount, itemHeight, minWidth,
                wrapAround, perspective, showSelectionBand, size, Objects.requireNonNull(value, "value"));
    }

    /// Returns a copy attaching an external selection listener for uncontrolled pickers.
    public WheelPicker<T> onSelect(IntConsumer listener) {
        return new WheelPicker<>(modifiers, items, labelFn, rangeMin, rangeMax, rangeFormatter,
                initialIndex, controlledSignal, Objects.requireNonNull(listener, "listener"),
                visibleCount, itemHeight, minWidth, wrapAround, perspective, showSelectionBand,
                size, wheelFocusPolicy);
    }

    @Override
    @SuppressWarnings("unchecked")
    protected Widget createWidget() {
        WheelPickerWidget<T> widget;
        if (items != null && labelFn != null) {
            widget = controlledSignal != null
                    ? WheelPickerWidget.controlled(items, labelFn, controlledSignal, Objects.requireNonNull(onChange))
                    : WheelPickerWidget.of(items, labelFn, initialIndex);
            if (controlledSignal == null && onChange != null) {
                widget.onSelect(onChange);
            }
        } else {
            widget = (WheelPickerWidget<T>) WheelPickerWidget.range(
                    rangeMin, rangeMax,
                    Objects.requireNonNull(controlledSignal),
                    Objects.requireNonNull(onChange),
                    Objects.requireNonNull(rangeFormatter));
        }
        return widget
                .visibleCount(visibleCount)
                .itemHeight(itemHeight)
                .minWidth(minWidth)
                .wrapAround(wrapAround)
                .perspective(perspective)
                .showSelectionBand(showSelectionBand)
                .size(size)
                .wheelFocusPolicy(wheelFocusPolicy);
    }
}
