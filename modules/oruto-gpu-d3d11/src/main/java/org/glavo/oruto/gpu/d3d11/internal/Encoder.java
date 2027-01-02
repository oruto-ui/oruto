package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Immediate-context encoder. The device permits only one active frame.
@NotNullByDefault
final class Encoder implements GPUCommandEncoder, GPU3DCapability, GPUProgrammableEncoder {
    /// Maximum number of vertex/instance buffer slots tracked across pipeline binds.
    private static final int MAX_VERTEX_SLOTS = 8;
    /// Number of zeroed pointer entries in {@link #nullSlots}.
    private static final int NULL_SLOT_COUNT = 16;
    /// Owner and immutable pipeline objects.
    private final D3D11Device device;
    /// Borrowed native context.
    private final MemorySegment ctx;
    /// Lifetime of all immediate-context call arguments.
    private final Arena frame = Arena.ofShared();
    /// D3D copies the arguments during each call. FrameUniforms and 4 RTV pointers fit comfortably.
    private final MemorySegment scratch = frame.allocate(64, 8);
    /// Always-zero pointer table used to unbind SRV, UAV, CBV, and sampler slots cleanly without hazards.
    private final MemorySegment nullSlots = frame.allocate(NULL_SLOT_COUNT * 8L, 8);
    /// Dedicated small scalar arguments for IASetVertexBuffers and *SetConstantBuffers1.
    private final MemorySegment strideArg = frame.allocate(4, 4),
            offsetArg = frame.allocate(4, 4),
            firstConstArg = frame.allocate(4, 4),
            numConstArg = frame.allocate(4, 4);
    /// Render pass target and optional 3D / programmable depth target.
    private @Nullable D3D11Texture target, depthTarget;
    /// True while inside a 3D depth pass.
    private boolean in3dPass;
    /// True while inside a programmable render pass.
    private boolean inProgPass;
    /// True while inside a programmable compute pass.
    private boolean inComputePass;
    /// Active programmable render pass descriptor.
    private @Nullable GPURenderPassDescriptor activePass;
    /// Active programmable render pipeline.
    private @Nullable D3D11RenderPipeline activePipeline;
    /// Active programmable compute pipeline.
    private @Nullable D3D11ComputePipeline activeComputePipeline;
    /// Deferred or active programmable vertex/instance buffers per slot.
    private final @Nullable D3D11Buffer[] progVertexBuffers = new D3D11Buffer[MAX_VERTEX_SLOTS];
    /// Byte offsets corresponding to {@link #progVertexBuffers}.
    private final long[] progVertexOffsets = new long[MAX_VERTEX_SLOTS];
    /// High-water marks for bound shader resources during the active programmable pass.
    private int maxBoundVsSrv, maxBoundPsSrv, maxBoundVsCbv, maxBoundPsCbv, maxBoundVsSampler, maxBoundPsSampler;
    /// High-water marks for bound compute resources during the active compute pass.
    private int maxBoundCsSrv, maxBoundCsUav, maxBoundCsCbv, maxBoundCsSampler;
    /// Current pixel viewport.
    private @Nullable GPUViewport viewport;
    /// Reusable copies for non-sampleable sources, auxiliary textures, and destination-dependent blends.
    private @Nullable D3D11Texture sourceCopy, auxCopy, backdropCopy;
    /// Closed or submitted state.
    private boolean closed, sealed;

    /// Exposes the hardware Z-buffer 3D and programmable render-pass command capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GPU3DCapability.class || type == GPUProgrammableEncoder.class ? type.cast(this) : null;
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

    /// Unbinds {@code count} consecutive resource slots starting at {@code 0} using {@link #nullSlots} in safe chunks.
    private void clearSlots(Call call, int count) {
        int start = 0;
        while (start < count) {
            int batch = Math.min(NULL_SLOT_COUNT, count - start);
            call.run(ctx, start, batch, nullSlots);
            start += batch;
        }
    }

    /// Unbinds {@code count} consecutive UAV slots starting at {@code 0} using {@link #nullSlots} in safe chunks.
    private void clearUavSlots(Call call, int count) {
        int start = 0;
        while (start < count) {
            int batch = Math.min(NULL_SLOT_COUNT, count - start);
            call.run(ctx, start, batch, nullSlots, NULL);
            start += batch;
        }
    }

