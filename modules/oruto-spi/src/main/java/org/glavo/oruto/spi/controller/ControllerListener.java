package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Platform-thread events with monotonic timestamps.
@NotNullByDefault
public interface ControllerListener {
    /// A device became available.
    default void onConnected(ControllerInfo info) {}
    /// A device left the host.
    default void onDisconnected(long controllerId) {}
    /// A positional button changed state.
    default void onButtonChanged(long controllerId, GamepadButton button, boolean pressed, long timestampNanos) {}
    /// A normalized axis changed value.
    default void onAxisChanged(long controllerId, GamepadAxis axis, float value, long timestampNanos) {}
    /// A provider supplied an intent directly.
    default void onNavigationAction(long controllerId, UINavigationAction action, boolean repeat, long timestampNanos) {}
    /// Reports a high-resolution signed rotary movement in fractional detents (positive = clockwise).
    default void onRotaryDelta(long controllerId, float deltaDetents, float velocityDetentsPerSec, long timestampNanos) {}
    /// Updated battery status, or -1 if unknown.
    default void onBatteryChanged(long controllerId, int batteryPercent, boolean charging) {}
}
