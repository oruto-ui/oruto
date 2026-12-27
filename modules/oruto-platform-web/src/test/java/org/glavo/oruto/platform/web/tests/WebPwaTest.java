package org.glavo.oruto.platform.web.tests;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.WebPwaConfig;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.glavo.oruto.platform.web.internal.protocol.JsonCodec;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.*;

/// Tests optional installable Progressive Web App support in the JVM web host.
@NotNullByDefault
@Timeout(20)
final class WebPwaTest {
    /// Minimal PNG header bytes sufficient for transport round-trip verification.
    private static final byte[] PNG_180 = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1};
    /// Distinct PNG payload for 192x192.
    private static final byte[] PNG_192 = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 2};
    /// Distinct PNG payload for maskable 512x512.
    private static final byte[] PNG_512_MASKABLE = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 3};

    /// Validates configuration constraints and defensive copying of icon bytes.
    @Test void configValidationAndDefensiveCopy() {
        assertThrows(IllegalArgumentException.class, () -> WebPwaConfig.builder().build());
        assertThrows(IllegalArgumentException.class, () -> WebPwaConfig.builder("  ").build());
        assertThrows(IllegalArgumentException.class, () -> WebPwaConfig.builder("App").shortName(" ").build());
        assertThrows(IllegalArgumentException.class, () -> WebPwaConfig.builder("App").themeColor("").build());
        assertThrows(IllegalArgumentException.class, () -> WebPwaConfig.builder("App").backgroundColor(" ").build());
        assertThrows(IllegalArgumentException.class, () -> WebPwaConfig.builder("App").display("popup").build());
        assertThrows(IllegalArgumentException.class, () -> new WebPwaConfig.Icon(0, PNG_192, false));
        assertThrows(IllegalArgumentException.class, () -> new WebPwaConfig.Icon(192, new byte[0], false));
        assertThrows(IllegalArgumentException.class, () -> WebPwaConfig.builder("App")
                .addIcon(192, PNG_192, false)
                .addIcon(192, PNG_180, false)
                .build());

        byte[] source = PNG_192.clone();
        var icon = new WebPwaConfig.Icon(192, source, false);
        source[source.length - 1] = 99;
        assertArrayEquals(PNG_192, icon.pngBytes());
        byte[] leaked = icon.pngBytes();
        leaked[leaked.length - 1] = 77;
        assertArrayEquals(PNG_192, icon.pngBytes());
        assertEquals(new WebPwaConfig.Icon(192, PNG_192, false), icon);
        assertEquals(new WebPwaConfig.Icon(192, PNG_192, false).hashCode(), icon.hashCode());
    }

    /// Default configuration leaves all PWA endpoints disabled with 404 responses.
    @Test void disabledByDefault() throws Exception {
        try (var host = new WebPlatformHost(); var client = HttpClient.newHttpClient()) {
            var uri = Objects.requireNonNull(host.baseUri());
            assertNull(WebServerConfig.defaults().pwa());
            for (String path : new String[]{"/manifest.webmanifest", "/sw.js", "/pwa-icon-192.png"}) {
                assertEquals(404, client.send(HttpRequest.newBuilder(uri.resolve(path)).build(),
                        HttpResponse.BodyHandlers.discarding()).statusCode(), path);
            }
        }
    }

    /// Enabled PWA serves manifest, icons, and Service Worker while preserving auth on `/` and `/ws`.
    @Test void servesManifestIconsAndWorkerWithoutWeakeningAuth() throws Exception {
        var pwa = WebPwaConfig.builder("Oruto Studio")
                .shortName("Oruto")
                .description("Installable JVM Web App")
                .themeColor("#112233'\"<>&")
                .backgroundColor("#f3f5fa")
                .display("standalone")
                .addIcon(192, PNG_192, false)
                .addIcon(512, PNG_512_MASKABLE, true)
                .build();
        var config = WebServerConfig.builder().pwa(pwa).build();
        try (var host = new WebPlatformHost(config); var client = HttpClient.newHttpClient()) {
            var uri = Objects.requireNonNull(host.baseUri());
            var bytes = HttpResponse.BodyHandlers.ofByteArray();
            var text = HttpResponse.BodyHandlers.ofString();

            var manifestResp = client.send(HttpRequest.newBuilder(uri.resolve("/manifest.webmanifest")).build(), text);
            assertEquals(200, manifestResp.statusCode());
            assertEquals("application/manifest+json; charset=utf-8",
                    manifestResp.headers().firstValue("Content-Type").orElseThrow());
            assertEquals("no-cache", manifestResp.headers().firstValue("Cache-Control").orElseThrow());
            assertEquals("nosniff", manifestResp.headers().firstValue("X-Content-Type-Options").orElseThrow());
            @SuppressWarnings("unchecked")
            var manifest = (Map<String, Object>) Objects.requireNonNull(JsonCodec.parse(manifestResp.body()));
            assertEquals("/", manifest.get("id"));
            assertEquals("Oruto Studio", manifest.get("name"));
            assertEquals("Oruto", manifest.get("short_name"));
            assertEquals("Installable JVM Web App", manifest.get("description"));
            assertEquals("/", manifest.get("start_url"));
            assertEquals("/", manifest.get("scope"));
            assertEquals("standalone", manifest.get("display"));
            assertEquals("#112233'\"<>&", manifest.get("theme_color"));
            assertEquals("#f3f5fa", manifest.get("background_color"));
            @SuppressWarnings("unchecked")
            var icons = (List<Map<String, String>>) manifest.get("icons");
            assertEquals(2, icons.size());
            assertEquals("/pwa-icon-192.png", icons.get(0).get("src"));
            assertEquals("any", icons.get(0).get("purpose"));
            assertEquals("/pwa-icon-maskable-512.png", icons.get(1).get("src"));
            assertEquals("maskable", icons.get(1).get("purpose"));

            var icon192 = client.send(HttpRequest.newBuilder(uri.resolve("/pwa-icon-192.png")).build(), bytes);
            assertEquals(200, icon192.statusCode());
            assertEquals("image/png", icon192.headers().firstValue("Content-Type").orElseThrow());
            assertEquals("nosniff", icon192.headers().firstValue("X-Content-Type-Options").orElseThrow());
            assertArrayEquals(PNG_192, icon192.body());

            var iconMask = client.send(HttpRequest.newBuilder(uri.resolve("/pwa-icon-maskable-512.png")).build(), bytes);
            assertEquals(200, iconMask.statusCode());
            assertArrayEquals(PNG_512_MASKABLE, iconMask.body());

            var swResp = client.send(HttpRequest.newBuilder(uri.resolve("/sw.js")).build(), text);
            assertEquals(200, swResp.statusCode());
            assertEquals("text/javascript; charset=utf-8",
                    swResp.headers().firstValue("Content-Type").orElseThrow());
            assertEquals("/", swResp.headers().firstValue("Service-Worker-Allowed").orElseThrow());
            assertEquals("no-cache", swResp.headers().firstValue("Cache-Control").orElseThrow());
            assertEquals("nosniff", swResp.headers().firstValue("X-Content-Type-Options").orElseThrow());
            assertTrue(swResp.body().contains("Unable to reach the Oruto host."));

            // Unauthenticated document and WebSocket requests remain rejected.
            assertEquals(401, client.send(HttpRequest.newBuilder(uri.resolve("/")).build(), text).statusCode());
            assertEquals(401, client.send(HttpRequest.newBuilder(uri.resolve("/index.html")).build(), text).statusCode());
            try (var peer = new ProtocolPeer(new InetSocketAddress("127.0.0.1", host.port()))) {
                String upgrade = peer.upgrade("localhost:" + host.port(),
                        "\r\nOrigin: http://localhost:" + host.port(), "");
                assertTrue(upgrade.startsWith("HTTP/1.1 401"));
            }

            var page = client.send(HttpRequest.newBuilder(host.authenticatedUri()).build(), text);
            assertEquals(200, page.statusCode());
            assertTrue(page.body().contains("<link rel='manifest' href='/manifest.webmanifest'>"));
            assertTrue(page.body().contains("<meta name='theme-color' content='#112233&#39;&quot;&lt;&gt;&amp;'>"));
            assertTrue(page.body().contains("<link rel='apple-touch-icon' href='/pwa-icon-192.png'>"));
            String csp = page.headers().firstValue("Content-Security-Policy").orElseThrow();
            assertTrue(csp.contains("default-src 'none'"));
            assertTrue(csp.contains("manifest-src 'self'"));
            assertTrue(csp.contains("worker-src 'self'"));
        }
    }

    /// Prefers the 180px Apple touch icon when provided and honors `serviceWorkerEnabled(false)`.
    @Test void prefersAppleTouchIcon180AndSupportsDisablingServiceWorker() throws Exception {
        var pwa = WebPwaConfig.builder("Oruto")
                .addIcon(180, PNG_180, false)
                .addIcon(192, PNG_192, false)
                .serviceWorkerEnabled(false)
                .build();
        try (var host = new WebPlatformHost(WebServerConfig.builder().pwa(pwa).build());
             var client = HttpClient.newHttpClient()) {
            var uri = Objects.requireNonNull(host.baseUri());
            assertEquals(200, client.send(HttpRequest.newBuilder(uri.resolve("/manifest.webmanifest")).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode());
            assertEquals(404, client.send(HttpRequest.newBuilder(uri.resolve("/sw.js")).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode());
            var page = client.send(HttpRequest.newBuilder(host.authenticatedUri()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(page.body().contains("<link rel='apple-touch-icon' href='/pwa-icon-180.png'>"));
        }
    }
}
