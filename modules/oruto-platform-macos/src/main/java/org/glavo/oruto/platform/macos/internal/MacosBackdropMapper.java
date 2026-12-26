package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.surface.WindowBackdrop;

/// Visual effect materials used when native glass is unavailable.
@NotNullByDefault
public final class MacosBackdropMapper {
    /// Static mapping.
    private MacosBackdropMapper() {}

    /// First release with semantic background materials.
    private static final MacosVersion MODERN = new MacosVersion(10, 14, 0);

    /// Clearing the backdrop never requires an effect view.
    public static boolean isBackdropSupported(WindowBackdrop value, MacosVersion version) {
        return value == WindowBackdrop.NONE || version.isAtLeast(10, 10);
    }

    /// Maps to NSVisualEffectMaterial.
    public static long material(WindowBackdrop value) {
        return material(value, MODERN);
    }

    /// Selects classic materials on Yosemite through High Sierra.
    public static long material(WindowBackdrop value, MacosVersion version) {
        if (!version.isAtLeast(10, 10)) return 0;
        boolean modern = version.isAtLeast(10, 14);
        return switch (value) {
            case MICA -> modern ? 12 : 1;
            case MICA_ALT -> modern ? 21 : 3;
            case LIQUID_GLASS, ACRYLIC -> modern ? 13 : 2;
            case NONE -> 0;
        };
    }
}
