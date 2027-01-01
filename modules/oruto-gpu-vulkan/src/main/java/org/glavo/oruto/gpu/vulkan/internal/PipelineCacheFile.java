package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.PipelineDiskCache;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Optional per-driver cache. A checksum trailer protects opaque driver data from torn writes.
@NotNullByDefault
final class PipelineCacheFile {
    /// Maximum retained cache size including the checksum.
    static final int LIMIT = 64 << 20;
    /// First 32 bytes of a version-one Vulkan cache.
    private final byte @Unmodifiable [] header;
    /// Null disables persistence without disabling in-memory cache reuse.
    private final @Nullable Path path;

    /// Selects the cache for the exact physical device and driver build.
    PipelineCacheFile(MemorySegment properties) {
        var bytes = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(32).putInt(1);
        bytes.putInt(properties.get(JAVA_INT, 8)).putInt(properties.get(JAVA_INT, 12));
        bytes.put(properties.asSlice(276, 16).toArray(JAVA_BYTE));
        header = bytes.array();
        String file = HexFormat.of().formatHex(header, 8, 32) + "-"
                + Integer.toUnsignedString(properties.get(JAVA_INT, 4)) + ".vkcache";
        path = cachePath(file);
    }

    /// A sandbox lacking a writable user directory can always compile from scratch.
    private static @Nullable Path cachePath(String file) {
        @Nullable Path dir = PipelineDiskCache.resolveDirectory(
                "oruto.vulkan.pipelineCache", "oruto.vulkan.pipelineCacheDir", "vulkan");
        return dir == null ? null : dir.resolve(file);
    }

    /// Returns only complete, compatible Vulkan cache bytes.
    byte[] read() {
        if (path != null) {
            try (var input = Files.newInputStream(path)) {
                byte[] raw = input.readNBytes(LIMIT + 1);
                int size = raw.length - 4;
                if (raw.length <= LIMIT && size >= header.length &&
                        Arrays.equals(header, 0, header.length, raw, 0, header.length)) {
                    if (PipelineDiskCache.crc32(raw, 0, size) == ByteBuffer.wrap(raw).getInt(size)) {
                        return Arrays.copyOf(raw, size);
                    }
                }
            } catch (IOException | SecurityException ignored) {
                // Missing or unreadable caches are cold starts.
            }
        }
        return new byte[0];
    }

    /// Whether a cache export is useful.
    boolean enabled() {
        return path != null;
    }

    /// Publishes a complete cache atomically or leaves the old one intact.
    void save(MemorySegment data) {
        if (path == null) return;
        int crc = PipelineDiskCache.crc32(data.asByteBuffer());
        byte[] raw = ByteBuffer.allocate(Math.toIntExact(data.byteSize()) + 4)
                .put(data.asByteBuffer()).putInt(crc).array();
        try {
            PipelineDiskCache.writeAtomically(path, "pipeline", temp -> Files.write(temp, raw));
        } catch (IOException | SecurityException ignored) {
            // Cache persistence is optional on read-only filesystems.
        }
    }
}
