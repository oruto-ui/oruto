package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;

/// Normalizes IOKit supply descriptions.
@NotNullByDefault
public final class MacosPowerParser {
    /// Static conversion only.
    private MacosPowerParser() {}

    /// Scales a reported charge to a percentage without assuming a maximum of 100.
    public static SystemPowerState parse(@Nullable String state, int current, int maximum, boolean charging, boolean saver) {
        if (state == null || state.isBlank()) return new SystemPowerState(PowerSource.NO_BATTERY, -1, false, saver);
        var source = switch (state) {
            case "AC Power" -> PowerSource.AC_LINE;
            case "Battery Power" -> PowerSource.BATTERY;
            default -> PowerSource.UNKNOWN;
        };
        int percent = maximum > 0 && current >= 0 ? Math.clamp(Math.round(current * 100f / maximum), 0, 100) : -1;
        return new SystemPowerState(source, percent, charging, saver);
    }
}
