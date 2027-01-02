package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.spi.gpu.*;
import java.io.IOException;
import java.lang.foreign.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static org.glavo.oruto.gpu.metal.internal.MetalObjc.*;

/// Device-local MSL library, immutable samplers and lazily compiled render states.
@NotNullByDefault
@SuppressWarnings("try")
final class MetalPipelines implements AutoCloseable {
    /// Every field participates in pipeline compatibility.
    @NotNullByDefault
    private record Key(GPUPipelineKind kind, GPUBlendState blend, long pixelFormat) {}

    /// 3D render pipeline cache key.
    @NotNullByDefault
    private record Key3D(GPU3DPipelineKind kind, GPUBlendState blend, long colorFormat) {}

    /// Borrowed device, released by the owner after this cache.
    private final MemorySegment device;
    /// Shared dialect for both the UI and lazy mesh libraries.
    private final MetalLanguageSupport language;
    /// Actual blend support after driver compilation.
    final boolean dualSource;
    /// Optional archive destination.
    private final @Nullable Path file;
    /// Retained render states.
    private final Map<Key, MemorySegment> states = new HashMap<>();
    /// Compiled programmable MSL libraries keyed by SHA-256 hex digest of the source payload bytes.
    private final Map<String, MemorySegment> programmableLibraries = new HashMap<>();
    /// Cached programmable {@code MTLRenderPipelineState} handles keyed by {@code descriptor.stateCacheKey()}.
    private final Map<String, MemorySegment> programmableStates = new HashMap<>();
    /// Cached programmable {@code MTLComputePipelineState} handles keyed by {@code descriptor.stateCacheKey()}.
    private final Map<String, MemorySegment> computeStates = new HashMap<>();
    /// Lazily initialized 3D MSL library, pipelines, and depth-stencil states.
    private MemorySegment library3d = NULL;
    private final Map<Key3D, MemorySegment> states3d = new HashMap<>();
    private final Map<GPUDepthState, MemorySegment> depthStates = new HashMap<>();
    /// Owned Objective-C references.
    private MemorySegment library = NULL, nearest = NULL, linear = NULL, archive = NULL;
    /// Avoid persisting an empty archive.
    private boolean dirty;
    /// True only when Metal accepted an existing on-disk archive.
    boolean loaded;

