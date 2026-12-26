package org.glavo.oruto.spi.output;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.GpuTexture;

/// Owns a renderable texture and its externally visible storage.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SharedRenderTarget extends AutoCloseable {
    /// Borrowed render target with sampling support.
    GpuTexture texture();
    /// Identifies the exported storage.
    SharedTextureDescriptor descriptor();
    /// Publishes GPU writes without reading pixels into Java.
    void flushForExport();
    /// Releases both allocations once.
    @Override void close();
}
