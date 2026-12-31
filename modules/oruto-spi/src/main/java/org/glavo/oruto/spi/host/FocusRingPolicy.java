package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Visibility rule determining when focused controls display a focus-visible ring.
@NotNullByDefault
public enum FocusRingPolicy {
    /// Shows focus rings only for non-pointer focus origins (keyboard, encoder, gamepad).
    NON_POINTER_ONLY,
    /// Shows focus rings for non-pointer origins and pointer-focused text input controls.
    TEXT_AND_NON_POINTER,
    /// Always shows focus rings regardless of focus origin.
    ALWAYS
}
