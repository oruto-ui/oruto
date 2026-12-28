package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Keyboard transition.
@NotNullByDefault
public enum KeyAction {
    /// Initial press.
    DOWN,
    /// Release.
    UP,
    /// Repeated press.
    REPEAT
}
