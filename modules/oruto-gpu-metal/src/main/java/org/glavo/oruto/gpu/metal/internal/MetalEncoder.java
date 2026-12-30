package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.metal.internal.MetalObjc.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;

/// Encodes ordered UI and hardware Z-buffered 3D passes into one retained command buffer.
@NotNullByDefault
@SuppressWarnings("try")
final class MetalEncoder implements GPUCommandEncoder, GPU3DCapability {
    /// Owning queue.
    private final MetalDevice device;
    /// Transferred to the device on submission.
    private final MetalFrameSlot slot;
    /// Active native encoder, nil between passes and during copies.
    private MemorySegment pass = NULL;
    /// Logical attachment and viewport persist across blits.
    private @Nullable MetalTexture target;
    /// True while encoding inside a 3D depth pass.
    private boolean in3dPass;
    /// Last requested viewport.
    private @Nullable GPUViewport viewport;
    /// Clamped, half-open scissor.
    private int left, top, width, height;
    /// Binding cache reset by every encoder transition.
    private MemorySegment boundUniforms = NULL;
    /// Lifecycle guards.
    private boolean submitted, closed;

    /// Exposes the hardware Z-buffer 3D command capability.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GPU3DCapability.class ? type.cast(this) : null;
    }

    /// Reserves an isolated set of shared buffers.
    MetalEncoder(MetalDevice device) {
        this.device = device;
        try (var pool = pool()) {
            slot = new MetalFrameSlot(device);
        }
    }

    /// Validates target usage and installs the initial viewport clip.
    @Override public void beginRenderPass(GPUTexture texture, GPULoadOp load, GPUViewport vp) {
        if (closed || submitted || target != null) throw new IllegalStateException("Invalid pass");
        var image = device.texture(texture);
        if (!image.has(GPUTextureUsage.RENDER_TARGET) || vp.x() + vp.width() > image.width()
                || vp.y() + vp.height() > image.height()) throw new IllegalArgumentException("Invalid render target");
        target = image;
        viewport = vp;
        left = vp.x();
        top = vp.y();
        width = vp.width();
        height = vp.height();
        start(load);
    }

    /// Rebinds all dynamic raster state even when resuming an interrupted pass.
    private void start(GPULoadOp load) {
        try (var arena = Arena.ofConfined(); var pool = pool()) {
            var descriptor = ptr(cls("MTLRenderPassDescriptor"), "renderPassDescriptor");
            var attachments = ptr(descriptor, "colorAttachments");
            var color = ptr(attachments, "objectAtIndexedSubscript:", 0L);
            send(color, "setTexture:", Objects.requireNonNull(target).handle);
            send(color, "setLoadAction:", switch (load.action()) {
                case DONT_CARE -> 0L;
                case LOAD -> 1L;
                case CLEAR -> 2L;
            });
            send(color, "setStoreAction:", 1L);
            if (load.action() == GPULoadAction.CLEAR) {
                var c = load.clearColor().toLinearSRGB();
                double a = c.alpha();
                send(color, "setClearColor:", doubles(MetalStructs.clearColor(arena, c.c0()*a, c.c1()*a, c.c2()*a, a)));
            }
            var encoder = ptr(slot.command, "renderCommandEncoderWithDescriptor:", descriptor);
            if (encoder.address() == 0) throw device.markLost("Metal render encoder unavailable");
            pass = retain(encoder);
            boundUniforms = NULL;
            send(pass, "setViewport:", doubles(MetalStructs.viewport(arena, Objects.requireNonNull(viewport))));
            bindScissor(arena);
        }
    }

    /// Metal rejects empty clips, so draws under an empty clip are skipped instead.
    private void bindScissor(Arena arena) {
        if (width > 0 && height > 0)
            send(pass, "setScissorRect:", words(MetalStructs.scissor(arena, left, top, width, height)));
    }

    /// Intersects with the physical target using overflow-safe endpoints.
    @Override public void setScissor(int x, int y, int w, int h) {
        if (target == null || pass.address() == 0) throw new IllegalStateException("No render pass");
        left = Math.clamp(x, 0, target.width());
        top = Math.clamp(y, 0, target.height());
        width = Math.clamp((long) x + w, left, target.width()) - left;
        height = Math.clamp((long) y + h, top, target.height()) - top;
        try (var arena = Arena.ofConfined()) {
            bindScissor(arena);
        }
    }

    /// Reuses a frame-local copy matching the source dimensions and format without aliasing active operands.
    private MetalTexture copy(MetalTexture source, @Nullable MetalTexture avoid0, @Nullable MetalTexture avoid1) {
        int usage = GPUTextureUsage.SAMPLED.mask() | (source.usageMask() & GPUTextureUsage.RENDER_TARGET.mask());
        @Nullable MetalTexture result = null;
        for (int i = 0; i < slot.snapshots.size(); i++) {
            MetalTexture candidate = slot.snapshots.get(i);
            if (candidate != source && candidate != avoid0 && candidate != avoid1
                    && candidate.width() == source.width() && candidate.height() == source.height()
                    && candidate.format() == source.format() && candidate.usageMask() == usage) {
                result = candidate;
                break;
            }
        }
        if (result == null) {
            var desc = new GPUTextureDescriptor(source.width(), source.height(), source.format(), usage, "Pass snapshot");
            result = new MetalTexture(device, desc);
            device.live.remove(result);
            slot.snapshots.add(result);
        }
        try (var arena = Arena.ofConfined(); var pool = pool()) {
            var blit = ptr(slot.command, "blitCommandEncoder");
            if (blit.address() == 0) throw device.markLost("Metal blit encoder unavailable");
            try {
                source.copyTo(blit, arena, result);
            } finally {
                send(blit, "endEncoding");
            }
        }
        return result;
    }

    /// Binds fresh shared slices. Dynamic offsets avoid rebinding an unchanged uniform buffer.
    private void bindStreams(MetalBuffer data, int offset, long length, float u0, float u1, int advanced, int sampling) {
        var vp = Objects.requireNonNull(viewport);
        var stream = slot.uniforms;
        var uniform = stream.allocate(256, 256L);
        uniform.set(JAVA_FLOAT, 0, u0);
        uniform.set(JAVA_FLOAT, 4, u1);
        uniform.set(JAVA_FLOAT, 8, advanced);
        uniform.set(JAVA_FLOAT, 12, sampling);
        uniform.set(JAVA_FLOAT, 16, vp.width());
        uniform.set(JAVA_FLOAT, 20, vp.height());
        uniform.set(ValueLayout.JAVA_LONG, 24, 0L);
        if (stream.buffer == boundUniforms) {
            send(pass, "setVertexBufferOffset:atIndex:", stream.offset, 0L);
            send(pass, "setFragmentBufferOffset:atIndex:", stream.offset, 0L);
        } else {
            boundUniforms = stream.buffer;
            send(pass, "setVertexBuffer:offset:atIndex:", boundUniforms, stream.offset, 0L);
            send(pass, "setFragmentBuffer:offset:atIndex:", boundUniforms, stream.offset, 0L);
        }
        var instances = slot.instances;
        MemorySegment.copy(data.shadow, offset, instances.allocate(length), 0, length);
        send(pass, "setVertexBuffer:offset:atIndex:", instances.buffer, instances.offset, 1L);
    }

    /// Encodes the four generated strip vertices, preserving the common instance and paint ABI.
    @Override public void drawInstanced(GPUPipelineKind kind, GPUBlendState blend, GPUBuffer buffer,
            int offset, int count, int stride, @Nullable GPUTexture texture0, GPUFilterMode filter0,
            @Nullable GPUTexture texture1, GPUFilterMode filter1, float u0, float u1, float u2, float u3) {
        if (target == null || pass.address() == 0) throw new IllegalStateException("No render pass");
        if (in3dPass) throw new IllegalStateException("Cannot draw 2D inside a 3D pass");
        if (!(buffer instanceof MetalBuffer data) || data.device != device || data.closed || stride != 64 ||
                offset < 0 || count < 0 || offset + (long) count * stride > data.byteSize())
            throw new IllegalArgumentException("Invalid instance span");
        if (count == 0 || width == 0 || height == 0) return;
        int advanced = MetalBlendMapper.advanced(kind, blend);
        var source = texture0 == null ? device.dummy : device.texture(texture0);
        var aux = texture1 == null ? device.dummy : device.texture(texture1);
        int sampling = filter0 == GPUFilterMode.LINEAR ? 1 : 0;
        if (kind == GPUPipelineKind.TRIANGLE_MESH && texture0 != null) sampling |= 4 | ((int)u3 & 8);
        if (source.format() == GPUTextureFormat.RGBA16_FLOAT
                || source.format() == GPUTextureFormat.RGB10A2_UNORM
                || source.has(GPUTextureUsage.RENDER_TARGET)) sampling += 2;
        if (kind == GPUPipelineKind.GLYPH_QUAD && source.format() == GPUTextureFormat.R8_UNORM) sampling += 4;
        var backdrop = device.dummy;
        if (advanced > 0 || source == target || aux == target
                || !source.has(GPUTextureUsage.SAMPLED) || !aux.has(GPUTextureUsage.SAMPLED)) {
            end();
            if (advanced > 0 || source == target || aux == target) {
                var feedback = copy(target, source, aux);
                if (advanced > 0) backdrop = feedback;
                if (source == target) source = feedback;
                if (aux == target) aux = feedback;
            }
            if (!source.has(GPUTextureUsage.SAMPLED)) source = copy(source, aux, backdrop);
            if (!aux.has(GPUTextureUsage.SAMPLED)) aux = copy(aux, source, backdrop);
            start(GPULoadOp.load());
        }
        try (var pool = pool()) {
            var states = device.pipelines;
            send(pass, "setRenderPipelineState:", states.pipeline(kind, MetalBlendMapper.effective(kind, blend),
                    target.pixelFormat()));
            bindStreams(data, offset, (long) count * stride, u0, u1, advanced, sampling);
            send(pass, "setFragmentTexture:atIndex:", source.handle, 0L);
            send(pass, "setFragmentTexture:atIndex:", aux.handle, 1L);
            send(pass, "setFragmentTexture:atIndex:", backdrop.handle, 2L);
            send(pass, "setFragmentSamplerState:atIndex:", states.sampler(filter0), 0L);
            send(pass, "setFragmentSamplerState:atIndex:", states.sampler(filter1), 1L);
            send(pass, "drawPrimitives:vertexStart:vertexCount:instanceCount:", 4L, 0L, 4L, (long) count);
        }
    }

    /// Ends only the native pass, preserving logical state across blits.
    private void end() {
        try (var pool = pool()) {
            send(pass, "endEncoding");
        } finally {
            release(pass);
            pass = NULL;
        }
    }

    /// Makes attachment writes visible to later passes.
    @Override public void endRenderPass() {
        if (pass.address() == 0 || in3dPass) throw new IllegalStateException("No render pass");
        end();
        target = null;
        viewport = null;
    }

    // --- GPU3DCapability ---

    @Override public void begin3DPass(GPUTexture colorTarget, GPUTexture depthTarget, GPULoadOp colorLoadOp,
                                      boolean clearDepth, float clearDepthValue, GPUViewport vp) {
        if (closed || submitted || target != null) throw new IllegalStateException("Invalid 3D pass");
        var color = device.texture(colorTarget);
        var depth = device.texture(depthTarget);
        if (depth.format() != GPUTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("Depth attachment must be DEPTH32_FLOAT");
        }
        if (color.width() != depth.width() || color.height() != depth.height()) {
            throw new IllegalArgumentException("Color and depth attachment dimensions must match");
        }
        if (!color.has(GPUTextureUsage.RENDER_TARGET) || !depth.has(GPUTextureUsage.DEPTH_ATTACHMENT)) {
            throw new IllegalArgumentException("Attachments missing RENDER_TARGET or DEPTH_ATTACHMENT usage");
        }
        if (vp.x() < 0 || vp.y() < 0 || vp.width() <= 0 || vp.height() <= 0
                || (long) vp.x() + vp.width() > color.width()
                || (long) vp.y() + vp.height() > color.height()) {
            throw new IllegalArgumentException("Invalid 3D viewport");
        }
        device.pipelines.ensureMesh3D();
        target = color;
        in3dPass = true;
        viewport = vp;
        left = vp.x(); top = vp.y(); width = vp.width(); height = vp.height();
        try (var arena = Arena.ofConfined(); var pool = pool()) {
            var descriptor = ptr(cls("MTLRenderPassDescriptor"), "renderPassDescriptor");
            var colorAtt = ptr(ptr(descriptor, "colorAttachments"), "objectAtIndexedSubscript:", 0L);
            send(colorAtt, "setTexture:", color.handle);
            send(colorAtt, "setLoadAction:", switch (colorLoadOp.action()) {
                case DONT_CARE -> 0L;
                case LOAD -> 1L;
                case CLEAR -> 2L;
            });
            send(colorAtt, "setStoreAction:", 1L);
            if (colorLoadOp.action() == GPULoadAction.CLEAR) {
                var c = colorLoadOp.clearColor().toLinearSRGB();
                double a = c.alpha();
                send(colorAtt, "setClearColor:", doubles(MetalStructs.clearColor(arena, c.c0() * a, c.c1() * a, c.c2() * a, a)));
            }
            var depthAtt = ptr(descriptor, "depthAttachment");
            send(depthAtt, "setTexture:", depth.handle);
            send(depthAtt, "setLoadAction:", clearDepth ? 2L : 1L);
            send(depthAtt, "setStoreAction:", 1L);
            send(depthAtt, "setClearDepth:", (double) clearDepthValue);

            var encoder = ptr(slot.command, "renderCommandEncoderWithDescriptor:", descriptor);
            if (encoder.address() == 0) throw device.markLost("Metal 3D render encoder unavailable");
            pass = retain(encoder);
            boundUniforms = NULL;
            send(pass, "setViewport:", doubles(MetalStructs.viewport(arena, vp)));
            send(pass, "setFrontFacingWinding:", 1L); // MTLWindingCounterClockwise
            bindScissor(arena);
        }
    }

    @Override public void set3DScissor(int x, int y, int w, int h) {
        if (!in3dPass || target == null || pass.address() == 0) throw new IllegalStateException("No active 3D pass");
        setScissor(x, y, w, h);
    }

    @Override public void drawMesh3D(GPU3DPipelineKind pipeline, GPUBlendState blendState, GPUDepthState depthState,
                                     GPUCullMode cullMode, GPUTopology topology,
                                     GPUBuffer vertexBuffer, int vertexOffsetBytes, int vertexCount,
                                     @Nullable GPUBuffer indexBuffer, int indexOffsetBytes, int indexCount,
                                     GPUBuffer uniformBuffer, int uniformOffsetBytes,
                                     @Nullable GPUTexture albedoTexture, GPUFilterMode filter) {
        if (!in3dPass || target == null || pass.address() == 0) throw new IllegalStateException("No active 3D pass");
        if (!(vertexBuffer instanceof MetalBuffer vb) || vb.device != device || vb.closed) {
            throw new IllegalArgumentException("Invalid vertex buffer");
        }
        if (!(uniformBuffer instanceof MetalBuffer ub) || ub.device != device || ub.closed) {
            throw new IllegalArgumentException("Invalid uniform buffer");
        }
        if (vertexOffsetBytes < 0 || vertexCount < 0 || uniformOffsetBytes < 0
                || uniformOffsetBytes + (long) GPU3DPipelineKind.UNIFORM_SIZE_BYTES > ub.byteSize()) {
            throw new IllegalArgumentException("Buffer offset out of bounds");
        }
        long vBytes;
        @Nullable MetalBuffer ib = null;
        if (indexBuffer != null) {
            if (!(indexBuffer instanceof MetalBuffer ibVal) || ibVal.device != device || ibVal.closed) {
                throw new IllegalArgumentException("Invalid index buffer");
            }
            if (indexCount < 0 || indexOffsetBytes < 0
                    || indexOffsetBytes + (long) indexCount * GPU3DPipelineKind.INDEX_STRIDE_BYTES > ibVal.byteSize()) {
                throw new IllegalArgumentException("Index span out of bounds");
            }
            if (indexCount == 0 || width == 0 || height == 0) return;
            if (vertexOffsetBytes > vb.byteSize()) throw new IllegalArgumentException("Vertex offset out of bounds");
            ib = ibVal;
            vBytes = vb.byteSize() - vertexOffsetBytes;
        } else {
            vBytes = (long) vertexCount * GPU3DPipelineKind.VERTEX_STRIDE_BYTES;
            if (vertexOffsetBytes + vBytes > vb.byteSize()) {
                throw new IllegalArgumentException("Vertex span out of bounds");
            }
            if (vertexCount == 0 || width == 0 || height == 0) return;
        }
        try (var pool = pool()) {
            var states = device.pipelines;
            send(pass, "setRenderPipelineState:", states.pipeline3D(pipeline, blendState, target.pixelFormat()));
            send(pass, "setDepthStencilState:", states.depthState(depthState));
            send(pass, "setCullMode:", switch (cullMode) {
                case NONE -> 0L;
                case FRONT -> 1L;
                case BACK -> 2L;
            });

            var uSlice = slot.uniforms.allocate(GPU3DPipelineKind.UNIFORM_SIZE_BYTES, 256L);
            MemorySegment.copy(ub.shadow, uniformOffsetBytes, uSlice, 0, GPU3DPipelineKind.UNIFORM_SIZE_BYTES);
            send(pass, "setVertexBuffer:offset:atIndex:", slot.uniforms.buffer, slot.uniforms.offset, 0L);
            send(pass, "setFragmentBuffer:offset:atIndex:", slot.uniforms.buffer, slot.uniforms.offset, 0L);

            var vSlice = slot.instances.allocate(vBytes, 16L);
            MemorySegment.copy(vb.shadow, vertexOffsetBytes, vSlice, 0, vBytes);
            send(pass, "setVertexBuffer:offset:atIndex:", slot.instances.buffer, slot.instances.offset, 1L);

            var tex = albedoTexture == null ? device.dummy : device.texture(albedoTexture);
            send(pass, "setFragmentTexture:atIndex:", tex.handle, 0L);
            send(pass, "setFragmentSamplerState:atIndex:", states.sampler(filter), 0L);

            long prim = topology == GPUTopology.LINES ? 1L : 3L;
            if (ib != null) {
                long iBytes = (long) indexCount * GPU3DPipelineKind.INDEX_STRIDE_BYTES;
                var iSlice = slot.instances.allocate(iBytes, 16L);
                MemorySegment.copy(ib.shadow, indexOffsetBytes, iSlice, 0, iBytes);
                send(pass, "drawIndexedPrimitives:indexCount:indexType:indexBuffer:indexBufferOffset:",
                        prim, (long) indexCount, 1L /* MTLIndexTypeUInt32 */,
                        slot.instances.buffer, slot.instances.offset);
            } else {
                send(pass, "drawPrimitives:vertexStart:vertexCount:", prim, 0L, (long) vertexCount);
            }
        }
    }

    @Override public void end3DPass() {
        if (!in3dPass || pass.address() == 0) throw new IllegalStateException("No active 3D pass");
        end();
        target = null;
        in3dPass = false;
        viewport = null;
    }

    /// Transfers ownership of the frame storage to the pending queue.
    MetalFrameSlot submit() {
        if (closed || submitted || target != null) throw new IllegalStateException("Invalid frame submission");
        try (var pool = pool()) {
            send(slot.command, "commit");
            submitted = true;
            return slot;
        }
    }

    /// Cancels unfinished work without releasing storage owned by the queue.
    @Override public void close() {
        if (closed) return;
        closed = true;
        try {
            if (pass.address() != 0) end();
        } finally {
            if (!submitted) slot.close();
            device.finish(this);
        }
    }
}
