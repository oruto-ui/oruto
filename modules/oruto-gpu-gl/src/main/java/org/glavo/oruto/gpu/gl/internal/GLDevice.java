package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.gpu.gl.GLProfile;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.Surface;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.gl.internal.GLBindings.*;
import static java.lang.foreign.ValueLayout.*;

/// Single-owner OpenGL 3.3 Core / OpenGL ES 3.0 device sharing one renderer core across WGL and EGL.
@NotNullByDefault
public final class GLDevice implements GPUDevice, GPUReadbackCapability, GPUProgrammableDevice {
    /// Primary graphics queue identity.
    private final QueueKey queueKey = new QueueKey(QueueKey.nextGeneration(), 0);
    /// Selected GL API dialect.
    final GLProfile api;
    /// Platform context and window surface glue.
    final GLPlatform platform;
    /// Strictly typed `invokeExact` GL bindings.
    final GLBindings gl;
    /// Shared native arena for persistent zero-allocation call scratch buffers.
    private final Arena arena = Arena.ofShared();
    /// Reusable 4-byte integer scratch slot for `glGen*`/`glDelete*`/`glGet*`.
    private final MemorySegment intScratch;
    /// Reusable 32-byte `FrameUniforms` upload buffer.
    final MemorySegment uniformScratch;
    /// Reusable 16-byte float scratch buffer for `glClearBufferfv`.
    final MemorySegment clearFloatScratch;
    /// Reusable 16-byte integer scratch buffer for up to four `glDrawBuffers` targets.
    final MemorySegment drawBuffersScratch;
    /// Replaceable arena owning `stagingBuffer` so growth frees prior native memory immediately.
    private @Nullable Arena stagingArena;
    /// Growable native staging buffer for heap-backed or strided texture/buffer transfers.
    private @Nullable MemorySegment stagingBuffer;
    /// Capabilities reported to the renderer.
    private final GPUCapabilities capabilities;
    /// Context-owned UI, mesh and presentation programs.
    final GLPipelines pipelines;
    /// Minimum driver alignment for `glBindBufferRange(GL_UNIFORM_BUFFER, ...)`.
    final int uboAlignment;
    /// Maximum supported anisotropic filtering level, or `1.0f` when unsupported.
    final float maxAnisotropy;
    /// Single VAO used for all instanced draws.
    final int vao;
    /// Persistent 32-byte UBO bound to binding point 0.
    final int uniformBuffer;
    /// Shared clamp-to-edge nearest sampler.
    final int nearestSampler;
    /// Shared clamp-to-edge linear sampler.
    final int linearSampler;
    /// 1x1 transparent fallback texture bound to unused sampler units.
    final GLTexture dummyTexture;
    /// Reusable encoder instance for zero-alloc frames.
    private final GLCommandEncoder encoder;
    /// Live caller-owned resources for deterministic shutdown.
    final Set<AutoCloseable> live = new LinkedHashSet<>();
    /// Dirty flags for cached texture unit bindings.
    final boolean[] textureUnitDirty = {true, true, true};
    /// Whether an external blit invalidated the encoder scissor state.
    boolean scissorDirty = true;
    /// Cached vertex buffer handle and offset bound to the shared VAO.
    int boundVertexBuffer = -1;
    int boundVertexOffset = -1;
    /// Currently active encoder if a frame is being recorded.
    private @Nullable GLCommandEncoder activeEncoder;
    /// Monotonic submission counter.
    private long submitted;
    /// Whether this device has been closed.
    private boolean closed;

