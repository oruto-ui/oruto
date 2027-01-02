package org.glavo.oruto.gpu.gl.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Locale;
import org.glavo.oruto.gpu.gl.GLProfile;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.shader.ui.OrutoBlitShaders;
import org.glavo.oruto.shader.ui.OrutoUIShaders;
import org.glavo.oruto.spi.gpu.GPU3DPipelineKind;
import org.glavo.oruto.spi.gpu.GPUPipelineKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.gpu.gl.internal.GLBindings.*;

/// Programs and auxiliary GL objects owned by a single current device context.
@NotNullByDefault
final class GLPipelines implements AutoCloseable {
    /// Shader interface used to bind uniforms and sampler units after linking.
    @NotNullByDefault
    private enum Layout {
        /// Instanced UI primitives.
        UI,
        /// Depth-tested scene geometry.
        MESH,
        /// Fullscreen GLES presentation.
        BLIT
    }

    /// Owns the context and shared transfer staging.
    private final GLDevice device;
    /// Entry points for the current context.
    private final GLBindings gl;
    /// Device-owned slot for integer queries.
    private final MemorySegment intScratch;
    /// Optional driver program binary cache.
    private final ProgramBinaryCache binaryCache;
    /// Compiled shader program handles indexed by `GPUPipelineKind.ordinal()`.
    private final int[] programs = new int[GPUPipelineKind.values().length];
    /// Lazily compiled 3D mesh shader program handles indexed by `GPU3DPipelineKind.ordinal()`.
    private final int[] meshPrograms = new int[GPU3DPipelineKind.values().length];
    /// Dedicated VAO for 64-byte per-vertex 3D draws.
    private int meshVAO;
    /// Staging 256-byte UBO used when a 3D draw passes an unaligned uniform offset.
    private int meshUniformBuffer;
    /// Reusable FBO for attaching a 3D color texture alongside a `DEPTH32_FLOAT` texture.
    private int depthFBO;
    /// Reusable FBO for programmable MRT and depth-only render passes.
    private int programmableFBO;
    /// Dedicated VAO for programmable render passes.
    private int programmableVAO;
    /// Lazily compiled fullscreen blit program for GLES 3.0 sRGB-safe presentation.
    private int glesBlitProgram;
    /// Dedicated empty VAO used for GLES 3.0 fullscreen triangle presentation.
    private int glesBlitVAO;

    /// Selects a driver-specific cache only if the context can load and save program binaries.
    GLPipelines(GLDevice device, MemorySegment intScratch, String renderer, String version) {
        this.device = device;
        this.gl = device.gl;
        this.intScratch = intScratch;
        boolean binarySupported = false;
        if (gl.hasProgramBinarySymbols()) {
            gl.getIntegerv(GL_NUM_PROGRAM_BINARY_FORMATS, intScratch);
            binarySupported = intScratch.get(JAVA_INT, 0) > 0;
        }
        binaryCache = new ProgramBinaryCache(device.api, renderer, version, binarySupported);
    }

    /// Compiles every supported built-in UI pipeline once using the unified GLSL emitter.
    void compileUIPrograms(boolean dualSource) {
        for (var kind : GPUPipelineKind.values()) {
            if (kind == GPUPipelineKind.GLYPH_LCD && !dualSource) {
                continue;
            }
            String suffix = kind.name().toLowerCase(Locale.ROOT);
            String vsSource = device.api == GLProfile.OPENGL_3_3
                    ? OrutoUIShaders.glsl330Source("vs_" + suffix)
                    : OrutoUIShaders.essl300Source("vs_" + suffix);
            String fsSource = device.api == GLProfile.OPENGL_3_3
                    ? OrutoUIShaders.glsl330Source("ps_" + suffix)
                    : OrutoUIShaders.essl300Source("ps_" + suffix);
            programs[kind.ordinal()] = linkProgram(Layout.UI, suffix, vsSource, fsSource);
        }
    }

    /// Links both shader stages and sets fixed bindings, reusing cached binaries for UI programs.
    private int linkProgram(Layout layout, String name, String vsSource, String fsSource) {
        @Nullable String cacheKey = null;
        if (layout == Layout.UI && binaryCache.isEnabled()) {
            cacheKey = binaryCache.programKey(name, vsSource, fsSource);
            int cached = loadProgramBinary(cacheKey);
            if (cached != 0) {
                bindFixedLocations(cached, layout);
                return cached;
            }
        }
        int program = compileAndLink(name, vsSource, fsSource, cacheKey);
        try {
            bindFixedLocations(program, layout);
            return program;
        } catch (RuntimeException | Error failure) {
            gl.deleteProgram(program);
            throw failure;
        }
    }

