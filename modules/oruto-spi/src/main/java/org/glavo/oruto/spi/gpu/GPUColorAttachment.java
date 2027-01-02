package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Color target configuration for one slot of a {@link GPURenderPassDescriptor}.
@NotNullByDefault
public record GPUColorAttachment(
        GPUTexture texture,
        GPULoadOp loadOp,
        GPUStoreOp storeOp,
        Color clearColor
) {
    /// Validates render-target usage and rejects depth formats.
    public GPUColorAttachment {
        Objects.requireNonNull(texture, "texture");
        Objects.requireNonNull(loadOp, "loadOp");
        Objects.requireNonNull(storeOp, "storeOp");
        Objects.requireNonNull(clearColor, "clearColor");
        if ((texture.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) == 0) {
            throw new IllegalArgumentException("Color attachment texture is missing RENDER_TARGET usage");
        }
        if (texture.format() == GPUTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("Color attachment cannot use DEPTH32_FLOAT format");
        }
    }

    /// Creates a color attachment using {@code loadOp.clearColor()} as the clear color.
    public GPUColorAttachment(GPUTexture texture, GPULoadOp loadOp, GPUStoreOp storeOp) {
        this(texture, loadOp, storeOp, Objects.requireNonNull(loadOp, "loadOp").clearColor());
    }
}
