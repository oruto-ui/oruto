package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;

/// Combines appearance names with independent accessibility preferences.
@NotNullByDefault
public final class MacosAppearanceParser {
    /// Static mapping only.
    private MacosAppearanceParser() {}
    /// Includes the vibrant and high-contrast Aqua variants.
    public static SystemAppearance parse(String name, boolean contrast, boolean reduced) {
        return new SystemAppearance(name.contains("Dark") ? ColorScheme.DARK : ColorScheme.LIGHT,
                contrast || name.contains("HighContrast"), reduced);
    }
}