    /// Probes whether the given OpenGL API dialect can bootstrap a context on this host.
    public static boolean probe(GLProfile api) {
        try (var platform = createPlatform(api)) {
            platform.makeDeviceContextCurrent();
            var gl = new GLBindings(platform);
            var version = gl.getString(GL_VERSION);
            return version.address() != 0;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    /// Opens a live logical OpenGL 3.3 Core or OpenGL ES 3.0 device.
    public static GLDevice open(GLProfile api) {
        return open(api, null);
    }

    /// Opens on a borrowed EGL display connection or the default platform.
    public static GLDevice open(GLProfile api, @Nullable NativeHandleCapability target) {
        var platform = target == null ? createPlatform(api) : new EGLPlatform(api, target);
        try {
            platform.makeDeviceContextCurrent();
            return new GLDevice(api, platform);
        } catch (RuntimeException | Error failure) {
            platform.close();
            throw failure;
        }
    }

    /// Chooses WGL on Windows and EGL on Linux/BSD.
    private static GLPlatform createPlatform(GLProfile api) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) {
            if (api == GLProfile.GLES_3_0 && (java.lang.foreign.ValueLayout.ADDRESS.byteSize() == 4
                    || !Boolean.getBoolean("oruto.gles.allowDesktop"))) {
                throw new UnsupportedOperationException("GLES 3.0 is disabled on Windows");
            }
            if (api == GLProfile.GLES_3_0) {
                return EGLPlatform.open(api);
            }
            return WGLPlatform.open();
        }
        if (HostEnvironmentInfo.isAndroidEnvironment() || os.contains("linux") || os.contains("bsd")) {
            return EGLPlatform.open(api);
        }
        throw new UnsupportedOperationException("OpenGL backend is unavailable on OS: " + os);
    }

    /// Whether this GLES driver writes unencoded clear values into sRGB attachments.
    final boolean encodeSrgbClear;

    /// Checks the actual clear behavior once per GLES context, including Mesa GBM drivers.
    private boolean needsEncodedClear() {
        try (var probe = new GLTexture(this, new GPUTextureDescriptor(1, 1, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask(), "sRGB clear probe"))) {
            gl.bindFramebuffer(GL_FRAMEBUFFER, probe.framebuffer());
            gl.clearColor(0.5f, 0.5f, 0.5f, 1);
            gl.clear(GL_COLOR_BUFFER_BIT);
            gl.readPixels(0, 0, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, intScratch);
            // A raw clear stores 128, while a hardware-encoded clear stores 188.
            return Byte.toUnsignedInt(intScratch.get(JAVA_BYTE, 0)) < 158;
        } finally {
            gl.bindFramebuffer(GL_FRAMEBUFFER, 0);
            gl.clearColor(0, 0, 0, 0);
        }
    }

    /// Initializes core GL state, samplers, UBO, VAO, capabilities, and shader programs.
    private GLDevice(GLProfile api, GLPlatform platform) {
        this.api = api;
        this.platform = platform;
        this.gl = new GLBindings(platform);
        this.intScratch = arena.allocate(JAVA_INT);
        this.uniformScratch = arena.allocate(GPUCommandValidation.FRAME_UNIFORMS_BYTES, 8);
        this.clearFloatScratch = arena.allocate(JAVA_FLOAT, 4);
        this.drawBuffersScratch = arena.allocate(JAVA_INT, 4);

        // Desktop OpenGL 3.3 Core requires GL_FRAMEBUFFER_SRGB for hardware linear->sRGB FBO encoding.
        // GLES 3.0 auto-encodes GL_SRGB8_ALPHA8 attachments and treats GL_FRAMEBUFFER_SRGB as invalid enum.
        if (!platform.isGLES()) {
            gl.enable(GL_FRAMEBUFFER_SRGB);
        }
        gl.getIntegerv(0x0D33 /* GL_MAX_TEXTURE_SIZE */, intScratch);
        int maxTex = Math.max(2048, intScratch.get(JAVA_INT, 0));
        String renderer = cString(gl.getString(GL_RENDERER));
        String version = cString(gl.getString(GL_VERSION));
        boolean dualSource = !platform.isGLES() || hasExtension("GL_EXT_blend_func_extended");
        gl.getIntegerv(GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT, intScratch);
        int rawUboAlign = intScratch.get(JAVA_INT, 0);
        uboAlignment = (rawUboAlign > 0 && (rawUboAlign & (rawUboAlign - 1)) == 0) ? rawUboAlign : 256;
        intScratch.set(JAVA_INT, 0, 1);
        gl.getIntegerv(GL_MAX_COLOR_ATTACHMENTS, intScratch);
        int maxColorAttachments = Math.clamp(intScratch.get(JAVA_INT, 0), 1, 4);
        float aniso = 1.0f;
        if (hasExtension("GL_EXT_texture_filter_anisotropic")) {
            clearFloatScratch.set(JAVA_FLOAT, 0, 1.0f);
            gl.getFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, clearFloatScratch);
            float queried = clearFloatScratch.get(JAVA_FLOAT, 0);
            if (Float.isFinite(queried) && queried > 1.0f) {
                aniso = queried;
            }
        }
        maxAnisotropy = aniso;
        gl.getIntegerv(GL_MAJOR_VERSION, intScratch);
        int majorVersion = intScratch.get(JAVA_INT, 0);
        gl.getIntegerv(GL_MINOR_VERSION, intScratch);
        int minorVersion = intScratch.get(JAVA_INT, 0);
        boolean computeDisabled = Boolean.getBoolean("oruto.gl.disableCompute");
        boolean supportsCompute = !computeDisabled
                && api == GLProfile.OPENGL_3_3
                && (majorVersion > 4 || (majorVersion == 4 && minorVersion >= 3))
                && gl.hasCompute();
        capabilities = new GPUCapabilities(
                api == GLProfile.OPENGL_3_3 ? GPUBackendKind.OPENGL : GPUBackendKind.GLES3,
                maxTex, dualSource, true, renderer, true,
                true, supportsCompute, supportsCompute, uboAlignment, maxColorAttachments, 4);

