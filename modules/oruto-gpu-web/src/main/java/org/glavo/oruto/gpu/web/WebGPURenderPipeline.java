package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.GPURenderPipeline;
import org.glavo.oruto.spi.gpu.GPURenderPipelineDescriptor;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Remote browser programmable graphics pipeline compiled from WGSL (WebGPU) or ESSL 3.00 (WebGL2) payloads.
@NotNullByDefault
final class WebGPURenderPipeline implements GPURenderPipeline {
    /// Owner device generation.
    final WebGPUDevice device;
    /// Browser pipeline handle identifier.
    final int id;
    /// Immutable pipeline descriptor.
    private final GPURenderPipelineDescriptor descriptor;
    /// Whether this handle has already been retired.
    private boolean closed;

    /// Emits opcode 24 (`createRenderPipeline`) using already-validated shader payloads and layout IDs.
    WebGPURenderPipeline(
            WebGPUDevice device,
            int id,
            GPURenderPipelineDescriptor descriptor,
            byte[] vertexPayload,
            byte @Nullable [] fragmentPayload,
            int[] bindGroupLayoutIds
    ) {
        this.device = device;
        this.id = id;
        this.descriptor = descriptor;
        var commands = device.commands.op(24)
                .word(id)
                .utf8(descriptor.stateCacheKey())
                .utf8(descriptor.vertexShader().entryPoint())
                .payload(vertexPayload);

        var fragmentShader = descriptor.fragmentShader();
        if (fragmentShader != null && fragmentPayload != null) {
            commands.octet(1)
                    .utf8(fragmentShader.entryPoint())
                    .payload(fragmentPayload);
        } else {
            commands.octet(0);
        }

        var vertexLayouts = descriptor.vertexLayouts();
        commands.word(vertexLayouts.size());
        for (var layout : vertexLayouts) {
            var attributes = layout.attributes();
            commands.word(layout.strideBytes())
                    .octet(layout.stepMode().ordinal())
                    .word(attributes.size());
            for (var attr : attributes) {
                commands.word(attr.location())
                        .word(attr.offsetBytes())
                        .octet(attr.format().ordinal())
                        .utf8(attr.semanticName())
                        .word(attr.semanticIndex());
            }
        }

        commands.word(bindGroupLayoutIds.length);
        for (int layoutId : bindGroupLayoutIds) {
            commands.word(layoutId);
        }

        var depthState = descriptor.depthState();
        commands.octet(descriptor.topology().ordinal())
                .octet(descriptor.cullMode().ordinal())
                .octet(depthState.testEnabled() ? 1 : 0)
                .octet(depthState.writeEnabled() ? 1 : 0)
                .octet(depthState.compareOp().ordinal());

        var colorFormats = descriptor.colorFormats();
        commands.word(colorFormats.size());
        for (var format : colorFormats) {
            commands.octet(format.ordinal());
        }

        var depthFormat = descriptor.depthFormat();
        commands.octet(depthFormat == null ? -1 : depthFormat.ordinal())
                .octet(descriptor.blendState().ordinal());
    }

    /// Descriptor used to create this pipeline.
    @Override
    public GPURenderPipelineDescriptor descriptor() {
        return descriptor;
    }

    /// Validates ownership and liveness before returning the wire handle identifier.
    int handle(WebGPUDevice owner) {
        if (closed || device != owner) {
            throw new IllegalArgumentException("Invalid render pipeline");
        }
        return id;
    }

    /// Idempotently emits opcode 25 (`closeRenderPipeline`) while the owning device remains live.
    @Override
    public void close() {
        if (!closed && !device.isLost()) {
            device.commands.op(25).word(id);
        }
        closed = true;
    }
}
