package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link DividerWidget}.
@NotNullByDefault
public final class Divider extends AbstractWidgetSpec<Divider> {
    /// Auto-oriented divider singleton.
    public static final Divider AUTO = new Divider(WidgetModifiers.EMPTY, null);
    /// Horizontal divider singleton.
    public static final Divider HORIZONTAL = new Divider(WidgetModifiers.EMPTY, false);
    /// Vertical divider singleton.
    public static final Divider VERTICAL = new Divider(WidgetModifiers.EMPTY, true);

    /// {@code null} for auto, {@code true} for vertical, {@code false} for horizontal.
    private final @Nullable Boolean vertical;

    /// Constructs a divider spec.
    private Divider(WidgetModifiers modifiers, @Nullable Boolean vertical) {
        super(modifiers);
        this.vertical = vertical;
    }

    /// Returns an orientation-adaptive divider spec.
    public static Divider auto() { return AUTO; }

    /// Returns a horizontal divider spec.
    public static Divider horizontal() { return HORIZONTAL; }

    /// Returns a vertical divider spec.
    public static Divider vertical() { return VERTICAL; }

    @Override
    protected Divider withModifiers(WidgetModifiers next) {
        return new Divider(next, vertical);
    }

    @Override
    protected Widget createWidget() {
        if (vertical == null) return DividerWidget.auto();
        return vertical ? DividerWidget.vertical() : DividerWidget.horizontal();
    }
}
