package org.glavo.oruto.render.gpu;

import org.glavo.oruto.spi.external.*;
import java.util.Objects;
import org.jetbrains.annotations.*;

/// Alternative upload, zero-copy, and same-frame offscreen 3D surface paths.
@NotNullByDefault
@SuppressWarnings("exports")
public sealed interface GpuExternalSurface {
    /// Immutable pixel snapshot.
    @NotNullByDefault record PixelSurface(ExternalPixelFrame frame) implements GpuExternalSurface {}
    /// Shared producer texture.
    @NotNullByDefault record SharedSurface(ExternalSharedFrame frame) implements GpuExternalSurface {}
    /// Same-frame offscreen hardware Z-buffered 3D render target composited directly inside the 2D UI pass.
    @NotNullByDefault record Rendered3d(int width, int height, long revision,
                                        Gpu3dSurfaceProducer producer) implements GpuExternalSurface {
        /// Rejects non-positive dimensions or missing producer callbacks.
        public Rendered3d {
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid 3D surface dimensions");
            Objects.requireNonNull(producer);
        }
    }
}