    /// Compiles and links a GLSL vertex/fragment pair, saving the binary when {@code cacheKey} is non-null.
    int compileAndLink(String name, String vsSource, String fsSource, @Nullable String cacheKey) {
        int program = gl.createProgram();
        int vs = 0;
        int fs = 0;
        try {
            vs = compileShader(GL_VERTEX_SHADER, name + ".vert", vsSource);
            fs = compileShader(GL_FRAGMENT_SHADER, name + ".frag", fsSource);
            gl.attachShader(program, vs);
            gl.attachShader(program, fs);
            if (cacheKey != null) gl.programParameteri(program, GL_PROGRAM_BINARY_RETRIEVABLE_HINT, 1);
            gl.linkProgram(program);
            gl.getProgramiv(program, GL_LINK_STATUS, intScratch);
            if (intScratch.get(JAVA_INT, 0) == 0) {
                throw new IllegalStateException("Program link failed for " + name + ": " + programInfoLog(program));
            }
            if (cacheKey != null) saveProgramBinary(program, cacheKey);
            return program;
        } catch (RuntimeException | Error failure) {
            gl.deleteProgram(program);
            throw failure;
        } finally {
            if (vs != 0) gl.deleteShader(vs);
            if (fs != 0) gl.deleteShader(fs);
        }
    }

    /// Compiles and links a GLSL 430 compute shader program, saving the binary when {@code cacheKey} is non-null.
    int compileAndLinkCompute(String name, String csSource, @Nullable String cacheKey) {
        int program = gl.createProgram();
        int cs = 0;
        try {
            cs = compileShader(GL_COMPUTE_SHADER, name + ".comp", csSource);
            gl.attachShader(program, cs);
            if (cacheKey != null) gl.programParameteri(program, GL_PROGRAM_BINARY_RETRIEVABLE_HINT, 1);
            gl.linkProgram(program);
            gl.getProgramiv(program, GL_LINK_STATUS, intScratch);
            if (intScratch.get(JAVA_INT, 0) == 0) {
                throw new IllegalStateException(
                        "Compute program link failed for " + name + ": " + programInfoLog(program));
            }
            if (cacheKey != null) saveProgramBinary(program, cacheKey);
            return program;
        } catch (RuntimeException | Error failure) {
            gl.deleteProgram(program);
            throw failure;
        } finally {
            if (cs != 0) gl.deleteShader(cs);
        }
    }

    /// Returns the program binary cache owned by this pipeline manager.
    ProgramBinaryCache binaryCache() {
        return binaryCache;
    }

    /// Returns zero on a cache miss or driver rejection so the caller can compile from source.
    int loadProgramBinary(String cacheKey) {
        @Nullable var cached = binaryCache.load(cacheKey);
        if (cached == null) return 0;
        int length = cached.bytes().length;
        var binary = device.staging(length).asSlice(0, length);
        MemorySegment.copy(cached.bytes(), 0, binary, JAVA_BYTE, 0, length);
        int program = gl.createProgram();
        try {
            gl.programBinary(program, cached.format(), binary, length);
            gl.getProgramiv(program, GL_LINK_STATUS, intScratch);
            if (intScratch.get(JAVA_INT, 0) != 0) {
                return program;
            }
        } catch (RuntimeException | Error failure) {
            gl.deleteProgram(program);
            throw failure;
        }
        gl.deleteProgram(program);
        return 0;
    }

