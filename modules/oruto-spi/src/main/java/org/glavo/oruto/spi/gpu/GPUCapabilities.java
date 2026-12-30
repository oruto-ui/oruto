package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Adapter limits and optional rendering features.
@NotNullByDefault
public record GPUCapabilities(GPUBackendKind backendKind, int maxTextureDimension,
                              boolean supportsDualSourceBlending, boolean supportsLinearRenderTargets,
                              String adapterName, boolean supports3DDepthPass) {
    /// Rejects malformed descriptors before driver allocation.
    public GPUCapabilities {
        Objects.requireNonNull(backendKind);
        Objects.requireNonNull(adapterName);
        if (maxTextureDimension <= 0) throw new IllegalArgumentException("Invalid texture limit");
    }

    /// Backwards-compatible constructor defaulting {@code supports3DDepthPass} to {@code false}.
    public GPUCapabilities(GPUBackendKind backendKind, int maxTextureDimension,
                           boolean supportsDualSourceBlending, boolean supportsLinearRenderTargets,
                           String adapterName) {
        this(backendKind, maxTextureDimension, supportsDualSourceBlending, supportsLinearRenderTargets,
                adapterName, false);
    }
}
