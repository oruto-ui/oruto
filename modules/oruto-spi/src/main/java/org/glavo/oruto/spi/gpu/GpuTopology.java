package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Primitive assembly topology for 3D mesh draws.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GpuTopology {
    /// Non-indexed or indexed triangle list.
    TRIANGLES,
    /// Non-indexed or indexed line segment list.
    LINES
}
