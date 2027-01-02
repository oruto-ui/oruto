package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Device-owned descriptor-set / bind-group instance.
@NotNullByDefault
public interface GPUBindGroup extends AutoCloseable {
    /// Descriptor used to create this bind group.
    GPUBindGroupDescriptor descriptor();

    /// Releases this handle.
    @Override
    void close();
}
