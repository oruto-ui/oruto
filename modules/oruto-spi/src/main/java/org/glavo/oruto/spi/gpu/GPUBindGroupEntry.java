package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Concrete resource bound to one slot of a {@link GPUBindGroup}.
@NotNullByDefault
public sealed interface GPUBindGroupEntry
        permits GPUBindGroupEntry.BufferBinding, GPUBindGroupEntry.TextureBinding, GPUBindGroupEntry.SamplerBinding {
    /// Binding slot index within the parent bind group.
    int binding();

    /// Buffer subrange bound to a uniform or storage binding slot.
    @NotNullByDefault
    record BufferBinding(int binding, GPUBuffer buffer, long offsetBytes, long sizeBytes)
            implements GPUBindGroupEntry {
        /// Validates binding slot, buffer bounds, and non-overflowing subrange.
        public BufferBinding {
            Objects.requireNonNull(buffer, "buffer");
            if (binding < 0) {
                throw new IllegalArgumentException("Binding index must be non-negative: " + binding);
            }
            if (offsetBytes < 0) {
                throw new IllegalArgumentException("Buffer binding offsetBytes must be non-negative: " + offsetBytes);
            }
            if (sizeBytes <= 0) {
                throw new IllegalArgumentException("Buffer binding sizeBytes must be positive: " + sizeBytes);
            }
            long bufferSize = buffer.byteSize();
            if (sizeBytes > bufferSize || offsetBytes > bufferSize - sizeBytes) {
                throw new IllegalArgumentException(
                        "Buffer binding range [" + offsetBytes + ", " + offsetBytes + " + " + sizeBytes
                                + ") exceeds buffer byteSize " + bufferSize);
            }
        }
    }

    /// Texture bound to a sampled, depth, or storage texture slot.
    @NotNullByDefault
    record TextureBinding(int binding, GPUTexture texture) implements GPUBindGroupEntry {
        /// Validates binding slot and non-null texture handle.
        public TextureBinding {
            Objects.requireNonNull(texture, "texture");
            if (binding < 0) {
                throw new IllegalArgumentException("Binding index must be non-negative: " + binding);
            }
        }
    }

    /// Sampler bound to a regular or depth-comparison sampler slot.
    @NotNullByDefault
    record SamplerBinding(int binding, GPUSampler sampler) implements GPUBindGroupEntry {
        /// Validates binding slot and non-null sampler handle.
        public SamplerBinding {
            Objects.requireNonNull(sampler, "sampler");
            if (binding < 0) {
                throw new IllegalArgumentException("Binding index must be non-negative: " + binding);
            }
        }
    }
}
