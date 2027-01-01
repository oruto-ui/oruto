package org.glavo.oruto.platform.web.internal.net;

import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.platform.web.WebMirrorRole;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static java.nio.charset.StandardCharsets.*;

/// One HTTP request per connection, optionally upgraded to a full-duplex WebSocket.
@NotNullByDefault
public final class WebServer implements AutoCloseable {
    /// Credentials and limits.
    private final WebServerConfig config;
    /// Listener owned by this endpoint.
    private final TransportListener listener;
    /// Browser URL without credentials.
    private final @Nullable URI baseUri;
    /// Unix socket path in local-only mode.
    private final @Nullable Path path;
    /// Platform event adapters.
    private final Consumer<Connection> opened, closed;
    /// Delivers complete text frames.
    private final BiConsumer<Connection, String> message;
    /// One blocking task per accept, read or write loop.
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    /// On Windows a large first batch can leave a virtual writer parked in the socket poller.
    /// Only upgraded peers need a platform writer. Reads and HTTP handling remain virtual.
    private final ExecutorService writers = System.getProperty("os.name", "").startsWith("Windows")
            ? Executors.newThreadPerTaskExecutor(Thread.ofPlatform().daemon().name("Oruto-WebSocket-", 0).factory())
            : workers;
    /// Maximum concurrent connections including pending HTTP handshakes.
    private static final int MAX_CONNECTIONS = 256;
    /// Includes connections still reading HTTP headers.
    private final Set<ByteTransport> peers = ConcurrentHashMap.newKeySet();
    /// Inline documents with independent sandbox policies, keyed by navigation.
    private final Map<String, String> frameDocuments = new ConcurrentHashMap<>();
    /// Media routes are revoked as a group at shutdown.
    private final WebMediaHandler media = new WebMediaHandler();
    /// Bounds concurrent connections to guard against slow-client resource exhaustion.
    private final Semaphore permits;
    /// Prevents acceptance during teardown.
    private volatile boolean stopping;

    /// Listener-scoped session and mirror policy.
    private final WebAuth auth;
    /// Shared public shell assets.
    private final WebPWAAssets assets;

    /// Copies the icon before publishing it to HTTP readers.
    public void setFavicon(byte[] ico) {
        assets.setFavicon(ico);
    }

    /// Publishes a document until the slot navigates or closes.
    public String publishFrame(String html) {
        String route = "/frames/" + UUID.randomUUID();
        frameDocuments.put(route, html);
        return route;
    }

    /// Revokes a replaced or detached frame.
    public void removeFrame(String route) { frameDocuments.remove(route); }

    /// Publishes an independent payload until the video slot changes source.
    public String publishMediaBytes(byte[] data, String mimeType) {
        return media.publishMediaBytes(data, mimeType);
    }

    /// Pins the opened file so path replacement cannot change a published resource.
    public String publishMediaFile(Path file, String mimeType) {
        return media.publishMediaFile(file, mimeType);
    }

    /// Revokes the route and releases any pinned file.
    public void removeMedia(String route) {
        media.removeMedia(route);
    }

    /// Binds before returning so callers can discover the actual endpoint.
    public WebServer(WebServerConfig config, Consumer<Connection> opened,
                     BiConsumer<Connection, String> message, Consumer<Connection> closed) {
        this(config, opened, message, closed, null);
    }

