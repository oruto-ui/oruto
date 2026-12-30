package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.NotNullByDefault;

/// Independent logical input channels exposed by connected controllers for group binding.
@NotNullByDefault
public enum NavigationInputChannel {
    /// Full device stream (rotary dials, remotes, or gamepad left stick, D-pad, and action buttons).
    PRIMARY,
    /// Dedicated gamepad right-stick analog channel (axes 2 and 3, plus optional R3 confirm).
    RIGHT_STICK,
    /// Dedicated gamepad left/right shoulder button channel ({@code PAGE_PREV} / {@code PAGE_NEXT}).
    SHOULDERS
}
