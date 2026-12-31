package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.theme.ThemeMetrics;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;

/// Authentic Microsoft Fluent 2 color ramps, metrics, motion curves, and dynamic accent contrast helpers.
@NotNullByDefault
public final class Fluent2Tokens {
    /// Fluent 2 metrics (`4dp` controls, `8dp` cards/flyouts, `167ms` fast invoke motion).
    public static final ThemeMetrics METRICS = new ThemeMetrics(
            4f, 4f, 8f, 12f, 999f,
            BorderWidth.physicalPixels(1f),
            BorderWidth.dp(1.5f),
            2f, 2f,
            Shadow.outer(0f, 2f, 4f, Color.argb8(0x14000000)),
            Shadow.outer(0f, 8f, 16f, Color.argb8(0x24000000)),
            Shadow.outer(0f, 16f, 32f, Color.argb8(0x38000000)),
            12f, 14f, 18f, 24f,
            4f, 8f,
            Shadow.outer(0f, 4f, 12f, Color.argb8(0x20000000)),
            true);

    /// Snappy Windows Fluent 2 motion curve (`167ms` ease-out invoke).
    public static final ThemeMotion MOTION = new ThemeMotion(
            SpringSpec.SNAPPY,
            new TweenTransition(167_000_000L, Easing.EASE_OUT));

    /// Fluent 2 Light neutral Mica palette with classic Windows accent `#0067C0`.
    public static final ThemePalette LIGHT = fromAccentPalette(Color.argb8(0xFF0067C0), false);
    /// Fluent 2 Dark neutral Mica palette with readable accent `#60CDFF`.
    public static final ThemePalette DARK = fromAccentPalette(Color.argb8(0xFF60CDFF), true);
    /// Fluent 2 High-Contrast palette with pure black/white surfaces and yellow focus rings.
    public static final ThemePalette HIGH_CONTRAST = new ThemePalette(
            Color.argb8(0xFF000000), // canvas
            Color.argb8(0xFF000000), // surface
            Color.argb8(0xFF000000), // surfaceElevated
            Color.argb8(0xFF1A1A1A), // surfaceSubtle
            Color.argb8(0xFF1AEBFF), // surfaceHover
            Color.argb8(0xFF1AEBFF), // surfaceActive
            Color.argb8(0xCC000000), // overlayScrim
            Color.argb8(0xFFFFFFFF), // borderSubtle
            Color.argb8(0xFFFFFFFF), // border
            Color.argb8(0xFFFFFFFF), // borderStrong
            Color.argb8(0xFFFFFFFF), // textPrimary
            Color.argb8(0xFFFFFF00), // textSecondary
            Color.argb8(0xFF3FF23F), // textDisabled
            Color.argb8(0xFF1AEBFF), // accent
            Color.argb8(0xFFFFFF00), // accentHover
            Color.argb8(0xFFFFFFFF), // accentActive
            Color.argb8(0xFF000000), // onAccent
            Color.argb8(0xFF1AEBFF), // informative
            Color.argb8(0xFF3FF23F), // positive
            Color.argb8(0xFFFFFF00), // notice
            Color.argb8(0xFFFF6666), // negative
            Color.argb8(0xFFFF9999), // negativeHover
            Color.argb8(0xFF000000), // onNegative
            Color.argb8(0xFFFFFF00), // focusRing
            Color.argb8(0x661AEBFF)  // selectionFill
    );

    /// Utility constants only.
    private Fluent2Tokens() {}

