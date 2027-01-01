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
final class Encoder implements GPUCommandEncoder, GPU3DCapability {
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
    private @Nullable GPUViewport viewport;
    /// Reusable copies for non-sampleable sources, auxiliary textures, and destination-dependent blends.
    private @Nullable D3D11Texture sourceCopy, auxCopy, backdropCopy;
    /// Closed or submitted state.
    private boolean closed, sealed;

    /// Exposes the hardware Z-buffer 3D command capability.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GPU3DCapability.class ? type.cast(this) : null;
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
    @Override public void beginRenderPass(GPUTexture destination, GPULoadOp load, GPUViewport vp) {
        if (closed || sealed || target != null) throw new IllegalStateException("Invalid pass start");
        var dest = device.texture(destination);
        dest.attachment();
        GPUCommandValidation.validateViewport(dest, vp);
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
        if (load.action() == GPULoadAction.CLEAR) {
            var c = load.clearColor().toLinearSRGB();
            float a = c.alpha();
            floats(c.c0() * a, c.c1() * a, c.c2() * a, a);
            ClearRenderTargetView.run(ctx, target.attachment(), scratch);
        }
    }

    /// Sets the physical half-open scissor clamped to the active render target.
    @Override public void setScissor(int x, int y, int width, int height) {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        if (!GPUCommandValidation.clampScissor(x, y, width, height, target.width(), target.height(), scissorScratch)) {
            scissorEmpty = true;
            sx = sy = scissorWidth = sh = 0;
            return;
        }
        scissorEmpty = false;
        int cx = scissorScratch[0], cy = scissorScratch[1], cw = scissorScratch[2], ch = scissorScratch[3];
        if (sx == cx && sy == cy && scissorWidth == cw && sh == ch) return;
        sx = cx;
        sy = cy;
        scissorWidth = cw;
        sh = ch;
        scratch.set(JAVA_INT, 0, cx);
        scratch.set(JAVA_INT, 4, cy);
        scratch.set(JAVA_INT, 8, cx + cw);
        scratch.set(JAVA_INT, 12, cy + ch);
        RSSetScissorRects.run(ctx, 1, scratch);
    }

