package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ToggleButtonWidget}.
@NotNullByDefault
public final class ToggleButton extends AbstractWidgetSpec<ToggleButton> {
    /// Visible label or accessible name when using custom content.
    private final String label;
    /// Optional custom non-interactive content spec.
    private final @Nullable WidgetSpec content;
    /// Initial uncontrolled boolean state.
    private final boolean initialChecked;
    /// Initial uncontrolled tri-state value.
    private final @Nullable CheckState initialTriState;
    /// Optional controlled boolean signal.
    private final @Nullable ReadableBooleanSignal checkedSignal;
    /// Optional controlled tri-state signal.
    private final @Nullable ReadableSignal<CheckState> triStateSignal;
    /// Optional boolean change callback.
    private final @Nullable Consumer<Boolean> onChange;
    /// Optional tri-state change callback.
    private final @Nullable Consumer<CheckState> onStateChange;
    /// Optional color intent.
    private final @Nullable ControlVariant variant;
    /// Optional surface treatment.
    private final @Nullable ControlStyle controlStyle;
    /// Optional control size.
    private final @Nullable ControlSize size;
    /// Optional leading icon.
    private final @Nullable StandardIcon leadingIcon;
    /// Optional trailing icon.
    private final @Nullable StandardIcon trailingIcon;

    /// Full immutable constructor.
    private ToggleButton(
            WidgetModifiers modifiers,
            String label,
            @Nullable WidgetSpec content,
            boolean initialChecked,
            @Nullable CheckState initialTriState,
            @Nullable ReadableBooleanSignal checkedSignal,
            @Nullable ReadableSignal<CheckState> triStateSignal,
            @Nullable Consumer<Boolean> onChange,
            @Nullable Consumer<CheckState> onStateChange,
            @Nullable ControlVariant variant,
            @Nullable ControlStyle controlStyle,
            @Nullable ControlSize size,
            @Nullable StandardIcon leadingIcon,
            @Nullable StandardIcon trailingIcon
    ) {
        super(modifiers);
        this.label = label;
        this.content = content;
        this.initialChecked = initialChecked;
        this.initialTriState = initialTriState;
        this.checkedSignal = checkedSignal;
        this.triStateSignal = triStateSignal;
        this.onChange = onChange;
        this.onStateChange = onStateChange;
        this.variant = variant;
        this.controlStyle = controlStyle;
        this.size = size;
        this.leadingIcon = leadingIcon;
        this.trailingIcon = trailingIcon;
    }

