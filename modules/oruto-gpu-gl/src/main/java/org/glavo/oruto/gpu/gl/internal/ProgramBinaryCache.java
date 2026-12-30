package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.gpu.gl.GLProfile;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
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
        this.directory = supported && enabled() ? resolveDirectory() : null;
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

    /// Whether disk caching is active for this device.
    public boolean isEnabled() {
        return directory != null;
    }

    /// Loads a cached binary if present and structurally valid, returning `null` otherwise.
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
            if (bytes.length != len || in.read() != -1) return null;
            return new Entry(format, bytes);
        } catch (IOException ignored) {
            return null;
        }
    }

    /// Writes a driver-produced program binary atomically when caching is enabled.
    public void save(String key, int format, byte[] bytes) {
        if (directory == null || bytes.length == 0 || bytes.length > MAX_BYTES) return;
        try {
            Files.createDirectories(directory);
            var target = directory.resolve(key);
            var temp = directory.resolve(key + ".tmp");
            try (var out = new DataOutputStream(Files.newOutputStream(temp))) {
                out.writeInt(MAGIC);
                out.writeInt(VERSION);
                out.writeInt(format);
                out.writeInt(bytes.length);
                out.write(bytes);
            }
            Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            // Cache failures never abort rendering.
        }
    }

    /// Checks whether program binary caching is enabled via system property.
    private static boolean enabled() {
        return !"false".equalsIgnoreCase(System.getProperty("oruto.gl.pipelineCache", "true"));
    }

    /// Resolves the cache directory from `-Doruto.gl.pipelineCacheDir` or user cache location.
    private static @Nullable Path resolveDirectory() {
        @Nullable String explicit = System.getProperty("oruto.gl.pipelineCacheDir");
        if (explicit != null && !explicit.isBlank()) return Path.of(explicit);
        @Nullable String home = System.getProperty("user.home");
        if (home == null || home.isBlank()) return null;
        return Path.of(home, ".cache", "oruto", "gl-programs");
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
