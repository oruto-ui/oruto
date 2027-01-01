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
    /// Active render target dimensions used for scissor clamping.
    private int targetWidth, targetHeight;
    /// True when the clamped scissor rectangle is empty so draws can be skipped cleanly.
    private boolean scissorEmpty;
    /// Reused scratch array for zero-allocation scissor clamping.
    private final int[] scissorScratch = new int[4];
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
        GPUCommandValidation.validateViewport(target, vp);
        var c = load.clearColor().toLinearSRGB();
        float a = c.alpha();
        device.commands.op(7).word(id).octet(load.action().ordinal())
                .scalar(c.c0() * a).scalar(c.c1() * a).scalar(c.c2() * a).scalar(a)
                .word(vp.x()).word(vp.y()).word(vp.width()).word(vp.height());
        inPass = true;
        targetWidth = target.width();
        targetHeight = target.height();
        scissorEmpty = vp.width() <= 0 || vp.height() <= 0;
    }

    /// Physical attachment scissor clamped to the active target bounds.
    @Override public void setScissor(int x, int y, int width, int height) {
        require(true);
        if (!GPUCommandValidation.clampScissor(x, y, width, height, targetWidth, targetHeight, scissorScratch)) {
            scissorEmpty = true;
            return;
        }
        scissorEmpty = false;
        device.commands.op(8)
                .word(scissorScratch[0]).word(scissorScratch[1])
                .word(scissorScratch[2]).word(scissorScratch[3]);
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
        if (count == 0 || scissorEmpty) return;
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
        GPUCommandValidation.validateViewport(colorTarget, vp);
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
        targetWidth = colorTarget.width();
        targetHeight = colorTarget.height();
        scissorEmpty = vp.width() <= 0 || vp.height() <= 0;
    }

    /// Clips the active depth-tested pass to a physical rectangle clamped to the target bounds.
    @Override public void set3DScissor(int x, int y, int width, int height) {
        require(true);
        if (!in3dPass) throw new IllegalStateException("No active 3D pass");
        if (!GPUCommandValidation.clampScissor(x, y, width, height, targetWidth, targetHeight, scissorScratch)) {
            scissorEmpty = true;
            return;
        }
        scissorEmpty = false;
        device.commands.op(14)
                .word(scissorScratch[0]).word(scissorScratch[1])
                .word(scissorScratch[2]).word(scissorScratch[3]);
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
        if (indexBuffer != null && (!(indexBuffer instanceof WebGPUBuffer index)
                || index.device != device || index.closed)) {
            throw new IllegalArgumentException("Invalid index buffer");
        }
        @Nullable WebGPUBuffer ib = (WebGPUBuffer) indexBuffer;
        long vBytes = GPUCommandValidation.validate3DMeshBounds(vb, vertexOffsetBytes, vertexCount,
                ib, indexOffsetBytes, indexCount, ub, uniformOffsetBytes);
        if (vBytes == 0 || scissorEmpty) return;
        int texId = texture(albedoTexture);
        device.commands.op(15)
                .octet(pipeline.ordinal()).octet(blendState.ordinal())
                .octet(depthState.testEnabled() ? 1 : 0).octet(depthState.writeEnabled() ? 1 : 0)
                .octet(depthState.compareOp().ordinal())
                .octet(cullMode.ordinal()).octet(topology.ordinal())
                .word(vb.id).word(vertexOffsetBytes).word(vertexCount)
                .word(ib == null ? 0 : ib.id).word(indexOffsetBytes).word(indexCount)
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
