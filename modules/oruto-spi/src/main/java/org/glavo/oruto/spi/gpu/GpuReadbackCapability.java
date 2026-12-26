package org.glavo.oruto.spi.gpu;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Optional synchronous texture readback.
@SuppressWarnings("exports")
@NotNullByDefault
public interface GpuReadbackCapability {
    /// Writes top-down rows in the texture's storage format.
    void readback(GpuTexture source, MemorySegment destination, int rowStrideBytes);
}
