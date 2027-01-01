package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.theme.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Spectrum 2 themes using the host's font chain. All presets share {@link DefaultWidgetSkins#skins()}.
@NotNullByDefault
public final class Spectrum2Theme {
    /// Shared control geometry, type scale and elevations in logical units.
    private static final ThemeMetrics METRICS = ThemeMetrics.DEFAULT;

    /// Shared immutable registry reusing the promoted built-in default widget skins.
    private static final SkinRegistry SKINS = DefaultWidgetSkins.skins();

    /// Factories only.
    private Spectrum2Theme() {}

    /// The shared control skin factories.
    public static SkinRegistry skins() { return SKINS; }

    /// Spectrum 2 dimensions and elevations.
    public static ThemeMetrics metrics() { return METRICS; }

    /// Light surfaces with the blue accent.
    public static Theme light() { return light(Spectrum2Accent.BLUE); }

    /// Light surfaces with the given accent.
    public static Theme light(Spectrum2Accent accent) {
        return of(Spectrum2Appearance.LIGHT, accent, Density.COMFORTABLE);
    }

    /// Dark surfaces with the blue accent.
    public static Theme dark() { return dark(Spectrum2Accent.BLUE); }

    /// Dark surfaces with the given accent.
    public static Theme dark(Spectrum2Accent accent) {
        return of(Spectrum2Appearance.DARK, accent, Density.COMFORTABLE);
    }

    /// Darkest surfaces with the blue accent.
    public static Theme darkest() { return darkest(Spectrum2Accent.BLUE); }

    /// Darkest surfaces with the given accent.
    public static Theme darkest(Spectrum2Accent accent) {
        return of(Spectrum2Appearance.DARKEST, accent, Density.COMFORTABLE);
    }

    /// Forced colors with a yellow focus indicator.
    public static Theme highContrast() {
        return of(Spectrum2Appearance.HIGH_CONTRAST, Spectrum2Accent.BLUE, Density.COMFORTABLE);
    }

    /// High-contrast dark preset matching {@code Material3Theme.highContrastDark()}.
    public static Theme highContrastDark() {
        return highContrast();
    }

    /// Resolves the best Spectrum 2 theme for {@code appearance}, honoring high-contrast and dark mode.
    public static Theme resolve(org.glavo.oruto.spi.host.SystemAppearance appearance) {
        Objects.requireNonNull(appearance, "appearance");
        if (appearance.highContrast()) return highContrast();
        return appearance.colorScheme() == org.glavo.oruto.spi.host.ColorScheme.DARK ? dark() : light();
    }

    /// Resolves the best Spectrum 2 theme from {@code env}'s active system appearance.
    public static Theme systemDynamic(org.glavo.oruto.core.environment.Environment env) {
        Objects.requireNonNull(env, "env");
        return resolve(env.get(org.glavo.oruto.core.environment.Environment.SYSTEM_APPEARANCE));
    }

    /// Creates a theme retaining its accent across host appearance changes. Darkest presets
    /// return to darkest when the host requests dark mode. Forced colors override all accents.
    public static Theme of(Spectrum2Appearance appearance, Spectrum2Accent accent, Density density) {
        Objects.requireNonNull(accent);
        var mode = switch (appearance) {
            case LIGHT -> ThemeAppearance.LIGHT;
            case DARK, DARKEST -> ThemeAppearance.DARK;
            case HIGH_CONTRAST -> ThemeAppearance.HIGH_CONTRAST;
        };
        var dark = appearance == Spectrum2Appearance.DARKEST ? appearance : Spectrum2Appearance.DARK;
        return new Theme(mode, Spectrum2Palettes.resolve(appearance, accent), density, METRICS, ThemeMotion.DEFAULT, SKINS)
                .withExtension(AdaptivePolicy.class, AdaptivePolicy.SPECTRUM_2)
                .withPaletteResolver(next -> Spectrum2Palettes.resolve(switch (next) {
                    case LIGHT -> Spectrum2Appearance.LIGHT;
                    case DARK -> dark;
                    case HIGH_CONTRAST -> Spectrum2Appearance.HIGH_CONTRAST;
                }, accent));
    }
}