    /// Detaches read views before a texture changes role.
    private void unbindTextures() {
        clearSlots(PSSetShaderResources, Math.max(3, maxBoundPsSrv));
        if (maxBoundVsSrv > 0) {
            clearSlots(VSSetShaderResources, maxBoundVsSrv);
        }
    }

    /// Detaches all programmable shader resource, constant-buffer, and sampler bindings.
    private void unbindProgrammableResources() {
        unbindTextures();
        if (maxBoundPsCbv > 0) clearSlots(PSSetConstantBuffers, maxBoundPsCbv);
        if (maxBoundVsCbv > 0) clearSlots(VSSetConstantBuffers, maxBoundVsCbv);
        if (maxBoundPsSampler > 0) clearSlots(PSSetSamplers, maxBoundPsSampler);
        if (maxBoundVsSampler > 0) clearSlots(VSSetSamplers, maxBoundVsSampler);
        maxBoundVsSrv = maxBoundPsSrv = 0;
        maxBoundVsCbv = maxBoundPsCbv = 0;
        maxBoundVsSampler = maxBoundPsSampler = 0;
    }

    /// Detaches all compute shader UAV, SRV, constant-buffer, and sampler bindings.
    private void unbindComputeResources() {
        if (maxBoundCsUav > 0) clearUavSlots(CSSetUnorderedAccessViews, maxBoundCsUav);
        if (maxBoundCsSrv > 0) clearSlots(CSSetShaderResources, maxBoundCsSrv);
        if (maxBoundCsCbv > 0) clearSlots(CSSetConstantBuffers, maxBoundCsCbv);
        if (maxBoundCsSampler > 0) clearSlots(CSSetSamplers, maxBoundCsSampler);
        maxBoundCsSrv = maxBoundCsUav = maxBoundCsCbv = maxBoundCsSampler = 0;
    }

    /// Invalidates cached 2D/UI bindings so the next 2D pass rebinds cleanly.
    private void invalidate2DCache() {
        shader = -1;
        blending = null;
        sampler0 = sampler1 = null;
        vertices = null;
        scissorWidth = -1;
        uniformValid = false;
    }

