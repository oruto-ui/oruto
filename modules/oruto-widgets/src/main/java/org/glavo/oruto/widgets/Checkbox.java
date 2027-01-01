package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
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
    /// Validation state exposed to the checkbox skin.
    private final @Nullable ReadableBooleanSignal invalid;

    /// Constructs a checkbox spec.
    private Checkbox(WidgetModifiers modifiers, String label, CheckState initial,
                     @Nullable ReadableSignal<CheckState> source, @Nullable Consumer<CheckState> onChange,
                     @Nullable ReadableBooleanSignal invalid) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.initial = Objects.requireNonNull(initial, "initial");
        this.source = source;
        this.onChange = onChange;
        this.invalid = invalid;
    }

    /// Creates an uncontrolled checkbox spec.
    public static Checkbox of(String label, CheckState initial) {
        return new Checkbox(WidgetModifiers.EMPTY, label, initial, null, null, null);
    }

    /// Creates a controlled checkbox spec.
    public static Checkbox controlled(String label, ReadableSignal<CheckState> source,
                                          Consumer<CheckState> onChange) {
        return new Checkbox(WidgetModifiers.EMPTY, label, CheckState.UNCHECKED,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"), null);
    }

    @Override
    protected Checkbox withModifiers(WidgetModifiers next) {
        return new Checkbox(next, label, initial, source, onChange, invalid);
    }

    /// Returns a copy attaching a change listener.
    public Checkbox onChange(Consumer<CheckState> listener) {
        return new Checkbox(modifiers, label, initial, source, Objects.requireNonNull(listener, "listener"), invalid);
    }

    /// Marks the checkbox as valid or invalid.
    public Checkbox invalid(boolean value) {
        return invalid(Signal.ofBoolean(value));
    }

    /// Binds the validation state to a live signal.
    public Checkbox invalid(ReadableBooleanSignal signal) {
        return new Checkbox(modifiers, label, initial, source, onChange, Objects.requireNonNull(signal, "signal"));
    }

    @Override
    protected Widget createWidget() {
        var widget = source != null
                ? CheckboxWidget.controlled(label, source, Objects.requireNonNull(onChange))
                : CheckboxWidget.of(label, initial);
        if (source == null && onChange != null) widget.onChange(onChange);
        if (invalid != null) widget.invalid(invalid.mapToObject(Boolean::valueOf));
        return widget;
    }
}
