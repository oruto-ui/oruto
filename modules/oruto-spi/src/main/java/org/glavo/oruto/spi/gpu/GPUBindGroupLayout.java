package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Device-owned descriptor-set / bind-group layout handle.
@NotNullByDefault
public interface GPUBindGroupLayout extends AutoCloseable {
    /// Descriptor used to create this layout.
    GPUBindGroupLayoutDescriptor descriptor();

    /// Releases this handle.
    @Override
    void close();
}
