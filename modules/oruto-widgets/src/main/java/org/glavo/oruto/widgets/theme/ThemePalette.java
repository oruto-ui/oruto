package org.glavo.oruto.widgets.theme;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Semantic colors in presentation order. All colors are independent of control type.
@SuppressWarnings("exports")
@NotNullByDefault
public record ThemePalette(
        Color canvas, Color surface, Color surfaceElevated, Color surfaceSubtle,
        Color surfaceHover, Color surfaceActive, Color overlayScrim, Color borderSubtle,
        Color border, Color borderStrong, Color textPrimary, Color textSecondary,
        Color textDisabled, Color accent, Color accentHover, Color accentActive,
        Color onAccent, Color informative, Color positive, Color notice,
        Color negative, Color negativeHover, Color onNegative, Color focusRing,
        Color selectionFill) {
    /// Rejects incomplete palettes at construction.
    public ThemePalette {
        Objects.requireNonNull(canvas);
        Objects.requireNonNull(surface);
        Objects.requireNonNull(surfaceElevated);
        Objects.requireNonNull(surfaceSubtle);
        Objects.requireNonNull(surfaceHover);
        Objects.requireNonNull(surfaceActive);
        Objects.requireNonNull(overlayScrim);
        Objects.requireNonNull(borderSubtle);
        Objects.requireNonNull(border);
        Objects.requireNonNull(borderStrong);
        Objects.requireNonNull(textPrimary);
        Objects.requireNonNull(textSecondary);
        Objects.requireNonNull(textDisabled);
        Objects.requireNonNull(accent);
        Objects.requireNonNull(accentHover);
        Objects.requireNonNull(accentActive);
        Objects.requireNonNull(onAccent);
        Objects.requireNonNull(informative);
        Objects.requireNonNull(positive);
        Objects.requireNonNull(notice);
        Objects.requireNonNull(negative);
        Objects.requireNonNull(negativeHover);
        Objects.requireNonNull(onNegative);
        Objects.requireNonNull(focusRing);
        Objects.requireNonNull(selectionFill);
    }
}
