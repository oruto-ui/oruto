package org.glavo.oruto.gpu.gl.internal;

import java.lang.foreign.Arena;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.gpu.gl.GLProfile;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutEntry;
import org.glavo.oruto.spi.gpu.GPUBindingType;
import org.glavo.oruto.spi.gpu.GPURenderPipeline;
import org.glavo.oruto.spi.gpu.GPURenderPipelineDescriptor;
import org.glavo.oruto.spi.gpu.GPUShaderFormat;
import org.glavo.oruto.spi.gpu.GPUShaderProgram;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.gl.internal.GLBindings.*;

/// Linked OpenGL 3.3 Core / OpenGL ES 3.0 programmable render pipeline with pre-resolved binding slots.
@NotNullByDefault
final class GLRenderPipeline implements GPURenderPipeline {
    /// Pre-resolved uniform buffer binding within one bind group.
    @NotNullByDefault
    record UniformSlot(int binding, int uboSlot, int dynamicIndex) {}

    /// Pre-resolved texture unit binding within one bind group.
    @NotNullByDefault
    record TextureSlot(int binding, int textureUnit) {}

    /// Pre-resolved sampler object binding paired with a texture unit.
    @NotNullByDefault
    record SamplerSlot(int binding, int textureUnit) {}

    /// Pre-resolved shader storage buffer binding (matches GLSL `layout(std430, binding = N)`).
    @NotNullByDefault
    record StorageBufferSlot(int binding, int ssboBinding) {}

    /// Pre-resolved storage image binding (matches GLSL `layout(..., binding = N) image2D`).
    @NotNullByDefault
    record StorageImageSlot(int binding, int imageUnit) {}

    /// Pre-resolved bindings for one bind group index.
    @NotNullByDefault
    record GroupBindings(
            UniformSlot[] uniforms,
            TextureSlot[] textures,
            SamplerSlot[] samplers,
            StorageBufferSlot[] storageBuffers,
            StorageImageSlot[] storageImages
    ) {}

    /// Internal texture metadata used during link-time sampler pairing.
    @NotNullByDefault
    private record TextureMeta(int groupIndex, int binding, int unit, String name, String stem) {}

    /// Internal sampler metadata used during link-time sampler pairing.
    @NotNullByDefault
    private record SamplerMeta(int groupIndex, int groupSamplerIndex, int binding, String name, String stem) {}

    /// Owning logical device.
    final GLDevice device;
    /// Immutable pipeline descriptor.
    private final GPURenderPipelineDescriptor descriptor;
    /// Linked OpenGL program handle.
    final int program;
    /// Pre-resolved binding table indexed by group index.
    final GroupBindings[] groupBindings;
    /// Total number of texture units assigned across all groups.
    final int textureUnitCount;
    /// Whether this pipeline omits color outputs (depth-only pass).
    final boolean depthOnly;
    /// Whether this pipeline has been closed.
    boolean closed;

    /// Compiles or restores the program binary and resolves all uniform block and texture/sampler bindings.
    GLRenderPipeline(GLDevice device, GPURenderPipelineDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        this.depthOnly = descriptor.fragmentShader() == null;
        for (var layout : descriptor.bindGroupLayouts()) {
            device.bindGroupLayout(layout);
            for (var entry : layout.descriptor().entries()) {
                if (entry.type() == GPUBindingType.STORAGE_TEXTURE) {
                    throw new UnsupportedOperationException(
                            "Storage texture binding '" + entry.name() + "' is only supported in compute pipelines");
                }
                if ((entry.type() == GPUBindingType.READ_ONLY_STORAGE_BUFFER
                        || entry.type() == GPUBindingType.STORAGE_BUFFER)
                        && !device.capabilities().supportsStorageBuffers()) {
                    throw new UnsupportedOperationException(
                            "Storage buffer binding '" + entry.name() + "' requires OpenGL 4.3+ SSBO support");
                }
            }
        }

        String vsSource = requireShaderSource(device.api, descriptor.vertexShader());
        String fsSource = descriptor.fragmentShader() == null
                ? emptyFragmentSource(device.api)
                : requireShaderSource(device.api, descriptor.fragmentShader());

        device.ensureCurrent();
        var gl = device.gl;
        var cache = device.pipelines.binaryCache();
        @Nullable String cacheKey = cache.isEnabled() ? cache.programmableKey(descriptor.stateCacheKey()) : null;

        int linkedProgram = 0;
        if (cacheKey != null) {
            linkedProgram = device.pipelines.loadProgramBinary(cacheKey);
        }
        if (linkedProgram == 0) {
            linkedProgram = device.pipelines.compileAndLink(
                    descriptor.label(), vsSource, fsSource, cacheKey);
        }
        this.program = linkedProgram;

        try {
            var resolved = resolveBindings(gl, linkedProgram, descriptor.bindGroupLayouts(), false);
            this.groupBindings = resolved.groups();
            this.textureUnitCount = resolved.textureUnitCount();
            device.live.add(this);
        } catch (RuntimeException | Error failure) {
            gl.deleteProgram(linkedProgram);
            throw failure;
        }
    }

