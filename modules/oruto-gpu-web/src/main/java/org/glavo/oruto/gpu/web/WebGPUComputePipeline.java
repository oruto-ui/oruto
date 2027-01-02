package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.GPUComputePipeline;
import org.glavo.oruto.spi.gpu.GPUComputePipelineDescriptor;
import org.jetbrains.annotations.NotNullByDefault;

/// Remote browser programmable compute pipeline compiled from a WGSL payload (WebGPU backend only).
@NotNullByDefault
final class WebGPUComputePipeline implements GPUComputePipeline {
    /// Owner device generation.
    final WebGPUDevice device;
    /// Browser compute pipeline handle identifier.
    final int id;
    /// Immutable pipeline descriptor.
    private final GPUComputePipelineDescriptor descriptor;
    /// Whether this handle has already been retired.
    private boolean closed;

    /// Emits opcode 34 (`createComputePipeline`) using already-validated WGSL payload and layout IDs.
    WebGPUComputePipeline(
            WebGPUDevice device,
            int id,
            GPUComputePipelineDescriptor descriptor,
            byte[] wgslPayload,
            int[] bindGroupLayoutIds
    ) {
        this.device = device;
        this.id = id;
        this.descriptor = descriptor;
        var commands = device.commands.op(34)
                .word(id)
                .utf8(descriptor.stateCacheKey())
                .utf8(descriptor.computeShader().entryPoint())
                .payload(wgslPayload)
                .word(bindGroupLayoutIds.length);
        for (int layoutId : bindGroupLayoutIds) {
            commands.word(layoutId);
        }
    }

    /// Descriptor used to create this compute pipeline.
    @Override
    public GPUComputePipelineDescriptor descriptor() {
        return descriptor;
    }

    /// Validates ownership and liveness before returning the wire handle identifier.
    int handle(WebGPUDevice owner) {
        if (closed || device != owner) {
            throw new IllegalArgumentException("Invalid compute pipeline");
        }
        return id;
    }

    /// Idempotently emits opcode 35 (`closeComputePipeline`) while the owning device remains live.
    @Override
    public void close() {
        if (!closed && !device.isLost()) {
            device.commands.op(35).word(id);
        }
        closed = true;
    }
}
