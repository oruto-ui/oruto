package org.glavo.oruto.media.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.MediaBackendRegistry;
import org.glavo.oruto.media.spi.SyntheticMediaBackend;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;

/// Playback contracts and real CPU composition with a manually advanced decoder.
@NotNullByDefault
class MediaPlayerAndVideoViewTest {
    /// An opaque local source never read by the synthetic engine.
    private static final MediaSource CLIP = MediaSource.of(Path.of("clip.mp4"));
    /// A second distinguishable source.
    private static final MediaSource OTHER = MediaSource.of(URI.create("https://example.org/movie"));
    /// Decoder error used to check generation isolation.
    private static final MediaError FAILURE = new MediaError(MediaErrorCode.DECODE_FAILED, "Bad frame", null);

    /// FIFO executor drained exclusively by the test writer.
    @NotNullByDefault
    private static final class Queue implements Executor {
        /// Commands submitted from any thread.
        private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();

        /// Defers all work, including callbacks from the writer.
        @Override public void execute(Runnable command) { tasks.add(command); }

        /// Runs through any follow-up notifications.
        void drain() {
            @Nullable Runnable task;
            while ((task = tasks.poll()) != null) task.run();
        }
    }

    /// Explicit opt-in with synchronous writer delivery.
    private static MediaPlayer player(SyntheticMediaBackend backend) {
        return MediaPlayer.create(MediaPlayerConfig.builder().explicitProvider(backend).build(), null, Runnable::run);
    }

    /// Sources and configuration reject malformed data and isolate caller mutations.
    @Test void immutableInputs() {
        var headers = new HashMap<String, String>();
        headers.put("Accept", "video/mp4");
        var uri = MediaSource.of(URI.create("https://example.org/clip"), headers);
        headers.clear();
        assertEquals("video/mp4", uri.headers().get("Accept"));
        byte[] bytes = {1, 2};
        var source = MediaSource.ofBytes(bytes, null);
        bytes[0] = 4;
        byte[] copy = source.data();
        copy[1] = 3;
        assertArrayEquals(new byte[]{1, 2}, source.data());
        assertEquals(2, source.length());
        assertThrows(IllegalArgumentException.class, () -> MediaPlayerConfig.builder().initialVolume(Float.NaN).build());
        assertThrows(IllegalArgumentException.class, () -> MediaPlayerConfig.builder().initialPlaybackRate(0).build());
        assertThrows(IllegalArgumentException.class, () -> new MediaTrack("", MediaTrackKind.AUDIO, null, null,
                true, 0, 0, 0, 0, 0, null));
    }

    /// No automatic fallback to synthetic content, even when a source is opened.
    @Test void unavailable() {
        assertTrue(MediaBackendRegistry.available(null).stream().noneMatch(p -> p.id().equals("synthetic")));
        var config = MediaPlayerConfig.builder().preferredBackendId("nonexistent").build();
        try (var player = MediaPlayer.create(config, null, Runnable::run)) {
            assertEquals(MediaState.ERROR, player.state().get());
            assertEquals(MediaCapabilities.NONE, player.capabilities());
            player.open(CLIP);
            assertEquals(MediaErrorCode.BACKEND_UNAVAILABLE, Objects.requireNonNull(player.error().get()).code());
            player.play();
            assertTrue(player.state().get().isTerminal());
        }
    }

    /// Failures are scoped to a single open, including unsupported sources.
    @Test void recovery() {
        var backend = SyntheticMediaBackend.builder().failOnSource(OTHER::equals).build();
        try (var player = player(backend)) {
            player.open(OTHER);
            assertEquals(MediaState.ERROR, player.state().get());
            assertEquals(MediaErrorCode.UNSUPPORTED_SOURCE, Objects.requireNonNull(player.error().get()).code());
            player.open(CLIP);
            assertNull(player.error().get());
            backend.lastSession().simulateError(FAILURE);
            assertSame(FAILURE, player.error().peek());
            assertEquals(MediaState.ERROR, player.state().get());
            player.open(CLIP);
            assertEquals(MediaState.READY, player.state().get());
            assertNull(player.error().get());
        }
    }

