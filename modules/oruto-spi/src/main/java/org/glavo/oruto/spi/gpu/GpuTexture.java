package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.CapabilityProvider;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Device image with top-left origin and queue-ordered uploads.
@SuppressWarnings("exports")
@NotNullByDefault
public interface GpuTexture extends CapabilityProvider, AutoCloseable {
    /// Physical width.
    int width();

    /// Physical height.
    int height();

    /// Texel format.
    GpuTextureFormat format();

    /// Permitted accesses.
    int usageMask();

    /// Copies rows before returning and preserves prior submitted reads.
    void uploadRegion(int x, int y, int width, int height, MemorySegment pixels, int rowStrideBytes);

    /// Releases this handle.
    @Override
    void close();
}
