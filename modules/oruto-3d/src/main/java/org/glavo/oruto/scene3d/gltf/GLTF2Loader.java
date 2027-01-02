package org.glavo.oruto.scene3d.gltf;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java, zero-reflection glTF 2.0 and GLB v2 asset loader enforcing configurable security and resource limits.
@NotNullByDefault
public final class GLTF2Loader {
    /// GLB magic header ({@code "glTF"} in little-endian).
    private static final int GLB_MAGIC = 0x46546C67;
    /// Required GLB container version.
    private static final int GLB_VERSION = 2;
    /// GLB JSON chunk identifier ({@code "JSON"} in little-endian).
    private static final int GLB_CHUNK_JSON = 0x4E4F534A;
    /// GLB binary buffer chunk identifier ({@code "BIN\0"} in little-endian).
    private static final int GLB_CHUNK_BIN = 0x004E4942;
    /// Read buffer size used when streaming GLB payloads.
    private static final int STREAM_READ_BUFFER_SIZE = 8192;

    /// Prevents instantiation.
    private GLTF2Loader() {}

    /// Loads a binary GLB v2 asset from memory using {@link GLTF2LoadOptions#DEFAULT}.
    public static GLTF2Asset loadGLB(byte[] bytes) throws GLTF2Exception {
        return loadGLB(bytes, GLTF2LoadOptions.DEFAULT);
    }

    /// Loads a binary GLB v2 asset from memory enforcing {@code options}.
    public static GLTF2Asset loadGLB(byte[] bytes, GLTF2LoadOptions options) throws GLTF2Exception {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(options, "options");
        if (bytes.length < 12) {
            throw new GLTF2Exception("GLB data is truncated: expected at least 12 bytes, got " + bytes.length);
        }
        int magic = readIntLE(bytes, 0);
        if (magic != GLB_MAGIC) {
            throw new GLTF2Exception("Invalid GLB magic header: 0x" + Integer.toHexString(magic));
        }
        int version = readIntLE(bytes, 4);
        if (version != GLB_VERSION) {
            throw new GLTF2Exception("Unsupported GLB version: " + version + " (expected 2)");
        }
        long declaredLength = Integer.toUnsignedLong(readIntLE(bytes, 8));
        if (declaredLength < 12L || declaredLength > bytes.length) {
            throw new GLTF2Exception("Invalid GLB declared length: " + declaredLength
                    + " (available=" + bytes.length + ")");
        }
        if (declaredLength > options.maxTotalBufferBytes()) {
            throw new GLTF2Exception("GLB size (" + declaredLength
                    + ") exceeds maxTotalBufferBytes (" + options.maxTotalBufferBytes() + ")");
        }

        // Chunk 0 must be JSON.
        if (declaredLength < 20L) {
            throw new GLTF2Exception("GLB is missing required JSON chunk header");
        }
        long jsonChunkLength = Integer.toUnsignedLong(readIntLE(bytes, 12));
        int jsonChunkType = readIntLE(bytes, 16);
        if (jsonChunkType != GLB_CHUNK_JSON) {
            throw new GLTF2Exception("GLB chunk 0 must be JSON, got 0x" + Integer.toHexString(jsonChunkType));
        }
        if ((jsonChunkLength & 3L) != 0L) {
            throw new GLTF2Exception("GLB JSON chunk length is not 4-byte aligned: " + jsonChunkLength);
        }
        long offset = 20L + jsonChunkLength;
        if (offset > declaredLength) {
            throw new GLTF2Exception("GLB JSON chunk extends past declared length");
        }
        String json = new String(bytes, 20, (int) jsonChunkLength, StandardCharsets.UTF_8);

        byte @Nullable [] binChunk = null;
        while (offset < declaredLength) {
            if (offset + 8L > declaredLength) {
                throw new GLTF2Exception("GLB chunk header is truncated at offset " + offset);
            }
            int headerPos = (int) offset;
            long chunkLength = Integer.toUnsignedLong(readIntLE(bytes, headerPos));
            int chunkType = readIntLE(bytes, headerPos + 4);
            if ((chunkLength & 3L) != 0L) {
                throw new GLTF2Exception("GLB chunk length is not 4-byte aligned at offset " + offset);
            }
            long dataStart = offset + 8L;
            long dataEnd = dataStart + chunkLength;
            if (dataEnd > declaredLength) {
                throw new GLTF2Exception("GLB chunk at offset " + offset + " extends past declared length");
            }
            if (chunkType == GLB_CHUNK_BIN) {
                if (binChunk != null) {
                    throw new GLTF2Exception("GLB contains duplicate BIN chunks");
                }
                binChunk = new byte[(int) chunkLength];
                System.arraycopy(bytes, (int) dataStart, binChunk, 0, (int) chunkLength);
            }
            offset = dataEnd;
        }

        return parseAndImport(json, binChunk, null, options);
    }