    /// Result of resolving all bind-group slots across a linked program.
    @NotNullByDefault
    record ResolvedBindings(GroupBindings[] groups, int textureUnitCount) {}

    /// Assigns sequential UBO binding points and texture units, maps SSBOs and storage images directly
    /// to their declared binding indices (matching GLSL 430 explicit `binding = N`), and pairs samplers.
    static ResolvedBindings resolveBindings(
            GLBindings gl,
            int program,
            List<GPUBindGroupLayout> layouts,
            boolean allowStorageImages
    ) {
        int groupCount = layouts.size();
        var uniformsPerGroup = new ArrayList<List<UniformSlot>>(groupCount);
        var texturesPerGroup = new ArrayList<List<TextureSlot>>(groupCount);
        var samplersPerGroup = new ArrayList<List<SamplerSlot>>(groupCount);
        var storageBuffersPerGroup = new ArrayList<List<StorageBufferSlot>>(groupCount);
        var storageImagesPerGroup = new ArrayList<List<StorageImageSlot>>(groupCount);
        var allTextures = new ArrayList<TextureMeta>();
        var allSamplers = new ArrayList<SamplerMeta>();

        int nextUboSlot = 0;
        int nextTexUnit = 0;

        try (var local = Arena.ofConfined()) {
            gl.useProgram(program);
            for (int g = 0; g < groupCount; g++) {
                var sortedEntries = new ArrayList<>(layouts.get(g).descriptor().entries());
                sortedEntries.sort(Comparator.comparingInt(GPUBindGroupLayoutEntry::binding));

                var groupUniforms = new ArrayList<UniformSlot>();
                var groupTextures = new ArrayList<TextureSlot>();
                var groupSamplers = new ArrayList<SamplerSlot>();
                var groupStorageBuffers = new ArrayList<StorageBufferSlot>();
                var groupStorageImages = new ArrayList<StorageImageSlot>();
                int dynamicIndex = 0;
                int groupSamplerIndex = 0;

                for (var entry : sortedEntries) {
                    switch (entry.type()) {
                        case UNIFORM_BUFFER, DYNAMIC_UNIFORM_BUFFER -> {
                            int uboSlot = nextUboSlot++;
                            int blockIndex = gl.getUniformBlockIndex(program, local.allocateFrom(entry.name()));
                            if (blockIndex != GL_INVALID_INDEX) {
                                gl.uniformBlockBinding(program, blockIndex, uboSlot);
                            }
                            int dyn = entry.type() == GPUBindingType.DYNAMIC_UNIFORM_BUFFER ? dynamicIndex++ : -1;
                            groupUniforms.add(new UniformSlot(entry.binding(), uboSlot, dyn));
                        }
                        case READ_ONLY_STORAGE_BUFFER, STORAGE_BUFFER -> {
                            // GLSLEmitter declares SSBOs with explicit layout(std430, binding = N).
                            groupStorageBuffers.add(new StorageBufferSlot(entry.binding(), entry.binding()));
                        }
                        case STORAGE_TEXTURE -> {
                            if (!allowStorageImages) {
                                throw new UnsupportedOperationException(
                                        "Storage texture binding is only supported in compute pipelines");
                            }
                            // GLSLEmitter declares images with explicit layout(format, binding = N).
                            groupStorageImages.add(new StorageImageSlot(entry.binding(), entry.binding()));
                        }
                        case SAMPLED_TEXTURE, DEPTH_TEXTURE -> {
                            int texUnit = nextTexUnit++;
                            int loc = gl.getUniformLocation(program, local.allocateFrom(entry.name()));
                            if (loc >= 0) {
                                gl.uniform1i(loc, texUnit);
                            }
                            groupTextures.add(new TextureSlot(entry.binding(), texUnit));
                            allTextures.add(new TextureMeta(g, entry.binding(), texUnit,
                                    entry.name(), normalizeStem(entry.name(), true)));
                        }
                        case SAMPLER, COMPARISON_SAMPLER -> {
                            allSamplers.add(new SamplerMeta(g, groupSamplerIndex++, entry.binding(),
                                    entry.name(), normalizeStem(entry.name(), false)));
                        }
                    }
                }

                uniformsPerGroup.add(groupUniforms);
                texturesPerGroup.add(groupTextures);
                samplersPerGroup.add(groupSamplers);
                storageBuffersPerGroup.add(groupStorageBuffers);
                storageImagesPerGroup.add(groupStorageImages);
            }
        }

        // Second pass: pair each sampler entry with the best-matching texture unit regardless of declaration order.
        for (var smp : allSamplers) {
            int unit = matchTextureUnit(smp, allTextures);
            if (unit >= 0) {
                samplersPerGroup.get(smp.groupIndex()).add(new SamplerSlot(smp.binding(), unit));
            }
        }

        var groups = new GroupBindings[groupCount];
        for (int g = 0; g < groupCount; g++) {
            groups[g] = new GroupBindings(
                    uniformsPerGroup.get(g).toArray(UniformSlot[]::new),
                    texturesPerGroup.get(g).toArray(TextureSlot[]::new),
                    samplersPerGroup.get(g).toArray(SamplerSlot[]::new),
                    storageBuffersPerGroup.get(g).toArray(StorageBufferSlot[]::new),
                    storageImagesPerGroup.get(g).toArray(StorageImageSlot[]::new));
        }
        return new ResolvedBindings(groups, nextTexUnit);
    }