    /// Takes a shader-readable snapshot for destination-dependent operators or flip buffers.
    private D3D11Texture snapshot(D3D11Texture texture, int slot) {
        @Nullable D3D11Texture copy = switch (slot) {
            case 0 -> sourceCopy;
            case 1 -> auxCopy;
            default -> backdropCopy;
        };
        int usage = GPUTextureUsage.SAMPLED.mask() | (texture.usageMask() & GPUTextureUsage.RENDER_TARGET.mask());
        if (copy == null || copy.width() != texture.width() || copy.height() != texture.height()
                || copy.format() != texture.format()
                || (copy.usageMask() & GPUTextureUsage.RENDER_TARGET.mask())
                        != (usage & GPUTextureUsage.RENDER_TARGET.mask())) {
            if (copy != null) {
                if (slot == 0) sourceCopy = null;
                else if (slot == 1) auxCopy = null;
                else backdropCopy = null;
                copy.close();
            }
            copy = new D3D11Texture(device, new GPUTextureDescriptor(texture.width(), texture.height(), texture.format(),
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
    @Override public void drawInstanced(GPUPipelineKind pipeline, GPUBlendState blend, GPUBuffer instances,
            int offset, int count, int stride, @Nullable GPUTexture texture0, GPUFilterMode filter0,
            @Nullable GPUTexture texture1, GPUFilterMode filter1, float u0, float u1, float u2, float u3) {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        if (!(instances instanceof D3D11Buffer data) || data.device != device) {
            throw new IllegalArgumentException("Invalid instance span");
        }
        GPUCommandValidation.validateInstanceSpan(in3dPass, data.byteSize(), offset, count, stride);
        if (count == 0 || scissorEmpty) return;
        var p = device.pipelines;
        int index = pipeline.ordinal();
        int advanced = GPUCommandValidation.resolveAdvancedBlend(pipeline, blend);
        blend = GPUCommandValidation.effectiveBlend(pipeline, blend);
        @Nullable D3D11Texture source = texture0 == null ? null : device.texture(texture0);
        int sampling = GPUCommandValidation.computeSamplingFlags(pipeline, source, filter0, u3);
        // u.zw are reserved by the instance ABI and carry D3D-specific blend and sampling modes.
        if (!uniformValid || a != u0 || b != u1 || c != advanced || d != sampling
                || vw != viewport.width() || vh != viewport.height()) {
            uniformValid = true; a = u0; b = u1; c = advanced; d = sampling;
            vw = viewport.width(); vh = viewport.height();
            GPUCommandValidation.packFrameUniforms(scratch, 0, u0, u1, advanced, sampling,
                    viewport.width(), viewport.height());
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
        if (source != null && (source == target || (source.usageMask() & GPUTextureUsage.SAMPLED.mask()) == 0)) {
            source = snapshot(source, 0);
        }
        @Nullable D3D11Texture aux = texture1 == null ? null : device.texture(texture1);
        if (aux != null && (aux == target || (aux.usageMask() & GPUTextureUsage.SAMPLED.mask()) == 0)) {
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

    // --- GPU3DCapability ---

    @Override public void begin3DPass(GPUTexture colorTarget, GPUTexture depth, GPULoadOp colorLoadOp,
                                      boolean clearDepth, float clearDepthValue, GPUViewport vp) {
        if (closed || sealed || target != null) throw new IllegalStateException("Invalid 3D pass start");
        var color = device.texture(colorTarget);
        var d = device.texture(depth);
        GPUCommandValidation.validate3DPassAttachments(color, d);
        GPUCommandValidation.validateViewport(color, vp);
        var rtv = color.attachment();
        var dsv = d.depthAttachment();
        device.pipelines.ensureMesh3D();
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
        if (colorLoadOp.action() == GPULoadAction.CLEAR) {
            var c = colorLoadOp.clearColor().toLinearSRGB();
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

    @Override public void set3DScissor(int x, int y, int width, int height) {
        if (closed || !in3dPass || target == null) throw new IllegalStateException("No active 3D pass");
        setScissor(x, y, width, height);
    }

    @Override public void drawMesh3D(GPU3DPipelineKind pipeline, GPUBlendState blendState, GPUDepthState depthState,
                                     GPUCullMode cullMode, GPUTopology topology,
                                     GPUBuffer vertexBuffer, int vertexOffsetBytes, int vertexCount,
                                     @Nullable GPUBuffer indexBuffer, int indexOffsetBytes, int indexCount,
                                     GPUBuffer uniformBuffer, int uniformOffsetBytes,
                                     @Nullable GPUTexture albedoTexture, GPUFilterMode filter) {
        if (closed || !in3dPass || target == null) throw new IllegalStateException("No active 3D pass");
        if (!(vertexBuffer instanceof D3D11Buffer vb) || vb.device != device) {
            throw new IllegalArgumentException("Invalid vertex buffer");
        }
        if (!(uniformBuffer instanceof D3D11Buffer ub) || ub.device != device) {
            throw new IllegalArgumentException("Invalid uniform buffer");
        }
        if (indexBuffer != null && (!(indexBuffer instanceof D3D11Buffer index)
                || index.device != device)) {
            throw new IllegalArgumentException("Invalid index buffer");
        }
        @Nullable D3D11Buffer ib = (D3D11Buffer) indexBuffer;
        long vBytes = GPUCommandValidation.validate3DMeshBounds(vb, vertexOffsetBytes, vertexCount,
                ib, indexOffsetBytes, indexCount, ub, uniformOffsetBytes);
        if (vBytes == 0 || scissorEmpty) return;
        var p = device.pipelines;
        IASetInputLayout.run(ctx, p.meshLayout());
        IASetPrimitiveTopology.run(ctx, topology == GPUTopology.LINES ? 2 : 4);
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
                MemorySegment.copy(ub.cpuSlice(uniformOffsetBytes, GPU3DPipelineKind.UNIFORM_SIZE_BYTES), 0,
                        COM.mapped(scratch, GPU3DPipelineKind.UNIFORM_SIZE_BYTES), 0,
                        GPU3DPipelineKind.UNIFORM_SIZE_BYTES);
            } finally {
                Unmap.run(ctx, stagingCb, 0);
            }
            cbPtr = stagingCb;
        }
        scratch.set(ADDRESS, 0, cbPtr);
        VSSetConstantBuffers.run(ctx, 0, 1, scratch);
        PSSetConstantBuffers.run(ctx, 0, 1, scratch);

        scratch.set(ADDRESS, 0, vb.buffer.ptr());
        strideArg.set(JAVA_INT, 0, GPU3DPipelineKind.VERTEX_STRIDE_BYTES);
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

        if (ib != null) {
            // DXGI_FORMAT_R32_UINT = 42.
            IASetIndexBuffer.run(ctx, ib.buffer.ptr(), 42, indexOffsetBytes);
            DrawIndexed.run(ctx, indexCount, 0, 0);
        } else {
            Draw.run(ctx, vertexCount, 0);
        }
    }

    @Override public void end3DPass() {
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
    private @Nullable GPUBlendState blending;
    /// Bound texture filters.
    private @Nullable GPUFilterMode sampler0, sampler1;
    /// Bound instance stream.
    private @Nullable D3D11Buffer vertices;
    /// Input and scissor offsets.
    private int vertexOffset, sx, sy, scissorWidth, sh;
    /// Last constants and pixel viewport.
    private float a, b, c, d, vw, vh;
    /// True after the first uniform update.
    private boolean uniformValid;
    /// True when the active scissor clamped to an empty rectangle.
    private boolean scissorEmpty;
    /// Reused scratch array for zero-allocation scissor clamping.
    private final int[] scissorScratch = new int[4];
}
