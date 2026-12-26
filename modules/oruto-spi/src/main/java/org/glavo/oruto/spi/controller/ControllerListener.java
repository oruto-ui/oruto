package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Platform-thread events with monotonic timestamps.
@NotNullByDefault
@SuppressWarnings("exports")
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
    default void onNavigationAction(long controllerId, UiNavigationAction action, boolean repeat, long timestampNanos) {}
    /// Updated battery status, or -1 if unknown.
    default void onBatteryChanged(long controllerId, int batteryPercent, boolean charging) {}
}
