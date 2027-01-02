package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Texture coordinate wrapping mode applied by a {@link GPUSampler}.
@NotNullByDefault
public enum GPUAddressMode {
    /// Clamps UV coordinates to {@code [0, 1]} edge texels.
    CLAMP_TO_EDGE,
    /// Tiles the texture periodically.
    REPEAT,
    /// Tiles the texture while mirroring alternate repetitions.
    MIRRORED_REPEAT
}
