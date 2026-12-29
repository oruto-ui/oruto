package org.glavo.oruto.theme.material3.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.theme.material3.Material3ColorScheme;
import org.glavo.oruto.theme.material3.color.Contrast;
import org.glavo.oruto.theme.material3.color.DynamicSchemeResolver;
import org.glavo.oruto.theme.material3.color.Hct;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies HCT round-trips, disliked-color fixing, and WCAG contrast across all 9 MD3 schemes.
@NotNullByDefault
final class HctAndContrastTest {
    /// Checks full hue-wheel and tone-sweep round-trips plus black/white/primary extremes.
    @Test
    void hctRoundTripAndEdgeCases() {
        Hct black = Hct.fromArgb(0xFF000000);
        assertEquals(0.0, black.tone(), 0.1);
        assertEquals(0xFF000000, Hct.from(black.hue(), black.chroma(), 0.0).toArgb());

        Hct white = Hct.fromArgb(0xFFFFFFFF);
        assertEquals(100.0, white.tone(), 0.1);
        assertEquals(0xFFFFFFFF, Hct.from(white.hue(), white.chroma(), 100.0).toArgb());

        for (int rgb : new int[]{0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFF6750A4, 0xFF006A6A}) {
            Hct source = Hct.fromArgb(rgb);
            Hct rebuilt = Hct.from(source.hue(), source.chroma(), source.tone());
            assertEquals(source.tone(), rebuilt.tone(), 1.2, () -> "Tone mismatch for #" + Integer.toHexString(rgb));
        }

        for (int hue = 0; hue < 360; hue += 15) {
            for (int tone = 10; tone <= 90; tone += 10) {
                int h = hue;
                int t = tone;
                Hct solved = Hct.from(h, 40.0, t);
                assertEquals(t, solved.tone(), 1.2,
                        () -> "Tone mismatch for H=" + h + ", T=" + t + " -> " + solved);
            }
        }

        Hct olive = Hct.from(100.0, 40.0, 40.0);
        assertTrue(Hct.isDisliked(olive));
        Hct fixed = Hct.fixIfDisliked(olive);
        assertFalse(Hct.isDisliked(fixed));
        assertEquals(70.0, fixed.tone(), 1.5);
    }

    /// Ensures all 9 scheme variants satisfy WCAG AA (>= 4.5) at standard contrast and AAA (>= 7.0) at high contrast.
    @Test
    void allNineSchemesMeetWcagContrast() {
        Color[] seeds = {
                Color.argb8(0xFF6750A4),
                Color.argb8(0xFF1A73E8),
                Color.argb8(0xFF006A6A),
                Color.argb8(0xFFB3261E),
                Color.argb8(0xFFD97706)
        };
        for (var seed : seeds) {
            for (var variant : Material3SchemeVariant.values()) {
                for (boolean isDark : new boolean[]{false, true}) {
                    Material3ColorScheme standard = DynamicSchemeResolver.resolve(seed, variant, isDark, 0.0);
                    assertSchemeContrast(standard, 4.5, variant + " dark=" + isDark + " standard");

                    Material3ColorScheme high = DynamicSchemeResolver.resolve(seed, variant, isDark, 1.0);
                    assertSchemeContrast(high, 7.0, variant + " dark=" + isDark + " high");
                }
            }
        }
    }

    /// Verifies every foreground/background pair meets `minRatio`.
    private static void assertSchemeContrast(Material3ColorScheme s, double minRatio, String label) {
        assertPair(s.onPrimary(), s.primary(), minRatio, label + " primary");
        assertPair(s.onPrimaryContainer(), s.primaryContainer(), minRatio, label + " primaryContainer");
        assertPair(s.onSecondary(), s.secondary(), minRatio, label + " secondary");
        assertPair(s.onSecondaryContainer(), s.secondaryContainer(), minRatio, label + " secondaryContainer");
        assertPair(s.onTertiary(), s.tertiary(), minRatio, label + " tertiary");
        assertPair(s.onTertiaryContainer(), s.tertiaryContainer(), minRatio, label + " tertiaryContainer");
        assertPair(s.onError(), s.error(), minRatio, label + " error");
        assertPair(s.onErrorContainer(), s.errorContainer(), minRatio, label + " errorContainer");
        assertPair(s.onSurface(), s.surface(), minRatio, label + " surface");
        assertPair(s.onSurface(), s.surfaceDim(), minRatio, label + " surfaceDim");
        assertPair(s.onSurface(), s.surfaceBright(), minRatio, label + " surfaceBright");
        assertPair(s.onSurface(), s.surfaceContainerHighest(), minRatio, label + " surfaceContainerHighest");
        assertPair(s.onSurfaceVariant(), s.surfaceContainer(), minRatio, label + " onSurfaceVariant/surfaceContainer");
        assertPair(s.inverseOnSurface(), s.inverseSurface(), minRatio, label + " inverseSurface");
        assertPair(s.onPrimaryFixed(), s.primaryFixed(), minRatio, label + " primaryFixed");
        assertPair(s.onPrimaryFixed(), s.primaryFixedDim(), minRatio, label + " primaryFixedDim");
        assertPair(s.onSecondaryFixed(), s.secondaryFixed(), minRatio, label + " secondaryFixed");
        assertPair(s.onTertiaryFixed(), s.tertiaryFixed(), minRatio, label + " tertiaryFixed");
    }

    /// Checks actual WCAG relative luminance ratio between two sRGB colors.
    private static void assertPair(Color fg, Color bg, double minRatio, String pair) {
        double fgY = relativeLuminance(fg);
        double bgY = relativeLuminance(bg);
        double ratio = Contrast.ratioOfYs(fgY, bgY);
        assertTrue(ratio >= minRatio,
                () -> pair + " contrast " + ratio + " < " + minRatio + " (fg=" + fg + ", bg=" + bg + ")");
    }

    /// Computes CIE Y (0..100) from an Oruto sRGB color.
    private static double relativeLuminance(Color c) {
        var l = c.toLinearSrgb();
        return (0.2126 * l.c0() + 0.7152 * l.c1() + 0.0722 * l.c2()) * 100.0;
    }
}
