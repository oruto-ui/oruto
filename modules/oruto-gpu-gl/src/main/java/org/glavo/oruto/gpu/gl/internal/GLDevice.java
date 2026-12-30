package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.gpu.gl.GLProfile;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.shader.ui.OrutoUIShaders;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.Surface;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.gl.internal.GLBindings.*;
import static java.lang.foreign.ValueLayout.*;

/// Single-owner OpenGL 3.3 Core / OpenGL ES 3.0 device sharing one renderer core across WGL and EGL.
@NotNullByDefault
public final class GLDevice implements GPUDevice, GPUReadbackCapability {
    /// Device generation range distinct from D3D11, Vulkan, and Metal.
    private static final AtomicLong GENERATION = new AtomicLong(3L << 48);
    /// Primary graphics queue identity.
    private final QueueKey queueKey = new QueueKey(GENERATION.incrementAndGet(), 0);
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
    /// Replaceable arena owning `stagingBuffer` so growth frees prior native memory immediately.
    private @Nullable Arena stagingArena;
    /// Growable native staging buffer for heap-backed or strided texture/buffer transfers.
    private @Nullable MemorySegment stagingBuffer;
    /// Capabilities reported to the renderer.
    private final GPUCapabilities capabilities;
    /// Optional driver program binary cache.
    private final ProgramBinaryCache binaryCache;
    /// Fullscreen triangle vertex shader flipping top-left FBO rows for GLES 3.0 present.
    private static final String GLES_BLIT_VS = """
            #version 300 es
            out vec2 v_uv;
            void main() {
                vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
                v_uv = vec2(p.x, 1.0 - p.y);
                gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
            }
            """;
    /// Linear-to-sRGB fragment shader for presenting `SRGB8_ALPHA8` FBOs into linear GLES 3.0 default FBO 0.
    private static final String GLES_BLIT_FS = """
            #version 300 es
            precision highp float;
            uniform sampler2D srcTex;
            in vec2 v_uv;
            out vec4 fragColor;
            vec3 linearToSrgb(vec3 c) {
                vec3 lo = c * 12.92;
                vec3 hi = 1.055 * pow(max(c, vec3(0.0)), vec3(1.0 / 2.4)) - 0.055;
                return mix(lo, hi, step(vec3(0.0031308), c));
            }
            void main() {
                vec4 c = texture(srcTex, v_uv);
                fragColor = vec4(linearToSrgb(c.rgb), c.a);
            }
            """;
    /// Compiled shader program handles indexed by `GPUPipelineKind.ordinal()`.
    private final int[] programs = new int[GPUPipelineKind.values().length];
    /// Lazily compiled 3D mesh shader program handles indexed by `GPU3DPipelineKind.ordinal()`.
    private final int[] meshPrograms = new int[GPU3DPipelineKind.values().length];
    /// Dedicated VAO for 64-byte per-vertex 3D draws.
    private int meshVao;
    /// Staging 256-byte UBO used when a 3D draw passes an unaligned uniform offset.
    private int meshUniformBuffer;
    /// Minimum driver alignment for `glBindBufferRange(GL_UNIFORM_BUFFER, ...)`.
    final int uboAlignment;
    /// Reusable FBO for attaching a 3D color texture alongside a `DEPTH32_FLOAT` texture.
    private int depthFbo;
    /// Lazily compiled fullscreen blit program for GLES 3.0 sRGB-safe presentation.
    private int glesBlitProgram;
    /// Dedicated empty VAO used for GLES 3.0 fullscreen triangle presentation.
    private int glesBlitVao;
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
        this.uniformScratch = arena.allocate(32, 8);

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
        capabilities = new GPUCapabilities(
                api == GLProfile.OPENGL_3_3 ? GPUBackendKind.OPENGL : GPUBackendKind.GLES3,
                maxTex, dualSource, true, renderer, true);
        gl.getIntegerv(GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT, intScratch);
        uboAlignment = Math.max(16, intScratch.get(JAVA_INT, 0));

        boolean binarySupported = false;
        if (gl.hasProgramBinarySymbols()) {
            gl.getIntegerv(GL_NUM_PROGRAM_BINARY_FORMATS, intScratch);
            binarySupported = intScratch.get(JAVA_INT, 0) > 0;
        }
        binaryCache = new ProgramBinaryCache(api, renderer, version, binarySupported);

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
            gl.bufferData(GL_UNIFORM_BUFFER, 32, MemorySegment.NULL, GL_DYNAMIC_DRAW);
            gl.bindBufferRange(GL_UNIFORM_BUFFER, 0, createdUniformBuffer, 0, 32);

            createdNearestSampler = createSampler(GL_NEAREST);
            createdLinearSampler = createSampler(GL_LINEAR);

