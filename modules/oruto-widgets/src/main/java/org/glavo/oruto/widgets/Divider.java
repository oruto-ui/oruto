package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link DividerWidget}.
@NotNullByDefault
public final class Divider extends AbstractWidgetSpec<Divider> {
    /// Horizontal divider singleton.
    public static final Divider HORIZONTAL = new Divider(WidgetModifiers.EMPTY, false, null, 0f);
    /// Vertical divider singleton.
    public static final Divider VERTICAL = new Divider(WidgetModifiers.EMPTY, true, null, 0f);
    /// Auto-oriented divider singleton.
    public static final Divider AUTO = new Divider(WidgetModifiers.EMPTY, null, null, 0f);

    /// {@code null} for auto, {@code true} for vertical, {@code false} for horizontal.
    private final @Nullable Boolean vertical;
    /// Optional centered label text.
    private final @Nullable String label;
    /// End inset in logical pixels.
    private final float inset;

    /// Constructs a divider spec.
    private Divider(WidgetModifiers modifiers, @Nullable Boolean vertical, @Nullable String label, float inset) {
        super(modifiers);
        this.vertical = vertical;
        this.label = label;
        this.inset = inset;
    }

    /// Returns an orientation-adaptive divider spec.
    public static Divider auto() { return AUTO; }

    /// Returns a horizontal divider spec.
    public static Divider horizontal() { return HORIZONTAL; }

    /// Returns a vertical divider spec.
    public static Divider vertical() { return VERTICAL; }

    /// Returns a copy setting the optional centered {@code label}.
    public Divider label(@Nullable String label) {
        return new Divider(modifiers, vertical, label, inset);
    }

    /// Returns a copy setting the end {@code inset} in logical pixels.
    public Divider inset(float inset) {
        return new Divider(modifiers, vertical, label, Math.max(0f, inset));
    }

    @Override
    protected Divider withModifiers(WidgetModifiers next) {
        return new Divider(next, vertical, label, inset);
    }

    @Override
    protected Widget createWidget() {
        var widget = vertical == null ? DividerWidget.auto()
                : vertical ? DividerWidget.vertical() : DividerWidget.horizontal();
        if (label != null) widget.label(label);
        if (inset > 0f) widget.inset(inset);
        return widget;
    }
}