    /// Queued metadata transitions through opening and honors intent before preparation.
    @Test void openingAndPlayback() {
        var queue = new Queue();
        var backend = SyntheticMediaBackend.builder().build();
        var config = MediaPlayerConfig.builder().explicitProvider(backend).build();
        try (var player = MediaPlayer.create(config, null, queue)) {
            assertEquals(MediaState.IDLE, player.state().get());
            assertEquals("synthetic", player.backendId());
            player.open(CLIP);
            assertEquals(MediaState.OPENING, player.state().get());
            queue.drain();
            assertEquals(MediaState.READY, player.state().get());
            assertEquals(Duration.ofSeconds(10), player.duration().get());
            assertEquals(player.duration().get(), player.buffered().get());
            player.open(OTHER);
            player.play();
            assertEquals(MediaState.OPENING, player.state().get());
            assertEquals(Size.ZERO, player.videoSize().get());
            assertTrue(player.tracks().get().isEmpty());
            queue.drain();
            assertEquals(MediaState.PLAYING, player.state().get());
            player.togglePlayPause();
            queue.drain();
            assertEquals(MediaState.PAUSED, player.state().get());
            player.togglePlayPause();
            queue.drain();
            assertEquals(MediaState.PLAYING, player.state().get());
            backend.lastSession().advance(Duration.ofSeconds(11));
            queue.drain();
            assertEquals(MediaState.ENDED, player.state().get());
            assertEquals(player.duration().get(), player.position().get());
        }
    }

    /// Verifies clock scaling, exact loop boundaries, overshoot, buffering and track selection.
    @Test void playbackControls() {
        var captions = new MediaTrack("en", MediaTrackKind.SUBTITLE, null, "en", false, 0, 0, 0, 0, 0, null);
        var backend = SyntheticMediaBackend.builder().tracks(captions).build();
        var config = MediaPlayerConfig.builder().explicitProvider(backend).autoPlay(true).initialVolume(0.4f).build();
        try (var player = MediaPlayer.create(config, null, Runnable::run)) {
            player.open(CLIP);
            var session = backend.lastSession();
            assertEquals(MediaState.PLAYING, player.state().get());
            assertEquals(0.4f, session.volume());
            player.volume(-1);
            assertEquals(0, player.volume().get());
            player.volume(2);
            player.muted(true);
            player.playbackRate(2);
            player.looping(true);
            assertEquals(1, session.volume());
            assertTrue(session.muted() && player.muted().get());
            assertTrue(session.looping() && player.looping().get());
            assertEquals(2, session.playbackRate());
            assertEquals(2, player.playbackRate().get());
            assertThrows(IllegalArgumentException.class, () -> player.playbackRate(Float.POSITIVE_INFINITY));
            player.selectTrack(MediaTrackKind.SUBTITLE, "en");
            assertTrue(player.tracks().get().getFirst().selected());
            player.selectTrack(MediaTrackKind.SUBTITLE, null);
            assertFalse(player.tracks().get().getFirst().selected());
            session.simulateBuffering(true);
            assertEquals(MediaState.BUFFERING, player.state().get());
            session.advance(Duration.ofSeconds(1));
            assertEquals(Duration.ZERO, player.position().get());
            session.simulateBuffering(false);
            session.advance(Duration.ofSeconds(5));
            assertEquals(Duration.ZERO, player.position().get());
            session.advance(Duration.ofSeconds(11));
            assertEquals(Duration.ofSeconds(2), player.position().get());
            assertEquals(MediaState.PLAYING, player.state().get());
            player.stop();
            assertEquals(Duration.ZERO, player.position().get());
            assertEquals(MediaState.READY, player.state().get());
        }
    }

