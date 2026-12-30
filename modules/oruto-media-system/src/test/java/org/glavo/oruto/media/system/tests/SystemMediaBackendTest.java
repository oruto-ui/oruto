package org.glavo.oruto.media.system.tests;

import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.*;
import org.glavo.oruto.media.system.SystemMediaBackendProvider;
import org.glavo.oruto.media.system.internal.MediaABI;

import java.lang.foreign.Arena;
import java.lang.foreign.ValueLayout;
import java.util.HexFormat;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/// Service discovery and smoke tests for the installed system media stack.
@NotNullByDefault
final class SystemMediaBackendTest {
    /// Platform identity without any native window.
    @NotNullByDefault
    private record Host(String name) implements PlatformHost {
        /// Discovery requires no event loop.
        @Override public HostEventLoop eventLoop() { throw new AssertionError(); }
        /// Discovery requires no window.
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { throw new AssertionError(); }
        /// Fixed test clock.
        @Override public long nanoTime() { return 0; }
        /// No resources.
        @Override public void close() {}
    }

    /// The registry lists all providers in preference order even without their native libraries.
    @Test void discovery() {
        var all = MediaBackendRegistry.discover();
        assertEquals(java.util.List.of("mpv", "system", "web-video"), all.stream().map(MediaBackendProvider::id).toList());
        assertEquals(java.util.List.of(200, 150, 100), all.stream().map(MediaBackendProvider::priority).toList());
        var provider = all.get(1);
        for (var host : java.util.List.of("web", "wasm", "tui")) assertFalse(provider.isAvailable(new Host(host)));
        assertTrue(provider.supportsSource(MediaSource.of(Path.of("movie.mp4"))));
        assertTrue(provider.supportsSource(MediaSource.ofBytes(new byte[1], "video/mp4")));
        var uri = URI.create("https://example.com/movie");
        assertTrue(provider.supportsSource(MediaSource.of(uri)));
        assertFalse(provider.supportsSource(MediaSource.of(URI.create("custom://example"))));
        var headers = MediaSource.of(uri, Map.of("X-Media", "test"));
        assertEquals(!System.getProperty("os.name").startsWith("Windows"), provider.supportsSource(headers));
        assertTrue(all.getFirst().supportsSource(headers));
    }

    /// Windows rejects custom headers before opening the URI and advances to the next compatible backend.
    @Test void headersFallback(@TempDir Path root) {
        var system = new SystemMediaBackendProvider();
        var source = MediaSource.of(root.resolve("test.mp4").toUri(), Map.of("X-Media", "test"));
        if (system.supportsSource(source) || !system.isAvailable(null)) return;
        var preview = SyntheticMediaBackend.builder().build();
        var config = MediaPlayerConfig.builder().backendSelector((available, host, env) ->
                java.util.List.of(system, preview)).build();
        try (var player = MediaPlayer.create(config, null, Runnable::run)) {
            assertEquals("system", player.backendId());
            player.open(source);
            assertEquals("synthetic", player.backendId());
            assertEquals(MediaState.READY, player.state().peek());
        }
        var ordered = MediaPlayerConfig.builder().backendFallbackOrder("system", "mpv").build();
        var chain = MediaBackendRegistry.selectChain(ordered, null);
        if (chain.size() == 2) {
            try (var player = MediaPlayer.create(ordered, null, queue::add)) {
                player.open(source);
                assertEquals("mpv", player.backendId());
            }
        }
    }

    /// ABI checks run even on hosts without any playback libraries.
    @Test void layouts() {
        try (var arena = Arena.ofConfined()) {
            var guid = MediaABI.guid(arena, "c60381b8-83a4-41f8-a3d0-de05076849a9");
            assertEquals("b88103c6a483f841a3d0de05076849a9", HexFormat.of().formatHex(guid.toArray(ValueLayout.JAVA_BYTE)));
            var time = arena.allocate(24, 8);
            assertTrue(Double.isNaN(MediaABI.seconds(time)));
            time.set(ValueLayout.JAVA_LONG, 0, 3750);
            time.set(ValueLayout.JAVA_INT, 8, 1000);
            time.set(ValueLayout.JAVA_INT, 12, 1);
            assertEquals(3.75, MediaABI.seconds(time));
            time.set(ValueLayout.JAVA_INT, 12, 17);
            assertTrue(Double.isNaN(MediaABI.seconds(time)));
        }
        assertEquals(10, MediaABI.METADATA);
        assertEquals(1000, MediaABI.FORMAT_CHANGE);
        assertEquals(MediaErrorCode.IO_ERROR, MediaABI.error(2));
        assertEquals(MediaErrorCode.DECODE_FAILED, MediaABI.error(3));
        assertEquals(MediaErrorCode.UNSUPPORTED_FORMAT, MediaABI.error(4));
        assertEquals(64, MediaABI.MESSAGE_TYPE);
        assertEquals(104, MediaABI.MAP_SIZE);
        assertEquals(256, MediaABI.pitch(63, 40, 256 * 40));
        assertThrows(IllegalArgumentException.class, () -> MediaABI.pitch(64, 40, 256 * 40 - 1));
    }

