package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Compositor stacking role for a hardware scanout or sublayer plane.
@NotNullByDefault
public enum PlaneRole {
    /// Main UI scanout plane receiving scene composition and optional underlay hole-punches.
    PRIMARY,
    /// Plane stacked below the primary UI plane (for example zero-copy video or 3D viewport underlays).
    UNDERLAY,
    /// Plane stacked above the primary UI plane (for example floating HUD or DRM overlay planes).
    OVERLAY,
    /// Dedicated hardware cursor plane.
    CURSOR
}
