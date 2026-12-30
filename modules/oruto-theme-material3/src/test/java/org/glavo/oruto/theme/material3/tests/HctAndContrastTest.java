package org.glavo.oruto.theme.material3.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.theme.material3.Material3ColorScheme;
import org.glavo.oruto.theme.material3.color.Cam16;
import org.glavo.oruto.theme.material3.color.Contrast;
import org.glavo.oruto.theme.material3.color.DynamicSchemeResolver;
import org.glavo.oruto.theme.material3.color.Hct;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.material3.color.TonalPalette;
import org.glavo.oruto.theme.material3.color.ViewingConditions;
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
            assertEquals(source.tone(), rebuilt.tone(), 0.5, () -> "Tone mismatch for #" + Integer.toHexString(rgb));
        }

        for (int hue = 0; hue < 360; hue += 15) {
            for (int tone : new int[]{5, 10, 20, 30, 40, 50, 60, 70, 80, 90}) {
                int h = hue;
                int t = tone;
                Hct solved = Hct.from(h, 40.0, t);
                assertEquals(t, solved.tone(), 0.5,
                        () -> "Tone mismatch for H=" + h + ", T=" + t + " -> " + solved);
            }
        }

        Hct olive = Hct.from(100.0, 40.0, 40.0);
        assertTrue(Hct.isDisliked(olive));
        Hct fixed = Hct.fixIfDisliked(olive);
        assertFalse(Hct.isDisliked(fixed));
        assertEquals(70.0, fixed.tone(), 0.5);
    }

    /// Checks HCT cyan hue classification, viewing-condition translation, Cam16 zero lightness,
    /// contrast clamping/bounds, and binary-searched tonal palette key colors.
    @Test
    void colorFoundationHelpersMatchMcu() {
        assertTrue(Hct.isCyan(170.0));
        assertTrue(Hct.isCyan(200.0));
        assertFalse(Hct.isCyan(169.9));
        assertFalse(Hct.isCyan(207.0));

        Hct source = Hct.fromArgb(0xFF6750A4);
        Hct defaultVc = source.inViewingConditions(ViewingConditions.DEFAULT);
        assertEquals(source.tone(), defaultVc.tone(), 0.5);
        Hct darkBgVc = source.inViewingConditions(ViewingConditions.defaultWithBackgroundLstar(10.0));
        assertTrue(Double.isFinite(darkBgVc.tone()));

        Cam16 zero = Cam16.fromJch(0.0, 0.0, 0.0);
        assertFalse(Double.isNaN(zero.s()));
        assertEquals(0.0, zero.s(), 0.0001);

        assertEquals(Contrast.ratioOfTones(0.0, 100.0), Contrast.ratioOfTones(-25.0, 130.0), 0.0001);
        assertEquals(-1.0, Contrast.lighter(-1.0, 4.5));
        assertEquals(-1.0, Contrast.lighter(101.0, 4.5));
        assertEquals(-1.0, Contrast.darker(-1.0, 4.5));
        assertEquals(-1.0, Contrast.darker(101.0, 4.5));

        TonalPalette yellow105 = TonalPalette.fromHueAndChroma(105.0, 120.0);
        double maxYellow105Chroma = 0.0;
        for (int t = 0; t <= 100; t++) {
            maxYellow105Chroma = Math.max(maxYellow105Chroma, Hct.from(105.0, 200.0, t).chroma());
        }
        assertEquals(maxYellow105Chroma, yellow105.keyColor().chroma(), 0.5);

        Hct pureYellow = Hct.fromArgb(0xFFFFFF00);
        TonalPalette yellowPeak = TonalPalette.fromHueAndChroma(pureYellow.hue(), 120.0);
        assertEquals(pureYellow.tone(), yellowPeak.keyColor().tone(), 1.5);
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
                    Color highestSurface = isDark ? high.surfaceBright() : high.surfaceDim();
                    assertPair(high.primaryContainer(), highestSurface, 4.5, variant + " dark=" + isDark + " high primaryContainer/surface");
                    assertPair(high.secondaryContainer(), highestSurface, 4.5, variant + " dark=" + isDark + " high secondaryContainer/surface");
                    assertPair(high.tertiaryContainer(), highestSurface, 4.5, variant + " dark=" + isDark + " high tertiaryContainer/surface");
                    assertPair(high.errorContainer(), highestSurface, 4.5, variant + " dark=" + isDark + " high errorContainer/surface");
                    assertPair(high.primary(), highestSurface, 7.0, variant + " dark=" + isDark + " high primary/surface");
                    assertPair(high.secondary(), highestSurface, 7.0, variant + " dark=" + isDark + " high secondary/surface");
                    assertPair(high.tertiary(), highestSurface, 7.0, variant + " dark=" + isDark + " high tertiary/surface");
                    assertPair(high.error(), highestSurface, 7.0, variant + " dark=" + isDark + " high error/surface");
                    assertPair(high.outline(), highestSurface, 7.0, variant + " dark=" + isDark + " high outline/surface");
                    assertPair(high.outlineVariant(), highestSurface, 4.5, variant + " dark=" + isDark + " high outlineVariant/surface");
                    assertPair(high.inversePrimary(), high.inverseSurface(), 7.0, variant + " dark=" + isDark + " high inversePrimary");
                }
            }
        }
    }

    /// Ensures Monochrome keeps chromatic error palettes and distinct Vibrant/Expressive hue rotations.
    @Test
    void monochromeErrorAndVariantHueTablesMatchSpec() {
        Material3ColorScheme monoLight = DynamicSchemeResolver.resolve(
                Color.argb8(0xFF6750A4), Material3SchemeVariant.MONOCHROME, false, 0.0);
        assertTrue(Hct.fromColor(monoLight.error()).chroma() > 20.0);
        assertEquals(0.0, Hct.fromColor(monoLight.primary()).chroma(), 0.5);
        assertEquals(monoLight.surface(), monoLight.background());
        assertEquals(monoLight.onSurface(), monoLight.onBackground());

        Material3ColorScheme vibrant = DynamicSchemeResolver.resolve(
                Color.argb8(0xFFCC4400), Material3SchemeVariant.VIBRANT, false, 0.0);
        Material3ColorScheme expressive = DynamicSchemeResolver.resolve(
                Color.argb8(0xFFCC4400), Material3SchemeVariant.EXPRESSIVE, false, 0.0);
        assertNotEquals(vibrant.secondary(), expressive.secondary());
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
        var l = c.toLinearSRGB();
        return (0.2126 * l.c0() + 0.7152 * l.c1() + 0.0722 * l.c2()) * 100.0;
    }
}
