package org.glavo.oruto.theme.fluent2;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.theme.AdaptivePolicy;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.SkinRegistry;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeMetrics;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.widgets.CardSkin;
import org.glavo.oruto.widgets.ListItemSkin;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Public entry points for Microsoft Fluent 2 themes.
@NotNullByDefault
public final class Fluent2Theme {
    /// Light theme preset with classic Windows accent `#0067C0`.
    private static final Theme LIGHT = build(ThemeAppearance.LIGHT, Fluent2Tokens.LIGHT, null, Density.COMFORTABLE);
    /// Dark theme preset with readable accent `#60CDFF`.
    private static final Theme DARK = build(ThemeAppearance.DARK, Fluent2Tokens.DARK, null, Density.COMFORTABLE);
    /// High-contrast theme preset.
    private static final Theme HIGH_CONTRAST = build(ThemeAppearance.HIGH_CONTRAST, Fluent2Tokens.HIGH_CONTRAST, null, Density.COMFORTABLE);

    /// Static factories only.
    private Fluent2Theme() {}

    /// Returns the shared immutable Fluent 2 control skin registry.
    public static SkinRegistry skins() {
        return Fluent2Skins.REGISTRY;
    }

    /// Returns the shared Fluent 2 logical metrics and elevations.
    public static ThemeMetrics metrics() {
        return Fluent2Tokens.METRICS;
    }

    /// Returns the Fluent 2 light theme preset.
    public static Theme light() {
        return LIGHT;
    }

    /// Returns a Fluent 2 light theme adapted to {@code accent}.
    public static Theme light(Color accent) {
        return fromAccent(accent, false);
    }

    /// Returns the Fluent 2 dark theme preset.
    public static Theme dark() {
        return DARK;
    }

    /// Returns a Fluent 2 dark theme adapted to {@code accent}.
    public static Theme dark(Color accent) {
        return fromAccent(accent, true);
    }

    /// Returns the Fluent 2 high-contrast theme preset.
    public static Theme highContrast() {
        return HIGH_CONTRAST;
    }

    /// High-contrast dark preset matching {@code Material3Theme.highContrastDark()}.
    public static Theme highContrastDark() {
        return HIGH_CONTRAST;
    }

    /// Resolves the best Fluent 2 theme from {@code env}'s active system appearance.
    public static Theme systemDynamic(org.glavo.oruto.core.environment.Environment env) {
        Objects.requireNonNull(env, "env");
        return resolve(env.get(org.glavo.oruto.core.environment.Environment.SYSTEM_APPEARANCE));
    }

    /// Returns a Fluent 2 theme adapted to {@code accent} with guaranteed accessible button contrast.
    public static Theme fromAccent(Color accent, boolean dark) {
        Objects.requireNonNull(accent, "accent");
        var mode = dark ? ThemeAppearance.DARK : ThemeAppearance.LIGHT;
        return of(mode, accent, Density.COMFORTABLE);
    }

    /// Creates a Fluent 2 theme with explicit appearance, optional custom accent seed, and density preset.
    public static Theme of(ThemeAppearance appearance, @Nullable Color accent, Density density) {
        Objects.requireNonNull(appearance, "appearance");
        Objects.requireNonNull(density, "density");
        if (appearance == ThemeAppearance.HIGH_CONTRAST) {
            return build(ThemeAppearance.HIGH_CONTRAST, Fluent2Tokens.HIGH_CONTRAST, accent, density);
        }
        boolean dark = appearance == ThemeAppearance.DARK;
        ThemePalette palette = accent == null
                ? (dark ? Fluent2Tokens.DARK : Fluent2Tokens.LIGHT)
                : Fluent2Tokens.fromAccentPalette(accent, dark);
        return build(appearance, palette, accent, density);
    }

    /// Resolves the best Fluent 2 theme for {@code appearance}, honoring high-contrast and system accent color.
    public static Theme resolve(SystemAppearance appearance) {
        Objects.requireNonNull(appearance, "appearance");
        if (appearance.highContrast()) return HIGH_CONTRAST;
        boolean dark = appearance.colorScheme() == ColorScheme.DARK;
        Color accent = appearance.accentColor();
        return accent != null ? fromAccent(accent, dark) : (dark ? DARK : LIGHT);
    }

    /// Constructs a theme wired with {@link AdaptivePolicy#FLUENT_2} and dynamic palette resolution.
    private static Theme build(ThemeAppearance mode, ThemePalette palette,
                               @Nullable Color customAccent, Density density) {
        return new Theme(mode, palette, density, Fluent2Tokens.METRICS, Fluent2Tokens.MOTION, Fluent2Skins.REGISTRY)
                .withExtension(AdaptivePolicy.class, AdaptivePolicy.FLUENT_2)
                .withExtension(Indication.class, Fluent2Indication.INSTANCE)
                .withExtension(CardSkin.class, Fluent2CardSkin.INSTANCE)
                .withExtension(ListItemSkin.class, Fluent2ListItemSkin.INSTANCE)
                .withPaletteResolver(next -> switch (next) {
                    case HIGH_CONTRAST -> Fluent2Tokens.HIGH_CONTRAST;
                    case DARK -> customAccent == null ? Fluent2Tokens.DARK
                            : Fluent2Tokens.fromAccentPalette(customAccent, true);
                    case LIGHT -> customAccent == null ? Fluent2Tokens.LIGHT
                            : Fluent2Tokens.fromAccentPalette(customAccent, false);
                });
    }
}
