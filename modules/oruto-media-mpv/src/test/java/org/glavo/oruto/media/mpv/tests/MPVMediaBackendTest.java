package org.glavo.oruto.media.mpv.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.media.*;
import org.glavo.oruto.media.mpv.*;
import org.glavo.oruto.media.mpv.internal.*;
import org.glavo.oruto.media.spi.MediaBackendProvider;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.ValueLayout;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.glavo.oruto.media.mpv.MPVMediaBackendProvider.*;
import static org.junit.jupiter.api.Assertions.*;

/// Portable discovery tests and opt-in playback against an installed library.
@NotNullByDefault
final class MPVMediaBackendTest {
    /// Browser identity alone must exclude desktop providers.
    @NotNullByDefault
    private record Host(String name) implements PlatformHost {
        /// No event loop is needed for discovery.
        @Override public HostEventLoop eventLoop() { throw new AssertionError(); }
        /// No window is needed for discovery.
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { throw new AssertionError(); }
        /// Fixed clock.
        @Override public long nanoTime() { return 0; }
        /// No platform resources.
        @Override public void close() {}
    }

    /// Resolves on a simulated operating system without loading any library.
    private static MPVLibraryResolver.Resolution resolve(Path path, String os) {
        return MPVLibraryResolver.resolveCandidates(path, null, null, null, os);
    }

    /// Recognizes exact files, library subdirectories, bundles, and standalone installations.
    @Test void directories(@TempDir Path root) throws IOException {
        assertEquals(MPVProbeStatus.NO_LIBMPV_IN_DIRECTORY, probe(root).status());
        var cli = Files.createFile(root.resolve("mpv.exe"));
        var result = resolve(cli, "Windows 11");
        assertEquals(MPVProbeStatus.NO_LIBMPV_IN_DIRECTORY, result.status());
        assertTrue(Objects.requireNonNull(result.message()).contains("libmpv-2.dll"));
        var dll = Files.createFile(root.resolve("libmpv-2.dll"));
        assertEquals(List.of(dll), resolve(cli, "Windows").candidates());
        assertEquals(List.of(dll), resolve(root, "Windows").candidates());
        assertEquals(List.of(dll), resolve(dll, "Linux").candidates());
        var lib = Files.createDirectory(root.resolve("lib"));
        var so = Files.createFile(lib.resolve("libmpv.so.2"));
        assertEquals(List.of(so), resolve(root, "FreeBSD").candidates());
        var mac = Files.createFile(root.resolve("libmpv.2.dylib"));
        assertEquals(List.of(mac), resolve(root, "Mac OS X").candidates());
        var app = root.resolve("mpv.app");
        var bundled = Files.createFile(Files.createDirectories(app.resolve("Contents/MacOS/lib")).resolve("libmpv.dylib"));
        var framework = Files.createFile(Files.createDirectories(app.resolve("Contents/Frameworks")).resolve("libmpv.2.dylib"));
        assertEquals(List.of(bundled, framework), resolve(app, "Mac OS X").candidates());
    }

    /// Invalid explicit choices are diagnosed instead of silently falling back.
    @Test void precedence(@TempDir Path root) throws IOException {
        var file = Files.createFile(root.resolve("custom"));
        var missing = root.resolve("absent");
        assertEquals(MPVProbeStatus.NOT_FOUND, probe(missing).status());
        var result = MPVLibraryResolver.resolveCandidates(file, missing, "x", "y", "Linux");
        assertEquals(List.of(file), result.candidates());
        assertEquals(result, MPVLibraryResolver.resolveCandidates(null, file, "x", "y", "Linux"));
        assertEquals(result, MPVLibraryResolver.resolveCandidates(null, null, file.toString(), "y", "Linux"));
        assertEquals(result, MPVLibraryResolver.resolveCandidates(null, null, "", file.toString(), "Linux"));
        @Nullable var previous = configuredLibraryPath();
        try {
            configuredLibraryPath(missing);
            assertEquals(missing, configuredLibraryPath());
            assertEquals(MPVProbeStatus.NOT_FOUND, probe(null).status());
            configuredLibraryPath(root);
            assertEquals(MPVProbeStatus.NO_LIBMPV_IN_DIRECTORY, probe(null).status());
            assertEquals(MPVProbeStatus.NOT_FOUND, probe(missing).status());
        } finally {
            configuredLibraryPath(previous);
        }
    }

    /// A corrupt Windows library is distinguished from a missing dependency.
    @Test void invalidLibrary(@TempDir Path root) throws IOException {
        var binary = Files.writeString(root.resolve("libmpv-2.dll"), "Invalid DLL");
        var result = probe(binary);
        assertFalse(result.isOk());
        if (System.getProperty("os.name").startsWith("Windows")) {
            assertEquals(MPVProbeStatus.WRONG_ARCHITECTURE, result.status(), result::toString);
        }
    }

