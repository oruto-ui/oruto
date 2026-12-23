package cloud.oruto.gpu.metal.internal;

import cloud.oruto.shader.ui.OrutoUiShaders;
import cloud.oruto.spi.gpu.*;
import java.io.IOException;
import java.lang.foreign.*;
import java.nio.file.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static cloud.oruto.gpu.metal.internal.MetalObjc.*;

/// Device-local MSL library, immutable samplers and lazily compiled render states.
@NotNullByDefault
@SuppressWarnings("try")
final class MetalPipelines implements AutoCloseable {
    /// Every field participates in pipeline compatibility.
    @NotNullByDefault
    private record Key(GpuPipelineKind kind, GpuBlendState blend, long pixelFormat) {}

    /// Borrowed device, released by the owner after this cache.
    private final MemorySegment device;
    /// Optional archive destination.
    private final @Nullable Path file;
    /// Retained render states.
    private final Map<Key, MemorySegment> states = new HashMap<>();
    /// Owned Objective-C references.
    private MemorySegment library = NULL, nearest = NULL, linear = NULL, archive = NULL;
    /// Avoid persisting an empty archive.
    private boolean dirty;
    /// True only when Metal accepted an existing on-disk archive.
    boolean loaded;

    /// Compiles from the shared source once, even for multiple attachment formats.
    MetalPipelines(MemorySegment device, @Nullable Path archiveFile) {
        this.device = device;
        file = archiveFile;
        try (var ignored = pool(); var arena = Arena.ofConfined()) {
            var error = arena.allocate(ADDRESS);
            var options = descriptor("MTLCompileOptions");
            try {
                send(options, "setLanguageVersion:", 0x20001L);
                send(options, "setFastMathEnabled:", (byte) 0);
                library = ptr(device, "newLibraryWithSource:options:error:", string(OrutoUiShaders.mslSource()), options, error);
                check(library, error, "Metal shader compilation");
            } finally {
                release(options);
            }
            nearest = createSampler(0);
            linear = createSampler(1);
            if (file != null && responds(device, "newBinaryArchiveWithDescriptor:error:")) archive = openArchive(file);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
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

    /// Retires the device's states and the source library.
    @Override public void close() {
        try {
            if (dirty && file != null) save(file);
        } finally {
            dirty = false;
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
