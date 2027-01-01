package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;

/// Pluggable theme skin resolving visual tokens for lookless {@link CardWidget} surfaces.
///
/// Themes may register an implementation via {@code Theme.withExtension(CardSkin.class, skin)};
/// when absent, {@link #DEFAULT} provides neutral Spectrum 2-compatible styling.
@NotNullByDefault
public interface CardSkin {
    /// Shared transparent shadow sentinel.
    Shadow NO_SHADOW = Shadow.outer(0f, 0f, 0f, Color.TRANSPARENT);

    /// Default inner card padding.
    Insets DEFAULT_PADDING = Insets.all(16f);

    /// Default theme-neutral card skin.
    CardSkin DEFAULT = new CardSkin() {};

    /// Resolves the active {@link CardSkin} registered on {@code theme}, falling back to {@link #DEFAULT}.
    static CardSkin resolve(Theme theme) {
        CardSkin skin = theme.extension(CardSkin.class);
        return skin != null ? skin : DEFAULT;
    }

    /// Resolves the surface background color for {@code variant} and selection state.
    default Color background(Theme theme, CardVariant variant, boolean selected) {
        var p = theme.palette();
        return switch (variant) {
            case ELEVATED -> selected ? p.surfaceElevated().lerpOklab(p.accent(), 0.08f) : p.surfaceElevated();
            case FILLED -> selected ? p.selectionFill() : p.surfaceSubtle();
            case OUTLINED -> selected ? p.surface().lerpOklab(p.accent(), 0.06f) : p.surface();
        };
    }

    /// Resolves the border stroke color for {@code variant} and selection state.
    default Color borderColor(Theme theme, CardVariant variant, boolean selected) {
        var p = theme.palette();
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        if (selected) return p.accent();
        return switch (variant) {
            case ELEVATED, FILLED -> hc ? p.border() : Color.TRANSPARENT;
            case OUTLINED -> p.border();
        };
    }

    /// Resolves the border stroke width in logical dp.
    default float borderWidth(Theme theme, CardVariant variant, boolean selected) {
        var m = theme.metrics();
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        if (selected) return m.stroke().toLogical(1f);
        return switch (variant) {
            case ELEVATED, FILLED -> hc ? m.hairline().toLogical(1f) : 0f;
            case OUTLINED -> m.hairline().toLogical(1f);
        };
    }

    /// Resolves rounded corner radii using {@code explicitRadius} when finite, or the theme default.
    default CornerRadii cornerRadii(Theme theme, float explicitRadius) {
        float r = Float.isNaN(explicitRadius) ? theme.metrics().radiusMd() : explicitRadius;
        return CornerRadii.all(r);
    }

    /// Resolves the elevation shadow for {@code variant}.
    default Shadow shadow(Theme theme, CardVariant variant) {
        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) return NO_SHADOW;
        return variant == CardVariant.ELEVATED ? theme.metrics().elevationSm() : NO_SHADOW;
    }

    /// Returns the default inner padding applied when none is specified explicitly on the card.
    default Insets defaultPadding() {
        return DEFAULT_PADDING;
    }
}
