package org.glavo.oruto.spi.surface;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Configuration for edge-to-edge layout, visibility, icon contrast, and scrim colors of OS system bars.
@NotNullByDefault
public record SystemBarsConfig(
        boolean edgeToEdge,
        boolean statusBarVisible,
        boolean navigationBarVisible,
        SystemBarTheme statusBarTheme,
        SystemBarTheme navigationBarTheme,
        @Nullable Color statusBarScrim,
        @Nullable Color navigationBarScrim) {
    /// Default system-managed bar configuration with both bars visible and automatic icon contrast.
    public static final SystemBarsConfig DEFAULT = new SystemBarsConfig(
            false, true, true, SystemBarTheme.AUTO, SystemBarTheme.AUTO, null, null);

    /// Validates non-null bar themes.
    public SystemBarsConfig {
        Objects.requireNonNull(statusBarTheme, "statusBarTheme");
        Objects.requireNonNull(navigationBarTheme, "navigationBarTheme");
    }
}
