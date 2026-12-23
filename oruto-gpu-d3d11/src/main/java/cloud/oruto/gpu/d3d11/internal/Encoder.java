package cloud.oruto.gpu.d3d11.internal;

import cloud.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static cloud.oruto.gpu.d3d11.internal.Call.*;
import static cloud.oruto.gpu.d3d11.internal.Com.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Immediate-context encoder. The device permits only one active frame.
@SuppressWarnings("exports")
@NotNullByDefault
final class Encoder implements GpuCommandEncoder {
    /// Owner and immutable pipeline objects.
    private final D3D11Device device;
    /// Borrowed native context.
    private final MemorySegment ctx;
    /// Reusable call scratch space.
    private final Arena frame = Arena.ofConfined();
    /// Render pass target.
    private @Nullable D3D11Texture target;
    /// Current pixel viewport.
    private @Nullable GpuViewport viewport;
    /// Closed or submitted state.
    private boolean closed, sealed;

    /// Reserves the immediate context.
    Encoder(D3D11Device device) {
        this.device = device;
        ctx = device.context();
    }

    /// Binds the active render target.
    private void bind() {
        OMSetRenderTargets.run(ctx, 1, pointers(frame, target.attachment()), NULL);
    }

    /// Detaches read views before a texture changes role.
    private void unbindTextures() {
        PSSetShaderResources.run(ctx, 0, 3, pointers(frame, NULL, NULL, NULL));
    }

    /// Binds the viewport, attachment and immutable raster state.
    @Override public void beginRenderPass(GpuTexture destination, GpuLoadOp load, GpuViewport vp) {
        if (closed || sealed || target != null) throw new IllegalStateException("Invalid pass start");
        target = device.texture(destination);
        viewport = vp;
        bind();
        var states = device.pipelines;
        RSSetState.run(ctx, states.raster);
        RSSetViewports.run(ctx, 1, frame.allocateFrom(JAVA_FLOAT, vp.x(), vp.y(), vp.width(), vp.height(), 0, 1));
        setScissor(vp.x(), vp.y(), vp.width(), vp.height());
        IASetInputLayout.run(ctx, states.layout);
        IASetPrimitiveTopology.run(ctx, 5);
        var constants = pointers(frame, states.uniforms);
        VSSetConstantBuffers.run(ctx, 0, 1, constants);
        PSSetConstantBuffers.run(ctx, 0, 1, constants);
        if (load.action() == GpuLoadAction.CLEAR) {
            var c = load.clearColor().toLinearSrgb();
            float a = c.alpha();
            ClearRenderTargetView.run(ctx, target.attachment(),
                    frame.allocateFrom(JAVA_FLOAT, c.c0() * a, c.c1() * a, c.c2() * a, a));
        }
    }

    /// Sets the physical half-open scissor.
    @Override public void setScissor(int x, int y, int width, int height) {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        RSSetScissorRects.run(ctx, 1, ints(frame, x, y, Math.addExact(x, width), Math.addExact(y, height)));
    }

    /// Takes a shader-readable snapshot for destination-dependent operators or flip buffers.
    private D3D11Texture snapshot(D3D11Texture texture) {
        var copy = new D3D11Texture(device, new GpuTextureDescriptor(texture.width(), texture.height(), texture.format(),
                GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.SAMPLED.mask(), "Backdrop"), null);
        try {
            if (texture == target) OMSetRenderTargets.run(ctx, 0, NULL, NULL);
            CopyResource.run(ctx, copy.handle.ptr(), texture.handle.ptr());
            if (texture == target) bind();
            return copy;
        } catch (RuntimeException | Error failure) {
            copy.close();
            throw failure;
        }
    }

