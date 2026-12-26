package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.platform.web.*;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises authorization at both HTTP and WebSocket boundaries.
@NotNullByDefault
@Timeout(20)
final class WebServerSecurityTest {
    /// Startup secret, session cookie and static resources.
    @Test void page() throws Exception {
        try (var host = new WebPlatformHost(); var client = HttpClient.newHttpClient()) {
            var uri = Objects.requireNonNull(host.baseUri());
            assertEquals("127.0.0.1", uri.getHost());
            assertEquals(32, Base64.getUrlDecoder().decode(host.authToken()).length);
            var body = HttpResponse.BodyHandlers.ofString();
            for (var path : new String[]{"/", "/?token=wrong"}) {
                assertEquals(401, client.send(HttpRequest.newBuilder(uri.resolve(path)).build(), body).statusCode());
            }
            var ok = client.send(HttpRequest.newBuilder(host.authenticatedUri()).build(), body);
            assertEquals(200, ok.statusCode());
            assertTrue(ok.body().contains("oruto-main"));
            var cookie = ok.headers().firstValue("Set-Cookie").orElseThrow();
            assertTrue(cookie.contains("HttpOnly; SameSite=Strict; Path=/"));
            assertTrue(ok.headers().firstValue("Content-Security-Policy").isPresent());
            assertEquals(200, client.send(HttpRequest.newBuilder(uri)
                    .header("Cookie", cookie.split(";")[0]).build(), body).statusCode());
            for (var path : new String[]{"/app.js", "/webgpu.js", "/style.css"}) {
                var asset = client.send(HttpRequest.newBuilder(uri.resolve(path)).build(), body);
                assertEquals(200, asset.statusCode());
                assertEquals((path.endsWith(".js") ? "text/javascript" : "text/css") + "; charset=utf-8",
                        asset.headers().firstValue("Content-Type").orElseThrow());
                assertEquals("nosniff", asset.headers().firstValue("X-Content-Type-Options").orElseThrow());
            }
            assertEquals(404, client.send(HttpRequest.newBuilder(uri.resolve("missing")).build(), body).statusCode());
            assertEquals(405, client.send(HttpRequest.newBuilder(uri).POST(HttpRequest.BodyPublishers.noBody())
                    .build(), body).statusCode());
        }
    }

