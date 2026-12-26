package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import java.util.List;

/// Platform-thread controller access.
@NotNullByDefault
@SuppressWarnings("exports")
public interface ControllerCapability {
    /// Snapshot of currently discovered devices.
    @Unmodifiable List<ControllerInfo> connectedControllers();
    /// Null detaches polling and releases motors.
    void setListener(@Nullable ControllerListener listener);
    /// Clamps strengths to unit range. Zero duration stops both motors.
    boolean setRumble(long controllerId, float lowFrequency, float highFrequency, int durationMillis);
    /// Optional independent trigger motors.
    default boolean setTriggerRumble(long controllerId, float leftTrigger, float rightTrigger, int durationMillis) {
        if (durationMillis < 0) throw new IllegalArgumentException("Negative duration");
        return false;
    }

    /// Normalizes a motor command, treating invalid values as silence.
    static float strength(float value, int durationMillis) {
        if (durationMillis < 0) throw new IllegalArgumentException("Negative duration");
        return durationMillis == 0 || Float.isNaN(value) ? 0 : Math.clamp(value, 0f, 1f);
    }
}
