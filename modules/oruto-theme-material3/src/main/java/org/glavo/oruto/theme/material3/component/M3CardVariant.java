package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Visual emphasis variants defined by Material Design 3 cards.
///
/// @deprecated Use {@link org.glavo.oruto.widgets.CardVariant} directly.
@Deprecated(forRemoval = true)
@NotNullByDefault
public enum M3CardVariant {
    /// Low tonal surface with Level 1 shadow.
    ELEVATED,
    /// Highest tonal container surface without border.
    FILLED,
    /// Surface background with {@code 1dp} {@code outlineVariant} border.
    OUTLINED
}
