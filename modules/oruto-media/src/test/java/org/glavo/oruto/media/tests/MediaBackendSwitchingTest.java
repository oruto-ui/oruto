package org.glavo.oruto.media.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.*;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/// Source retries and presentation handoffs using only deterministic engines.
@NotNullByDefault
class MediaBackendSwitchingTest {
    /// Opaque source shared by all test providers.
    static final MediaSource CLIP = MediaSource.of(URI.create("movie.mp4"));
    /// Clock value retained across switches.
    private static final Duration CLOCK = Duration.ofMillis(4200);
    /// Recoverable probe failure.
    private static final MediaError UNSUPPORTED = new MediaError(MediaErrorCode.UNSUPPORTED_FORMAT, "Format", null);

    /// Distinguishable synthetic sessions with observable shutdown.
    @NotNullByDefault
    record Backend(String id, SyntheticMediaBackend decoder) implements MediaBackendProvider {
        /// Simulated devices have identical priority.
        @Override public int priority() { return 1; }
        /// Synthetic feature set.
        @Override public MediaCapabilities capabilities() {
            return id.equals("basic") ? MediaCapabilities.NONE : decoder.capabilities();
        }
        /// Explicit unavailable device.
        @Override public boolean isAvailable(@Nullable PlatformHost host) { return !id.equals("missing"); }
        /// Rejects sources before open when configured.
        @Override public boolean supportsSource(MediaSource source) { return decoder.supportsSource(source); }
        /// Names the engine independently of its synthetic decoder.
        @Override public MediaEngine create(MediaPlayerConfig config, ExternalSurfaceChannel channel,
                                            MediaEngineCallbacks callbacks, @Nullable PlatformHost host) {
            var session = decoder.create(config, channel, callbacks, host);
            return new MediaEngine() {
                /// Test backend identity.
                @Override public String backendId() { return id; }
                /// Active features.
                @Override public MediaCapabilities capabilities() { return Backend.this.capabilities(); }
                /// All retries must preserve source identity.
                @Override public void open(MediaSource source, long generation) {
                    assertSame(CLIP, source);
                    session.open(source, generation);
                }
                /// Starts playback.
                @Override public void play() { session.play(); }
                /// Pauses playback.
                @Override public void pause() { session.pause(); }
                /// Stops playback.
                @Override public void stop() { session.stop(); }
                /// Produces a frame immediately.
                @Override public void seekTo(Duration value) { session.seekTo(value); }
                /// Restores volume.
                @Override public void setVolume(float value) { session.setVolume(value); }
                /// Restores mute.
                @Override public void setMuted(boolean value) { session.setMuted(value); }
                /// Restores rate.
                @Override public void setPlaybackRate(float value) { session.setPlaybackRate(value); }
                /// Restores looping.
                @Override public void setLooping(boolean value) { session.setLooping(value); }
                /// Selects streams.
                @Override public void selectTrack(MediaTrackKind kind, @Nullable String trackId) {
                    session.selectTrack(kind, trackId);
                }
                /// Stops the clock and simulates a late error from a retired decoder.
                @Override public void close() {
                    session.close();
                    session.injectStaleCallback(session.generation(), UNSUPPORTED);
                }
            };
        }
    }

    /// Creates a deterministic player with a strict first backend.
    private static MediaPlayerConfig config(Backend first) {
        return MediaPlayerConfig.builder().explicitProvider(first).build();
    }

