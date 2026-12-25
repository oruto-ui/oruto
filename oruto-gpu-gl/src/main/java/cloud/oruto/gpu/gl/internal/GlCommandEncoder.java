package cloud.oruto.gpu.gl.internal;

import cloud.oruto.base.color.Color;
import cloud.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static cloud.oruto.gpu.gl.internal.GlBindings.*;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;

/// Zero-allocation OpenGL 3.3 Core / OpenGL ES 3.0 command encoder reusing device-owned scratch state.
@NotNullByDefault
final class GlCommandEncoder implements GpuCommandEncoder {
    /// Owning logical device.
    private final GlDevice device;
    /// Active render target for the open pass.
    private @Nullable GlTexture target;
    /// Active viewport for the open pass.
    private int vpX, vpY, vpW, vpH;
    /// Reusable snapshot textures for feedback-loop avoidance and separable blend backdrops.
    private @Nullable GlTexture sourceCopy, auxCopy, backdropCopy;
    /// Cached pass state to minimize redundant GL calls.
    private int boundProgram = -1;
    private @Nullable GpuBlendState boundBlend;
    private int boundSampler0 = -1, boundSampler1 = -1;
    private int boundTex0 = -1, boundTex1 = -1, boundTex2 = -1;
    private int scissorX, scissorY, scissorW = -1, scissorH;
    private boolean uniformValid;
    private float lastU0, lastU1, lastAdv, lastSamp, lastVw, lastVh;
    /// Encoder lifecycle flags.
    private boolean closed, sealed;

    /// Creates a reusable encoder bound to a single logical device.
    GlCommandEncoder(GlDevice device) {
        this.device = device;
    }

    /// Resets per-frame encoder flags before reuse.
    void reset() {
        closed = sealed = false;
        target = null;
        boundProgram = -1;
        boundBlend = null;
        boundSampler0 = boundSampler1 = -1;
        boundTex0 = boundTex1 = boundTex2 = -1;
        scissorW = -1;
        uniformValid = false;
    }

    /// Binds a top-left FBO color attachment and initializes viewport/scissor state.
    @Override public void beginRenderPass(GpuTexture destination, GpuLoadOp load, GpuViewport vp) {
        if (closed || sealed || target != null) throw new IllegalStateException("Invalid render pass start");
        var tex = device.texture(destination);
        if ((tex.usageMask() & GpuTextureUsage.RENDER_TARGET.mask()) == 0
                || vp.x() < 0 || vp.y() < 0
                || vp.x() + vp.width() > tex.width() || vp.y() + vp.height() > tex.height()) {
            throw new IllegalArgumentException("Invalid render attachment or viewport");
        }
        device.ensureCurrent();
        var gl = device.gl;
        target = tex;
        vpX = vp.x();
        vpY = vp.y();
        vpW = vp.width();
        vpH = vp.height();

        gl.bindFramebuffer(GL_FRAMEBUFFER, tex.framebuffer());
        gl.viewport(vpX, vpY, vpW, vpH);
        gl.bindVertexArray(device.vao);
        gl.bindBufferRange(GL_UNIFORM_BUFFER, 0, device.uniformBuffer, 0, 32);
        gl.disable(GL_CULL_FACE);
        gl.disable(GL_DEPTH_TEST);
        gl.enable(GL_BLEND);
        gl.enable(GL_SCISSOR_TEST);
        gl.colorMask(true, true, true, true);
        gl.blendEquationSeparate(GL_FUNC_ADD, GL_FUNC_ADD);

        if (load.action() == GpuLoadAction.CLEAR) {
            var c = load.clearColor().toLinearSrgb();
            float a = c.alpha();
            float r = c.c0() * a;
            float g = c.c1() * a;
            float b = c.c2() * a;
            if (device.isGles() && tex.internalFormat == GL_SRGB8_ALPHA8) {
                // GLES 3.0 glClear does not apply linear->sRGB encoding on SRGB8_ALPHA8 attachments.
                r = Color.linearToSrgb(r);
                g = Color.linearToSrgb(g);
                b = Color.linearToSrgb(b);
            }
            gl.disable(GL_SCISSOR_TEST);
            gl.clearColor(r, g, b, a);
            gl.clear(GL_COLOR_BUFFER_BIT);
            gl.enable(GL_SCISSOR_TEST);
            scissorW = -1;
        }
        applyScissor(vpX, vpY, vpW, vpH);
    }

