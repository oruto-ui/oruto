package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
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

    /// Full immutable constructor.
    private SegmentedControl(
            WidgetModifiers modifiers,
            List<SegmentOption<T>> options,
            @Nullable T initial,
            @Nullable ReadableSignal<T> source,
            @Nullable Consumer<T> listener
    ) {
        super(modifiers);
        this.options = List.copyOf(Objects.requireNonNull(options, "options"));
        this.initial = initial;
        this.source = source;
        this.listener = listener;
    }

    /// Creates an uncontrolled segmented control.
    public static <T> SegmentedControl<T> of(List<SegmentOption<T>> options, T initial) {
        return new SegmentedControl<>(WidgetModifiers.EMPTY, options,
                Objects.requireNonNull(initial, "initial"), null, null);
    }

    /// Creates a controlled segmented control synchronized with {@code source}.
    public static <T> SegmentedControl<T> controlled(
            List<SegmentOption<T>> options,
            ReadableSignal<T> source,
            Consumer<T> listener
    ) {
        return new SegmentedControl<>(WidgetModifiers.EMPTY, options, null,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(listener, "listener"));
    }

    @Override
    protected SegmentedControl<T> withModifiers(WidgetModifiers next) {
        return new SegmentedControl<>(next, options, initial, source, listener);
    }

    /// Returns a copy attaching a selection change listener.
    public SegmentedControl<T> onChange(Consumer<T> listener) {
        return new SegmentedControl<>(modifiers, options, initial, source, Objects.requireNonNull(listener, "listener"));
    }

    @Override
    protected Widget createWidget() {
        if (source != null) {
            return SegmentedControlWidget.controlled(options, source, Objects.requireNonNull(listener));
        }
        var widget = SegmentedControlWidget.of(options, Objects.requireNonNull(initial));
        if (listener != null) widget.onChange(listener);
        return widget;
    }
}
