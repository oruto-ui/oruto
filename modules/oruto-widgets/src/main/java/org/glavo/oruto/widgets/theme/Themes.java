package org.glavo.oruto.widgets.theme;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared palettes with OKLCH neutral ramps and contrasting action colors.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Themes {
    /// Desktop defaults.
    private static final Theme LIGHT = preset(ThemeAppearance.LIGHT, new ThemePalette(
            gray(.969f), Color.WHITE, Color.WHITE, gray(.948f), gray(.925f), gray(.88f), color(0x6610192C),
            gray(.86f), gray(.585f), gray(.44f), gray(.24f), gray(.405f), gray(.54f),
            rgb(0x185BC9), rgb(0x114CAC), rgb(0x103C89), Color.WHITE,
            rgb(0x1654AA), rgb(0x08744C), rgb(0x915000), rgb(0xB31D36), rgb(0x91142D), Color.WHITE,
            rgb(0x135CCD), rgb(0xD8E8FF)));

    /// Dark surfaces use light action colors with dark foregrounds.
    private static final Theme DARK = preset(ThemeAppearance.DARK, new ThemePalette(
            gray(.19f), gray(.24f), gray(.29f), gray(.275f), gray(.335f), gray(.38f), color(0xA0000000),
            gray(.4f), gray(.64f), gray(.78f), gray(.97f), gray(.81f), gray(.66f),
            rgb(0x82B6FF), rgb(0xA2CBFF), rgb(0x6BA4F8), rgb(0x071C37),
            rgb(0x8DC2FF), rgb(0x60E2B2), rgb(0xFFD070), rgb(0xFF9099), rgb(0xFFADB5), rgb(0x340914),
            rgb(0x9BCDFF), rgb(0x284772)));

    /// Forced colors also distinguish selection without relying on subtle shade changes.
    private static final Theme CONTRAST = preset(ThemeAppearance.HIGH_CONTRAST, new ThemePalette(
            Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK, gray(.22f), gray(.29f), color(0xCC000000),
            Color.WHITE, Color.WHITE, Color.WHITE, Color.WHITE, Color.WHITE, gray(.83f),
            rgb(0xFFEC50), Color.WHITE, rgb(0xFFE060), Color.BLACK,
            rgb(0x75EAFF), rgb(0x82FFB4), rgb(0xFFDA55), rgb(0xFF9898), Color.WHITE, Color.BLACK,
            rgb(0x64F7FF), rgb(0x254369)));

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
        return Color.oklch(lightness, .009f, 264, 1).toSrgb();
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

    /// Bright surfaces.
    public static Theme light() { return LIGHT; }

    /// Low-light surfaces.
    public static Theme dark() { return DARK; }

    /// True-black dark surfaces tailored for OLED, AMOLED, QD-OLED, and MicroLED panels.
    public static Theme darkOled() { return DARK_OLED; }

    /// High-contrast monochrome surfaces with reduced motion tailored for e-paper displays.
    public static Theme ePaper() { return E_PAPER; }

    /// High contrast surfaces.
    public static Theme highContrast() { return CONTRAST; }
}
