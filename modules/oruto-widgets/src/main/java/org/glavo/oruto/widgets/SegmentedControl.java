package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link SegmentedControlWidget}.
@NotNullByDefault
public final class SegmentedControl<T> extends AbstractWidgetSpec<SegmentedControl<T>> {
    /// Segment options.
    private final @Unmodifiable List<SegmentOption<T>> options;
    /// Initial value when uncontrolled.
    private final @Nullable T initial;
    /// Optional controlled selection signal.
    private final @Nullable ReadableSignal<T> source;
    /// Optional selection listener.
    private final @Nullable Consumer<T> listener;
    /// Optional control size.
    private final @Nullable ControlSize size;
    /// Optional full-width layout toggle.
    private final @Nullable Boolean fullWidth;
    /// Optional segment width distribution strategy.
    private final @Nullable SegmentSizing sizing;

    /// Full immutable constructor.
    private SegmentedControl(
            WidgetModifiers modifiers,
            List<SegmentOption<T>> options,
            @Nullable T initial,
            @Nullable ReadableSignal<T> source,
            @Nullable Consumer<T> listener,
            @Nullable ControlSize size,
            @Nullable Boolean fullWidth,
            @Nullable SegmentSizing sizing
    ) {
        super(modifiers);
        this.options = List.copyOf(Objects.requireNonNull(options, "options"));
        this.initial = initial;
        this.source = source;
        this.listener = listener;
        this.size = size;
        this.fullWidth = fullWidth;
        this.sizing = sizing;
    }

    /// Creates an uncontrolled segmented control.
    public static <T> SegmentedControl<T> of(List<SegmentOption<T>> options, T initial) {
        return new SegmentedControl<>(WidgetModifiers.EMPTY, options,
                Objects.requireNonNull(initial, "initial"), null, null, null, null, null);
    }

    /// Creates a controlled segmented control synchronized with {@code source}.
    public static <T> SegmentedControl<T> controlled(
            List<SegmentOption<T>> options,
            ReadableSignal<T> source,
            Consumer<T> listener
    ) {
        return new SegmentedControl<>(WidgetModifiers.EMPTY, options, null,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(listener, "listener"),
                null, null, null);
    }

    @Override
    protected SegmentedControl<T> withModifiers(WidgetModifiers next) {
        return new SegmentedControl<>(next, options, initial, source, listener, size, fullWidth, sizing);
    }

    /// Returns a copy attaching a selection change listener.
    public SegmentedControl<T> onChange(Consumer<T> listener) {
        return new SegmentedControl<>(modifiers, options, initial, source,
                Objects.requireNonNull(listener, "listener"), size, fullWidth, sizing);
    }

    /// Returns a copy with updated control size.
    public SegmentedControl<T> size(ControlSize size) {
        return new SegmentedControl<>(modifiers, options, initial, source, listener,
                Objects.requireNonNull(size, "size"), fullWidth, sizing);
    }

    /// Returns a copy toggling full-width layout.
    public SegmentedControl<T> fullWidth(boolean enabled) {
        return new SegmentedControl<>(modifiers, options, initial, source, listener, size, enabled, sizing);
    }

    /// Returns a copy specifying how segment widths are allocated.
    public SegmentedControl<T> sizing(SegmentSizing sizing) {
        return new SegmentedControl<>(modifiers, options, initial, source, listener, size, fullWidth,
                Objects.requireNonNull(sizing, "sizing"));
    }

    @Override
    protected Widget createWidget() {
        var widget = source != null
                ? SegmentedControlWidget.controlled(options, source, Objects.requireNonNull(listener))
                : SegmentedControlWidget.of(options, Objects.requireNonNull(initial));
        if (source == null && listener != null) widget.onChange(listener);
        if (size != null) widget.size(size);
        if (fullWidth != null) widget.fullWidth(fullWidth);
        if (sizing != null) widget.sizing(sizing);
        return widget;
    }
}
