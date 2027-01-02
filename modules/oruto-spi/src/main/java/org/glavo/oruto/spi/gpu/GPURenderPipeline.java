package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Device-owned programmable graphics pipeline handle.
@NotNullByDefault
public interface GPURenderPipeline extends AutoCloseable {
    /// Descriptor used to create this pipeline.
    GPURenderPipelineDescriptor descriptor();

    /// Releases this handle.
    @Override
    void close();
}
