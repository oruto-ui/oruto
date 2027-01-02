package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutDescriptor;
import org.jetbrains.annotations.NotNullByDefault;

/// Remote browser bind-group layout handle describing binding slots, visibility masks, and resource types.
@NotNullByDefault
final class WebGPUBindGroupLayout implements GPUBindGroupLayout {
    /// Owner device generation.
    final WebGPUDevice device;
    /// Browser layout handle identifier.
    final int id;
    /// Immutable layout descriptor.
    private final GPUBindGroupLayoutDescriptor descriptor;
    /// Whether this handle has already been retired.
    private boolean closed;

    /// Emits opcode 20 (`createBindGroupLayout`) immediately upon creation.
    WebGPUBindGroupLayout(WebGPUDevice device, int id, GPUBindGroupLayoutDescriptor descriptor) {
        this.device = device;
        this.id = id;
        this.descriptor = descriptor;
        var entries = descriptor.entries();
        var commands = device.commands.op(20).word(id).word(entries.size());
        for (var entry : entries) {
            commands.word(entry.binding())
                    .word(entry.stageMask())
                    .octet(entry.type().ordinal())
                    .utf8(entry.name());
        }
    }

    /// Descriptor used to create this layout.
    @Override
    public GPUBindGroupLayoutDescriptor descriptor() {
        return descriptor;
    }

    /// Validates ownership and liveness before returning the wire handle identifier.
    int handle(WebGPUDevice owner) {
        if (closed || device != owner) {
            throw new IllegalArgumentException("Invalid bind group layout");
        }
        return id;
    }

    /// Idempotently emits opcode 21 (`closeBindGroupLayout`) while the owning device remains live.
    @Override
    public void close() {
        if (!closed && !device.isLost()) {
            device.commands.op(21).word(id);
        }
        closed = true;
    }
}