    /// Seeking and signed stepping publish the target frame, including clamped boundaries.
    @Test void seekingAndStepping() {
        var backend = SyntheticMediaBackend.builder().duration(Duration.ofSeconds(2)).frameRate(25).build();
        try (var player = player(backend)) {
            player.open(CLIP);
            player.play();
            assertFalse(player.stepFrame(1));
            player.pause();
            player.seekTo(Duration.ofSeconds(3));
            assertEquals(Duration.ofSeconds(2), player.position().get());
            player.seekTo(Duration.ofSeconds(-1));
            assertEquals(Duration.ZERO, player.position().get());
            player.seekTo(Duration.ofSeconds(1));
            var channel = player.surfaceChannel();
            long revision = channel.viewRevision();
            assertEquals(25, Objects.requireNonNull(channel.pixelFrame()).pixels().get(ValueLayout.JAVA_BYTE, 2));
            assertTrue(player.stepFrame(1));
            assertEquals(Duration.ofMillis(1040), player.position().get());
            assertEquals(26, Objects.requireNonNull(channel.pixelFrame()).pixels().get(ValueLayout.JAVA_BYTE, 2));
            assertTrue(player.stepFrame(-1));
            assertEquals(Duration.ofSeconds(1), player.position().get());
            assertEquals(revision + 2, channel.viewRevision());
        }
    }

    /// Fractional nanoseconds do not accumulate frame drift at 30 fps.
    @Test void steppingAtThirtyFramesPerSecond() {
        var backend = SyntheticMediaBackend.builder().videoSize(8, 1).build();
        try (var player = player(backend)) {
            player.open(CLIP);
            player.play();
            player.pause();
            for (int i = 1; i <= 30; i++) {
                assertTrue(player.stepFrame(1));
                var frame = Objects.requireNonNull(player.surfaceChannel().pixelFrame());
                assertEquals(i, frame.pixels().get(ValueLayout.JAVA_BYTE, 2));
            }
            assertEquals(Duration.ofSeconds(1), player.position().peek());
            assertTrue(player.stepFrame(-30));
            assertEquals(Duration.ZERO, player.position().peek());
        }
    }

    /// A pause may overtake the pending acknowledgement of a play command.
    @Test void queuedControlChanges() throws InterruptedException {
        var queue = new Queue();
        var backend = SyntheticMediaBackend.builder().build();
        var config = MediaPlayerConfig.builder().explicitProvider(backend).build();
        try (var player = MediaPlayer.create(config, null, queue)) {
            Thread.startVirtualThread(() -> {
                player.open(CLIP);
                player.volume(0.75f);
            }).join();
            assertEquals(MediaState.IDLE, player.state().peek());
            queue.drain();
            assertEquals(0.75f, player.volume().peek());
            assertEquals(MediaState.READY, player.state().peek());
            player.play();
            player.pause();
            queue.drain();
            assertEquals(MediaState.PAUSED, player.state().peek());
            Thread.startVirtualThread(player::close).join();
            queue.drain();
            assertEquals(MediaState.CLOSED, player.state().peek());
        }
    }

    /// Queued and late callbacks cannot leak across source changes or shutdown.
    @Test void decoderThreads() throws InterruptedException {
        var queue = new Queue();
        var backend = SyntheticMediaBackend.builder().build();
        var config = MediaPlayerConfig.builder().explicitProvider(backend).build();
        var player = MediaPlayer.create(config, null, queue);
        try (player) {
            player.open(CLIP);
            var session = backend.lastSession();
            long old = session.generation();
            session.injectStaleCallback(old, Duration.ofSeconds(7));
            session.injectStaleCallback(old);
            session.injectStaleCallback(old, FAILURE);
            player.open(OTHER);
            long current = session.generation();
            assertTrue(current > old);
            queue.drain();
            assertSame(OTHER, player.source().peek());
            assertEquals(MediaState.READY, player.state().get());
            assertNull(player.error().get());
            assertEquals(Duration.ZERO, player.position().peek());
            Thread.startVirtualThread(() -> {
                for (int i = 1; i <= 50; i++) session.injectStaleCallback(current, Duration.ofMillis(i));
                session.injectStaleCallback(old, Duration.ofSeconds(9));
                session.injectStaleCallback(old);
                session.injectStaleCallback(old, FAILURE);
            }).join();
            assertEquals(1, queue.tasks.size());
            assertEquals(Duration.ZERO, player.position().peek());
            queue.drain();
            assertEquals(Duration.ofMillis(50), player.position().get());
            assertNull(player.error().get());
            assertEquals(MediaState.READY, player.state().get());
            session.injectStaleCallback(current, FAILURE);
            session.injectStaleCallback(current, Duration.ZERO);
        }
        player.close();
        queue.drain();
        var session = backend.lastSession();
        session.injectStaleCallback(session.generation(), Duration.ZERO);
        session.injectStaleCallback(session.generation());
        session.injectStaleCallback(session.generation(), FAILURE);
        assertTrue(queue.tasks.isEmpty());
        assertNull(player.error().get());
        assertEquals(MediaState.CLOSED, player.state().get());
        assertThrows(IllegalStateException.class, () -> player.open(CLIP));
    }

