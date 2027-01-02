package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Adapter limits and optional rendering features.
@NotNullByDefault
public record GPUCapabilities(
        GPUBackendKind backendKind,
        int maxTextureDimension,
        boolean supportsDualSourceBlending,
        boolean supportsLinearRenderTargets,
        String adapterName,
        boolean supports3DDepthPass,
        boolean supportsProgrammablePipelines,
        boolean supportsCompute,
        boolean supportsStorageBuffers,
        int minUniformBufferOffsetAlignment,
        int maxColorAttachments,
        int maxBindGroups
) {
    /// Rejects malformed descriptors before driver allocation.
    public GPUCapabilities {
        Objects.requireNonNull(backendKind);
        Objects.requireNonNull(adapterName);
        if (maxTextureDimension <= 0) {
            throw new IllegalArgumentException("Invalid texture limit");
        }
        if (minUniformBufferOffsetAlignment <= 0
                || (minUniformBufferOffsetAlignment & (minUniformBufferOffsetAlignment - 1)) != 0) {
            throw new IllegalArgumentException(
                    "minUniformBufferOffsetAlignment must be a positive power of two: "
                            + minUniformBufferOffsetAlignment);
        }
        if (maxColorAttachments < 1) {
            throw new IllegalArgumentException("maxColorAttachments must be at least 1: " + maxColorAttachments);
        }
        if (maxBindGroups < 1) {
            throw new IllegalArgumentException("maxBindGroups must be at least 1: " + maxBindGroups);
        }
    }

    /// Backward-compatible constructor defaulting programmable pipeline limits to conservative baselines.
    public GPUCapabilities(
            GPUBackendKind backendKind,
            int maxTextureDimension,
            boolean supportsDualSourceBlending,
            boolean supportsLinearRenderTargets,
            String adapterName,
            boolean supports3DDepthPass
    ) {
        this(
                backendKind,
                maxTextureDimension,
                supportsDualSourceBlending,
                supportsLinearRenderTargets,
                adapterName,
                supports3DDepthPass,
                false,
                false,
                false,
                256,
                1,
                4
        );
    }
}
