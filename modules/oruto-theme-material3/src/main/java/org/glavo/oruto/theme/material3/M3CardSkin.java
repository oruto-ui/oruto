package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.CardSkin;
import org.glavo.oruto.widgets.CardVariant;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 {@link CardSkin} giving neutral {@code Card} widgets MD3 tonal container fills,
/// `outlineVariant` borders, `shapes().medium()` corners, and MD3 elevation shadows.
@NotNullByDefault
final class M3CardSkin implements CardSkin {
    /// Shared stateless singleton registered on Material 3 themes.
    static final M3CardSkin INSTANCE = new M3CardSkin();

    private M3CardSkin() {}

    @Override
    public Color background(Theme theme, CardVariant variant, boolean selected) {
        var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return CardSkin.super.background(theme, variant, selected);
        var c = tokens.colors();
        return switch (variant) {
            case ELEVATED -> selected ? c.primaryContainer() : c.surfaceContainerLow();
            case FILLED -> selected ? c.secondaryContainer() : c.surfaceContainerHighest();
            case OUTLINED -> selected ? c.secondaryContainer() : c.surface();
        };
    }

    @Override
    public Color borderColor(Theme theme, CardVariant variant, boolean selected) {
        var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return CardSkin.super.borderColor(theme, variant, selected);
        var c = tokens.colors();
        if (selected) return c.primary();
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        return switch (variant) {
            case ELEVATED, FILLED -> hc ? c.outline() : Color.TRANSPARENT;
            case OUTLINED -> c.outlineVariant();
        };
    }

    @Override
    public float borderWidth(Theme theme, CardVariant variant, boolean selected) {
        if (selected) return 1.5f;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        return switch (variant) {
            case ELEVATED, FILLED -> hc ? 1f : 0f;
            case OUTLINED -> 1f;
        };
    }

    @Override
    public CornerRadii cornerRadii(Theme theme, float explicitRadius) {
        if (!Float.isNaN(explicitRadius)) return CornerRadii.all(explicitRadius);
        var tokens = theme.extension(Material3Tokens.class);
        return CornerRadii.all(tokens != null ? tokens.shapes().medium() : theme.metrics().radiusMd());
    }

    @Override
    public Shadow shadow(Theme theme, CardVariant variant) {
        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) return NO_SHADOW;
        return variant == CardVariant.ELEVATED
                ? Shadow.outer(0f, 1f, 3f, Color.argb8(0x24000000))
                : NO_SHADOW;
    }
}
