package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One ordered sequence of browser 2D and hardware Z-buffered 3D render passes.
@NotNullByDefault
final class WebGpuCommandEncoder implements GpuCommandEncoder, Gpu3dCapability {
    /// Generation owning every referenced handle.
    private final WebGpuDevice device;
    /// Pass nesting state.
    boolean inPass;
    /// Whether the active pass is a 3D depth pass.
    private boolean in3dPass;
    /// Submission or cancellation permanently ends recording.
    boolean ended;

    /// Exposes the hardware Z-buffer 3D command capability.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == Gpu3dCapability.class ? type.cast(this) : null;
    }

    /// Begins with no attachment bound.
    WebGpuCommandEncoder(WebGpuDevice device) { this.device = device; }

    /// Rejects invalid transitions before writing a partial command.
    private void require(boolean pass) {
        device.check();
        if (ended || inPass != pass) throw new IllegalStateException("Invalid render pass state");
    }

    /// Zero means unbound when sampling, so the sampled backbuffer uses UINT_MAX.
    private int texture(@Nullable GpuTexture texture) {
        if (texture == null) return 0;
        int id = ((WebGpuTexture) texture).handle(device);
        return id == 0 ? -1 : id;
    }

    /// Clear colors are premultiplied in linear sRGB.
    @Override public void beginRenderPass(GpuTexture target, GpuLoadOp load, GpuViewport vp) {
        require(false);
        int id = ((WebGpuTexture) target).handle(device);
        var c = load.clearColor().toLinearSrgb();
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
    @Override public void drawInstanced(GpuPipelineKind pipeline, GpuBlendState blend, GpuBuffer instances,
            int offset, int count, int stride, @Nullable GpuTexture texture0, GpuFilterMode filter0,
            @Nullable GpuTexture texture1, GpuFilterMode filter1, float u0, float u1, float u2, float u3) {
        require(true);
        if (in3dPass) throw new IllegalStateException("Cannot draw 2D inside a 3D pass");
        if (!(instances instanceof WebGpuBuffer buffer) || buffer.device != device || buffer.closed || stride != 64
                || offset < 0 || count < 0 || offset + (long) count * stride > buffer.byteSize()) {
            throw new IllegalArgumentException("Invalid instance span");
        }
        if (count == 0) return;
        int advanced = switch (blend) {
            case MULTIPLY -> 1;
            case OVERLAY -> 2;
            case DARKEN -> 3;
            case LIGHTEN -> 4;
            default -> 0;
        };
        if (pipeline == GpuPipelineKind.GLYPH_LCD || blend == GpuBlendState.DUAL_SOURCE_LCD)
            throw new UnsupportedOperationException("WebGPU requires grayscale glyphs");
        if (advanced != 0 && pipeline != GpuPipelineKind.LAYER_COMPOSITE && pipeline != GpuPipelineKind.TRIANGLE_MESH) {
            throw new UnsupportedOperationException("Advanced blending requires an isolated layer");
        }
        if ((pipeline == GpuPipelineKind.LAYER_COMPOSITE || pipeline == GpuPipelineKind.TRIANGLE_MESH)
                && blend == GpuBlendState.CLEAR) {
            advanced = -1;
            blend = GpuBlendState.DST_OUT;
        }
        int sampling = filter0 == GpuFilterMode.LINEAR ? 1 : 0;
        if (pipeline == GpuPipelineKind.TRIANGLE_MESH && texture0 != null) sampling |= 4 | ((int)u3 & 8);
        if (texture0 != null) {
            if (texture0.format() == GpuTextureFormat.RGBA16_FLOAT
                    || texture0.format() == GpuTextureFormat.RGB10A2_UNORM
                    || (texture0.usageMask() & GpuTextureUsage.RENDER_TARGET.mask()) != 0) sampling += 2;
            if (pipeline == GpuPipelineKind.GLYPH_QUAD && texture0.format() == GpuTextureFormat.R8_UNORM) sampling += 4;
        }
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
    @Override public void begin3dPass(GpuTexture colorTarget, GpuTexture depthTarget, GpuLoadOp colorLoadOp,
                                      boolean clearDepth, float clearDepthValue, GpuViewport vp) {
        require(false);
        if (depthTarget.format() != GpuTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("Depth attachment must be DEPTH32_FLOAT");
        }
        if ((colorTarget.usageMask() & GpuTextureUsage.RENDER_TARGET.mask()) == 0
                || (depthTarget.usageMask() & GpuTextureUsage.DEPTH_ATTACHMENT.mask()) == 0) {
            throw new IllegalArgumentException("Attachments missing RENDER_TARGET or DEPTH_ATTACHMENT usage");
        }
        if (colorTarget.width() != depthTarget.width() || colorTarget.height() != depthTarget.height()) {
            throw new IllegalArgumentException("Color and depth attachment dimensions must match");
        }
        if (vp.x() < 0 || vp.y() < 0 || vp.width() <= 0 || vp.height() <= 0
                || (long) vp.x() + vp.width() > colorTarget.width()
                || (long) vp.y() + vp.height() > colorTarget.height()) {
            throw new IllegalArgumentException("Invalid 3D viewport");
        }
        int colorId = ((WebGpuTexture) colorTarget).handle(device);
        int depthId = ((WebGpuTexture) depthTarget).handle(device);
        var c = colorLoadOp.clearColor().toLinearSrgb();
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
    @Override public void set3dScissor(int x, int y, int width, int height) {
        require(true);
        if (!in3dPass) throw new IllegalStateException("No active 3D pass");
        device.commands.op(14).word(x).word(y).word(width).word(height);
    }

    /// Encodes a mesh with optional indices and albedo texture.
    @Override public void drawMesh3d(Gpu3dPipelineKind pipeline, GpuBlendState blendState, GpuDepthState depthState,
                                     GpuCullMode cullMode, GpuTopology topology,
                                     GpuBuffer vertexBuffer, int vertexOffsetBytes, int vertexCount,
                                     @Nullable GpuBuffer indexBuffer, int indexOffsetBytes, int indexCount,
                                     GpuBuffer uniformBuffer, int uniformOffsetBytes,
                                     @Nullable GpuTexture albedoTexture, GpuFilterMode filter) {
        require(true);
        if (!in3dPass) throw new IllegalStateException("No active 3D pass");
        if (!(vertexBuffer instanceof WebGpuBuffer vb) || vb.device != device || vb.closed) {
            throw new IllegalArgumentException("Invalid vertex buffer");
        }
        if (!(uniformBuffer instanceof WebGpuBuffer ub) || ub.device != device || ub.closed) {
            throw new IllegalArgumentException("Invalid uniform buffer");
        }
        if (vertexOffsetBytes < 0 || vertexCount < 0 || uniformOffsetBytes < 0
                || uniformOffsetBytes + (long) Gpu3dPipelineKind.UNIFORM_SIZE_BYTES > ub.byteSize()) {
            throw new IllegalArgumentException("Buffer offset out of bounds");
        }
        int ibId = 0;
        if (indexBuffer != null) {
            if (!(indexBuffer instanceof WebGpuBuffer ib) || ib.device != device || ib.closed) {
                throw new IllegalArgumentException("Invalid index buffer");
            }
            if (indexCount < 0 || indexOffsetBytes < 0
                    || indexOffsetBytes + (long) indexCount * Gpu3dPipelineKind.INDEX_STRIDE_BYTES > ib.byteSize()) {
                throw new IllegalArgumentException("Index span out of bounds");
            }
            if (indexCount == 0) return;
            ibId = ib.id;
        } else {
            if (vertexOffsetBytes + (long) vertexCount * Gpu3dPipelineKind.VERTEX_STRIDE_BYTES > vb.byteSize()) {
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
    @Override public void end3dPass() {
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
