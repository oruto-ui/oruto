package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Immediate-context encoder. The device permits only one active frame.
@NotNullByDefault
final class Encoder implements GpuCommandEncoder, Gpu3dCapability {
    /// Owner and immutable pipeline objects.
    private final D3D11Device device;
    /// Borrowed native context.
    private final MemorySegment ctx;
    /// Lifetime of all immediate-context call arguments.
    private final Arena frame = Arena.ofShared();
    /// D3D copies the arguments during each call. FrameUniforms is the largest payload.
    private final MemorySegment scratch = frame.allocate(32, 8);
    /// IASetVertexBuffers borrows these alongside the pointer at offset zero.
    private final MemorySegment strideArg = scratch.asSlice(8, 4), offsetArg = scratch.asSlice(12, 4);
    /// Render pass target and optional 3D depth target.
    private @Nullable D3D11Texture target, depthTarget;
    /// True while inside a 3D depth pass.
    private boolean in3dPass;
    /// Current pixel viewport.
    private @Nullable GpuViewport viewport;
    /// Reusable copies for non-sampleable sources, auxiliary textures, and destination-dependent blends.
    private @Nullable D3D11Texture sourceCopy, auxCopy, backdropCopy;
    /// Closed or submitted state.
    private boolean closed, sealed;

    /// Exposes the hardware Z-buffer 3D command capability.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == Gpu3dCapability.class ? type.cast(this) : null;
    }

    /// Reserves the immediate context.
    Encoder(D3D11Device device) {
        this.device = device;
        ctx = device.context();
    }

    /// Binds the active render target.
    private void bind() {
        scratch.set(ADDRESS, 0, target.attachment());
        OMSetRenderTargets.run(ctx, 1, scratch, NULL);
    }

    /// Detaches read views before a texture changes role.
    private void unbindTextures() {
        PSSetShaderResources.run(ctx, 0, 3, scratch.fill((byte) 0));
    }

    /// First four components of a viewport, clear color or constant buffer.
    private void floats(float x, float y, float z, float w) {
        scratch.set(JAVA_FLOAT, 0, x);
        scratch.set(JAVA_FLOAT, 4, y);
        scratch.set(JAVA_FLOAT, 8, z);
        scratch.set(JAVA_FLOAT, 12, w);
    }

    /// Binds the viewport, attachment and immutable raster state.
    @Override public void beginRenderPass(GpuTexture destination, GpuLoadOp load, GpuViewport vp) {
        if (closed || sealed || target != null) throw new IllegalStateException("Invalid pass start");
        var dest = device.texture(destination);
        dest.attachment();
        if (vp.x() < 0 || vp.y() < 0 || vp.width() <= 0 || vp.height() <= 0
                || (long) vp.x() + vp.width() > dest.width()
                || (long) vp.y() + vp.height() > dest.height()) {
            throw new IllegalArgumentException("Invalid render viewport");
        }
        target = dest;
        boolean changed = !vp.equals(viewport);
        viewport = vp;
        bind();
        var states = device.pipelines;
        if (changed) {
            floats(vp.x(), vp.y(), vp.width(), vp.height());
            scratch.set(JAVA_FLOAT, 16, 0);
            scratch.set(JAVA_FLOAT, 20, 1);
            RSSetViewports.run(ctx, 1, scratch);
        }
        setScissor(vp.x(), vp.y(), vp.width(), vp.height());
        if (shader < 0) {
            RSSetState.run(ctx, states.raster);
            OMSetDepthStencilState.run(ctx, NULL, 0);
            IASetInputLayout.run(ctx, states.layout);
            IASetPrimitiveTopology.run(ctx, 5);
            scratch.set(ADDRESS, 0, states.uniforms);
            VSSetConstantBuffers.run(ctx, 0, 1, scratch);
            PSSetConstantBuffers.run(ctx, 0, 1, scratch);
        }
        if (load.action() == GpuLoadAction.CLEAR) {
            var c = load.clearColor().toLinearSrgb();
            float a = c.alpha();
            floats(c.c0() * a, c.c1() * a, c.c2() * a, a);
            ClearRenderTargetView.run(ctx, target.attachment(), scratch);
        }
    }

    /// Sets the physical half-open scissor.
    @Override public void setScissor(int x, int y, int width, int height) {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        if (sx == x && sy == y && scissorWidth == width && sh == height) return;
        sx = x;
        sy = y;
        scissorWidth = width;
        sh = height;
        scratch.set(JAVA_INT, 0, x);
        scratch.set(JAVA_INT, 4, y);
        scratch.set(JAVA_INT, 8, Math.addExact(x, width));
        scratch.set(JAVA_INT, 12, Math.addExact(y, height));
        RSSetScissorRects.run(ctx, 1, scratch);
    }

    /// Takes a shader-readable snapshot for destination-dependent operators or flip buffers.
    private D3D11Texture snapshot(D3D11Texture texture, int slot) {
        @Nullable D3D11Texture copy = switch (slot) {
            case 0 -> sourceCopy;
            case 1 -> auxCopy;
            default -> backdropCopy;
        };
        int usage = GpuTextureUsage.SAMPLED.mask() | (texture.usageMask() & GpuTextureUsage.RENDER_TARGET.mask());
        if (copy == null || copy.width() != texture.width() || copy.height() != texture.height()
                || copy.format() != texture.format()
                || (copy.usageMask() & GpuTextureUsage.RENDER_TARGET.mask())
                        != (usage & GpuTextureUsage.RENDER_TARGET.mask())) {
            if (copy != null) {
                if (slot == 0) sourceCopy = null;
                else if (slot == 1) auxCopy = null;
                else backdropCopy = null;
                copy.close();
            }
            copy = new D3D11Texture(device, new GpuTextureDescriptor(texture.width(), texture.height(), texture.format(),
                    usage, "Backdrop"), null);
            device.live.remove(copy);
            if (slot == 0) sourceCopy = copy;
            else if (slot == 1) auxCopy = copy;
            else backdropCopy = copy;
        }
        if (texture == target) OMSetRenderTargets.run(ctx, 0, NULL, NULL);
        unbindTextures();
        CopyResource.run(ctx, copy.handle.ptr(), texture.handle.ptr());
        if (texture == target) bind();
        return copy;
    }

    /// Draws four generated vertices per instance with the shared 64-byte input layout.
    @Override public void drawInstanced(GpuPipelineKind pipeline, GpuBlendState blend, GpuBuffer instances,
            int offset, int count, int stride, @Nullable GpuTexture texture0, GpuFilterMode filter0,
            @Nullable GpuTexture texture1, GpuFilterMode filter1, float u0, float u1, float u2, float u3) {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        if (in3dPass) throw new IllegalStateException("Cannot draw 2D inside a 3D pass");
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
        if (advanced != 0 && pipeline != GpuPipelineKind.LAYER_COMPOSITE && pipeline != GpuPipelineKind.TRIANGLE_MESH) {
            throw new UnsupportedOperationException("Advanced blending requires an isolated layer");
        }
        if ((pipeline == GpuPipelineKind.LAYER_COMPOSITE || pipeline == GpuPipelineKind.TRIANGLE_MESH)
                && blend == GpuBlendState.CLEAR) {
            // A partially opaque clear attenuates the destination independently of source alpha.
            advanced = -1;
            blend = GpuBlendState.DST_OUT;
        }
        @Nullable D3D11Texture source = texture0 == null ? null : device.texture(texture0);
        int sampling = filter0 == GpuFilterMode.LINEAR ? 1 : 0;
        if (pipeline == GpuPipelineKind.TRIANGLE_MESH && texture0 != null) sampling |= 4 | ((int)u3 & 8);
        if (source != null && (source.format() == GpuTextureFormat.RGBA16_FLOAT
                || source.format() == GpuTextureFormat.RGB10A2_UNORM
                || (source.usageMask() & GpuTextureUsage.RENDER_TARGET.mask()) != 0)) sampling += 2;
        if (pipeline == GpuPipelineKind.GLYPH_QUAD && source != null && source.format() == GpuTextureFormat.R8_UNORM) {
            sampling += 4;
        }
        // u.zw are reserved by the instance ABI and carry D3D-specific blend and sampling modes.
        if (!uniformValid || a != u0 || b != u1 || c != advanced || d != sampling
                || vw != viewport.width() || vh != viewport.height()) {
            uniformValid = true; a = u0; b = u1; c = advanced; d = sampling;
            vw = viewport.width(); vh = viewport.height();
            floats(u0, u1, advanced, sampling);
            scratch.set(JAVA_FLOAT, 16, viewport.width());
            scratch.set(JAVA_FLOAT, 20, viewport.height());
            scratch.set(JAVA_LONG, 24, 0);
            UpdateSubresource.run(ctx, p.uniforms, 0, NULL, scratch, 0, 0);
        }
        if (vertices != data || vertexOffset != offset) {
            vertices = data; vertexOffset = offset;
            scratch.set(ADDRESS, 0, data.buffer.ptr());
            strideArg.set(JAVA_INT, 0, stride);
            offsetArg.set(JAVA_INT, 0, offset);
            IASetVertexBuffers.run(ctx, 0, 1, scratch, strideArg, offsetArg);
        }
        if (shader != index) {
            shader = index;
            VSSetShader.run(ctx, p.vs[index], NULL, 0);
            PSSetShader.run(ctx, p.ps[index], NULL, 0);
        }
        if (blending != blend) {
            blending = blend;
            OMSetBlendState.run(ctx, p.blends[blend.ordinal()], NULL, -1);
        }
        if (sampler0 != filter0 || sampler1 != filter1) {
            sampler0 = filter0; sampler1 = filter1;
            scratch.setAtIndex(ADDRESS, 0, p.samplers[filter0.ordinal()]);
            scratch.setAtIndex(ADDRESS, 1, p.samplers[filter1.ordinal()]);
            PSSetSamplers.run(ctx, 0, 2, scratch);
        }
        if (source != null && (source == target || (source.usageMask() & GpuTextureUsage.SAMPLED.mask()) == 0)) {
            source = snapshot(source, 0);
        }
        @Nullable D3D11Texture aux = texture1 == null ? null : device.texture(texture1);
        if (aux != null && (aux == target || (aux.usageMask() & GpuTextureUsage.SAMPLED.mask()) == 0)) {
            aux = snapshot(aux, 1);
        }
        @Nullable var backdrop = advanced > 0 ? snapshot(target, 2) : null;
        scratch.setAtIndex(ADDRESS, 0, source == null ? NULL : source.sampled());
        scratch.setAtIndex(ADDRESS, 1, aux == null ? NULL : aux.sampled());
        scratch.setAtIndex(ADDRESS, 2, backdrop == null ? NULL : backdrop.sampled());
        PSSetShaderResources.run(ctx, 0, 3, scratch);
        DrawInstanced.run(ctx, 4, count, 0, 0);
    }

    /// Makes the attachment available for sampling.
    @Override public void endRenderPass() {
        if (closed || target == null || in3dPass) throw new IllegalStateException("No active pass");
        unbindTextures();
        OMSetRenderTargets.run(ctx, 0, NULL, NULL);
        target = null;
    }

    // --- Gpu3dCapability ---

    @Override public void begin3dPass(GpuTexture colorTarget, GpuTexture depth, GpuLoadOp colorLoadOp,
                                      boolean clearDepth, float clearDepthValue, GpuViewport vp) {
        if (closed || sealed || target != null) throw new IllegalStateException("Invalid 3D pass start");
        var color = device.texture(colorTarget);
        var d = device.texture(depth);
        if (d.format() != GpuTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("Depth attachment must be DEPTH32_FLOAT");
        }
        if (color.width() != d.width() || color.height() != d.height()) {
            throw new IllegalArgumentException("Color and depth attachment dimensions must match");
        }
        if (vp.x() < 0 || vp.y() < 0 || vp.width() <= 0 || vp.height() <= 0
                || (long) vp.x() + vp.width() > color.width()
                || (long) vp.y() + vp.height() > color.height()) {
            throw new IllegalArgumentException("Invalid 3D viewport");
        }
        var rtv = color.attachment();
        var dsv = d.depthAttachment();
        device.pipelines.ensureMesh3d();
        target = color;
        depthTarget = d;
        in3dPass = true;
        viewport = vp;
        scratch.set(ADDRESS, 0, rtv);
        OMSetRenderTargets.run(ctx, 1, scratch, dsv);
        floats(vp.x(), vp.y(), vp.width(), vp.height());
        scratch.set(JAVA_FLOAT, 16, 0f);
        scratch.set(JAVA_FLOAT, 20, 1f);
        RSSetViewports.run(ctx, 1, scratch);
        scissorWidth = -1;
        setScissor(vp.x(), vp.y(), vp.width(), vp.height());
        if (colorLoadOp.action() == GpuLoadAction.CLEAR) {
            var c = colorLoadOp.clearColor().toLinearSrgb();
            float a = c.alpha();
            floats(c.c0() * a, c.c1() * a, c.c2() * a, a);
            ClearRenderTargetView.run(ctx, color.attachment(), scratch);
        }
        if (clearDepth) {
            ClearDepthStencilView.run(ctx, d.depthAttachment(), 1, clearDepthValue, (byte) 0);
        }
        // Invalidate 2D pipeline caches so the next 2D pass rebinds its own state cleanly.
        shader = -1;
        blending = null;
        sampler0 = sampler1 = null;
        vertices = null;
        uniformValid = false;
    }

    @Override public void set3dScissor(int x, int y, int width, int height) {
        if (closed || !in3dPass || target == null) throw new IllegalStateException("No active 3D pass");
        setScissor(x, y, width, height);
    }

    @Override public void drawMesh3d(Gpu3dPipelineKind pipeline, GpuBlendState blendState, GpuDepthState depthState,
                                     GpuCullMode cullMode, GpuTopology topology,
                                     GpuBuffer vertexBuffer, int vertexOffsetBytes, int vertexCount,
                                     @Nullable GpuBuffer indexBuffer, int indexOffsetBytes, int indexCount,
                                     GpuBuffer uniformBuffer, int uniformOffsetBytes,
                                     @Nullable GpuTexture albedoTexture, GpuFilterMode filter) {
        if (closed || !in3dPass || target == null) throw new IllegalStateException("No active 3D pass");
        if (!(vertexBuffer instanceof D3D11Buffer vb) || vb.device != device) {
            throw new IllegalArgumentException("Invalid vertex buffer");
        }
        if (!(uniformBuffer instanceof D3D11Buffer ub) || ub.device != device) {
            throw new IllegalArgumentException("Invalid uniform buffer");
        }
        if (vertexOffsetBytes < 0 || vertexCount < 0 || uniformOffsetBytes < 0
                || uniformOffsetBytes + (long) Gpu3dPipelineKind.UNIFORM_SIZE_BYTES > ub.byteSize()) {
            throw new IllegalArgumentException("Buffer offset out of bounds");
        }
        if (indexBuffer != null) {
            if (!(indexBuffer instanceof D3D11Buffer ibCheck) || ibCheck.device != device) {
                throw new IllegalArgumentException("Invalid index buffer");
            }
            if (indexCount < 0 || indexOffsetBytes < 0
                    || indexOffsetBytes + (long) indexCount * Gpu3dPipelineKind.INDEX_STRIDE_BYTES > ibCheck.byteSize()) {
                throw new IllegalArgumentException("Index span out of bounds");
            }
            if (indexCount == 0) return;
        } else {
            if (vertexOffsetBytes + (long) vertexCount * Gpu3dPipelineKind.VERTEX_STRIDE_BYTES > vb.byteSize()) {
                throw new IllegalArgumentException("Vertex span out of bounds");
            }
            if (vertexCount == 0) return;
        }
        var p = device.pipelines;
        IASetInputLayout.run(ctx, p.meshLayout());
        IASetPrimitiveTopology.run(ctx, topology == GpuTopology.LINES ? 2 : 4);
        VSSetShader.run(ctx, p.meshVs(pipeline), NULL, 0);
        PSSetShader.run(ctx, p.meshPs(pipeline), NULL, 0);
        OMSetBlendState.run(ctx, p.blends[blendState.ordinal()], NULL, -1);
        OMSetDepthStencilState.run(ctx, p.depthStateFor(depthState), 0);
        RSSetState.run(ctx, p.rasterFor(cullMode));

        MemorySegment cbPtr;
        if (uniformOffsetBytes == 0 && (ub.bindFlags & 4) != 0) {
            cbPtr = ub.buffer.ptr();
        } else {
            // D3D11 forbids CopySubresourceRegion into a DYNAMIC resource; stage through WRITE_DISCARD instead.
            var stagingCb = p.meshUniforms();
            Map.check(ctx, stagingCb, 0, 4, 0, scratch);
            try {
                MemorySegment.copy(ub.cpuSlice(uniformOffsetBytes, Gpu3dPipelineKind.UNIFORM_SIZE_BYTES), 0,
                        Com.mapped(scratch, Gpu3dPipelineKind.UNIFORM_SIZE_BYTES), 0,
                        Gpu3dPipelineKind.UNIFORM_SIZE_BYTES);
            } finally {
                Unmap.run(ctx, stagingCb, 0);
            }
            cbPtr = stagingCb;
        }
        scratch.set(ADDRESS, 0, cbPtr);
        VSSetConstantBuffers.run(ctx, 0, 1, scratch);
        PSSetConstantBuffers.run(ctx, 0, 1, scratch);

        scratch.set(ADDRESS, 0, vb.buffer.ptr());
        strideArg.set(JAVA_INT, 0, Gpu3dPipelineKind.VERTEX_STRIDE_BYTES);
        offsetArg.set(JAVA_INT, 0, vertexOffsetBytes);
        IASetVertexBuffers.run(ctx, 0, 1, scratch, strideArg, offsetArg);

        @Nullable D3D11Texture tex = albedoTexture == null ? null : device.texture(albedoTexture);
        scratch.setAtIndex(ADDRESS, 0, tex == null ? NULL : tex.sampled());
        scratch.setAtIndex(ADDRESS, 1, NULL);
        scratch.setAtIndex(ADDRESS, 2, NULL);
        PSSetShaderResources.run(ctx, 0, 3, scratch);
        scratch.setAtIndex(ADDRESS, 0, p.samplers[filter.ordinal()]);
        scratch.setAtIndex(ADDRESS, 1, p.samplers[filter.ordinal()]);
        PSSetSamplers.run(ctx, 0, 2, scratch);

        if (indexBuffer != null) {
            D3D11Buffer ib = (D3D11Buffer) indexBuffer;
            // DXGI_FORMAT_R32_UINT = 42.
            IASetIndexBuffer.run(ctx, ib.buffer.ptr(), 42, indexOffsetBytes);
            DrawIndexed.run(ctx, indexCount, 0, 0);
        } else {
            Draw.run(ctx, vertexCount, 0);
        }
    }

    @Override public void end3dPass() {
        if (closed || !in3dPass || target == null) throw new IllegalStateException("No active 3D pass");
        unbindTextures();
        OMSetDepthStencilState.run(ctx, NULL, 0);
        OMSetRenderTargets.run(ctx, 0, NULL, NULL);
        target = null;
        depthTarget = null;
        in3dPass = false;
        shader = -1;
        blending = null;
        sampler0 = sampler1 = null;
        vertices = null;
        scissorWidth = -1;
        uniformValid = false;
    }

    /// Rejects incomplete and duplicate submissions.
    void seal() {
        if (sealed || closed || target != null) throw new IllegalStateException("Invalid frame submission");
        sealed = true;
    }

    /// Starts with no state assumptions after ClearState.
    void reset() {
        closed = sealed = false;
        shader = -1;
        blending = null;
        sampler0 = sampler1 = null;
        vertices = null;
        scissorWidth = -1;
        uniformValid = false;
    }

    /// Retires temporary copies only on device shutdown.
    void dispose() {
        if (sourceCopy != null) sourceCopy.close();
        if (auxCopy != null) auxCopy.close();
        if (backdropCopy != null) backdropCopy.close();
        frame.close();
    }

    /// Releases context references without discarding scratch allocations.
    @Override public void close() {
        if (closed) return;
        closed = true;
        ClearState.run(ctx);
        target = null;
        depthTarget = null;
        in3dPass = false;
        viewport = null;
        device.finish(this);
    }

    /// Last pipeline and blend state.
    private int shader;
    /// Bound blending mode.
    private @Nullable GpuBlendState blending;
    /// Bound texture filters.
    private @Nullable GpuFilterMode sampler0, sampler1;
    /// Bound instance stream.
    private @Nullable D3D11Buffer vertices;
    /// Input and scissor offsets.
    private int vertexOffset, sx, sy, scissorWidth, sh;
    /// Last constants and pixel viewport.
    private float a, b, c, d, vw, vh;
    /// True after the first uniform update.
    private boolean uniformValid;
}
