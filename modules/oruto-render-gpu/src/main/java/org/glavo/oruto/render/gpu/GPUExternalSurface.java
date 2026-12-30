package org.glavo.oruto.render.gpu;

import org.glavo.oruto.spi.external.*;
import java.util.Objects;
import org.jetbrains.annotations.*;

/// Alternative upload, zero-copy, and same-frame offscreen 3D surface paths.
@NotNullByDefault
public sealed interface GPUExternalSurface {
    /// Immutable pixel snapshot.
    @NotNullByDefault record PixelSurface(ExternalPixelFrame frame) implements GPUExternalSurface {}
    /// Shared producer texture.
    @NotNullByDefault record SharedSurface(ExternalSharedFrame frame) implements GPUExternalSurface {}
    /// Same-frame offscreen hardware Z-buffered 3D render target composited directly inside the 2D UI pass.
    @NotNullByDefault record Rendered3D(int width, int height, long revision,
                                        GPU3DSurfaceProducer producer) implements GPUExternalSurface {
        /// Rejects non-positive dimensions or missing producer callbacks.
        public Rendered3D {
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid 3D surface dimensions");
            Objects.requireNonNull(producer);
        }
    }
}
