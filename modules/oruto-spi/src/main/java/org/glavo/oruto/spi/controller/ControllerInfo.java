package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// Device snapshot. Battery percentage is -1 when unavailable.
@NotNullByDefault
public record ControllerInfo(long id, String name, int vendorId, int productId, String guid,
                             ControllerKind kind, ControllerGlyphStyle glyphStyle, boolean hasRumble,
                             boolean hasTriggerRumble, boolean hasGyro, int batteryPercent, boolean charging,
                             String backendId) {
    /// Validates identity, device category, and battery range.
    public ControllerInfo {
        Objects.requireNonNull(name);
        Objects.requireNonNull(guid);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(glyphStyle);
        Objects.requireNonNull(backendId);
        if (batteryPercent < -1 || batteryPercent > 100) throw new IllegalArgumentException("Invalid battery level");
    }

    /// Backward-compatible constructor defaulting {@link #kind()} to {@link ControllerKind#GAMEPAD}.
    public ControllerInfo(long id, String name, int vendorId, int productId, String guid,
                          ControllerGlyphStyle glyphStyle, boolean hasRumble, boolean hasTriggerRumble,
                          boolean hasGyro, int batteryPercent, boolean charging, String backendId) {
        this(id, name, vendorId, productId, guid, ControllerKind.GAMEPAD, glyphStyle, hasRumble,
                hasTriggerRumble, hasGyro, batteryPercent, charging, backendId);
    }

    /// Updates only the battery snapshot while preserving all other fields.
    public ControllerInfo withBattery(int percent, boolean charging) {
        return new ControllerInfo(id, name, vendorId, productId, guid, kind, glyphStyle, hasRumble,
                hasTriggerRumble, hasGyro, percent, charging, backendId);
    }

    /// Returns a copy carrying the remapped global {@code id} for composite provider aggregation.
    public ControllerInfo withId(long id) {
        return new ControllerInfo(id, name, vendorId, productId, guid, kind, glyphStyle, hasRumble,
                hasTriggerRumble, hasGyro, batteryPercent, charging, backendId);
    }
}
