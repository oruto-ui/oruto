package org.glavo.oruto.theme.material3.color;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.theme.material3.Material3ColorScheme;
import org.jetbrains.annotations.NotNullByDefault;

/// Generates all 46 Material Design 3 color roles from a seed color, variant, polarity, and contrast level.
@NotNullByDefault
public final class DynamicSchemeResolver {
    /// Hue rotation breakpoints shared by Material Color Utilities dynamic schemes.
    private static final double[] HUES = {0, 21, 51, 121, 151, 191, 271, 321, 360};
    /// Secondary hue rotations for the Expressive variant.
    private static final double[] EXPRESSIVE_SECONDARY_ROTATIONS = {45, 95, 45, 20, 45, 90, 45, 45, 45};
    /// Tertiary hue rotations for the Expressive variant.
    private static final double[] EXPRESSIVE_TERTIARY_ROTATIONS = {120, 120, 20, 45, 20, 15, 20, 120, 120};
    /// Secondary hue rotations for the Vibrant variant.
    private static final double[] VIBRANT_SECONDARY_ROTATIONS = {18, 15, 10, 12, 15, 18, 15, 12, 12};
    /// Tertiary hue rotations for the Vibrant variant.
    private static final double[] VIBRANT_TERTIARY_ROTATIONS = {35, 30, 20, 25, 30, 35, 30, 25, 25};

    /// Static resolver only.
    private DynamicSchemeResolver() {}

    /// Resolves a complete Material 3 color scheme from an Oruto sRGB seed color.
    public static Material3ColorScheme resolve(Color seed, Material3SchemeVariant variant,
                                               boolean isDark, double contrastLevel) {
        return resolve(Hct.fromColor(seed), variant, isDark, contrastLevel);
    }

    /// Five chromatic/neutral tonal palettes derived for one scheme variant.
    @NotNullByDefault
    private record Palettes(TonalPalette primary, TonalPalette secondary, TonalPalette tertiary,
                            TonalPalette neutral, TonalPalette neutralVariant) {}

