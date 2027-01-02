package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Programmable shader stage flags for pipeline creation and bind-group visibility masks.
@NotNullByDefault
public enum GPUShaderStage {
    /// Vertex processing stage.
    VERTEX,
    /// Fragment (pixel) shading stage.
    FRAGMENT,
    /// General-purpose compute stage.
    COMPUTE;

    /// Bitmask for {@link #VERTEX}.
    public static final int VERTEX_BIT = VERTEX.mask();
    /// Bitmask for {@link #FRAGMENT}.
    public static final int FRAGMENT_BIT = FRAGMENT.mask();
    /// Bitmask for {@link #COMPUTE}.
    public static final int COMPUTE_BIT = COMPUTE.mask();
    /// Combined bitmask for graphics pipeline stages ({@link #VERTEX} and {@link #FRAGMENT}).
    public static final int ALL_GRAPHICS_BITS = VERTEX_BIT | FRAGMENT_BIT;
    /// Combined bitmask for all shader stages.
    public static final int ALL_BITS = VERTEX_BIT | FRAGMENT_BIT | COMPUTE_BIT;

    /// Single-bit stage mask suitable for combining with bitwise OR.
    public int mask() {
        return 1 << ordinal();
    }
}