    /// Compiles from the shared source once, even for multiple attachment formats.
    MetalPipelines(MemorySegment device, @Nullable Path archiveFile, MetalLanguageSupport language) {
        this.device = device;
        this.language = language;
        file = archiveFile;
        try (var ignored = pool()) {
            dualSource = language.compileUI(this::compileUI);
            nearest = createSampler(0);
            linear = createSampler(1);
            if (file != null && responds(device, "newBinaryArchiveWithDescriptor:error:")) archive = openArchive(file);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Legacy drivers can defer rejection of the secondary output until pipeline creation.
    private void compileUI(String source, boolean lcd) {
        library = compileLibrary(source, "Metal shader compilation");
        if (lcd && language.languageVersion() < 0x20001L) {
            try {
                pipeline(GPUPipelineKind.GLYPH_LCD, GPUBlendState.DUAL_SOURCE_LCD, 81L);
            } catch (IllegalStateException rejected) {
                release(library);
                library = NULL;
                throw rejected;
            }
        }
    }

    /// Creates a retained library with the same floating-point options for every stage.
    private MemorySegment compileLibrary(String source, String operation) {
        try (var arena = Arena.ofConfined()) {
            var error = arena.allocate(ADDRESS);
            var options = descriptor("MTLCompileOptions");
            try {
                send(options, "setLanguageVersion:", language.languageVersion());
                send(options, "setFastMathEnabled:", (byte) 0);
                var result = ptr(device, "newLibraryWithSource:options:error:", string(source), options, error);
                check(result, error, operation);
                return result;
            } finally {
                release(options);
            }
        }
    }

    /// Requires a non-null owned descriptor.
    private static MemorySegment descriptor(String name) {
        var type = cls(name);
        if (type.address() == 0) throw new UnsupportedOperationException(name);
        var object = ptr(type, "new");
        if (object.address() == 0) throw new IllegalStateException("Cannot allocate " + name);
        return object;
    }

    /// Preserves Metal's compiler diagnostic when available.
    private static void check(MemorySegment result, MemorySegment error, String operation) {
        if (result.address() != 0) return;
        var nsError = error.get(ADDRESS, 0);
        String detail = nsError.address() == 0 ? "no diagnostic" : text(ptr(nsError, "localizedDescription"));
        throw new IllegalStateException(operation + " failed: " + detail);
    }

    /// Normalized coordinates with clamp-to-edge addressing and a single mip level.
    private MemorySegment createSampler(long filter) {
        var desc = descriptor("MTLSamplerDescriptor");
        try {
            send(desc, "setMinFilter:", filter);
            send(desc, "setMagFilter:", filter);
            send(desc, "setSAddressMode:", 0L);
            send(desc, "setTAddressMode:", 0L);
            var result = ptr(device, "newSamplerStateWithDescriptor:", desc);
            if (result.address() == 0) throw new IllegalStateException("Metal sampler creation failed");
            return result;
        } finally {
            release(desc);
        }
    }

    /// Borrowed sampler.
    MemorySegment sampler(GPUFilterMode filter) { return filter == GPUFilterMode.LINEAR ? linear : nearest; }

    /// Returns the cached state for an already lowered blend operator.
    MemorySegment pipeline(GPUPipelineKind kind, GPUBlendState blend, long pixelFormat) {
        return states.computeIfAbsent(new Key(kind, blend, pixelFormat), this::compile);
    }

    /// The descriptor retains each function while compiling.
    private void stage(MemorySegment desc, String setter, String name) {
        var function = ptr(library, "newFunctionWithName:", string(name));
        if (function.address() == 0) throw new IllegalStateException("Missing Metal entry " + name);
        try {
            send(desc, setter, function);
        } finally {
            release(function);
        }
    }

    /// Uses instance indexing in MSL instead of a vertex descriptor.
    private MemorySegment compile(Key key) {
        try (var ignored = pool(); var arena = Arena.ofConfined()) {
            var desc = descriptor("MTLRenderPipelineDescriptor");
            try {
                String suffix = key.kind.name().toLowerCase(Locale.ROOT);
                stage(desc, "setVertexFunction:", "vs_" + suffix);
                stage(desc, "setFragmentFunction:", "ps_" + suffix);
                var attachment = ptr(ptr(desc, "colorAttachments"), "objectAtIndexedSubscript:", 0L);
                send(attachment, "setPixelFormat:", key.pixelFormat);
                var factors = MetalBlendMapper.factors(key.blend);
                send(attachment, "setBlendingEnabled:", (byte) 1);
                send(attachment, "setSourceRGBBlendFactor:", (long) factors.srcRGB());
                send(attachment, "setDestinationRGBBlendFactor:", (long) factors.dstRGB());
                send(attachment, "setSourceAlphaBlendFactor:", (long) factors.srcAlpha());
                send(attachment, "setDestinationAlphaBlendFactor:", (long) factors.dstAlpha());
                if (archive.address() != 0) {
                    dirty |= bool(archive, "addRenderPipelineFunctionsWithDescriptor:error:", desc, NULL);
                    send(desc, "setBinaryArchives:", ptr(cls("NSArray"), "arrayWithObject:", archive));
                }
                var error = arena.allocate(ADDRESS);
                var result = ptr(device, "newRenderPipelineStateWithDescriptor:error:", desc, error);
                if (result.address() == 0 && archive.address() != 0) {
                    send(desc, "setBinaryArchives:", ptr(cls("NSArray"), "array"));
                    error.set(ADDRESS, 0, NULL);
                    result = ptr(device, "newRenderPipelineStateWithDescriptor:error:", desc, error);
                }
                check(result, error, "Metal pipeline " + key);
                return result;
            } finally {
                release(desc);
            }
        }
    }

    /// Autoreleased file URL, valid through the enclosing pool.
    private static MemorySegment url(Path path) {
        return ptr(cls("NSURL"), "fileURLWithPath:", string(path.toAbsolutePath().toString()));
    }

    /// Unsupported or corrupt archives must never prevent rendering.
    private MemorySegment openArchive(Path path) {
        if (cls("MTLBinaryArchiveDescriptor").address() == 0) return NULL;
        var desc = descriptor("MTLBinaryArchiveDescriptor");
        try {
            if (Files.isRegularFile(path) && Files.size(path) > 32) {
                send(desc, "setUrl:", url(path));
                var result = ptr(device, "newBinaryArchiveWithDescriptor:error:", desc, NULL);
                if (result.address() != 0) {
                    loaded = true;
                    return result;
                }
                send(desc, "setUrl:", NULL);
            }
            return ptr(device, "newBinaryArchiveWithDescriptor:error:", desc, NULL);
        } catch (IOException | SecurityException ignored) {
            return NULL;
        } finally {
            release(desc);
        }
    }

    /// Publishes a complete archive atomically and tolerates read-only cache locations.
    private void save(Path path) {
        try (var ignored = pool()) {
            var directory = Files.createDirectories(path.toAbsolutePath().getParent());
            var temp = Files.createTempFile(directory, "oruto-", ".metallib");
            try {
                if (bool(archive, "serializeToURL:error:", url(temp), NULL)) {
                    Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException | SecurityException ignored) {
            // The archive is a disposable acceleration cache.
        }
    }

    /// Lazily compiles the 3D Metal shader library once on first 3D pass.
    void ensureMesh3D() {
        if (library3d.address() != 0) return;
        try (var ignored = pool()) {
            library3d = compileLibrary(Oruto3DShaders.mslSource(), "Metal 3D shader compilation");
        }
    }

    /// Returns a cached 3D render pipeline configured for DEPTH32_FLOAT attachment and 64-byte vertex layout.
    MemorySegment pipeline3D(GPU3DPipelineKind kind, GPUBlendState blend, long colorFormat) {
        ensureMesh3D();
        return states3d.computeIfAbsent(new Key3D(kind, blend, colorFormat), this::compile3D);
    }

    /// Returns a cached MTLDepthStencilState for {@code state}.
    MemorySegment depthState(GPUDepthState state) {
        return depthStates.computeIfAbsent(state, this::createDepthState);
    }

    private MemorySegment createDepthState(GPUDepthState state) {
        try (var ignored = pool()) {
            var desc = descriptor("MTLDepthStencilDescriptor");
            try {
                long func = switch (state.compareOp()) {
                    case LESS -> 1L;
                    case LESS_EQUAL -> 3L;
                    case GREATER -> 4L;
                    case GREATER_EQUAL -> 6L;
                    case ALWAYS -> 7L;
                };
                send(desc, "setDepthCompareFunction:", state.testEnabled() ? func : 7L);
                send(desc, "setDepthWriteEnabled:", (byte) (state.writeEnabled() ? 1 : 0));
                var result = ptr(device, "newDepthStencilStateWithDescriptor:", desc);
                if (result.address() == 0) throw new IllegalStateException("Metal depth state creation failed");
                return result;
            } finally {
                release(desc);
            }
        }
    }

    private MemorySegment compile3D(Key3D key) {
        try (var ignored = pool(); var arena = Arena.ofConfined()) {
            var desc = descriptor("MTLRenderPipelineDescriptor");
            var vDesc = descriptor("MTLVertexDescriptor");
            try {
                String vsName = key.kind() == GPU3DPipelineKind.MESH_LIT ? Oruto3DShaders.VS_LIT : Oruto3DShaders.VS_UNLIT;
                String fsName = key.kind() == GPU3DPipelineKind.MESH_LIT ? Oruto3DShaders.FS_LIT : Oruto3DShaders.FS_UNLIT;
                var vs = ptr(library3d, "newFunctionWithName:", string(vsName));
                var fs = MemorySegment.NULL;
                try {
                    fs = ptr(library3d, "newFunctionWithName:", string(fsName));
                    if (vs.address() == 0 || fs.address() == 0) throw new IllegalStateException("Missing Metal 3D entry");
                    send(desc, "setVertexFunction:", vs);
                    send(desc, "setFragmentFunction:", fs);
                } finally {
                    if (vs.address() != 0) release(vs);
                    if (fs.address() != 0) release(fs);
                }
                var attrs = ptr(vDesc, "attributes");
                for (long i = 0; i < 4; i++) {
                    var attr = ptr(attrs, "objectAtIndexedSubscript:", i);
                    send(attr, "setFormat:", 30L); // MTLVertexFormatFloat4
                    send(attr, "setOffset:", i * 16L);
                    send(attr, "setBufferIndex:", 1L);
                }
                var layout = ptr(ptr(vDesc, "layouts"), "objectAtIndexedSubscript:", 1L);
                send(layout, "setStride:", (long) GPU3DPipelineKind.VERTEX_STRIDE_BYTES);
                send(layout, "setStepFunction:", 1L); // MTLVertexStepFunctionPerVertex
                send(layout, "setStepRate:", 1L);
                send(desc, "setVertexDescriptor:", vDesc);

                var attachment = ptr(ptr(desc, "colorAttachments"), "objectAtIndexedSubscript:", 0L);
                send(attachment, "setPixelFormat:", key.colorFormat());
                var factors = MetalBlendMapper.factors(key.blend());
                send(attachment, "setBlendingEnabled:", (byte) 1);
                send(attachment, "setSourceRGBBlendFactor:", (long) factors.srcRGB());
                send(attachment, "setDestinationRGBBlendFactor:", (long) factors.dstRGB());
                send(attachment, "setSourceAlphaBlendFactor:", (long) factors.srcAlpha());
                send(attachment, "setDestinationAlphaBlendFactor:", (long) factors.dstAlpha());
                send(desc, "setDepthAttachmentPixelFormat:", 252L); // MTLPixelFormatDepth32Float

                var error = arena.allocate(ADDRESS);
                var result = ptr(device, "newRenderPipelineStateWithDescriptor:error:", desc, error);
                check(result, error, "Metal 3D pipeline " + key);
                return result;
            } finally {
                release(vDesc);
                release(desc);
            }
        }
    }

    /// Returns a cached programmable {@code MTLRenderPipelineState} keyed by {@code descriptor.stateCacheKey()}.
    MemorySegment programmablePipeline(
            GPURenderPipelineDescriptor descriptor,
            MetalProgrammableMappings.PipelineSlotLayout slotLayout
    ) {
        String key = descriptor.stateCacheKey();
        @Nullable MemorySegment cached = programmableStates.get(key);
        if (cached != null) {
            return cached;
        }
        MemorySegment compiled = compileProgrammable(descriptor, slotLayout);
        programmableStates.put(key, compiled);
        return compiled;
    }

    /// Returns a cached {@code MTLLibrary} for an {@code MSL_2_1} UTF-8 source payload, deduplicating
    /// identical translation units shared by vertex and fragment stages.
    private MemorySegment programmableLibrary(GPUShaderProgram program) {
        byte @Nullable [] payload = program.payload(GPUShaderFormat.MSL_2_1);
        if (payload == null) {
            throw new IllegalArgumentException(
                    "Metal shader '" + program.label() + "' (" + program.stage() + ") is missing MSL_2_1 payload");
        }
        String digest = sha256Hex(payload);
        @Nullable MemorySegment cached = programmableLibraries.get(digest);
        if (cached != null) {
            return cached;
        }
        String mslSource = new String(payload, StandardCharsets.UTF_8);
        MemorySegment compiled = compileLibrary(mslSource, "Metal shader compilation (" + program.label() + ")");
        programmableLibraries.put(digest, compiled);
        return compiled;
    }

    /// Computes a deterministic SHA-256 hex digest for deduplicating identical MSL translation units.
    private static String sha256Hex(byte[] payload) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /// Compiles a programmable {@code MTLRenderPipelineState} with optional fragment stage, MRT color
    /// attachments, depth attachment, vertex/instance descriptor, and binary archive integration.
    private MemorySegment compileProgrammable(
            GPURenderPipelineDescriptor descriptor,
            MetalProgrammableMappings.PipelineSlotLayout slotLayout
    ) {
        try (var ignored = pool(); var arena = Arena.ofConfined()) {
            var vsLib = programmableLibrary(descriptor.vertexShader());
            @Nullable GPUShaderProgram fragmentShader = descriptor.fragmentShader();
            @Nullable MemorySegment fsLib = fragmentShader == null ? null : programmableLibrary(fragmentShader);

            var desc = descriptor("MTLRenderPipelineDescriptor");
            @Nullable MemorySegment vDesc = null;
            try {
                String vsEntry = descriptor.vertexShader().entryPoint();
                var vsFunc = ptr(vsLib, "newFunctionWithName:", string(vsEntry));
                if (vsFunc.address() == 0) {
                    throw new IllegalStateException(
                            "Missing Metal vertex entry '" + vsEntry + "' in shader '" + descriptor.vertexShader().label() + "'");
                }
                try {
                    send(desc, "setVertexFunction:", vsFunc);
                } finally {
                    release(vsFunc);
                }

                if (fragmentShader != null && fsLib != null) {
                    String fsEntry = fragmentShader.entryPoint();
                    var fsFunc = ptr(fsLib, "newFunctionWithName:", string(fsEntry));
                    if (fsFunc.address() == 0) {
                        throw new IllegalStateException(
                                "Missing Metal fragment entry '" + fsEntry + "' in shader '" + fragmentShader.label() + "'");
                    }
                    try {
                        send(desc, "setFragmentFunction:", fsFunc);
                    } finally {
                        release(fsFunc);
                    }
                }

                var vertexLayouts = descriptor.vertexLayouts();
                if (!vertexLayouts.isEmpty()) {
                    vDesc = descriptor("MTLVertexDescriptor");
                    var attrs = ptr(vDesc, "attributes");
                    var layouts = ptr(vDesc, "layouts");
                    for (int slot = 0; slot < vertexLayouts.size(); slot++) {
                        var layout = vertexLayouts.get(slot);
                        long bufferIndex = MetalProgrammableMappings.vertexBufferIndex(slot);
                        for (var attr : layout.attributes()) {
                            var attrDesc = ptr(attrs, "objectAtIndexedSubscript:", (long) attr.location());
                            send(attrDesc, "setFormat:", (long) MetalProgrammableMappings.vertexFormat(attr.format()));
                            send(attrDesc, "setOffset:", (long) attr.offsetBytes());
                            send(attrDesc, "setBufferIndex:", bufferIndex);
                        }
                        var layoutDesc = ptr(layouts, "objectAtIndexedSubscript:", bufferIndex);
                        send(layoutDesc, "setStride:", (long) layout.strideBytes());
                        send(layoutDesc, "setStepFunction:", MetalProgrammableMappings.vertexStepFunction(layout.stepMode()));
                        send(layoutDesc, "setStepRate:", 1L);
                    }
                    send(desc, "setVertexDescriptor:", vDesc);
                }

                var colorFormats = descriptor.colorFormats();
                if (!colorFormats.isEmpty()) {
                    var attachments = ptr(desc, "colorAttachments");
                    var factors = MetalBlendMapper.factors(descriptor.blendState());
                    for (int i = 0; i < colorFormats.size(); i++) {
                        var attachment = ptr(attachments, "objectAtIndexedSubscript:", (long) i);
                        long pixelFormat = MetalFormats.pixelFormat(colorFormats.get(i), GPUTextureUsage.RENDER_TARGET.mask());
                        send(attachment, "setPixelFormat:", pixelFormat);
                        send(attachment, "setBlendingEnabled:", (byte) 1);
                        send(attachment, "setSourceRGBBlendFactor:", (long) factors.srcRGB());
                        send(attachment, "setDestinationRGBBlendFactor:", (long) factors.dstRGB());
                        send(attachment, "setSourceAlphaBlendFactor:", (long) factors.srcAlpha());
                        send(attachment, "setDestinationAlphaBlendFactor:", (long) factors.dstAlpha());
                    }
                }

                if (descriptor.depthFormat() != null) {
                    send(desc, "setDepthAttachmentPixelFormat:", (long) MetalProgrammableMappings.PIXEL_FORMAT_DEPTH32_FLOAT);
                }

                if (archive.address() != 0) {
                    dirty |= bool(archive, "addRenderPipelineFunctionsWithDescriptor:error:", desc, NULL);
                    send(desc, "setBinaryArchives:", ptr(cls("NSArray"), "arrayWithObject:", archive));
                }

                var error = arena.allocate(ADDRESS);
                var result = ptr(device, "newRenderPipelineStateWithDescriptor:error:", desc, error);
                if (result.address() == 0 && archive.address() != 0) {
                    send(desc, "setBinaryArchives:", ptr(cls("NSArray"), "array"));
                    error.set(ADDRESS, 0, NULL);
                    result = ptr(device, "newRenderPipelineStateWithDescriptor:error:", desc, error);
                }
                check(result, error, "Metal programmable pipeline '" + descriptor.label() + "' (buffers="
                        + slotLayout.bufferCount() + ", textures=" + slotLayout.textureCount()
                        + ", samplers=" + slotLayout.samplerCount() + ")");
                return result;
            } finally {
                if (vDesc != null) {
                    release(vDesc);
                }
                release(desc);
            }
        }
    }

    /// Returns a cached programmable {@code MTLComputePipelineState} keyed by {@code descriptor.stateCacheKey()}.
    MemorySegment computePipeline(
            GPUComputePipelineDescriptor descriptor,
            MetalProgrammableMappings.PipelineSlotLayout slotLayout
    ) {
        String key = descriptor.stateCacheKey();
        @Nullable MemorySegment cached = computeStates.get(key);
        if (cached != null) {
            return cached;
        }
        MemorySegment compiled = compileCompute(descriptor, slotLayout);
        computeStates.put(key, compiled);
        return compiled;
    }

    /// Compiles an {@code MTLComputePipelineState} from the shader's cached {@code MSL_2_1} library.
    private MemorySegment compileCompute(
            GPUComputePipelineDescriptor descriptor,
            MetalProgrammableMappings.PipelineSlotLayout slotLayout
    ) {
        try (var ignored = pool(); var arena = Arena.ofConfined()) {
            var lib = programmableLibrary(descriptor.computeShader());
            String entry = descriptor.computeShader().entryPoint();
            var func = ptr(lib, "newFunctionWithName:", string(entry));
            if (func.address() == 0) {
                throw new IllegalStateException(
                        "Missing Metal compute entry '" + entry + "' in shader '"
                                + descriptor.computeShader().label() + "'");
            }
            try {
                var error = arena.allocate(ADDRESS);
                var result = ptr(device, "newComputePipelineStateWithFunction:error:", func, error);
                check(result, error, "Metal compute pipeline '" + descriptor.label() + "' (buffers="
                        + slotLayout.bufferCount() + ", textures=" + slotLayout.textureCount()
                        + ", samplers=" + slotLayout.samplerCount() + ")");
                return result;
            } finally {
                release(func);
            }
        }
    }

    /// Retires the device's states and the source library.
    @Override public void close() {
        try {
            if (dirty && file != null) save(file);
        } finally {
            dirty = false;
            for (var state : computeStates.values()) release(state);
            computeStates.clear();
            for (var state : programmableStates.values()) release(state);
            programmableStates.clear();
            for (var lib : programmableLibraries.values()) release(lib);
            programmableLibraries.clear();
            for (var state : depthStates.values()) release(state);
            depthStates.clear();
            for (var state : states3d.values()) release(state);
            states3d.clear();
            if (library3d.address() != 0) release(library3d);
            library3d = NULL;
            for (var state : states.values()) release(state);
            states.clear();
            if (archive.address() != 0) release(archive);
            if (linear.address() != 0) release(linear);
            if (nearest.address() != 0) release(nearest);
            if (library.address() != 0) release(library);
            archive = linear = nearest = library = NULL;
        }
    }
}
