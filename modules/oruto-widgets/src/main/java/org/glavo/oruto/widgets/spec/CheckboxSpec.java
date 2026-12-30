package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.Checkbox;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link Checkbox}.
@NotNullByDefault
public final class CheckboxSpec extends AbstractWidgetSpec<CheckboxSpec> {
    /// Label text.
    private final String label;
    /// Initial state for uncontrolled checkboxes.
    private final CheckState initial;
    /// Optional external state source.
    private final @Nullable ReadableSignal<CheckState> source;
    /// Optional change listener.
    private final @Nullable Consumer<CheckState> onChange;

    /// Constructs a checkbox spec.
    private CheckboxSpec(WidgetModifiers modifiers, String label, CheckState initial,
                         @Nullable ReadableSignal<CheckState> source, @Nullable Consumer<CheckState> onChange) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.initial = Objects.requireNonNull(initial, "initial");
        this.source = source;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled checkbox spec.
    public static CheckboxSpec of(String label, CheckState initial) {
        return new CheckboxSpec(WidgetModifiers.EMPTY, label, initial, null, null);
    }

    /// Creates a controlled checkbox spec.
    public static CheckboxSpec controlled(String label, ReadableSignal<CheckState> source,
                                          Consumer<CheckState> onChange) {
        return new CheckboxSpec(WidgetModifiers.EMPTY, label, CheckState.UNCHECKED,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected CheckboxSpec withModifiers(WidgetModifiers next) {
        return new CheckboxSpec(next, label, initial, source, onChange);
    }

    @Override
    protected Widget createWidget() {
        return source != null
                ? Checkbox.controlled(label, source, Objects.requireNonNull(onChange))
                : Checkbox.of(label, initial);
    }
}
