package org.glavo.oruto.widgets.spec;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.RadioGroup;
import org.glavo.oruto.widgets.RadioOption;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link RadioGroup}.
@NotNullByDefault
public final class RadioGroupSpec<T> extends AbstractWidgetSpec<RadioGroupSpec<T>> {
    /// Immutable option snapshot.
    private final @Unmodifiable List<RadioOption<T>> options;
    /// Initial selection for uncontrolled radio groups.
    private final @Nullable T initial;
    /// Optional external reactive selection source.
    private final @Nullable ReadableSignal<@Nullable T> source;
    /// Optional change listener.
    private final @Nullable Consumer<T> onChange;

    /// Constructs a radio group spec.
    private RadioGroupSpec(WidgetModifiers modifiers, @Unmodifiable List<RadioOption<T>> options,
                           @Nullable T initial, @Nullable ReadableSignal<@Nullable T> source,
                           @Nullable Consumer<T> onChange) {
        super(modifiers);
        this.options = options;
        this.initial = initial;
        this.source = source;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled radio group spec.
    public static <T> RadioGroupSpec<T> of(List<RadioOption<T>> options, @Nullable T initial) {
        return new RadioGroupSpec<>(WidgetModifiers.EMPTY, List.copyOf(options), initial, null, null);
    }

    /// Creates a controlled radio group spec.
    public static <T> RadioGroupSpec<T> controlled(List<RadioOption<T>> options,
                                                   ReadableSignal<@Nullable T> source,
                                                   Consumer<T> onChange) {
        return new RadioGroupSpec<>(WidgetModifiers.EMPTY, List.copyOf(options), null,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected RadioGroupSpec<T> withModifiers(WidgetModifiers next) {
        return new RadioGroupSpec<>(next, options, initial, source, onChange);
    }

    @Override
    protected Widget createWidget() {
        return source != null
                ? RadioGroup.controlled(options, source, Objects.requireNonNull(onChange))
                : RadioGroup.of(options, initial);
    }
}