    /// Resolves a complete Material 3 color scheme from an HCT seed color.
    public static Material3ColorScheme resolve(Hct source, Material3SchemeVariant variant,
                                               boolean isDark, double contrastLevel) {
        double contrast = Math.clamp(contrastLevel, -1.0, 1.0);
        double sourceHue = source.hue();
        double sourceChroma = source.chroma();

        Palettes palettes = switch (variant) {
            case TONAL_SPOT -> new Palettes(
                    TonalPalette.fromHueAndChroma(sourceHue, 36.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 16.0),
                    TonalPalette.fromHueAndChroma(sourceHue + 60.0, 24.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 6.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 8.0));
            case EXPRESSIVE -> new Palettes(
                    TonalPalette.fromHueAndChroma(sourceHue + 240.0, 40.0),
                    TonalPalette.fromHueAndChroma(
                            getRotatedHue(sourceHue, HUES, EXPRESSIVE_SECONDARY_ROTATIONS), 24.0),
                    TonalPalette.fromHueAndChroma(
                            getRotatedHue(sourceHue, HUES, EXPRESSIVE_TERTIARY_ROTATIONS), 32.0),
                    TonalPalette.fromHueAndChroma(sourceHue + 15.0, 8.0),
                    TonalPalette.fromHueAndChroma(sourceHue + 15.0, 12.0));
            case VIBRANT -> new Palettes(
                    TonalPalette.fromHueAndChroma(sourceHue, 200.0),
                    TonalPalette.fromHueAndChroma(
                            getRotatedHue(sourceHue, HUES, VIBRANT_SECONDARY_ROTATIONS), 24.0),
                    TonalPalette.fromHueAndChroma(
                            getRotatedHue(sourceHue, HUES, VIBRANT_TERTIARY_ROTATIONS), 32.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 10.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 12.0));
            case NEUTRAL -> new Palettes(
                    TonalPalette.fromHueAndChroma(sourceHue, 12.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 8.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 16.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 2.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 2.0));
            case MONOCHROME -> new Palettes(
                    TonalPalette.fromHueAndChroma(sourceHue, 0.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 0.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 0.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 0.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 0.0));
            case FIDELITY -> {
                Hct complement = Hct.fixIfDisliked(Hct.from(sourceHue + 180.0, sourceChroma, source.tone()));
                yield new Palettes(
                        TonalPalette.fromHueAndChroma(sourceHue, sourceChroma),
                        TonalPalette.fromHueAndChroma(sourceHue, Math.max(sourceChroma - 32.0, sourceChroma * 0.5)),
                        TonalPalette.fromHueAndChroma(complement.hue(), Math.max(complement.chroma(), 24.0)),
                        TonalPalette.fromHueAndChroma(sourceHue, sourceChroma / 8.0),
                        TonalPalette.fromHueAndChroma(sourceHue, sourceChroma / 8.0 + 4.0));
            }
            case CONTENT -> {
                Hct analogous = Hct.fixIfDisliked(Hct.from(sourceHue + 35.0,
                        Math.max(sourceChroma * 0.75, 16.0), source.tone()));
                yield new Palettes(
                        TonalPalette.fromHueAndChroma(sourceHue, sourceChroma),
                        TonalPalette.fromHueAndChroma(sourceHue, Math.max(sourceChroma - 32.0, sourceChroma * 0.5)),
                        TonalPalette.fromHct(analogous),
                        TonalPalette.fromHueAndChroma(sourceHue, sourceChroma / 8.0),
                        TonalPalette.fromHueAndChroma(sourceHue, sourceChroma / 8.0 + 4.0));
            }
            case RAINBOW -> new Palettes(
                    TonalPalette.fromHueAndChroma(sourceHue, 48.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 16.0),
                    TonalPalette.fromHueAndChroma(sourceHue + 60.0, 24.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 0.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 0.0));
            case FRUIT_SALAD -> new Palettes(
                    TonalPalette.fromHueAndChroma(sourceHue - 50.0, 48.0),
                    TonalPalette.fromHueAndChroma(sourceHue - 50.0, 36.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 36.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 10.0),
                    TonalPalette.fromHueAndChroma(sourceHue, 16.0));
        };
        TonalPalette primary = palettes.primary();
        TonalPalette secondary = palettes.secondary();
        TonalPalette tertiary = palettes.tertiary();
        TonalPalette neutral = palettes.neutral();
        TonalPalette neutralVariant = palettes.neutralVariant();
        TonalPalette error = TonalPalette.fromHueAndChroma(25.0, variant == Material3SchemeVariant.MONOCHROME ? 0.0 : 84.0);

        boolean mono = variant == Material3SchemeVariant.MONOCHROME;
        double bodyMinContrast = contrast >= 0.99 ? 7.0 : contrast >= 0.49 ? 5.5 : 4.5;
        double variantMinContrast = contrast >= 0.99 ? 7.0 : contrast >= 0.49 ? 5.0 : 4.5;

        // Surface container tones follow the official MD3 tonal elevation ladder.
        int surfaceDimTone = isDark ? 6 : curve(contrast, 87, 87, 80, 72);
        int surfaceTone = isDark ? 6 : 98;
        int surfaceBrightTone = isDark ? curve(contrast, 24, 24, 29, 34) : 98;
        int lowestTone = isDark ? (contrast >= 0.5 ? 0 : 4) : 100;
        int lowTone = isDark ? curve(contrast, 12, 10, 11, 12) : curve(contrast, 98, 96, 95, 94);
        int containerTone = isDark ? curve(contrast, 14, 12, 14, 16) : curve(contrast, 96, 94, 92, 90);
        int highTone = isDark ? curve(contrast, 19, 17, 19, 22) : curve(contrast, 94, 92, 88, 86);
        int highestTone = isDark ? curve(contrast, 24, 22, 24, 28) : curve(contrast, 92, 90, 84, 82);

        Color surfaceDim = neutral.colorAtTone(surfaceDimTone);
        Color surface = neutral.colorAtTone(surfaceTone);
        Color surfaceBright = neutral.colorAtTone(surfaceBrightTone);
        Color surfaceContainerLowest = neutral.colorAtTone(lowestTone);
        Color surfaceContainerLow = neutral.colorAtTone(lowTone);
        Color surfaceContainer = neutral.colorAtTone(containerTone);
        Color surfaceContainerHigh = neutral.colorAtTone(highTone);
        Color surfaceContainerHighest = neutral.colorAtTone(highestTone);

        // Enforce WCAG text contrast across the entire surface container ladder.
        int onSurfaceTone = isDark ? curve(contrast, 84, 90, 95, 100) : curve(contrast, 20, 10, 5, 0);
        Color onSurface = ensureContrastAgainstAll(neutral, onSurfaceTone,
                bodyMinContrast, isDark, surfaceDim, surface, surfaceBright, surfaceContainerHighest);
        int onSurfaceVarTone = isDark ? curve(contrast, 72, 80, 90, 95) : curve(contrast, 40, 30, 20, 10);
        Color onSurfaceVariant = ensureContrastAgainstAll(neutralVariant, onSurfaceVarTone,
                variantMinContrast, isDark, surfaceDim, surface, surfaceBright, surfaceContainerHighest);

        // Accent roles adapt cleanly across polarity, monochrome, and continuous contrast.
        int primaryTone = mono
                ? (isDark ? curve(contrast, 90, 100, 100, 100) : curve(contrast, 10, 0, 0, 0))
                : (isDark ? curve(contrast, 70, 80, 85, 92) : curve(contrast, 50, 40, 30, 20));
        Color primaryColor = primary.colorAtTone(primaryTone);
        Color onPrimary = ensureContrast(primary, mono ? (isDark ? 10 : 100) : (isDark ? 20 : 100),
                primaryColor, bodyMinContrast, !isDark);

        int primaryContainerTone = mono
                ? (isDark ? 85 : 25)
                : (isDark ? curve(contrast, 25, 30, 36, 20) : curve(contrast, 94, 90, 85, 92));
        if (variant == Material3SchemeVariant.FIDELITY || variant == Material3SchemeVariant.CONTENT) {
            primaryContainerTone = (int) Math.round(source.tone());
            if (isDark && primaryContainerTone > 60) primaryContainerTone = 30;
            if (!isDark && primaryContainerTone < 40) primaryContainerTone = 85;
            if (contrast >= 0.99) {
                primaryContainerTone = isDark ? 20 : 92;
            }
        }
        Color primaryContainer = primary.colorAtTone(primaryContainerTone);
        Color onPrimaryContainer = ensureContrast(primary,
                isDark ? (mono ? 10 : 90) : (mono ? 95 : 10),
                primaryContainer, bodyMinContrast, primaryContainerTone < 50);

        int secondaryTone = mono
                ? (isDark ? curve(contrast, 70, 70, 82, 92) : curve(contrast, 40, 40, 28, 20))
                : (isDark ? curve(contrast, 70, 80, 85, 92) : curve(contrast, 50, 40, 30, 20));
        Color secondaryColor = secondary.colorAtTone(secondaryTone);
        Color onSecondary = ensureContrast(secondary, isDark ? 20 : 100,
                secondaryColor, bodyMinContrast, !isDark);
        int secondaryContainerTone = isDark ? curve(contrast, 25, 30, 35, 20) : curve(contrast, 94, 90, 84, 92);
        Color secondaryContainer = secondary.colorAtTone(secondaryContainerTone);
        Color onSecondaryContainer = ensureContrast(secondary, isDark ? 90 : 10,
                secondaryContainer, bodyMinContrast, secondaryContainerTone < 50);

        int tertiaryTone = mono
                ? (isDark ? curve(contrast, 60, 60, 78, 90) : curve(contrast, 30, 30, 24, 18))
                : (isDark ? curve(contrast, 70, 80, 85, 92) : curve(contrast, 50, 40, 30, 20));
        Color tertiaryColor = tertiary.colorAtTone(tertiaryTone);
        Color onTertiary = ensureContrast(tertiary, isDark ? 20 : 100,
                tertiaryColor, bodyMinContrast, !isDark);
        int tertiaryContainerTone = isDark ? curve(contrast, 25, 30, 35, 20) : curve(contrast, 94, 90, 84, 92);
        Color tertiaryContainer = tertiary.colorAtTone(tertiaryContainerTone);
        Color onTertiaryContainer = ensureContrast(tertiary, isDark ? 90 : 10,
                tertiaryContainer, bodyMinContrast, tertiaryContainerTone < 50);

        int errorTone = isDark ? curve(contrast, 70, 80, 85, 92) : curve(contrast, 50, 40, 30, 20);
        Color errorColor = error.colorAtTone(errorTone);
        Color onError = ensureContrast(error, isDark ? 20 : 100, errorColor, bodyMinContrast, !isDark);
        int errorContainerTone = isDark ? curve(contrast, 25, 30, 35, 20) : curve(contrast, 94, 90, 84, 92);
        Color errorContainer = error.colorAtTone(errorContainerTone);
        Color onErrorContainer = ensureContrast(error, isDark ? 90 : 10,
                errorContainer, bodyMinContrast, errorContainerTone < 50);

        // Fixed accent roles keep consistent lightness regardless of Light/Dark polarity.
        int fixedTone = mono ? (contrast >= 0.99 ? 25 : 40) : (contrast >= 0.99 ? 94 : 90);
        int fixedDimTone = mono ? (contrast >= 0.99 ? 15 : 30) : (contrast >= 0.99 ? 84 : 80);
        Color primaryFixed = primary.colorAtTone(fixedTone);
        Color primaryFixedDim = primary.colorAtTone(fixedDimTone);
        Color onPrimaryFixed = ensureContrastAgainstAll(primary, mono ? 100 : 10,
                bodyMinContrast, mono, primaryFixed, primaryFixedDim);
        Color onPrimaryFixedVariant = ensureContrastAgainstAll(primary, mono ? 90 : 30,
                variantMinContrast, mono, primaryFixed, primaryFixedDim);

        Color secondaryFixed = secondary.colorAtTone(fixedTone);
        Color secondaryFixedDim = secondary.colorAtTone(fixedDimTone);
        Color onSecondaryFixed = ensureContrastAgainstAll(secondary, mono ? 100 : 10,
                bodyMinContrast, mono, secondaryFixed, secondaryFixedDim);
        Color onSecondaryFixedVariant = ensureContrastAgainstAll(secondary, mono ? 90 : 30,
                variantMinContrast, mono, secondaryFixed, secondaryFixedDim);

        Color tertiaryFixed = tertiary.colorAtTone(fixedTone);
        Color tertiaryFixedDim = tertiary.colorAtTone(fixedDimTone);
        Color onTertiaryFixed = ensureContrastAgainstAll(tertiary, mono ? 100 : 10,
                bodyMinContrast, mono, tertiaryFixed, tertiaryFixedDim);
        Color onTertiaryFixedVariant = ensureContrastAgainstAll(tertiary, mono ? 90 : 30,
                variantMinContrast, mono, tertiaryFixed, tertiaryFixedDim);

        Color inverseSurface = neutral.colorAtTone(isDark ? 90 : 20);
        Color inverseOnSurface = ensureContrast(neutral, isDark ? 20 : 95,
                inverseSurface, bodyMinContrast, !isDark);
        Color inversePrimary = ensureContrast(primary, isDark ? 40 : 80,
                inverseSurface, 3.0, !isDark);

        Color outline = neutralVariant.colorAtTone(
                isDark ? curve(contrast, 50, 60, 70, 82) : curve(contrast, 60, 50, 35, 22));
        Color outlineVariant = neutralVariant.colorAtTone(
                isDark ? curve(contrast, 25, 30, 42, 55) : curve(contrast, 85, 80, 68, 55));

        return new Material3ColorScheme(
                primaryColor, onPrimary, primaryContainer, onPrimaryContainer,
                primaryFixed, primaryFixedDim, onPrimaryFixed, onPrimaryFixedVariant, inversePrimary,
                secondaryColor, onSecondary, secondaryContainer, onSecondaryContainer,
                secondaryFixed, secondaryFixedDim, onSecondaryFixed, onSecondaryFixedVariant,
                tertiaryColor, onTertiary, tertiaryContainer, onTertiaryContainer,
                tertiaryFixed, tertiaryFixedDim, onTertiaryFixed, onTertiaryFixedVariant,
                errorColor, onError, errorContainer, onErrorContainer,
                surfaceDim, surface, surfaceBright,
                surfaceContainerLowest, surfaceContainerLow, surfaceContainer,
                surfaceContainerHigh, surfaceContainerHighest,
                onSurface, onSurfaceVariant, primaryColor,
                outline, outlineVariant, inverseSurface, inverseOnSurface,
                Color.BLACK, Color.BLACK);
    }

