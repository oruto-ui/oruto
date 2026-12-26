package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.CapabilityProvider;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Device buffer with queue-ordered uploads.
@SuppressWarnings("exports")
@NotNullByDefault
public interface GpuBuffer extends CapabilityProvider, AutoCloseable {
    /// Allocation length in bytes.
    long byteSize();

    /// Permitted bindings.
    int usageMask();

    /// Consumes the source range before returning and preserves prior submitted reads.
    void upload(MemorySegment source, long srcOffset, long dstOffset, long lengthBytes);

    /// Releases this handle.
    @Override
    void close();
}
