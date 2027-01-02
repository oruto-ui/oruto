package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Filtering, addressing, comparison, and anisotropy settings for a {@link GPUSampler}.
@NotNullByDefault
public record GPUSamplerDescriptor(
        GPUFilterMode minFilter,
        GPUFilterMode magFilter,
        GPUFilterMode mipFilter,
        GPUAddressMode addressU,
        GPUAddressMode addressV,
        GPUAddressMode addressW,
        @Nullable GPUCompareOp compareOp,
        float maxAnisotropy
) {
    /// Bilinear filtering clamped to edges without depth comparison.
    public static final GPUSamplerDescriptor LINEAR_CLAMP = new GPUSamplerDescriptor(
            GPUFilterMode.LINEAR, GPUFilterMode.LINEAR, GPUFilterMode.LINEAR,
            GPUAddressMode.CLAMP_TO_EDGE, GPUAddressMode.CLAMP_TO_EDGE, GPUAddressMode.CLAMP_TO_EDGE,
            null, 1.0f);

    /// Nearest-neighbor filtering clamped to edges without depth comparison.
    public static final GPUSamplerDescriptor NEAREST_CLAMP = new GPUSamplerDescriptor(
            GPUFilterMode.NEAREST, GPUFilterMode.NEAREST, GPUFilterMode.NEAREST,
            GPUAddressMode.CLAMP_TO_EDGE, GPUAddressMode.CLAMP_TO_EDGE, GPUAddressMode.CLAMP_TO_EDGE,
            null, 1.0f);

    /// Bilinear filtering repeating on all axes without depth comparison.
    public static final GPUSamplerDescriptor LINEAR_REPEAT = new GPUSamplerDescriptor(
            GPUFilterMode.LINEAR, GPUFilterMode.LINEAR, GPUFilterMode.LINEAR,
            GPUAddressMode.REPEAT, GPUAddressMode.REPEAT, GPUAddressMode.REPEAT,
            null, 1.0f);

    /// Hardware PCF shadow comparison sampler using linear min/mag filtering and {@link GPUCompareOp#LESS_EQUAL}.
    public static final GPUSamplerDescriptor SHADOW_PCF = new GPUSamplerDescriptor(
            GPUFilterMode.LINEAR, GPUFilterMode.LINEAR, GPUFilterMode.NEAREST,
            GPUAddressMode.CLAMP_TO_EDGE, GPUAddressMode.CLAMP_TO_EDGE, GPUAddressMode.CLAMP_TO_EDGE,
            GPUCompareOp.LESS_EQUAL, 1.0f);

    /// Validates non-null filter/address modes and finite anisotropy {@code >= 1.0f}.
    public GPUSamplerDescriptor {
        Objects.requireNonNull(minFilter, "minFilter");
        Objects.requireNonNull(magFilter, "magFilter");
        Objects.requireNonNull(mipFilter, "mipFilter");
        Objects.requireNonNull(addressU, "addressU");
        Objects.requireNonNull(addressV, "addressV");
        Objects.requireNonNull(addressW, "addressW");
        if (!Float.isFinite(maxAnisotropy) || maxAnisotropy < 1.0f) {
            throw new IllegalArgumentException(
                    "maxAnisotropy must be finite and at least 1.0f: " + maxAnisotropy);
        }
    }
}
