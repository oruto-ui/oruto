package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;
import static java.lang.foreign.ValueLayout.*;

/// Records ordered UI, legacy 3D, and programmable render passes with frame-private input data and descriptors.
@NotNullByDefault
final class VulkanEncoder implements GPUCommandEncoder, GPU3DCapability, GPUProgrammableEncoder {
    /// Shared empty offset array for bind groups without dynamic uniform bindings.
    private static final int[] EMPTY_INTS = new int[0];
    /// Device owning all bound objects.
    private final VulkanDevice d;
    /// Command storage and deferred lifetimes.
    final VulkanFrameSlot slot;
    /// Submission transfers slot ownership to the queue.
    boolean submitted;
    /// Protects against use after close.
    private boolean closed;
    /// Layouts to restore when abandoning unsubmitted commands.
    private final IdentityHashMap<VulkanTexture, Integer> original = new IdentityHashMap<>();
    /// Attachment for the open pass.
    private @Nullable VulkanTexture target;
    /// Depth attachment for the open 3D pass.
    private @Nullable VulkanTexture depthTarget;
    /// True while inside a 3D depth pass.
    private boolean in3dPass;
    /// True while inside a programmable render pass.
    private boolean inProgrammablePass;
    /// True while inside a compute pass.
    private boolean inComputePass;
    /// Active compute pipeline inside the current compute pass.
    private @Nullable VulkanComputePipeline boundComputePipeline;
    /// Descriptor of the active programmable render pass.
    private @Nullable GPURenderPassDescriptor programmablePass;
    /// Active programmable pass attachment dimensions (supports depth-only passes where {@link #target} is null).
    private int passWidth, passHeight;
    /// Active programmable pipeline inside the current programmable render pass.
    private @Nullable VulkanRenderPipeline boundPipeline;
    /// Active bind groups keyed by group index for restoring state after a layout transition break.
    private final @Nullable VulkanBindGroup[] boundGroups = new VulkanBindGroup[4];
    /// Dynamic uniform offsets corresponding to {@link #boundGroups}.
    private final int @Nullable [][] boundDynamicOffsets = new int[4][];
    /// Active vertex buffers keyed by binding slot for restoring state after a layout transition break.
    private @Nullable VulkanBuffer[] boundVertexBuffers = new VulkanBuffer[8];
    /// Active vertex buffer byte offsets matching {@link #boundVertexBuffers}.
    private long[] boundVertexOffsets = new long[8];
    /// Active 32-bit index buffer inside the current programmable render pass.
    private @Nullable VulkanBuffer boundIndexBuffer;
    /// Byte offset of {@link #boundIndexBuffer}.
    private long boundIndexOffset;
    /// Pixel viewport retained across suspensions.
    private @Nullable GPUViewport viewport;
    /// Clipped render bounds retained across suspensions.
    private int left, top, width, height;

