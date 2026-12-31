package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.media.*;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Live HTTP, WebSocket and slot lifecycle tests against a loopback browser session.
@NotNullByDefault
class WebVideoNativeViewTest {
    /// Reads through initial controls up to the next video navigation.
    private static String open(WebProbe tab, int generation) {
        while (true) {
            var m = (Map<?, ?>) JSONCodec.parse(tab.await("native_view_video"));
            if ("open".equals(m.get("op"))) {
                assertEquals(generation, ((Number) m.get("generation")).intValue());
                String route = (String) m.get("url");
                assertTrue(route.startsWith("/media/"));
                return route;
            }
        }
    }

    /// An authenticated browser session with byte-preserving fetches.
    @NotNullByDefault
    private record Browser(HttpClient client, URI base, String cookie) {
        /// Opens a route with an optional byte range.
        HttpResponse<byte[]> fetch(String path, boolean head, @Nullable String range)
                throws IOException, InterruptedException {
            var request = HttpRequest.newBuilder(base.resolve(path)).header("Cookie", cookie);
            if (head) request.HEAD();
            if (range != null) request.header("Range", range);
            return client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        }
    }

    /// Streams bounded slices, replays current state and routes events to the owning player.
    @Test void video(@TempDir Path directory) throws IOException {
        byte[] bytes = new byte[4096];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) i;
        var file = Files.write(directory.resolve("movie.mp4"), bytes);
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Video", new Size(240, 160), false, true));
             var player = MediaPlayer.create(MediaPlayerConfig.DEFAULT, host, host.eventLoop()::post);
             var session = new WindowHostSession(host, window, new UIRuntime(), (s, scene, damage) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var factory = Objects.requireNonNull(window.queryCapability(NativeViewHostCapability.class));
            try (var legacy = factory.createNativeViewSlot(new NativeViewSlotConfig("Document", false));
                 var video = factory.createNativeViewSlot(new NativeViewSlotConfig("Video", true, NativeViewSlotKind.VIDEO))) {
                assertNull(legacy.queryCapability(WebVideoSlotCapability.class));
                assertNotNull(legacy.queryCapability(WebIframeSlotCapability.class));
                assertNull(video.queryCapability(WebIframeSlotCapability.class));
                assertNotNull(video.queryCapability(WebVideoSlotCapability.class));
            }
            player.open(MediaSource.ofBytes(bytes, "video/mp4"));
            session.mount(BoxWidget.create().style(s -> s.paddingInline(10).paddingBlock(8)).child(VideoWidget.of(player)));
            run(host, () -> {
                try (var tab = new WebProbe(host); var client = HttpClient.newHttpClient()) {
                    tab.await("hello");
                    var geometry = (Map<?, ?>) JSONCodec.parse(tab.await("native_view_update"));
                    assertEquals("VIDEO", geometry.get("kind"));
                    assertEquals(true, geometry.get("visible"));
                    for (String field : new String[]{"x", "clipX"}) assertEquals(10, ((Number) geometry.get(field)).intValue());
                    for (String field : new String[]{"y", "clipY"}) assertEquals(8, ((Number) geometry.get(field)).intValue());
                    for (String field : new String[]{"w", "clipW"}) assertEquals(220, ((Number) geometry.get(field)).intValue());
                    for (String field : new String[]{"h", "clipH"}) assertEquals(144, ((Number) geometry.get(field)).intValue());
                    String path = open(tab, 1);
                    var base = Objects.requireNonNull(host.baseURI());
                    var body = HttpResponse.BodyHandlers.ofString();
                    assertEquals(401, client.send(HttpRequest.newBuilder(base.resolve(path)).build(), body).statusCode());
                    var page = client.send(HttpRequest.newBuilder(Objects.requireNonNull(host.authenticatedURI())).build(), body);
                    assertTrue(page.headers().firstValue("Content-Security-Policy").orElseThrow()
                            .contains("media-src 'self' blob: data: https: http:"));
                    var browser = new Browser(client, base, page.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0]);
                    var full = browser.fetch(path, false, null);
                    assertEquals(200, full.statusCode());
                    assertEquals("video/mp4", full.headers().firstValue("Content-Type").orElseThrow());
                    assertEquals("bytes", full.headers().firstValue("Accept-Ranges").orElseThrow());
                    assertEquals("no-store", full.headers().firstValue("Cache-Control").orElseThrow());
                    assertArrayEquals(bytes, full.body());
                    var part = browser.fetch(path, false, "bytes=100-199");
                    assertEquals(206, part.statusCode());
                    assertEquals("bytes 100-199/4096", part.headers().firstValue("Content-Range").orElseThrow());
                    assertArrayEquals(Arrays.copyOfRange(bytes, 100, 200), part.body());
                    var head = browser.fetch(path, true, "bytes=200-");
                    assertEquals(206, head.statusCode());
                    assertEquals("3896", head.headers().firstValue("Content-Length").orElseThrow());
                    assertEquals(0, head.body().length);
                    for (String range : new String[]{"bytes=5000-6000", "bytes=99-3", "bytes=0-2,4-5", "bytes=-0", "bytes=x"}) {
                        var invalid = browser.fetch(path, false, range);
                        assertEquals(416, invalid.statusCode());
                        assertEquals("bytes */4096", invalid.headers().firstValue("Content-Range").orElseThrow());
                    }
                    host.eventLoop().post(() -> player.open(MediaSource.of(file)));
                    String next = open(tab, 2);
                    assertEquals(404, browser.fetch(path, false, null).statusCode());
                    var suffix = browser.fetch(next, false, "bytes=-42");
                    assertEquals(206, suffix.statusCode());
                    assertArrayEquals(Arrays.copyOfRange(bytes, bytes.length - 42, bytes.length), suffix.body());
                    try (var second = new WebProbe(host)) {
                        second.await("native_view_update");
                        assertEquals(next, open(second, 2));
                    }
                    Object id = geometry.get("id");
                    tab.send(JSONCodec.stringify(Map.of("type", "native_view_video_event", "id", id, "gen", 2,
                            "event", "prepared", "duration", 8.5, "videoWidth", 1280, "videoHeight", 720,
                            "tracks", java.util.List.of(Map.of("id", "fr", "kind", "SUBTITLE", "selected", true)))));
                    until(host, () -> player.state().get() == MediaState.READY);
                    assertEquals(Duration.ofMillis(8500), call(host, player.duration()::get));
                    assertEquals(new Size(1280, 720), call(host, player.videoSize()::get));
                    assertTrue(call(host, () -> player.tracks().get().getFirst().selected()));
                    tab.send(JSONCodec.stringify(Map.of("type", "native_view_video_event", "id", id, "gen", 2,
                            "event", "state", "state", "PLAYING")));
                    tab.send(JSONCodec.stringify(Map.of("type", "native_view_video_event", "id", id, "gen", 2,
                            "event", "position", "position", 2.75)));
                    until(host, () -> player.state().get() == MediaState.PLAYING
                            && player.position().get().equals(Duration.ofMillis(2750)));
                    tab.send(JSONCodec.stringify(Map.of("type", "native_view_video_event", "id", id, "gen", 2,
                            "event", "ended")));
                    until(host, () -> player.state().get() == MediaState.ENDED);
                    host.eventLoop().post(player::stop);
                    until(host, () -> player.state().peek() == MediaState.READY);
                    assertEquals(404, browser.fetch(next, false, null).statusCode());
                    host.eventLoop().post(player::play);
                    String restarted = open(tab, 2);
                    assertNotEquals(next, restarted);
                    host.eventLoop().post(() -> session.mount(BoxWidget.create()));
                    tab.await("native_view_remove");
                    assertEquals(404, browser.fetch(restarted, false, null).statusCode());
                    host.eventLoop().post(() -> {
                        player.open(MediaSource.of(directory.resolve("absent.mp4")));
                        session.mount(VideoWidget.of(player));
                    });
                    until(host, () -> player.state().get() == MediaState.ERROR);
                    assertEquals(MediaErrorCode.IO_ERROR, call(host, () -> Objects.requireNonNull(player.error().get()).code()));
                } catch (IOException | InterruptedException failure) {
                    throw new AssertionError(failure);
                }
            });
        }
    }
}
