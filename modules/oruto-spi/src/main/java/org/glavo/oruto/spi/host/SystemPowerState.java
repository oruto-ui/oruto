package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.*;
import java.util.Objects;

/// Immutable power snapshot. An unknown charge level is represented by -1.
@NotNullByDefault
@SuppressWarnings("exports")
public record SystemPowerState(PowerSource powerSource, int batteryPercent, boolean charging, boolean powerSaver) {
    /// Fallback when the host cannot report power information.
    public static final SystemPowerState UNKNOWN = new SystemPowerState(PowerSource.UNKNOWN, -1, false, false);

    /// Checks the charge range.
    public SystemPowerState {
        Objects.requireNonNull(powerSource);
        if (batteryPercent < -1 || batteryPercent > 100) throw new IllegalArgumentException("Invalid battery percentage");
    }

    /// Advises lowering animation rates under power constraints.
    public boolean prefersReducedFrameRate() {
        return powerSaver || (powerSource == PowerSource.BATTERY && batteryPercent >= 0 && batteryPercent <= 20 && !charging);
    }
}