    /// Clears deferred vertex buffer tracking slots.
    private void clearVertexSlots() {
        for (int i = 0; i < MAX_VERTEX_SLOTS; i++) {
            progVertexBuffers[i] = null;
            progVertexOffsets[i] = 0L;
        }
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
        if (closed || sealed || target != null || depthTarget != null || inProgPass || inComputePass) {
            throw new IllegalStateException("Invalid pass start");
        }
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
        @Nullable D3D11Texture ref = target != null ? target : depthTarget;
        if (closed || ref == null) throw new IllegalStateException("No active pass");
        if (!GPUCommandValidation.clampScissor(x, y, width, height, ref.width(), ref.height(), scissorScratch)) {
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
        if (closed || target == null || in3dPass || inProgPass) throw new IllegalStateException("No active pass");
        unbindTextures();
        OMSetRenderTargets.run(ctx, 0, NULL, NULL);
        target = null;
    }

    // --- GPU3DCapability ---

    @Override public void begin3DPass(GPUTexture colorTarget, GPUTexture depth, GPULoadOp colorLoadOp,
                                      boolean clearDepth, float clearDepthValue, GPUViewport vp) {
        if (closed || sealed || target != null || depthTarget != null || inProgPass || inComputePass) {
            throw new IllegalStateException("Invalid 3D pass start");
        }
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
        invalidate2DCache();
    }

    // --- GPUProgrammableEncoder ---

    /// Starts a programmable render pass with 0..4 color attachments and an optional depth attachment.
    @Override public void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor) {
        if (closed || sealed || target != null || depthTarget != null || in3dPass || inProgPass || inComputePass) {
            throw new IllegalStateException("Invalid programmable pass start");
        }
        GPUProgrammableValidation.validateRenderPass(device.capabilities(), descriptor);
        var colorAttachments = descriptor.colorAttachments();
        int colorCount = colorAttachments.size();
        for (int i = 0; i < colorCount; i++) {
            var tex = device.texture(colorAttachments.get(i).texture());
            scratch.setAtIndex(ADDRESS, i, tex.attachment());
        }
        @Nullable D3D11Texture depthTex = descriptor.depthAttachment() == null
                ? null
                : device.texture(descriptor.depthAttachment().texture());
        MemorySegment dsv = depthTex == null ? NULL : depthTex.depthAttachment();

        // Detach any SRVs before binding RTV/DSV targets so D3D11 never silently drops read/write hazard slots.
        unbindProgrammableResources();
        OMSetRenderTargets.run(ctx, colorCount, colorCount == 0 ? NULL : scratch, dsv);

        for (int i = 0; i < colorCount; i++) {
            var att = colorAttachments.get(i);
            if (att.loadOp().action() == GPULoadAction.CLEAR) {
                var tex = device.texture(att.texture());
                var c = att.clearColor().toLinearSRGB();
                float a = c.alpha();
                floats(c.c0() * a, c.c1() * a, c.c2() * a, a);
                ClearRenderTargetView.run(ctx, tex.attachment(), scratch);
            }
        }
        if (depthTex != null && descriptor.depthAttachment() != null
                && descriptor.depthAttachment().loadOp().action() == GPULoadAction.CLEAR) {
            ClearDepthStencilView.run(ctx, depthTex.depthAttachment(), 1,
                    descriptor.depthAttachment().clearDepth(), (byte) 0);
        }

        target = colorCount == 0 ? null : device.texture(colorAttachments.getFirst().texture());
        depthTarget = depthTex;
        inProgPass = true;
        activePass = descriptor;
        activePipeline = null;
        clearVertexSlots();

        var vp = descriptor.viewport();
        viewport = vp;
        floats(vp.x(), vp.y(), vp.width(), vp.height());
        scratch.set(JAVA_FLOAT, 16, 0f);
        scratch.set(JAVA_FLOAT, 20, 1f);
        RSSetViewports.run(ctx, 1, scratch);
        scissorWidth = -1;
        setScissor(vp.x(), vp.y(), vp.width(), vp.height());
        invalidate2DCache();
    }

    /// Binds a programmable pipeline and applies any vertex buffers previously staged via {@link #setVertexBuffer}.
    @Override public void setPipeline(GPURenderPipeline pipeline) {
        if (closed || !inProgPass || activePass == null) {
            throw new IllegalStateException("No active programmable pass");
        }
        var p = device.renderPipeline(pipeline);
        p.ensureOpen();
        GPUProgrammableValidation.validatePipelineCompatibility(device.capabilities(), activePass, p.descriptor());
        activePipeline = p;
        IASetInputLayout.run(ctx, p.inputLayout);
        IASetPrimitiveTopology.run(ctx, p.topology);
        VSSetShader.run(ctx, p.vertexShader, NULL, 0);
        PSSetShader.run(ctx, p.pixelShader, NULL, 0);
        OMSetBlendState.run(ctx, p.blendState, NULL, -1);
        OMSetDepthStencilState.run(ctx, p.depthState, 0);
        RSSetState.run(ctx, p.rasterState);

        var vertexLayouts = p.descriptor().vertexLayouts();
        for (int slot = 0; slot < vertexLayouts.size() && slot < MAX_VERTEX_SLOTS; slot++) {
            @Nullable D3D11Buffer vb = progVertexBuffers[slot];
            if (vb != null) {
                long off = progVertexOffsets[slot];
                GPUProgrammableValidation.validateVertexBuffer(p.descriptor(), slot, vb, off);
                bindVertexBufferNative(slot, vb, vertexLayouts.get(slot).strideBytes(), off);
            }
        }
    }

