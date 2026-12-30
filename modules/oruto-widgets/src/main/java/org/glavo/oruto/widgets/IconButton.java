package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link IconButtonWidget}.
@NotNullByDefault
public final class IconButton extends AbstractWidgetSpec<IconButton> {
    /// Icon rendered inside the button.
    private final StandardIcon icon;
    /// Accessible name.
    private final String accessibleName;
    /// Click callback.
    private final Runnable onClick;
    /// Optional shape.
    private final @Nullable IconButtonShape shape;
    /// Optional variant.
    private final @Nullable ControlVariant variant;
    /// Optional control style.
    private final @Nullable ControlStyle controlStyle;
    /// Optional size.
    private final @Nullable ControlSize size;

    /// Full immutable constructor.
    private IconButton(WidgetModifiers modifiers, StandardIcon icon, String accessibleName, Runnable onClick,
                           @Nullable IconButtonShape shape, @Nullable ControlVariant variant,
                           @Nullable ControlStyle controlStyle, @Nullable ControlSize size) {
        super(modifiers);
        this.icon = Objects.requireNonNull(icon, "icon");
        this.accessibleName = Objects.requireNonNull(accessibleName, "accessibleName");
        this.onClick = Objects.requireNonNull(onClick, "onClick");
        this.shape = shape;
        this.variant = variant;
        this.controlStyle = controlStyle;
        this.size = size;
    }

    /// Creates an icon button spec.
    public static IconButton of(StandardIcon icon, String accessibleName, Runnable onClick) {
        return new IconButton(WidgetModifiers.EMPTY, icon, accessibleName, onClick, null, null, null, null);
    }

    @Override
    protected IconButton withModifiers(WidgetModifiers next) {
        return new IconButton(next, icon, accessibleName, onClick, shape, variant, controlStyle, size);
    }

    /// Returns a copy with updated shape.
    public IconButton shape(IconButtonShape shape) {
        return new IconButton(modifiers, icon, accessibleName, onClick,
                Objects.requireNonNull(shape, "shape"), variant, controlStyle, size);
    }

    /// Returns a copy with updated variant.
    public IconButton variant(ControlVariant variant) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape,
                Objects.requireNonNull(variant, "variant"), controlStyle, size);
    }

    /// Returns a copy with updated control style.
    public IconButton controlStyle(ControlStyle controlStyle) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape, variant,
                Objects.requireNonNull(controlStyle, "controlStyle"), size);
    }

    /// Returns a copy with updated size.
    public IconButton size(ControlSize size) {
        return new IconButton(modifiers, icon, accessibleName, onClick, shape, variant, controlStyle,
                Objects.requireNonNull(size, "size"));
    }

    @Override
    protected Widget createWidget() {
        var button = IconButtonWidget.of(icon, accessibleName, onClick);
        if (shape != null) button.shape(shape);
        if (variant != null) button.variant(variant);
        if (controlStyle != null) button.controlStyle(controlStyle);
        if (size != null) button.size(size);
        return button;
    }
}