    /// Draws four generated vertices per instance with the shared 64-byte input layout.
    @Override public void drawInstanced(GpuPipelineKind pipeline, GpuBlendState blend, GpuBuffer instances,
            int offset, int count, int stride, @Nullable GpuTexture texture0, GpuFilterMode filter0,
            @Nullable GpuTexture texture1, GpuFilterMode filter1, float u0, float u1, float u2, float u3) {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        if (!(instances instanceof D3D11Buffer data) || data.device != device || stride != 64 || offset < 0
                || count < 0 || offset + (long) count * stride > data.byteSize()) {
            throw new IllegalArgumentException("Invalid instance span");
        }
        var p = device.pipelines;
        int index = pipeline.ordinal();
        int advanced = switch (blend) {
            case MULTIPLY -> 1;
            case OVERLAY -> 2;
            case DARKEN -> 3;
            case LIGHTEN -> 4;
            default -> 0;
        };
        if (advanced != 0 && pipeline != GpuPipelineKind.LAYER_COMPOSITE) {
            throw new UnsupportedOperationException("Advanced blending requires an isolated layer");
        }
        if (pipeline == GpuPipelineKind.LAYER_COMPOSITE && blend == GpuBlendState.CLEAR) {
            // A partially opaque clear attenuates the destination independently of source alpha.
            advanced = -1;
            blend = GpuBlendState.DST_OUT;
        }
        @Nullable D3D11Texture source = texture0 == null ? null : device.texture(texture0);
        int sampling = filter0 == GpuFilterMode.LINEAR ? 1 : 0;
        if (source != null && (source.format() == GpuTextureFormat.RGBA16_FLOAT
                || (source.usageMask() & GpuTextureUsage.RENDER_TARGET.mask()) != 0)) sampling += 2;
        if (pipeline == GpuPipelineKind.GLYPH_QUAD && source != null && source.format() == GpuTextureFormat.R8_UNORM) {
            sampling += 4;
        }
        // u.zw are reserved by the instance ABI and carry D3D-specific blend and sampling modes.
        var uniforms = frame.allocateFrom(JAVA_FLOAT, u0, u1, advanced, sampling, viewport.width(), viewport.height(), 0, 0);
        UpdateSubresource.run(ctx, p.uniforms, 0, NULL, uniforms, 0, 0);
        IASetVertexBuffers.run(ctx, 0, 1, pointers(frame, data.buffer.ptr()), ints(frame, stride), ints(frame, offset));
        VSSetShader.run(ctx, p.vs[index], NULL, 0);
        PSSetShader.run(ctx, p.ps[index], NULL, 0);
        OMSetBlendState.run(ctx, p.blends[blend.ordinal()], NULL, -1);
        PSSetSamplers.run(ctx, 0, 2, pointers(frame, p.samplers[filter0.ordinal()], p.samplers[filter1.ordinal()]));
        try (@Nullable D3D11Texture copy = source != null && (source.usageMask() & GpuTextureUsage.SAMPLED.mask()) == 0
                    ? snapshot(source) : null;
             @Nullable D3D11Texture backdrop = advanced <= 0 ? null : snapshot(target)) {
            if (copy != null) source = copy;
            PSSetShaderResources.run(ctx, 0, 3, pointers(frame, source == null ? NULL : source.sampled(),
                    texture1 == null ? NULL : device.texture(texture1).sampled(), backdrop == null ? NULL : backdrop.sampled()));
            DrawInstanced.run(ctx, 4, count, 0, 0);
            unbindTextures();
        }
    }

    /// Makes the attachment available for sampling.
    @Override public void endRenderPass() {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        OMSetRenderTargets.run(ctx, 0, NULL, NULL);
        target = null;
        viewport = null;
    }

    /// Rejects incomplete and duplicate submissions.
    void seal() {
        if (sealed || closed || target != null) throw new IllegalStateException("Invalid frame submission");
        sealed = true;
    }

    /// Releases all context references and the temporary argument arena.
    @Override public void close() {
        if (closed) return;
        closed = true;
        ClearState.run(ctx);
        frame.close();
        device.finish(this);
    }
}
