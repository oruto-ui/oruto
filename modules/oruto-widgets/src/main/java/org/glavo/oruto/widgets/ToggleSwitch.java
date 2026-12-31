package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ToggleSwitchWidget}.
@NotNullByDefault
public final class ToggleSwitch extends AbstractWidgetSpec<ToggleSwitch> {
    /// Label text.
    private final String label;
    /// Initial value for uncontrolled switches.
    private final boolean initial;
    /// Optional external reactive boolean source.
    private final @Nullable ReadableBooleanSignal source;
    /// Optional change listener.
    private final @Nullable Consumer<Boolean> onChange;

    /// Constructs a toggle switch spec.
    private ToggleSwitch(WidgetModifiers modifiers, String label, boolean initial,
                             @Nullable ReadableBooleanSignal source, @Nullable Consumer<Boolean> onChange) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.initial = initial;
        this.source = source;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled toggle switch spec.
    public static ToggleSwitch of(String label, boolean initial) {
        return new ToggleSwitch(WidgetModifiers.EMPTY, label, initial, null, null);
    }

    /// Creates a controlled toggle switch spec.
    public static ToggleSwitch controlled(String label, ReadableBooleanSignal source,
                                              Consumer<Boolean> onChange) {
        return new ToggleSwitch(WidgetModifiers.EMPTY, label, false,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected ToggleSwitch withModifiers(WidgetModifiers next) {
        return new ToggleSwitch(next, label, initial, source, onChange);
    }

    /// Returns a copy attaching a change listener.
    public ToggleSwitch onChange(Consumer<Boolean> listener) {
        return new ToggleSwitch(modifiers, label, initial, source, Objects.requireNonNull(listener, "listener"));
    }

    @Override
    protected Widget createWidget() {
        if (source != null) {
            return ToggleSwitchWidget.controlled(label, source, Objects.requireNonNull(onChange));
        }
        var widget = ToggleSwitchWidget.of(label, initial);
        if (onChange != null) widget.onChange(onChange);
        return widget;
    }
}