    /// Sets the top-left physical scissor rectangle without any Y inversion.
    @Override public void setScissor(int x, int y, int width, int height) {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        int left = Math.clamp(x, 0, target.width());
        int top = Math.clamp(y, 0, target.height());
        int w = Math.clamp((long) x + width, left, target.width()) - left;
        int h = Math.clamp((long) y + height, top, target.height()) - top;
        applyScissor(left, top, w, h);
    }

    /// Issues `glScissor` only when the clamped rectangle actually changed.
    private void applyScissor(int x, int y, int w, int h) {
        if (scissorW == w && scissorH == h && scissorX == x && scissorY == y && !device.scissorDirty) return;
        device.scissorDirty = false;
        scissorX = x;
        scissorY = y;
        scissorW = w;
        scissorH = h;
        device.gl.scissor(x, y, w, h);
    }

    /// Takes a bit-exact GPU copy of the source texture using `glBlitFramebuffer`.
    private GlTexture snapshot(GlTexture source, int slot) {
        @Nullable GlTexture copy = switch (slot) {
            case 0 -> sourceCopy;
            case 1 -> auxCopy;
            default -> backdropCopy;
        };
        if (copy == null || copy.width() != source.width() || copy.height() != source.height()
                || copy.internalFormat != source.internalFormat) {
            if (copy != null) copy.close();
            int usage = GpuTextureUsage.SAMPLED.mask() | GpuTextureUsage.RENDER_TARGET.mask();
            copy = new GlTexture(device, new GpuTextureDescriptor(source.width(), source.height(),
                    source.format(), usage, "GL Snapshot"), source.internalFormat);
            device.live.remove(copy);
            if (slot == 0) sourceCopy = copy;
            else if (slot == 1) auxCopy = copy;
            else backdropCopy = copy;
        }
        var gl = device.gl;
        int srcFbo = source.framebuffer();
        int dstFbo = copy.framebuffer();
        gl.disable(GL_SCISSOR_TEST);
        if (!device.isGles()) gl.disable(GL_FRAMEBUFFER_SRGB);
        gl.bindFramebuffer(GL_READ_FRAMEBUFFER, srcFbo);
        gl.bindFramebuffer(GL_DRAW_FRAMEBUFFER, dstFbo);
        gl.blitFramebuffer(0, 0, source.width(), source.height(),
                0, 0, copy.width(), copy.height(), GL_COLOR_BUFFER_BIT, GL_NEAREST);
        if (!device.isGles()) gl.enable(GL_FRAMEBUFFER_SRGB);
        gl.enable(GL_SCISSOR_TEST);
        // Restore active target framebuffer and scissor.
        var active = target;
        if (active != null) {
            gl.bindFramebuffer(GL_FRAMEBUFFER, active.framebuffer());
        }
        device.scissorDirty = true;
        applyScissor(scissorX, scissorY, scissorW, scissorH);
        return copy;
    }

    /// Binds textures, samplers, blend mode, UBO, VAO instance stream, and executes an instanced triangle strip draw.
    @Override public void drawInstanced(GpuPipelineKind pipeline, GpuBlendState blend, GpuBuffer instances,
            int offset, int count, int stride, @Nullable GpuTexture texture0, GpuFilterMode filter0,
            @Nullable GpuTexture texture1, GpuFilterMode filter1, float u0, float u1, float u2, float u3) {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        if (!(instances instanceof GlBuffer data) || data.device != device || data.closed
                || stride != 64 || offset < 0 || count < 0 || offset + (long) count * stride > data.byteSize()) {
            throw new IllegalArgumentException("Invalid instance span");
        }
        if (count == 0 || scissorW == 0 || scissorH == 0) return;
        int program = device.program(pipeline);
        if (program == 0) {
            throw new UnsupportedOperationException("Pipeline unavailable: " + pipeline);
        }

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
            advanced = -1;
            blend = GpuBlendState.DST_OUT;
        }
        // Match Vulkan parity handling for sRGB blending precision on textured triangle meshes.
        if (pipeline == GpuPipelineKind.TRIANGLE_MESH && texture0 != null && blend == GpuBlendState.SRC_OVER_PREMULTIPLIED) {
            advanced = 5;
            blend = GpuBlendState.SRC;
        }

