package cloud.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.surface.WindowBackdrop;

/// Visual effect materials used when native glass is unavailable.
@NotNullByDefault
public final class MacosBackdropMapper {
    /// Static mapping.
    private MacosBackdropMapper() {}

    /// Maps to NSVisualEffectMaterial.
    public static long material(WindowBackdrop value) {
        return switch (value) {
            case MICA -> 12;
            case MICA_ALT -> 21;
            case LIQUID_GLASS, ACRYLIC -> 13;
            case NONE -> 0;
        };
    }
}
