package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Depth attachment configuration for a {@link GPURenderPassDescriptor}.
@NotNullByDefault
public record GPUDepthAttachment(
        GPUTexture texture,
        GPULoadOp loadOp,
        GPUStoreOp storeOp,
        float clearDepth
) {
    /// Validates {@link GPUTextureFormat#DEPTH32_FLOAT}, depth-attachment usage, and clear depth in {@code [0, 1]}.
    public GPUDepthAttachment {
        Objects.requireNonNull(texture, "texture");
        Objects.requireNonNull(loadOp, "loadOp");
        Objects.requireNonNull(storeOp, "storeOp");
        if (texture.format() != GPUTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("Depth attachment must use DEPTH32_FLOAT format, got "
                    + texture.format());
        }
        if ((texture.usageMask() & GPUTextureUsage.DEPTH_ATTACHMENT.mask()) == 0) {
            throw new IllegalArgumentException("Depth attachment texture is missing DEPTH_ATTACHMENT usage");
        }
        if (!Float.isFinite(clearDepth) || clearDepth < 0.0f || clearDepth > 1.0f) {
            throw new IllegalArgumentException("clearDepth must be finite and within [0, 1]: " + clearDepth);
        }
    }
}
