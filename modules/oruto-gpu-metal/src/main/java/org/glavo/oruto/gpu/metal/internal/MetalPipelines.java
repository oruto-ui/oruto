package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.shader.ui.Oruto3dShaders;
import org.glavo.oruto.spi.gpu.*;
import java.io.IOException;
import java.lang.foreign.*;
import java.nio.file.*;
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
    private record Key(GpuPipelineKind kind, GpuBlendState blend, long pixelFormat) {}

    /// 3D render pipeline cache key.
    @NotNullByDefault
    private record Key3d(Gpu3dPipelineKind kind, GpuBlendState blend, long colorFormat) {}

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
    /// Lazily initialized 3D MSL library, pipelines, and depth-stencil states.
    private MemorySegment library3d = NULL;
    private final Map<Key3d, MemorySegment> states3d = new HashMap<>();
    private final Map<GpuDepthState, MemorySegment> depthStates = new HashMap<>();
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
            dualSource = language.compileUi(this::compileUi);
            nearest = createSampler(0);
            linear = createSampler(1);
            if (file != null && responds(device, "newBinaryArchiveWithDescriptor:error:")) archive = openArchive(file);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Legacy drivers can defer rejection of the secondary output until pipeline creation.
    private void compileUi(String source, boolean lcd) {
        library = compileLibrary(source, "Metal shader compilation");
        if (lcd && language.languageVersion() < 0x20001L) {
            try {
                pipeline(GpuPipelineKind.GLYPH_LCD, GpuBlendState.DUAL_SOURCE_LCD, 81L);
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
    MemorySegment sampler(GpuFilterMode filter) { return filter == GpuFilterMode.LINEAR ? linear : nearest; }

    /// Returns the cached state for an already lowered blend operator.
    MemorySegment pipeline(GpuPipelineKind kind, GpuBlendState blend, long pixelFormat) {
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
                send(attachment, "setSourceRGBBlendFactor:", (long) factors.srcRgb());
                send(attachment, "setDestinationRGBBlendFactor:", (long) factors.dstRgb());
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
    void ensureMesh3d() {
        if (library3d.address() != 0) return;
        try (var ignored = pool()) {
            library3d = compileLibrary(Oruto3dShaders.mslSource(), "Metal 3D shader compilation");
        }
    }

    /// Returns a cached 3D render pipeline configured for DEPTH32_FLOAT attachment and 64-byte vertex layout.
    MemorySegment pipeline3d(Gpu3dPipelineKind kind, GpuBlendState blend, long colorFormat) {
        ensureMesh3d();
        return states3d.computeIfAbsent(new Key3d(kind, blend, colorFormat), this::compile3d);
    }

    /// Returns a cached MTLDepthStencilState for {@code state}.
    MemorySegment depthState(GpuDepthState state) {
        return depthStates.computeIfAbsent(state, this::createDepthState);
    }

    private MemorySegment createDepthState(GpuDepthState state) {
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

    private MemorySegment compile3d(Key3d key) {
        try (var ignored = pool(); var arena = Arena.ofConfined()) {
            var desc = descriptor("MTLRenderPipelineDescriptor");
            var vDesc = descriptor("MTLVertexDescriptor");
            try {
                String vsName = key.kind() == Gpu3dPipelineKind.MESH_LIT ? Oruto3dShaders.VS_LIT : Oruto3dShaders.VS_UNLIT;
                String fsName = key.kind() == Gpu3dPipelineKind.MESH_LIT ? Oruto3dShaders.FS_LIT : Oruto3dShaders.FS_UNLIT;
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
                send(layout, "setStride:", (long) Gpu3dPipelineKind.VERTEX_STRIDE_BYTES);
                send(layout, "setStepFunction:", 1L); // MTLVertexStepFunctionPerVertex
                send(layout, "setStepRate:", 1L);
                send(desc, "setVertexDescriptor:", vDesc);

                var attachment = ptr(ptr(desc, "colorAttachments"), "objectAtIndexedSubscript:", 0L);
                send(attachment, "setPixelFormat:", key.colorFormat());
                var factors = MetalBlendMapper.factors(key.blend());
                send(attachment, "setBlendingEnabled:", (byte) 1);
                send(attachment, "setSourceRGBBlendFactor:", (long) factors.srcRgb());
                send(attachment, "setDestinationRGBBlendFactor:", (long) factors.dstRgb());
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

    /// Retires the device's states and the source library.
    @Override public void close() {
        try {
            if (dirty && file != null) save(file);
        } finally {
            dirty = false;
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
