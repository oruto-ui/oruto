package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Snapshot of desktop accessibility and appearance preferences.
@NotNullByDefault
public record SystemAppearance(ColorScheme colorScheme, boolean highContrast, boolean reducedMotion) {
    /// Fallback for hosts without preference discovery.
    public static final SystemAppearance DEFAULT = new SystemAppearance(ColorScheme.LIGHT, false, false);
}
