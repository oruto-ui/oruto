package org.glavo.oruto.theme.material3.component;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.Divider;
import org.glavo.oruto.widgets.DividerWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Thin Material Design 3 preset factory delegating to {@link Divider} and {@link DividerWidget}.
@NotNullByDefault
public final class M3Divider extends AbstractWidgetSpec<M3Divider> {
    /// Underlying lookless divider specification carrying orientation, insets, thickness, color, and subheader.
    private final Divider delegate;

    private M3Divider(WidgetModifiers modifiers, Divider delegate) {
        super(modifiers);
        this.delegate = delegate;
    }

    /// Creates a full-bleed horizontal MD3 divider.
    public static M3Divider horizontal() {
        return new M3Divider(WidgetModifiers.EMPTY, Divider.horizontal().thickness(1f));
    }

    /// Creates a full-bleed vertical MD3 divider.
    public static M3Divider vertical() {
        return new M3Divider(WidgetModifiers.EMPTY, Divider.vertical().thickness(1f));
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
        return new M3Divider(WidgetModifiers.EMPTY, Divider.horizontal().insets(startInset, endInset).thickness(1f));
    }

    /// Returns a copy with custom stroke thickness in dp.
    public M3Divider thickness(float dp) {
        return new M3Divider(modifiers, delegate.thickness(dp));
    }

    /// Returns a copy with an explicit rule color override.
    public M3Divider color(@Nullable Color override) {
        return new M3Divider(modifiers, delegate.color(override));
    }

    /// Returns a copy displaying an MD3 `titleSmall` subheader caption below/beside the rule.
    public M3Divider subheader(@Nullable String label) {
        return new M3Divider(modifiers, delegate.subheader(label));
    }

    /// Returns a copy updating logical start and end insets.
    public M3Divider insets(float startInset, float endInset) {
        return new M3Divider(modifiers, delegate.insets(startInset, endInset));
    }

    @Override
    protected M3Divider withModifiers(WidgetModifiers next) {
        return new M3Divider(next, delegate);
    }

    @Override
    protected Widget createWidget() {
        return delegate.materialize();
    }
}
