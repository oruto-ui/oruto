package org.glavo.oruto.particles;

import org.jetbrains.annotations.NotNullByDefault;

/// Z-ordering placement for particles relative to a wrapped child widget.
@NotNullByDefault
public enum ParticlePlacement {
    /// Draws particles behind the wrapped child widget.
    UNDERLAY,
    /// Draws particles above the wrapped child widget.
    OVERLAY
}
