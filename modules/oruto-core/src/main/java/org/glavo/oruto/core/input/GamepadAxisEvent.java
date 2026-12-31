package org.glavo.oruto.core.input;

import java.util.Objects;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadState;
import org.jetbrains.annotations.NotNullByDefault;

/// Raw controller analog axis sample routed along the active focus chain before default UI navigation.
@NotNullByDefault
public record GamepadAxisEvent(
        long controllerId,
        GamepadAxis axis,
        float value,
        float delta,
        GamepadState state,
        long timestampNanos
) {
    /// Validates non-null axis and state snapshot.
    public GamepadAxisEvent {
        Objects.requireNonNull(axis, "axis");
        Objects.requireNonNull(state, "state");
    }
}
