package org.glavo.oruto.spi.external;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable planar YUV frame descriptor with an optional lazy RGBA fallback supplier.
///
/// @param revision monotonic publication revision
/// @param buffer planar YUV (`NV12` or `P010`) memory planes and color metadata
/// @param pixelFallback optional lazy supplier producing an RGBA fallback frame when no YUV hardware plane is assigned
@NotNullByDefault
public record ExternalPlanarYUVFrame(
        long revision,
        PlaneBufferHandle.PlanarYUVBuffer buffer,
        @Nullable Supplier<@Nullable ExternalPixelFrame> pixelFallback
) {
    /// Rejects non-positive revisions or missing planar buffer descriptors.
    public ExternalPlanarYUVFrame {
        if (revision <= 0L) {
            throw new IllegalArgumentException("Planar YUV revision must be positive");
        }
        Objects.requireNonNull(buffer, "buffer");
    }
}
