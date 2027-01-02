package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.gpu.gl.GLProfile;
import org.glavo.oruto.spi.gpu.PipelineDiskCache;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional persistent cache for driver-compiled OpenGL / GLES program binaries.
@NotNullByDefault
public final class ProgramBinaryCache {
    /// File magic identifying Oruto GL program binaries (`OGPB`).
    private static final int MAGIC = 0x4F475042;
    /// Format version for cache files.
    private static final int VERSION = 1;
    /// Maximum cached binary size accepted from disk or driver (8 MiB).
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    /// Directory storing cached binaries, or `null` when caching is disabled.
    private final @Nullable Path directory;
    /// Driver/version identity hash isolating binaries across GPUs and drivers.
    private final String driverKey;

    /// Serialized program binary together with its driver-assigned format enum.
    @NotNullByDefault
    public record Entry(int format, byte[] bytes) {}

    /// Creates a cache scoped to the current API, renderer, and GL version strings.
    public ProgramBinaryCache(GLProfile api, String renderer, String version, boolean supported) {
        this.driverKey = computeDriverKey(api, renderer, version);
        this.directory = supported
                ? PipelineDiskCache.resolveDirectory("oruto.gl.pipelineCache", "oruto.gl.pipelineCacheDir", "gl-programs")
                : null;
    }

    /// Computes a deterministic SHA-256 identity key for the driver and GL profile.
    public static String computeDriverKey(GLProfile api, String renderer, String version) {
        return sha256Hex(api.name() + "\0" + renderer + "\0" + version);
    }

    /// Computes a deterministic cache key for a compiled vertex/fragment program pair.
    public String programKey(String pipelineName, String vertexSource, String fragmentSource) {
        return driverKey.substring(0, 16) + "-" + pipelineName + "-"
                + sha256Hex(vertexSource + "\0" + fragmentSource).substring(0, 24) + ".bin";
    }

    /// Computes a deterministic cache key for a programmable render pipeline state hash.
    public String programmableKey(String stateCacheKey) {
        return driverKey.substring(0, 16) + "-prog-" + stateCacheKey.substring(0, 32) + ".bin";
    }

    /// Computes a deterministic cache key for a programmable compute pipeline state hash.
    public String computeKey(String stateCacheKey) {
        return driverKey.substring(0, 16) + "-comp-" + stateCacheKey.substring(0, 32) + ".bin";
    }

    /// Whether disk caching is active for this device.
    public boolean isEnabled() {
        return directory != null;
    }

    /// Loads a cached binary if present and passes structural and CRC32 checks, returning `null` otherwise.
    public @Nullable Entry load(String key) {
        if (directory == null) return null;
        var file = directory.resolve(key);
        if (!Files.isRegularFile(file)) return null;
        try (var in = new DataInputStream(Files.newInputStream(file))) {
            if (in.readInt() != MAGIC || in.readInt() != VERSION) return null;
            int format = in.readInt();
            int len = in.readInt();
            if (len <= 0 || len > MAX_BYTES) return null;
            byte[] bytes = in.readNBytes(len);
            if (bytes.length != len) return null;
            byte[] crcBytes = in.readNBytes(4);
            if (crcBytes.length != 4 || in.read() != -1) return null;
            int storedCrc = ByteBuffer.wrap(crcBytes).getInt();
            byte[] header = formatBytes(format, len);
            byte[] combined = new byte[header.length + bytes.length];
            System.arraycopy(header, 0, combined, 0, header.length);
            System.arraycopy(bytes, 0, combined, header.length, bytes.length);
            if (PipelineDiskCache.crc32(combined, 0, combined.length) != storedCrc) return null;
            return new Entry(format, bytes);
        } catch (IOException ignored) {
            return null;
        }
    }

    /// Writes a driver-produced program binary with a CRC32 trailer using a unique temp file and atomic move.
    public void save(String key, int format, byte[] bytes) {
        if (directory == null || bytes.length == 0 || bytes.length > MAX_BYTES) return;
        try {
            byte[] header = formatBytes(format, bytes.length);
            byte[] combined = new byte[header.length + bytes.length];
            System.arraycopy(header, 0, combined, 0, header.length);
            System.arraycopy(bytes, 0, combined, header.length, bytes.length);
            int crc = PipelineDiskCache.crc32(combined, 0, combined.length);
            PipelineDiskCache.writeAtomically(directory.resolve(key), "gl-program-", temp -> {
                try (var out = new DataOutputStream(Files.newOutputStream(temp))) {
                    out.writeInt(MAGIC);
                    out.writeInt(VERSION);
                    out.write(combined);
                    out.writeInt(crc);
                }
            });
        } catch (IOException ignored) {
            // Cache failures never abort rendering.
        }
    }

    /// Serializes format and payload length for CRC32 hashing.
    private static byte[] formatBytes(int format, int length) {
        return ByteBuffer.allocate(8).putInt(format).putInt(length).array();
    }

    /// Lowercase SHA-256 hex digest of UTF-8 input.
    private static String sha256Hex(String text) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