        int sampling = filter0 == GpuFilterMode.LINEAR ? 1 : 0;
        if (pipeline == GpuPipelineKind.TRIANGLE_MESH && texture0 != null) sampling |= 4 | ((int) u3 & 8);
        @Nullable GlTexture source = texture0 == null ? null : device.texture(texture0);
        @Nullable GlTexture aux = texture1 == null ? null : device.texture(texture1);
        if (source != null && (source.format() == GpuTextureFormat.RGBA16_FLOAT
                || (source.usageMask() & GpuTextureUsage.RENDER_TARGET.mask()) != 0)) {
            sampling += 2;
        }
        if (pipeline == GpuPipelineKind.GLYPH_QUAD && source != null && source.format() == GpuTextureFormat.R8_UNORM) {
            sampling += 4;
        }

        // Snapshot before binding to avoid framebuffer feedback loops on any target or separable blend.
        if (source == target) source = snapshot(source, 0);
        if (aux == target) aux = snapshot(aux, 1);
        @Nullable GlTexture backdrop = advanced > 0 ? snapshot(target, 2) : null;

        var gl = device.gl;
        float advF = advanced;
        float sampF = sampling;
        float vwF = vpW;
        float vhF = vpH;
        if (!uniformValid || lastU0 != u0 || lastU1 != u1 || lastAdv != advF
                || lastSamp != sampF || lastVw != vwF || lastVh != vhF) {
            uniformValid = true;
            lastU0 = u0;
            lastU1 = u1;
            lastAdv = advF;
            lastSamp = sampF;
            lastVw = vwF;
            lastVh = vhF;
            MemorySegment ubo = device.uniformScratch;
            ubo.set(JAVA_FLOAT, 0, u0);
            ubo.set(JAVA_FLOAT, 4, u1);
            ubo.set(JAVA_FLOAT, 8, advF);
            ubo.set(JAVA_FLOAT, 12, sampF);
            ubo.set(JAVA_FLOAT, 16, vwF);
            ubo.set(JAVA_FLOAT, 20, vhF);
            ubo.set(JAVA_FLOAT, 24, 0f);
            ubo.set(JAVA_FLOAT, 28, 0f);
            gl.bindBuffer(GL_UNIFORM_BUFFER, device.uniformBuffer);
            gl.bufferSubData(GL_UNIFORM_BUFFER, 0, 32, ubo);
        }

        if (boundProgram != program) {
            boundProgram = program;
            gl.useProgram(program);
        }
        if (boundBlend != blend) {
            boundBlend = blend;
            applyBlend(gl, blend);
        }

        int s0 = filter0 == GpuFilterMode.LINEAR ? device.linearSampler : device.nearestSampler;
        int s1 = filter1 == GpuFilterMode.LINEAR ? device.linearSampler : device.nearestSampler;
        if (boundSampler0 != s0) {
            boundSampler0 = s0;
            gl.bindSampler(0, s0);
        }
        if (boundSampler1 != s1) {
            boundSampler1 = s1;
            gl.bindSampler(1, s1);
        }

        int t0 = source == null ? device.dummyTexture.handle : source.handle;
        int t1 = aux == null ? device.dummyTexture.handle : aux.handle;
        int t2 = backdrop == null ? device.dummyTexture.handle : backdrop.handle;
        if (boundTex0 != t0 || device.textureUnitDirty[0]) {
            boundTex0 = t0;
            device.textureUnitDirty[0] = false;
            gl.activeTexture(GL_TEXTURE0);
            gl.bindTexture(GL_TEXTURE_2D, t0);
        }
        if (boundTex1 != t1 || device.textureUnitDirty[1]) {
            boundTex1 = t1;
            device.textureUnitDirty[1] = false;
            gl.activeTexture(GL_TEXTURE0 + 1);
            gl.bindTexture(GL_TEXTURE_2D, t1);
        }
        if (boundTex2 != t2 || device.textureUnitDirty[2]) {
            boundTex2 = t2;
            device.textureUnitDirty[2] = false;
            gl.activeTexture(GL_TEXTURE0 + 2);
            gl.bindTexture(GL_TEXTURE_2D, t2);
        }

