package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.GPUBindGroup;
import org.glavo.oruto.spi.gpu.GPUBindGroupDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupEntry;
import org.jetbrains.annotations.NotNullByDefault;

/// Remote browser bind-group handle populated with validated buffer, texture, and sampler bindings.
@NotNullByDefault
final class WebGPUBindGroup implements GPUBindGroup {
    /// Entry discriminator for buffer bindings in opcode 22.
    static final int KIND_BUFFER = 0;
    /// Entry discriminator for texture bindings in opcode 22.
    static final int KIND_TEXTURE = 1;
    /// Entry discriminator for sampler bindings in opcode 22.
    static final int KIND_SAMPLER = 2;

    /// Owner device generation.
    final WebGPUDevice device;
    /// Browser bind-group handle identifier.
    final int id;
    /// Immutable bind-group descriptor.
    private final GPUBindGroupDescriptor descriptor;
    /// Whether this handle has already been retired.
    private boolean closed;

    /// Validates all referenced handles and emits opcode 22 (`createBindGroup`).
    WebGPUBindGroup(WebGPUDevice device, int id, int layoutId, GPUBindGroupDescriptor descriptor) {
        this.device = device;
        this.id = id;
        this.descriptor = descriptor;
        var entries = descriptor.entries();
        var commands = device.commands.op(22).word(id).word(layoutId).word(entries.size());
        for (var entry : entries) {
            commands.word(entry.binding());
            switch (entry) {
                case GPUBindGroupEntry.BufferBinding bufferBinding -> {
                    var buffer = (WebGPUBuffer) bufferBinding.buffer();
                    commands.octet(KIND_BUFFER)
                            .word(buffer.id)
                            .wide(bufferBinding.offsetBytes())
                            .wide(bufferBinding.sizeBytes());
                }
                case GPUBindGroupEntry.TextureBinding textureBinding -> {
                    int textureId = ((WebGPUTexture) textureBinding.texture()).handle(device);
                    commands.octet(KIND_TEXTURE).word(textureId == 0 ? -1 : textureId);
                }
                case GPUBindGroupEntry.SamplerBinding samplerBinding -> {
                    int samplerId = ((WebGPUSampler) samplerBinding.sampler()).handle(device);
                    commands.octet(KIND_SAMPLER).word(samplerId);
                }
            }
        }
    }

    /// Descriptor used to create this bind group.
    @Override
    public GPUBindGroupDescriptor descriptor() {
        return descriptor;
    }

    /// Validates ownership and liveness before returning the wire handle identifier.
    int handle(WebGPUDevice owner) {
        if (closed || device != owner) {
            throw new IllegalArgumentException("Invalid bind group");
        }
        return id;
    }

    /// Idempotently emits opcode 23 (`closeBindGroup`) while the owning device remains live.
    @Override
    public void close() {
        if (!closed && !device.isLost()) {
            device.commands.op(23).word(id);
        }
        closed = true;
    }
}