    /// Derives a Fluent 2 palette adapted to {@code seedAccent} while enforcing readable `onAccent` contrast.
    ///
    /// Text and focus-ring swatches are emitted as opaque sRGB colors matching WinUI 3's rendered
    /// appearance, and translucent surface/border overlays are calibrated for Oruto's linear-light
    /// premultiplied RGBA compositor rather than raw sRGB-encoded alpha hex values.
    public static ThemePalette fromAccentPalette(Color seedAccent, boolean dark) {
        Color accent = ensureReadableAccent(seedAccent, dark);
        Color accentHover = dark ? accent.lerpOklab(Color.WHITE, 0.10f) : accent.lerpOklab(Color.BLACK, 0.10f);
        Color accentActive = dark ? accent.lerpOklab(Color.BLACK, 0.12f) : accent.lerpOklab(Color.BLACK, 0.22f);
        Color onAccent = pickOnColor(accent);
        Color selection = Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), dark ? 0.30f : 0.20f);
        if (dark) {
            return new ThemePalette(
                    Color.argb8(0xFF202020), // canvas
                    Color.argb8(0xFF2B2B2B), // surface
                    Color.argb8(0xFF323232), // surfaceElevated
                    Color.argb8(0xFF252525), // surfaceSubtle
                    Color.argb8(0x07FFFFFF), // surfaceHover (linear-calibrated -> ~#404040 on #2B2B2B)
                    Color.argb8(0x04FFFFFF), // surfaceActive (linear-calibrated -> ~#383838 on #2B2B2B)
                    Color.argb8(0x88000000), // overlayScrim
                    Color.argb8(0x05FFFFFF), // borderSubtle (linear-calibrated -> ~#3B3B3B on #2B2B2B)
                    Color.argb8(0x0BFFFFFF), // border (linear-calibrated -> ~#494949 on #2B2B2B)
                    Color.argb8(0x50FFFFFF), // borderStrong (linear-calibrated -> ~#9C9C9C on #2B2B2B)
                    Color.argb8(0xFFFFFFFF), // textPrimary
                    Color.argb8(0xFFC8C8C8), // textSecondary (opaque, 8.8:1 on #2B2B2B)
                    Color.argb8(0xFF787878), // textDisabled (opaque)
                    accent, accentHover, accentActive, onAccent,
                    Color.argb8(0xFF60CDFF), // informative
                    Color.argb8(0xFF6CCB5F), // positive
                    Color.argb8(0xFFFCE100), // notice
                    Color.argb8(0xFFFF99A4), // negative
                    Color.argb8(0xFFFFB2BC), // negativeHover
                    Color.argb8(0xFF000000), // onNegative
                    Color.argb8(0xFFFFFFFF), // focusRing
                    selection);
        }
        return new ThemePalette(
                Color.argb8(0xFFF3F3F3), // canvas
                Color.argb8(0xFFFFFFFF), // surface
                Color.argb8(0xFFFCFCFC), // surfaceElevated
                Color.argb8(0xFFF9F9F9), // surfaceSubtle
                Color.argb8(0x18000000), // surfaceHover (linear-calibrated -> ~#F4F4F4 on #FFFFFF)
                Color.argb8(0x28000000), // surfaceActive (linear-calibrated -> ~#EDEDED on #FFFFFF)
                Color.argb8(0x4D000000), // overlayScrim
                Color.argb8(0x1E000000), // borderSubtle (linear-calibrated -> ~#F1F1F1 on #FFFFFF)
                Color.argb8(0x32000000), // border (linear-calibrated -> ~#E8E8E8 on #FFFFFF)
                Color.argb8(0xBA000000), // borderStrong (linear-calibrated -> ~#8E8E8E on #FFFFFF)
                Color.argb8(0xFF1B1B1B), // textPrimary (opaque, 17.4:1 on #FFFFFF)
                Color.argb8(0xFF5D5D5D), // textSecondary (opaque, 6.5:1 on #FFFFFF)
                Color.argb8(0xFF9A9A9A), // textDisabled (opaque)
                accent, accentHover, accentActive, onAccent,
                Color.argb8(0xFF005FB8), // informative
                Color.argb8(0xFF0F7B0F), // positive
                Color.argb8(0xFF9D5D00), // notice
                Color.argb8(0xFFC42B1C), // negative
                Color.argb8(0xFFA4261C), // negativeHover
                Color.argb8(0xFFFFFFFF), // onNegative
                Color.argb8(0xFF1B1B1B), // focusRing (opaque)
                selection);
    }

    /// Computes WCAG 2.1 relative luminance for {@code color}.
    public static float relativeLuminance(Color color) {
        return org.glavo.oruto.theme.ThemeContrast.relativeLuminance(color);
    }

    /// Computes WCAG 2.1 contrast ratio between two opaque colors (`[1, 21]`).
    public static float contrastRatio(Color a, Color b) {
        return org.glavo.oruto.theme.ThemeContrast.contrastRatio(a, b);
    }

    /// Selects pure white or pure black foreground maximizing WCAG contrast on {@code background}.
    static Color pickOnColor(Color background) {
        return org.glavo.oruto.theme.ThemeContrast.pickOnColor(background);
    }

    /// Adjusts an arbitrary OS accent slightly when needed so button text always achieves >= 4.5:1 contrast.
    private static Color ensureReadableAccent(Color seed, boolean dark) {
        Color on = pickOnColor(seed);
        if (contrastRatio(seed, on) >= 4.5f) return seed;
        Color target = dark ? Color.WHITE : Color.BLACK;
        Color adjusted = seed;
        for (int i = 1; i <= 10; i++) {
            adjusted = seed.lerpOklab(target, i * 0.08f);
            if (contrastRatio(adjusted, pickOnColor(adjusted)) >= 4.5f) return adjusted;
        }
        return adjusted;
    }
}
