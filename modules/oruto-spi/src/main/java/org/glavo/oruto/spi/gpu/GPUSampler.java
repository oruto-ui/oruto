package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Device-owned texture sampler state handle.
@NotNullByDefault
public interface GPUSampler extends AutoCloseable {
    /// Descriptor used to create this sampler.
    GPUSamplerDescriptor descriptor();

    /// Releases this handle.
    @Override
    void close();
}
