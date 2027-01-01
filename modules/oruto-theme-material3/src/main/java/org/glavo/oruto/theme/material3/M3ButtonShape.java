package org.glavo.oruto.theme.material3;

import org.jetbrains.annotations.NotNullByDefault;

/// Resting silhouette shape for Material Design 3 Expressive buttons and toggle buttons.
@NotNullByDefault
public enum M3ButtonShape {
    /// Full pill resting corners (`height / 2`), morphing tighter on press under Expressive motion.
    ROUND,
    /// Rounded-square resting corners (`12dp`, `16dp` at L, `28dp` at XL), morphing to pill when selected.
    SQUARE
}
