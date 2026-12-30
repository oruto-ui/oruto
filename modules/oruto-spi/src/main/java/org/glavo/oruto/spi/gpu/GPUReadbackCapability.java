package org.glavo.oruto.spi.gpu;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Optional synchronous texture readback.
@NotNullByDefault
public interface GPUReadbackCapability {
    /// Writes top-down rows in the texture's storage format.
    void readback(GPUTexture source, MemorySegment destination, int rowStrideBytes);
}
