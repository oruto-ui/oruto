package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Icon and foreground contrast theme applied to OS status and navigation bars.
@NotNullByDefault
public enum SystemBarTheme {
    /// Follows the host or active application appearance automatically.
    AUTO,
    /// Requests light-colored icons/text suitable for dark backgrounds.
    LIGHT_CONTENT,
    /// Requests dark-colored icons/text suitable for light backgrounds.
    DARK_CONTENT
}
