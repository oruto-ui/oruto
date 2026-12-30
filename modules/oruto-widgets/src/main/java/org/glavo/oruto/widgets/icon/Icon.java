package org.glavo.oruto.widgets.icon;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link IconWidget}.
@NotNullByDefault
public final class Icon extends AbstractWidgetSpec<Icon> {
    /// Icon glyph identifier.
    private final StandardIcon icon;
    /// Optional explicit square size in logical units.
    private final @Nullable Float size;
    /// Optional explicit tint color override.
    private final @Nullable Color color;

    /// Full immutable constructor.
    private Icon(WidgetModifiers modifiers, StandardIcon icon, @Nullable Float size, @Nullable Color color) {
        super(modifiers);
        this.icon = Objects.requireNonNull(icon, "icon");
        this.size = size;
        this.color = color;
    }

    /// Creates a declarative icon displaying {@code icon}.
    public static Icon of(StandardIcon icon) {
        return new Icon(WidgetModifiers.EMPTY, icon, null, null);
    }

    @Override
    protected Icon withModifiers(WidgetModifiers next) {
        return new Icon(next, icon, size, color);
    }

    /// Returns a copy setting logical icon size.
    public Icon size(float size) {
        return new Icon(modifiers, icon, size, color);
    }

    /// Returns a copy overriding icon color.
    public Icon color(@Nullable Color color) {
        return new Icon(modifiers, icon, size, color);
    }

    @Override
    protected Widget createWidget() {
        var widget = IconWidget.of(icon);
        if (size != null) widget.size(size);
        if (color != null) widget.color(color);
        return widget;
    }
}
