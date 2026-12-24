package cloud.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Adapter limits and optional rendering features.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuCapabilities(GpuBackendKind backendKind, int maxTextureDimension,
                              boolean supportsDualSourceBlending, boolean supportsLinearRenderTargets,
                              String adapterName) {
    /// Rejects malformed descriptors before driver allocation.
    public GpuCapabilities {
        Objects.requireNonNull(backendKind);
        Objects.requireNonNull(adapterName);
        if (maxTextureDimension <= 0) throw new IllegalArgumentException("Invalid texture limit");
    }
    /// Whether the device accepts a secondary fragment blend source.
    public boolean supportsDualSourceBlend() { return supportsDualSourceBlending; }
}
