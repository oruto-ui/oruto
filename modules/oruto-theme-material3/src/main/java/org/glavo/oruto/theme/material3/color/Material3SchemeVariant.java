package org.glavo.oruto.theme.material3.color;

import org.jetbrains.annotations.NotNullByDefault;

/// Official Material Design 3 dynamic color scheme variants.
@NotNullByDefault
public enum Material3SchemeVariant {
    /// Default Android/Material You balanced scheme.
    TONAL_SPOT,
    /// Vivid MD3 Expressive default with rotated secondary and tertiary hues.
    EXPRESSIVE,
    /// High-chroma energetic scheme suited to bold brand palettes.
    VIBRANT,
    /// Calm low-chroma neutral palette.
    NEUTRAL,
    /// Pure grayscale scheme with zero chroma across all palettes.
    MONOCHROME,
    /// Preserves the exact hue and chroma identity of the seed brand color.
    FIDELITY,
    /// Tuned for album art and photographic media seed extraction.
    CONTENT,
    /// Chromatic accents paired with cool neutral surfaces.
    RAINBOW,
    /// Playful rotated dual-hue palette with vibrant surface accents.
    FRUIT_SALAD
}
