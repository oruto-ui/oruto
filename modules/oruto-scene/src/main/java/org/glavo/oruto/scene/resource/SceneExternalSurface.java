package org.glavo.oruto.scene.resource;

import java.util.Objects;
import org.glavo.oruto.spi.external.External3DProducer;
import org.glavo.oruto.spi.external.ExternalPixelFrame;
import org.glavo.oruto.spi.external.ExternalPlanarYUVFrame;
import org.glavo.oruto.spi.external.ExternalSharedFrame;
import org.jetbrains.annotations.NotNullByDefault;

/// Renderer-agnostic external surface frame supporting uploaded pixels, planar YUV, shared textures, and offscreen 3D passes.
@NotNullByDefault
public sealed interface SceneExternalSurface {
    /// Immutable pixel snapshot uploaded when no shared texture is available.
    @NotNullByDefault
    record PixelSurface(ExternalPixelFrame frame) implements SceneExternalSurface {}

    /// Semi-planar YUV (`NV12`/`P010`) video frame eligible for zero-copy hardware underlay offload.
    @NotNullByDefault
    record PlanarYUVSurface(ExternalPlanarYUVFrame frame) implements SceneExternalSurface {
        /// Rejects a missing planar YUV frame descriptor.
        public PlanarYUVSurface {
            Objects.requireNonNull(frame, "frame");
        }
    }

    /// Shared producer texture imported zero-copy on capable GPU backends.
    @NotNullByDefault
    record SharedSurface(ExternalSharedFrame frame) implements SceneExternalSurface {}

    /// Same-frame offscreen hardware Z-buffered 3D target composited directly inside the 2D UI pass.
    @NotNullByDefault
    record Rendered3D(int width, int height, long revision,
                      External3DProducer producer) implements SceneExternalSurface {
        /// Rejects non-positive dimensions or missing producer callbacks.
        public Rendered3D {
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid 3D surface dimensions");
            Objects.requireNonNull(producer, "producer");
        }
    }
}