    /// Selects the uniform block and sampler units expected by the program's shader interface.
    private void bindFixedLocations(int program, Layout layout) {
        try (var local = Arena.ofConfined()) {
            if (layout != Layout.BLIT) {
                String name = layout == Layout.UI ? "FrameUniforms" : "Mesh3dUniforms";
                int block = gl.getUniformBlockIndex(program, local.allocateFrom(name));
                if (block != GL_INVALID_INDEX) gl.uniformBlockBinding(program, block, 0);
            }
            gl.useProgram(program);
            switch (layout) {
                case UI -> {
                    bindSamplerUnit(program, local.allocateFrom("texture0"), 0);
                    bindSamplerUnit(program, local.allocateFrom("texture1"), 1);
                    bindSamplerUnit(program, local.allocateFrom("backdrop"), 2);
                }
                case MESH -> bindSamplerUnit(program, local.allocateFrom("albedoTex"), 0);
                case BLIT -> bindSamplerUnit(program, local.allocateFrom("srcTex"), 0);
            }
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

    /// Returns the compiled program handle for the specified pipeline kind.
    int program(GPUPipelineKind kind) { return programs[kind.ordinal()]; }

    /// Lazily compiles the 3D mesh shaders, creates the 3D VAO, staging UBO, and shared depth FBO.
    void ensureMesh3D() {
        if (meshVAO != 0) return;
        int newVAO = device.genVertexArray();
        int newFBO = 0;
        int newUBO = 0;
        int[] newPrograms = new int[GPU3DPipelineKind.values().length];
        try {
            newFBO = device.genFramebuffer();
            newUBO = device.genBuffer();
            gl.bindBuffer(GL_UNIFORM_BUFFER, newUBO);
            gl.bufferData(GL_UNIFORM_BUFFER, GPU3DPipelineKind.UNIFORM_SIZE_BYTES, MemorySegment.NULL, GL_DYNAMIC_DRAW);
            for (var kind : GPU3DPipelineKind.values()) {
                String vertexName = kind == GPU3DPipelineKind.MESH_LIT ? Oruto3DShaders.VS_LIT : Oruto3DShaders.VS_UNLIT;
                String fragmentName = kind == GPU3DPipelineKind.MESH_LIT ? Oruto3DShaders.FS_LIT : Oruto3DShaders.FS_UNLIT;
                String vertexSource = device.api == GLProfile.OPENGL_3_3
                        ? Oruto3DShaders.glsl330Source(vertexName) : Oruto3DShaders.essl300Source(vertexName);
                String fragmentSource = device.api == GLProfile.OPENGL_3_3
                        ? Oruto3DShaders.glsl330Source(fragmentName) : Oruto3DShaders.essl300Source(fragmentName);
                newPrograms[kind.ordinal()] = linkProgram(Layout.MESH, vertexName, vertexSource, fragmentSource);
            }
            System.arraycopy(newPrograms, 0, meshPrograms, 0, newPrograms.length);
            depthFBO = newFBO;
            meshUniformBuffer = newUBO;
            meshVAO = newVAO;
        } catch (RuntimeException | Error failure) {
            deletePrograms(newPrograms);
            if (newUBO != 0) device.deleteBuffer(newUBO);
            if (newFBO != 0) device.deleteFramebuffer(newFBO);
            if (newVAO != 0) device.deleteVertexArray(newVAO);
            throw failure;
        }
    }

    /// Returns the 3D program after mesh initialization.
    int meshProgram(GPU3DPipelineKind kind) { return meshPrograms[kind.ordinal()]; }

    /// Vertex array dedicated to 3D attributes.
    int meshVAO() { return meshVAO; }

    /// Staging buffer for unaligned uniform offsets.
    int meshUniformBuffer() { return meshUniformBuffer; }

    /// Framebuffer shared by depth-tested passes.
    int depthFBO() { return depthFBO; }

    /// Lazily allocates the shared FBO and VAO used by programmable render passes.
    void ensureProgrammable() {
        if (programmableVAO != 0) return;
        int newVAO = device.genVertexArray();
        int newFBO = 0;
        try {
            newFBO = device.genFramebuffer();
            programmableFBO = newFBO;
            programmableVAO = newVAO;
        } catch (RuntimeException | Error failure) {
            if (newFBO != 0) device.deleteFramebuffer(newFBO);
            if (newVAO != 0) device.deleteVertexArray(newVAO);
            throw failure;
        }
    }

    /// Framebuffer shared by programmable MRT and depth-only passes.
    int programmableFBO() { return programmableFBO; }

    /// Vertex array dedicated to programmable vertex and instance attributes.
    int programmableVAO() { return programmableVAO; }

    /// Lazily creates the sRGB-encoding fullscreen program and its empty vertex array.
    int glesBlitProgram() {
        if (glesBlitProgram == 0) {
            int array = device.genVertexArray();
            try {
                glesBlitProgram = linkProgram(Layout.BLIT, "gles_blit",
                        OrutoBlitShaders.essl300BlitVertex(), OrutoBlitShaders.essl300BlitFragment());
                glesBlitVAO = array;
            } catch (RuntimeException | Error failure) {
                device.deleteVertexArray(array);
                throw failure;
            }
        }
        return glesBlitProgram;
    }

    /// Empty vertex array created with the GLES presentation program.
    int glesBlitVAO() { return glesBlitVAO; }

    /// Releases compiled programs and clears their slots.
    private void deletePrograms(int[] handles) {
        for (int i = 0; i < handles.length; i++) {
            if (handles[i] != 0) {
                gl.deleteProgram(handles[i]);
                handles[i] = 0;
            }
        }
    }

    /// Releases every initialized pipeline, including partial startup state.
    @Override public void close() {
        deletePrograms(programs);
        deletePrograms(meshPrograms);
        if (depthFBO != 0) device.deleteFramebuffer(depthFBO);
        if (meshUniformBuffer != 0) device.deleteBuffer(meshUniformBuffer);
        if (meshVAO != 0) device.deleteVertexArray(meshVAO);
        if (programmableFBO != 0) device.deleteFramebuffer(programmableFBO);
        if (programmableVAO != 0) device.deleteVertexArray(programmableVAO);
        if (glesBlitProgram != 0) gl.deleteProgram(glesBlitProgram);
        if (glesBlitVAO != 0) device.deleteVertexArray(glesBlitVAO);
        depthFBO = meshUniformBuffer = meshVAO = programmableFBO = programmableVAO = glesBlitProgram = glesBlitVAO = 0;
    }
}
