package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One ordered sequence of browser 2D, hardware Z-buffered 3D, and programmable render passes.
@NotNullByDefault
final class WebGPUCommandEncoder implements GPUCommandEncoder, GPU3DCapability, GPUProgrammableEncoder {
    /// Generation owning every referenced handle.
    private final WebGPUDevice device;
    /// Pass nesting state.
    boolean inPass;
    /// Whether the active pass is a 3D depth pass.
    private boolean in3dPass;
    /// Whether the active pass is a programmable render pass.
    private boolean inProgrammablePass;
    /// Whether the active pass is a compute pass.
    private boolean inComputePass;
    /// Active programmable render pass descriptor for pipeline and draw validation.
    private @Nullable GPURenderPassDescriptor activePass;
    /// Active programmable pipeline bound inside the current programmable render pass.
    private @Nullable WebGPURenderPipeline activePipeline;
    /// Active compute pipeline bound inside the current compute pass.
    private @Nullable WebGPUComputePipeline activeComputePipeline;
    /// Active render target dimensions used for scissor clamping.
    private int targetWidth, targetHeight;
    /// True when the clamped scissor rectangle is empty so draws can be skipped cleanly.
    private boolean scissorEmpty;
    /// Reused scratch array for zero-allocation scissor clamping.
    private final int[] scissorScratch = new int[4];
    /// Submission or cancellation permanently ends recording.
    boolean ended;