    /// Creates an uncontrolled toggle button spec starting unchecked.
    public static ToggleButton of(String label) {
        return new ToggleButton(WidgetModifiers.EMPTY, Objects.requireNonNull(label, "label"), null,
                false, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates an uncontrolled boolean toggle button spec.
    public static ToggleButton of(String label, boolean initial, Consumer<Boolean> onChange) {
        return new ToggleButton(WidgetModifiers.EMPTY, Objects.requireNonNull(label, "label"), null,
                initial, null, null, null, Objects.requireNonNull(onChange, "onChange"), null,
                null, null, null, null, null);
    }

    /// Creates a controlled boolean toggle button spec backed by an unboxed {@link ReadableBooleanSignal}.
    public static ToggleButton controlled(ReadableBooleanSignal checked, Consumer<Boolean> onChange, String label) {
        return new ToggleButton(WidgetModifiers.EMPTY, Objects.requireNonNull(label, "label"), null,
                false, null, Objects.requireNonNull(checked, "checked"), null,
                Objects.requireNonNull(onChange, "onChange"), null, null, null, null, null, null);
    }

    /// Creates a controlled boolean toggle button spec matching {@code ToggleButtonWidget.controlled(label, checked, onChange)}.
    public static ToggleButton controlled(String label, ReadableBooleanSignal checked, Consumer<Boolean> onChange) {
        return controlled(checked, onChange, label);
    }

    /// Creates an uncontrolled tri-state toggle button spec.
    public static ToggleButton triState(String label, CheckState initial, Consumer<CheckState> onChange) {
        return new ToggleButton(WidgetModifiers.EMPTY, Objects.requireNonNull(label, "label"), null,
                false, Objects.requireNonNull(initial, "initial"), null, null, null,
                Objects.requireNonNull(onChange, "onChange"), null, null, null, null, null);
    }

    /// Creates a controlled tri-state toggle button spec.
    public static ToggleButton triStateControlled(
            String label, ReadableSignal<CheckState> state, Consumer<CheckState> onChange) {
        return new ToggleButton(WidgetModifiers.EMPTY, Objects.requireNonNull(label, "label"), null,
                false, null, null, Objects.requireNonNull(state, "state"), null,
                Objects.requireNonNull(onChange, "onChange"), null, null, null, null, null);
    }

    /// Creates an uncontrolled hybrid toggle button spec hosting custom non-interactive content.
    public static ToggleButton of(WidgetSpec content, boolean initial, Consumer<Boolean> onChange) {
        return of("", content, initial, onChange);
    }

    /// Creates an uncontrolled hybrid toggle button spec with an explicit accessible name.
    public static ToggleButton of(
            String accessibleName, WidgetSpec content, boolean initial, Consumer<Boolean> onChange) {
        return new ToggleButton(WidgetModifiers.EMPTY, Objects.requireNonNull(accessibleName, "accessibleName"),
                Objects.requireNonNull(content, "content"), initial, null, null, null,
                Objects.requireNonNull(onChange, "onChange"), null, null, null, null, null, null);
    }

    @Override
    protected ToggleButton withModifiers(WidgetModifiers next) {
        return new ToggleButton(next, label, content, initialChecked, initialTriState, checkedSignal, triStateSignal,
                onChange, onStateChange, variant, controlStyle, size, leadingIcon, trailingIcon);
    }

    /// Returns a copy attaching a boolean change listener.
    public ToggleButton onChange(Consumer<Boolean> listener) {
        return new ToggleButton(modifiers, label, content, initialChecked, initialTriState, checkedSignal, triStateSignal,
                Objects.requireNonNull(listener, "listener"), onStateChange, variant, controlStyle, size,
                leadingIcon, trailingIcon);
    }

    /// Returns a copy setting color intent.
    public ToggleButton variant(ControlVariant variant) {
        return new ToggleButton(modifiers, label, content, initialChecked, initialTriState, checkedSignal, triStateSignal,
                onChange, onStateChange, Objects.requireNonNull(variant, "variant"), controlStyle, size,
                leadingIcon, trailingIcon);
    }

    /// Returns a copy setting surface treatment.
    public ToggleButton controlStyle(ControlStyle style) {
        return new ToggleButton(modifiers, label, content, initialChecked, initialTriState, checkedSignal, triStateSignal,
                onChange, onStateChange, variant, Objects.requireNonNull(style, "style"), size,
                leadingIcon, trailingIcon);
    }

    /// Returns a copy setting control size.
    public ToggleButton size(ControlSize size) {
        return new ToggleButton(modifiers, label, content, initialChecked, initialTriState, checkedSignal, triStateSignal,
                onChange, onStateChange, variant, controlStyle, Objects.requireNonNull(size, "size"),
                leadingIcon, trailingIcon);
    }

    /// Returns a copy setting optional leading icon.
    public ToggleButton leadingIcon(@Nullable StandardIcon icon) {
        return new ToggleButton(modifiers, label, content, initialChecked, initialTriState, checkedSignal, triStateSignal,
                onChange, onStateChange, variant, controlStyle, size, icon, trailingIcon);
    }

    /// Returns a copy setting optional trailing icon.
    public ToggleButton trailingIcon(@Nullable StandardIcon icon) {
        return new ToggleButton(modifiers, label, content, initialChecked, initialTriState, checkedSignal, triStateSignal,
                onChange, onStateChange, variant, controlStyle, size, leadingIcon, icon);
    }

    @Override
    protected Widget createWidget() {
        ToggleButtonWidget widget;
        if (triStateSignal != null) {
            widget = ToggleButtonWidget.triStateControlled(label, triStateSignal, Objects.requireNonNull(onStateChange));
        } else if (initialTriState != null) {
            widget = ToggleButtonWidget.triState(label, initialTriState, Objects.requireNonNull(onStateChange));
        } else if (checkedSignal != null) {
            widget = ToggleButtonWidget.controlled(label, checkedSignal, Objects.requireNonNull(onChange));
        } else {
            widget = ToggleButtonWidget.of(label, initialChecked, onChange != null ? onChange : _ -> {});
        }
        if (content != null) widget.content(content.materialize());
        if (variant != null) widget.variant(variant);
        if (controlStyle != null) widget.controlStyle(controlStyle);
        if (size != null) widget.size(size);
        if (leadingIcon != null) widget.leadingIcon(leadingIcon);
        if (trailingIcon != null) widget.trailingIcon(trailingIcon);
        return widget;
    }
}
