package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// Device snapshot. Battery percentage is -1 when unavailable.
@NotNullByDefault
@SuppressWarnings("exports")
public record ControllerInfo(long id, String name, int vendorId, int productId, String guid,
                             ControllerGlyphStyle glyphStyle, boolean hasRumble, boolean hasTriggerRumble,
                             boolean hasGyro, int batteryPercent, boolean charging, String backendId) {
    /// Validates identity and battery range.
    public ControllerInfo {
        Objects.requireNonNull(name);
        Objects.requireNonNull(guid);
        Objects.requireNonNull(glyphStyle);
        Objects.requireNonNull(backendId);
        if (batteryPercent < -1 || batteryPercent > 100) throw new IllegalArgumentException("Invalid battery level");
    }

    /// Updates only the battery snapshot.
    public ControllerInfo withBattery(int percent, boolean charging) {
        return new ControllerInfo(id, name, vendorId, productId, guid, glyphStyle, hasRumble,
                hasTriggerRumble, hasGyro, percent, charging, backendId);
    }
}
