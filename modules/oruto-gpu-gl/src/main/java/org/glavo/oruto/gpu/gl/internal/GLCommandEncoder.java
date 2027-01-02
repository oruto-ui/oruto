package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.oruto.gpu.gl.internal.GLBindings.*;

/// Zero-allocation OpenGL 3.3 Core / OpenGL ES 3.0 command encoder reusing device-owned scratch state.
@NotNullByDefault
final class GLCommandEncoder implements GPUCommandEncoder, GPU3DCapability, GPUProgrammableEncoder {
    /// Owning logical device.
    private final GLDevice device;
    /// Active render target for the open pass.
    private @Nullable GLTexture target;
    /// True while recording inside a hardware Z-buffered 3D pass.
    private boolean in3dPass;
    /// True while recording inside a programmable render pass.
    private boolean inProgrammablePass;
    /// Active programmable render pass descriptor, or `null` outside a programmable pass.
    private @Nullable GPURenderPassDescriptor programmablePass;
    /// Currently bound programmable render pipeline, or `null` if none is bound.
    private @Nullable GLRenderPipeline boundRenderPipeline;
    /// Bound vertex/instance buffers indexed by slot inside a programmable pass.
    private @Nullable GLBuffer[] progVertexBuffers = new GLBuffer[8];
    /// Byte offsets paired with {@link #progVertexBuffers}.
    private long[] progVertexOffsets = new long[8];
    /// Whether programmable vertex attribute state must be rebound before the next draw.
    private boolean progVertexDirty = true;
    /// Attribute locations currently enabled on the programmable VAO.
    private int[] progEnabledAttribs = new int[16];
    /// Number of valid entries in {@link #progEnabledAttribs}.
    private int progEnabledAttribCount;
    /// Bound index buffer inside a programmable pass.
    private @Nullable GLBuffer progIndexBuffer;
    /// Starting byte offset in {@link #progIndexBuffer}.
    private long progIndexOffset;
    /// Highest texture unit touched during the active programmable pass.
    private int progMaxBoundSamplerUnit = -1;
    /// Number of color attachments bound on the programmable FBO.
    private int progColorAttachmentCount;
    /// Whether a depth attachment is bound on the programmable FBO.
    private boolean progHasDepthAttachment;
    /// True while recording inside a compute pass.
    private boolean inComputePass;
    /// Currently bound compute pipeline, or `null` if none is bound.
    private @Nullable GLComputePipeline boundComputePipeline;
    /// Highest texture unit touched during the active compute pass.
    private int computeMaxBoundSamplerUnit = -1;
    /// Highest image unit touched during the active compute pass.
    private int computeMaxBoundImageUnit = -1;

