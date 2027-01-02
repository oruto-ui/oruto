package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.metal.internal.MetalObjc.*;
import static java.lang.foreign.MemorySegment.NULL;

/// Encodes ordered UI, hardware Z-buffered 3D, and programmable render passes into one retained command buffer.
@NotNullByDefault
@SuppressWarnings("try")
final class MetalEncoder implements GPUCommandEncoder, GPU3DCapability, GPUProgrammableEncoder {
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
    /// True while encoding inside a programmable render pass.
    private boolean inProgrammablePass;
    /// True while encoding inside a compute pass.
    private boolean inComputePass;
    /// Active programmable render pass descriptor, or {@code null} outside a programmable pass.
    private @Nullable GPURenderPassDescriptor programmablePass;
    /// Active attachment dimensions for clamping scissor rects during programmable passes (including depth-only).
    private int passWidth, passHeight;
    /// Active programmable pipeline inside the current pass.
    private @Nullable MetalRenderPipeline activePipeline;
    /// Active compute pipeline inside the current compute pass.
    private @Nullable MetalComputePipeline activeComputePipeline;
    /// Bound programmable bind groups indexed by group slot.
    private final @Nullable MetalBindGroup[] boundGroups;
    /// Dynamic uniform buffer offsets corresponding to {@link #boundGroups}.
    private final int @Nullable [][] boundDynamicOffsets;
    /// Bound compute bind groups indexed by group slot.
    private final @Nullable MetalBindGroup[] boundComputeGroups;
    /// Dynamic uniform buffer offsets corresponding to {@link #boundComputeGroups}.
    private final int @Nullable [][] boundComputeDynamicOffsets;
    /// Bound programmable vertex/instance buffers indexed by logical slot.
    private final @Nullable MetalBuffer[] boundVertexBuffers =
            new MetalBuffer[MetalProgrammableMappings.MAX_VERTEX_BUFFER_SLOTS];
    /// Byte offsets corresponding to {@link #boundVertexBuffers}.
    private final long[] boundVertexOffsets = new long[MetalProgrammableMappings.MAX_VERTEX_BUFFER_SLOTS];
    /// Active 32-bit unsigned index buffer for programmable indexed draws.
    private @Nullable MetalBuffer activeIndexBuffer;
    /// Byte offset into {@link #activeIndexBuffer}.
    private long activeIndexOffset;
    /// Last requested viewport.
    private @Nullable GPUViewport viewport;
    /// Clamped, half-open scissor.
    private int left, top, width, height;
    /// Binding cache reset by every encoder transition.
    private MemorySegment boundUniforms = NULL;
    /// Lifecycle guards.
    private boolean submitted, closed;