    /// Pairs a sampler binding with a texture unit by prefix stem, same-group order, or nearest preceding texture.
    private static int matchTextureUnit(SamplerMeta smp, List<TextureMeta> textures) {
        if (textures.isEmpty()) return -1;

        // 1. Exact stem match inside the same group (e.g. albedoSampler <-> albedoTex).
        if (!smp.stem().isEmpty()) {
            for (var tex : textures) {
                if (tex.groupIndex() == smp.groupIndex() && tex.stem().equals(smp.stem())) {
                    return tex.unit();
                }
            }
            // 2. Exact stem match across any group.
            for (var tex : textures) {
                if (tex.stem().equals(smp.stem())) {
                    return tex.unit();
                }
            }
        }

        // 3. Sequential sampler index within the same group.
        var sameGroup = new ArrayList<TextureMeta>();
        for (var tex : textures) {
            if (tex.groupIndex() == smp.groupIndex()) {
                sameGroup.add(tex);
            }
        }
        if (!sameGroup.isEmpty()) {
            int idx = Math.min(smp.groupSamplerIndex(), sameGroup.size() - 1);
            return sameGroup.get(idx).unit();
        }

        // 4. Nearest preceding texture across earlier groups, else the first available texture.
        @Nullable TextureMeta preceding = null;
        for (var tex : textures) {
            if (tex.groupIndex() < smp.groupIndex()
                    || (tex.groupIndex() == smp.groupIndex() && tex.binding() < smp.binding())) {
                preceding = tex;
            }
        }
        return preceding != null ? preceding.unit() : textures.getFirst().unit();
    }

    /// Strips common texture/sampler naming suffixes so `albedoTex` and `albedoSampler` match cleanly.
    private static String normalizeStem(String name, boolean texture) {
        String lower = name.toLowerCase(Locale.ROOT);
        String[] suffixes = texture
                ? new String[]{"_texture", "texture", "_tex", "tex", "_map", "map"}
                : new String[]{"_comparison_sampler", "_sampler", "sampler", "_cmp", "cmp"};
        for (String suffix : suffixes) {
            if (lower.endsWith(suffix) && lower.length() > suffix.length()) {
                return lower.substring(0, lower.length() - suffix.length());
            }
        }
        return lower;
    }

    /// Selects the GLSL payload matching the active context profile, falling back to GLSL 430 on desktop GL.
    private static String requireShaderSource(GLProfile api, GPUShaderProgram program) {
        byte @Nullable [] payload;
        if (api == GLProfile.OPENGL_3_3) {
            payload = program.payload(GPUShaderFormat.GLSL_330);
            if (payload == null) {
                payload = program.payload(GPUShaderFormat.GLSL_430);
            }
        } else {
            payload = program.payload(GPUShaderFormat.ESSL_3_0);
        }
        if (payload == null) {
            throw new IllegalArgumentException(
                    "Shader program '" + program.label() + "' has no compatible GLSL payload for " + api);
        }
        return new String(payload, StandardCharsets.UTF_8);
    }

    /// Synthesizes a minimal fragment shader required by OpenGL / GLES 3.0 linking for depth-only pipelines.
    private static String emptyFragmentSource(GLProfile api) {
        return api == GLProfile.OPENGL_3_3
                ? "#version 330 core\nvoid main() {}\n"
                : "#version 300 es\nprecision highp float;\nvoid main() {}\n";
    }

    /// Returns the immutable descriptor used to create this pipeline.
    @Override public GPURenderPipelineDescriptor descriptor() { return descriptor; }

    /// Deletes the linked OpenGL program handle.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.live.remove(this);
        if (!device.isClosed()) {
            device.ensureCurrent();
            device.gl.deleteProgram(program);
        }
    }
}