    /// Exposes the hardware Z-buffer 3D and programmable render pass capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == GPU3DCapability.class) return type.cast(this);
        if (type == GPUProgrammableEncoder.class) return type.cast(this);
        return null;
    }
    /// Active viewport for the open pass.
    private int vpX, vpY, vpW, vpH;
    /// Reusable snapshot textures for feedback-loop avoidance and separable blend backdrops.
    private @Nullable GLTexture sourceCopy, auxCopy, backdropCopy;
    /// Cached pass state to minimize redundant GL calls.
    private int boundProgram = -1;
    private @Nullable GPUBlendState boundBlend;
    private int boundSampler0 = -1, boundSampler1 = -1;
    private int boundTex0 = -1, boundTex1 = -1, boundTex2 = -1;
    private int scissorX, scissorY, scissorW = -1, scissorH;
    private boolean uniformValid;
    private float lastU0, lastU1;
    /// Cached shader flags and viewport dimensions.
    private int lastAdv, lastSamp, lastVw, lastVh;
    /// Encoder lifecycle flags.
    private boolean closed, sealed;

    /// Creates a reusable encoder bound to a single logical device.
    GLCommandEncoder(GLDevice device) {
        this.device = device;
    }

    /// Resets per-frame encoder flags before reuse.
    void reset() {
        closed = sealed = false;
        target = null;
        in3dPass = false;
        inProgrammablePass = false;
        programmablePass = null;
        boundRenderPipeline = null;
        progIndexBuffer = null;
        progIndexOffset = 0L;
        progVertexDirty = true;
        progMaxBoundSamplerUnit = -1;
        progColorAttachmentCount = 0;
        progHasDepthAttachment = false;
        inComputePass = false;
        boundComputePipeline = null;
        computeMaxBoundSamplerUnit = -1;
        computeMaxBoundImageUnit = -1;
        java.util.Arrays.fill(progVertexBuffers, null);
        boundProgram = -1;
        boundBlend = null;
        boundSampler0 = boundSampler1 = -1;
        boundTex0 = boundTex1 = boundTex2 = -1;
        scissorW = -1;
        uniformValid = false;
    }

    /// Binds a top-left FBO color attachment and initializes viewport/scissor state.
    @Override public void beginRenderPass(GPUTexture destination, GPULoadOp load, GPUViewport vp) {
        if (closed || sealed || target != null || inComputePass) {
            throw new IllegalStateException("Invalid render pass start");
        }
        var tex = device.texture(destination);
        if ((tex.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) == 0) {
            throw new IllegalArgumentException("Texture lacks RENDER_TARGET usage");
        }
        GPUCommandValidation.validateViewport(tex, vp);
        device.ensureCurrent();
        var gl = device.gl;
        int fbo = tex.framebuffer();
        target = tex;
        vpX = vp.x();
        vpY = vp.y();
        vpW = vp.width();
        vpH = vp.height();

        gl.bindFramebuffer(GL_FRAMEBUFFER, fbo);
        gl.viewport(vpX, vpY, vpW, vpH);
        gl.bindVertexArray(device.vao);
        gl.bindBufferRange(GL_UNIFORM_BUFFER, 0, device.uniformBuffer, 0, GPUCommandValidation.FRAME_UNIFORMS_BYTES);
        gl.disable(GL_CULL_FACE);
        gl.disable(GL_DEPTH_TEST);
        gl.enable(GL_BLEND);
        gl.enable(GL_SCISSOR_TEST);
        gl.colorMask(true, true, true, true);
        gl.blendEquationSeparate(GL_FUNC_ADD, GL_FUNC_ADD);

        if (load.action() == GPULoadAction.CLEAR) {
            var c = load.clearColor().toLinearSRGB();
            float a = c.alpha();
            float r = c.c0() * a;
            float g = c.c1() * a;
            float b = c.c2() * a;
            if (device.encodeSrgbClear && tex.internalFormat == GL_SRGB8_ALPHA8) {
                r = Color.linearToSRGB(r);
                g = Color.linearToSRGB(g);
                b = Color.linearToSRGB(b);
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
    private GLTexture snapshot(GLTexture source, int slot) {
        @Nullable GLTexture copy = switch (slot) {
            case 0 -> sourceCopy;
            case 1 -> auxCopy;
            default -> backdropCopy;
        };
        if (copy == null || copy.width() != source.width() || copy.height() != source.height()
                || copy.internalFormat != source.internalFormat) {
            if (copy != null) copy.close();
            int usage = GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.RENDER_TARGET.mask();
            copy = new GLTexture(device, new GPUTextureDescriptor(source.width(), source.height(),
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
        if (!device.isGLES()) gl.disable(GL_FRAMEBUFFER_SRGB);
        gl.bindFramebuffer(GL_READ_FRAMEBUFFER, srcFbo);
        gl.bindFramebuffer(GL_DRAW_FRAMEBUFFER, dstFbo);
        gl.blitFramebuffer(0, 0, source.width(), source.height(),
                0, 0, copy.width(), copy.height(), GL_COLOR_BUFFER_BIT, GL_NEAREST);
        if (!device.isGLES()) gl.enable(GL_FRAMEBUFFER_SRGB);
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
    @Override public void drawInstanced(GPUPipelineKind pipeline, GPUBlendState blend, GPUBuffer instances,
            int offset, int count, int stride, @Nullable GPUTexture texture0, GPUFilterMode filter0,
            @Nullable GPUTexture texture1, GPUFilterMode filter1, float u0, float u1, float u2, float u3) {
        if (closed || target == null) throw new IllegalStateException("No active pass");
        if (!(instances instanceof GLBuffer data) || data.device != device || data.closed) {
            throw new IllegalArgumentException("Invalid instance span");
        }
        GPUCommandValidation.validateInstanceSpan(in3dPass, data.byteSize(), offset, count, stride);
        if (count == 0 || scissorW == 0 || scissorH == 0) return;
        int program = device.pipelines.program(pipeline);
        if (program == 0) {
            throw new UnsupportedOperationException("Pipeline unavailable: " + pipeline);
        }

        int advanced = GPUCommandValidation.resolveSRGBBlend(pipeline, blend, texture0);
        blend = advanced > 0 ? GPUBlendState.SRC : GPUCommandValidation.effectiveBlend(pipeline, blend);

        int sampling = GPUCommandValidation.computeSamplingFlags(pipeline, texture0, filter0, u3);
        @Nullable GLTexture source = texture0 == null ? null : device.texture(texture0);
        @Nullable GLTexture aux = texture1 == null ? null : device.texture(texture1);

        // Snapshot before binding to avoid framebuffer feedback loops on any target or separable blend.
        if (source == target) source = snapshot(source, 0);
        if (aux == target) aux = snapshot(aux, 1);
        @Nullable GLTexture backdrop = advanced > 0 ? snapshot(target, 2) : null;

        var gl = device.gl;
        if (!uniformValid || lastU0 != u0 || lastU1 != u1 || lastAdv != advanced
                || lastSamp != sampling || lastVw != vpW || lastVh != vpH) {
            uniformValid = true;
            lastU0 = u0;
            lastU1 = u1;
            lastAdv = advanced;
            lastSamp = sampling;
            lastVw = vpW;
            lastVh = vpH;
            MemorySegment ubo = device.uniformScratch;
            GPUCommandValidation.packFrameUniforms(ubo, 0, u0, u1, advanced, sampling, vpW, vpH);
            gl.bindBuffer(GL_UNIFORM_BUFFER, device.uniformBuffer);
            gl.bufferSubData(GL_UNIFORM_BUFFER, 0, GPUCommandValidation.FRAME_UNIFORMS_BYTES, ubo);
        }

        if (boundProgram != program) {
            boundProgram = program;
            gl.useProgram(program);
        }
        if (boundBlend != blend) {
            boundBlend = blend;
            applyBlend(gl, blend);
        }

        int s0 = filter0 == GPUFilterMode.LINEAR ? device.linearSampler : device.nearestSampler;
        int s1 = filter1 == GPUFilterMode.LINEAR ? device.linearSampler : device.nearestSampler;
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
    private static void applyBlend(GLBindings gl, GPUBlendState mode) {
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
        if (closed || target == null || in3dPass || inProgrammablePass) throw new IllegalStateException("No active pass");
        target = null;
    }

    // --- GPU3DCapability ---

    @Override public void begin3DPass(GPUTexture colorTarget, GPUTexture depthTarget, GPULoadOp colorLoadOp,
                                      boolean clearDepth, float clearDepthValue, GPUViewport vp) {
        if (closed || sealed || target != null || inComputePass) {
            throw new IllegalStateException("Invalid 3D pass start");
        }
        var color = device.texture(colorTarget);
        var depth = device.texture(depthTarget);
        GPUCommandValidation.validate3DPassAttachments(color, depth);
        GPUCommandValidation.validateViewport(color, vp);
        device.ensureCurrent();
        device.pipelines.ensureMesh3D();
        var gl = device.gl;

        int fbo = device.pipelines.depthFBO();
        gl.bindFramebuffer(GL_FRAMEBUFFER, fbo);
        gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color.handle, 0);
        gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depth.handle, 0);
        int status = gl.checkFramebufferStatus(GL_FRAMEBUFFER);
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, 0, 0);
            gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, 0, 0);
            throw new IllegalStateException("Incomplete 3D framebuffer: 0x" + Integer.toHexString(status));
        }

        target = color;
        in3dPass = true;
        vpX = vp.x(); vpY = vp.y(); vpW = vp.width(); vpH = vp.height();

        gl.viewport(vpX, vpY, vpW, vpH);
        gl.bindVertexArray(device.pipelines.meshVAO());
        gl.enable(GL_BLEND);
        gl.enable(GL_SCISSOR_TEST);
        gl.colorMask(true, true, true, true);
        gl.blendEquationSeparate(GL_FUNC_ADD, GL_FUNC_ADD);
        // GLSLEmitter flips clip-space Y into top-left FBO row 0, inverting triangle winding inside the FBO.
        gl.frontFace(GL_CW);

        int clearMask = 0;
        if (colorLoadOp.action() == GPULoadAction.CLEAR) {
            var c = colorLoadOp.clearColor().toLinearSRGB();
            float a = c.alpha();
            float r = c.c0() * a, g = c.c1() * a, b = c.c2() * a;
            if (device.encodeSrgbClear && color.internalFormat == GL_SRGB8_ALPHA8) {
                r = Color.linearToSRGB(r);
                g = Color.linearToSRGB(g);
                b = Color.linearToSRGB(b);
            }
            gl.clearColor(r, g, b, a);
            clearMask |= GL_COLOR_BUFFER_BIT;
        }
        if (clearDepth) {
            gl.depthMask(true);
            gl.clearDepth(clearDepthValue);
            clearMask |= GL_DEPTH_BUFFER_BIT;
        }
        if (clearMask != 0) {
            gl.disable(GL_SCISSOR_TEST);
            gl.clear(clearMask);
            gl.enable(GL_SCISSOR_TEST);
        }
        scissorW = -1;
        applyScissor(vpX, vpY, vpW, vpH);
        boundProgram = -1;
        boundBlend = null;
        boundSampler0 = boundSampler1 = -1;
        boundTex0 = boundTex1 = boundTex2 = -1;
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
        if (!(vertexBuffer instanceof GLBuffer vb) || vb.device != device || vb.closed) {
            throw new IllegalArgumentException("Invalid vertex buffer");
        }
        if (!(uniformBuffer instanceof GLBuffer ub) || ub.device != device || ub.closed) {
            throw new IllegalArgumentException("Invalid uniform buffer");
        }
        if (indexBuffer != null && (!(indexBuffer instanceof GLBuffer index)
                || index.device != device || index.closed)) {
            throw new IllegalArgumentException("Invalid index buffer");
        }
        @Nullable GLBuffer ib = (GLBuffer) indexBuffer;
        long vBytes = GPUCommandValidation.validate3DMeshBounds(vb, vertexOffsetBytes, vertexCount,
                ib, indexOffsetBytes, indexCount, ub, uniformOffsetBytes);
        if (vBytes == 0) return;
        var gl = device.gl;
        int prog = device.pipelines.meshProgram(pipeline);
        gl.useProgram(prog);
        applyBlend(gl, blendState);

        if (depthState.testEnabled()) {
            gl.enable(GL_DEPTH_TEST);
            gl.depthFunc(switch (depthState.compareOp()) {
                case ALWAYS -> GL_ALWAYS;
                case LESS -> GL_LESS;
                case LESS_EQUAL -> GL_LEQUAL;
                case GREATER -> GL_GREATER;
                case GREATER_EQUAL -> GL_GEQUAL;
            });
        } else {
            gl.disable(GL_DEPTH_TEST);
        }
        gl.depthMask(depthState.writeEnabled());

        if (cullMode == GPUCullMode.NONE) {
            gl.disable(GL_CULL_FACE);
        } else {
            gl.enable(GL_CULL_FACE);
            gl.cullFace(cullMode == GPUCullMode.BACK ? GL_BACK : GL_FRONT);
        }

        if (uniformOffsetBytes % device.uboAlignment == 0) {
            gl.bindBufferRange(GL_UNIFORM_BUFFER, 0, ub.handle,
                    uniformOffsetBytes, GPU3DPipelineKind.UNIFORM_SIZE_BYTES);
        } else {
            int stagingUBO = device.pipelines.meshUniformBuffer();
            gl.bindBuffer(GL_COPY_READ_BUFFER, ub.handle);
            gl.bindBuffer(GL_COPY_WRITE_BUFFER, stagingUBO);
            gl.copyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER,
                    uniformOffsetBytes, 0L, GPU3DPipelineKind.UNIFORM_SIZE_BYTES);
            gl.bindBuffer(GL_COPY_READ_BUFFER, 0);
            gl.bindBuffer(GL_COPY_WRITE_BUFFER, 0);
            gl.bindBufferRange(GL_UNIFORM_BUFFER, 0, stagingUBO,
                    0, GPU3DPipelineKind.UNIFORM_SIZE_BYTES);
        }

        gl.bindBuffer(GL_ARRAY_BUFFER, vb.handle);
        for (int i = 0; i < 4; i++) {
            gl.enableVertexAttribArray(i);
            gl.vertexAttribPointer(i, 4, GL_FLOAT, false,
                    GPU3DPipelineKind.VERTEX_STRIDE_BYTES, vertexOffsetBytes + i * 16L);
            gl.vertexAttribDivisor(i, 0);
        }

        int texHandle = albedoTexture == null ? device.dummyTexture.handle : device.texture(albedoTexture).handle;
        int smp = filter == GPUFilterMode.LINEAR ? device.linearSampler : device.nearestSampler;
        gl.activeTexture(GL_TEXTURE0);
        gl.bindTexture(GL_TEXTURE_2D, texHandle);
        gl.bindSampler(0, smp);
        device.textureUnitDirty[0] = true;

        int glMode = topology == GPUTopology.LINES ? GL_LINES : GL_TRIANGLES;
        if (ib != null) {
            gl.bindBuffer(GL_ELEMENT_ARRAY_BUFFER, ib.handle);
            gl.drawElements(glMode, indexCount, GL_UNSIGNED_INT, indexOffsetBytes);
        } else {
            gl.drawArrays(glMode, 0, vertexCount);
        }
    }

    @Override public void end3DPass() {
        if (closed || !in3dPass || target == null) throw new IllegalStateException("No active 3D pass");
        var gl = device.gl;
        gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, 0, 0);
        gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, 0, 0);
        gl.bindFramebuffer(GL_FRAMEBUFFER, 0);
        gl.bindVertexArray(device.vao);
        gl.disable(GL_DEPTH_TEST);
        gl.disable(GL_CULL_FACE);
        gl.depthMask(true);
        gl.frontFace(GL_CCW);
        device.invalidateVertexBuffer();
        device.textureUnitDirty[0] = true;
        target = null;
        in3dPass = false;
        boundProgram = -1;
        boundBlend = null;
        boundSampler0 = boundSampler1 = -1;
        boundTex0 = boundTex1 = boundTex2 = -1;
        scissorW = -1;
        uniformValid = false;
    }

    /// Validates that the encoder is ready for queue submission.
    void seal() {
        if (sealed || closed || target != null || inComputePass) {
            throw new IllegalStateException("Invalid frame submission");
        }
        sealed = true;
    }

    /// Releases reusable snapshot textures on device teardown.
    void dispose() {
        if (sourceCopy != null) sourceCopy.close();
        if (auxCopy != null) auxCopy.close();
        if (backdropCopy != null) backdropCopy.close();
        sourceCopy = auxCopy = backdropCopy = null;
    }

    // --- GPUProgrammableEncoder ---

    /// Starts a programmable MRT or depth-only render pass using the shared programmable framebuffer and VAO.
    @Override public void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor) {
        if (closed || sealed || target != null || in3dPass || inProgrammablePass || inComputePass) {
            throw new IllegalStateException("Invalid programmable render pass start");
        }
        GPUProgrammableValidation.validateRenderPass(device.capabilities(), descriptor);

        var colorAttachments = descriptor.colorAttachments();
        int colorCount = colorAttachments.size();
        for (int i = 0; i < colorCount; i++) {
            device.texture(colorAttachments.get(i).texture());
        }
        @Nullable GPUDepthAttachment depthAttachment = descriptor.depthAttachment();
        @Nullable GLTexture depthTex = depthAttachment == null ? null : device.texture(depthAttachment.texture());

        device.ensureCurrent();
        device.pipelines.ensureProgrammable();
        var gl = device.gl;

        gl.bindFramebuffer(GL_FRAMEBUFFER, device.pipelines.programmableFBO());
        for (int i = 0; i < colorCount; i++) {
            var colorTex = device.texture(colorAttachments.get(i).texture());
            gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0 + i, GL_TEXTURE_2D, colorTex.handle, 0);
        }
        if (depthTex != null) {
            gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depthTex.handle, 0);
        }

        if (colorCount == 0) {
            // Desktop GL 3.3 Core requires both draw and read buffers set to GL_NONE for depth-only completeness.
            device.drawBuffersScratch.set(JAVA_INT, 0, GL_NONE);
            gl.drawBuffers(1, device.drawBuffersScratch);
            gl.readBuffer(GL_NONE);
        } else {
            for (int i = 0; i < colorCount; i++) {
                device.drawBuffersScratch.setAtIndex(JAVA_INT, i, GL_COLOR_ATTACHMENT0 + i);
            }
            gl.drawBuffers(colorCount, device.drawBuffersScratch);
            gl.readBuffer(GL_COLOR_ATTACHMENT0);
        }

        int status = gl.checkFramebufferStatus(GL_FRAMEBUFFER);
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            detachProgrammableAttachments(gl, colorCount, depthTex != null);
            gl.bindFramebuffer(GL_FRAMEBUFFER, 0);
            throw new IllegalStateException("Incomplete programmable framebuffer: 0x" + Integer.toHexString(status));
        }

        GLTexture reference = colorCount == 0
                ? java.util.Objects.requireNonNull(depthTex)
                : device.texture(colorAttachments.getFirst().texture());
        target = reference;
        inProgrammablePass = true;
        programmablePass = descriptor;
        progColorAttachmentCount = colorCount;
        progHasDepthAttachment = depthTex != null;
        boundRenderPipeline = null;
        progIndexBuffer = null;
        progIndexOffset = 0L;
        progVertexDirty = true;
        progMaxBoundSamplerUnit = -1;
        java.util.Arrays.fill(progVertexBuffers, null);

        var vp = descriptor.viewport();
        vpX = vp.x();
        vpY = vp.y();
        vpW = vp.width();
        vpH = vp.height();
        gl.viewport(vpX, vpY, vpW, vpH);
        gl.bindVertexArray(device.pipelines.programmableVAO());
        gl.enable(GL_BLEND);
        gl.enable(GL_SCISSOR_TEST);
        gl.blendEquationSeparate(GL_FUNC_ADD, GL_FUNC_ADD);
        // GLSLEmitter flips clip-space Y into top-left FBO row 0, inverting triangle winding inside the FBO.
        gl.frontFace(GL_CW);

        gl.disable(GL_SCISSOR_TEST);
        if (colorCount > 0) {
            gl.colorMask(true, true, true, true);
            for (int i = 0; i < colorCount; i++) {
                var att = colorAttachments.get(i);
                if (att.loadOp().action() == GPULoadAction.CLEAR) {
                    var colorTex = device.texture(att.texture());
                    var c = att.clearColor().toLinearSRGB();
                    float a = c.alpha();
                    float r = c.c0() * a;
                    float g = c.c1() * a;
                    float b = c.c2() * a;
                    if (device.encodeSrgbClear && colorTex.internalFormat == GL_SRGB8_ALPHA8) {
                        r = Color.linearToSRGB(r);
                        g = Color.linearToSRGB(g);
                        b = Color.linearToSRGB(b);
                    }
                    device.clearFloatScratch.setAtIndex(JAVA_FLOAT, 0, r);
                    device.clearFloatScratch.setAtIndex(JAVA_FLOAT, 1, g);
                    device.clearFloatScratch.setAtIndex(JAVA_FLOAT, 2, b);
                    device.clearFloatScratch.setAtIndex(JAVA_FLOAT, 3, a);
                    gl.clearBufferfv(GL_COLOR, i, device.clearFloatScratch);
                }
            }
        } else {
            gl.colorMask(false, false, false, false);
        }
        if (depthAttachment != null && depthAttachment.loadOp().action() == GPULoadAction.CLEAR) {
            gl.depthMask(true);
            device.clearFloatScratch.setAtIndex(JAVA_FLOAT, 0, depthAttachment.clearDepth());
            gl.clearBufferfv(GL_DEPTH, 0, device.clearFloatScratch);
        }
        gl.enable(GL_SCISSOR_TEST);

        scissorW = -1;
        applyScissor(vpX, vpY, vpW, vpH);
        boundProgram = -1;
        boundBlend = null;
        boundSampler0 = boundSampler1 = -1;
        boundTex0 = boundTex1 = boundTex2 = -1;
        uniformValid = false;
    }

    /// Binds a programmable pipeline and applies its raster, depth, blend, and color-write state.
    @Override public void setPipeline(GPURenderPipeline pipeline) {
        if (closed || !inProgrammablePass || programmablePass == null) {
            throw new IllegalStateException("No active programmable pass");
        }
        var glPipeline = device.renderPipeline(pipeline);
        var desc = glPipeline.descriptor();
        GPUProgrammableValidation.validatePipelineCompatibility(device.capabilities(), programmablePass, desc);
        var gl = device.gl;
        boundRenderPipeline = glPipeline;
        progVertexDirty = true;
        gl.useProgram(glPipeline.program);

        var cull = desc.cullMode();
        if (cull == GPUCullMode.NONE) {
            gl.disable(GL_CULL_FACE);
        } else {
            gl.enable(GL_CULL_FACE);
            gl.cullFace(cull == GPUCullMode.BACK ? GL_BACK : GL_FRONT);
        }

        var depth = desc.depthState();
        if (depth.testEnabled()) {
            gl.enable(GL_DEPTH_TEST);
            gl.depthFunc(GLSampler.compareFunc(depth.compareOp()));
        } else {
            gl.disable(GL_DEPTH_TEST);
        }
        gl.depthMask(depth.writeEnabled());

        if (glPipeline.depthOnly) {
            gl.colorMask(false, false, false, false);
            gl.disable(GL_BLEND);
        } else {
            gl.colorMask(true, true, true, true);
            gl.enable(GL_BLEND);
            applyBlend(gl, desc.blendState());
        }
    }

    /// Binds all uniform buffers, textures, and sampler objects declared in {@code groupIndex}.
    @Override public void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        if (closed || !inProgrammablePass || boundRenderPipeline == null) {
            throw new IllegalStateException("No active programmable pass or bound pipeline");
        }
        var glGroup = device.bindGroup(group);
        GPUProgrammableValidation.validateBindGroup(
                device.capabilities(), boundRenderPipeline.descriptor(), groupIndex, glGroup, dynamicOffsets);
        var gl = device.gl;
        var bindings = boundRenderPipeline.groupBindings[groupIndex];

        for (var slot : bindings.uniforms()) {
            if (glGroup.entry(slot.binding()) instanceof GPUBindGroupEntry.BufferBinding buf) {
                var glBuf = device.buffer(buf.buffer());
                long effectiveOffset = buf.offsetBytes()
                        + (slot.dynamicIndex() >= 0 ? dynamicOffsets[slot.dynamicIndex()] : 0L);
                gl.bindBufferRange(GL_UNIFORM_BUFFER, slot.uboSlot(), glBuf.handle,
                        effectiveOffset, buf.sizeBytes());
            }
        }
        for (var slot : bindings.storageBuffers()) {
            if (glGroup.entry(slot.binding()) instanceof GPUBindGroupEntry.BufferBinding buf) {
                var glBuf = device.buffer(buf.buffer());
                gl.bindBufferRange(GL_SHADER_STORAGE_BUFFER, slot.ssboBinding(), glBuf.handle,
                        buf.offsetBytes(), buf.sizeBytes());
            }
        }
        for (var slot : bindings.textures()) {
            if (glGroup.entry(slot.binding()) instanceof GPUBindGroupEntry.TextureBinding tex) {
                var glTex = device.texture(tex.texture());
                int unit = slot.textureUnit();
                gl.activeTexture(GL_TEXTURE0 + unit);
                gl.bindTexture(GL_TEXTURE_2D, glTex.handle);
                if (unit < device.textureUnitDirty.length) {
                    device.textureUnitDirty[unit] = true;
                }
                if (unit > progMaxBoundSamplerUnit) {
                    progMaxBoundSamplerUnit = unit;
                }
            }
        }
        for (var slot : bindings.samplers()) {
            if (glGroup.entry(slot.binding()) instanceof GPUBindGroupEntry.SamplerBinding smp) {
                var glSmp = device.sampler(smp.sampler());
                int unit = slot.textureUnit();
                gl.bindSampler(unit, glSmp.handle);
                if (unit > progMaxBoundSamplerUnit) {
                    progMaxBoundSamplerUnit = unit;
                }
            }
        }
    }

    /// Records a vertex or instance buffer binding for the active programmable pipeline.
    @Override public void setVertexBuffer(int slot, GPUBuffer buffer, long offsetBytes) {
        if (closed || !inProgrammablePass || boundRenderPipeline == null) {
            throw new IllegalStateException("No active programmable pass or bound pipeline");
        }
        var glBuf = device.buffer(buffer);
        GPUProgrammableValidation.validateVertexBuffer(boundRenderPipeline.descriptor(), slot, glBuf, offsetBytes);
        if (slot >= progVertexBuffers.length) {
            int nextLen = Math.max(progVertexBuffers.length * 2, slot + 1);
            progVertexBuffers = java.util.Arrays.copyOf(progVertexBuffers, nextLen);
            progVertexOffsets = java.util.Arrays.copyOf(progVertexOffsets, nextLen);
        }
        progVertexBuffers[slot] = glBuf;
        progVertexOffsets[slot] = offsetBytes;
        progVertexDirty = true;
    }

    /// Binds a 32-bit unsigned index buffer to the programmable VAO.
    @Override public void setIndexBuffer(GPUBuffer buffer, long offsetBytes) {
        if (closed || !inProgrammablePass) {
            throw new IllegalStateException("No active programmable pass");
        }
        var glBuf = device.buffer(buffer);
        GPUProgrammableValidation.validateIndexBuffer(glBuf, offsetBytes);
        progIndexBuffer = glBuf;
        progIndexOffset = offsetBytes;
        device.gl.bindBuffer(GL_ELEMENT_ARRAY_BUFFER, glBuf.handle);
    }

    /// Configures vertex and instance attribute pointers on the programmable VAO when dirty.
    private void bindProgrammableVertexLayout(GLBindings gl, GLRenderPipeline pipeline) {
        if (!progVertexDirty) return;
        for (int i = 0; i < progEnabledAttribCount; i++) {
            gl.disableVertexAttribArray(progEnabledAttribs[i]);
        }
        progEnabledAttribCount = 0;

        var layouts = pipeline.descriptor().vertexLayouts();
        for (int slot = 0; slot < layouts.size(); slot++) {
            @Nullable GLBuffer vb = slot < progVertexBuffers.length ? progVertexBuffers[slot] : null;
            if (vb == null) {
                throw new IllegalStateException("Missing vertex buffer for slot " + slot);
            }
            vb = device.buffer(vb);
            long baseOffset = progVertexOffsets[slot];
            var layout = layouts.get(slot);
            int stride = layout.strideBytes();
            int divisor = layout.stepMode() == GPUVertexStepMode.INSTANCE ? 1 : 0;

            gl.bindBuffer(GL_ARRAY_BUFFER, vb.handle);
            for (var attr : layout.attributes()) {
                int loc = attr.location();
                long offset = baseOffset + attr.offsetBytes();
                gl.enableVertexAttribArray(loc);
                switch (attr.format()) {
                    case FLOAT32 -> gl.vertexAttribPointer(loc, 1, GL_FLOAT, false, stride, offset);
                    case FLOAT32X2 -> gl.vertexAttribPointer(loc, 2, GL_FLOAT, false, stride, offset);
                    case FLOAT32X3 -> gl.vertexAttribPointer(loc, 3, GL_FLOAT, false, stride, offset);
                    case FLOAT32X4 -> gl.vertexAttribPointer(loc, 4, GL_FLOAT, false, stride, offset);
                    case UINT32 -> gl.vertexAttribIPointer(loc, 1, GL_UNSIGNED_INT, stride, offset);
                    case UNORM8X4 -> gl.vertexAttribPointer(loc, 4, GL_UNSIGNED_BYTE, true, stride, offset);
                    case SINT32X4 -> gl.vertexAttribIPointer(loc, 4, GL_INT, stride, offset);
                }
                gl.vertexAttribDivisor(loc, divisor);
                if (progEnabledAttribCount == progEnabledAttribs.length) {
                    progEnabledAttribs = java.util.Arrays.copyOf(progEnabledAttribs, progEnabledAttribs.length * 2);
                }
                progEnabledAttribs[progEnabledAttribCount++] = loc;
            }
        }
        progVertexDirty = false;
    }

    /// Executes a non-indexed instanced draw against the active programmable pipeline.
    @Override public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {
        if (closed || !inProgrammablePass || boundRenderPipeline == null) {
            throw new IllegalStateException("No active programmable pass or bound pipeline");
        }
        GPUProgrammableValidation.validateDraw(vertexCount, instanceCount, firstVertex, firstInstance);
        if (vertexCount == 0 || instanceCount == 0 || scissorW == 0 || scissorH == 0) return;
        if (firstInstance != 0) {
            throw new UnsupportedOperationException("Non-zero firstInstance is not supported on OpenGL 3.3 / GLES 3.0");
        }
        var gl = device.gl;
        bindProgrammableVertexLayout(gl, boundRenderPipeline);
        int glMode = boundRenderPipeline.descriptor().topology() == GPUTopology.LINES ? GL_LINES : GL_TRIANGLES;
        gl.drawArraysInstanced(glMode, firstVertex, vertexCount, instanceCount);
    }

    /// Executes a 32-bit unsigned indexed instanced draw against the active programmable pipeline.
    @Override public void drawIndexed(int indexCount, int instanceCount, int firstIndex,
                                      int baseVertex, int firstInstance) {
        if (closed || !inProgrammablePass || boundRenderPipeline == null) {
            throw new IllegalStateException("No active programmable pass or bound pipeline");
        }
        GPUProgrammableValidation.validateDrawIndexed(indexCount, instanceCount, firstIndex, baseVertex, firstInstance);
        if (indexCount == 0 || instanceCount == 0 || scissorW == 0 || scissorH == 0) return;
        if (firstInstance != 0) {
            throw new UnsupportedOperationException("Non-zero firstInstance is not supported on OpenGL 3.3 / GLES 3.0");
        }
        if (progIndexBuffer == null) {
            throw new IllegalStateException("No index buffer bound for drawIndexed");
        }
        var ib = device.buffer(progIndexBuffer);
        long indexOffsetBytes = progIndexOffset + (long) firstIndex * 4L;
        long indexBytes = (long) indexCount * 4L;
        if (indexBytes > ib.byteSize() || indexOffsetBytes > ib.byteSize() - indexBytes) {
            throw new IllegalArgumentException("Indexed draw range exceeds bound index buffer size");
        }
        var gl = device.gl;
        bindProgrammableVertexLayout(gl, boundRenderPipeline);
        gl.bindBuffer(GL_ELEMENT_ARRAY_BUFFER, ib.handle);
        int glMode = boundRenderPipeline.descriptor().topology() == GPUTopology.LINES ? GL_LINES : GL_TRIANGLES;
        if (baseVertex == 0) {
            gl.drawElementsInstanced(glMode, indexCount, GL_UNSIGNED_INT, indexOffsetBytes, instanceCount);
        } else if (gl.hasDrawElementsInstancedBaseVertex()) {
            gl.drawElementsInstancedBaseVertex(glMode, indexCount, GL_UNSIGNED_INT,
                    indexOffsetBytes, instanceCount, baseVertex);
        } else {
            throw new UnsupportedOperationException("Non-zero baseVertex requires desktop OpenGL 3.3 or GLES 3.2");
        }
    }

    /// Ends the active programmable render pass and restores default state for legacy 2D and 3D passes.
    @Override public void endProgrammableRenderPass() {
        if (closed || !inProgrammablePass) {
            throw new IllegalStateException("No active programmable pass");
        }
        var gl = device.gl;
        detachProgrammableAttachments(gl, progColorAttachmentCount, progHasDepthAttachment);
        gl.bindFramebuffer(GL_FRAMEBUFFER, 0);
        gl.bindVertexArray(device.vao);
        for (int unit = 0; unit <= progMaxBoundSamplerUnit; unit++) {
            gl.bindSampler(unit, 0);
        }
        gl.colorMask(true, true, true, true);
        gl.enable(GL_BLEND);
        gl.disable(GL_DEPTH_TEST);
        gl.disable(GL_CULL_FACE);
        gl.depthMask(true);
        gl.frontFace(GL_CCW);
        device.invalidateVertexBuffer();
        java.util.Arrays.fill(device.textureUnitDirty, true);
        device.invalidateScissor();

        target = null;
        inProgrammablePass = false;
        programmablePass = null;
        boundRenderPipeline = null;
        progIndexBuffer = null;
        progIndexOffset = 0L;
        progVertexDirty = true;
        progMaxBoundSamplerUnit = -1;
        progColorAttachmentCount = 0;
        progHasDepthAttachment = false;
        inComputePass = false;
        boundComputePipeline = null;
        computeMaxBoundSamplerUnit = -1;
        computeMaxBoundImageUnit = -1;
        java.util.Arrays.fill(progVertexBuffers, null);
        boundProgram = -1;
        boundBlend = null;
        boundSampler0 = boundSampler1 = -1;
        boundTex0 = boundTex1 = boundTex2 = -1;
        scissorW = -1;
        uniformValid = false;
    }

    /// Detaches all color and optional depth textures from the currently bound programmable FBO.
    private static void detachProgrammableAttachments(GLBindings gl, int colorCount, boolean hasDepth) {
        for (int i = 0; i < colorCount; i++) {
            gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0 + i, GL_TEXTURE_2D, 0, 0);
        }
        if (hasDepth) {
            gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, 0, 0);
        }
    }

    // --- Compute pass ---

    /// Starts a compute pass for dispatching OpenGL 4.3+ compute shader pipelines.
    @Override public void beginComputePass(String label) {
        Objects.requireNonNull(label, "label");
        if (closed || sealed || target != null || in3dPass || inProgrammablePass || inComputePass) {
            throw new IllegalStateException("Invalid compute pass start");
        }
        GPUProgrammableValidation.validateComputeSupport(device.capabilities());
        device.ensureCurrent();
        inComputePass = true;
        boundComputePipeline = null;
        computeMaxBoundSamplerUnit = -1;
        computeMaxBoundImageUnit = -1;
    }

    /// Binds an OpenGL 4.3+ compute pipeline for subsequent dispatches.
    @Override public void setComputePipeline(GPUComputePipeline pipeline) {
        if (closed || !inComputePass) {
            throw new IllegalStateException("No active compute pass");
        }
        var glPipeline = device.computePipeline(pipeline);
        boundComputePipeline = glPipeline;
        device.gl.useProgram(glPipeline.program);
    }

    /// Binds UBOs, SSBOs, storage images, sampled textures, and samplers for the active compute pipeline.
    @Override public void setComputeBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        if (closed || !inComputePass || boundComputePipeline == null) {
            throw new IllegalStateException("No active compute pass or bound compute pipeline");
        }
        var glGroup = device.bindGroup(group);
        GPUProgrammableValidation.validateComputeBindGroup(
                device.capabilities(), boundComputePipeline.descriptor(), groupIndex, glGroup, dynamicOffsets);
        var gl = device.gl;
        var bindings = boundComputePipeline.groupBindings[groupIndex];

        for (var slot : bindings.uniforms()) {
            if (glGroup.entry(slot.binding()) instanceof GPUBindGroupEntry.BufferBinding buf) {
                var glBuf = device.buffer(buf.buffer());
                long effectiveOffset = buf.offsetBytes()
                        + (slot.dynamicIndex() >= 0 ? dynamicOffsets[slot.dynamicIndex()] : 0L);
                gl.bindBufferRange(GL_UNIFORM_BUFFER, slot.uboSlot(), glBuf.handle,
                        effectiveOffset, buf.sizeBytes());
            }
        }
        for (var slot : bindings.storageBuffers()) {
            if (glGroup.entry(slot.binding()) instanceof GPUBindGroupEntry.BufferBinding buf) {
                var glBuf = device.buffer(buf.buffer());
                gl.bindBufferRange(GL_SHADER_STORAGE_BUFFER, slot.ssboBinding(), glBuf.handle,
                        buf.offsetBytes(), buf.sizeBytes());
            }
        }
        for (var slot : bindings.storageImages()) {
            if (glGroup.entry(slot.binding()) instanceof GPUBindGroupEntry.TextureBinding tex) {
                var glTex = device.texture(tex.texture());
                if ((glTex.usageMask() & GPUTextureUsage.STORAGE.mask()) == 0) {
                    throw new IllegalArgumentException(
                            "Texture bound to storage image binding " + slot.binding() + " lacks STORAGE usage");
                }
                int unit = slot.imageUnit();
                gl.bindImageTexture(unit, glTex.handle, 0, false, 0, GL_WRITE_ONLY, glTex.internalFormat);
                if (unit > computeMaxBoundImageUnit) {
                    computeMaxBoundImageUnit = unit;
                }
            }
        }
        for (var slot : bindings.textures()) {
            if (glGroup.entry(slot.binding()) instanceof GPUBindGroupEntry.TextureBinding tex) {
                var glTex = device.texture(tex.texture());
                int unit = slot.textureUnit();
                gl.activeTexture(GL_TEXTURE0 + unit);
                gl.bindTexture(GL_TEXTURE_2D, glTex.handle);
                if (unit < device.textureUnitDirty.length) {
                    device.textureUnitDirty[unit] = true;
                }
                if (unit > computeMaxBoundSamplerUnit) {
                    computeMaxBoundSamplerUnit = unit;
                }
            }
        }
        for (var slot : bindings.samplers()) {
            if (glGroup.entry(slot.binding()) instanceof GPUBindGroupEntry.SamplerBinding smp) {
                var glSmp = device.sampler(smp.sampler());
                int unit = slot.textureUnit();
                gl.bindSampler(unit, glSmp.handle);
                if (unit > computeMaxBoundSamplerUnit) {
                    computeMaxBoundSamplerUnit = unit;
                }
            }
        }
    }

    /// Dispatches a 3D grid of compute workgroups using {@code glDispatchCompute}.
    @Override public void dispatchWorkgroups(int x, int y, int z) {
        if (closed || !inComputePass || boundComputePipeline == null) {
            throw new IllegalStateException("No active compute pass or bound compute pipeline");
        }
        GPUProgrammableValidation.validateDispatch(x, y, z);
        if (x == 0 || y == 0 || z == 0) return;
        device.gl.dispatchCompute(x, y, z);
    }

    /// Ends the active compute pass, unbinding the compute program, sampler objects, and image units.
    @Override public void endComputePass() {
        if (closed || !inComputePass) {
            throw new IllegalStateException("No active compute pass");
        }
        var gl = device.gl;
        gl.useProgram(0);
        for (int unit = 0; unit <= computeMaxBoundSamplerUnit; unit++) {
            gl.bindSampler(unit, 0);
        }
        for (int unit = 0; unit <= computeMaxBoundImageUnit; unit++) {
            gl.bindImageTexture(unit, 0, 0, false, 0, GL_WRITE_ONLY, GL_RGBA8);
        }
        java.util.Arrays.fill(device.textureUnitDirty, true);
        inComputePass = false;
        boundComputePipeline = null;
        computeMaxBoundSamplerUnit = -1;
        computeMaxBoundImageUnit = -1;
        boundProgram = -1;
    }

    /// Inserts an explicit {@code glMemoryBarrier} for the given hazard scope on OpenGL 4.3+,
    /// or performs a safe no-op when compute entry points are unavailable.
    @Override public void memoryBarrier(GPUBarrierScope scope) {
        Objects.requireNonNull(scope, "scope");
        if (closed) {
            throw new IllegalStateException("Closed encoder");
        }
        if (!device.gl.hasCompute()) {
            return;
        }
        int bits = switch (scope) {
            case COMPUTE_TO_COMPUTE -> GL_SHADER_STORAGE_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT;
            case COMPUTE_TO_GRAPHICS -> GL_SHADER_STORAGE_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT
                    | GL_TEXTURE_FETCH_BARRIER_BIT | GL_BUFFER_UPDATE_BARRIER_BIT | GL_FRAMEBUFFER_BARRIER_BIT;
            case GRAPHICS_TO_COMPUTE -> GL_SHADER_STORAGE_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT
                    | GL_FRAMEBUFFER_BARRIER_BIT | GL_TEXTURE_FETCH_BARRIER_BIT;
            case RENDER_TARGET_TO_SHADER_READ -> GL_FRAMEBUFFER_BARRIER_BIT | GL_TEXTURE_FETCH_BARRIER_BIT
                    | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT;
            case DEPTH_WRITE_TO_SHADER_READ -> GL_FRAMEBUFFER_BARRIER_BIT | GL_TEXTURE_FETCH_BARRIER_BIT;
            case ALL -> GL_ALL_BARRIER_BITS;
        };
        device.ensureCurrent();
        device.gl.memoryBarrier(bits);
    }

    /// Closes the encoder and returns ownership to the device.
    @Override public void close() {
        if (closed) return;
        closed = true;
        target = null;
        in3dPass = false;
        inProgrammablePass = false;
        inComputePass = false;
        programmablePass = null;
        boundRenderPipeline = null;
        boundComputePipeline = null;
        progIndexBuffer = null;
        computeMaxBoundSamplerUnit = -1;
        computeMaxBoundImageUnit = -1;
        java.util.Arrays.fill(progVertexBuffers, null);
        device.finishEncoder(this);
    }
}
