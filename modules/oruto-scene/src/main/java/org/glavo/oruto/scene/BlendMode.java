package org.glavo.oruto.scene;

import org.jetbrains.annotations.NotNullByDefault;

/// Compositing operator for an isolated layer.
@SuppressWarnings("exports")
@NotNullByDefault
public enum BlendMode {
    /// Source over destination.
    SRC_OVER,
    /// Replace with source.
    SRC,
    /// Erase the affected area.
    CLEAR,
    /// Destination over source.
    DST_OVER,
    /// Source inside destination.
    SRC_IN,
    /// Destination inside source.
    DST_IN,
    /// Source outside destination.
    SRC_OUT,
    /// Destination outside source.
    DST_OUT,
    /// Source atop destination.
    SRC_ATOP,
    /// Add contributions.
    PLUS,
    /// Multiply channels.
    MULTIPLY,
    /// Complement the product of complements.
    SCREEN,
    /// Multiply or screen based on destination.
    OVERLAY,
    /// Select darker channels.
    DARKEN,
    /// Select lighter channels.
    LIGHTEN
}
