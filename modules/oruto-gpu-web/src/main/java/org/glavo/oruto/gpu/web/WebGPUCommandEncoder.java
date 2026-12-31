package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One ordered sequence of browser 2D and hardware Z-buffered 3D render passes.
@NotNullByDefault
final class WebGPUCommandEncoder implements GPUCommandEncoder, GPU3DCapability {
    /// Generation owning every referenced handle.
    private final WebGPUDevice device;
    /// Pass nesting state.
    boolean inPass;
    /// Whether the active pass is a 3D depth pass.
    private boolean in3dPass;
    /// Submission or cancellation permanently ends recording.
    boolean ended;

    /// Exposes the hardware Z-buffer 3D command capability.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GPU3DCapability.class ? type.cast(this) : null;
    }

    /// Begins with no attachment bound.
    WebGPUCommandEncoder(WebGPUDevice device) { this.device = device; }

    /// Rejects invalid transitions before writing a partial command.
    private void require(boolean pass) {
        device.check();
        if (ended || inPass != pass) throw new IllegalStateException("Invalid render pass state");
    }

    /// Zero means unbound when sampling, so the sampled backbuffer uses UINT_MAX.
    private int texture(@Nullable GPUTexture texture) {
        if (texture == null) return 0;
        int id = ((WebGPUTexture) texture).handle(device);
        return id == 0 ? -1 : id;
    }

    /// Clear colors are premultiplied in linear sRGB.
    @Override public void beginRenderPass(GPUTexture target, GPULoadOp load, GPUViewport vp) {
        require(false);
        int id = ((WebGPUTexture) target).handle(device);
        var c = load.clearColor().toLinearSRGB();
        float a = c.alpha();
        device.commands.op(7).word(id).octet(load.action().ordinal())
                .scalar(c.c0() * a).scalar(c.c1() * a).scalar(c.c2() * a).scalar(a)
                .word(vp.x()).word(vp.y()).word(vp.width()).word(vp.height());
        inPass = true;
    }

    /// Physical attachment scissor.
    @Override public void setScissor(int x, int y, int width, int height) {
        require(true);
        device.commands.op(8).word(x).word(y).word(width).word(height);
    }

    /// Uses the same isolated blend and texture sampling flags as the native backends.
    @Override public void drawInstanced(GPUPipelineKind pipeline, GPUBlendState blend, GPUBuffer instances,
            int offset, int count, int stride, @Nullable GPUTexture texture0, GPUFilterMode filter0,
            @Nullable GPUTexture texture1, GPUFilterMode filter1, float u0, float u1, float u2, float u3) {
        require(true);
        if (!(instances instanceof WebGPUBuffer buffer) || buffer.device != device || buffer.closed) {
            throw new IllegalArgumentException("Invalid instance span");
        }
        GPUCommandValidation.validateInstanceSpan(in3dPass, buffer.byteSize(), offset, count, stride);
        if (count == 0) return;
        if (pipeline == GPUPipelineKind.GLYPH_LCD || blend == GPUBlendState.DUAL_SOURCE_LCD)
            throw new UnsupportedOperationException("WebGPU requires grayscale glyphs");
        int advanced = GPUCommandValidation.resolveAdvancedBlend(pipeline, blend);
        blend = GPUCommandValidation.effectiveBlend(pipeline, blend);
        int sampling = GPUCommandValidation.computeSamplingFlags(pipeline, texture0, filter0, u3);
        int source = texture(texture0), auxiliary = texture(texture1);
        device.commands.op(9).octet(pipeline.ordinal()).octet(blend.ordinal()).word(buffer.id).word(offset).word(count)
                .word(source).octet(filter0.ordinal()).word(auxiliary).octet(filter1.ordinal())
                .scalar(u0).scalar(u1).scalar(advanced).scalar(sampling);
    }

    /// Completes the active pass.
    @Override public void endRenderPass() {
        require(true);
        if (in3dPass) throw new IllegalStateException("Expected end3dPass");
        device.commands.op(10);
        inPass = false;
    }

    /// Starts a depth-tested pass with matching color and depth attachments.
    @Override public void begin3DPass(GPUTexture colorTarget, GPUTexture depthTarget, GPULoadOp colorLoadOp,
                                      boolean clearDepth, float clearDepthValue, GPUViewport vp) {
        require(false);
        GPUCommandValidation.validate3DPassAttachments(colorTarget, depthTarget);
        if (vp.x() < 0 || vp.y() < 0 || vp.width() <= 0 || vp.height() <= 0
                || (long) vp.x() + vp.width() > colorTarget.width()
                || (long) vp.y() + vp.height() > colorTarget.height()) {
            throw new IllegalArgumentException("Invalid 3D viewport");
        }
        int colorId = ((WebGPUTexture) colorTarget).handle(device);
        int depthId = ((WebGPUTexture) depthTarget).handle(device);
        var c = colorLoadOp.clearColor().toLinearSRGB();
        float a = c.alpha();
        // Opcodes 13..16 avoid colliding with opcode 12 (session RESET).
        device.commands.op(13).word(colorId).word(depthId).octet(colorLoadOp.action().ordinal())
                .scalar(c.c0() * a).scalar(c.c1() * a).scalar(c.c2() * a).scalar(a)
                .octet(clearDepth ? 1 : 0).scalar(clearDepthValue)
                .word(vp.x()).word(vp.y()).word(vp.width()).word(vp.height());
        inPass = true;
        in3dPass = true;
    }

    /// Clips the active depth-tested pass to a physical rectangle.
    @Override public void set3DScissor(int x, int y, int width, int height) {
        require(true);
        if (!in3dPass) throw new IllegalStateException("No active 3D pass");
        device.commands.op(14).word(x).word(y).word(width).word(height);
    }

    /// Encodes a mesh with optional indices and albedo texture.
    @Override public void drawMesh3D(GPU3DPipelineKind pipeline, GPUBlendState blendState, GPUDepthState depthState,
                                     GPUCullMode cullMode, GPUTopology topology,
                                     GPUBuffer vertexBuffer, int vertexOffsetBytes, int vertexCount,
                                     @Nullable GPUBuffer indexBuffer, int indexOffsetBytes, int indexCount,
                                     GPUBuffer uniformBuffer, int uniformOffsetBytes,
                                     @Nullable GPUTexture albedoTexture, GPUFilterMode filter) {
        require(true);
        if (!in3dPass) throw new IllegalStateException("No active 3D pass");
        if (!(vertexBuffer instanceof WebGPUBuffer vb) || vb.device != device || vb.closed) {
            throw new IllegalArgumentException("Invalid vertex buffer");
        }
        if (!(uniformBuffer instanceof WebGPUBuffer ub) || ub.device != device || ub.closed) {
            throw new IllegalArgumentException("Invalid uniform buffer");
        }
        if (vertexOffsetBytes < 0 || vertexCount < 0 || uniformOffsetBytes < 0
                || uniformOffsetBytes + (long) GPU3DPipelineKind.UNIFORM_SIZE_BYTES > ub.byteSize()) {
            throw new IllegalArgumentException("Buffer offset out of bounds");
        }
        int ibId = 0;
        if (indexBuffer != null) {
            if (!(indexBuffer instanceof WebGPUBuffer ib) || ib.device != device || ib.closed) {
                throw new IllegalArgumentException("Invalid index buffer");
            }
            if (indexCount < 0 || indexOffsetBytes < 0
                    || indexOffsetBytes + (long) indexCount * GPU3DPipelineKind.INDEX_STRIDE_BYTES > ib.byteSize()) {
                throw new IllegalArgumentException("Index span out of bounds");
            }
            if (indexCount == 0) return;
            ibId = ib.id;
        } else {
            if (vertexOffsetBytes + (long) vertexCount * GPU3DPipelineKind.VERTEX_STRIDE_BYTES > vb.byteSize()) {
                throw new IllegalArgumentException("Vertex span out of bounds");
            }
            if (vertexCount == 0) return;
        }
        int texId = texture(albedoTexture);
        device.commands.op(15)
                .octet(pipeline.ordinal()).octet(blendState.ordinal())
                .octet(depthState.testEnabled() ? 1 : 0).octet(depthState.writeEnabled() ? 1 : 0)
                .octet(depthState.compareOp().ordinal())
                .octet(cullMode.ordinal()).octet(topology.ordinal())
                .word(vb.id).word(vertexOffsetBytes).word(vertexCount)
                .word(ibId).word(indexOffsetBytes).word(indexCount)
                .word(ub.id).word(uniformOffsetBytes)
                .word(texId).octet(filter.ordinal());
    }

    /// Finishes the active depth-tested pass.
    @Override public void end3DPass() {
        require(true);
        if (!in3dPass) throw new IllegalStateException("No active 3D pass");
        device.commands.op(16);
        inPass = false;
        in3dPass = false;
    }

    /// Cancels unfinished command streams.
    @Override public void close() {
        ended = true;
        device.cancel(this);
    }
}
