package org.glavo.oruto.spi.output;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;

/// Device-local sharing service.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SharedTextureExportCapability {
    /// Whether the current adapter permits export.
    boolean supportsSharedExport();
    /// Platform handle namespace.
    SharedTextureHandleKind handleKind();
    /// Allocates a caller-owned target or throws UnsupportedOperationException.
    SharedRenderTarget createSharedRenderTarget(int width, int height, GpuTextureFormat format, String label);

    /// Validates the common render allocation before performing native work.
    static GpuTextureDescriptor renderDescriptor(int width, int height, GpuTextureFormat format, String label) {
        if (label == null || label.isBlank() || label.indexOf(0) >= 0) throw new IllegalArgumentException("Invalid label");
        var desc = new GpuTextureDescriptor(width, height, format, GpuTextureUsage.RENDER_TARGET.mask()
                | GpuTextureUsage.SAMPLED.mask() | GpuTextureUsage.COPY_SRC.mask() | GpuTextureUsage.COPY_DST.mask(), label);
        if (format == GpuTextureFormat.R8_UNORM || format == GpuTextureFormat.DEPTH32_FLOAT)
            throw new UnsupportedOperationException("Unsupported export format");
        return desc;
    }
}