    /// Service loading is lazy and rejects both browser environments.
    @Test void service() {
        var provider = ServiceLoader.load(MediaBackendProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("mpv")).findFirst().orElseThrow();
        assertEquals(200, provider.priority());
        assertFalse(provider.isAvailable(new Host("web")));
        assertFalse(provider.isAvailable(new Host("wasm")));
        assertTrue(provider.supportsSource(MediaSource.of(Path.of("video.mp4"))));
        assertTrue(provider.supportsSource(MediaSource.of(URI.create("https://example.com"), Map.of("X-Test", "1"))));
        assertTrue(provider.supportsSource(MediaSource.ofBytes(new byte[0], null)));
    }

    /// Invalid options are rejected before loading a library.
    @Test void settings() {
        assertTrue(MPVBackendOptions.DEFAULT.hardwareDecoding());
        assertThrows(IllegalArgumentException.class, () -> MPVBackendOptions.builder().maxRenderWidth(-1).build());
        assertThrows(IllegalArgumentException.class, () -> MPVBackendOptions.builder().maxRenderHeight(-1).build());
        for (String name : List.of("vo", "vo-add", "script", "config", "input-ipc-server", "hwdec")) {
            assertThrows(IllegalArgumentException.class, () ->
                    MPVBackendOptions.builder().extraMPVOption(name, "x").build());
        }
        var builder = MPVBackendOptions.builder().extraMPVOption("ao", "null");
        var snapshot = builder.build();
        builder.extraMPVOption("ao", "auto");
        assertEquals(Map.of("ao", "null"), snapshot.extraMPVOptions());
        assertEquals("1.100", new MPVProbeResult(MPVProbeStatus.OK, null, 0x10064, null, null, null)
                .clientAPIVersionString());
    }

    /// ABI offsets depend on native pointer alignment.
    @Test void layouts() {
        for (int pointer : List.of(4, 8)) {
            var layout = new MPVLayout(pointer);
            assertEquals(pointer == 4 ? 8 : 16, layout.parameterSize());
            assertEquals(pointer, layout.parameterData());
            assertEquals(8, layout.replyId());
            assertEquals(16, layout.eventData());
            assertEquals(pointer, layout.propertyFormat());
            assertEquals(pointer == 4 ? 8 : 16, layout.propertyData());
            assertEquals(4, layout.endError());
        }
        assertThrows(IllegalArgumentException.class, () -> new MPVLayout(2));
    }

    /// Every linked descriptor has exactly one portable metadata entry.
    @Test void metadata() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-media-mpv/reachability-metadata.json";
        try (var stream = Objects.requireNonNull(MPVNativeABI.class.getModule().getResourceAsStream(path))) {
            assertEquals(MPVNativeABI.metadata(), new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /// Five seconds of YUV420 video with changing luma and neutral chroma.
    private static MediaSource.BytesSource clip() {
        var output = new ByteArrayOutputStream();
        output.writeBytes("YUV4MPEG2 W64 H48 F10:1 Ip A1:1 C420jpeg\n".getBytes(StandardCharsets.US_ASCII));
        var frame = new byte[64 * 48 * 3 / 2];
        Arrays.fill(frame, (byte) 128);
        for (int i = 0; i < 50; i++) {
            output.writeBytes("FRAME\n".getBytes(StandardCharsets.US_ASCII));
            Arrays.fill(frame, 0, 64 * 48, (byte) (50 + i * 3));
            output.writeBytes(frame);
        }
        return MediaSource.ofBytes(output.toByteArray(), null);
    }

    /// UI deliveries are executed on the player writer.
    private final LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();

    /// Pumps UI notifications until the expected playback transition.
    private void await(MediaPlayer player, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(12).toNanos();
        while (!condition.getAsBoolean()) {
            assertNull(player.error().peek());
            if (System.nanoTime() >= deadline) fail("Timeout in " + player.state().peek()
                    + " at " + player.position().peek() + " with revision " + player.surfaceChannel().viewRevision());
            @Nullable var task = queue.poll(25, TimeUnit.MILLISECONDS);
            if (task != null) task.run();
        }
    }

    /// Counts live backend workers, independently of the native decoder pool.
    private static long workers() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith("oruto-mpv-worker-")).count();
    }

