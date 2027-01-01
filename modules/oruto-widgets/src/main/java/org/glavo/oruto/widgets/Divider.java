package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link DividerWidget}.
@NotNullByDefault
public final class Divider extends AbstractWidgetSpec<Divider> {
    /// Horizontal divider singleton.
    public static final Divider HORIZONTAL = new Divider(WidgetModifiers.EMPTY, false, null, null, 0f, 0f, Float.NaN, null);
    /// Vertical divider singleton.
    public static final Divider VERTICAL = new Divider(WidgetModifiers.EMPTY, true, null, null, 0f, 0f, Float.NaN, null);
    /// Auto-oriented divider singleton.
    public static final Divider AUTO = new Divider(WidgetModifiers.EMPTY, null, null, null, 0f, 0f, Float.NaN, null);

    /// {@code null} for auto, {@code true} for vertical, {@code false} for horizontal.
    private final @Nullable Boolean vertical;
    /// Optional centered label text.
    private final @Nullable String label;
    /// Optional section subheader caption.
    private final @Nullable String subheader;
    /// Leading logical inset in dp.
    private final float startInset;
    /// Trailing logical inset in dp.
    private final float endInset;
    /// Optional rule stroke thickness override in dp (`Float.NaN` uses the skin default).
    private final float thickness;
    /// Optional explicit rule color override.
    private final @Nullable Color color;

    /// Constructs a divider spec.
    private Divider(WidgetModifiers modifiers, @Nullable Boolean vertical,
                    @Nullable String label, @Nullable String subheader,
                    float startInset, float endInset, float thickness, @Nullable Color color) {
        super(modifiers);
        this.vertical = vertical;
        this.label = label;
        this.subheader = subheader;
        this.startInset = startInset;
        this.endInset = endInset;
        this.thickness = thickness;
        this.color = color;
    }

    /// Returns an orientation-adaptive divider spec.
    public static Divider auto() { return AUTO; }

    /// Returns a horizontal divider spec.
    public static Divider horizontal() { return HORIZONTAL; }

    /// Returns a vertical divider spec.
    public static Divider vertical() { return VERTICAL; }

    /// Returns a copy setting the optional centered {@code label}.
    public Divider label(@Nullable String label) {
        return new Divider(modifiers, vertical, label, subheader, startInset, endInset, thickness, color);
    }

    /// Returns a copy setting the optional section {@code subheader}.
    public Divider subheader(@Nullable String subheader) {
        return new Divider(modifiers, vertical, label, subheader, startInset, endInset, thickness, color);
    }

    /// Returns a copy setting symmetric leading and trailing insets in logical pixels.
    public Divider inset(float inset) {
        float clamped = Math.max(0f, inset);
        return new Divider(modifiers, vertical, label, subheader, clamped, clamped, thickness, color);
    }

    /// Returns a copy setting asymmetric logical leading and trailing insets in dp.
    public Divider insets(float startInset, float endInset) {
        return new Divider(modifiers, vertical, label, subheader,
                Math.max(0f, startInset), Math.max(0f, endInset), thickness, color);
    }

    /// Returns a copy with custom stroke thickness in dp.
    public Divider thickness(float dp) {
        if (!(dp > 0f) || !Float.isFinite(dp)) throw new IllegalArgumentException("Invalid divider thickness");
        return new Divider(modifiers, vertical, label, subheader, startInset, endInset, dp, color);
    }

    /// Returns a copy with an explicit rule color override.
    public Divider color(@Nullable Color override) {
        return new Divider(modifiers, vertical, label, subheader, startInset, endInset, thickness, override);
    }

    @Override
    protected Divider withModifiers(WidgetModifiers next) {
        return new Divider(next, vertical, label, subheader, startInset, endInset, thickness, color);
    }

    @Override
    protected Widget createWidget() {
        var widget = vertical == null ? DividerWidget.auto()
                : vertical ? DividerWidget.vertical() : DividerWidget.horizontal();
        if (label != null) widget.label(label);
        if (subheader != null) widget.subheader(subheader);
        if (startInset > 0f || endInset > 0f) widget.insets(startInset, endInset);
        if (!Float.isNaN(thickness)) widget.thickness(thickness);
        if (color != null) widget.color(color);
        return widget;
    }
}