    /// Exposes the hardware Z-buffer 3D and programmable render pass command capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GPU3DCapability.class || type == GPUProgrammableEncoder.class ? type.cast(this) : null;
    }

    /// Reserves an isolated set of shared buffers.
    MetalEncoder(MetalDevice device) {
        this.device = device;
        int maxGroups = device.capabilities().maxBindGroups();
        this.boundGroups = new MetalBindGroup[maxGroups];
        this.boundDynamicOffsets = new int[maxGroups][];
        this.boundComputeGroups = new MetalBindGroup[maxGroups];
        this.boundComputeDynamicOffsets = new int[maxGroups][];
        try (var pool = pool()) {
            slot = new MetalFrameSlot(device);
        }
    }

    /// Validates target usage and installs the initial viewport clip.
    @Override public void beginRenderPass(GPUTexture texture, GPULoadOp load, GPUViewport vp) {
        if (closed || submitted || target != null || inProgrammablePass || inComputePass) {
            throw new IllegalStateException("Invalid pass");
        }
        var image = device.texture(texture);
        if ((image.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) == 0) {
            throw new IllegalArgumentException("Texture lacks RENDER_TARGET usage");
        }
        GPUCommandValidation.validateViewport(image, vp);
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
        int maxW;
        int maxH;
        if (inProgrammablePass && pass.address() != 0) {
            maxW = passWidth;
            maxH = passHeight;
        } else if (target != null && pass.address() != 0) {
            maxW = target.width();
            maxH = target.height();
        } else {
            throw new IllegalStateException("No render pass");
        }
        left = Math.clamp(x, 0, maxW);
        top = Math.clamp(y, 0, maxH);
        width = Math.clamp((long) x + w, left, maxW) - left;
        height = Math.clamp((long) y + h, top, maxH) - top;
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
        GPUCommandValidation.packFrameUniforms(
                uniform, 0, u0, u1, advanced, sampling, vp.width(), vp.height());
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
        if (inProgrammablePass || target == null || pass.address() == 0) throw new IllegalStateException("No render pass");
        if (!(buffer instanceof MetalBuffer data) || data.device != device || data.closed) {
            throw new IllegalArgumentException("Invalid instance buffer");
        }
        GPUCommandValidation.validateInstanceSpan(in3dPass, data.byteSize(), offset, count, stride);
        if (count == 0 || width == 0 || height == 0) return;
        int advanced = GPUCommandValidation.resolveAdvancedBlend(kind, blend);
        var source = texture0 == null ? device.dummy : device.texture(texture0);
        var aux = texture1 == null ? device.dummy : device.texture(texture1);
        int sampling = GPUCommandValidation.computeSamplingFlags(kind, texture0, filter0, u3);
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
            send(pass, "setRenderPipelineState:", states.pipeline(kind, GPUCommandValidation.effectiveBlend(kind, blend),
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
        if (pass.address() == 0 || in3dPass || inProgrammablePass || inComputePass) {
            throw new IllegalStateException("No render pass");
        }
        end();
        target = null;
        viewport = null;
    }

    // --- GPU3DCapability ---

    @Override public void begin3DPass(GPUTexture colorTarget, GPUTexture depthTarget, GPULoadOp colorLoadOp,
                                      boolean clearDepth, float clearDepthValue, GPUViewport vp) {
        if (closed || submitted || target != null || inProgrammablePass || inComputePass) {
            throw new IllegalStateException("Invalid 3D pass");
        }
        var color = device.texture(colorTarget);
        var depth = device.texture(depthTarget);
        GPUCommandValidation.validate3DPassAttachments(color, depth);
        GPUCommandValidation.validateViewport(color, vp);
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
        if (indexBuffer != null && (!(indexBuffer instanceof MetalBuffer index)
                || index.device != device || index.closed)) {
            throw new IllegalArgumentException("Invalid index buffer");
        }
        @Nullable MetalBuffer ib = (MetalBuffer) indexBuffer;
        long vBytes = GPUCommandValidation.validate3DMeshBounds(vb, vertexOffsetBytes, vertexCount,
                ib, indexOffsetBytes, indexCount, ub, uniformOffsetBytes);
        if (vBytes == 0 || width == 0 || height == 0) return;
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

    // --- GPUProgrammableEncoder ---

    /// Starts a programmable render pass supporting MRT color attachments and/or a depth-only attachment.
    @Override public void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor) {
        if (closed || submitted || target != null || inProgrammablePass || inComputePass) {
            throw new IllegalStateException("Invalid programmable render pass");
        }
        GPUProgrammableValidation.validateRenderPass(device.capabilities(), descriptor);
        var colorAttachments = descriptor.colorAttachments();
        @Nullable GPUDepthAttachment depthAttachment = descriptor.depthAttachment();
        for (var color : colorAttachments) {
            device.texture(color.texture());
        }
        if (depthAttachment != null) {
            device.texture(depthAttachment.texture());
        }
        var reference = colorAttachments.isEmpty()
                ? Objects.requireNonNull(depthAttachment).texture()
                : colorAttachments.getFirst().texture();
        var vp = descriptor.viewport();
        passWidth = reference.width();
        passHeight = reference.height();
        viewport = vp;
        left = vp.x();
        top = vp.y();
        width = vp.width();
        height = vp.height();
        programmablePass = descriptor;
        inProgrammablePass = true;
        clearProgrammableBindings();

        try (var arena = Arena.ofConfined(); var pool = pool()) {
            var passDesc = ptr(cls("MTLRenderPassDescriptor"), "renderPassDescriptor");
            var nativeColors = ptr(passDesc, "colorAttachments");
            for (int i = 0; i < colorAttachments.size(); i++) {
                var color = colorAttachments.get(i);
                var nativeColor = ptr(nativeColors, "objectAtIndexedSubscript:", (long) i);
                var tex = device.texture(color.texture());
                send(nativeColor, "setTexture:", tex.handle);
                send(nativeColor, "setLoadAction:", MetalProgrammableMappings.loadAction(color.loadOp().action()));
                send(nativeColor, "setStoreAction:", MetalProgrammableMappings.storeAction(color.storeOp()));
                if (color.loadOp().action() == GPULoadAction.CLEAR) {
                    var c = color.clearColor().toLinearSRGB();
                    double a = c.alpha();
                    send(nativeColor, "setClearColor:",
                            doubles(MetalStructs.clearColor(arena, c.c0() * a, c.c1() * a, c.c2() * a, a)));
                }
            }
            if (depthAttachment != null) {
                var nativeDepth = ptr(passDesc, "depthAttachment");
                var depthTex = device.texture(depthAttachment.texture());
                send(nativeDepth, "setTexture:", depthTex.handle);
                send(nativeDepth, "setLoadAction:",
                        MetalProgrammableMappings.loadAction(depthAttachment.loadOp().action()));
                send(nativeDepth, "setStoreAction:", MetalProgrammableMappings.storeAction(depthAttachment.storeOp()));
                send(nativeDepth, "setClearDepth:", (double) depthAttachment.clearDepth());
            }

            var encoder = ptr(slot.command, "renderCommandEncoderWithDescriptor:", passDesc);
            if (encoder.address() == 0) {
                throw device.markLost("Metal programmable render encoder unavailable");
            }
            pass = retain(encoder);
            boundUniforms = NULL;
            send(pass, "setViewport:", doubles(MetalStructs.viewport(arena, vp)));
            send(pass, "setFrontFacingWinding:", MetalProgrammableMappings.WINDING_COUNTER_CLOCKWISE);
            bindScissor(arena);
        }
    }

    /// Binds a validated programmable pipeline and its matching depth-stencil and culling state.
    @Override public void setPipeline(GPURenderPipeline pipeline) {
        if (!inProgrammablePass || pass.address() == 0 || programmablePass == null) {
            throw new IllegalStateException("No active programmable render pass");
        }
        var metalPipeline = device.renderPipeline(pipeline);
        GPUProgrammableValidation.validatePipelineCompatibility(
                device.capabilities(), programmablePass, metalPipeline.descriptor());
        activePipeline = metalPipeline;
        try (var ignored = pool()) {
            send(pass, "setRenderPipelineState:", metalPipeline.pipelineState);
            send(pass, "setDepthStencilState:", metalPipeline.depthStencilState);
            send(pass, "setCullMode:", MetalProgrammableMappings.cullMode(metalPipeline.descriptor().cullMode()));
        }
    }

    /// Records a validated bind group and optional dynamic uniform buffer offsets for draw-time binding.
    @Override public void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        if (!inProgrammablePass || pass.address() == 0) {
            throw new IllegalStateException("No active programmable render pass");
        }
        if (activePipeline == null) {
            throw new IllegalStateException("No active programmable pipeline");
        }
        var metalGroup = device.bindGroup(group);
        GPUProgrammableValidation.validateBindGroup(
                device.capabilities(), activePipeline.descriptor(), groupIndex, metalGroup, dynamicOffsets);
        boundGroups[groupIndex] = metalGroup;
        boundDynamicOffsets[groupIndex] = dynamicOffsets.length == 0 ? null : dynamicOffsets.clone();
    }

    /// Records a validated vertex or instance buffer binding at {@code slot}.
    @Override public void setVertexBuffer(int slotIndex, GPUBuffer buffer, long offsetBytes) {
        if (!inProgrammablePass || pass.address() == 0) {
            throw new IllegalStateException("No active programmable render pass");
        }
        if (activePipeline == null) {
            throw new IllegalStateException("No active programmable pipeline");
        }
        var metalBuffer = device.buffer(buffer);
        GPUProgrammableValidation.validateVertexBuffer(activePipeline.descriptor(), slotIndex, metalBuffer, offsetBytes);
        MetalProgrammableMappings.vertexBufferIndex(slotIndex);
        boundVertexBuffers[slotIndex] = metalBuffer;
        boundVertexOffsets[slotIndex] = offsetBytes;
    }

    /// Records a validated 32-bit unsigned index buffer for subsequent indexed draws.
    @Override public void setIndexBuffer(GPUBuffer buffer, long offsetBytes) {
        if (!inProgrammablePass || pass.address() == 0) {
            throw new IllegalStateException("No active programmable render pass");
        }
        var metalBuffer = device.buffer(buffer);
        GPUProgrammableValidation.validateIndexBuffer(metalBuffer, offsetBytes);
        activeIndexBuffer = metalBuffer;
        activeIndexOffset = offsetBytes;
    }

    /// Encodes a non-indexed programmable draw call.
    @Override public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {
        if (!inProgrammablePass || pass.address() == 0) {
            throw new IllegalStateException("No active programmable render pass");
        }
        var pipeline = activePipeline;
        if (pipeline == null) {
            throw new IllegalStateException("No active programmable pipeline");
        }
        GPUProgrammableValidation.validateDraw(vertexCount, instanceCount, firstVertex, firstInstance);
        if (vertexCount == 0 || instanceCount == 0 || width == 0 || height == 0) {
            return;
        }
        try (var ignored = pool()) {
            bindProgrammableResources(pipeline, vertexCount, instanceCount, firstVertex, firstInstance, false);
            long prim = MetalProgrammableMappings.primitiveType(pipeline.descriptor().topology());
            send(pass, "drawPrimitives:vertexStart:vertexCount:instanceCount:baseInstance:",
                    prim, (long) firstVertex, (long) vertexCount, (long) instanceCount, (long) firstInstance);
        }
    }

    /// Encodes a 32-bit unsigned indexed programmable draw call.
    @Override public void drawIndexed(
            int indexCount,
            int instanceCount,
            int firstIndex,
            int baseVertex,
            int firstInstance
    ) {
        if (!inProgrammablePass || pass.address() == 0) {
            throw new IllegalStateException("No active programmable render pass");
        }
        var pipeline = activePipeline;
        if (pipeline == null) {
            throw new IllegalStateException("No active programmable pipeline");
        }
        GPUProgrammableValidation.validateDrawIndexed(indexCount, instanceCount, firstIndex, baseVertex, firstInstance);
        var indexBuffer = activeIndexBuffer;
        if (indexBuffer == null || indexBuffer.closed) {
            throw new IllegalStateException("No active index buffer");
        }
        long startByte = activeIndexOffset + (long) firstIndex * GPU3DPipelineKind.INDEX_STRIDE_BYTES;
        long indexBytes = (long) indexCount * GPU3DPipelineKind.INDEX_STRIDE_BYTES;
        if (startByte < 0 || indexBytes < 0 || indexBytes > indexBuffer.byteSize() - startByte) {
            throw new IllegalArgumentException(
                    "Index draw range [" + startByte + ", " + startByte + " + " + indexBytes
                            + ") exceeds index buffer byteSize " + indexBuffer.byteSize());
        }
        if (indexCount == 0 || instanceCount == 0 || width == 0 || height == 0) {
            return;
        }
        try (var ignored = pool()) {
            bindProgrammableResources(pipeline, 0, instanceCount, 0, firstInstance, true);
            var indexSlice = slot.instances.allocate(indexBytes, 16L);
            MemorySegment.copy(indexBuffer.shadow, startByte, indexSlice, 0L, indexBytes);
            long prim = MetalProgrammableMappings.primitiveType(pipeline.descriptor().topology());
            send(pass, "drawIndexedPrimitives:indexCount:indexType:indexBuffer:indexBufferOffset:"
                            + "instanceCount:baseVertex:baseInstance:",
                    prim, (long) indexCount, MetalProgrammableMappings.INDEX_TYPE_UINT32,
                    slot.instances.buffer, slot.instances.offset,
                    (long) instanceCount, (long) baseVertex, (long) firstInstance);
        }
    }

    /// Ends the current programmable render pass and clears per-pass bindings.
    @Override public void endProgrammableRenderPass() {
        if (!inProgrammablePass || pass.address() == 0) {
            throw new IllegalStateException("No active programmable render pass");
        }
        end();
        inProgrammablePass = false;
        programmablePass = null;
        viewport = null;
        passWidth = 0;
        passHeight = 0;
        clearProgrammableBindings();
    }

    /// Resets transient programmable pipeline, bind-group, vertex, and index state.
    private void clearProgrammableBindings() {
        activePipeline = null;
        Arrays.fill(boundGroups, null);
        Arrays.fill(boundDynamicOffsets, null);
        Arrays.fill(boundVertexBuffers, null);
        Arrays.fill(boundVertexOffsets, 0L);
        activeIndexBuffer = null;
        activeIndexOffset = 0L;
    }

    /// Uploads snapshot slices and binds all bind-group resources and vertex/instance streams for one draw.
    private void bindProgrammableResources(
            MetalRenderPipeline pipeline,
            int vertexCount,
            int instanceCount,
            int firstVertex,
            int firstInstance,
            boolean indexed
    ) {
        var pipelineDesc = pipeline.descriptor();
        boolean hasFragment = pipelineDesc.fragmentShader() != null;
        var slotLayout = pipeline.slotLayout;
        int groupCount = slotLayout.groups().size();
        for (int g = 0; g < groupCount; g++) {
            @Nullable MetalBindGroup group = boundGroups[g];
            if (group == null || group.closed) {
                throw new IllegalStateException("Bind group " + g + " is not bound or has been closed");
            }
            int @Nullable [] dynamicOffsets = boundDynamicOffsets[g];
            for (var mapping : slotLayout.groups().get(g)) {
                @Nullable GPUBindGroupEntry entry = group.entry(mapping.binding());
                if (entry == null) {
                    throw new IllegalStateException(
                            "Missing binding " + mapping.binding() + " in bind group " + g);
                }
                boolean vertexVisible = (mapping.stageMask() & GPUShaderStage.VERTEX.mask()) != 0;
                boolean fragmentVisible = hasFragment
                        && (mapping.stageMask() & GPUShaderStage.FRAGMENT.mask()) != 0;
                if (!vertexVisible && !fragmentVisible) {
                    continue;
                }
                long metalIndex = mapping.metalIndex();
                switch (entry) {
                    case GPUBindGroupEntry.BufferBinding bb -> {
                        var buf = device.buffer(bb.buffer());
                        int dynOffset = mapping.dynamicOffsetIndex() >= 0
                                && dynamicOffsets != null
                                && mapping.dynamicOffsetIndex() < dynamicOffsets.length
                                ? dynamicOffsets[mapping.dynamicOffsetIndex()]
                                : 0;
                        long effectiveOffset = bb.offsetBytes() + dynOffset;
                        long copyLen = bb.sizeBytes();
                        if (effectiveOffset < 0 || copyLen > buf.byteSize() - effectiveOffset) {
                            throw new IllegalArgumentException(
                                    "Buffer binding range [" + effectiveOffset + ", " + effectiveOffset + " + "
                                            + copyLen + ") exceeds buffer byteSize " + buf.byteSize());
                        }
                        if (buf.hasNativeBuffer()) {
                            // Bind persistent MTLBuffer directly so prior compute writes are visible in the same frame.
                            if (vertexVisible) {
                                send(pass, "setVertexBuffer:offset:atIndex:", buf.nativeBuffer, effectiveOffset, metalIndex);
                            }
                            if (fragmentVisible) {
                                send(pass, "setFragmentBuffer:offset:atIndex:", buf.nativeBuffer, effectiveOffset, metalIndex);
                            }
                        } else {
                            var slice = slot.uniforms.allocate(copyLen,
                                    MetalProgrammableMappings.MIN_UNIFORM_BUFFER_OFFSET_ALIGNMENT);
                            MemorySegment.copy(buf.shadow, effectiveOffset, slice, 0L, copyLen);
                            if (vertexVisible) {
                                send(pass, "setVertexBuffer:offset:atIndex:",
                                        slot.uniforms.buffer, slot.uniforms.offset, metalIndex);
                            }
                            if (fragmentVisible) {
                                send(pass, "setFragmentBuffer:offset:atIndex:",
                                        slot.uniforms.buffer, slot.uniforms.offset, metalIndex);
                            }
                        }
                    }
                    case GPUBindGroupEntry.TextureBinding tb -> {
                        var tex = device.texture(tb.texture());
                        if (vertexVisible) {
                            send(pass, "setVertexTexture:atIndex:", tex.handle, metalIndex);
                        }
                        if (fragmentVisible) {
                            send(pass, "setFragmentTexture:atIndex:", tex.handle, metalIndex);
                        }
                    }
                    case GPUBindGroupEntry.SamplerBinding sb -> {
                        var sampler = device.sampler(sb.sampler());
                        if (vertexVisible) {
                            send(pass, "setVertexSamplerState:atIndex:", sampler.handle, metalIndex);
                        }
                        if (fragmentVisible) {
                            send(pass, "setFragmentSamplerState:atIndex:", sampler.handle, metalIndex);
                        }
                    }
                }
            }
        }

        var vertexLayouts = pipelineDesc.vertexLayouts();
        for (int s = 0; s < vertexLayouts.size(); s++) {
            @Nullable MetalBuffer vb = boundVertexBuffers[s];
            if (vb == null || vb.closed) {
                throw new IllegalStateException("Vertex buffer slot " + s + " is not bound or has been closed");
            }
            var layout = vertexLayouts.get(s);
            long offset = boundVertexOffsets[s];
            long available = vb.byteSize() - offset;
            long copyLen;
            if (layout.stepMode() == GPUVertexStepMode.INSTANCE) {
                copyLen = Math.min(available, ((long) firstInstance + instanceCount) * layout.strideBytes());
            } else if (!indexed) {
                copyLen = Math.min(available, ((long) firstVertex + vertexCount) * layout.strideBytes());
            } else {
                copyLen = available;
            }
            long metalIndex = MetalProgrammableMappings.vertexBufferIndex(s);
            if (copyLen > 0) {
                var slice = slot.instances.allocate(copyLen, 16L);
                MemorySegment.copy(vb.shadow, offset, slice, 0L, copyLen);
                send(pass, "setVertexBuffer:offset:atIndex:",
                        slot.instances.buffer, slot.instances.offset, metalIndex);
                if (s == pipeline.firstInstanceSlot) {
                    // Bind the first INSTANCE stream at buffer(1) as well so MSLEmitter shaders work seamlessly.
                    send(pass, "setVertexBuffer:offset:atIndex:",
                            slot.instances.buffer, slot.instances.offset,
                            (long) MetalProgrammableMappings.INSTANCE_DIRECT_BUFFER_INDEX);
                }
            }
        }
    }

    /// Starts a Metal compute command encoder for subsequent dispatches.
    @Override public void beginComputePass(String label) {
        Objects.requireNonNull(label, "label");
        GPUProgrammableValidation.validateComputeSupport(device.capabilities());
        if (closed || submitted || target != null || inProgrammablePass || inComputePass) {
            throw new IllegalStateException("Invalid compute pass");
        }
        inComputePass = true;
        clearComputeBindings();
        try (var ignored = pool()) {
            var encoder = ptr(slot.command, "computeCommandEncoder");
            if (encoder.address() == 0) {
                inComputePass = false;
                throw device.markLost("Metal compute encoder unavailable");
            }
            pass = retain(encoder);
            if (!label.isEmpty()) {
                send(pass, "setLabel:", string(label));
            }
        }
    }

    /// Binds a validated compute pipeline and resets bound compute groups for the new layout.
    @Override public void setComputePipeline(GPUComputePipeline pipeline) {
        if (!inComputePass || pass.address() == 0) {
            throw new IllegalStateException("No active compute pass");
        }
        var metalPipeline = device.computePipeline(pipeline);
        activeComputePipeline = metalPipeline;
        Arrays.fill(boundComputeGroups, null);
        Arrays.fill(boundComputeDynamicOffsets, null);
        try (var ignored = pool()) {
            send(pass, "setComputePipelineState:", metalPipeline.pipelineState);
        }
    }

    /// Records a validated compute bind group and optional dynamic uniform offsets for dispatch-time binding.
    @Override public void setComputeBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        if (!inComputePass || pass.address() == 0) {
            throw new IllegalStateException("No active compute pass");
        }
        var pipeline = activeComputePipeline;
        if (pipeline == null) {
            throw new IllegalStateException("No active compute pipeline");
        }
        var metalGroup = device.bindGroup(group);
        GPUProgrammableValidation.validateComputeBindGroup(
                device.capabilities(), pipeline.descriptor(), groupIndex, metalGroup, dynamicOffsets);
        boundComputeGroups[groupIndex] = metalGroup;
        boundComputeDynamicOffsets[groupIndex] = dynamicOffsets.length == 0 ? null : dynamicOffsets.clone();
    }

    /// Encodes a 3D compute workgroup dispatch using the active pipeline's threadgroup size.
    @Override public void dispatchWorkgroups(int x, int y, int z) {
        if (!inComputePass || pass.address() == 0) {
            throw new IllegalStateException("No active compute pass");
        }
        var pipeline = activeComputePipeline;
        if (pipeline == null) {
            throw new IllegalStateException("No active compute pipeline");
        }
        GPUProgrammableValidation.validateDispatch(x, y, z);
        if (x == 0 || y == 0 || z == 0) {
            return;
        }
        try (var arena = Arena.ofConfined(); var ignored = pool()) {
            bindComputeResources(pipeline);
            var threadgroups = words(MetalStructs.size(arena, x, y, z));
            var threadsPerGroup = words(MetalStructs.size(
                    arena, pipeline.workgroupSizeX(), pipeline.workgroupSizeY(), pipeline.workgroupSizeZ()));
            send(pass, "dispatchThreadgroups:threadsPerThreadgroup:", threadgroups, threadsPerGroup);
        }
    }

    /// Ends the active compute pass and clears per-pass compute bindings.
    @Override public void endComputePass() {
        if (!inComputePass || pass.address() == 0) {
            throw new IllegalStateException("No active compute pass");
        }
        end();
        inComputePass = false;
        clearComputeBindings();
    }

    /// Inserts a buffer and texture memory barrier when inside an active compute encoder.
    /// Between separate encoders Metal command buffers automatically track resource hazards.
    @Override public void memoryBarrier(GPUBarrierScope scope) {
        Objects.requireNonNull(scope, "scope");
        if (inComputePass && pass.address() != 0) {
            try (var ignored = pool()) {
                if (responds(pass, "memoryBarrierWithScope:")) {
                    send(pass, "memoryBarrierWithScope:", MetalProgrammableMappings.barrierScope(scope));
                }
            }
        }
    }

    /// Resets transient compute pipeline and bind-group state.
    private void clearComputeBindings() {
        activeComputePipeline = null;
        Arrays.fill(boundComputeGroups, null);
        Arrays.fill(boundComputeDynamicOffsets, null);
    }

    /// Binds compute resources to the active {@code MTLComputeCommandEncoder} matching {@code MSLEmitter} slots.
    private void bindComputeResources(MetalComputePipeline pipeline) {
        var slotLayout = pipeline.slotLayout;
        int groupCount = slotLayout.groups().size();
        for (int g = 0; g < groupCount; g++) {
            @Nullable MetalBindGroup group = boundComputeGroups[g];
            if (group == null || group.closed) {
                throw new IllegalStateException("Compute bind group " + g + " is not bound or has been closed");
            }
            int @Nullable [] dynamicOffsets = boundComputeDynamicOffsets[g];
            for (var mapping : slotLayout.groups().get(g)) {
                @Nullable GPUBindGroupEntry entry = group.entry(mapping.binding());
                if (entry == null) {
                    throw new IllegalStateException(
                            "Missing binding " + mapping.binding() + " in compute bind group " + g);
                }
                if ((mapping.stageMask() & GPUShaderStage.COMPUTE.mask()) == 0) {
                    continue;
                }
                long metalIndex = mapping.metalIndex();
                switch (entry) {
                    case GPUBindGroupEntry.BufferBinding bb -> {
                        var buf = device.buffer(bb.buffer());
                        int dynOffset = mapping.dynamicOffsetIndex() >= 0
                                && dynamicOffsets != null
                                && mapping.dynamicOffsetIndex() < dynamicOffsets.length
                                ? dynamicOffsets[mapping.dynamicOffsetIndex()]
                                : 0;
                        long effectiveOffset = bb.offsetBytes() + dynOffset;
                        long copyLen = bb.sizeBytes();
                        if (effectiveOffset < 0 || copyLen > buf.byteSize() - effectiveOffset) {
                            throw new IllegalArgumentException(
                                    "Buffer binding range [" + effectiveOffset + ", " + effectiveOffset + " + "
                                            + copyLen + ") exceeds buffer byteSize " + buf.byteSize());
                        }
                        if (mapping.type() == GPUBindingType.STORAGE_BUFFER && !buf.hasNativeBuffer()) {
                            throw new IllegalArgumentException(
                                    "Writable STORAGE_BUFFER binding requires GPUBufferUsage.STORAGE");
                        }
                        if (buf.hasNativeBuffer()) {
                            // Bind persistent MTLBuffer directly so compute writes survive into later passes.
                            send(pass, "setBuffer:offset:atIndex:", buf.nativeBuffer, effectiveOffset, metalIndex);
                        } else {
                            long align = mapping.type() == GPUBindingType.READ_ONLY_STORAGE_BUFFER
                                    ? 16L
                                    : MetalProgrammableMappings.MIN_UNIFORM_BUFFER_OFFSET_ALIGNMENT;
                            var slice = slot.uniforms.allocate(copyLen, align);
                            MemorySegment.copy(buf.shadow, effectiveOffset, slice, 0L, copyLen);
                            send(pass, "setBuffer:offset:atIndex:",
                                    slot.uniforms.buffer, slot.uniforms.offset, metalIndex);
                        }
                    }
                    case GPUBindGroupEntry.TextureBinding tb -> {
                        var tex = device.texture(tb.texture());
                        send(pass, "setTexture:atIndex:", tex.handle, metalIndex);
                    }
                    case GPUBindGroupEntry.SamplerBinding sb -> {
                        var sampler = device.sampler(sb.sampler());
                        send(pass, "setSamplerState:atIndex:", sampler.handle, metalIndex);
                    }
                }
            }
        }
    }

    /// Transfers ownership of the frame storage to the pending queue.
    MetalFrameSlot submit() {
        if (closed || submitted || target != null || inProgrammablePass || inComputePass) {
            throw new IllegalStateException("Invalid frame submission");
        }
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
