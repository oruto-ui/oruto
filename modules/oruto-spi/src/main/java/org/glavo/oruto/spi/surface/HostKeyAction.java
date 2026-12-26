package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Transition in a platform key stream.
@SuppressWarnings("exports")
@NotNullByDefault
public enum HostKeyAction {
    /// Initial press or committed text.
    DOWN,
    /// Key release.
    UP,
    /// Repeated press.
    REPEAT
}
