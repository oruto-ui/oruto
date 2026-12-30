package org.glavo.oruto.platform.web.internal.net;

import org.glavo.oruto.platform.web.WebMirrorRole;
import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.platform.web.WebPWAConfig;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.nio.charset.StandardCharsets.*;

/// One HTTP request per connection, optionally upgraded to a full-duplex WebSocket.
@NotNullByDefault
public final class WebServer implements AutoCloseable {
    /// Optional public ICO asset shared by the browser shell and its tabs.
    private volatile byte @Nullable @Unmodifiable [] favicon;

    /// Copies the icon before publishing it to HTTP readers.
    public void setFavicon(byte[] ico) {
        if (ico.length == 0) throw new IllegalArgumentException("Empty favicon");
        favicon = ico.clone();
    }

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
    /// Authenticated, short-lived media resources.
    private final Map<String, Media> media = new ConcurrentHashMap<>();
    /// Bounds concurrent connections to guard against slow-client resource exhaustion.
    private final Semaphore permits;
    /// Prevents acceptance during teardown.
    private volatile boolean stopping;

    /// Additional role policy for native mirroring.
    private final @Nullable WebMirrorConfig mirror;
    /// Separate from navigation tokens, unique to this server lifetime.
    private final @Nullable String observerSession, controllerSession;
    /// Pre-serialized Web App Manifest payload, or null when PWA support is disabled.
    private final byte @Nullable @Unmodifiable [] manifestJson;
    /// Precomputed public PNG icons keyed by request path.
    private final @Unmodifiable Map<String, byte @Unmodifiable []> pwaIcons;
    /// Whether `/sw.js` is served for the installable shell.
    private final boolean pwaServiceWorkerEnabled;
    /// Pre-escaped metadata tags injected into `/index.html` when PWA support is enabled.
    private final @Nullable String pwaHeadTags;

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
        return publishMedia(new Media(data.clone(), null, data.length, mimeType));
    }

    /// Pins the opened file so path replacement cannot change a published resource.
    public String publishMediaFile(Path file, String mimeType) {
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
    private String publishMedia(Media resource) {
        String route = "/media/" + UUID.randomUUID();
        synchronized (peers) {
            if (stopping) throw new IllegalStateException("Web server closed");
            media.put(route, resource);
        }
        return route;
    }

    /// Revokes the route and releases any pinned file.
    public void removeMedia(String route) {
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
    private void serveMedia(ByteTransport peer, String route, boolean head, Map<String, String> headers)
            throws IOException {
        if (!authenticated("", headers)) { error(peer, "401 Unauthorized"); return; }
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

    /// Creates a session credential independent of other listeners on the same host.
    private static String sessionSecret() {
        byte[] bytes = new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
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
        this.mirror = mirror;
        observerSession = mirror == null ? null : sessionSecret();
        controllerSession = mirror == null || !mirror.allowInteractive() ? null : sessionSecret();
        this.config = config;
        this.opened = opened;
        this.message = message;
        this.closed = closed;
        // Keep room for HTTP resource requests and a graceful WebSocket capacity response.
        permits = new Semaphore(config.isolatedSessions()
                ? (int) Math.min(Integer.MAX_VALUE, (long) MAX_CONNECTIONS + config.maxConcurrentSessions())
                : MAX_CONNECTIONS);
        @Nullable WebPWAConfig pwa = config.pwa();
        if (pwa == null) {
            manifestJson = null;
            pwaIcons = Map.of();
            pwaServiceWorkerEnabled = false;
            pwaHeadTags = null;
        } else {
            var iconMap = new LinkedHashMap<String, byte @Unmodifiable []>();
            var manifestIcons = new ArrayList<Map<String, String>>(pwa.icons().size());
            for (var icon : pwa.icons()) {
                String iconPath = (icon.maskable() ? "/pwa-icon-maskable-" : "/pwa-icon-") + icon.size() + ".png";
                iconMap.put(iconPath, icon.pngBytes());
                var entry = new LinkedHashMap<String, String>();
                entry.put("src", iconPath);
                entry.put("sizes", icon.size() + "x" + icon.size());
                entry.put("type", "image/png");
                entry.put("purpose", icon.maskable() ? "maskable" : "any");
                manifestIcons.add(entry);
            }
            pwaIcons = Collections.unmodifiableMap(iconMap);
            var manifest = new LinkedHashMap<String, Object>();
            manifest.put("id", "/");
            manifest.put("name", pwa.name());
            manifest.put("short_name", pwa.shortName());
            if (pwa.description() != null) manifest.put("description", pwa.description());
            manifest.put("start_url", "/");
            manifest.put("scope", "/");
            manifest.put("display", pwa.display());
            manifest.put("theme_color", pwa.themeColor());
            manifest.put("background_color", pwa.backgroundColor());
            manifest.put("icons", manifestIcons);
            manifestJson = JSONCodec.stringify(manifest).getBytes(UTF_8);
            pwaServiceWorkerEnabled = pwa.serviceWorkerEnabled();
            var head = new StringBuilder();
            head.append("<link rel='manifest' href='/manifest.webmanifest'>");
            head.append("<meta name='theme-color' content='").append(escapeHTMLAttr(pwa.themeColor())).append("'>");
            if (pwaIcons.containsKey("/pwa-icon-180.png")) {
                head.append("<link rel='apple-touch-icon' href='/pwa-icon-180.png'>");
            } else if (pwaIcons.containsKey("/pwa-icon-192.png")) {
                head.append("<link rel='apple-touch-icon' href='/pwa-icon-192.png'>");
            }
            pwaHeadTags = head.toString();
        }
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
            media.values().forEach(Media::close);
            media.clear();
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
        @Nullable WebMirrorRole role = mirror == null ? WebMirrorRole.INTERACTIVE : authenticateMirror(query, headers);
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
            if (role == null || mirror == null && !authenticated(query, headers)) { error(peer, "401 Unauthorized"); return; }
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
        if (route.startsWith("/media/") && mirror == null) {
            serveMedia(peer, route, request[0].equals("HEAD"), headers);
            return;
        }
        if (route.startsWith("/frames/") && mirror == null) {
            if (!authenticated("", headers)) { error(peer, "401 Unauthorized"); return; }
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
        if (route.equals("/favicon.ico")) {
            byte @Nullable @Unmodifiable [] icon = favicon;
            if (icon == null) { error(peer, "404 Not Found"); return; }
            send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + icon.length + "\r\nContent-Type: image/x-icon\r\n"
                    + "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n");
            peer.write(icon, 0, icon.length);
            return;
        }
        if (route.equals("/manifest.webmanifest")) {
            if (manifestJson == null) { error(peer, "404 Not Found"); return; }
            send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + manifestJson.length
                    + "\r\nContent-Type: application/manifest+json; charset=utf-8\r\n"
                    + "Cache-Control: no-cache\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n");
            peer.write(manifestJson, 0, manifestJson.length);
            return;
        }
        if (route.startsWith("/pwa-icon-") && route.endsWith(".png")) {
            byte @Nullable @Unmodifiable [] icon = pwaIcons.get(route);
            if (icon == null) { error(peer, "404 Not Found"); return; }
            send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + icon.length + "\r\nContent-Type: image/png\r\n"
                    + "Cache-Control: no-cache\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n");
            peer.write(icon, 0, icon.length);
            return;
        }
        if (route.equals("/sw.js")) {
            if (!pwaServiceWorkerEnabled) { error(peer, "404 Not Found"); return; }
            try (var resource = WebServer.class.getResourceAsStream("/org/glavo/oruto/platform/web/client/sw.js")) {
                if (resource == null) { error(peer, "404 Not Found"); return; }
                var body = resource.readAllBytes();
                send(peer, "HTTP/1.1 200 OK\r\nContent-Length: " + body.length
                        + "\r\nContent-Type: text/javascript; charset=utf-8\r\n"
                        + "Cache-Control: no-cache\r\nService-Worker-Allowed: /\r\n"
                        + "X-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n");
                peer.write(body, 0, body.length);
            }
            return;
        }
        String cookie = "";
        String type;
        switch (route) {
            case "/", "/index.html" -> {
                if (role == null || mirror == null && !authenticated(query, headers)) { error(peer, "401 Unauthorized"); return; }
                if (mirror != null) {
                    boolean control = role == WebMirrorRole.INTERACTIVE;
                    cookie = "Set-Cookie: " + cookiePrefix(control) + (control ? controllerSession : observerSession)
                            + "; HttpOnly; SameSite=Strict; Path=/\r\n";
                } else if (config.requireAuthToken()) {
                    cookie = "Set-Cookie: oruto_session=" + config.authToken() + "; HttpOnly; SameSite=Strict; Path=/\r\n";
                }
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
            if (route.equals("/index.html") && (mirror != null || favicon != null || pwaHeadTags != null)) {
                String page = new String(body, UTF_8);
                if (mirror != null) {
                    String mode = role == WebMirrorRole.INTERACTIVE ? "control" : "observe";
                    page = page.replace("<body>", "<body data-role='" + mode + "'>");
                }
                var head = new StringBuilder();
                if (favicon != null) head.append("<link rel='icon' type='image/x-icon' href='/favicon.ico'>");
                if (pwaHeadTags != null) head.append(pwaHeadTags);
                if (!head.isEmpty()) page = page.replace("</head>", head + "</head>");
                body = page.getBytes(UTF_8);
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

    /// Escapes HTML attribute characters in injected head metadata.
    private static String escapeHTMLAttr(String value) {
        var out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '\'' -> out.append("&#39;");
                case '"' -> out.append("&quot;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                default -> out.append(c);
            }
        }
        return out.toString();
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
                && (origin.equalsIgnoreCase("http://" + host) || origin.equalsIgnoreCase("https://" + host));
        if (origin.equalsIgnoreCase("http://" + baseUri.getRawAuthority())) return true;
        if (config.listenAddress() instanceof org.glavo.oruto.platform.web.WebListenAddress.Tcp tcp) {
            if (tcp.bindAddress().isLoopbackAddress()) {
                return origin.equalsIgnoreCase("http://localhost:" + port())
                        || origin.equalsIgnoreCase("http://127.0.0.1:" + port())
                        || origin.equalsIgnoreCase("http://[::1]:" + port());
            }
            if (tcp.bindAddress().isAnyLocalAddress()) {
                return config.allowedOrigins().isEmpty()
                        && (origin.equalsIgnoreCase("http://" + host) || origin.equalsIgnoreCase("https://" + host));
            }
        }
        return false;
    }

    /// Cookies are shared across TCP ports by the browser.
    private String cookiePrefix(boolean control) {
        return "oruto_" + (control ? "control_" : "observe_") + Math.max(0, port()) + "=";
    }

    /// Explicit credentials take precedence over cookies from other tabs.
    private @Nullable WebMirrorRole authenticateMirror(String query, Map<String, String> headers) {
        var settings = Objects.requireNonNull(mirror);
        byte[] observe = settings.observeToken().getBytes(UTF_8);
        byte[] control = Objects.requireNonNullElse(settings.controlToken(), "").getBytes(UTF_8);
        boolean read = false, write = false;
        for (String part : query.split("&")) {
            if (part.startsWith("token=")) {
                byte[] token = part.substring(6).getBytes(UTF_8);
                boolean viewer = MessageDigest.isEqual(observe, token);
                boolean operator = MessageDigest.isEqual(control, token);
                if (viewer) return WebMirrorRole.OBSERVE_ONLY;
                return operator && settings.allowInteractive() ? WebMirrorRole.INTERACTIVE : null;
            }
        }
        String observer = cookiePrefix(false), controller = cookiePrefix(true);
        for (String pair : headers.getOrDefault("cookie", "").split(";")) {
            String cookie = pair.trim();
            if (cookie.startsWith(observer))
                read |= MessageDigest.isEqual(Objects.requireNonNull(observerSession).getBytes(UTF_8),
                        cookie.substring(observer.length()).getBytes(UTF_8));
            if (controllerSession != null && cookie.startsWith(controller))
                write |= MessageDigest.isEqual(controllerSession.getBytes(UTF_8),
                        cookie.substring(controller.length()).getBytes(UTF_8));
        }
        if (read && !hasQueryParam(query, "role=control")) return WebMirrorRole.OBSERVE_ONLY;
        return write && settings.allowInteractive() && !hasQueryParam(query, "role=observe") ? WebMirrorRole.INTERACTIVE : null;
    }

    /// Matches an exact key=value token in a raw query string.
    private static boolean hasQueryParam(String query, String expected) {
        for (String part : query.split("&")) {
            if (part.equals(expected)) return true;
        }
        return false;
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
