package org.glavo.oruto.app;

import org.jetbrains.annotations.NotNullByDefault;

/// Theme appearance mode controlled by an {@link AppContext} or {@link AppLaunchConfig}.
@NotNullByDefault
@SuppressWarnings("exports")
public enum AppThemeMode {
    /// Follow the operating system color-scheme and high-contrast preferences.
    SYSTEM,
    /// Force the light theme palette regardless of system preferences.
    LIGHT,
    /// Force the dark theme palette regardless of system preferences.
    DARK,
    /// Force the high-contrast accessibility theme palette.
    HIGH_CONTRAST
}
