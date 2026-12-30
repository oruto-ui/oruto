package org.glavo.oruto.widgets.spec;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.ComboBox;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link ComboBox}.
@NotNullByDefault
public final class ComboBoxSpec<T> extends AbstractWidgetSpec<ComboBoxSpec<T>> {
    /// Immutable item snapshot.
    private final @Unmodifiable List<T> items;
    /// Label formatter.
    private final Function<T, String> label;
    /// Initial value for uncontrolled combo boxes.
    private final @Nullable T initial;
    /// Optional external reactive selection source.
    private final @Nullable ReadableSignal<T> source;
    /// Optional change callback.
    private final @Nullable Consumer<T> onChange;

    /// Constructs a combo box spec.
    private ComboBoxSpec(WidgetModifiers modifiers, @Unmodifiable List<T> items, Function<T, String> label,
                         @Nullable T initial, @Nullable ReadableSignal<T> source, @Nullable Consumer<T> onChange) {
        super(modifiers);
        this.items = items;
        this.label = Objects.requireNonNull(label, "label");
        this.initial = initial;
        this.source = source;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled combo box spec.
    public static <T> ComboBoxSpec<T> of(List<T> items, Function<T, String> label, T initial) {
        return new ComboBoxSpec<>(WidgetModifiers.EMPTY, List.copyOf(items), label, initial, null, null);
    }

    /// Creates a controlled combo box spec.
    public static <T> ComboBoxSpec<T> controlled(List<T> items, Function<T, String> label,
                                                 ReadableSignal<T> source, Consumer<T> onChange) {
        return new ComboBoxSpec<>(WidgetModifiers.EMPTY, List.copyOf(items), label, null,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected ComboBoxSpec<T> withModifiers(WidgetModifiers next) {
        return new ComboBoxSpec<>(next, items, label, initial, source, onChange);
    }

    @Override
    protected Widget createWidget() {
        return source != null
                ? ComboBox.controlled(items, label, source, Objects.requireNonNull(onChange))
                : ComboBox.of(items, label, Objects.requireNonNull(initial));
    }
}
