package org.glavo.oruto.spi.output;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import java.util.Objects;

/// Borrowed handle valid until the target closes. A zero stride denotes opaque tiling.
/// Native codes in BGRA8, RGBA8 and RGBA16F order:
/// - DXGI uses typed formats 87, 28 and 10.
/// - IOSurface uses BGRA (0x42475241), RGBA (0x52474241) and RGhA (0x52476841).
/// - DRM uses ARGB8888 (0x34325241), ABGR8888 (0x34324241) and ABGR16161616F (0x48344241).
@SuppressWarnings("exports")
@NotNullByDefault
public record SharedTextureDescriptor(SharedTextureHandleKind kind, long handleValue, int width, int height,
                                      GpuTextureFormat format, int nativeFormatCode, int rowStrideBytes) {
    /// Checks geometry without interpreting a platform-specific handle.
    public SharedTextureDescriptor {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(format);
        if (width <= 0 || height <= 0 || rowStrideBytes < 0) throw new IllegalArgumentException("Invalid export geometry");
    }
}