    /// Marshals callbacks to the writer.
    private final LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();

    /// Returns a player only on supported hosts.
    private MediaPlayer player() {
        var provider = new SystemMediaBackendProvider();
        Assumptions.assumeTrue(provider.isAvailable(null));
        return MediaPlayer.create(MediaPlayerConfig.builder().preferredBackendId("system").muted(true).build(),
                null, queue::add);
    }

    /// Pumps UI deliveries until a terminal or expected state.
    private void await(MediaPlayer player, BooleanSupplier done) throws InterruptedException {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!done.getAsBoolean()) {
            assertNull(player.error().peek());
            if (System.nanoTime() >= end) fail("Timeout in " + player.state().peek() + " at " + player.position().peek());
            @Nullable var task = queue.poll(30, TimeUnit.MILLISECONDS);
            if (task != null) task.run();
        }
    }

    /// Missing sources fail without leaving a playback worker behind.
    @Test void missing(@TempDir Path dir) throws InterruptedException {
        try (var player = player()) {
            assertEquals("system", player.backendId());
            player.open(MediaSource.of(dir.resolve("absent.mp4")));
            await(player, () -> player.state().peek() == MediaState.ERROR);
            assertNotNull(player.error().peek());
            assertTimeout(Duration.ofSeconds(1), player::close);
        }
        assertTrue(Thread.getAllStackTraces().keySet().stream()
                .noneMatch(t -> t.getName().startsWith("oruto-system-media-")));
    }

    /// A generated audio stream exercises byte snapshot lifetime, readiness and pause.
    @Test void wave() throws InterruptedException {
        try (var player = player()) {
            var wav = java.nio.ByteBuffer.allocate(32044).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            wav.putInt(0x46464952).putInt(32036).putInt(0x45564157).putInt(0x20746d66).putInt(16)
                    .putShort((short) 1).putShort((short) 1).putInt(8000).putInt(16000)
                    .putShort((short) 2).putShort((short) 16).putInt(0x61746164).putInt(32000);
            player.open(MediaSource.ofBytes(wav.array(), "audio/wav"));
            await(player, () -> player.state().peek() == MediaState.READY);
            assertEquals(2000, player.duration().peek().toMillis(), 10);
            player.play();
            await(player, () -> player.state().peek() == MediaState.PLAYING);
            var preview = SyntheticMediaBackend.builder().duration(Duration.ofSeconds(2)).build();
            assertTrue(player.switchBackend(preview));
            await(player, () -> player.state().peek() == MediaState.PLAYING);
            assertEquals("synthetic", player.backendId());
            player.seekTo(Duration.ofMillis(500));
            await(player, () -> player.position().peek().toMillis() == 500);
            assertTrue(player.switchBackend(new SystemMediaBackendProvider()));
            await(player, () -> player.state().peek() == MediaState.PLAYING && player.position().peek().toMillis() >= 500);
            assertEquals("system", player.backendId());
            player.pause();
            await(player, () -> player.state().peek() == MediaState.PAUSED);
        }
    }

    /// Optional local video sample for native integration runs.
    @Test void video() throws InterruptedException {
        @Nullable String path = System.getProperty("oruto.media.testVideo");
        Assumptions.assumeTrue(path != null);
        try (var player = player()) {
            player.open(MediaSource.of(Path.of(path)));
            await(player, () -> player.state().peek() == MediaState.READY);
            player.play();
            await(player, () -> player.surfaceChannel().viewRevision() > 1);
            assertFalse(player.videoSize().peek().isEmpty());
            assertNotNull(player.surfaceChannel().pixelFrame());
            player.pause();
            await(player, () -> player.state().peek() == MediaState.PAUSED);
            player.seekTo(Duration.ofMillis(1200));
            await(player, () -> player.position().peek().toMillis() >= 1100);
        }
    }
}
