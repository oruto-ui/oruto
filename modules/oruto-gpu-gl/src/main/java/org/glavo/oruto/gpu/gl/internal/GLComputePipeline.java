package org.glavo.oruto.gpu.gl.internal;

import java.nio.charset.StandardCharsets;
import org.glavo.oruto.spi.gpu.GPUComputePipeline;
import org.glavo.oruto.spi.gpu.GPUComputePipelineDescriptor;
import org.glavo.oruto.spi.gpu.GPUShaderFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Linked OpenGL 4.3+ compute shader pipeline with pre-resolved UBO, SSBO, image, texture, and sampler slots.
@NotNullByDefault
final class GLComputePipeline implements GPUComputePipeline {
    /// Owning logical device.
    final GLDevice device;
    /// Immutable compute pipeline descriptor.
    private final GPUComputePipelineDescriptor descriptor;
    /// Linked OpenGL compute program handle.
    final int program;
    /// Pre-resolved binding table indexed by group index.
    final GLRenderPipeline.GroupBindings[] groupBindings;
    /// Whether this pipeline has been closed.
    boolean closed;

    /// Compiles or restores the GLSL 430 compute program binary and resolves all bind-group slots.
    GLComputePipeline(GLDevice device, GPUComputePipelineDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        for (var layout : descriptor.bindGroupLayouts()) {
            device.bindGroupLayout(layout);
        }

        byte @Nullable [] payload = descriptor.computeShader().payload(GPUShaderFormat.GLSL_430);
        if (payload == null) {
            throw new IllegalArgumentException(
                    "Compute shader program '" + descriptor.computeShader().label()
                            + "' has no GLSL_430 payload");
        }
        String csSource = new String(payload, StandardCharsets.UTF_8);

        device.ensureCurrent();
        var gl = device.gl;
        var cache = device.pipelines.binaryCache();
        @Nullable String cacheKey = cache.isEnabled() ? cache.computeKey(descriptor.stateCacheKey()) : null;

        int linkedProgram = 0;
        if (cacheKey != null) {
            linkedProgram = device.pipelines.loadProgramBinary(cacheKey);
        }
        if (linkedProgram == 0) {
            linkedProgram = device.pipelines.compileAndLinkCompute(descriptor.label(), csSource, cacheKey);
        }
        this.program = linkedProgram;

        try {
            var resolved = GLRenderPipeline.resolveBindings(gl, linkedProgram, descriptor.bindGroupLayouts(), true);
            this.groupBindings = resolved.groups();
            device.live.add(this);
        } catch (RuntimeException | Error failure) {
            gl.deleteProgram(linkedProgram);
            throw failure;
        }
    }

    /// Returns the immutable descriptor used to create this compute pipeline.
    @Override public GPUComputePipelineDescriptor descriptor() {
        return descriptor;
    }

    /// Deletes the linked OpenGL compute program handle.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.live.remove(this);
        if (!device.isClosed()) {
            device.ensureCurrent();
            device.gl.deleteProgram(program);
        }
    }
}