        if (device.boundVertexBuffer != data.handle || device.boundVertexOffset != offset) {
            device.boundVertexBuffer = data.handle;
            device.boundVertexOffset = offset;
            gl.bindBuffer(GL_ARRAY_BUFFER, data.handle);
            for (int i = 0; i < 4; i++) {
                gl.enableVertexAttribArray(i);
                gl.vertexAttribPointer(i, 4, GL_FLOAT, false, stride, offset + i * 16L);
                gl.vertexAttribDivisor(i, 1);
            }
        }

        gl.drawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, count);
    }

    /// Maps portable premultiplied Porter-Duff operators to `glBlendFuncSeparate`.
    private static void applyBlend(GlBindings gl, GpuBlendState mode) {
        int src = GL_ONE;
        int dst = GL_ONE_MINUS_SRC_ALPHA;
        int srcA = GL_ONE;
        int dstA = GL_ONE_MINUS_SRC_ALPHA;
        switch (mode) {
            case SRC, MULTIPLY, OVERLAY, DARKEN, LIGHTEN -> {
                dst = GL_ZERO;
                dstA = GL_ZERO;
            }
            case CLEAR -> {
                src = GL_ZERO;
                dst = GL_ZERO;
                srcA = GL_ZERO;
                dstA = GL_ZERO;
            }
            case DST_OVER -> {
                src = GL_ONE_MINUS_DST_ALPHA;
                dst = GL_ONE;
                srcA = GL_ONE_MINUS_DST_ALPHA;
                dstA = GL_ONE;
            }
            case SRC_IN -> {
                src = GL_DST_ALPHA;
                dst = GL_ZERO;
                srcA = GL_DST_ALPHA;
                dstA = GL_ZERO;
            }
            case DST_IN -> {
                src = GL_ZERO;
                dst = GL_SRC_ALPHA;
                srcA = GL_ZERO;
                dstA = GL_SRC_ALPHA;
            }
            case SRC_OUT -> {
                src = GL_ONE_MINUS_DST_ALPHA;
                dst = GL_ZERO;
                srcA = GL_ONE_MINUS_DST_ALPHA;
                dstA = GL_ZERO;
            }
            case DST_OUT -> {
                src = GL_ZERO;
                dst = GL_ONE_MINUS_SRC_ALPHA;
                srcA = GL_ZERO;
                dstA = GL_ONE_MINUS_SRC_ALPHA;
            }
            case SRC_ATOP -> {
                src = GL_DST_ALPHA;
                dst = GL_ONE_MINUS_SRC_ALPHA;
                srcA = GL_DST_ALPHA;
                dstA = GL_ONE_MINUS_SRC_ALPHA;
            }
            case PLUS -> {
                dst = GL_ONE;
                dstA = GL_ONE;
            }
            case SCREEN -> {
                dst = GL_ONE_MINUS_SRC_COLOR;
                dstA = GL_ONE_MINUS_SRC_ALPHA;
            }
            case DUAL_SOURCE_LCD -> {
                dst = GL_ONE_MINUS_SRC1_COLOR;
                dstA = GL_ONE_MINUS_SRC1_ALPHA;
            }
            case SRC_OVER_PREMULTIPLIED -> {}
        }
        gl.blendFuncSeparate(src, dst, srcA, dstA);
    }

    /// Ends the active render pass.
    @Override public void endRenderPass() {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        target = null;
    }

    /// Validates that the encoder is ready for queue submission.
    void seal() {
        if (sealed || closed || target != null) throw new IllegalStateException("Invalid frame submission");
        sealed = true;
    }

    /// Releases reusable snapshot textures on device teardown.
    void dispose() {
        if (sourceCopy != null) sourceCopy.close();
        if (auxCopy != null) auxCopy.close();
        if (backdropCopy != null) backdropCopy.close();
        sourceCopy = auxCopy = backdropCopy = null;
    }

    /// Closes the encoder and returns ownership to the device.
    @Override public void close() {
        if (closed) return;
        closed = true;
        target = null;
        device.finishEncoder(this);
    }
}
