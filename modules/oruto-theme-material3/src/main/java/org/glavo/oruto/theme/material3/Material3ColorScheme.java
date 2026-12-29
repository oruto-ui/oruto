package org.glavo.oruto.theme.material3;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable Material Design 3 color scheme holding all 46 official semantic color roles.
///
/// `surfaceTint` is retained for compatibility with older MD3 definitions and is superseded
/// by tonal `surfaceContainer*` roles.
@NotNullByDefault
public record Material3ColorScheme(
        Color primary, Color onPrimary, Color primaryContainer, Color onPrimaryContainer,
        Color primaryFixed, Color primaryFixedDim, Color onPrimaryFixed, Color onPrimaryFixedVariant,
        Color inversePrimary,
        Color secondary, Color onSecondary, Color secondaryContainer, Color onSecondaryContainer,
        Color secondaryFixed, Color secondaryFixedDim, Color onSecondaryFixed, Color onSecondaryFixedVariant,
        Color tertiary, Color onTertiary, Color tertiaryContainer, Color onTertiaryContainer,
        Color tertiaryFixed, Color tertiaryFixedDim, Color onTertiaryFixed, Color onTertiaryFixedVariant,
        Color error, Color onError, Color errorContainer, Color onErrorContainer,
        Color surfaceDim, Color surface, Color surfaceBright,
        Color surfaceContainerLowest, Color surfaceContainerLow, Color surfaceContainer,
        Color surfaceContainerHigh, Color surfaceContainerHighest,
        Color onSurface, Color onSurfaceVariant, Color surfaceTint,
        Color outline, Color outlineVariant, Color inverseSurface, Color inverseOnSurface,
        Color scrim, Color shadow) {
    /// Rejects incomplete color schemes at construction.
    public Material3ColorScheme {
        Objects.requireNonNull(primary);
        Objects.requireNonNull(onPrimary);
        Objects.requireNonNull(primaryContainer);
        Objects.requireNonNull(onPrimaryContainer);
        Objects.requireNonNull(primaryFixed);
        Objects.requireNonNull(primaryFixedDim);
        Objects.requireNonNull(onPrimaryFixed);
        Objects.requireNonNull(onPrimaryFixedVariant);
        Objects.requireNonNull(inversePrimary);
        Objects.requireNonNull(secondary);
        Objects.requireNonNull(onSecondary);
        Objects.requireNonNull(secondaryContainer);
        Objects.requireNonNull(onSecondaryContainer);
        Objects.requireNonNull(secondaryFixed);
        Objects.requireNonNull(secondaryFixedDim);
        Objects.requireNonNull(onSecondaryFixed);
        Objects.requireNonNull(onSecondaryFixedVariant);
        Objects.requireNonNull(tertiary);
        Objects.requireNonNull(onTertiary);
        Objects.requireNonNull(tertiaryContainer);
        Objects.requireNonNull(onTertiaryContainer);
        Objects.requireNonNull(tertiaryFixed);
        Objects.requireNonNull(tertiaryFixedDim);
        Objects.requireNonNull(onTertiaryFixed);
        Objects.requireNonNull(onTertiaryFixedVariant);
        Objects.requireNonNull(error);
        Objects.requireNonNull(onError);
        Objects.requireNonNull(errorContainer);
        Objects.requireNonNull(onErrorContainer);
        Objects.requireNonNull(surfaceDim);
        Objects.requireNonNull(surface);
        Objects.requireNonNull(surfaceBright);
        Objects.requireNonNull(surfaceContainerLowest);
        Objects.requireNonNull(surfaceContainerLow);
        Objects.requireNonNull(surfaceContainer);
        Objects.requireNonNull(surfaceContainerHigh);
        Objects.requireNonNull(surfaceContainerHighest);
        Objects.requireNonNull(onSurface);
        Objects.requireNonNull(onSurfaceVariant);
        Objects.requireNonNull(surfaceTint);
        Objects.requireNonNull(outline);
        Objects.requireNonNull(outlineVariant);
        Objects.requireNonNull(inverseSurface);
        Objects.requireNonNull(inverseOnSurface);
        Objects.requireNonNull(scrim);
        Objects.requireNonNull(shadow);
    }

    /// Alias for `surface()`, matching the legacy MD3 `background` semantic role.
    public Color background() { return surface; }

    /// Alias for `onSurface()`, matching the legacy MD3 `onBackground` semantic role.
    public Color onBackground() { return onSurface; }

    /// Projects this Material 3 scheme into Oruto's generic 25-color `ThemePalette`.
    public ThemePalette toThemePalette(boolean isDark) {
        Color hoverSurface = M3StateLayer.composite(surfaceContainerLow, onSurface, M3StateLayer.HOVER_ALPHA);
        Color activeSurface = M3StateLayer.composite(surfaceContainerLow, onSurface, M3StateLayer.PRESS_ALPHA);
        Color accentHover = M3StateLayer.composite(primary, onPrimary, M3StateLayer.HOVER_ALPHA);
        Color accentActive = M3StateLayer.composite(primary, onPrimary, M3StateLayer.PRESS_ALPHA);
        Color negativeHover = M3StateLayer.composite(error, onError, M3StateLayer.HOVER_ALPHA);
        Color disabledText = M3StateLayer.overlayColor(onSurface, 0.38f);
        Color scrimOverlay = M3StateLayer.overlayColor(scrim, 0.32f);
        Color refSurface = isDark ? surfaceBright : surfaceDim;
        Color positive = ensureSemanticContrast(
                isDark ? Color.argb8(0xFF81C784) : Color.argb8(0xFF146C2E), refSurface, isDark);
        Color notice = ensureSemanticContrast(
                isDark ? Color.argb8(0xFFFFB74D) : Color.argb8(0xFF8A5000), refSurface, isDark);
        return new ThemePalette(
                isDark ? surface : surfaceContainerLow,
                isDark ? surfaceContainerLow : surfaceContainerLowest,
                isDark ? surfaceContainerHigh : surfaceContainerLow,
                isDark ? surfaceContainerLowest : surfaceContainer,
                hoverSurface,
                activeSurface,
                scrimOverlay,
                outlineVariant,
                outline,
                onSurfaceVariant,
                onSurface,
                onSurfaceVariant,
                disabledText,
                primary,
                accentHover,
                accentActive,
                onPrimary,
                tertiary,
                positive,
                notice,
                error,
                negativeHover,
                onError,
                secondary,
                primaryContainer);
    }

    /// Shifts a semantic status color's lightness slightly if needed to keep >= 4.5:1 against `background`.
    private static Color ensureSemanticContrast(Color candidate, Color background, boolean isDark) {
        double bgY = relativeLuminance(background);
        if (contrastRatio(relativeLuminance(candidate), bgY) >= 4.5) {
            return candidate;
        }
        Color pole = isDark ? Color.WHITE : Color.BLACK;
        var src = candidate.toSrgb();
        var dst = pole.toSrgb();
        for (int step = 1; step <= 20; step++) {
            float t = step / 20f;
            Color mixed = Color.srgb(
                    src.c0() + (dst.c0() - src.c0()) * t,
                    src.c1() + (dst.c1() - src.c1()) * t,
                    src.c2() + (dst.c2() - src.c2()) * t,
                    1f);
            if (contrastRatio(relativeLuminance(mixed), bgY) >= 4.5) {
                return mixed;
            }
        }
        return pole;
    }

    /// Computes relative luminance `Y` (`0..100`) from an sRGB color.
    private static double relativeLuminance(Color c) {
        var l = c.toLinearSrgb();
        return (0.2126 * l.c0() + 0.7152 * l.c1() + 0.0722 * l.c2()) * 100.0;
    }

    /// Computes WCAG contrast ratio between two relative luminances in `0..100`.
    private static double contrastRatio(double y1, double y2) {
        double lighter = Math.max(y1, y2);
        double darker = Math.min(y1, y2);
        return (lighter + 5.0) / (darker + 5.0);
    }
}
