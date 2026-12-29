package org.glavo.oruto.scene.resource;

import java.util.Objects;
import org.glavo.oruto.spi.external.External3dProducer;
import org.glavo.oruto.spi.external.ExternalPixelFrame;
import org.glavo.oruto.spi.external.ExternalSharedFrame;
import org.jetbrains.annotations.NotNullByDefault;

/// Renderer-agnostic external surface frame supporting uploaded pixels, shared textures, and offscreen 3D passes.
@NotNullByDefault
public sealed interface SceneExternalSurface {
    /// Immutable pixel snapshot uploaded when no shared texture is available.
    @NotNullByDefault
    record PixelSurface(ExternalPixelFrame frame) implements SceneExternalSurface {}

    /// Shared producer texture imported zero-copy on capable GPU backends.
    @NotNullByDefault
    record SharedSurface(ExternalSharedFrame frame) implements SceneExternalSurface {}

    /// Same-frame offscreen hardware Z-buffered 3D target composited directly inside the 2D UI pass.
    @NotNullByDefault
    record Rendered3d(int width, int height, long revision,
                      External3dProducer producer) implements SceneExternalSurface {
        /// Rejects non-positive dimensions or missing producer callbacks.
        public Rendered3d {
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid 3D surface dimensions");
            Objects.requireNonNull(producer, "producer");
        }
    }
}
