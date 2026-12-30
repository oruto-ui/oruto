package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link IconButton}.
@NotNullByDefault
public final class IconButtonSpec extends AbstractWidgetSpec<IconButtonSpec> {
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
    private IconButtonSpec(WidgetModifiers modifiers, StandardIcon icon, String accessibleName, Runnable onClick,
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
    public static IconButtonSpec of(StandardIcon icon, String accessibleName, Runnable onClick) {
        return new IconButtonSpec(WidgetModifiers.EMPTY, icon, accessibleName, onClick, null, null, null, null);
    }

    @Override
    protected IconButtonSpec withModifiers(WidgetModifiers next) {
        return new IconButtonSpec(next, icon, accessibleName, onClick, shape, variant, controlStyle, size);
    }

    /// Returns a copy with updated shape.
    public IconButtonSpec shape(IconButtonShape shape) {
        return new IconButtonSpec(modifiers, icon, accessibleName, onClick,
                Objects.requireNonNull(shape, "shape"), variant, controlStyle, size);
    }

    /// Returns a copy with updated variant.
    public IconButtonSpec variant(ControlVariant variant) {
        return new IconButtonSpec(modifiers, icon, accessibleName, onClick, shape,
                Objects.requireNonNull(variant, "variant"), controlStyle, size);
    }

    /// Returns a copy with updated control style.
    public IconButtonSpec controlStyle(ControlStyle controlStyle) {
        return new IconButtonSpec(modifiers, icon, accessibleName, onClick, shape, variant,
                Objects.requireNonNull(controlStyle, "controlStyle"), size);
    }

    /// Returns a copy with updated size.
    public IconButtonSpec size(ControlSize size) {
        return new IconButtonSpec(modifiers, icon, accessibleName, onClick, shape, variant, controlStyle,
                Objects.requireNonNull(size, "size"));
    }

    @Override
    protected Widget createWidget() {
        var button = IconButton.of(icon, accessibleName, onClick);
        if (shape != null) button.shape(shape);
        if (variant != null) button.variant(variant);
        if (controlStyle != null) button.controlStyle(controlStyle);
        if (size != null) button.size(size);
        return button;
    }
}
