package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link CheckboxWidget}.
@NotNullByDefault
public final class Checkbox extends AbstractWidgetSpec<Checkbox> {
    /// Label text.
    private final String label;
    /// Initial state for uncontrolled checkboxes.
    private final CheckState initial;
    /// Optional external state source.
    private final @Nullable ReadableSignal<CheckState> source;
    /// Optional change listener.
    private final @Nullable Consumer<CheckState> onChange;

    /// Constructs a checkbox spec.
    private Checkbox(WidgetModifiers modifiers, String label, CheckState initial,
                         @Nullable ReadableSignal<CheckState> source, @Nullable Consumer<CheckState> onChange) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.initial = Objects.requireNonNull(initial, "initial");
        this.source = source;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled checkbox spec.
    public static Checkbox of(String label, CheckState initial) {
        return new Checkbox(WidgetModifiers.EMPTY, label, initial, null, null);
    }

    /// Creates a controlled checkbox spec.
    public static Checkbox controlled(String label, ReadableSignal<CheckState> source,
                                          Consumer<CheckState> onChange) {
        return new Checkbox(WidgetModifiers.EMPTY, label, CheckState.UNCHECKED,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected Checkbox withModifiers(WidgetModifiers next) {
        return new Checkbox(next, label, initial, source, onChange);
    }

    /// Returns a copy attaching a change listener.
    public Checkbox onChange(Consumer<CheckState> listener) {
        return new Checkbox(modifiers, label, initial, source, Objects.requireNonNull(listener, "listener"));
    }

    @Override
    protected Widget createWidget() {
        if (source != null) {
            return CheckboxWidget.controlled(label, source, Objects.requireNonNull(onChange));
        }
        var widget = CheckboxWidget.of(label, initial);
        if (onChange != null) widget.onChange(onChange);
        return widget;
    }
}
