package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ToggleSwitch}.
@NotNullByDefault
public final class ToggleSwitchSpec extends AbstractWidgetSpec<ToggleSwitchSpec> {
    /// Label text.
    private final String label;
    /// Initial value for uncontrolled switches.
    private final boolean initial;
    /// Optional external reactive boolean source.
    private final @Nullable ReadableBooleanSignal source;
    /// Optional change listener.
    private final @Nullable Consumer<Boolean> onChange;

    /// Constructs a toggle switch spec.
    private ToggleSwitchSpec(WidgetModifiers modifiers, String label, boolean initial,
                             @Nullable ReadableBooleanSignal source, @Nullable Consumer<Boolean> onChange) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.initial = initial;
        this.source = source;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled toggle switch spec.
    public static ToggleSwitchSpec of(String label, boolean initial) {
        return new ToggleSwitchSpec(WidgetModifiers.EMPTY, label, initial, null, null);
    }

    /// Creates a controlled toggle switch spec.
    public static ToggleSwitchSpec controlled(String label, ReadableBooleanSignal source,
                                              Consumer<Boolean> onChange) {
        return new ToggleSwitchSpec(WidgetModifiers.EMPTY, label, false,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected ToggleSwitchSpec withModifiers(WidgetModifiers next) {
        return new ToggleSwitchSpec(next, label, initial, source, onChange);
    }

    @Override
    protected Widget createWidget() {
        return source != null
                ? ToggleSwitch.controlled(label, source, Objects.requireNonNull(onChange))
                : ToggleSwitch.of(label, initial);
    }
}
