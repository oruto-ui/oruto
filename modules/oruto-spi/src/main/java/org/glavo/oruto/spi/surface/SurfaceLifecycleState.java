package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Current availability of a presentation target.
@NotNullByDefault
public enum SurfaceLifecycleState {
    /// Available for presentation.
    ACTIVE,
    /// Hidden with presentation suspended.
    OCCLUDED,
    /// Suspended with presentation resources unloaded.
    HIBERNATED,
    /// Permanently retired.
    CLOSED
}
