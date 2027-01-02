package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import java.io.UncheckedIOException;
import java.net.UnixDomainSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.FutureTask;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises a reverse-proxied connection without opening a TCP listener.
@NotNullByDefault
@Timeout(20)
final class WebUnixDomainSocketTest {
    /// Connects late, authenticates and receives a retained tile over a Unix domain socket.
    @Test void unixSocket(@TempDir Path dir) throws Exception {
        var path = dir.resolve("oruto-test.sock");
        var endpoint = UnixDomainSocketAddress.of(path);
        var config = WebServerConfig.builder().listenAddress(new WebListenAddress.UnixDomain(path, true)).build();
        try (var host = new WebPlatformHost(config);
             var window = host.createWindow(new WindowDescriptor("Unix", new Size(8, 6), true, true))) {
            assertEquals(-1, host.port());
            assertEquals(path, host.unixSocketPath());
            assertNull(host.baseURI());
            assertNull(host.authenticatedURI());
            window.setVisible(true);
            var presenter = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            try (var frame = Objects.requireNonNull(presenter.acquireFrame(8, 6))) {
                frame.pixels().fill((byte) -1);
                frame.present();
            }
            try (var peer = new ProtocolPeer(endpoint)) {
                assertTrue(peer.request("GET / HTTP/1.1\r\nHost: localhost").startsWith("HTTP/1.1 401"));
            }
            try (var peer = new ProtocolPeer(endpoint)) {
                var response = peer.request("GET /?token=" + host.authToken() + " HTTP/1.1\r\nHost: localhost");
                assertTrue(response.startsWith("HTTP/1.1 200"));
            }
            String cookie = "\r\nCookie: oruto_session=" + host.authToken();
            try (var peer = new ProtocolPeer(endpoint)) {
                var response = peer.upgrade("localhost", "\r\nOrigin: https://evil.example", cookie);
                assertTrue(response.startsWith("HTTP/1.1 403"));
            }
            var receive = new FutureTask<Void>(() -> {
                try (var peer = new ProtocolPeer(endpoint)) {
                    var response = peer.upgrade("localhost", "\r\nOrigin: https://localhost", cookie);
                    assertTrue(response.startsWith("HTTP/1.1 101"));
                    var frame = RasterTestDecoder.decode(peer.frame(2));
                    assertEquals(8, frame.width());
                    assertEquals(6, frame.height());
                    assertTrue(frame.reset());
                    assertEquals(1, frame.rects().size());
                    var canvas = new byte[8 * 6 * 4];
                    RasterTestDecoder.applyToCanvas(canvas, 8, 6, frame);
                    var expected = new byte[8 * 6 * 4];
                    Arrays.fill(expected, (byte) -1);
                    assertArrayEquals(expected, canvas);
                } finally {
                    host.eventLoop().requestExit();
                }
                return null;
            });
            Thread.startVirtualThread(receive);
            host.eventLoop().runLoop();
            receive.get();
        }
        assertFalse(Files.exists(path));
    }

    /// Refuses to replace a regular file at the requested socket path.
    @Test void occupied(@TempDir Path dir) throws Exception {
        var path = Files.writeString(dir.resolve("occupied"), "preserved");
        var config = WebServerConfig.builder().listenAddress(new WebListenAddress.UnixDomain(path, true)).build();
        assertThrows(UncheckedIOException.class, () -> new WebPlatformHost(config).close());
        assertEquals("preserved", Files.readString(path));
    }

    /// A retained, closed endpoint can be reclaimed by its next owner.
    @Test void staleSocket(@TempDir Path dir) throws Exception {
        var path = dir.resolve("retained.sock");
        var builder = WebServerConfig.builder().listenAddress(new WebListenAddress.UnixDomain(path, false));
        try (var first = new WebPlatformHost(builder.build())) {
            assertEquals(path, first.unixSocketPath());
        }
        assertTrue(Files.exists(path));
        builder.listenAddress(new WebListenAddress.UnixDomain(path, true));
        try (var second = new WebPlatformHost(builder.build())) {
            assertEquals(path, second.unixSocketPath());
        }
        assertFalse(Files.exists(path));
    }
}
