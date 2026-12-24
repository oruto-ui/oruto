package cloud.oruto.render.gpu;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.external.*;

/// Alternative upload and zero-copy paths.
@NotNullByDefault
@SuppressWarnings("exports")
public sealed interface GpuExternalSurface {
    /// Immutable pixel snapshot.
    @NotNullByDefault record PixelSurface(ExternalPixelFrame frame) implements GpuExternalSurface {}
    /// Shared producer texture.
    @NotNullByDefault record SharedSurface(ExternalSharedFrame frame) implements GpuExternalSurface {}
}
