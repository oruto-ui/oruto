package org.glavo.oruto.spi.output;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;

/// Device-local sharing service.
@NotNullByDefault
public interface SharedTextureExportCapability {
    /// Whether the current adapter permits export.
    boolean supportsSharedExport();
    /// Platform handle namespace.
    SharedTextureHandleKind handleKind();
    /// Allocates a caller-owned target or throws UnsupportedOperationException.
    SharedRenderTarget createSharedRenderTarget(int width, int height, GPUTextureFormat format, String label);

    /// Validates the common render allocation before performing native work.
    static GPUTextureDescriptor renderDescriptor(int width, int height, GPUTextureFormat format, String label) {
        if (label == null || label.isBlank() || label.indexOf(0) >= 0) throw new IllegalArgumentException("Invalid label");
        var desc = new GPUTextureDescriptor(width, height, format, GPUTextureUsage.RENDER_TARGET.mask()
                | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask() | GPUTextureUsage.COPY_DST.mask(), label);
        if (format == GPUTextureFormat.R8_UNORM || format == GPUTextureFormat.DEPTH32_FLOAT)
            throw new UnsupportedOperationException("Unsupported export format");
        return desc;
    }
}
