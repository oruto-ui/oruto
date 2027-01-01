package org.glavo.oruto.platform.web.internal.net;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.glavo.oruto.platform.web.internal.net.WebServer.error;
import static org.glavo.oruto.platform.web.internal.net.WebServer.send;

/// Owns media snapshots and serves byte ranges after the server authenticates the request.
@NotNullByDefault
final class WebMediaHandler implements AutoCloseable {
    /// Authenticated, short-lived media resources.
    private final Map<String, Media> media = new ConcurrentHashMap<>();
    /// Guarded by the same monitor as publication.
    private boolean closed;

    /// Publishes an independent payload until the video slot changes source.
    String publishMediaBytes(byte[] data, String mimeType) {
        return publishMedia(new Media(data.clone(), null, data.length, mimeType));
    }

    /// Pins the opened file so path replacement cannot change a published resource.
    String publishMediaFile(Path file, String mimeType) {
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new IllegalArgumentException("Unreadable media file");
        }
        try {
            var channel = FileChannel.open(file);
            try {
                return publishMedia(new Media(null, channel, channel.size(), mimeType));
            } catch (IOException | RuntimeException failure) {
                channel.close();
                throw failure;
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /// Publishes a unique session-local address.
    private synchronized String publishMedia(Media resource) {
        String route = "/media/" + UUID.randomUUID();
        if (closed) throw new IllegalStateException("Web server closed");
        media.put(route, resource);
        return route;
    }

    /// Revokes all routes and prevents new publications after shutdown.
    @Override
    public synchronized void close() {
        closed = true;
        media.values().forEach(Media::close);
        media.clear();
    }

    /// Revokes the route and releases any pinned file.
    void removeMedia(String route) {
        @Nullable var resource = media.remove(route);
        if (resource != null) resource.close();
    }

    /// A memory snapshot or an open file shared by independent range readers.
    @NotNullByDefault
    private record Media(byte @Nullable @Unmodifiable [] bytes, @Nullable FileChannel file,
                         long length, String mimeType) implements AutoCloseable {
        /// Restricts MIME hints to printable header values.
        Media {
            if (!mimeType.matches("[ -~]+")) throw new IllegalArgumentException("Invalid media type");
        }

        /// Streams exactly the requested slice with bounded working storage.
        void write(ByteTransport peer, long start, long count) throws IOException {
            if (bytes != null) {
                peer.write(bytes, (int) start, (int) count);
                return;
            }
            var buffer = ByteBuffer.allocate((int) Math.min(count, 65536));
            while (count > 0) {
                buffer.clear().limit((int) Math.min(count, buffer.capacity()));
                int n = Objects.requireNonNull(file).read(buffer, start);
                if (n < 0) throw new EOFException("Media file truncated");
                peer.write(buffer.array(), 0, n);
                start += n;
                count -= n;
            }
        }

        /// Releases the file even when a reader is still connected.
        @Override public void close() {
            if (file != null) {
                try {
                    file.close();
                } catch (IOException ignored) {
                    // The route is already revoked.
                }
            }
        }
    }

    /// Resolves a single inclusive byte range, including open ends and suffixes.
    @NotNullByDefault
    private record Range(long start, long end) {
        /// Returns null for malformed, multiple or unsatisfiable ranges.
        static @Nullable Range parse(String header, long length) {
            if (length == 0 || !header.matches("(?i)bytes=[0-9]*-[0-9]*")) return null;
            int dash = header.indexOf('-');
            try {
                if (dash == 6) {
                    long suffix = Long.parseLong(header.substring(dash + 1));
                    return suffix == 0 ? null : new Range(Math.max(0, length - suffix), length - 1);
                }
                long start = Long.parseLong(header.substring(6, dash));
                long end = dash == header.length() - 1 ? length - 1
                        : Math.min(length - 1, Long.parseLong(header.substring(dash + 1)));
                return start <= end ? new Range(start, end) : null;
            } catch (NumberFormatException invalid) {
                return null;
            }
        }
    }

    /// Serves full or partial media with identical GET and HEAD headers.
    void serveMedia(ByteTransport peer, String route, boolean head, Map<String, String> headers)
            throws IOException {
        @Nullable var resource = media.get(route);
        if (resource == null) { error(peer, "404 Not Found"); return; }
        long total = resource.length();
        @Nullable String header = headers.get("range");
        @Nullable var range = header == null ? new Range(0, total - 1) : Range.parse(header, total);
        long count = range == null ? 0 : range.end - range.start + 1;
        String status = range == null ? "416 Range Not Satisfiable" : header == null ? "200 OK" : "206 Partial Content";
        String contentRange = header == null ? "" : "Content-Range: bytes "
                + (range == null ? "*" : range.start + "-" + range.end) + "/" + total + "\r\n";
        send(peer, "HTTP/1.1 " + status + "\r\nContent-Type: " + resource.mimeType()
                + "\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n"
                + "Content-Security-Policy: sandbox; default-src 'none'\r\n" + contentRange
                + "Content-Length: " + count + "\r\nConnection: close\r\n\r\n");
        if (!head && range != null && count > 0) resource.write(peer, range.start, count);
    }
}
