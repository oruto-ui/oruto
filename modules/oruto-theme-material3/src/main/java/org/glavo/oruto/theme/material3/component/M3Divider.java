package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link M3DividerWidget}.
@NotNullByDefault
public final class M3Divider extends AbstractWidgetSpec<M3Divider> {
    /// Whether the divider runs vertically.
    private final boolean vertical;
    /// Logical start inset in dp.
    private final float startInset;
    /// Logical end inset in dp.
    private final float endInset;
    /// Rule stroke thickness in dp.
    private final float thickness;
    /// Optional explicit color override.
    private final @Nullable Color color;
    /// Optional subheader caption.
    private final @Nullable String subheader;

    private M3Divider(WidgetModifiers modifiers, boolean vertical, float startInset, float endInset,
                      float thickness, @Nullable Color color, @Nullable String subheader) {
        super(modifiers);
        this.vertical = vertical;
        this.startInset = startInset;
        this.endInset = endInset;
        this.thickness = thickness;
        this.color = color;
        this.subheader = subheader;
    }

    /// Creates a full-bleed horizontal MD3 divider.
    public static M3Divider horizontal() {
        return new M3Divider(WidgetModifiers.EMPTY, false, 0f, 0f, 1f, null, null);
    }

    /// Creates a full-bleed vertical MD3 divider.
    public static M3Divider vertical() {
        return new M3Divider(WidgetModifiers.EMPTY, true, 0f, 0f, 1f, null, null);
    }

    /// Creates a horizontal MD3 inset divider (`16dp` start inset, `0dp` end inset).
    public static M3Divider inset() {
        return inset(16f, 0f);
    }

    /// Creates a horizontal MD3 middle-inset divider (`16dp` start and end insets).
    public static M3Divider middleInset() {
        return inset(16f, 16f);
    }

    /// Creates a horizontal MD3 divider with explicit logical start and end insets.
    public static M3Divider inset(float startInset, float endInset) {
        return new M3Divider(WidgetModifiers.EMPTY, false, Math.max(0f, startInset), Math.max(0f, endInset), 1f, null, null);
    }

    /// Returns a copy with custom stroke thickness in dp.
    public M3Divider thickness(float dp) {
        if (!(dp > 0f) || !Float.isFinite(dp)) throw new IllegalArgumentException("Invalid divider thickness");
        return new M3Divider(modifiers, vertical, startInset, endInset, dp, color, subheader);
    }

    /// Returns a copy with an explicit rule color override.
    public M3Divider color(@Nullable Color override) {
        return new M3Divider(modifiers, vertical, startInset, endInset, thickness, override, subheader);
    }

    /// Returns a copy displaying an MD3 `titleSmall` subheader caption below/beside the rule.
    public M3Divider subheader(@Nullable String label) {
        return new M3Divider(modifiers, vertical, startInset, endInset, thickness, color, label);
    }

    /// Returns a copy updating logical start and end insets.
    public M3Divider insets(float startInset, float endInset) {
        return new M3Divider(modifiers, vertical, Math.max(0f, startInset), Math.max(0f, endInset),
                thickness, color, subheader);
    }

    @Override
    protected M3Divider withModifiers(WidgetModifiers next) {
        return new M3Divider(next, vertical, startInset, endInset, thickness, color, subheader);
    }

    @Override
    protected Widget createWidget() {
        var widget = new M3DividerWidget(vertical).insets(startInset, endInset).thickness(thickness);
        if (color != null) widget.color(color);
        if (subheader != null) widget.subheader(subheader);
        return widget;
    }
}
