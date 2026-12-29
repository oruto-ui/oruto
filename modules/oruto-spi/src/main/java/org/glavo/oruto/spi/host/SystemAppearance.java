package org.glavo.oruto.spi.host;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Snapshot of desktop accessibility, appearance, and optional dynamic accent preferences.
@NotNullByDefault
public record SystemAppearance(ColorScheme colorScheme, boolean highContrast,
                               boolean reducedMotion, @Nullable Color accentColor) {
    /// Fallback for hosts without preference discovery.
    public static final SystemAppearance DEFAULT = new SystemAppearance(ColorScheme.LIGHT, false, false, null);

    /// Creates a snapshot without a reported system accent color.
    public SystemAppearance(ColorScheme colorScheme, boolean highContrast, boolean reducedMotion) {
        this(colorScheme, highContrast, reducedMotion, null);
    }
}
