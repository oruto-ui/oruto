package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Color emphasis variants for Material Design 3 Expressive {@link M3SplitButton}.
@NotNullByDefault
public enum M3SplitButtonVariant {
    /// High-emphasis `primary` / `onPrimary` fill.
    FILLED,
    /// Medium-emphasis `secondaryContainer` / `onSecondaryContainer` fill.
    TONAL,
    /// Elevated `surfaceContainerLow` / `primary` fill with Elevation Level 1 (Level 2 on hover).
    ELEVATED,
    /// Transparent fill with `1dp` `outline` border and `onSurfaceVariant` ink.
    OUTLINED
}
