package cloud.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Adapter limits and optional rendering features.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuCapabilities(GpuBackendKind backendKind, int maxTextureDimension,
                              boolean supportsDualSourceBlending, boolean supportsLinearRenderTargets,
                              String adapterName, boolean supports3dDepthPass) {
    /// Rejects malformed descriptors before driver allocation.
    public GpuCapabilities {
        Objects.requireNonNull(backendKind);
        Objects.requireNonNull(adapterName);
        if (maxTextureDimension <= 0) throw new IllegalArgumentException("Invalid texture limit");
    }

    /// Backwards-compatible constructor defaulting {@code supports3dDepthPass} to {@code false}.
    public GpuCapabilities(GpuBackendKind backendKind, int maxTextureDimension,
                           boolean supportsDualSourceBlending, boolean supportsLinearRenderTargets,
                           String adapterName) {
        this(backendKind, maxTextureDimension, supportsDualSourceBlending, supportsLinearRenderTargets,
                adapterName, false);
    }

    /// Whether the device accepts a secondary fragment blend source.
    public boolean supportsDualSourceBlend() { return supportsDualSourceBlending; }
}