    /// Interpolates piecewise-linear tone curves across contrast levels `[-1.0, 0.0, 0.5, 1.0]`.
    private static int curve(double contrast, double low, double normal, double medium, double high) {
        double value;
        if (contrast <= -1.0) {
            value = low;
        } else if (contrast < 0.0) {
            value = ColorMath.lerp(low, normal, (contrast + 1.0));
        } else if (contrast < 0.5) {
            value = ColorMath.lerp(normal, medium, contrast / 0.5);
        } else if (contrast < 1.0) {
            value = ColorMath.lerp(medium, high, (contrast - 0.5) / 0.5);
        } else {
            value = high;
        }
        return Math.clamp((int) Math.round(value), 0, 100);
    }

    /// Picks a rotated hue from piecewise breakpoints matching Material Color Utilities.
    private static double getRotatedHue(double sourceHue, double[] hues, double[] rotations) {
        double h = ColorMath.sanitizeDegreesDouble(sourceHue);
        for (int i = 0; i < hues.length - 1; i++) {
            if (h >= hues[i] && h < hues[i + 1]) {
                return ColorMath.sanitizeDegreesDouble(h + rotations[i]);
            }
        }
        return ColorMath.sanitizeDegreesDouble(h + rotations[0]);
    }

    /// Adjusts foreground tone along `preferLighter` (or opposite if unattainable) until actual sRGB WCAG contrast meets `minRatio`.
    private static Color ensureContrast(TonalPalette palette, int preferredTone, Color background,
                                        double minRatio, boolean preferLighter) {
        double bgY = ColorMath.xyzFromArgb(background.toArgb8())[1];
        int tone = Math.clamp(preferredTone, 0, 100);
        int candidate = palette.tone(tone);
        if (ratioWithBgY(candidate, bgY) >= minRatio) {
            return Color.argb8(candidate);
        }
        int step = preferLighter ? 1 : -1;
        for (int t = tone + step; t >= 0 && t <= 100; t += step) {
            int argb = palette.tone(t);
            if (ratioWithBgY(argb, bgY) >= minRatio) {
                return Color.argb8(argb);
            }
        }
        // Fallback to the opposite direction if the preferred pole cannot reach minRatio.
        int fallbackStep = -step;
        for (int t = tone + fallbackStep; t >= 0 && t <= 100; t += fallbackStep) {
            int argb = palette.tone(t);
            if (ratioWithBgY(argb, bgY) >= minRatio) {
                return Color.argb8(argb);
            }
        }
        return ratioWithBgY(0xFFFFFFFF, bgY) >= ratioWithBgY(0xFF000000, bgY) ? Color.WHITE : Color.BLACK;
    }

