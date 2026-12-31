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

/// Immutable declarative specification for {@link RadioGroupWidget}.
@NotNullByDefault
public final class RadioGroup<T> extends AbstractWidgetSpec<RadioGroup<T>> {
    /// Immutable option snapshot.
    private final @Unmodifiable List<RadioOption<T>> options;
    /// Initial selection for uncontrolled radio groups.
    private final @Nullable T initial;
    /// Optional external reactive selection source.
    private final @Nullable ReadableSignal<@Nullable T> source;
    /// Optional change listener.
    private final @Nullable Consumer<T> onChange;

    /// Constructs a radio group spec.
    private RadioGroup(WidgetModifiers modifiers, @Unmodifiable List<RadioOption<T>> options,
                           @Nullable T initial, @Nullable ReadableSignal<@Nullable T> source,
                           @Nullable Consumer<T> onChange) {
        super(modifiers);
        this.options = options;
        this.initial = initial;
        this.source = source;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled radio group spec.
    public static <T> RadioGroup<T> of(List<RadioOption<T>> options, @Nullable T initial) {
        return new RadioGroup<>(WidgetModifiers.EMPTY, List.copyOf(options), initial, null, null);
    }

    /// Creates a controlled radio group spec.
    public static <T> RadioGroup<T> controlled(List<RadioOption<T>> options,
                                                   ReadableSignal<@Nullable T> source,
                                                   Consumer<T> onChange) {
        return new RadioGroup<>(WidgetModifiers.EMPTY, List.copyOf(options), null,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected RadioGroup<T> withModifiers(WidgetModifiers next) {
        return new RadioGroup<>(next, options, initial, source, onChange);
    }

    /// Returns a copy attaching a selection change listener.
    public RadioGroup<T> onChange(Consumer<T> listener) {
        return new RadioGroup<>(modifiers, options, initial, source, Objects.requireNonNull(listener, "listener"));
    }

    @Override
    protected Widget createWidget() {
        if (source != null) {
            return RadioGroupWidget.controlled(options, source, Objects.requireNonNull(onChange));
        }
        var widget = RadioGroupWidget.of(options, initial);
        if (onChange != null) widget.onChange(onChange);
        return widget;
    }
}