    /// Exposes the hardware Z-buffer 3D and programmable render pass capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == GPU3DCapability.class || type == GPUProgrammableEncoder.class) {
            return type.cast(this);
        }
        return null;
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
        if (inComputePass) {
            throw new IllegalStateException("Cannot call setScissor inside a compute pass");
        }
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
        if (inProgrammablePass) {
            throw new IllegalStateException("Cannot call drawInstanced inside a programmable render pass");
        }
        if (inComputePass) {
            throw new IllegalStateException("Cannot call drawInstanced inside a compute pass");
        }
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
        if (inProgrammablePass) throw new IllegalStateException("Expected endProgrammableRenderPass");
        if (inComputePass) throw new IllegalStateException("Expected endComputePass");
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

    /// Requires an active programmable render pass before encoding programmable commands.
    private void requireProgrammablePass() {
        require(true);
        if (!inProgrammablePass) {
            throw new IllegalStateException("No active programmable render pass");
        }
    }

    /// Starts a programmable render pass with MRT color attachments and/or a depth attachment.
    @Override public void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor) {
        require(false);
        GPUProgrammableValidation.validateRenderPass(device.capabilities(), descriptor);
        var colorAttachments = descriptor.colorAttachments();
        int[] colorIds = new int[colorAttachments.size()];
        for (int i = 0; i < colorAttachments.size(); i++) {
            var tex = colorAttachments.get(i).texture();
            if (!(tex instanceof WebGPUTexture webTexture)) {
                throw new IllegalArgumentException("Foreign color attachment texture at index " + i);
            }
            colorIds[i] = webTexture.handle(device);
        }
        var depthAttachment = descriptor.depthAttachment();
        int depthId = 0;
        if (depthAttachment != null) {
            if (!(depthAttachment.texture() instanceof WebGPUTexture webDepth)) {
                throw new IllegalArgumentException("Foreign depth attachment texture");
            }
            depthId = webDepth.handle(device);
        }

        var commands = device.commands.op(26).word(colorAttachments.size());
        for (int i = 0; i < colorAttachments.size(); i++) {
            var attachment = colorAttachments.get(i);
            var c = attachment.clearColor().toLinearSRGB();
            float a = c.alpha();
            commands.word(colorIds[i])
                    .octet(attachment.loadOp().action().ordinal())
                    .octet(attachment.storeOp().ordinal())
                    .scalar(c.c0() * a)
                    .scalar(c.c1() * a)
                    .scalar(c.c2() * a)
                    .scalar(a);
        }
        if (depthAttachment != null) {
            commands.octet(1)
                    .word(depthId)
                    .octet(depthAttachment.loadOp().action().ordinal())
                    .octet(depthAttachment.storeOp().ordinal())
                    .scalar(depthAttachment.clearDepth());
        } else {
            commands.octet(0);
        }
        var vp = descriptor.viewport();
        commands.word(vp.x()).word(vp.y()).word(vp.width()).word(vp.height());

        GPUTexture ref = colorAttachments.isEmpty()
                ? Objects.requireNonNull(depthAttachment).texture()
                : colorAttachments.getFirst().texture();
        inPass = true;
        inProgrammablePass = true;
        activePass = descriptor;
        activePipeline = null;
        targetWidth = ref.width();
        targetHeight = ref.height();
        scissorEmpty = vp.width() <= 0 || vp.height() <= 0;
    }

    /// Validates attachment compatibility and binds the active programmable pipeline.
    @Override public void setPipeline(GPURenderPipeline pipeline) {
        requireProgrammablePass();
        Objects.requireNonNull(pipeline, "pipeline");
        if (!(pipeline instanceof WebGPURenderPipeline webPipeline)) {
            throw new IllegalArgumentException("Foreign render pipeline");
        }
        int id = webPipeline.handle(device);
        GPUProgrammableValidation.validatePipelineCompatibility(
                device.capabilities(), Objects.requireNonNull(activePass), webPipeline.descriptor());
        device.commands.op(27).word(id);
        activePipeline = webPipeline;
    }

    /// Validates layout compatibility and dynamic uniform offsets before binding a bind group.
    @Override public void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        requireProgrammablePass();
        if (activePipeline == null) {
            throw new IllegalStateException("No programmable pipeline bound");
        }
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(dynamicOffsets, "dynamicOffsets");
        if (!(group instanceof WebGPUBindGroup webGroup)) {
            throw new IllegalArgumentException("Foreign bind group");
        }
        int id = webGroup.handle(device);
        GPUProgrammableValidation.validateBindGroup(
                device.capabilities(), activePipeline.descriptor(), groupIndex, webGroup, dynamicOffsets);
        var commands = device.commands.op(28).word(groupIndex).word(id).word(dynamicOffsets.length);
        for (int offset : dynamicOffsets) {
            commands.word(offset);
        }
    }

    /// Validates and binds a vertex or instance buffer to {@code slot}.
    @Override public void setVertexBuffer(int slot, GPUBuffer buffer, long offsetBytes) {
        requireProgrammablePass();
        if (activePipeline == null) {
            throw new IllegalStateException("No programmable pipeline bound");
        }
        Objects.requireNonNull(buffer, "buffer");
        if (!(buffer instanceof WebGPUBuffer webBuffer) || webBuffer.device != device || webBuffer.closed) {
            throw new IllegalArgumentException("Invalid vertex buffer");
        }
        GPUProgrammableValidation.validateVertexBuffer(activePipeline.descriptor(), slot, webBuffer, offsetBytes);
        device.commands.op(29).word(slot).word(webBuffer.id).wide(offsetBytes);
    }

    /// Validates and binds a 32-bit unsigned index buffer.
    @Override public void setIndexBuffer(GPUBuffer buffer, long offsetBytes) {
        requireProgrammablePass();
        Objects.requireNonNull(buffer, "buffer");
        if (!(buffer instanceof WebGPUBuffer webBuffer) || webBuffer.device != device || webBuffer.closed) {
            throw new IllegalArgumentException("Invalid index buffer");
        }
        GPUProgrammableValidation.validateIndexBuffer(webBuffer, offsetBytes);
        device.commands.op(30).word(webBuffer.id).wide(offsetBytes);
    }

    /// Encodes a non-indexed programmable draw call.
    @Override public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {
        requireProgrammablePass();
        if (activePipeline == null) {
            throw new IllegalStateException("No programmable pipeline bound");
        }
        GPUProgrammableValidation.validateDraw(vertexCount, instanceCount, firstVertex, firstInstance);
        if (vertexCount == 0 || instanceCount == 0 || scissorEmpty) {
            return;
        }
        device.commands.op(31).word(vertexCount).word(instanceCount).word(firstVertex).word(firstInstance);
    }

    /// Encodes a 32-bit unsigned indexed programmable draw call.
    @Override public void drawIndexed(int indexCount, int instanceCount, int firstIndex, int baseVertex, int firstInstance) {
        requireProgrammablePass();
        if (activePipeline == null) {
            throw new IllegalStateException("No programmable pipeline bound");
        }
        GPUProgrammableValidation.validateDrawIndexed(indexCount, instanceCount, firstIndex, baseVertex, firstInstance);
        if (indexCount == 0 || instanceCount == 0 || scissorEmpty) {
            return;
        }
        device.commands.op(32)
                .word(indexCount).word(instanceCount).word(firstIndex).word(baseVertex).word(firstInstance);
    }

    /// Requires an active compute pass before encoding compute commands.
    private void requireComputePass() {
        require(true);
        if (!inComputePass) {
            throw new IllegalStateException("No active compute pass");
        }
    }

    /// Starts a compute pass for dispatching compute pipelines on WebGPU.
    /// Throws {@link UnsupportedOperationException} on WebGL2 ({@link GPUBackendKind#GLES3}).
    @Override public void beginComputePass(String label) {
        require(false);
        Objects.requireNonNull(label, "label");
        GPUProgrammableValidation.validateComputeSupport(device.capabilities());
        device.commands.op(36).utf8(label);
        inPass = true;
        inComputePass = true;
        activeComputePipeline = null;
    }

    /// Validates ownership and binds the active compute pipeline for subsequent dispatches.
    @Override public void setComputePipeline(GPUComputePipeline pipeline) {
        requireComputePass();
        Objects.requireNonNull(pipeline, "pipeline");
        if (!(pipeline instanceof WebGPUComputePipeline webPipeline)) {
            throw new IllegalArgumentException("Foreign compute pipeline");
        }
        int id = webPipeline.handle(device);
        device.commands.op(37).word(id);
        activeComputePipeline = webPipeline;
    }

    /// Validates layout compatibility and dynamic uniform offsets before binding a compute bind group.
    @Override public void setComputeBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        requireComputePass();
        if (activeComputePipeline == null) {
            throw new IllegalStateException("No compute pipeline bound");
        }
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(dynamicOffsets, "dynamicOffsets");
        if (!(group instanceof WebGPUBindGroup webGroup)) {
            throw new IllegalArgumentException("Foreign bind group");
        }
        int id = webGroup.handle(device);
        GPUProgrammableValidation.validateComputeBindGroup(
                device.capabilities(), activeComputePipeline.descriptor(), groupIndex, webGroup, dynamicOffsets);
        var commands = device.commands.op(38).word(groupIndex).word(id).word(dynamicOffsets.length);
        for (int offset : dynamicOffsets) {
            commands.word(offset);
        }
    }

    /// Validates and encodes a 3D grid of compute workgroups. Zero dimensions are safe no-ops.
    @Override public void dispatchWorkgroups(int x, int y, int z) {
        requireComputePass();
        if (activeComputePipeline == null) {
            throw new IllegalStateException("No compute pipeline bound");
        }
        GPUProgrammableValidation.validateDispatch(x, y, z);
        if (x == 0 || y == 0 || z == 0) {
            return;
        }
        device.commands.op(39).word(x).word(y).word(z);
    }

    /// Finishes the active compute pass.
    @Override public void endComputePass() {
        requireComputePass();
        device.commands.op(40);
        inPass = false;
        inComputePass = false;
        activeComputePipeline = null;
    }

    /// Emits an explicit barrier marker (opcode 41); treated as a no-op on WebGPU and WebGL2.
    @Override public void memoryBarrier(GPUBarrierScope scope) {
        device.check();
        if (ended) {
            throw new IllegalStateException("Encoder already ended");
        }
        Objects.requireNonNull(scope, "scope");
        device.commands.op(41).octet(scope.ordinal());
    }

    /// Finishes the active programmable render pass.
    @Override public void endProgrammableRenderPass() {
        requireProgrammablePass();
        device.commands.op(33);
        inPass = false;
        inProgrammablePass = false;
        activePass = null;
        activePipeline = null;
    }

    /// Cancels unfinished command streams.
    @Override public void close() {
        ended = true;
        device.cancel(this);
    }
}
