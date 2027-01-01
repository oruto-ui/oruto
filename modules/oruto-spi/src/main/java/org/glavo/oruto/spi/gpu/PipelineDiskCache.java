package org.glavo.oruto.spi.gpu;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.zip.CRC32;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared disk-cache directory resolution, CRC32 checksumming, and atomic temp-file replacement
/// helpers reused by Vulkan and OpenGL/GLES pipeline caches.
@NotNullByDefault
public final class PipelineDiskCache {
    /// Static helpers only.
    private PipelineDiskCache() {}

    /// Resolves an optional cache directory honoring enable/override system properties, falling back
    /// to {@code ~/.cache/oruto/<defaultSubdir>}. Returns {@code null} when disabled or unavailable.
    public static @Nullable Path resolveDirectory(String enabledProperty, String dirProperty, String defaultSubdir) {
        Objects.requireNonNull(enabledProperty, "enabledProperty");
        Objects.requireNonNull(dirProperty, "dirProperty");
        Objects.requireNonNull(defaultSubdir, "defaultSubdir");
        try {
            if ("false".equalsIgnoreCase(System.getProperty(enabledProperty, "true"))) return null;
            @Nullable String explicit = System.getProperty(dirProperty);
            if (explicit != null && !explicit.isBlank()) return Path.of(explicit);
            @Nullable String home = System.getProperty("user.home");
            if (home == null || home.isBlank()) return null;
            return Path.of(home, ".cache", "oruto", defaultSubdir);
        } catch (InvalidPathException | SecurityException ignored) {
            return null;
        }
    }

    /// Computes the 32-bit CRC32 checksum of a slice of {@code bytes}.
    public static int crc32(byte[] bytes, int offset, int length) {
        var crc = new CRC32();
        crc.update(bytes, offset, length);
        return (int) crc.getValue();
    }

    /// Computes the 32-bit CRC32 checksum of {@code buffer} without mutating its position.
    public static int crc32(ByteBuffer buffer) {
        var crc = new CRC32();
        crc.update(buffer.slice());
        return (int) crc.getValue();
    }

    /// Writes {@code target} through a sibling temp file and replaces it atomically when supported.
    public static void writeAtomically(Path target, String tempPrefix, Writer writer) throws IOException {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(tempPrefix, "tempPrefix");
        Objects.requireNonNull(writer, "writer");
        @Nullable Path parent = target.toAbsolutePath().getParent();
        if (parent == null) throw new IOException("Cache path has no parent directory: " + target);
        Path dir = Files.createDirectories(parent);
        Path temp = Files.createTempFile(dir, tempPrefix, ".tmp");
        try {
            writer.write(temp);
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /// Writes complete cache contents to a temporary file before atomic publication.
    @FunctionalInterface
    public interface Writer {
        /// Writes payload bytes to {@code tempFile}.
        void write(Path tempFile) throws IOException;
    }
}
