package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.IdentityHashMap;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;
import static java.lang.foreign.ValueLayout.*;

/// Records ordered UI and hardware Z-buffered 3D passes with frame-private input data and descriptors.
@NotNullByDefault
final class VulkanEncoder implements GPUCommandEncoder, GPU3DCapability {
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
    /// Pixel viewport retained across suspensions.
    private @Nullable GPUViewport viewport;
    /// Clipped render bounds retained across suspensions.
    private int left, top, width, height;

    /// Exposes the hardware Z-buffer 3D command capability.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GPU3DCapability.class ? type.cast(this) : null;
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
        if (closed || submitted || target != null) throw new IllegalStateException("Invalid encoder state");
    }

    /// Binds a color attachment and initializes dynamic raster state.
    @Override public void beginRenderPass(GPUTexture destination, GPULoadOp load, GPUViewport vp) {
        finish();
        var t = d.texture(destination);
        if ((t.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) == 0
                || vp.x() + vp.width() > t.width() || vp.y() + vp.height() > t.height()) {
            throw new IllegalArgumentException("Invalid render attachment or viewport");
        }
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
        if (closed || target == null) throw new IllegalStateException("No active pass");
        left = Math.clamp(x, 0, target.width());
        top = Math.clamp(y, 0, target.height());
        width = Math.clamp((long) x + w, left, target.width()) - left;
        height = Math.clamp((long) y + h, top, target.height()) - top;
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
        if (closed || target == null) throw new IllegalStateException("No active pass");
        if (in3dPass) throw new IllegalStateException("Cannot draw 2D inside a 3D pass");
        long size = (long) count * stride;
        if (!(instances instanceof VulkanBuffer data) || data.device != d || data.closed || stride != 64
                || offset < 0 || count < 0 || offset + size > data.byteSize()) {
            throw new IllegalArgumentException("Invalid instance span");
        }
        if (count == 0 || width == 0 || height == 0) return;
        int advanced = switch (blend) {
            case MULTIPLY -> 1;
            case OVERLAY -> 2;
            case DARKEN -> 3;
            case LIGHTEN -> 4;
            default -> 0;
        };
        if (advanced != 0 && pipeline != GPUPipelineKind.LAYER_COMPOSITE && pipeline != GPUPipelineKind.TRIANGLE_MESH) {
            throw new UnsupportedOperationException("Advanced blending requires an isolated layer");
        }
        if ((pipeline == GPUPipelineKind.LAYER_COMPOSITE || pipeline == GPUPipelineKind.TRIANGLE_MESH)
                && blend == GPUBlendState.CLEAR) {
            advanced = -1;
            blend = GPUBlendState.DST_OUT;
        }
        // Fixed-function sRGB blending can quantize nearly opaque texels before composition.
        if (pipeline == GPUPipelineKind.TRIANGLE_MESH && texture0 != null && blend == GPUBlendState.SRC_OVER_PREMULTIPLIED) {
            advanced = 5;
            blend = GPUBlendState.SRC;
        }
        int sampling = filter0 == GPUFilterMode.LINEAR ? 1 : 0;
        if (pipeline == GPUPipelineKind.TRIANGLE_MESH && texture0 != null) sampling |= 4 | ((int)u3 & 8);
        var source = texture0 == null ? d.dummy : d.texture(texture0);
        var aux = texture1 == null ? d.dummy : d.texture(texture1);
        var backdrop = d.dummy;
        if (source.format() == GPUTextureFormat.RGBA16_FLOAT
                || source.format() == GPUTextureFormat.RGB10A2_UNORM
                || (source.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) != 0) sampling += 2;
        if (pipeline == GPUPipelineKind.GLYPH_QUAD && source.format() == GPUTextureFormat.R8_UNORM) sampling += 4;
        if (advanced > 0 || needsBarrier(source) || needsBarrier(aux)) {
            d.vk.cmdEndRenderPass(slot.cmd);
            source = sampled(source, aux, null);
            aux = sampled(aux, source, null);
            if (advanced > 0) backdrop = target.snapshot(slot, source, aux, target);
            start(GPULoadOp.load());
        }
        var uniforms = slot.uniforms.reserve(32);
        var bytes = uniforms.pixels.asSlice(slot.uniforms.offset, 32);
        f(bytes, 0, u0);
        f(bytes, 4, u1);
        f(bytes, 8, advanced);
        f(bytes, 12, sampling);
        f(bytes, 16, viewport.width());
        f(bytes, 20, viewport.height());
        put(bytes, 24, 0);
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
        if (closed || target == null || in3dPass) throw new IllegalStateException("No active pass");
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
        if (depth.format() != GPUTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("Depth attachment must be DEPTH32_FLOAT");
        }
        if (color.width() != depth.width() || color.height() != depth.height()) {
            throw new IllegalArgumentException("Color and depth attachment dimensions must match");
        }
        if ((color.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) == 0
                || (depth.usageMask() & GPUTextureUsage.DEPTH_ATTACHMENT.mask()) == 0) {
            throw new IllegalArgumentException("Attachments missing RENDER_TARGET or DEPTH_ATTACHMENT usage");
        }
        if (vp.x() < 0 || vp.y() < 0 || vp.width() <= 0 || vp.height() <= 0
                || (long) vp.x() + vp.width() > color.width()
                || (long) vp.y() + vp.height() > color.height()) {
            throw new IllegalArgumentException("Invalid 3D viewport");
        }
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
        if (closed || !in3dPass || target == null) throw new IllegalStateException("No active 3D pass");
        if (!(vertexBuffer instanceof VulkanBuffer vb) || vb.device != d || vb.closed) {
            throw new IllegalArgumentException("Invalid vertex buffer");
        }
        if (!(uniformBuffer instanceof VulkanBuffer ub) || ub.device != d || ub.closed) {
            throw new IllegalArgumentException("Invalid uniform buffer");
        }
        if (vertexOffsetBytes < 0 || vertexCount < 0 || uniformOffsetBytes < 0
                || uniformOffsetBytes + (long) GPU3DPipelineKind.UNIFORM_SIZE_BYTES > ub.byteSize()) {
            throw new IllegalArgumentException("Buffer offset out of bounds");
        }
        long vBytes;
        @Nullable VulkanBuffer ib = null;
        if (indexBuffer != null) {
            if (!(indexBuffer instanceof VulkanBuffer ibVal) || ibVal.device != d || ibVal.closed) {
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
        if (closed || !in3dPass || target == null) throw new IllegalStateException("No active 3D pass");
        d.vk.cmdEndRenderPass(slot.cmd);
        target = null;
        depthTarget = null;
        in3dPass = false;
        viewport = null;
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
