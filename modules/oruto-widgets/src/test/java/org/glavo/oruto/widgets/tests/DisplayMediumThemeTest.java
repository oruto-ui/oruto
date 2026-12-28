package org.glavo.oruto.widgets.tests;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.glavo.oruto.widgets.theme.ThemeMotion;
import org.glavo.oruto.widgets.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies true-black OLED and crisp monochrome e-paper theme tokens and WCAG contrast ratios.
@NotNullByDefault
final class DisplayMediumThemeTest {
    /// Computes relative luminance in linear sRGB.
    private static double luminance(Color color) {
        var c = color.toLinearSrgb();
        return .2126 * c.c0() + .7152 * c.c1() + .0722 * c.c2();
    }

    /// Asserts symmetric WCAG contrast ratio meets or exceeds [minimum].
    private static void assertContrast(Color a, Color b, double minimum) {
        double x = luminance(a), y = luminance(b);
        double ratio = (Math.max(x, y) + .05) / (Math.min(x, y) + .05);
        assertTrue(ratio >= minimum, () -> a + " against " + b + " gives " + ratio);
    }

    /// Verifies `Themes.darkOled()` uses true-black surfaces and maintains accessible contrast.
    @Test
    void oledThemeContrastAndTrueBlack() {
        var oled = Themes.darkOled();
        var p = oled.palette();
        assertEquals(ThemeAppearance.DARK, oled.appearance());
        assertEquals(Color.BLACK, p.canvas());
        assertEquals(Color.BLACK, p.surface());
        assertEquals(ThemeMotion.DEFAULT, oled.motion());
        for (var bg : List.of(p.canvas(), p.surface(), p.surfaceElevated(), p.surfaceSubtle(),
                p.surfaceHover(), p.surfaceActive(), p.selectionFill())) {
            assertContrast(p.textPrimary(), bg, 4.5);
            assertContrast(p.textSecondary(), bg, 4.5);
        }
        for (var bg : List.of(p.accent(), p.accentHover(), p.accentActive())) {
            assertContrast(p.onAccent(), bg, 4.5);
        }
        for (var bg : List.of(p.negative(), p.negativeHover())) {
            assertContrast(p.onNegative(), bg, 4.5);
        }
        for (var line : List.of(p.border(), p.borderStrong(), p.focusRing(), p.accent())) {
            assertContrast(line, p.surface(), 3.0);
            assertContrast(line, p.canvas(), 3.0);
        }
    }

    /// Verifies `Themes.ePaper()` uses pure white canvas, pure black ink, reduced motion, and >= 7:1 contrast.
    @Test
    void ePaperThemeContrastAndReducedMotion() {
        var ePaper = Themes.ePaper();
        var p = ePaper.palette();
        assertEquals(ThemeAppearance.HIGH_CONTRAST, ePaper.appearance());
        assertEquals(ThemeMotion.REDUCED, ePaper.motion());
        assertEquals(Color.WHITE, p.canvas());
        assertEquals(Color.WHITE, p.surface());
        assertEquals(Color.WHITE, p.surfaceElevated());
        assertEquals(Color.BLACK, p.textPrimary());
        assertEquals(Color.BLACK, p.border());
        assertEquals(Color.BLACK, p.borderStrong());
        for (var bg : List.of(p.canvas(), p.surface(), p.surfaceElevated(), p.surfaceSubtle(),
                p.surfaceHover(), p.surfaceActive(), p.selectionFill())) {
            assertContrast(p.textPrimary(), bg, 7.0);
            assertContrast(p.textSecondary(), bg, 7.0);
        }
        for (var bg : List.of(p.accent(), p.accentHover(), p.accentActive())) {
            assertContrast(p.onAccent(), bg, 7.0);
        }
        for (var bg : List.of(p.negative(), p.negativeHover())) {
            assertContrast(p.onNegative(), bg, 7.0);
        }
        for (var line : List.of(p.border(), p.borderStrong(), p.focusRing(), p.accent())) {
            assertContrast(line, p.surface(), 3.0);
            assertContrast(line, p.canvas(), 3.0);
        }
    }
}
