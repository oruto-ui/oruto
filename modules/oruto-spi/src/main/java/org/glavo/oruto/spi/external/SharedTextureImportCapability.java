package org.glavo.oruto.spi.external;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;

/// Optional GPU interop without a CPU readback.
@NotNullByDefault
@SuppressWarnings("exports")
public interface SharedTextureImportCapability {
    /// Whether imports are currently available.
    boolean supportsSharedImport();
    /// Native sharing protocol.
    SharedTextureHandleKind handleKind();
    /// Imports a borrowed descriptor.
    ImportedTexture importSharedTexture(SharedTextureDescriptor descriptor);
    /// Rejects mismatched handles before touching a native resource.
    default void validateImport(SharedTextureDescriptor descriptor) {
        if (!supportsSharedImport() || descriptor.kind() != handleKind()
                || descriptor.format() == GpuTextureFormat.R8_UNORM
                || descriptor.format() == GpuTextureFormat.DEPTH32_FLOAT)
            throw new UnsupportedOperationException("Unsupported shared texture");
    }
}