    /// Exposes the hardware Z-buffer 3D and programmable render-pass command capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GPU3DCapability.class || type == GPUProgrammableEncoder.class
                ? type.cast(this) : null;
    }

    /// Borrows an already recording slot.
    VulkanEncoder(VulkanDevice d, VulkanFrameSlot slot) {
        this.d = d;
        this.slot = slot;
    }

    /// Whether a pending barrier already describes the image.
    boolean references(VulkanTexture image) { return original.containsKey(image); }

    /// Rejects overlapping passes and reused encoders.
    void finish() {
        if (closed || submitted || target != null || inProgrammablePass || inComputePass) {
            throw new IllegalStateException("Invalid encoder state");
        }
    }

    /// Binds a color attachment and initializes dynamic raster state.
    @Override public void beginRenderPass(GPUTexture destination, GPULoadOp load, GPUViewport vp) {
        finish();
        var t = d.texture(destination);
        if ((t.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) == 0) {
            throw new IllegalArgumentException("Texture lacks RENDER_TARGET usage");
        }
        GPUCommandValidation.validateViewport(t, vp);
        target = t;
        viewport = vp;
        left = vp.x();
        top = vp.y();
        width = vp.width();
        height = vp.height();
        start(load);
    }

    /// Begins or resumes rendering with a top-left, negative-height viewport.
    private void start(GPULoadOp load) {
        original.putIfAbsent(target, target.layout);
        target.transition(slot.cmd, 2);
        long pass = d.pipelines.pass(target.format, load.action());
        try (var a = Arena.ofConfined()) {
            var begin = struct(a, 64, 43);
            put(begin, 16, pass);
            put(begin, 24, target.framebuffer(pass));
            i(begin, 40, target.width());
            i(begin, 44, target.height());
            if (load.action() == GPULoadAction.CLEAR) {
                var c = load.clearColor().toLinearSRGB();
                float alpha = c.alpha();
                i(begin, 48, 1);
                ptr(begin, 56, a.allocateFrom(JAVA_FLOAT, c.c0() * alpha, c.c1() * alpha, c.c2() * alpha, alpha));
            }
            d.vk.cmdBeginRenderPass(slot.cmd, begin, 0);
            var vp = a.allocateFrom(JAVA_FLOAT, viewport.x(), viewport.y() + viewport.height(),
                    viewport.width(), -viewport.height(), 0, 1);
            d.vk.cmdSetViewport(slot.cmd, 0, 1, vp);
            scissor(a);
        }
    }

    /// Crops to the valid target bounds with overflow-safe right and bottom edges.
    @Override public void setScissor(int x, int y, int w, int h) {
        if (closed || (target == null && !inProgrammablePass)) throw new IllegalStateException("No active pass");
        int boundW = inProgrammablePass ? passWidth : Objects.requireNonNull(target).width();
        int boundH = inProgrammablePass ? passHeight : Objects.requireNonNull(target).height();
        left = Math.clamp(x, 0, boundW);
        top = Math.clamp(y, 0, boundH);
        width = Math.clamp((long) x + w, left, boundW) - left;
        height = Math.clamp((long) y + h, top, boundH) - top;
        try (var a = Arena.ofConfined()) {
            scissor(a);
        }
    }

    /// Restores the current dynamic scissor.
    private void scissor(Arena a) {
        d.vk.cmdSetScissor(slot.cmd, 0, 1, a.allocateFrom(JAVA_INT, left, top, width, height));
    }

    /// Detects feedback loops and images requiring a barrier or sampled copy.
    private boolean needsBarrier(VulkanTexture t) {
        return t == target || t.layout != 5 || (t.usageMask() & GPUTextureUsage.SAMPLED.mask()) == 0;
    }

    /// Resolves a safe sampled image outside the render pass.
    private VulkanTexture sampled(VulkanTexture t, @Nullable VulkanTexture avoid0, @Nullable VulkanTexture avoid1) {
        if (t == target || (t.usageMask() & GPUTextureUsage.SAMPLED.mask()) == 0) {
            return t.snapshot(slot, t, avoid0, avoid1);
        }
        if (t.layout != 5) {
            original.putIfAbsent(t, t.layout);
            t.transition(slot.cmd, 5);
        }
        return t;
    }

    /// Captures the instance span and issues one triangle strip per instance.
    @Override public void drawInstanced(GPUPipelineKind pipeline, GPUBlendState blend, GPUBuffer instances,
            int offset, int count, int stride, @Nullable GPUTexture texture0, GPUFilterMode filter0,
            @Nullable GPUTexture texture1, GPUFilterMode filter1, float u0, float u1, float u2, float u3) {
        if (closed || target == null || inProgrammablePass) throw new IllegalStateException("No active pass");
        if (!(instances instanceof VulkanBuffer data) || data.device != d || data.closed) {
            throw new IllegalArgumentException("Invalid instance span");
        }
        GPUCommandValidation.validateInstanceSpan(in3dPass, data.byteSize(), offset, count, stride);
        if (count == 0 || width == 0 || height == 0) return;
        int advanced = GPUCommandValidation.resolveSRGBBlend(pipeline, blend, texture0);
        blend = advanced > 0 ? GPUBlendState.SRC : GPUCommandValidation.effectiveBlend(pipeline, blend);
        var source = texture0 == null ? d.dummy : d.texture(texture0);
        var aux = texture1 == null ? d.dummy : d.texture(texture1);
        var backdrop = d.dummy;
        int sampling = GPUCommandValidation.computeSamplingFlags(pipeline, texture0, filter0, u3);
        if (advanced > 0 || needsBarrier(source) || needsBarrier(aux)) {
            d.vk.cmdEndRenderPass(slot.cmd);
            source = sampled(source, aux, null);
            aux = sampled(aux, source, null);
            if (advanced > 0) backdrop = target.snapshot(slot, source, aux, target);
            start(GPULoadOp.load());
        }
        var uniforms = slot.uniforms.reserve(32);
        var bytes = uniforms.pixels.asSlice(slot.uniforms.offset, 32);
        GPUCommandValidation.packFrameUniforms(bytes, 0, u0, u1, advanced, sampling,
                viewport.width(), viewport.height());
        int size = count * stride;
        var vertices = slot.instances.reserve(size);
        MemorySegment.copy(data.shadow, offset, vertices.pixels, slot.instances.offset, size);
        var p = d.pipelines;
        try (var a = Arena.ofConfined()) {
            long set = slot.descriptor(a);
            var writes = a.allocate(6 * 64, 8);
            write(writes, set, 0, 8, a.allocateFrom(JAVA_LONG, uniforms.handle, 0, 32));
            write(writes, set, 1, 2, a.allocateFrom(JAVA_LONG, 0, source.view, 5));
            write(writes, set, 2, 2, a.allocateFrom(JAVA_LONG, 0, aux.view, 5));
            write(writes, set, 3, 2, a.allocateFrom(JAVA_LONG, 0, backdrop.view, 5));
            write(writes, set, 4, 0, a.allocateFrom(JAVA_LONG, p.sampler(filter0), 0, 0));
            write(writes, set, 5, 0, a.allocateFrom(JAVA_LONG, p.sampler(filter1), 0, 0));
            d.vk.updateDescriptorSets(d.handle, 6, writes, 0, 0L);
            d.vk.cmdBindPipeline(slot.cmd, 0, p.pipeline(pipeline, blend, target.format));
            d.vk.cmdBindDescriptorSets(slot.cmd, 0, p.layout, 0, 1, a.allocateFrom(JAVA_LONG, set),
                    1, a.allocateFrom(JAVA_INT, Math.toIntExact(slot.uniforms.offset)));
            d.vk.cmdBindVertexBuffers(slot.cmd, 0, 1, a.allocateFrom(JAVA_LONG, vertices.handle),
                    a.allocateFrom(JAVA_LONG, slot.instances.offset));
            d.vk.cmdDraw(slot.cmd, 4, count, 0, 0);
        }
    }

    /// Writes a single buffer, image or sampler descriptor into the frame set.
    private static void write(MemorySegment writes, long set, int binding, int type, MemorySegment info) {
        var entry = writes.asSlice(binding * 64L, 64);
        i(entry, 0, 35);
        put(entry, 16, set);
        i(entry, 24, binding);
        i(entry, 32, 1);
        i(entry, 36, type);
        ptr(entry, type == 8 ? 48 : 40, info);
    }

    /// Ends the current pass without changing its attachment layout.
    @Override public void endRenderPass() {
        if (closed || target == null || in3dPass || inProgrammablePass) throw new IllegalStateException("No active pass");
        d.vk.cmdEndRenderPass(slot.cmd);
        target = null;
        viewport = null;
    }

    // --- GPU3DCapability ---

    @Override public void begin3DPass(GPUTexture colorTarget, GPUTexture depthTarget, GPULoadOp colorLoadOp,
                                      boolean clearDepth, float clearDepthValue, GPUViewport vp) {
        finish();
        var color = d.texture(colorTarget);
        var depth = d.texture(depthTarget);
        GPUCommandValidation.validate3DPassAttachments(color, depth);
        GPUCommandValidation.validateViewport(color, vp);
        target = color;
        this.depthTarget = depth;
        in3dPass = true;
        viewport = vp;
        left = vp.x(); top = vp.y(); width = vp.width(); height = vp.height();
        start3D(colorLoadOp, clearDepth, clearDepthValue);
    }

    /// Starts or resumes a 3D color+depth render pass using the active attachments and viewport.
    private void start3D(GPULoadOp colorLoadOp, boolean clearDepth, float clearDepthValue) {
        var color = java.util.Objects.requireNonNull(target);
        var depth = java.util.Objects.requireNonNull(depthTarget);
        var vp = java.util.Objects.requireNonNull(viewport);
        original.putIfAbsent(color, color.layout);
        original.putIfAbsent(depth, depth.layout);
        color.transition(slot.cmd, 2);
        depth.transition(slot.cmd, 3);

        long pass = d.pipelines.pass3D(color.format, colorLoadOp.action(), clearDepth);
        try (var a = Arena.ofConfined()) {
            var fbInfo = struct(a, 64, 37);
            put(fbInfo, 24, pass);
            i(fbInfo, 32, 2);
            ptr(fbInfo, 40, a.allocateFrom(JAVA_LONG, color.view, depth.view));
            i(fbInfo, 48, color.width());
            i(fbInfo, 52, color.height());
            i(fbInfo, 56, 1);
            var out = a.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_FRAMEBUFFER, d.handle, fbInfo, 0L, out));
            long fb = out.get(JAVA_LONG, 0);
            slot.defer(() -> d.vk.call(DESTROY_FRAMEBUFFER, d.handle, fb, 0L));

            var begin = struct(a, 64, 43);
            put(begin, 16, pass);
            put(begin, 24, fb);
            i(begin, 40, color.width());
            i(begin, 44, color.height());
            var clears = a.allocate(32, 4);
            if (colorLoadOp.action() == GPULoadAction.CLEAR) {
                var c = colorLoadOp.clearColor().toLinearSRGB();
                float alpha = c.alpha();
                f(clears, 0, c.c0() * alpha);
                f(clears, 4, c.c1() * alpha);
                f(clears, 8, c.c2() * alpha);
                f(clears, 12, alpha);
            }
            f(clears, 16, clearDepthValue);
            i(clears, 20, 0);
            i(begin, 48, 2);
            ptr(begin, 56, clears);
            d.vk.cmdBeginRenderPass(slot.cmd, begin, 0);
            var vSeg = a.allocateFrom(JAVA_FLOAT, vp.x(), vp.y() + vp.height(), vp.width(), -vp.height(), 0, 1);
            d.vk.cmdSetViewport(slot.cmd, 0, 1, vSeg);
            scissor(a);
        }
    }

    @Override public void set3DScissor(int x, int y, int w, int h) {
        if (closed || !in3dPass || target == null) throw new IllegalStateException("No active 3D pass");
        setScissor(x, y, w, h);
    }

    @Override public void drawMesh3D(GPU3DPipelineKind pipeline, GPUBlendState blendState, GPUDepthState depthState,
                                     GPUCullMode cullMode, GPUTopology topology,
                                     GPUBuffer vertexBuffer, int vertexOffsetBytes, int vertexCount,
                                     @Nullable GPUBuffer indexBuffer, int indexOffsetBytes, int indexCount,
                                     GPUBuffer uniformBuffer, int uniformOffsetBytes,
                                     @Nullable GPUTexture albedoTexture, GPUFilterMode filter) {
        if (closed || !in3dPass || inProgrammablePass || target == null) throw new IllegalStateException("No active 3D pass");
        if (!(vertexBuffer instanceof VulkanBuffer vb) || vb.device != d || vb.closed) {
            throw new IllegalArgumentException("Invalid vertex buffer");
        }
        if (!(uniformBuffer instanceof VulkanBuffer ub) || ub.device != d || ub.closed) {
            throw new IllegalArgumentException("Invalid uniform buffer");
        }
        if (indexBuffer != null && (!(indexBuffer instanceof VulkanBuffer index)
                || index.device != d || index.closed)) {
            throw new IllegalArgumentException("Invalid index buffer");
        }
        @Nullable VulkanBuffer ib = (VulkanBuffer) indexBuffer;
        long vBytes = GPUCommandValidation.validate3DMeshBounds(vb, vertexOffsetBytes, vertexCount,
                ib, indexOffsetBytes, indexCount, ub, uniformOffsetBytes);
        if (vBytes == 0 || width == 0 || height == 0) return;

        var tex = albedoTexture == null ? d.dummy : d.texture(albedoTexture);
        if (albedoTexture != null && needsBarrier(tex)) {
            d.vk.cmdEndRenderPass(slot.cmd);
            tex = sampled(tex, depthTarget, null);
            start3D(GPULoadOp.load(), false, 1f);
        }

        var uniforms = slot.uniforms.reserve(GPU3DPipelineKind.UNIFORM_SIZE_BYTES);
        long uOffset = slot.uniforms.offset;
        MemorySegment.copy(ub.shadow, uniformOffsetBytes, uniforms.pixels, uOffset,
                GPU3DPipelineKind.UNIFORM_SIZE_BYTES);

        var vertices = slot.instances.reserve(vBytes);
        long vOffset = slot.instances.offset;
        MemorySegment.copy(vb.shadow, vertexOffsetBytes, vertices.pixels, vOffset, vBytes);

        var p = d.pipelines;
        try (var a = Arena.ofConfined()) {
            long set = slot.descriptorFor(a, p.meshDescriptorLayout);
            var writes = a.allocate(3 * 64, 8);
            write(writes, set, 0, 8, a.allocateFrom(JAVA_LONG, uniforms.handle, 0, GPU3DPipelineKind.UNIFORM_SIZE_BYTES));
            write(writes, set, 1, 2, a.allocateFrom(JAVA_LONG, 0, tex.view, 5));
            write(writes, set, 2, 0, a.allocateFrom(JAVA_LONG, p.sampler(filter), 0, 0));
            d.vk.updateDescriptorSets(d.handle, 3, writes, 0, 0L);

            d.vk.cmdBindPipeline(slot.cmd, 0,
                    p.pipeline3D(pipeline, blendState, depthState, cullMode, topology, target.format));
            d.vk.cmdBindDescriptorSets(slot.cmd, 0, p.meshLayout, 0, 1, a.allocateFrom(JAVA_LONG, set),
                    1, a.allocateFrom(JAVA_INT, Math.toIntExact(uOffset)));
            d.vk.cmdBindVertexBuffers(slot.cmd, 0, 1, a.allocateFrom(JAVA_LONG, vertices.handle),
                    a.allocateFrom(JAVA_LONG, vOffset));
            if (ib != null) {
                long iBytes = (long) indexCount * GPU3DPipelineKind.INDEX_STRIDE_BYTES;
                var indices = slot.instances.reserve(iBytes);
                long iOffset = slot.instances.offset;
                MemorySegment.copy(ib.shadow, indexOffsetBytes, indices.pixels, iOffset, iBytes);
                d.vk.cmdBindIndexBuffer(slot.cmd, indices.handle, iOffset, 1); // VK_INDEX_TYPE_UINT32
                d.vk.cmdDrawIndexed(slot.cmd, indexCount, 1, 0, 0, 0);
            } else {
                d.vk.cmdDraw(slot.cmd, vertexCount, 1, 0, 0);
            }
        }
    }

    @Override public void end3DPass() {
        if (closed || !in3dPass || inProgrammablePass || target == null) {
            throw new IllegalStateException("No active 3D pass");
        }
        d.vk.cmdEndRenderPass(slot.cmd);
        target = null;
        depthTarget = null;
        in3dPass = false;
        viewport = null;
    }

    // --- GPUProgrammableEncoder ---

    /// Begins a programmable render pass supporting color-only, color+depth, MRT, and depth-only attachments.
    @Override public void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor) {
        finish();
        GPUProgrammableValidation.validateRenderPass(d.capabilities(), descriptor);
        var colorAttachments = descriptor.colorAttachments();
        for (var ca : colorAttachments) {
            d.texture(ca.texture());
        }
        @Nullable GPUDepthAttachment da = descriptor.depthAttachment();
        if (da != null) {
            d.texture(da.texture());
        }
        GPUTexture ref = colorAttachments.isEmpty()
                ? Objects.requireNonNull(da).texture()
                : colorAttachments.getFirst().texture();
        programmablePass = descriptor;
        inProgrammablePass = true;
        passWidth = ref.width();
        passHeight = ref.height();
        viewport = descriptor.viewport();
        left = viewport.x();
        top = viewport.y();
        width = viewport.width();
        height = viewport.height();
        clearBoundProgrammableState();
        startProgrammable(descriptor, false);
    }

    /// Starts or resumes a programmable {@code VkRenderPass}, forcing {@code LOAD} when resuming after a barrier.
    private void startProgrammable(GPURenderPassDescriptor descriptor, boolean resume) {
        var colorAttachments = descriptor.colorAttachments();
        @Nullable GPUDepthAttachment da = descriptor.depthAttachment();
        int colorCount = colorAttachments.size();
        boolean hasDepth = da != null;
        int totalAttachments = colorCount + (hasDepth ? 1 : 0);

        var vkColorFormats = new ArrayList<Integer>(colorCount);
        var colorLoadOps = new ArrayList<Integer>(colorCount);
        var colorStoreOps = new ArrayList<Integer>(colorCount);
        long[] views = new long[totalAttachments];

        for (int idx = 0; idx < colorCount; idx++) {
            var ca = colorAttachments.get(idx);
            var tex = d.texture(ca.texture());
            original.putIfAbsent(tex, tex.layout);
            tex.transition(slot.cmd, 2); // COLOR_ATTACHMENT_OPTIMAL
            vkColorFormats.add(tex.format);
            colorLoadOps.add(VulkanPipelines.vkLoadOp(resume ? GPULoadAction.LOAD : ca.loadOp().action()));
            colorStoreOps.add(VulkanPipelines.vkStoreOp(resume ? GPUStoreOp.STORE : ca.storeOp()));
            views[idx] = tex.view;
        }

        int vkDepthFormat = -1;
        int depthLoadOp = 0;
        int depthStoreOp = 0;
        if (da != null) {
            var dTex = d.texture(da.texture());
            original.putIfAbsent(dTex, dTex.layout);
            dTex.transition(slot.cmd, 3); // DEPTH_STENCIL_ATTACHMENT_OPTIMAL
            vkDepthFormat = dTex.format;
            depthLoadOp = VulkanPipelines.vkLoadOp(resume ? GPULoadAction.LOAD : da.loadOp().action());
            depthStoreOp = VulkanPipelines.vkStoreOp(resume ? GPUStoreOp.STORE : da.storeOp());
            views[colorCount] = dTex.view;
        }

        long pass = d.pipelines.programmablePass(
                vkColorFormats, vkDepthFormat, colorLoadOps, colorStoreOps, depthLoadOp, depthStoreOp);
        var vp = Objects.requireNonNull(viewport);
        try (var a = Arena.ofConfined()) {
            var fbInfo = struct(a, 64, 37); // VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO
            put(fbInfo, 24, pass);
            i(fbInfo, 32, totalAttachments);
            ptr(fbInfo, 40, a.allocateFrom(JAVA_LONG, views));
            i(fbInfo, 48, passWidth);
            i(fbInfo, 52, passHeight);
            i(fbInfo, 56, 1);
            var out = a.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_FRAMEBUFFER, d.handle, fbInfo, 0L, out));
            long fb = out.get(JAVA_LONG, 0);
            slot.defer(() -> d.vk.call(DESTROY_FRAMEBUFFER, d.handle, fb, 0L));

            var begin = struct(a, 64, 43); // VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO
            put(begin, 16, pass);
            put(begin, 24, fb);
            i(begin, 40, passWidth);
            i(begin, 44, passHeight);
            if (!resume) {
                var clears = a.allocate(16L * totalAttachments, 4);
                for (int idx = 0; idx < colorCount; idx++) {
                    var ca = colorAttachments.get(idx);
                    if (ca.loadOp().action() == GPULoadAction.CLEAR) {
                        var c = ca.clearColor().toLinearSRGB();
                        float alpha = c.alpha();
                        int base = idx * 16;
                        f(clears, base, c.c0() * alpha);
                        f(clears, base + 4, c.c1() * alpha);
                        f(clears, base + 8, c.c2() * alpha);
                        f(clears, base + 12, alpha);
                    }
                }
                if (da != null && da.loadOp().action() == GPULoadAction.CLEAR) {
                    int base = colorCount * 16;
                    f(clears, base, da.clearDepth());
                    i(clears, base + 4, 0);
                }
                i(begin, 48, totalAttachments);
                ptr(begin, 56, clears);
            }
            d.vk.cmdBeginRenderPass(slot.cmd, begin, 0);
            // Match the top-left negative-height viewport convention used by 2D and legacy 3D passes.
            var vSeg = a.allocateFrom(JAVA_FLOAT, vp.x(), vp.y() + vp.height(), vp.width(), -vp.height(), 0, 1);
            d.vk.cmdSetViewport(slot.cmd, 0, 1, vSeg);
            scissor(a);
        }
    }

    /// Validates compatibility and binds a programmable graphics pipeline.
    @Override public void setPipeline(GPURenderPipeline pipeline) {
        ensureProgrammablePass();
        var pass = Objects.requireNonNull(programmablePass);
        var p = d.renderPipeline(pipeline);
        GPUProgrammableValidation.validatePipelineCompatibility(d.capabilities(), pass, p.descriptor());
        if (boundPipeline != p) {
            Arrays.fill(boundGroups, null);
            Arrays.fill(boundDynamicOffsets, null);
            boundPipeline = p;
        }
        d.vk.cmdBindPipeline(slot.cmd, 0, p.handle);
    }

    /// Validates and binds a descriptor set, transitioning sampled textures outside the pass when required.
    @Override public void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        ensureProgrammablePass();
        var p = Objects.requireNonNull(boundPipeline, "No programmable pipeline bound");
        var pass = Objects.requireNonNull(programmablePass);
        var g = d.bindGroup(group);
        int[] offsets = dynamicOffsets == null ? EMPTY_INTS : dynamicOffsets;
        GPUProgrammableValidation.validateBindGroup(d.capabilities(), p.descriptor(), groupIndex, g, offsets);

        boolean needsTransition = false;
        for (var texSlot : g.textures) {
            var tex = texSlot.texture();
            if (isActiveProgrammableAttachment(pass, tex)) {
                throw new IllegalStateException("Cannot bind active render pass attachment as a sampled texture");
            }
            if (tex.layout != texSlot.requiredLayout()) {
                needsTransition = true;
            }
        }
        if (needsTransition) {
            d.vk.cmdEndRenderPass(slot.cmd);
            for (var texSlot : g.textures) {
                var tex = texSlot.texture();
                if (tex.layout != texSlot.requiredLayout()) {
                    original.putIfAbsent(tex, tex.layout);
                    tex.transition(slot.cmd, texSlot.requiredLayout());
                }
            }
            startProgrammable(pass, true);
            rebindProgrammableState(p, groupIndex);
        }

        try (var a = Arena.ofConfined()) {
            MemorySegment pOffsets = offsets.length == 0
                    ? MemorySegment.NULL
                    : a.allocateFrom(JAVA_INT, offsets);
            d.vk.cmdBindDescriptorSets(
                    slot.cmd, 0, p.layout, groupIndex, 1,
                    a.allocateFrom(JAVA_LONG, g.handle), offsets.length, pOffsets);
        }
        if (groupIndex < boundGroups.length) {
            boundGroups[groupIndex] = g;
            boundDynamicOffsets[groupIndex] = offsets.length == 0 ? EMPTY_INTS : offsets.clone();
        }
    }

    /// Replays bound pipeline, other bind groups, vertex buffers, and index buffer after a pass break.
    private void rebindProgrammableState(VulkanRenderPipeline p, int skipGroupIndex) {
        d.vk.cmdBindPipeline(slot.cmd, 0, p.handle);
        try (var a = Arena.ofConfined()) {
            for (int i = 0; i < boundGroups.length; i++) {
                if (i == skipGroupIndex) continue;
                @Nullable VulkanBindGroup bg = boundGroups[i];
                if (bg == null) continue;
                int @Nullable [] offsets = boundDynamicOffsets[i];
                int count = offsets == null ? 0 : offsets.length;
                MemorySegment pOffsets = count == 0
                        ? MemorySegment.NULL
                        : a.allocateFrom(JAVA_INT, Objects.requireNonNull(offsets));
                d.vk.cmdBindDescriptorSets(
                        slot.cmd, 0, p.layout, i, 1,
                        a.allocateFrom(JAVA_LONG, bg.handle), count, pOffsets);
            }
            for (int slotIdx = 0; slotIdx < boundVertexBuffers.length; slotIdx++) {
                @Nullable VulkanBuffer vb = boundVertexBuffers[slotIdx];
                if (vb == null) continue;
                d.vk.cmdBindVertexBuffers(
                        slot.cmd, slotIdx, 1,
                        a.allocateFrom(JAVA_LONG, vb.gpuBuffer().handle),
                        a.allocateFrom(JAVA_LONG, boundVertexOffsets[slotIdx]));
            }
            if (boundIndexBuffer != null) {
                d.vk.cmdBindIndexBuffer(slot.cmd, boundIndexBuffer.gpuBuffer().handle, boundIndexOffset, 1);
            }
        }
    }

    /// Checks whether {@code tex} is currently attached as a color or depth target in {@code pass}.
    private boolean isActiveProgrammableAttachment(GPURenderPassDescriptor pass, VulkanTexture tex) {
        for (var ca : pass.colorAttachments()) {
            if (d.texture(ca.texture()) == tex) return true;
        }
        @Nullable GPUDepthAttachment da = pass.depthAttachment();
        return da != null && d.texture(da.texture()) == tex;
    }

    /// Binds a vertex or instance buffer directly using its coherent {@code VkBuffer}.
    @Override public void setVertexBuffer(int slotIndex, GPUBuffer buffer, long offsetBytes) {
        ensureProgrammablePass();
        var p = Objects.requireNonNull(boundPipeline, "No programmable pipeline bound");
        var vb = d.buffer(buffer);
        GPUProgrammableValidation.validateVertexBuffer(p.descriptor(), slotIndex, vb, offsetBytes);
        var gpuBuf = vb.gpuBuffer();
        try (var a = Arena.ofConfined()) {
            d.vk.cmdBindVertexBuffers(
                    slot.cmd, slotIndex, 1,
                    a.allocateFrom(JAVA_LONG, gpuBuf.handle),
                    a.allocateFrom(JAVA_LONG, offsetBytes));
        }
        if (slotIndex >= boundVertexBuffers.length) {
            int newSize = Math.max(boundVertexBuffers.length * 2, slotIndex + 1);
            boundVertexBuffers = Arrays.copyOf(boundVertexBuffers, newSize);
            boundVertexOffsets = Arrays.copyOf(boundVertexOffsets, newSize);
        }
        boundVertexBuffers[slotIndex] = vb;
        boundVertexOffsets[slotIndex] = offsetBytes;
    }

    /// Binds a 32-bit unsigned index buffer directly using its coherent {@code VkBuffer}.
    @Override public void setIndexBuffer(GPUBuffer buffer, long offsetBytes) {
        ensureProgrammablePass();
        var ib = d.buffer(buffer);
        GPUProgrammableValidation.validateIndexBuffer(ib, offsetBytes);
        var gpuBuf = ib.gpuBuffer();
        d.vk.cmdBindIndexBuffer(slot.cmd, gpuBuf.handle, offsetBytes, 1); // VK_INDEX_TYPE_UINT32
        boundIndexBuffer = ib;
        boundIndexOffset = offsetBytes;
    }

    /// Records a validated non-indexed draw call inside the active programmable pass.
    @Override public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {
        ensureProgrammablePass();
        if (boundPipeline == null) throw new IllegalStateException("No programmable pipeline bound");
        GPUProgrammableValidation.validateDraw(vertexCount, instanceCount, firstVertex, firstInstance);
        if (vertexCount == 0 || instanceCount == 0 || width == 0 || height == 0) return;
        d.vk.cmdDraw(slot.cmd, vertexCount, instanceCount, firstVertex, firstInstance);
    }

    /// Records a validated 32-bit indexed draw call inside the active programmable pass.
    @Override public void drawIndexed(
            int indexCount,
            int instanceCount,
            int firstIndex,
            int baseVertex,
            int firstInstance
    ) {
        ensureProgrammablePass();
        if (boundPipeline == null) throw new IllegalStateException("No programmable pipeline bound");
        if (boundIndexBuffer == null) throw new IllegalStateException("No index buffer bound");
        GPUProgrammableValidation.validateDrawIndexed(
                indexCount, instanceCount, firstIndex, baseVertex, firstInstance);
        if (indexCount == 0 || instanceCount == 0 || width == 0 || height == 0) return;
        d.vk.cmdDrawIndexed(slot.cmd, indexCount, instanceCount, firstIndex, baseVertex, firstInstance);
    }

    /// Ends the active programmable render pass and transitions stored sampleable attachments to read-only layouts.
    @Override public void endProgrammableRenderPass() {
        ensureProgrammablePass();
        var pass = Objects.requireNonNull(programmablePass);
        d.vk.cmdEndRenderPass(slot.cmd);
        for (var ca : pass.colorAttachments()) {
            if (ca.storeOp() == GPUStoreOp.STORE
                    && (ca.texture().usageMask() & GPUTextureUsage.SAMPLED.mask()) != 0) {
                var tex = d.texture(ca.texture());
                tex.transition(slot.cmd, 5); // SHADER_READ_ONLY_OPTIMAL
            }
        }
        @Nullable GPUDepthAttachment da = pass.depthAttachment();
        if (da != null
                && da.storeOp() == GPUStoreOp.STORE
                && (da.texture().usageMask() & GPUTextureUsage.SAMPLED.mask()) != 0) {
            var dTex = d.texture(da.texture());
            dTex.transition(slot.cmd, 4); // DEPTH_STENCIL_READ_ONLY_OPTIMAL
        }
        inProgrammablePass = false;
        programmablePass = null;
        viewport = null;
        passWidth = passHeight = 0;
        clearBoundProgrammableState();
    }

    /// Requires an open, unclosed programmable render pass.
    private void ensureProgrammablePass() {
        if (closed || !inProgrammablePass || programmablePass == null) {
            throw new IllegalStateException("No active programmable render pass");
        }
    }

    /// Requires an open, unclosed compute pass.
    private void ensureComputePass() {
        if (closed || !inComputePass) {
            throw new IllegalStateException("No active compute pass");
        }
    }

    /// Starts a compute pass after verifying no render or compute pass is currently active.
    @Override public void beginComputePass(String label) {
        Objects.requireNonNull(label, "label");
        finish();
        GPUProgrammableValidation.validateComputeSupport(d.capabilities());
        inComputePass = true;
        boundComputePipeline = null;
    }

    /// Binds a compute pipeline at {@code VK_PIPELINE_BIND_POINT_COMPUTE}.
    @Override public void setComputePipeline(GPUComputePipeline pipeline) {
        ensureComputePass();
        var p = d.computePipeline(pipeline);
        boundComputePipeline = p;
        d.vk.cmdBindPipeline(slot.cmd, 1, p.handle); // VK_PIPELINE_BIND_POINT_COMPUTE
    }

    /// Validates a compute bind group, transitions referenced textures to their descriptor layouts,
    /// and binds the descriptor set at {@code VK_PIPELINE_BIND_POINT_COMPUTE}.
    @Override public void setComputeBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        ensureComputePass();
        var p = Objects.requireNonNull(boundComputePipeline, "No compute pipeline bound");
        var g = d.bindGroup(group);
        int[] offsets = dynamicOffsets == null ? EMPTY_INTS : dynamicOffsets;
        GPUProgrammableValidation.validateComputeBindGroup(d.capabilities(), p.descriptor(), groupIndex, g, offsets);

        for (var texSlot : g.textures) {
            var tex = texSlot.texture();
            if (tex.layout != texSlot.requiredLayout()) {
                original.putIfAbsent(tex, tex.layout);
                tex.transition(slot.cmd, texSlot.requiredLayout());
            }
        }
        try (var a = Arena.ofConfined()) {
            MemorySegment pOffsets = offsets.length == 0
                    ? MemorySegment.NULL
                    : a.allocateFrom(JAVA_INT, offsets);
            d.vk.cmdBindDescriptorSets(
                    slot.cmd, 1, p.layout, groupIndex, 1,
                    a.allocateFrom(JAVA_LONG, g.handle), offsets.length, pOffsets);
        }
    }

    /// Validates and records a 3D compute dispatch, skipping zero-sized dispatches.
    @Override public void dispatchWorkgroups(int x, int y, int z) {
        ensureComputePass();
        if (boundComputePipeline == null) throw new IllegalStateException("No compute pipeline bound");
        GPUProgrammableValidation.validateDispatch(x, y, z);
        if (x == 0 || y == 0 || z == 0) return;
        d.vk.cmdDispatch(slot.cmd, x, y, z);
    }

    /// Closes the active compute pass.
    @Override public void endComputePass() {
        ensureComputePass();
        inComputePass = false;
        boundComputePipeline = null;
    }

    /// Emits a global {@code VkMemoryBarrier} matching {@code scope} outside any active render pass.
    @Override public void memoryBarrier(GPUBarrierScope scope) {
        Objects.requireNonNull(scope, "scope");
        if (closed || submitted) throw new IllegalStateException("Invalid encoder state");
        if (target != null || inProgrammablePass) {
            throw new IllegalStateException("memoryBarrier cannot be called inside an active render pass");
        }
        int srcStage = switch (scope) {
            case COMPUTE_TO_COMPUTE, COMPUTE_TO_GRAPHICS -> 0x800; // VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT
            case GRAPHICS_TO_COMPUTE -> 0x8000;                    // VK_PIPELINE_STAGE_ALL_GRAPHICS_BIT
            case RENDER_TARGET_TO_SHADER_READ -> 0x400;            // VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT
            case DEPTH_WRITE_TO_SHADER_READ -> 0x300;              // EARLY_FRAGMENT_TESTS | LATE_FRAGMENT_TESTS
            case ALL -> 0x10000;                                   // VK_PIPELINE_STAGE_ALL_COMMANDS_BIT
        };
        int dstStage = switch (scope) {
            case COMPUTE_TO_COMPUTE, GRAPHICS_TO_COMPUTE -> 0x800; // VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT
            case COMPUTE_TO_GRAPHICS -> 0x8000;                    // VK_PIPELINE_STAGE_ALL_GRAPHICS_BIT
            case RENDER_TARGET_TO_SHADER_READ,
                 DEPTH_WRITE_TO_SHADER_READ -> 0x880;              // FRAGMENT_SHADER_BIT | COMPUTE_SHADER_BIT
            case ALL -> 0x10000;                                   // VK_PIPELINE_STAGE_ALL_COMMANDS_BIT
        };
        int srcAccess = switch (scope) {
            case COMPUTE_TO_COMPUTE, COMPUTE_TO_GRAPHICS -> 0x40;  // VK_ACCESS_SHADER_WRITE_BIT
            case GRAPHICS_TO_COMPUTE -> 0x540;                     // SHADER_WRITE | COLOR_ATTACHMENT_WRITE | DEPTH_STENCIL_ATTACHMENT_WRITE
            case RENDER_TARGET_TO_SHADER_READ -> 0x100;            // VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT
            case DEPTH_WRITE_TO_SHADER_READ -> 0x400;              // VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT
            case ALL -> 0x18000;                                   // MEMORY_READ_BIT | MEMORY_WRITE_BIT
        };
        int dstAccess = switch (scope) {
            case COMPUTE_TO_COMPUTE, GRAPHICS_TO_COMPUTE -> 0x60;  // SHADER_READ_BIT | SHADER_WRITE_BIT
            case COMPUTE_TO_GRAPHICS -> 0x2E;                      // INDEX_READ | VERTEX_ATTRIBUTE_READ | UNIFORM_READ | SHADER_READ
            case RENDER_TARGET_TO_SHADER_READ,
                 DEPTH_WRITE_TO_SHADER_READ -> 0x20;               // VK_ACCESS_SHADER_READ_BIT
            case ALL -> 0x18000;                                   // MEMORY_READ_BIT | MEMORY_WRITE_BIT
        };
        try (var a = Arena.ofConfined()) {
            var barrier = struct(a, 24, 46); // VK_STRUCTURE_TYPE_MEMORY_BARRIER
            i(barrier, 16, srcAccess);
            i(barrier, 20, dstAccess);
            d.vk.cmdPipelineMemoryBarrier(slot.cmd, srcStage, dstStage, barrier);
        }
    }

    /// Clears cached binding state between programmable passes.
    private void clearBoundProgrammableState() {
        boundPipeline = null;
        Arrays.fill(boundGroups, null);
        Arrays.fill(boundDynamicOffsets, null);
        Arrays.fill(boundVertexBuffers, null);
        Arrays.fill(boundVertexOffsets, 0L);
        boundIndexBuffer = null;
        boundIndexOffset = 0L;
    }

    /// Abandoned recordings have no effect on queue-visible layout state.
    @Override public void close() {
        if (closed) return;
        closed = true;
        if (!submitted) {
            original.forEach((texture, layout) -> texture.layout = layout);
            d.abort(this);
        }
    }
}