    /// Binds resources from {@code group} to the sequential HLSL register slots assigned by the active pipeline.
    @Override public void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        if (closed || !inProgPass || activePipeline == null) {
            throw new IllegalStateException("No active programmable pipeline");
        }
        var g = device.bindGroup(group);
        g.ensureOpen();
        var pipeline = activePipeline;
        GPUProgrammableValidation.validateBindGroup(
                device.capabilities(), pipeline.descriptor(), groupIndex, g, dynamicOffsets);
        int vsBit = GPUShaderStage.VERTEX_BIT;
        int fsBit = GPUShaderStage.FRAGMENT_BIT;
        @Nullable MemorySegment ctx1 = device.context1();
        for (var slot : pipeline.groupSlots(groupIndex)) {
            boolean bindVs = (slot.stageMask() & vsBit) != 0;
            boolean bindFs = (slot.stageMask() & fsBit) != 0;
            if (!bindVs && !bindFs) {
                continue;
            }
            var entry = g.entry(slot.binding());
            if (entry == null) {
                throw new IllegalStateException("Missing bind group entry for binding " + slot.binding());
            }
            int reg = slot.register();
            switch (slot.type()) {
                case UNIFORM_BUFFER, DYNAMIC_UNIFORM_BUFFER -> {
                    var bb = (GPUBindGroupEntry.BufferBinding) entry;
                    var buf = device.buffer(bb.buffer());
                    buf.ensureOpen();
                    long effectiveOffset = bb.offsetBytes()
                            + (slot.dynamicOffsetIndex() >= 0 ? dynamicOffsets[slot.dynamicOffsetIndex()] : 0L);
                    bindConstantBuffer(reg, buf, effectiveOffset, bb.sizeBytes(), bindVs, bindFs, ctx1);
                }
                case SAMPLED_TEXTURE, DEPTH_TEXTURE -> {
                    var tb = (GPUBindGroupEntry.TextureBinding) entry;
                    var tex = device.texture(tb.texture());
                    scratch.set(ADDRESS, 0, tex.sampled());
                    if (bindVs) {
                        VSSetShaderResources.run(ctx, reg, 1, scratch);
                        maxBoundVsSrv = Math.max(maxBoundVsSrv, reg + 1);
                    }
                    if (bindFs) {
                        PSSetShaderResources.run(ctx, reg, 1, scratch);
                        maxBoundPsSrv = Math.max(maxBoundPsSrv, reg + 1);
                    }
                }
                case READ_ONLY_STORAGE_BUFFER -> {
                    var bb = (GPUBindGroupEntry.BufferBinding) entry;
                    var buf = device.buffer(bb.buffer());
                    buf.ensureOpen();
                    scratch.set(ADDRESS, 0, buf.readOnlySrv(bb.offsetBytes(), bb.sizeBytes()));
                    if (bindVs) {
                        VSSetShaderResources.run(ctx, reg, 1, scratch);
                        maxBoundVsSrv = Math.max(maxBoundVsSrv, reg + 1);
                    }
                    if (bindFs) {
                        PSSetShaderResources.run(ctx, reg, 1, scratch);
                        maxBoundPsSrv = Math.max(maxBoundPsSrv, reg + 1);
                    }
                }
                case SAMPLER, COMPARISON_SAMPLER -> {
                    var sb = (GPUBindGroupEntry.SamplerBinding) entry;
                    var sampler = device.sampler(sb.sampler());
                    scratch.set(ADDRESS, 0, sampler.ptr());
                    if (bindVs) {
                        VSSetSamplers.run(ctx, reg, 1, scratch);
                        maxBoundVsSampler = Math.max(maxBoundVsSampler, reg + 1);
                    }
                    if (bindFs) {
                        PSSetSamplers.run(ctx, reg, 1, scratch);
                        maxBoundPsSampler = Math.max(maxBoundPsSampler, reg + 1);
                    }
                }
                case STORAGE_BUFFER, STORAGE_TEXTURE -> throw new UnsupportedOperationException(
                        "Writable storage binding type " + slot.type() + " is not supported");
            }
        }
    }

    /// Binds a constant-buffer range directly via {@code *SetConstantBuffers1} when 256-byte aligned and supported,
    /// otherwise stages the subrange into a dedicated dynamic staging constant buffer.
    private void bindConstantBuffer(int reg, D3D11Buffer buf, long effectiveOffset, long sizeBytes,
                                    boolean bindVs, boolean bindFs, @Nullable MemorySegment ctx1) {
        if (ctx1 != null && (buf.bindFlags & 4) != 0 && (effectiveOffset & 255L) == 0L) {
            int firstConstant = Math.toIntExact(effectiveOffset / 16L);
            int alignedSize = Math.toIntExact((sizeBytes + 255L) & ~255L);
            int numConstants = alignedSize / 16;
            scratch.set(ADDRESS, 0, buf.buffer.ptr());
            firstConstArg.set(JAVA_INT, 0, firstConstant);
            numConstArg.set(JAVA_INT, 0, numConstants);
            if (bindVs) {
                VSSetConstantBuffers1.run(ctx1, reg, 1, scratch, firstConstArg, numConstArg);
                maxBoundVsCbv = Math.max(maxBoundVsCbv, reg + 1);
            }
            if (bindFs) {
                PSSetConstantBuffers1.run(ctx1, reg, 1, scratch, firstConstArg, numConstArg);
                maxBoundPsCbv = Math.max(maxBoundPsCbv, reg + 1);
            }
            return;
        }
        int copyBytes = Math.toIntExact(sizeBytes);
        MemorySegment stagingCb = device.pipelines.stagingConstantBuffer(reg, copyBytes);
        Map.check(ctx, stagingCb, 0, 4, 0, scratch);
        try {
            MemorySegment.copy(buf.cpuSlice(effectiveOffset, copyBytes), 0,
                    COM.mapped(scratch, copyBytes), 0, copyBytes);
        } finally {
            Unmap.run(ctx, stagingCb, 0);
        }
        scratch.set(ADDRESS, 0, stagingCb);
        if (bindVs) {
            VSSetConstantBuffers.run(ctx, reg, 1, scratch);
            maxBoundVsCbv = Math.max(maxBoundVsCbv, reg + 1);
        }
        if (bindFs) {
            PSSetConstantBuffers.run(ctx, reg, 1, scratch);
            maxBoundPsCbv = Math.max(maxBoundPsCbv, reg + 1);
        }
    }

    /// Binds a vertex or instance buffer slot, deferring stride resolution when called before {@link #setPipeline}.
    @Override public void setVertexBuffer(int slot, GPUBuffer buffer, long offsetBytes) {
        if (closed || !inProgPass) {
            throw new IllegalStateException("No active programmable pass");
        }
        var buf = device.buffer(buffer);
        buf.ensureOpen();
        if (activePipeline != null) {
            GPUProgrammableValidation.validateVertexBuffer(activePipeline.descriptor(), slot, buf, offsetBytes);
            int stride = activePipeline.descriptor().vertexLayouts().get(slot).strideBytes();
            bindVertexBufferNative(slot, buf, stride, offsetBytes);
            if (slot < MAX_VERTEX_SLOTS) {
                progVertexBuffers[slot] = buf;
                progVertexOffsets[slot] = offsetBytes;
            }
        } else {
            if (slot < 0 || slot >= MAX_VERTEX_SLOTS) {
                throw new IllegalArgumentException("Vertex buffer slot out of range [0, " + MAX_VERTEX_SLOTS + "): " + slot);
            }
            if (offsetBytes < 0 || offsetBytes > buf.byteSize()) {
                throw new IllegalArgumentException(
                        "Vertex buffer offsetBytes " + offsetBytes + " out of range [0, " + buf.byteSize() + "]");
            }
            progVertexBuffers[slot] = buf;
            progVertexOffsets[slot] = offsetBytes;
        }
    }

    /// Issues {@code IASetVertexBuffers} for one slot with validated stride and 32-bit offset.
    private void bindVertexBufferNative(int slot, D3D11Buffer buf, int stride, long offsetBytes) {
        int off = Math.toIntExact(offsetBytes);
        scratch.set(ADDRESS, 0, buf.buffer.ptr());
        strideArg.set(JAVA_INT, 0, stride);
        offsetArg.set(JAVA_INT, 0, off);
        IASetVertexBuffers.run(ctx, slot, 1, scratch, strideArg, offsetArg);
    }

    /// Binds a 32-bit unsigned index buffer ({@code DXGI_FORMAT_R32_UINT}).
    @Override public void setIndexBuffer(GPUBuffer buffer, long offsetBytes) {
        if (closed || !inProgPass) {
            throw new IllegalStateException("No active programmable pass");
        }
        var buf = device.buffer(buffer);
        buf.ensureOpen();
        GPUProgrammableValidation.validateIndexBuffer(buf, offsetBytes);
        // DXGI_FORMAT_R32_UINT = 42.
        IASetIndexBuffer.run(ctx, buf.buffer.ptr(), 42, Math.toIntExact(offsetBytes));
    }

    /// Records a non-indexed instanced draw call.
    @Override public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {
        if (closed || !inProgPass || activePipeline == null) {
            throw new IllegalStateException("No active programmable pipeline");
        }
        GPUProgrammableValidation.validateDraw(vertexCount, instanceCount, firstVertex, firstInstance);
        if (vertexCount == 0 || instanceCount == 0 || scissorEmpty) {
            return;
        }
        DrawInstanced.run(ctx, vertexCount, instanceCount, firstVertex, firstInstance);
    }

    /// Records a 32-bit unsigned indexed instanced draw call.
    @Override public void drawIndexed(int indexCount, int instanceCount, int firstIndex, int baseVertex, int firstInstance) {
        if (closed || !inProgPass || activePipeline == null) {
            throw new IllegalStateException("No active programmable pipeline");
        }
        GPUProgrammableValidation.validateDrawIndexed(indexCount, instanceCount, firstIndex, baseVertex, firstInstance);
        if (indexCount == 0 || instanceCount == 0 || scissorEmpty) {
            return;
        }
        DrawIndexedInstanced.run(ctx, indexCount, instanceCount, firstIndex, baseVertex, firstInstance);
    }

    /// Ends the programmable render pass and detaches bound views and targets to prevent subsequent hazards.
    @Override public void endProgrammableRenderPass() {
        if (closed || !inProgPass) {
            throw new IllegalStateException("No active programmable pass");
        }
        unbindProgrammableResources();
        OMSetDepthStencilState.run(ctx, NULL, 0);
        OMSetRenderTargets.run(ctx, 0, NULL, NULL);
        target = null;
        depthTarget = null;
        inProgPass = false;
        activePass = null;
        activePipeline = null;
        clearVertexSlots();
        invalidate2DCache();
    }

    // --- Compute Pass & Barriers ---

    /// Starts a programmable compute pass after detaching any bound render targets and shader resources.
    @Override public void beginComputePass(String label) {
        Objects.requireNonNull(label, "label");
        if (closed || sealed || target != null || depthTarget != null || in3dPass || inProgPass || inComputePass) {
            throw new IllegalStateException("Invalid compute pass start");
        }
        GPUProgrammableValidation.validateComputeSupport(device.capabilities());
        unbindProgrammableResources();
        OMSetRenderTargets.run(ctx, 0, NULL, NULL);
        inComputePass = true;
        activeComputePipeline = null;
    }

    /// Binds an SM 5.0 compute shader pipeline for subsequent dispatches.
    @Override public void setComputePipeline(GPUComputePipeline pipeline) {
        if (closed || !inComputePass) {
            throw new IllegalStateException("No active compute pass");
        }
        var p = device.computePipeline(pipeline);
        p.ensureOpen();
        activeComputePipeline = p;
        CSSetShader.run(ctx, p.computeShader, NULL, 0);
    }

    /// Binds resources from {@code group} to the sequential HLSL compute register slots assigned by the active pipeline.
    @Override public void setComputeBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        if (closed || !inComputePass || activeComputePipeline == null) {
            throw new IllegalStateException("No active compute pipeline");
        }
        var g = device.bindGroup(group);
        g.ensureOpen();
        var pipeline = activeComputePipeline;
        GPUProgrammableValidation.validateComputeBindGroup(
                device.capabilities(), pipeline.descriptor(), groupIndex, g, dynamicOffsets);
        @Nullable MemorySegment ctx1 = device.context1();
        for (var slot : pipeline.groupSlots(groupIndex)) {
            var entry = g.entry(slot.binding());
            if (entry == null) {
                throw new IllegalStateException("Missing bind group entry for binding " + slot.binding());
            }
            int reg = slot.register();
            switch (slot.type()) {
                case UNIFORM_BUFFER, DYNAMIC_UNIFORM_BUFFER -> {
                    var bb = (GPUBindGroupEntry.BufferBinding) entry;
                    var buf = device.buffer(bb.buffer());
                    buf.ensureOpen();
                    long effectiveOffset = bb.offsetBytes()
                            + (slot.dynamicOffsetIndex() >= 0 ? dynamicOffsets[slot.dynamicOffsetIndex()] : 0L);
                    bindComputeConstantBuffer(reg, buf, effectiveOffset, bb.sizeBytes(), ctx1);
                }
                case SAMPLED_TEXTURE, DEPTH_TEXTURE -> {
                    var tb = (GPUBindGroupEntry.TextureBinding) entry;
                    var tex = device.texture(tb.texture());
                    scratch.set(ADDRESS, 0, tex.sampled());
                    CSSetShaderResources.run(ctx, reg, 1, scratch);
                    maxBoundCsSrv = Math.max(maxBoundCsSrv, reg + 1);
                }
                case READ_ONLY_STORAGE_BUFFER -> {
                    var bb = (GPUBindGroupEntry.BufferBinding) entry;
                    var buf = device.buffer(bb.buffer());
                    buf.ensureOpen();
                    MemorySegment srv = slot.strideBytes() > 0
                            ? buf.structuredSrv(slot.strideBytes(), bb.offsetBytes(), bb.sizeBytes())
                            : buf.readOnlySrv(bb.offsetBytes(), bb.sizeBytes());
                    scratch.set(ADDRESS, 0, srv);
                    CSSetShaderResources.run(ctx, reg, 1, scratch);
                    maxBoundCsSrv = Math.max(maxBoundCsSrv, reg + 1);
                }
                case STORAGE_BUFFER -> {
                    var bb = (GPUBindGroupEntry.BufferBinding) entry;
                    var buf = device.buffer(bb.buffer());
                    buf.ensureOpen();
                    int stride = slot.strideBytes() > 0 ? slot.strideBytes() : buf.defaultStructuredStride();
                    MemorySegment uav = buf.structuredUav(stride, bb.offsetBytes(), bb.sizeBytes());
                    scratch.set(ADDRESS, 0, uav);
                    CSSetUnorderedAccessViews.run(ctx, reg, 1, scratch, NULL);
                    maxBoundCsUav = Math.max(maxBoundCsUav, reg + 1);
                }
                case STORAGE_TEXTURE -> {
                    var tb = (GPUBindGroupEntry.TextureBinding) entry;
                    var tex = device.texture(tb.texture());
                    scratch.set(ADDRESS, 0, tex.uav());
                    CSSetUnorderedAccessViews.run(ctx, reg, 1, scratch, NULL);
                    maxBoundCsUav = Math.max(maxBoundCsUav, reg + 1);
                }
                case SAMPLER, COMPARISON_SAMPLER -> {
                    var sb = (GPUBindGroupEntry.SamplerBinding) entry;
                    var sampler = device.sampler(sb.sampler());
                    scratch.set(ADDRESS, 0, sampler.ptr());
                    CSSetSamplers.run(ctx, reg, 1, scratch);
                    maxBoundCsSampler = Math.max(maxBoundCsSampler, reg + 1);
                }
            }
        }
    }

    /// Binds a constant-buffer range to compute slot {@code reg} using {@code CSSetConstantBuffers1} when aligned.
    private void bindComputeConstantBuffer(int reg, D3D11Buffer buf, long effectiveOffset, long sizeBytes,
                                           @Nullable MemorySegment ctx1) {
        if (ctx1 != null && (buf.bindFlags & 4) != 0 && (effectiveOffset & 255L) == 0L) {
            int firstConstant = Math.toIntExact(effectiveOffset / 16L);
            int alignedSize = Math.toIntExact((sizeBytes + 255L) & ~255L);
            int numConstants = alignedSize / 16;
            scratch.set(ADDRESS, 0, buf.buffer.ptr());
            firstConstArg.set(JAVA_INT, 0, firstConstant);
            numConstArg.set(JAVA_INT, 0, numConstants);
            CSSetConstantBuffers1.run(ctx1, reg, 1, scratch, firstConstArg, numConstArg);
            maxBoundCsCbv = Math.max(maxBoundCsCbv, reg + 1);
            return;
        }
        int copyBytes = Math.toIntExact(sizeBytes);
        MemorySegment stagingCb = device.pipelines.stagingConstantBuffer(reg, copyBytes);
        Map.check(ctx, stagingCb, 0, 4, 0, scratch);
        try {
            MemorySegment.copy(buf.cpuSlice(effectiveOffset, copyBytes), 0,
                    COM.mapped(scratch, copyBytes), 0, copyBytes);
        } finally {
            Unmap.run(ctx, stagingCb, 0);
        }
        scratch.set(ADDRESS, 0, stagingCb);
        CSSetConstantBuffers.run(ctx, reg, 1, scratch);
        maxBoundCsCbv = Math.max(maxBoundCsCbv, reg + 1);
    }

    /// Dispatches a 3D grid of compute thread groups.
    @Override public void dispatchWorkgroups(int x, int y, int z) {
        if (closed || !inComputePass || activeComputePipeline == null) {
            throw new IllegalStateException("No active compute pipeline");
        }
        GPUProgrammableValidation.validateDispatch(x, y, z);
        if (x == 0 || y == 0 || z == 0) {
            return;
        }
        Dispatch.run(ctx, x, y, z);
    }

    /// Ends the active compute pass and detaches compute views and shader bindings.
    @Override public void endComputePass() {
        if (closed || !inComputePass) {
            throw new IllegalStateException("No active compute pass");
        }
        unbindComputeResources();
        CSSetShader.run(ctx, NULL, NULL, 0);
        inComputePass = false;
        activeComputePipeline = null;
        invalidate2DCache();
    }

    /// Unbinds conflicting resource views to resolve write-to-read hazards on D3D11 immediate context.
    @Override public void memoryBarrier(GPUBarrierScope scope) {
        Objects.requireNonNull(scope, "scope");
        if (closed || sealed) {
            throw new IllegalStateException("Encoder is closed or sealed");
        }
        switch (scope) {
            case COMPUTE_TO_COMPUTE, COMPUTE_TO_GRAPHICS -> {
                if (maxBoundCsUav > 0) {
                    clearUavSlots(CSSetUnorderedAccessViews, maxBoundCsUav);
                    maxBoundCsUav = 0;
                }
                if (maxBoundCsSrv > 0) {
                    clearSlots(CSSetShaderResources, maxBoundCsSrv);
                    maxBoundCsSrv = 0;
                }
            }
            case GRAPHICS_TO_COMPUTE, RENDER_TARGET_TO_SHADER_READ, DEPTH_WRITE_TO_SHADER_READ -> {
                if (target == null && depthTarget == null && !in3dPass && !inProgPass) {
                    unbindProgrammableResources();
                    OMSetRenderTargets.run(ctx, 0, NULL, NULL);
                }
            }
            case ALL -> {
                if (maxBoundCsUav > 0) {
                    clearUavSlots(CSSetUnorderedAccessViews, maxBoundCsUav);
                    maxBoundCsUav = 0;
                }
                if (maxBoundCsSrv > 0) {
                    clearSlots(CSSetShaderResources, maxBoundCsSrv);
                    maxBoundCsSrv = 0;
                }
                if (target == null && depthTarget == null && !in3dPass && !inProgPass) {
                    unbindProgrammableResources();
                    OMSetRenderTargets.run(ctx, 0, NULL, NULL);
                }
            }
        }
    }

    /// Rejects incomplete and duplicate submissions.
    void seal() {
        if (sealed || closed || target != null || depthTarget != null || inProgPass || inComputePass) {
            throw new IllegalStateException("Invalid frame submission");
        }
        sealed = true;
    }

    /// Starts with no state assumptions after ClearState.
    void reset() {
        closed = sealed = false;
        in3dPass = false;
        inProgPass = false;
        inComputePass = false;
        activePass = null;
        activePipeline = null;
        activeComputePipeline = null;
        target = null;
        depthTarget = null;
        maxBoundVsSrv = maxBoundPsSrv = 0;
        maxBoundVsCbv = maxBoundPsCbv = 0;
        maxBoundVsSampler = maxBoundPsSampler = 0;
        maxBoundCsSrv = maxBoundCsUav = maxBoundCsCbv = maxBoundCsSampler = 0;
        clearVertexSlots();
        invalidate2DCache();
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
        inProgPass = false;
        inComputePass = false;
        activePass = null;
        activePipeline = null;
        activeComputePipeline = null;
        clearVertexSlots();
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
