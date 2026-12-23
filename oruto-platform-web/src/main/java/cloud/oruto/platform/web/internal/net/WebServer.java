package cloud.oruto.platform.web.internal.net;

import cloud.oruto.platform.web.WebServerConfig;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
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
    /// Includes connections still reading HTTP headers.
    private final Set<ByteTransport> peers = ConcurrentHashMap.newKeySet();
    /// Prevents acceptance during teardown.
    private volatile boolean stopping;

    /// Binds before returning so callers can discover the actual endpoint.
    public WebServer(WebServerConfig config, Consumer<Connection> opened,
                     BiConsumer<Connection, String> message, Consumer<Connection> closed) {
        this.config = config;
        this.opened = opened;
        this.message = message;
        this.closed = closed;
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
    public @Nullable URI baseUri() { return baseUri; }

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
                    synchronized (peers) {
                        if (stopping) {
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
        if (!request[0].equals("GET")) { error(peer, "405 Method Not Allowed"); return; }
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
            if (!allowed(headers.get("host"), headers.getOrDefault("origin", ""))) {
                error(peer, "403 Forbidden");
                return;
            }
            if (!authenticated(query, headers)) { error(peer, "401 Unauthorized"); return; }
            send(peer, "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + acceptKey(key) + "\r\n\r\n");
            var connection = new WebSocketPeer(peer, config.maxWebSocketPayloadBytes());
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
        String cookie = "";
        String type;
        switch (route) {
            case "/", "/index.html" -> {
                if (!authenticated(query, headers)) { error(peer, "401 Unauthorized"); return; }
                if (config.requireAuthToken()) {
                    cookie = "Set-Cookie: oruto_session=" + config.authToken() + "; HttpOnly; SameSite=Strict; Path=/\r\n";
                }
                route = "/index.html";
                type = "text/html";
            }
            case "/app.js", "/webgpu.js" -> type = "text/javascript";
            case "/style.css" -> type = "text/css";
            default -> { error(peer, "404 Not Found"); return; }
        }
        try (var resource = WebServer.class.getResourceAsStream("/cloud/oruto/platform/web/client" + route)) {
            if (resource == null) { error(peer, "404 Not Found"); return; }
            var body = resource.readAllBytes();
            send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + body.length + "\r\nContent-Type: " + type
                    + "; charset=utf-8\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n"
                    + "Referrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; "
                    + "script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' blob:; "
                    + "frame-ancestors 'none'; base-uri 'none'; form-action 'none'\r\n" + cookie + "Connection: close\r\n\r\n");
            peer.write(body, 0, body.length);
        }
    }

    /// Accepts an exact Upgrade token among connection options.
    private static boolean containsUpgrade(String value) {
        for (String token : value.split(",")) if (token.trim().equalsIgnoreCase("upgrade")) return true;
        return false;
    }

    /// Only HTTP(S) origins on the listener or an explicit allowlist are trusted.
    private boolean allowed(String host, String origin) {
        if (!origin.startsWith("http://") && !origin.startsWith("https://")) return false;
        if (config.allowedOrigins().contains(origin)) return true;
        if (baseUri == null) return config.allowedOrigins().isEmpty()
                && (origin.equals("http://" + host) || origin.equals("https://" + host));
        if (origin.equals("http://" + baseUri.getRawAuthority())) return true;
        return config.listenAddress() instanceof cloud.oruto.platform.web.WebListenAddress.Tcp tcp
                && tcp.bindAddress().isLoopbackAddress()
                && (origin.equals("http://localhost:" + port()) || origin.equals("http://127.0.0.1:" + port()));
    }

    /// Query and cookie credentials are compared without prefix-dependent timing.
    private boolean authenticated(String query, Map<String, String> headers) {
        if (!config.requireAuthToken()) return true;
        byte[] expected = Objects.requireNonNull(config.authToken()).getBytes(UTF_8);
        for (String param : query.split("&")) {
            if (param.startsWith("token=") && MessageDigest.isEqual(expected, param.substring(6).getBytes(UTF_8))) {
                return true;
            }
        }
        String prefix = "oruto_session=";
        for (String cookie : headers.getOrDefault("cookie", "").split(";")) {
            cookie = cookie.trim();
            if (cookie.startsWith(prefix)
                    && MessageDigest.isEqual(expected, cookie.substring(prefix.length()).getBytes(UTF_8))) return true;
        }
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
    private static void error(ByteTransport peer, String status) throws IOException {
        send(peer, "HTTP/1.1 " + status + "\r\nContent-Length: 0\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n");
    }

    /// Sends complete ASCII response headers.
    private static void send(ByteTransport peer, String message) throws IOException {
        byte[] bytes = message.getBytes(US_ASCII);
        peer.write(bytes, 0, bytes.length);
    }
}