    /// Streams a binary GLB v2 asset from {@code in}, capping total read bytes at
    /// {@link GLTF2LoadOptions#maxTotalBufferBytes()} so untrusted streams cannot trigger OOM.
    public static GLTF2Asset loadGLB(InputStream in, GLTF2LoadOptions options) throws GLTF2Exception, IOException {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(options, "options");
        long cap = Math.min(options.maxTotalBufferBytes(), Integer.MAX_VALUE - 8L);
        byte[] buffer = new byte[STREAM_READ_BUFFER_SIZE];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long total = 0L;
        while (true) {
            long remaining = cap - total;
            int toRead = (int) Math.min(buffer.length, remaining + 1L);
            int read = in.read(buffer, 0, toRead);
            if (read < 0) {
                break;
            }
            total += read;
            if (total > cap) {
                throw new GLTF2Exception("GLB stream exceeds maxTotalBufferBytes (" + options.maxTotalBufferBytes() + ")");
            }
            out.write(buffer, 0, read);
        }
        return loadGLB(out.toByteArray(), options);
    }

    /// Loads a glTF 2.0 JSON file from disk using {@link GLTF2LoadOptions#DEFAULT}.
    public static GLTF2Asset loadGLTF(Path path) throws GLTF2Exception, IOException {
        return loadGLTF(path, GLTF2LoadOptions.DEFAULT);
    }

    /// Loads a glTF 2.0 JSON file from disk, resolving relative external {@code .bin} and image URIs strictly
    /// within the file's parent directory and rejecting traversal, absolute paths, URI schemes, and escaping symlinks.
    public static GLTF2Asset loadGLTF(Path path, GLTF2LoadOptions options) throws GLTF2Exception, IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        Path normalizedPath = path.toAbsolutePath().normalize();
        @Nullable Path baseDir = normalizedPath.getParent();
        if (baseDir == null) {
            throw new GLTF2Exception("glTF path has no parent directory: " + normalizedPath);
        }
        long jsonSize = Files.size(normalizedPath);
        if (jsonSize > options.maxTotalBufferBytes()) {
            throw new GLTF2Exception("glTF JSON file size (" + jsonSize
                    + ") exceeds maxTotalBufferBytes (" + options.maxTotalBufferBytes() + ")");
        }
        String json = Files.readString(normalizedPath, StandardCharsets.UTF_8);

        long[] externalBytesRead = {0L};
        @Nullable IOException[] ioFailure = new IOException[1];
        @Nullable GLTF2Exception[] gltfFailure = new GLTF2Exception[1];
        Function<String, byte @Nullable []> resolver = relativeUri -> {
            try {
                Path candidate = baseDir.resolve(relativeUri).normalize();
                if (!candidate.startsWith(baseDir)) {
                    gltfFailure[0] = new GLTF2Exception("External URI escapes base directory: " + relativeUri);
                    return null;
                }
                if (!Files.exists(candidate)) {
                    return null;
                }
                Path realBase = baseDir.toRealPath();
                Path realTarget = candidate.toRealPath();
                if (!realTarget.startsWith(realBase)) {
                    gltfFailure[0] = new GLTF2Exception("External URI symlink escapes base directory: " + relativeUri);
                    return null;
                }
                long fileSize = Files.size(realTarget);
                if (fileSize < 0L || externalBytesRead[0] + fileSize > options.maxTotalBufferBytes()
                        || fileSize > Integer.MAX_VALUE - 8L) {
                    gltfFailure[0] = new GLTF2Exception("External URI '" + relativeUri
                            + "' exceeds maxTotalBufferBytes (" + options.maxTotalBufferBytes() + ")");
                    return null;
                }
                byte[] bytes = Files.readAllBytes(realTarget);
                externalBytesRead[0] += bytes.length;
                return bytes;
            } catch (IOException e) {
                ioFailure[0] = e;
                return null;
            }
        };

