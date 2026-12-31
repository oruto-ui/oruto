package org.glavo.oruto.platform.macos.internal;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.host.*;
import org.jetbrains.annotations.*;

/// Combines appearance names with independent accessibility and accent preferences.
@NotNullByDefault
public final class MacOSAppearanceParser {
    /// Static mapping only.
    private MacOSAppearanceParser() {}

    /// Includes the vibrant and high-contrast Aqua variants without an accent color.
    public static SystemAppearance parse(String name, boolean contrast, boolean reduced) {
        return parse(name, contrast, reduced, null);
    }

    /// Includes the vibrant and high-contrast Aqua variants alongside an optional sRGB accent color.
    public static SystemAppearance parse(String name, boolean contrast, boolean reduced,
                                         @Nullable Color accentColor) {
        return parse(name, contrast, reduced, accentColor, 1.0f);
    }

    /// Includes the vibrant and high-contrast Aqua variants, accent color, and dynamic text scale.
    public static SystemAppearance parse(String name, boolean contrast, boolean reduced,
                                         @Nullable Color accentColor, float textScale) {
        return new SystemAppearance(name.contains("Dark") ? ColorScheme.DARK : ColorScheme.LIGHT,
                contrast || name.contains("HighContrast"), reduced, accentColor,
                SystemAppearance.clampTextScale(textScale), true, false);
    }
}