    /// Preserves controls, clock and mount while the new decoder publishes a different sized frame.
    @Test void playingSwitch() {
        var first = new Backend("backend-a", SyntheticMediaBackend.builder().videoSize(64, 48).build());
        var second = new Backend("backend-b", SyntheticMediaBackend.builder().videoSize(32, 24).build());
        try (var player = MediaPlayer.create(config(first), null, Runnable::run);
             var host = new VirtualOutputHost()) {
            var surface = host.createWindow(new WindowDescriptor("Video", new Size(64, 48), true, true));
            try (var session = new WindowHostSession(host, surface, new UIRuntime(), (s, scene, damage) -> true,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var view = VideoWidget.of(player);
                session.mount(view);
                var mount = view.mountId();
                player.open(CLIP);
                player.play();
                player.volume(0.4f);
                player.playbackRate(1.5f);
                player.looping(true);
                player.muted(true);
                var old = first.decoder.lastSession();
                old.advance(Duration.ofMillis(2800));
                assertEquals(CLOCK, player.position().peek());
                var channel = player.surfaceChannel();
                long revision = channel.viewRevision();
                assertFalse(player.switchBackend("absent"));
                assertFalse(player.switchBackend(new Backend("missing", second.decoder)));
                assertEquals("backend-a", player.backendId());
                assertTrue(player.switchBackend(second));
                var next = second.decoder.lastSession();
                assertTrue(next.generation() > old.generation());
                old.injectStaleCallback(old.generation(), Duration.ZERO);
                old.injectStaleCallback(old.generation(), UNSUPPORTED);
                old.advance(Duration.ofSeconds(1));
                assertEquals(revision + 1, channel.viewRevision());
                assertSame(channel, player.surfaceChannel());
                assertEquals("backend-b", player.backendIdSignal().get());
                assertEquals(second.capabilities(), player.capabilitiesSignal().get());
                assertEquals(MediaState.PLAYING, player.state().peek());
                assertEquals(CLOCK, player.position().peek());
                assertNull(player.error().peek());
                assertEquals(0.4f, next.volume());
                assertEquals(1.5f, next.playbackRate());
                assertTrue(next.looping());
                assertTrue(next.muted());
                host.drainPending();
                session.commit();
                assertEquals(mount, view.mountId());
                assertEquals(32, Objects.requireNonNull(session.resolveExternalPixelFrame(channel.viewId())).width());
                assertEquals(0, session.runtime().activeTickers());
            }
        }
    }

    /// Native playback seeks before resuming, then releases the slot when returning to software.
    @Test void nativeSwitch() {
        var backend = new Backend("software", SyntheticMediaBackend.builder().build());
        var slot = new WebVideoMediaBackendTest.Slot();
        var web = new WebVideoMediaBackendTest.Host("web");
        try (var player = MediaPlayer.create(config(backend), web, Runnable::run);
             var host = new VirtualOutputHost()) {
            var surface = host.createWindow(new WindowDescriptor("Video", new Size(320, 180), true, true));
            surface.setNativeViewHost(slot);
            try (var session = new WindowHostSession(host, surface, new UIRuntime(), (s, scene, damage) -> true,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var view = VideoWidget.of(player);
                session.mount(view);
                var mount = view.mountId();
                player.open(CLIP);
                player.play();
                player.seekTo(CLOCK);
                assertTrue(player.switchBackend("web-video"));
                assertEquals("open 2 movie.mp4", slot.calls.getLast());
                assertFalse(slot.calls.contains("play"));
                var listener = Objects.requireNonNull(slot.events);
                listener.onPrepared(2, 10, 320, 180, List.of());
                assertEquals(List.of("seek 4.2", "play"), slot.calls.subList(slot.calls.size() - 2, slot.calls.size()));
                listener.onState(2, "PLAYING");
                session.commit();
                assertTrue(Objects.requireNonNull(slot.placement).visible());
                assertTrue(player.switchBackend(backend));
                assertNull(slot.events);
                assertEquals(List.of("stop", "close"), slot.calls.subList(slot.calls.size() - 2, slot.calls.size()));
                session.commit();
                assertEquals(mount, view.mountId());
                assertEquals(MediaState.PLAYING, player.state().peek());
                assertEquals(CLOCK, player.position().peek());
                assertNotNull(session.resolveExternalPixelFrame(player.surfaceChannel().viewId()));
            }
        }
    }

    /// Unsupported probes and asynchronous format errors fall through without publishing intermediate failures.
    @Test void fallback() {
        var probe = new Backend("probe", SyntheticMediaBackend.builder().failOnSource(source -> true).build());
        var first = new Backend("backend-a", SyntheticMediaBackend.builder().build());
        var second = new Backend("backend-b", SyntheticMediaBackend.builder().build());
        var config = MediaPlayerConfig.builder().backendSelector((available, host, env) ->
                List.of(probe, first, second)).build();
        var work = new ArrayDeque<Runnable>();
        try (var player = MediaPlayer.create(config, null, work::add)) {
            player.open(CLIP);
            assertEquals("backend-a", player.backendId());
            first.decoder.lastSession().simulateError(UNSUPPORTED);
            while (!work.isEmpty()) {
                work.remove().run();
                assertNull(player.error().peek());
            }
            assertEquals("backend-b", player.backendId());
            assertEquals(MediaState.READY, player.state().peek());
            second.decoder.lastSession().simulateError(UNSUPPORTED);
            while (!work.isEmpty()) work.remove().run();
            assertSame(UNSUPPORTED, player.error().peek());
            player.open(CLIP);
            while (!work.isEmpty()) work.remove().run();
            assertEquals("backend-a", player.backendId());
            assertEquals(MediaState.READY, player.state().peek());
        }
    }

    /// Identifiers skip missing backends and duplicates, while an explicit choice remains strict.
    @Test void namedProviders() {
        var web = new WebVideoMediaBackendTest.Host("web");
        var builder = MediaPlayerConfig.builder().backendFallbackOrder("missing", "web-video", "web-video");
        assertEquals(1, MediaBackendRegistry.selectChain(builder.build(), web).size());
        var missing = new Backend("missing", SyntheticMediaBackend.builder().build());
        assertTrue(MediaBackendRegistry.selectChain(builder.explicitProvider(missing).build(), web).isEmpty());
    }
}
