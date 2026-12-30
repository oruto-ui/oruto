package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.Prop;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ActionButtonWidget}.
@NotNullByDefault
public final class ActionButton extends AbstractWidgetSpec<ActionButton> {
    /// Static or reactive label slot.
    private final @Nullable Prop<String> label;
    /// Optional click handler.
    private final @Nullable Runnable onClick;
    /// Optional unified {@link UIAction} source.
    private final @Nullable UIAction action;
    /// Optional variant slot.
    private final @Nullable Prop<ControlVariant> variant;
    /// Optional control style.
    private final @Nullable ControlStyle controlStyle;
    /// Optional control size.
    private final @Nullable ControlSize size;
    /// Optional semantic role.
    private final @Nullable ActionRole role;
    /// Optional leading icon.
    private final @Nullable StandardIcon leadingIcon;
    /// Optional trailing icon.
    private final @Nullable StandardIcon trailingIcon;
    /// Optional keyboard accelerator.
    private final @Nullable KeyboardAccelerator accelerator;

    /// Full immutable constructor.
    private ActionButton(
            WidgetModifiers modifiers,
            @Nullable Prop<String> label,
            @Nullable Runnable onClick,
            @Nullable UIAction action,
            @Nullable Prop<ControlVariant> variant,
            @Nullable ControlStyle controlStyle,
            @Nullable ControlSize size,
            @Nullable ActionRole role,
            @Nullable StandardIcon leadingIcon,
            @Nullable StandardIcon trailingIcon,
            @Nullable KeyboardAccelerator accelerator
    ) {
        super(modifiers);
        this.label = label;
        this.onClick = onClick;
        this.action = action;
        this.variant = variant;
        this.controlStyle = controlStyle;
        this.size = size;
        this.role = role;
        this.leadingIcon = leadingIcon;
        this.trailingIcon = trailingIcon;
        this.accelerator = accelerator;
    }

    /// Creates a button spec with a static label and click handler.
    public static ActionButton of(String label, Runnable onClick) {
        return new ActionButton(WidgetModifiers.EMPTY, Prop.of(Objects.requireNonNull(label, "label")),
                Objects.requireNonNull(onClick, "onClick"), null, null, null, null, null, null, null, null);
    }

    /// Creates a button spec with a reactive label signal and click handler.
    public static ActionButton of(ReadableSignal<String> label, Runnable onClick) {
        return new ActionButton(WidgetModifiers.EMPTY, Prop.bind(label),
                Objects.requireNonNull(onClick, "onClick"), null, null, null, null, null, null, null, null);
    }

    /// Creates a button spec driven by a unified {@link UIAction}.
    public static ActionButton of(UIAction action) {
        return new ActionButton(WidgetModifiers.EMPTY, null, null, Objects.requireNonNull(action, "action"),
                null, null, null, null, null, null, null);
    }

    @Override
    protected ActionButton withModifiers(WidgetModifiers next) {
        return new ActionButton(next, label, onClick, action, variant, controlStyle, size,
                role, leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy with static control variant.
    public ActionButton variant(ControlVariant variant) {
        return new ActionButton(modifiers, label, onClick, action,
                Prop.of(Objects.requireNonNull(variant, "variant")), controlStyle, size,
                role, leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy binding reactive control variant.
    public ActionButton variant(ReadableSignal<ControlVariant> signal) {
        return new ActionButton(modifiers, label, onClick, action, Prop.bind(signal),
                controlStyle, size, role, leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy with control style.
    public ActionButton controlStyle(ControlStyle style) {
        return new ActionButton(modifiers, label, onClick, action, variant,
                Objects.requireNonNull(style, "style"), size, role, leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy with control size.
    public ActionButton size(ControlSize size) {
        return new ActionButton(modifiers, label, onClick, action, variant, controlStyle,
                Objects.requireNonNull(size, "size"), role, leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy with semantic action role.
    public ActionButton role(ActionRole role) {
        return new ActionButton(modifiers, label, onClick, action, variant, controlStyle,
                size, Objects.requireNonNull(role, "role"), leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy with optional leading icon.
    public ActionButton leadingIcon(@Nullable StandardIcon icon) {
        return new ActionButton(modifiers, label, onClick, action, variant, controlStyle,
                size, role, icon, trailingIcon, accelerator);
    }

    /// Returns a copy with optional trailing icon.
    public ActionButton trailingIcon(@Nullable StandardIcon icon) {
        return new ActionButton(modifiers, label, onClick, action, variant, controlStyle,
                size, role, leadingIcon, icon, accelerator);
    }

    /// Returns a copy binding a keyboard accelerator.
    public ActionButton accelerator(KeyboardAccelerator accelerator) {
        return new ActionButton(modifiers, label, onClick, action, variant, controlStyle,
                size, role, leadingIcon, trailingIcon, Objects.requireNonNull(accelerator, "accelerator"));
    }

    @Override
    protected Widget createWidget() {
        ActionButtonWidget button;
        if (action != null) {
            button = ActionButtonWidget.of(action);
        } else {
            var lbl = Objects.requireNonNull(label);
            button = lbl.isDynamic()
                    ? ActionButtonWidget.of(Objects.requireNonNullElse(lbl.peek(), ""), Objects.requireNonNull(onClick))
                            .bindLabel(() -> Objects.requireNonNullElse(lbl.peek(), ""))
                    : ActionButtonWidget.of(Objects.requireNonNullElse(lbl.peek(), ""), Objects.requireNonNull(onClick));
            if (lbl.isDynamic()) {
                lbl.apply(button, next -> button.bindLabel(() -> Objects.requireNonNullElse(next, "")));
            }
        }
        if (variant != null) {
            variant.apply(button, v -> {
                if (v != null) button.variant(v);
            });
        }
        if (controlStyle != null) button.controlStyle(controlStyle);
        if (size != null) button.size(size);
        if (role != null) button.role(role);
        if (leadingIcon != null) button.leadingIcon(leadingIcon);
        if (trailingIcon != null) button.trailingIcon(trailingIcon);
        if (accelerator != null) button.accelerator(accelerator);
        return button;
    }
}
