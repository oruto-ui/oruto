package org.glavo.oruto.theme.material3;

import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 and Expressive corner radius scale in logical units.
@NotNullByDefault
public record Material3ShapeScale(
        float none,
        float extraSmall,
        float small,
        float medium,
        float large,
        float largeIncreased,
        float extraLarge,
        float extraLargeIncreased,
        float extraExtraLarge,
        float full) {
    /// Official Material Design 3 + Expressive corner radius tokens.
    public static final Material3ShapeScale DEFAULT = new Material3ShapeScale(
            0f, 4f, 8f, 12f, 16f, 20f, 28f, 32f, 48f, 999f);
}
