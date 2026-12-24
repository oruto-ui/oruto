package cloud.oruto.platform.web;

import cloud.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One ordered sequence of browser render passes.
@NotNullByDefault
final class WebGpuCommandEncoder implements GpuCommandEncoder {
    /// Generation owning every referenced handle.
    private final WebGpuDevice device;
    /// Pass nesting state.
    boolean inPass;
    /// Submission or cancellation permanently ends recording.
    boolean ended;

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
        device.commands.op(10);
        inPass = false;
    }

    /// Cancels unfinished command streams.
    @Override public void close() {
        ended = true;
        device.cancel(this);
    }
}
