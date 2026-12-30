package org.glavo.oruto.widgets.spec;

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
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.UIAction;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ActionButton}.
@NotNullByDefault
public final class ActionButtonSpec extends AbstractWidgetSpec<ActionButtonSpec> {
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
    private ActionButtonSpec(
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
    public static ActionButtonSpec of(String label, Runnable onClick) {
        return new ActionButtonSpec(WidgetModifiers.EMPTY, Prop.of(Objects.requireNonNull(label, "label")),
                Objects.requireNonNull(onClick, "onClick"), null, null, null, null, null, null, null, null);
    }

    /// Creates a button spec with a reactive label signal and click handler.
    public static ActionButtonSpec of(ReadableSignal<String> label, Runnable onClick) {
        return new ActionButtonSpec(WidgetModifiers.EMPTY, Prop.bind(label),
                Objects.requireNonNull(onClick, "onClick"), null, null, null, null, null, null, null, null);
    }

    /// Creates a button spec driven by a unified {@link UIAction}.
    public static ActionButtonSpec of(UIAction action) {
        return new ActionButtonSpec(WidgetModifiers.EMPTY, null, null, Objects.requireNonNull(action, "action"),
                null, null, null, null, null, null, null);
    }

    @Override
    protected ActionButtonSpec withModifiers(WidgetModifiers next) {
        return new ActionButtonSpec(next, label, onClick, action, variant, controlStyle, size,
                role, leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy with static control variant.
    public ActionButtonSpec variant(ControlVariant variant) {
        return new ActionButtonSpec(modifiers, label, onClick, action,
                Prop.of(Objects.requireNonNull(variant, "variant")), controlStyle, size,
                role, leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy binding reactive control variant.
    public ActionButtonSpec variant(ReadableSignal<ControlVariant> signal) {
        return new ActionButtonSpec(modifiers, label, onClick, action, Prop.bind(signal),
                controlStyle, size, role, leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy with control style.
    public ActionButtonSpec controlStyle(ControlStyle style) {
        return new ActionButtonSpec(modifiers, label, onClick, action, variant,
                Objects.requireNonNull(style, "style"), size, role, leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy with control size.
    public ActionButtonSpec size(ControlSize size) {
        return new ActionButtonSpec(modifiers, label, onClick, action, variant, controlStyle,
                Objects.requireNonNull(size, "size"), role, leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy with semantic action role.
    public ActionButtonSpec role(ActionRole role) {
        return new ActionButtonSpec(modifiers, label, onClick, action, variant, controlStyle,
                size, Objects.requireNonNull(role, "role"), leadingIcon, trailingIcon, accelerator);
    }

    /// Returns a copy with optional leading icon.
    public ActionButtonSpec leadingIcon(@Nullable StandardIcon icon) {
        return new ActionButtonSpec(modifiers, label, onClick, action, variant, controlStyle,
                size, role, icon, trailingIcon, accelerator);
    }

    /// Returns a copy with optional trailing icon.
    public ActionButtonSpec trailingIcon(@Nullable StandardIcon icon) {
        return new ActionButtonSpec(modifiers, label, onClick, action, variant, controlStyle,
                size, role, leadingIcon, icon, accelerator);
    }

    /// Returns a copy binding a keyboard accelerator.
    public ActionButtonSpec accelerator(KeyboardAccelerator accelerator) {
        return new ActionButtonSpec(modifiers, label, onClick, action, variant, controlStyle,
                size, role, leadingIcon, trailingIcon, Objects.requireNonNull(accelerator, "accelerator"));
    }

    @Override
    protected Widget createWidget() {
        ActionButton button;
        if (action != null) {
            button = ActionButton.of(action);
        } else {
            var lbl = Objects.requireNonNull(label);
            button = lbl.isDynamic()
                    ? ActionButton.of(Objects.requireNonNullElse(lbl.peek(), ""), Objects.requireNonNull(onClick))
                            .bindLabel(() -> Objects.requireNonNullElse(lbl.peek(), ""))
                    : ActionButton.of(Objects.requireNonNullElse(lbl.peek(), ""), Objects.requireNonNull(onClick));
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
