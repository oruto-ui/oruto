package org.glavo.oruto.core.input;

import java.util.Objects;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.GamepadState;
import org.jetbrains.annotations.NotNullByDefault;

/// Raw controller button transition routed along the active focus chain before default UI navigation.
@NotNullByDefault
public record GamepadButtonEvent(
        long controllerId,
        GamepadButton button,
        boolean pressed,
        boolean repeat,
        GamepadState state,
        long timestampNanos
) {
    /// Validates non-null button and state snapshot.
    public GamepadButtonEvent {
        Objects.requireNonNull(button, "button");
        Objects.requireNonNull(state, "state");
    }
}