        try {
            GLTF2Asset asset = loadGLTF(json, resolver, options);
            if (gltfFailure[0] != null) {
                throw gltfFailure[0];
            }
            if (ioFailure[0] != null) {
                throw ioFailure[0];
            }
            return asset;
        } catch (GLTF2Exception e) {
            if (gltfFailure[0] != null) {
                throw gltfFailure[0];
            }
            if (ioFailure[0] != null) {
                throw ioFailure[0];
            }
            throw e;
        }
    }

    /// Loads a glTF 2.0 JSON document with an optional custom resource resolver for relative external URIs.
    ///
    /// Embedded {@code data:...;base64,...} URIs are decoded directly. External URIs containing path traversal,
    /// absolute paths, backslashes, or URI schemes are rejected before invoking {@code resourceResolver}.
    public static GLTF2Asset loadGLTF(String json,
                                      @Nullable Function<String, byte @Nullable []> resourceResolver,
                                      GLTF2LoadOptions options) throws GLTF2Exception {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(options, "options");
        @Nullable Function<String, byte @Nullable []> guardedResolver = null;
        if (resourceResolver != null) {
            @Nullable GLTF2Exception[] validationFailure = new GLTF2Exception[1];
            guardedResolver = uri -> {
                try {
                    String safe = validateExternalUri(uri, "resource");
                    return resourceResolver.apply(safe);
                } catch (GLTF2Exception e) {
                    validationFailure[0] = e;
                    return null;
                }
            };
            try {
                GLTF2Asset asset = parseAndImport(json, null, guardedResolver, options);
                if (validationFailure[0] != null) {
                    throw validationFailure[0];
                }
                return asset;
            } catch (GLTF2Exception e) {
                if (validationFailure[0] != null) {
                    throw validationFailure[0];
                }
                throw e;
            }
        }
        return parseAndImport(json, null, null, options);
    }

    /// Parses the JSON document, validates glTF 2.0 asset version, and imports the full scene graph.
    private static GLTF2Asset parseAndImport(String json,
                                             byte @Nullable [] glbBinChunk,
                                             @Nullable Function<String, byte @Nullable []> resourceResolver,
                                             GLTF2LoadOptions options) throws GLTF2Exception {
        Map<String, @Nullable Object> root = GLTF2JSON.parseRoot(json);
        Map<String, @Nullable Object> asset = GLTF2JSON.requireObject(root, "asset", "root");
        String version = GLTF2JSON.requireString(asset, "version", "asset");
        if (!version.equals("2.0")) {
            @Nullable String minVersion = GLTF2JSON.optString(asset, "minVersion", "asset");
            if (!version.startsWith("2.") || (minVersion != null && !minVersion.startsWith("2."))) {
                throw new GLTF2Exception("Unsupported glTF asset version: " + version);
            }
        }
        GLTF2BinaryData binary = GLTF2BinaryData.parse(root, glbBinChunk, resourceResolver, options);
        return GLTF2SceneImporter.importAsset(root, binary, resourceResolver, options);
    }

    /// Validates and percent-decodes a relative external URI, blocking absolute paths, URI schemes,
    /// backslashes, null bytes, and {@code ..} traversal segments (literal or percent-encoded).
    static String validateExternalUri(String uri, String ctx) throws GLTF2Exception {
        if (uri.isEmpty() || uri.isBlank()) {
            throw new GLTF2Exception(ctx + " URI must not be empty");
        }
        if (uri.indexOf('\0') >= 0 || uri.indexOf('\\') >= 0) {
            throw new GLTF2Exception(ctx + " URI contains forbidden character: " + uri);
        }
        if (uri.startsWith("/")) {
            throw new GLTF2Exception(ctx + " URI must be relative: " + uri);
        }
        if (uri.indexOf(':') >= 0) {
            throw new GLTF2Exception(ctx + " URI scheme or drive prefix is not allowed: " + uri);
        }
        rejectDotDotSegments(uri, ctx);

        String decoded = decodePercentEncoded(uri, ctx);
        if (decoded.indexOf('\0') >= 0 || decoded.indexOf('\\') >= 0) {
            throw new GLTF2Exception(ctx + " decoded URI contains forbidden character");
        }
        if (decoded.startsWith("/") || decoded.indexOf(':') >= 0) {
            throw new GLTF2Exception(ctx + " decoded URI must be a safe relative path");
        }
        // Reject double-encoded traversal markers such as %252e%252e.
        if (decoded.indexOf('%') >= 0) {
            throw new GLTF2Exception(ctx + " double-encoded URI is not allowed: " + uri);
        }
        rejectDotDotSegments(decoded, ctx);
        return decoded;
    }

    /// Rejects any {@code ..} path segment separated by {@code /}.
    private static void rejectDotDotSegments(String path, String ctx) throws GLTF2Exception {
        int start = 0;
        int len = path.length();
        while (start <= len) {
            int slash = path.indexOf('/', start);
            int end = slash < 0 ? len : slash;
            if (end - start == 2 && path.charAt(start) == '.' && path.charAt(start + 1) == '.') {
                throw new GLTF2Exception(ctx + " URI path traversal ('..') is forbidden: " + path);
            }
            if (slash < 0) {
                break;
            }
            start = slash + 1;
        }
    }

    /// Performs strict RFC 3986 percent-decoding into UTF-8.
    private static String decodePercentEncoded(String uri, String ctx) throws GLTF2Exception {
        if (uri.indexOf('%') < 0) {
            return uri;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(uri.length());
        for (int i = 0; i < uri.length(); i++) {
            char ch = uri.charAt(i);
            if (ch == '%') {
                if (i + 2 >= uri.length()) {
                    throw new GLTF2Exception(ctx + " truncated percent-encoding in URI: " + uri);
                }
                int hi = Character.digit(uri.charAt(i + 1), 16);
                int lo = Character.digit(uri.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) {
                    throw new GLTF2Exception(ctx + " invalid percent-encoding in URI: " + uri);
                }
                bytes.write((hi << 4) | lo);
                i += 2;
            } else if (ch < 0x80) {
                bytes.write(ch);
            } else {
                byte[] utf8 = String.valueOf(ch).getBytes(StandardCharsets.UTF_8);
                bytes.write(utf8, 0, utf8.length);
            }
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }

    /// Reads a little-endian 32-bit signed integer from {@code bytes} at {@code offset}.
    private static int readIntLE(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF)
                | ((bytes[offset + 1] & 0xFF) << 8)
                | ((bytes[offset + 2] & 0xFF) << 16)
                | ((bytes[offset + 3] & 0xFF) << 24);
    }
}
