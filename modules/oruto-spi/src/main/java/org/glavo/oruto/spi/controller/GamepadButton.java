package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical positions independent of printed labels.
@NotNullByDefault
@SuppressWarnings("exports")
public enum GamepadButton {
    /// Lower face button.
    SOUTH,
    /// Right face button.
    EAST,
    /// Left face button.
    WEST,
    /// Upper face button.
    NORTH,
    /// Directional pad upward.
    DPAD_UP,
    /// Directional pad downward.
    DPAD_DOWN,
    /// Directional pad leftward.
    DPAD_LEFT,
    /// Directional pad rightward.
    DPAD_RIGHT,
    /// Left bumper.
    LEFT_SHOULDER,
    /// Right bumper.
    RIGHT_SHOULDER,
    /// Left stick click.
    LEFT_STICK,
    /// Right stick click.
    RIGHT_STICK,
    /// Back or select button.
    BACK,
    /// Start or menu button.
    START,
    /// System guide button.
    GUIDE,
    /// Auxiliary face button.
    MISC1,
    /// First rear paddle.
    PADDLE1,
    /// Second rear paddle.
    PADDLE2,
    /// Third rear paddle.
    PADDLE3,
    /// Fourth rear paddle.
    PADDLE4
}