    /// The public icon uses its own binary content type and is absent unless the host supplies one.
    @Test void favicon() throws Exception {
        try (var host = new WebPlatformHost(); var client = HttpClient.newHttpClient()) {
            var uri = Objects.requireNonNull(host.baseUri());
            var request = HttpRequest.newBuilder(uri.resolve("/favicon.ico")).build();
            var bytes = HttpResponse.BodyHandlers.ofByteArray();
            assertEquals(404, client.send(request, bytes).statusCode());
            byte[] icon = {0, 0, 1, 0, -1, -2};
            host.setFavicon(icon);
            icon[4] = 0;
            var response = client.send(request, bytes);
            assertEquals(200, response.statusCode());
            assertEquals("image/x-icon", response.headers().firstValue("Content-Type").orElseThrow());
            assertArrayEquals(new byte[]{0, 0, 1, 0, -1, -2}, response.body());
            var page = client.send(HttpRequest.newBuilder(host.authenticatedUri()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(page.body().contains("href='/favicon.ico'"));
        }
    }

    /// Requests an upgrade and disconnects immediately after checking the headers.
    private static String status(InetSocketAddress address, String origin, String cookie) throws IOException {
        try (var peer = new ProtocolPeer(address)) {
            return peer.upgrade("localhost:" + address.getPort(), origin, cookie);
        }
    }

    /// Rejects missing origins and bad credentials, even on loopback.
    @Test void handshake() throws Exception {
        try (var host = new WebPlatformHost()) {
            var address = new InetSocketAddress("127.0.0.1", host.port());
            String origin = "\r\nOrigin: http://localhost:" + host.port();
            String cookie = "\r\nCookie: oruto_session=" + host.authToken();
            assertTrue(status(address, "", cookie).startsWith("HTTP/1.1 403"));
            assertTrue(status(address, "\r\nOrigin: https://evil.example", cookie).startsWith("HTTP/1.1 403"));
            assertTrue(status(address, origin, "").startsWith("HTTP/1.1 401"));
            assertTrue(status(address, origin, cookie + "x").startsWith("HTTP/1.1 401"));
            try (var peer = new ProtocolPeer(address)) {
                var response = peer.upgrade("localhost:" + host.port(), origin, cookie);
                assertTrue(response.startsWith("HTTP/1.1 101"));
                assertTrue(response.contains("Sec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo="));
                peer.write(new byte[]{1, -127, 1, 2, 3, 4, '{' ^ 1, -119, -127, 1, 2, 3, 4, 43});
                assertArrayEquals(new byte[]{42}, peer.frame(10));
                peer.write(new byte[]{-128, -127, 1, 2, 3, 4, '}' ^ 1, -120, -126, 0, 0, 0, 0, 3, -24});
                assertEquals(1000, ByteBuffer.wrap(peer.frame(8)).getShort());
            }
        }
    }

    /// Protocol violations are reported as close statuses before disconnect.
    @Test void framingLimits() throws Exception {
        var config = WebServerConfig.builder().maxWebSocketPayloadBytes(4).build();
        try (var host = new WebPlatformHost(config)) {
            var address = new InetSocketAddress("127.0.0.1", host.port());
            for (var bytes : new byte[][]{{-127, 0}, {-127, -123}, {-127, -127, 0, 0, 0, 0, -1}}) {
                try (var peer = new ProtocolPeer(address)) {
                    assertTrue(peer.upgrade("localhost:" + host.port(), "\r\nOrigin: http://localhost:" + host.port(),
                            "\r\nCookie: oruto_session=" + host.authToken()).startsWith("HTTP/1.1 101"));
                    peer.write(bytes);
                    int expected = bytes.length > 2 ? 1007 : bytes[1] == 0 ? 1002 : 1009;
                    assertEquals(expected, ByteBuffer.wrap(peer.frame(8)).getShort());
                }
            }
        }
    }

    /// Accepts IPv6 loopback origins for TCP loopback listeners.
    @Test void ipv6LoopbackOriginAllowed() throws Exception {
        try (var host = new WebPlatformHost()) {
            var address = new InetSocketAddress("127.0.0.1", host.port());
            String origin = "\r\nOrigin: http://[::1]:" + host.port();
            String cookie = "\r\nCookie: oruto_session=" + host.authToken();
            assertTrue(status(address, origin, cookie).startsWith("HTTP/1.1 101"));
        }
    }

    /// Requests an upgrade with explicit Host, Origin, and Cookie headers.
    private static String status(InetSocketAddress address, String hostHeader, String origin, String cookie)
            throws IOException {
        try (var peer = new ProtocolPeer(address)) {
            return peer.upgrade(hostHeader, origin, cookie);
        }
    }

    /// Wildcard binds allow matching same-Host origins while still blocking missing or cross-site origins.
    @Test void wildcardBindAllowsSameHostOriginAndBlocksCrossOrigin() throws Exception {
        var config = WebServerConfig.builder()
                .listenAddress(new WebListenAddress.Tcp(InetAddress.ofLiteral("0.0.0.0"), 0))
                .build();
        try (var host = new WebPlatformHost(config)) {
            int port = host.port();
            var address = new InetSocketAddress("127.0.0.1", port);
            String cookie = "\r\nCookie: oruto_session=" + host.authToken();
            assertTrue(status(address, "127.0.0.1:" + port, "\r\nOrigin: http://127.0.0.1:" + port, cookie)
                    .startsWith("HTTP/1.1 101"));
            assertTrue(status(address, "192.168.1.50:" + port, "\r\nOrigin: http://192.168.1.50:" + port, cookie)
                    .startsWith("HTTP/1.1 101"));
            assertTrue(status(address, "demo.example.com", "\r\nOrigin: https://demo.example.com", cookie)
                    .startsWith("HTTP/1.1 101"));
            assertTrue(status(address, "192.168.1.50:" + port, "\r\nOrigin: https://evil.example", cookie)
                    .startsWith("HTTP/1.1 403"));
            assertTrue(status(address, "192.168.1.50:" + port, "", cookie)
                    .startsWith("HTTP/1.1 403"));
        }
    }

    /// Explicit allowlists remain strictly enforced even on wildcard listeners.
    @Test void wildcardBindRespectsExplicitAllowedOrigins() throws Exception {
        var config = WebServerConfig.builder()
                .listenAddress(new WebListenAddress.Tcp(InetAddress.ofLiteral("0.0.0.0"), 0))
                .allowedOrigins(Set.of("https://trusted.example"))
                .build();
        try (var host = new WebPlatformHost(config)) {
            int port = host.port();
            var address = new InetSocketAddress("127.0.0.1", port);
            String cookie = "\r\nCookie: oruto_session=" + host.authToken();
            assertTrue(status(address, "trusted.example", "\r\nOrigin: https://trusted.example", cookie)
                    .startsWith("HTTP/1.1 101"));
            assertTrue(status(address, "192.168.1.50:" + port, "\r\nOrigin: http://192.168.1.50:" + port, cookie)
                    .startsWith("HTTP/1.1 403"));
        }
    }

    /// Ping replies traverse the control lane, and excessive zero-byte continuations close with status 1009.
    @Test void pingRepliesAndEmptyContinuationFloodRejected() throws Exception {
        try (var host = new WebPlatformHost()) {
            var address = new InetSocketAddress("127.0.0.1", host.port());
            String origin = "\r\nOrigin: http://127.0.0.1:" + host.port();
            String cookie = "\r\nCookie: oruto_session=" + host.authToken();
            try (var peer = new ProtocolPeer(address)) {
                assertTrue(peer.upgrade("127.0.0.1:" + host.port(), origin, cookie).startsWith("HTTP/1.1 101"));
                // Masked Ping with payload "ok".
                peer.write(new byte[]{(byte) 0x89, (byte) 0x82, 0, 0, 0, 0, 'o', 'k'});
                assertArrayEquals(new byte[]{'o', 'k'}, peer.frame(10));
                // Send un-terminated text frame followed by 1025 zero-byte continuation frames.
                peer.write(new byte[]{0x01, (byte) 0x80, 0, 0, 0, 0});
                var batch = new byte[1025 * 6];
                for (int i = 0; i < 1025; i++) batch[i * 6 + 1] = (byte) 0x80;
                peer.write(batch);
                byte[] close = peer.frame(8);
                assertEquals(1009, ByteBuffer.wrap(close).getShort());
            }
        }
    }
}
