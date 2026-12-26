package org.glavo.oruto.spi.external;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;

/// Owns the sampled view, leaving the original producer handle untouched.
@NotNullByDefault
@SuppressWarnings("exports")
public interface ImportedTexture extends AutoCloseable {
    /// Sampleable device texture.
    GpuTexture texture();
    /// Borrowed source identity.
    SharedTextureDescriptor descriptor();
    /// Releases the imported view once.
    @Override void close();

    /// Adapts a texture whose close method owns all import references.
    static ImportedTexture of(SharedTextureDescriptor source, GpuTexture view) {
        return new ImportedTexture() {
            /// Imported device resource.
            @Override public GpuTexture texture() { return view; }
            /// Original descriptor.
            @Override public SharedTextureDescriptor descriptor() { return source; }
            /// Closes the device resource.
            @Override public void close() { view.close(); }
        };
    }
}
