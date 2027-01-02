package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Device-owned programmable compute pipeline handle.
@NotNullByDefault
public interface GPUComputePipeline extends AutoCloseable {
    /// Descriptor used to create this compute pipeline.
    GPUComputePipelineDescriptor descriptor();

    /// Releases this handle.
    @Override
    void close();
}
