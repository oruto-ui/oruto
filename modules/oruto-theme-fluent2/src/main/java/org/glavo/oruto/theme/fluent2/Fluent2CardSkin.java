package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.CardSkin;
import org.glavo.oruto.widgets.CardVariant;
import org.jetbrains.annotations.NotNullByDefault;

/// Fluent 2 {@link CardSkin} giving neutral {@code Card} widgets WinUI 3 `8dp` corners,
/// subtle card borders, and selection tints.
@NotNullByDefault
final class Fluent2CardSkin implements CardSkin {
    /// Shared stateless singleton registered on Fluent 2 themes.
    static final Fluent2CardSkin INSTANCE = new Fluent2CardSkin();

    private Fluent2CardSkin() {}

    @Override
    public Color background(Theme theme, CardVariant variant, boolean selected) {
        var p = theme.palette();
        return switch (variant) {
            case ELEVATED -> selected ? p.selectionFill() : p.surfaceElevated();
            case FILLED -> selected ? p.selectionFill() : p.surfaceSubtle();
            case OUTLINED -> selected ? p.selectionFill() : p.surface();
        };
    }

    @Override
    public Color borderColor(Theme theme, CardVariant variant, boolean selected) {
        var p = theme.palette();
        if (selected) return p.accent();
        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) return p.border();
        return variant == CardVariant.FILLED ? p.borderSubtle() : p.border();
    }

    @Override
    public float borderWidth(Theme theme, CardVariant variant, boolean selected) {
        if (selected) return 1.5f;
        return 1f;
    }

    @Override
    public CornerRadii cornerRadii(Theme theme, float explicitRadius) {
        return CornerRadii.all(Float.isNaN(explicitRadius) ? 8f : explicitRadius);
    }

    @Override
    public Shadow shadow(Theme theme, CardVariant variant) {
        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) return NO_SHADOW;
        return variant == CardVariant.ELEVATED ? theme.metrics().elevationSm() : NO_SHADOW;
    }
}