    /// Resolves an opaque magenta poster and the actual decoded rows for the CPU renderer.
    private static SceneRenderResources resources(MediaPlayer player, ImageHandle poster) {
        var magenta = MemorySegment.ofArray(new byte[]{-1, 0, -1, -1});
        var channel = player.surfaceChannel();
        return new SceneRenderResources(id -> id.equals(poster.imageId()) ? new SceneImageView(magenta, 1, 1, 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB) : null,
                SceneRenderResources.EMPTY.glyphs(), SceneRenderResources.EMPTY.colors(), id -> {
                    assertEquals(channel.viewId(), id);
                    var frame = Objects.requireNonNull(channel.pixelFrame());
                    return new SceneImageView(frame.pixels(), frame.width(), frame.height(), frame.strideBytes(),
                            ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
                });
    }

    /// Returns packed straight RGB for pixel comparisons.
    private static int rgb(PixelBuffer pixels, int x, int y) {
        long offset = pixels.rowOffset(y) + 4L * x;
        var data = pixels.segment();
        return (data.get(ValueLayout.JAVA_BYTE, offset) & 255) << 16
                | (data.get(ValueLayout.JAVA_BYTE, offset + 1) & 255) << 8
                | (data.get(ValueLayout.JAVA_BYTE, offset + 2) & 255);
    }

    /// The poster, external frame and fit policies are visible in the final raster.
    @Test void videoComposition() {
        var backend = SyntheticMediaBackend.builder().videoSize(160, 90).build();
        try (var player = player(backend);
             var platform = HeadlessTestPlatform.create(new Size(200, 200), 1, Color.BLACK)) {
            var poster = new ImageHandle(new ImageResourceId(1), new Size(1, 1));
            var view = VideoWidget.of(player).poster(poster);
            var resources = resources(player, poster);
            platform.mount(view);
            assertNotNull(platform.findByRoleAndName(SemanticRole.IMAGE, "Video"));
            assertEquals(0, player.surfaceChannel().viewRevision());
            player.open(CLIP);
            player.play();
            platform.commit();
            try (var pixels = platform.renderPixels(resources)) {
                assertEquals(0xff00ff, rgb(pixels, 100, 100));
            }
            assertEquals(new Size(160, 90), player.videoSize().get());
            backend.lastSession().advance(Duration.ofSeconds(1));
            var commit = Objects.requireNonNull(platform.commit());
            assertNotEquals(0, commit.dirtyMaskProcessed() & DirtyDomain.PAINT.mask());
            try (var pixels = platform.renderPixels(resources)) {
                assertEquals(0, rgb(pixels, 100, 42));
                assertNotEquals(0, rgb(pixels, 100, 45));
                assertEquals(0xf0301e, rgb(pixels, 10, 100));
                assertNotEquals(rgb(pixels, 10, 100), rgb(pixels, 40, 100));
                assertNotEquals(0, rgb(pixels, 100, 154));
                assertEquals(0, rgb(pixels, 100, 157));
            }
            view.fit(ImageFit.COVER);
            platform.commit();
            try (var pixels = platform.renderPixels(resources)) {
                assertNotEquals(0, rgb(pixels, 1, 1));
                assertNotEquals(0, rgb(pixels, 198, 198));
                assertNotEquals(0xf0301e, rgb(pixels, 10, 100));
            }
            view.fit(ImageFit.FILL).sampling(ImageSampling.NEAREST);
            platform.commit();
            try (var pixels = platform.renderPixels(resources)) {
                assertEquals(0xf0301e, rgb(pixels, 10, 1));
                assertNotEquals(0, rgb(pixels, 198, 198));
            }
            view.fit(ImageFit.NONE);
            platform.commit();
            try (var pixels = platform.renderPixels(resources)) {
                assertEquals(0, rgb(pixels, 19, 100));
                assertEquals(0xf0301e, rgb(pixels, 21, 100));
            }
            view.fit(ImageFit.CONTAIN);
            player.open(OTHER);
            platform.commit();
            try (var pixels = platform.renderPixels(resources)) {
                assertEquals(0xff00ff, rgb(pixels, 100, 100));
            }
            assertEquals(0, platform.runtime().activeTickers());
            assertNull(platform.commit());
        }
    }

    /// Cover crops to the allocated region even inside a larger unclipped parent.
    @Test void coverClip() {
        var backend = SyntheticMediaBackend.builder().build();
        try (var player = player(backend);
             var platform = HeadlessTestPlatform.create(new Size(240, 240), 1, Color.BLACK)) {
            player.open(CLIP);
            player.seekTo(Duration.ZERO);
            var view = VideoWidget.of(player).fit(ImageFit.COVER);
            platform.mount(BoxWidget.create().style(s -> s.paddingInline(20).paddingBlock(20)).child(view));
            var poster = new ImageHandle(new ImageResourceId(1), new Size(1, 1));
            try (var pixels = platform.renderPixels(resources(player, poster))) {
                assertEquals(0, rgb(pixels, 19, 120));
                assertNotEquals(0, rgb(pixels, 21, 120));
                assertNotEquals(0, rgb(pixels, 219, 120));
                assertEquals(0, rgb(pixels, 221, 120));
            }
        }
    }

    /// Decoded dimensions invalidate layout and a nested removal pauses after the write barrier.
    @Test void conditionalMount() {
        var backend = SyntheticMediaBackend.builder().videoSize(160, 120).build();
        try (var player = player(backend);
             var platform = HeadlessTestPlatform.create(new Size(400, 400), 1, Color.BLACK)) {
            var visible = Signal.ofBoolean(true);
            var view = VideoWidget.of(player);
            platform.mount(StackWidget.create().children(ShowWidget.when(visible, () -> view)));
            assertEquals(320, Objects.requireNonNull(view.layoutGeometry()).metrics().width());
            player.open(CLIP);
            player.play();
            platform.commit();
            var metrics = Objects.requireNonNull(view.layoutGeometry()).metrics();
            assertEquals(160, metrics.width());
            assertEquals(120, metrics.height());
            visible.set(false);
            platform.commit();
            assertFalse(view.isMounted());
            assertEquals(MediaState.PAUSED, player.state().peek());
        }
    }

    /// A stale coalesced frame cannot dirty a recycled view, and pause settings survive remount.
    @Test void viewLifetime() {
        var backend = SyntheticMediaBackend.builder().build();
        var queue = new Queue();
        try (var player = player(backend);
             var platform = HeadlessTestPlatform.create(new Size(200, 200), 1, Color.BLACK)) {
            var env = Environment.empty().with(Environment.UI_EXECUTOR, queue);
            var view = VideoWidget.of(player).pauseOnUnmount(false);
            player.open(CLIP);
            player.play();
            platform.mount(view, env);
            for (int i = 0; i < 10; i++) backend.lastSession().advance(Duration.ofMillis(40));
            assertEquals(1, queue.tasks.size());
            platform.runtime().unmount();
            platform.commit();
            assertEquals(MediaState.PLAYING, player.state().get());
            backend.lastSession().advance(Duration.ofSeconds(1));
            platform.mount(view.pauseOnUnmount(true), env);
            queue.drain();
            assertNull(platform.commit());
            platform.mount(VideoWidget.of(player), env);
            assertEquals(MediaState.PLAYING, player.state().get());
            backend.lastSession().advance(Duration.ofSeconds(1));
            assertEquals(1, queue.tasks.size());
            queue.drain();
            assertNotNull(platform.commit());
            platform.runtime().unmount();
            platform.commit();
            assertEquals(MediaState.PAUSED, player.state().get());
            assertEquals(0, platform.runtime().activeTickers());
        }
    }
}
