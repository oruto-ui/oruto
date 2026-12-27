package org.glavo.oruto.media;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/// Immutable media location or byte snapshot.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface MediaSource {
    /// A resource with optional request headers.
    @NotNullByDefault
    record UriSource(URI uri, @Unmodifiable Map<String, String> headers) implements MediaSource {
        /// Copies all headers and rejects null entries.
        public UriSource {
            Objects.requireNonNull(uri);
            headers = Map.copyOf(headers);
        }
    }

    /// A local file, resolved by the backend when opened.
    @NotNullByDefault
    record FileSource(Path path) implements MediaSource {
        /// Requires a path without accessing the file system.
        public FileSource { Objects.requireNonNull(path); }
    }

    /// Encoded media with an optional MIME type hint.
    @NotNullByDefault
    record BytesSource(byte @Unmodifiable [] data, @Nullable String mimeType) implements MediaSource {
        /// Takes a private snapshot of the encoded bytes.
        public BytesSource { data = data.clone(); }

        /// Returns an independent copy of the payload.
        @Override public byte @Unmodifiable [] data() { return data.clone(); }

        /// Payload size without copying.
        public int length() { return data.length; }
    }

    /// Opens a URI without additional request headers.
    static UriSource of(URI uri) { return of(uri, Map.of()); }

    /// Opens a URI with a snapshot of the request headers.
    static UriSource of(URI uri, Map<String, String> headers) { return new UriSource(uri, headers); }

    /// Refers to a local file.
    static FileSource of(Path path) { return new FileSource(path); }

    /// Copies an encoded in-memory source.
    static BytesSource ofBytes(byte[] data, @Nullable String mimeType) { return new BytesSource(data, mimeType); }
}