    /// Failed file opens, end-of-stream and stop all allow further playback on the same client.
    @Test void reuse(@TempDir Path root) throws IOException, InterruptedException {
        var result = probe(null);
        Assumptions.assumeTrue(result.isOk(), result::toString);
        var provider = withOptions(MPVBackendOptions.builder().extraMPVOption("ao", "null").build());
        var config = MediaPlayerConfig.builder().explicitProvider(provider).autoPlay(true).build();
        try (var player = MediaPlayer.create(config, null, queue::add)) {
            var file = root.resolve("local video.y4m");
            player.open(MediaSource.of(file));
            await(player, () -> player.state().peek() == MediaState.ERROR);
            assertEquals(MediaErrorCode.IO_ERROR, Objects.requireNonNull(player.error().peek()).code());
            Files.write(file, clip().data());
            player.open(MediaSource.of(file));
            await(player, () -> player.state().peek() == MediaState.PLAYING);
            player.seekTo(Duration.ofMillis(4700));
            await(player, () -> player.state().peek() == MediaState.ENDED);
            player.play();
            await(player, () -> player.state().peek() == MediaState.PLAYING && player.position().peek().toSeconds() < 2);
            player.stop();
            await(player, () -> player.state().peek() == MediaState.IDLE);
            player.play();
            await(player, () -> player.state().peek() == MediaState.PLAYING && player.position().peek().isPositive());
            player.open(MediaSource.of(file.toUri(), Map.of("X-Test", "one,two")));
            await(player, () -> player.state().peek() == MediaState.PLAYING);
            assertThrows(IllegalArgumentException.class,
                    () -> player.open(MediaSource.of(file.toUri(), Map.of("X-Test", "one\r\ntwo"))));
        }
    }

    /// Exercises seekable in-memory input, software output, replacement and synchronous shutdown.
    @Test void playback() throws InterruptedException {
        var result = probe(null);
        Assumptions.assumeTrue(result.isOk(), result::toString);
        assertTrue(result.clientAPIVersion() >= 0x10064L);
        assertFalse(Objects.requireNonNull(result.mpvVersion()).isBlank());
        assertFalse(Objects.requireNonNull(result.ffmpegVersion()).isBlank());
        var options = MPVBackendOptions.builder().hardwareDecoding(false).maxRenderWidth(32).maxRenderHeight(30)
                .extraMPVOption("ao", "null").build();
        var config = MediaPlayerConfig.builder().explicitProvider(withOptions(options)).build();
        long before = workers();
        try (var player = MediaPlayer.create(config, null, queue::add)) {
            assertNull(player.error().peek());
            assertEquals(before + 1, workers());
            var channel = player.surfaceChannel();
            player.open(clip());
            assertEquals(MediaState.OPENING, player.state().peek());
            await(player, () -> player.state().peek() == MediaState.READY && channel.viewRevision() > 0);
            assertEquals(new Size(64, 48), player.videoSize().peek());
            assertEquals(Duration.ofSeconds(5), player.duration().peek());
            var video = player.tracks().peek().getFirst();
            assertEquals(MediaTrackKind.VIDEO, video.kind());
            assertTrue(video.selected());
            assertEquals(64, video.width());
            assertEquals(48, video.height());
            var frame = Objects.requireNonNull(channel.pixelFrame());
            assertEquals(32, frame.width());
            assertEquals(24, frame.height());
            assertEquals(GPUTextureFormat.RGBA8_UNORM, frame.format());
            assertEquals(255, Byte.toUnsignedInt(frame.pixels().get(ValueLayout.JAVA_BYTE, 3)));
            int first = Byte.toUnsignedInt(frame.pixels().get(ValueLayout.JAVA_BYTE, 0));
            assertTrue(first > 0 && first < 128);
            player.volume(0.25f);
            player.muted(true);
            player.playbackRate(1.25f);
            player.looping(true);
            player.selectTrack(MediaTrackKind.VIDEO, video.id());
            player.play();
            await(player, () -> player.state().peek() == MediaState.PLAYING && player.position().peek().isPositive());
            player.pause();
            await(player, () -> player.state().peek() == MediaState.PAUSED);
            long revision = channel.viewRevision();
            player.seekTo(Duration.ofSeconds(2));
            await(player, () -> player.position().peek().toMillis() >= 1900 && channel.viewRevision() > revision);
            var later = Objects.requireNonNull(channel.pixelFrame());
            assertTrue(Byte.toUnsignedInt(later.pixels().get(ValueLayout.JAVA_BYTE, 0)) > first);
            long seek = channel.viewRevision();
            assertTrue(player.stepFrame(1));
            await(player, () -> channel.viewRevision() > seek && player.position().peek().toMillis() > 2000);
            player.open(MediaSource.ofBytes(new byte[]{1, 2, 3}, null));
            player.open(clip());
            await(player, () -> player.state().peek() == MediaState.READY);
            player.stop();
            await(player, () -> player.state().peek() == MediaState.IDLE);
        }
        assertEquals(before, workers());
    }
}