        pipelines = new GLPipelines(this, intScratch, renderer, version);

        int createdVao = 0;
        int createdUniformBuffer = 0;
        int createdNearestSampler = 0;
        int createdLinearSampler = 0;
        @Nullable GLTexture createdDummy = null;
        try {
            encodeSrgbClear = platform.isGLES() && needsEncodedClear();
            createdVao = genVertexArray();
            createdUniformBuffer = genBuffer();
            gl.bindBuffer(GL_UNIFORM_BUFFER, createdUniformBuffer);
            gl.bufferData(GL_UNIFORM_BUFFER, GPUCommandValidation.FRAME_UNIFORMS_BYTES, MemorySegment.NULL, GL_DYNAMIC_DRAW);
            gl.bindBufferRange(GL_UNIFORM_BUFFER, 0, createdUniformBuffer, 0, GPUCommandValidation.FRAME_UNIFORMS_BYTES);

            createdNearestSampler = createSampler(GL_NEAREST);
            createdLinearSampler = createSampler(GL_LINEAR);

            createdDummy = new GLTexture(this, new GPUTextureDescriptor(1, 1, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(), "Dummy"));
            live.remove(createdDummy);
            var zero = arena.allocate(4);
            createdDummy.uploadRegion(0, 0, 1, 1, zero, 4);

            pipelines.compileUIPrograms(dualSource);
            vao = createdVao;
            uniformBuffer = createdUniformBuffer;
            nearestSampler = createdNearestSampler;
            linearSampler = createdLinearSampler;
            dummyTexture = createdDummy;
            encoder = new GLCommandEncoder(this);
        } catch (RuntimeException | Error failure) {
            pipelines.close();
            if (createdDummy != null) {
                try { createdDummy.close(); } catch (Exception suppressed) { failure.addSuppressed(suppressed); }
            }
            if (createdNearestSampler != 0) deleteSampler(createdNearestSampler);
            if (createdLinearSampler != 0) deleteSampler(createdLinearSampler);
            if (createdUniformBuffer != 0) deleteBuffer(createdUniformBuffer);
            if (createdVao != 0) deleteVertexArray(createdVao);
            if (stagingArena != null && stagingArena.scope().isAlive()) stagingArena.close();
            stagingArena = null;
            stagingBuffer = null;
            arena.close();
            throw failure;
        }
    }

    /// Reads an optional C string returned by `glGetString`.
    private static String cString(MemorySegment ptr) {
        return ptr.address() == 0 ? "Unknown OpenGL" : ptr.reinterpret(512).getString(0);
    }

    /// Queries indexed GL extensions safely across GL 3.3 Core and GLES 3.0.
    private boolean hasExtension(String name) {
        gl.getIntegerv(GL_NUM_EXTENSIONS, intScratch);
        int count = intScratch.get(JAVA_INT, 0);
        for (int i = 0; i < count; i++) {
            var ptr = gl.getStringi(GL_EXTENSIONS, i);
            if (ptr.address() != 0 && name.equals(ptr.reinterpret(256).getString(0))) {
                return true;
            }
        }
        return false;
    }

    /// Creates a single-mip clamp-to-edge sampler object.
    private int createSampler(int filter) {
        gl.genSamplers(1, intScratch);
        int id = intScratch.get(JAVA_INT, 0);
        gl.samplerParameteri(id, GL_TEXTURE_MIN_FILTER, filter);
        gl.samplerParameteri(id, GL_TEXTURE_MAG_FILTER, filter);
        gl.samplerParameteri(id, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        gl.samplerParameteri(id, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        gl.samplerParameteri(id, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE);
        return id;
    }

    /// Returns a reusable native staging segment of at least `requiredBytes`.
    MemorySegment staging(long requiredBytes) {
        if (stagingBuffer == null || stagingBuffer.byteSize() < requiredBytes) {
            long size = stagingBuffer == null ? Math.max(65536L, requiredBytes)
                    : Math.max(stagingBuffer.byteSize() * 2, requiredBytes);
            var nextArena = Arena.ofShared();
            var nextBuf = nextArena.allocate(size, 16);
            if (stagingArena != null && stagingArena.scope().isAlive()) {
                stagingArena.close();
            }
            stagingArena = nextArena;
            stagingBuffer = nextBuf;
        }
        return stagingBuffer;
    }

    /// Ensures the device's GL context is current before issuing commands.
    void ensureCurrent() {
        platform.makeDeviceContextCurrent();
    }

    /// Whether the active profile is OpenGL ES 3.0.
    boolean isGLES() { return platform.isGLES(); }

    /// Whether this device has already been disposed.
    boolean isClosed() { return closed; }

    /// Rejects operations on a closed device.
    void ensureOpen() {
        if (closed) throw new IllegalStateException("Closed OpenGL device");
    }

    /// Validates texture ownership before native operations.
    GLTexture texture(GPUTexture value) {
        ensureOpen();
        if (!(value instanceof GLTexture t) || t.device != this || t.closed) {
            throw new IllegalArgumentException("Foreign or closed texture");
        }
        return t;
    }

    int genBuffer() {
        gl.genBuffers(1, intScratch);
        return intScratch.get(JAVA_INT, 0);
    }

    void deleteBuffer(int id) {
        intScratch.set(JAVA_INT, 0, id);
        gl.deleteBuffers(1, intScratch);
    }

    int genVertexArray() {
        gl.genVertexArrays(1, intScratch);
        return intScratch.get(JAVA_INT, 0);
    }

    void deleteVertexArray(int id) {
        intScratch.set(JAVA_INT, 0, id);
        gl.deleteVertexArrays(1, intScratch);
    }

    int genTexture() {
        gl.genTextures(1, intScratch);
        return intScratch.get(JAVA_INT, 0);
    }

    void deleteTexture(int id) {
        intScratch.set(JAVA_INT, 0, id);
        gl.deleteTextures(1, intScratch);
    }

    int genFramebuffer() {
        gl.genFramebuffers(1, intScratch);
        return intScratch.get(JAVA_INT, 0);
    }

    void deleteFramebuffer(int id) {
        intScratch.set(JAVA_INT, 0, id);
        gl.deleteFramebuffers(1, intScratch);
    }

    /// Validates buffer ownership before native operations.
    GLBuffer buffer(GPUBuffer value) {
        ensureOpen();
        if (!(value instanceof GLBuffer b) || b.device != this || b.closed) {
            throw new IllegalArgumentException("Foreign or closed buffer");
        }
        return b;
    }

    /// Validates sampler ownership before native operations.
    GLSampler sampler(GPUSampler value) {
        ensureOpen();
        if (!(value instanceof GLSampler s) || s.device != this || s.closed) {
            throw new IllegalArgumentException("Foreign or closed sampler");
        }
        return s;
    }

    /// Validates bind-group layout ownership before native operations.
    GLBindGroupLayout bindGroupLayout(GPUBindGroupLayout value) {
        ensureOpen();
        if (!(value instanceof GLBindGroupLayout l) || l.device != this || l.closed) {
            throw new IllegalArgumentException("Foreign or closed bind group layout");
        }
        return l;
    }

    /// Validates bind-group ownership before native operations.
    GLBindGroup bindGroup(GPUBindGroup value) {
        ensureOpen();
        if (!(value instanceof GLBindGroup g) || g.device != this || g.closed) {
            throw new IllegalArgumentException("Foreign or closed bind group");
        }
        return g;
    }

    /// Validates programmable pipeline ownership before native operations.
    GLRenderPipeline renderPipeline(GPURenderPipeline value) {
        ensureOpen();
        if (!(value instanceof GLRenderPipeline p) || p.device != this || p.closed) {
            throw new IllegalArgumentException("Foreign or closed render pipeline");
        }
        return p;
    }

    /// Validates compute pipeline ownership before native operations.
    GLComputePipeline computePipeline(GPUComputePipeline value) {
        ensureOpen();
        if (!(value instanceof GLComputePipeline p) || p.device != this || p.closed) {
            throw new IllegalArgumentException("Foreign or closed compute pipeline");
        }
        return p;
    }

    int genSampler() {
        gl.genSamplers(1, intScratch);
        return intScratch.get(JAVA_INT, 0);
    }

    void deleteSampler(int id) {
        intScratch.set(JAVA_INT, 0, id);
        gl.deleteSamplers(1, intScratch);
    }

    void invalidateVertexBuffer() {
        boundVertexBuffer = -1;
        boundVertexOffset = -1;
    }

    void invalidateTextureUnit(int unit) {
        textureUnitDirty[unit] = true;
    }

    void invalidateScissor() {
        scissorDirty = true;
    }

    @Override public long deviceGeneration() { return queueKey.deviceGeneration(); }

    @Override public QueueKey primaryQueue() { return queueKey; }

    @Override public GPUCapabilities capabilities() { return capabilities; }

    @Override public boolean isLost() { return false; }

    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == GPUReadbackCapability.class) return type.cast(this);
        if (type == GPUProgrammableDevice.class) return type.cast(this);
        return null;
    }

    @Override public GPUSampler createSampler(GPUSamplerDescriptor descriptor) {
        ensureOpen();
        return new GLSampler(this, descriptor);
    }

    @Override public GPUBindGroupLayout createBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) {
        ensureOpen();
        return new GLBindGroupLayout(this, descriptor);
    }

    @Override public GPUBindGroup createBindGroup(GPUBindGroupDescriptor descriptor) {
        ensureOpen();
        return new GLBindGroup(this, descriptor);
    }

    @Override public GPURenderPipeline createRenderPipeline(GPURenderPipelineDescriptor descriptor) {
        ensureOpen();
        return new GLRenderPipeline(this, descriptor);
    }

    @Override public GPUComputePipeline createComputePipeline(GPUComputePipelineDescriptor descriptor) {
        ensureOpen();
        GPUProgrammableValidation.validateComputePipeline(capabilities, descriptor);
        return new GLComputePipeline(this, descriptor);
    }

    @Override public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) {
        ensureOpen();
        return new GLBuffer(this, descriptor);
    }

    @Override public GPUTexture createTexture(GPUTextureDescriptor descriptor) {
        ensureOpen();
        return new GLTexture(this, descriptor);
    }

    @Override public GPUSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
        ensureOpen();
        return new GLSwapchain(this, surface, width, height, pacing);
    }

    @Override public void readback(GPUTexture source, MemorySegment dst, int stride) {
        texture(source).readback(dst, stride);
    }

    @Override public GPUCommandEncoder beginFrame() {
        ensureOpen();
        if (activeEncoder != null) throw new IllegalStateException("Frame already recording");
        encoder.reset();
        activeEncoder = encoder;
        return encoder;
    }

    @Override public long submit(GPUCommandEncoder commandEncoder) {
        ensureOpen();
        if (commandEncoder != activeEncoder) throw new IllegalArgumentException("Inactive encoder");
        encoder.seal();
        activeEncoder = null;
        return ++submitted;
    }

    void finishEncoder(GLCommandEncoder commandEncoder) {
        if (activeEncoder == commandEncoder) {
            activeEncoder = null;
        }
    }

    @Override public long completedFence() {
        ensureOpen();
        return submitted;
    }

    @Override public void close() {
        if (closed) return;
        try {
            if (activeEncoder != null) activeEncoder.close();
            ensureCurrent();
            for (var resource : new ArrayList<>(live)) {
                try {
                    resource.close();
                } catch (Exception ignored) {
                    // Continue tearing down remaining resources.
                }
            }
            encoder.dispose();
            dummyTexture.close();
            pipelines.close();
            deleteSampler(nearestSampler);
            deleteSampler(linearSampler);
            deleteBuffer(uniformBuffer);
            deleteVertexArray(vao);
        } finally {
            closed = true;
            platform.close();
            if (stagingArena != null && stagingArena.scope().isAlive()) {
                stagingArena.close();
            }
            stagingArena = null;
            stagingBuffer = null;
            arena.close();
        }
    }
}