    /// Optional mirror policy is fixed for the lifetime of the listener.
    public WebServer(WebServerConfig config, Consumer<Connection> opened,
                     BiConsumer<Connection, String> message, Consumer<Connection> closed,
                     @Nullable WebMirrorConfig mirror) {
        auth = new WebAuth(this, config, mirror);
        this.config = config;
        this.opened = opened;
        this.message = message;
        this.closed = closed;
        // Keep room for HTTP resource requests and a graceful WebSocket capacity response.
        permits = new Semaphore(config.isolatedSessions()
                ? (int) Math.min(Integer.MAX_VALUE, (long) MAX_CONNECTIONS + config.maxConcurrentSessions())
                : MAX_CONNECTIONS);
        assets = new WebPWAAssets(config.pwa());
        try {
            var bound = new ChannelTransportListener(config.listenAddress());
            listener = bound;
            switch (bound.address()) {
                case InetSocketAddress tcp -> {
                    String host = tcp.getAddress().getHostAddress();
                    if (host.contains(":")) host = "[" + host + "]";
                    baseUri = URI.create("http://" + host + ":" + tcp.getPort() + "/");
                    path = null;
                }
                case UnixDomainSocketAddress unix -> {
                    baseUri = null;
                    path = unix.getPath();
                }
                default -> throw new IOException("Unsupported address");
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /// Current TCP origin or null for Unix sockets.
    public @Nullable URI baseURI() { return baseUri; }

    /// Assigned port, or minus one for Unix sockets.
    public int port() { return baseUri == null ? -1 : baseUri.getPort(); }

    /// Bound socket name, if any.
    public @Nullable Path unixSocketPath() { return path; }

    /// Begins accepting peers without occupying the UI thread.
    public void start() {
        workers.execute(() -> {
            try {
                while (!stopping) {
                    var peer = listener.accept();
                    if (!permits.tryAcquire()) {
                        try { peer.close(); } catch (IOException ignored) { /* Shed excess connection. */ }
                        continue;
                    }
                    synchronized (peers) {
                        if (stopping) {
                            permits.release();
                            peer.close();
                            return;
                        }
                        peers.add(peer);
                        workers.execute(() -> serve(peer));
                    }
                }
            } catch (IOException ex) {
                if (!stopping) throw new UncheckedIOException(ex);
            }
        });
    }

    /// Terminates open streams before joining virtual threads.
    @Override public void close() {
        synchronized (peers) {
            if (stopping) return;
            stopping = true;
            frameDocuments.clear();
            media.close();
        }
        try {
            listener.close();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        } finally {
            for (var peer : peers) {
                try { peer.close(); } catch (IOException ignored) { /* Already disconnected. */ }
            }
            workers.close();
            if (writers != workers) writers.close();
        }
    }

    /// Adapts transport reads without acquiring the writer's lock.
    @NotNullByDefault
    private static final class Reader extends InputStream {
        /// Live read endpoint.
        private final ByteTransport peer;

        /// Leaves closing the endpoint to the connection handler.
        Reader(ByteTransport peer) { this.peer = peer; }

        /// Reads one unsigned byte.
        @Override public int read() throws IOException {
            var one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
        }

        /// Fills the buffer without serializing outbound writes.
        @Override public int read(byte[] dst, int off, int len) throws IOException {
            return peer.read(dst, off, len);
        }
    }

    /// Retains bytes following the header terminator for pipelined WebSocket frames.
    private void serve(ByteTransport peer) {
        try (peer) {
            var in = new DataInputStream(new BufferedInputStream(new Reader(peer)));
            var header = new ByteArrayOutputStream();
            int suffix = 0;
            do {
                if (header.size() >= config.maxHttpHeaderBytes()) {
                    error(peer, "431 Request Header Fields Too Large");
                    return;
                }
                int b = in.readUnsignedByte();
                header.write(b);
                suffix = (suffix << 8) | b;
            } while (suffix != 0x0d0a0d0a);
            route(peer, in, header.toString(ISO_8859_1).split("\r\n"));
        } catch (IOException ignored) {
            // EOF and peer resets end only this connection.
        } finally {
            peers.remove(peer);
            permits.release();
        }
    }

    /// Enforces unambiguous header fields and exact origin-form paths.
    private void route(ByteTransport peer, DataInputStream in, String[] lines) throws IOException {
        if (lines.length == 0) { error(peer, "400 Bad Request"); return; }
        var request = lines[0].split(" ", -1);
        if (request.length != 3 || !request[2].equals("HTTP/1.1") || !request[1].startsWith("/")) {
            error(peer, "400 Bad Request");
            return;
        }
        if (!request[0].equals("GET") && !(request[0].equals("HEAD") && request[1].startsWith("/media/"))) { error(peer, "405 Method Not Allowed"); return; }
        var headers = new HashMap<String, String>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            int p = line.indexOf(':');
            if (p <= 0 || line.indexOf('\r') >= 0 || line.indexOf('\n') >= 0
                    || !line.substring(0, p).matches("[a-zA-Z0-9!#$%&'*+.^_|~\\x60-]+")
                    || headers.put(line.substring(0, p).toLowerCase(Locale.ROOT), line.substring(p + 1).trim()) != null) {
                error(peer, "400 Bad Request");
                return;
            }
        }
        if (headers.getOrDefault("host", "").isBlank()) { error(peer, "400 Bad Request"); return; }
        int mark = request[1].indexOf('?');
        String route = mark < 0 ? request[1] : request[1].substring(0, mark);
        String query = mark < 0 ? "" : request[1].substring(mark + 1);
        if (route.equals("/ws")) {
            String key = headers.getOrDefault("sec-websocket-key", "");
            if (!"websocket".equalsIgnoreCase(headers.get("upgrade"))
                    || !containsUpgrade(headers.getOrDefault("connection", ""))
                    || !"13".equals(headers.get("sec-websocket-version")) || !validKey(key)) {
                error(peer, "400 Bad Request");
                return;
            }
            if (!auth.allowed(headers.get("host"), headers.getOrDefault("origin", ""))) {
                error(peer, "403 Forbidden");
                return;
            }
            @Nullable WebMirrorRole role = auth.authenticate(query, headers);
            if (role == null) { error(peer, "401 Unauthorized"); return; }
            send(peer, "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + acceptKey(key) + "\r\n\r\n");
            var connection = new WebSocketPeer(peer, config.maxWebSocketPayloadBytes(), role);
            writers.execute(connection::writeLoop);
            try {
                opened.accept(connection);
                connection.readLoop(in, message);
            } finally {
                connection.close();
                closed.accept(connection);
            }
            return;
        }
        if (route.startsWith("/media/") && !auth.mirroring()) {
            if (!auth.sessionAuthenticated("", headers)) { error(peer, "401 Unauthorized"); return; }
            media.serveMedia(peer, route, request[0].equals("HEAD"), headers);
            return;
        }
        if (route.startsWith("/frames/") && !auth.mirroring()) {
            if (!auth.sessionAuthenticated("", headers)) { error(peer, "401 Unauthorized"); return; }
            @Nullable var html = frameDocuments.get(route);
            if (html == null) { error(peer, "404 Not Found"); return; }
            // Keep an opaque origin even outside the iframe, without relaxing the shell's policy.
            var body = html.getBytes(UTF_8);
            send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + body.length + "\r\nContent-Type: text/html; charset=utf-8\r\n"
                    + "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n"
                    + "Content-Security-Policy: sandbox allow-scripts; frame-ancestors 'self'; default-src 'none'; "
                    + "script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; form-action 'none'\r\n"
                    + "Connection: close\r\n\r\n");
            peer.write(body, 0, body.length);
            return;
        }
        if (assets.serve(peer, route)) return;
        @Nullable WebMirrorRole role = null;
        String cookie = "";
        String type;
        switch (route) {
            case "/", "/index.html" -> {
                role = auth.authenticate(query, headers);
                if (role == null) { error(peer, "401 Unauthorized"); return; }
                cookie = auth.sessionCookie(role);
                route = "/index.html";
                type = "text/html";
            }
            case "/app.js", "/video.js", "/raster.js", "/webgpu.js", "/webgl2.js", "/mirror.js" -> type = "text/javascript";
            case "/style.css" -> type = "text/css";
            default -> { error(peer, "404 Not Found"); return; }
        }
        try (var resource = WebServer.class.getResourceAsStream("/org/glavo/oruto/platform/web/client" + route)) {
            if (resource == null) { error(peer, "404 Not Found"); return; }
            var body = resource.readAllBytes();
            if (route.equals("/index.html")) {
                body = assets.decorateIndex(body, auth.mirroring() ? role : null);
            }
            send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + body.length + "\r\nContent-Type: " + type
                    + "; charset=utf-8\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n"
                    + "Referrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; "
                    + "script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' blob:; "
                    + "media-src 'self' blob: data: https: http:; "
                    + "manifest-src 'self'; worker-src 'self'; frame-src https: http: 'self'; "
                    + "frame-ancestors 'none'; base-uri 'none'; form-action 'none'\r\n" + cookie + "Connection: close\r\n\r\n");
            peer.write(body, 0, body.length);
        }
    }

    /// Accepts an exact Upgrade token among connection options.
    private static boolean containsUpgrade(String value) {
        for (String token : value.split(",")) if (token.trim().equalsIgnoreCase("upgrade")) return true;
        return false;
    }

    /// RFC 6455 requires a 16-byte nonce.
    private static boolean validKey(String key) {
        try { return Base64.getDecoder().decode(key).length == 16; }
        catch (IllegalArgumentException malformed) { return false; }
    }

    /// Computes the mandatory RFC 6455 handshake response.
    private static String acceptKey(String key) {
        try {
            var bytes = (key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(US_ASCII);
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new AssertionError(missing);
        }
    }

    /// Finishes an unsuccessful request without retaining sensitive response state.
    static void error(ByteTransport peer, String status) throws IOException {
        send(peer, "HTTP/1.1 " + status + "\r\nContent-Length: 0\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n");
    }

    /// Sends complete ASCII response headers.
    static void send(ByteTransport peer, String message) throws IOException {
        byte[] bytes = message.getBytes(US_ASCII);
        peer.write(bytes, 0, bytes.length);
    }
}