            createdDummy = new GLTexture(this, new GPUTextureDescriptor(1, 1, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(), "Dummy"));
            live.remove(createdDummy);
            var zero = arena.allocate(4);
            createdDummy.uploadRegion(0, 0, 1, 1, zero, 4);

            compileAllPrograms(dualSource);
            vao = createdVao;
            uniformBuffer = createdUniformBuffer;
            nearestSampler = createdNearestSampler;
            linearSampler = createdLinearSampler;
            dummyTexture = createdDummy;
            encoder = new GLCommandEncoder(this);
        } catch (RuntimeException | Error failure) {
            for (int i = 0; i < programs.length; i++) {
                if (programs[i] != 0) {
                    gl.deleteProgram(programs[i]);
                    programs[i] = 0;
                }
            }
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

    /// Compiles every supported built-in UI pipeline once using the unified GLSL emitter.
    private void compileAllPrograms(boolean dualSource) {
        for (var kind : GPUPipelineKind.values()) {
            if (kind == GPUPipelineKind.GLYPH_LCD && !dualSource) {
                continue;
            }
            String suffix = kind.name().toLowerCase(Locale.ROOT);
            String vsSource = api == GLProfile.OPENGL_3_3
                    ? OrutoUIShaders.glsl330Source("vs_" + suffix)
                    : OrutoUIShaders.essl300Source("vs_" + suffix);
            String fsSource = api == GLProfile.OPENGL_3_3
                    ? OrutoUIShaders.glsl330Source("ps_" + suffix)
                    : OrutoUIShaders.essl300Source("ps_" + suffix);
            programs[kind.ordinal()] = linkProgram(suffix, vsSource, fsSource);
        }
    }

    /// Links a program from cache or fresh GLSL compilation and binds UBO/sampler slots once.
    private int linkProgram(String name, String vsSource, String fsSource) {
        String cacheKey = binaryCache.programKey(name, vsSource, fsSource);
        int program = gl.createProgram();
        if (binaryCache.isEnabled()) {
            var cached = binaryCache.load(cacheKey);
            if (cached != null) {
                var binSeg = staging(cached.bytes().length);
                MemorySegment.copy(cached.bytes(), 0, binSeg, JAVA_BYTE, 0, cached.bytes().length);
                gl.programBinary(program, cached.format(), binSeg.asSlice(0, cached.bytes().length), cached.bytes().length);
                gl.getProgramiv(program, GL_LINK_STATUS, intScratch);
                if (intScratch.get(JAVA_INT, 0) != 0) {
                    bindFixedLocations(program);
                    return program;
                }
                // Fall back to fresh compilation on driver binary rejection.
                gl.deleteProgram(program);
                program = gl.createProgram();
            }
        }
        int vs = compileShader(GL_VERTEX_SHADER, name + ".vert", vsSource);
        int fs = 0;
        try {
            fs = compileShader(GL_FRAGMENT_SHADER, name + ".frag", fsSource);
            gl.attachShader(program, vs);
            gl.attachShader(program, fs);
            if (binaryCache.isEnabled()) {
                gl.programParameteri(program, GL_PROGRAM_BINARY_RETRIEVABLE_HINT, 1);
            }
            gl.linkProgram(program);
            gl.getProgramiv(program, GL_LINK_STATUS, intScratch);
            if (intScratch.get(JAVA_INT, 0) == 0) {
                throw new IllegalStateException("Program link failed for " + name + ": " + programInfoLog(program));
            }
            bindFixedLocations(program);
            if (binaryCache.isEnabled()) {
                saveProgramBinary(program, cacheKey);
            }
            return program;
        } catch (RuntimeException | Error failure) {
            gl.deleteProgram(program);
            throw failure;
        } finally {
            gl.deleteShader(vs);
            if (fs != 0) gl.deleteShader(fs);
        }
    }

    /// Binds `FrameUniforms` to block 0 and `texture0`/`texture1`/`backdrop` to units 0..2 once after link.
    private void bindFixedLocations(int program) {
        try (var local = Arena.ofConfined()) {
            int block = gl.getUniformBlockIndex(program, local.allocateFrom("FrameUniforms"));
            if (block != GL_INVALID_INDEX) {
                gl.uniformBlockBinding(program, block, 0);
            }
            gl.useProgram(program);
            bindSamplerUnit(program, local.allocateFrom("texture0"), 0);
            bindSamplerUnit(program, local.allocateFrom("texture1"), 1);
            bindSamplerUnit(program, local.allocateFrom("backdrop"), 2);
        }
    }

    /// Sets a combined sampler uniform to its fixed texture unit when active in the program.
    private void bindSamplerUnit(int program, MemorySegment name, int unit) {
        int loc = gl.getUniformLocation(program, name);
        if (loc >= 0) gl.uniform1i(loc, unit);
    }

    /// Saves a successfully linked program binary to disk when supported by the driver.
    private void saveProgramBinary(int program, String cacheKey) {
        gl.getProgramiv(program, GL_PROGRAM_BINARY_LENGTH, intScratch);
        int length = intScratch.get(JAVA_INT, 0);
        if (length <= 0) return;
        try (var local = Arena.ofConfined()) {
            var written = local.allocate(JAVA_INT);
            var format = local.allocate(JAVA_INT);
            var binary = local.allocate(length);
            gl.getProgramBinary(program, length, written, format, binary);
            int actual = written.get(JAVA_INT, 0);
            if (actual > 0 && actual <= length) {
                binaryCache.save(cacheKey, format.get(JAVA_INT, 0),
                        binary.asSlice(0, actual).toArray(JAVA_BYTE));
            }
        }
    }

    /// Compiles a single GLSL vertex or fragment shader stage.
    private int compileShader(int type, String label, String source) {
        int shader = gl.createShader(type);
        try (var local = Arena.ofConfined()) {
            var srcPtr = local.allocateFrom(source);
            var ptrArray = local.allocate(ADDRESS);
            ptrArray.set(ADDRESS, 0, srcPtr);
            gl.shaderSource(shader, 1, ptrArray, MemorySegment.NULL);
            gl.compileShader(shader);
            gl.getShaderiv(shader, GL_COMPILE_STATUS, intScratch);
            if (intScratch.get(JAVA_INT, 0) == 0) {
                String log = shaderInfoLog(shader);
                throw new IllegalStateException("Shader compile failed for " + label + ":\n" + log + "\n" + source);
            }
            return shader;
        } catch (RuntimeException | Error failure) {
            gl.deleteShader(shader);
            throw failure;
        }
    }

    /// Reads the compiler diagnostic log for a failed shader stage.
    private String shaderInfoLog(int shader) {
        gl.getShaderiv(shader, GL_INFO_LOG_LENGTH, intScratch);
        int len = Math.max(256, intScratch.get(JAVA_INT, 0));
        try (var local = Arena.ofConfined()) {
            var buf = local.allocate(len);
            gl.getShaderInfoLog(shader, len, MemorySegment.NULL, buf);
            return buf.getString(0);
        }
    }

    /// Reads the linker diagnostic log for a failed program.
    private String programInfoLog(int program) {
        gl.getProgramiv(program, GL_INFO_LOG_LENGTH, intScratch);
        int len = Math.max(256, intScratch.get(JAVA_INT, 0));
        try (var local = Arena.ofConfined()) {
            var buf = local.allocate(len);
            gl.getProgramInfoLog(program, len, MemorySegment.NULL, buf);
            return buf.getString(0);
        }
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

    /// Returns the compiled program handle for the specified pipeline kind.
    int program(GPUPipelineKind kind) { return programs[kind.ordinal()]; }

    /// Lazily compiles the 3D mesh shaders, creates the 3D VAO, staging UBO, and shared depth FBO.
    void ensureMesh3D() {
        if (meshVao != 0) return;
        int newVao = genVertexArray();
        int newFbo = 0;
        int newUbo = 0;
        int[] newPrograms = new int[GPU3DPipelineKind.values().length];
        try {
            newFbo = genFramebuffer();
            newUbo = genBuffer();
            gl.bindBuffer(GL_UNIFORM_BUFFER, newUbo);
            gl.bufferData(GL_UNIFORM_BUFFER, GPU3DPipelineKind.UNIFORM_SIZE_BYTES, MemorySegment.NULL, GL_DYNAMIC_DRAW);
            for (var kind : GPU3DPipelineKind.values()) {
                String vsName = kind == GPU3DPipelineKind.MESH_LIT ? Oruto3DShaders.VS_LIT : Oruto3DShaders.VS_UNLIT;
                String fsName = kind == GPU3DPipelineKind.MESH_LIT ? Oruto3DShaders.FS_LIT : Oruto3DShaders.FS_UNLIT;
                String vsSrc = api == GLProfile.OPENGL_3_3
                        ? Oruto3DShaders.glsl330Source(vsName) : Oruto3DShaders.essl300Source(vsName);
                String fsSrc = api == GLProfile.OPENGL_3_3
                        ? Oruto3DShaders.glsl330Source(fsName) : Oruto3DShaders.essl300Source(fsName);
                newPrograms[kind.ordinal()] = link3DProgram(vsName, vsSrc, fsSrc);
            }
            System.arraycopy(newPrograms, 0, meshPrograms, 0, newPrograms.length);
            depthFbo = newFbo;
            meshUniformBuffer = newUbo;
            meshVao = newVao;
        } catch (RuntimeException | Error failure) {
            for (int prog : newPrograms) {
                if (prog != 0) gl.deleteProgram(prog);
            }
            if (newUbo != 0) deleteBuffer(newUbo);
            if (newFbo != 0) deleteFramebuffer(newFbo);
            if (newVao != 0) deleteVertexArray(newVao);
            throw failure;
        }
    }

    /// Links a 3D program and binds `Mesh3dUniforms` to block 0 and `albedoTex` to unit 0.
    private int link3DProgram(String name, String vsSource, String fsSource) {
        int program = gl.createProgram();
        int vs = compileShader(GL_VERTEX_SHADER, name + ".vert", vsSource);
        int fs = 0;
        try {
            fs = compileShader(GL_FRAGMENT_SHADER, name + ".frag", fsSource);
            gl.attachShader(program, vs);
            gl.attachShader(program, fs);
            gl.linkProgram(program);
            gl.getProgramiv(program, GL_LINK_STATUS, intScratch);
            if (intScratch.get(JAVA_INT, 0) == 0) {
                throw new IllegalStateException("3D program link failed for " + name + ": " + programInfoLog(program));
            }
            try (var local = Arena.ofConfined()) {
                int block = gl.getUniformBlockIndex(program, local.allocateFrom("Mesh3dUniforms"));
                if (block != GL_INVALID_INDEX) gl.uniformBlockBinding(program, block, 0);
                gl.useProgram(program);
                bindSamplerUnit(program, local.allocateFrom("albedoTex"), 0);
            }
            return program;
        } catch (RuntimeException | Error failure) {
            gl.deleteProgram(program);
            throw failure;
        } finally {
            gl.deleteShader(vs);
            if (fs != 0) gl.deleteShader(fs);
        }
    }

    int meshProgram(GPU3DPipelineKind kind) { return meshPrograms[kind.ordinal()]; }
    int meshVao() { return meshVao; }
    int meshUniformBuffer() { return meshUniformBuffer; }
    int depthFbo() { return depthFbo; }

    /// Returns or lazily compiles the GLES 3.0 sRGB-encoding fullscreen blit program and empty VAO.
    int glesBlitProgram() {
        if (glesBlitProgram != 0) return glesBlitProgram;
        glesBlitVao = genVertexArray();
        int vs = compileShader(GL_VERTEX_SHADER, "gles_blit.vert", GLES_BLIT_VS);
        int fs = 0;
        int program = gl.createProgram();
        try {
            fs = compileShader(GL_FRAGMENT_SHADER, "gles_blit.frag", GLES_BLIT_FS);
            gl.attachShader(program, vs);
            gl.attachShader(program, fs);
            gl.linkProgram(program);
            gl.getProgramiv(program, GL_LINK_STATUS, intScratch);
            if (intScratch.get(JAVA_INT, 0) == 0) {
                throw new IllegalStateException("GLES blit program link failed: " + programInfoLog(program));
            }
            gl.useProgram(program);
            try (var local = Arena.ofConfined()) {
                bindSamplerUnit(program, local.allocateFrom("srcTex"), 0);
            }
            glesBlitProgram = program;
            return program;
        } catch (RuntimeException | Error failure) {
            gl.deleteProgram(program);
            if (glesBlitVao != 0) {
                deleteVertexArray(glesBlitVao);
                glesBlitVao = 0;
            }
            throw failure;
        } finally {
            gl.deleteShader(vs);
            if (fs != 0) gl.deleteShader(fs);
        }
    }

    /// Returns the dedicated empty VAO for GLES 3.0 fullscreen presentation.
    int glesBlitVao() {
        return glesBlitVao;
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
        return type == GPUReadbackCapability.class ? type.cast(this) : null;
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
            for (int i = 0; i < programs.length; i++) {
                if (programs[i] != 0) {
                    gl.deleteProgram(programs[i]);
                    programs[i] = 0;
                }
            }
            for (int i = 0; i < meshPrograms.length; i++) {
                if (meshPrograms[i] != 0) {
                    gl.deleteProgram(meshPrograms[i]);
                    meshPrograms[i] = 0;
                }
            }
            if (depthFbo != 0) { deleteFramebuffer(depthFbo); depthFbo = 0; }
            if (meshUniformBuffer != 0) { deleteBuffer(meshUniformBuffer); meshUniformBuffer = 0; }
            if (meshVao != 0) { deleteVertexArray(meshVao); meshVao = 0; }
            if (glesBlitProgram != 0) {
                gl.deleteProgram(glesBlitProgram);
                glesBlitProgram = 0;
            }
            if (glesBlitVao != 0) {
                deleteVertexArray(glesBlitVao);
                glesBlitVao = 0;
            }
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
