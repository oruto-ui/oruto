package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// High-level hardware device category used for capability routing and category-scoped suppression.
@NotNullByDefault
public enum ControllerKind {
    /// Dual-stick or console game controller.
    GAMEPAD,
    /// Rotary encoder, digital crown, jog wheel, or dial controller.
    ROTARY,
    /// Television, media, or presentation directional remote control.
    REMOTE,
    /// Custom or composite navigation device.
    GENERIC
}