    /// Adjusts foreground tone until actual sRGB WCAG contrast meets `minRatio` against every background.
    private static Color ensureContrastAgainstAll(TonalPalette palette, int preferredTone, double minRatio,
                                                  boolean preferLighter, Color... backgrounds) {
        int tone = Math.clamp(preferredTone, 0, 100);
        int candidate = palette.tone(tone);
        if (meetsAll(candidate, minRatio, backgrounds)) {
            return Color.argb8(candidate);
        }
        int step = preferLighter ? 1 : -1;
        for (int t = tone + step; t >= 0 && t <= 100; t += step) {
            int argb = palette.tone(t);
            if (meetsAll(argb, minRatio, backgrounds)) {
                return Color.argb8(argb);
            }
        }
        int fallbackStep = -step;
        for (int t = tone + fallbackStep; t >= 0 && t <= 100; t += fallbackStep) {
            int argb = palette.tone(t);
            if (meetsAll(argb, minRatio, backgrounds)) {
                return Color.argb8(argb);
            }
        }
        return meetsAll(0xFFFFFFFF, minRatio, backgrounds) ? Color.WHITE : Color.BLACK;
    }

    /// Checks whether a foreground ARGB meets `minRatio` against every listed background.
    private static boolean meetsAll(int fgArgb, double minRatio, Color... backgrounds) {
        double fgY = ColorMath.xyzFromArgb(fgArgb)[1];
        for (var bg : backgrounds) {
            double bgY = ColorMath.xyzFromArgb(bg.toArgb8())[1];
            if (Contrast.ratioOfYs(fgY, bgY) < minRatio) {
                return false;
            }
        }
        return true;
    }

    /// Computes actual sRGB WCAG contrast ratio against a precomputed background luminance Y.
    private static double ratioWithBgY(int fgArgb, double bgY) {
        return Contrast.ratioOfYs(ColorMath.xyzFromArgb(fgArgb)[1], bgY);
    }
}
