package org.glavo.oruto.theme.fluent2;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.theme.AdaptivePolicy;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;

/// Public entry points for Microsoft Fluent 2 themes.
@NotNullByDefault
public final class Fluent2Themes {
    /// Light theme preset with classic Windows accent `#0067C0`.
    private static final Theme LIGHT = build(ThemeAppearance.LIGHT, Fluent2Tokens.LIGHT, null);
    /// Dark theme preset with readable accent `#60CDFF`.
    private static final Theme DARK = build(ThemeAppearance.DARK, Fluent2Tokens.DARK, null);
    /// High-contrast theme preset.
    private static final Theme HIGH_CONTRAST = build(ThemeAppearance.HIGH_CONTRAST, Fluent2Tokens.HIGH_CONTRAST, null);

    /// Static factories only.
    private Fluent2Themes() {}

    /// Returns the Fluent 2 light theme preset.
    public static Theme light() {
        return LIGHT;
    }

    /// Returns the Fluent 2 dark theme preset.
    public static Theme dark() {
        return DARK;
    }

    /// Returns the Fluent 2 high-contrast theme preset.
    public static Theme highContrast() {
        return HIGH_CONTRAST;
    }

    /// Returns a Fluent 2 theme adapted to {@code accent} with guaranteed accessible button contrast.
    public static Theme fromAccent(Color accent, boolean dark) {
        Objects.requireNonNull(accent, "accent");
        var mode = dark ? ThemeAppearance.DARK : ThemeAppearance.LIGHT;
        return build(mode, Fluent2Tokens.fromAccentPalette(accent, dark), accent);
    }

    /// Resolves the best Fluent 2 theme for {@code appearance}, honoring high-contrast and system accent color.
    public static Theme resolve(SystemAppearance appearance) {
        Objects.requireNonNull(appearance, "appearance");
        if (appearance.highContrast()) return HIGH_CONTRAST;
        boolean dark = appearance.colorScheme() == org.glavo.oruto.spi.host.ColorScheme.DARK;
        Color accent = appearance.accentColor();
        return accent != null ? fromAccent(accent, dark) : (dark ? DARK : LIGHT);
    }

    /// Constructs a theme wired with {@link AdaptivePolicy#FLUENT_2} and dynamic palette resolution.
    private static Theme build(ThemeAppearance mode, org.glavo.oruto.theme.ThemePalette palette,
                               @org.jetbrains.annotations.Nullable Color customAccent) {
        return new Theme(mode, palette, Density.COMFORTABLE, Fluent2Tokens.METRICS, Fluent2Tokens.MOTION, Fluent2Skins.REGISTRY)
                .withExtension(AdaptivePolicy.class, AdaptivePolicy.FLUENT_2)
                .withPaletteResolver(next -> switch (next) {
                    case HIGH_CONTRAST -> Fluent2Tokens.HIGH_CONTRAST;
                    case DARK -> customAccent == null ? Fluent2Tokens.DARK
                            : Fluent2Tokens.fromAccentPalette(customAccent, true);
                    case LIGHT -> customAccent == null ? Fluent2Tokens.LIGHT
                            : Fluent2Tokens.fromAccentPalette(customAccent, false);
                });
    }
}
