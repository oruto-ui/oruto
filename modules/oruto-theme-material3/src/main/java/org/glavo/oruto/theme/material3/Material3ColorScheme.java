package org.glavo.oruto.theme.material3;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable Material Design 3 color scheme holding all 46 official semantic color roles.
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

    /// Projects this Material 3 scheme into Oruto's generic 25-color `ThemePalette`.
    public ThemePalette toThemePalette(boolean isDark) {
        Color hoverSurface = M3StateLayer.composite(surfaceContainerLow, onSurface, M3StateLayer.HOVER_ALPHA);
        Color activeSurface = M3StateLayer.composite(surfaceContainerLow, onSurface, M3StateLayer.PRESS_ALPHA);
        Color accentHover = M3StateLayer.composite(primary, onPrimary, M3StateLayer.HOVER_ALPHA);
        Color accentActive = M3StateLayer.composite(primary, onPrimary, M3StateLayer.PRESS_ALPHA);
        Color negativeHover = M3StateLayer.composite(error, onError, M3StateLayer.HOVER_ALPHA);
        Color disabledText = M3StateLayer.overlayColor(onSurface, 0.38f);
        Color scrimOverlay = M3StateLayer.overlayColor(scrim, 0.32f);
        Color positive = isDark ? Color.argb8(0xFF81C784) : Color.argb8(0xFF146C2E);
        Color notice = isDark ? Color.argb8(0xFFFFB74D) : Color.argb8(0xFF8A5000);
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
}
