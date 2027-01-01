package org.glavo.oruto.theme;

import java.util.ServiceLoader;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared palettes with balanced neutral ramps and WCAG-checked contrasting action colors.
@NotNullByDefault
public final class Themes {
    /// Desktop defaults aligned with clean neutral surfaces and a vivid blue accent.
    private static final Theme LIGHT = preset(ThemeAppearance.LIGHT, new ThemePalette(
            rgb(0xF8F8F8), Color.WHITE, Color.WHITE, rgb(0xF3F3F3), rgb(0xE9E9E9), rgb(0xE1E1E1), color(0x66000000),
            rgb(0xE1E1E1), rgb(0x8F8F8F), rgb(0x717171), rgb(0x292929), rgb(0x505050), rgb(0x8F8F8F),
            rgb(0x3B63FB), rgb(0x274DEA), rgb(0x1E3FD0), Color.WHITE,
            rgb(0x3B63FB), rgb(0x07784C), rgb(0xA65E00), rgb(0xD73220), rgb(0xB82515), Color.WHITE,
            rgb(0x3B63FB), rgb(0xE0E7FF)));

    /// Dark surfaces pair deep neutral grays with high-contrast blue accents and dark ink.
    private static final Theme DARK = preset(ThemeAppearance.DARK, new ThemePalette(
            rgb(0x1B1B1B), rgb(0x222222), rgb(0x2C2C2C), rgb(0x292929), rgb(0x393939), rgb(0x494949), color(0x99000000),
            rgb(0x393939), rgb(0x6E6E6E), rgb(0x8A8A8A), rgb(0xEBEBEB), rgb(0xC2C2C2), rgb(0x707070),
            rgb(0x789CFF), rgb(0x92B0FF), rgb(0x5F87F5), Color.BLACK,
            rgb(0x789CFF), rgb(0x26A975), rgb(0xF29D28), rgb(0xF25848), rgb(0xFF7261), Color.BLACK,
            rgb(0x789CFF), rgb(0x1E2C5E)));

    /// Forced colors also distinguish selection without relying on subtle shade changes.
    private static final Theme CONTRAST = preset(ThemeAppearance.HIGH_CONTRAST, new ThemePalette(
            Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK, rgb(0x222222), rgb(0x393939), color(0xCC000000),
            Color.WHITE, Color.WHITE, Color.WHITE, Color.WHITE, Color.WHITE, rgb(0xB1B1B1),
            rgb(0x5CE1FF), Color.WHITE, rgb(0x41C9E9), Color.BLACK,
            rgb(0x5CE1FF), rgb(0x64FFB0), rgb(0xFFD400), rgb(0xFF9088), Color.WHITE, Color.BLACK,
            rgb(0xFFD400), rgb(0x003746)));

    /// True-black self-emissive palette minimizing OLED pixel power, halation, and black smearing.
    private static final Theme DARK_OLED = preset(ThemeAppearance.DARK, new ThemePalette(
            Color.BLACK, Color.BLACK, rgb(0x0D0F14), rgb(0x0A0C10), rgb(0x161922), rgb(0x1F2430), color(0xCC000000),
            gray(.26f), gray(.54f), gray(.72f), rgb(0xE8ECF2), rgb(0xA6B0C2), gray(.56f),
            rgb(0x82B6FF), rgb(0xA2CBFF), rgb(0x6BA4F8), rgb(0x071C37),
            rgb(0x8DC2FF), rgb(0x60E2B2), rgb(0xFFD070), rgb(0xFF9099), rgb(0xFFADB5), rgb(0x340914),
            rgb(0x9BCDFF), rgb(0x1B355B)));

    /// Crisp high-contrast monochrome palette with reduced motion tailored for reflective e-paper panels.
    private static final Theme E_PAPER = new Theme(ThemeAppearance.HIGH_CONTRAST, new ThemePalette(
            Color.WHITE, Color.WHITE, Color.WHITE, rgb(0xF2F2F2), rgb(0xE6E6E6), rgb(0xD6D6D6), rgb(0xD6D6D6),
            rgb(0x666666), Color.BLACK, Color.BLACK, Color.BLACK, rgb(0x262626), rgb(0x595959),
            Color.BLACK, rgb(0x222222), rgb(0x333333), Color.WHITE,
            Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK, rgb(0x262626), Color.WHITE,
            Color.BLACK, rgb(0xD9D9D9)),
            Density.COMFORTABLE, ThemeMetrics.DEFAULT, ThemeMotion.REDUCED, SkinRegistry.EMPTY);

    /// Static presets only.
    private Themes() {}

    /// A cool near-neutral with a fixed hue across the lightness scale.
    private static Color gray(float lightness) {
        return Color.oklch(lightness, .009f, 264, 1).toSRGB();
    }

    /// Decodes an opaque design swatch.
    private static Color rgb(int rgb) { return color(0xff000000 | rgb); }

    /// Decodes an alpha-bearing swatch.
    private static Color color(int argb) { return Color.argb8(argb); }

    /// Shares all non-color tokens.
    private static Theme preset(ThemeAppearance appearance, ThemePalette palette) {
        return new Theme(appearance, palette, Density.COMFORTABLE, ThemeMetrics.DEFAULT,
                ThemeMotion.DEFAULT, SkinRegistry.EMPTY);
    }

    /// Lazily discovers default control skins via {@link ServiceLoader} so theme presets avoid
    /// leaking unstyled core fallback skins whenever {@code oruto-widgets} is present.
    private static final class DefaultSkinsHolder {
        /// Merged default registry contributed by all installed providers.
        static final SkinRegistry SKINS = loadDefaultSkins();
        static final Theme LIGHT_THEME = apply(LIGHT);
        static final Theme DARK_THEME = apply(DARK);
        static final Theme DARK_OLED_THEME = apply(DARK_OLED);
        static final Theme E_PAPER_THEME = apply(E_PAPER);
        static final Theme CONTRAST_THEME = apply(CONTRAST);

        /// Loads and merges every registered {@link DefaultSkinProvider}.
        private static SkinRegistry loadDefaultSkins() {
            var merged = SkinRegistry.EMPTY;
            for (var provider : ServiceLoader.load(DefaultSkinProvider.class)) {
                merged = merged.merge(provider.skins());
            }
            return merged;
        }

        /// Applies discovered default skins while preserving reference identity for each preset.
        private static Theme apply(Theme base) {
            return SKINS == SkinRegistry.EMPTY ? base : base.withSkins(SKINS);
        }
    }

    /// Bright surfaces.
    public static Theme light() { return DefaultSkinsHolder.LIGHT_THEME; }

    /// Low-light surfaces.
    public static Theme dark() { return DefaultSkinsHolder.DARK_THEME; }

    /// True-black dark surfaces tailored for OLED, AMOLED, QD-OLED, and MicroLED panels.
    public static Theme darkOled() { return DefaultSkinsHolder.DARK_OLED_THEME; }

    /// High-contrast monochrome surfaces with reduced motion tailored for e-paper displays.
    public static Theme ePaper() { return DefaultSkinsHolder.E_PAPER_THEME; }

    /// High contrast surfaces.
    public static Theme highContrast() { return DefaultSkinsHolder.CONTRAST_THEME; }
}
