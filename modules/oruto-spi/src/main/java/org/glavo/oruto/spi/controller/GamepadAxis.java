package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Signed sticks point right and down at +1. Triggers range from zero to one.
@NotNullByDefault
@SuppressWarnings("exports")
public enum GamepadAxis {
    /// Left stick, positive right.
    LEFT_X,
    /// Left stick, positive down.
    LEFT_Y,
    /// Right stick, positive right.
    RIGHT_X,
    /// Right stick, positive down.
    RIGHT_Y,
    /// Left trigger, zero at rest.
    LEFT_TRIGGER,
    /// Right trigger, zero at rest.
    RIGHT_TRIGGER
}
