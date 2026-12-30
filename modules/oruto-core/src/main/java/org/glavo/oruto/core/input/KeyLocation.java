package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical keyboard zone aligned with W3C {@code KeyboardEvent.location}.
@NotNullByDefault
public enum KeyLocation {
    /// Standard alphanumeric, punctuation, function, or central navigation cluster key.
    STANDARD,
    /// Left-hand side modifier key.
    LEFT,
    /// Right-hand side modifier key.
    RIGHT,
    /// Standalone numeric keypad key.
    NUMPAD
}
