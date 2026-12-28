package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;

/// Behavior after the initial duration.
@NotNullByDefault
public enum CompositionRepeat {
    /// Retain the final value.
    ONCE,
    /// Restart at each boundary.
    LOOP,
    /// Reverse direction at each boundary.
    PING_PONG
}
