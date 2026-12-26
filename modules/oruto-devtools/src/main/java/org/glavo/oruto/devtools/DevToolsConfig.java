package org.glavo.oruto.devtools;

import org.jetbrains.annotations.NotNullByDefault;

/// Initial inspector visibility and preferred drawer width in logical pixels.
@SuppressWarnings("exports")
@NotNullByDefault
public record DevToolsConfig(boolean open, float drawerWidth) {
    /// The application occupies the full viewport until inspection starts.
    public static final DevToolsConfig DEFAULT = new DevToolsConfig(false, 360);

    /// Requires a finite positive width.
    public DevToolsConfig {
        if (!(drawerWidth > 0 && Float.isFinite(drawerWidth))) throw new IllegalArgumentException("Drawer width");
    }
}
