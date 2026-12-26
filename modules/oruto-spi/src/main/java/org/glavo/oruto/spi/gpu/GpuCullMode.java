package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Triangle face culling mode using counter-clockwise ({@code CCW}) front-face winding across all backends.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GpuCullMode {
    /// Renders both front-facing and back-facing triangles.
    NONE,
    /// Culls clockwise back-facing triangles.
    BACK,
    /// Culls counter-clockwise front-facing triangles.
    FRONT
}
