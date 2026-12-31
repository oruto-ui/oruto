package org.glavo.oruto.media.tests;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.MediaBackendRegistry;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/// Browser provider selection and platform slot lifetimes without a network or decoder.
@NotNullByDefault
class WebVideoMediaBackendTest {
    /// Host identity for provider selection only.
    @NotNullByDefault
    record Host(String name) implements PlatformHost {
        /// No event loop is needed for discovery.
        @Override public HostEventLoop eventLoop() { throw new AssertionError(); }
        /// No window is needed for discovery.
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { throw new AssertionError(); }
        /// Fixed clock.
        @Override public long nanoTime() { return 0; }
        /// No platform resources.
        @Override public void close() {}
    }

    /// Discovery scopes source support to one environment without mutating shared providers.
    @Test void selection() {
        var config = MediaPlayerConfig.DEFAULT;
        assertNull(MediaBackendRegistry.select(config, null));
        for (var name : List.of("win32", "macos", "xdg")) {
            assertNull(MediaBackendRegistry.select(config, new Host(name)));
        }
        var web = Objects.requireNonNull(MediaBackendRegistry.select(config, new Host("web")));
        var wasm = Objects.requireNonNull(MediaBackendRegistry.select(config, new Host("wasm")));
        var file = MediaSource.of(Path.of("movie.mp4"));
        assertTrue(web.supportsSource(file));
        assertFalse(wasm.supportsSource(file));
        for (var provider : List.of(web, wasm)) {
            assertEquals("web-video", provider.id());
            assertTrue(provider.supportsSource(MediaSource.ofBytes(new byte[]{1}, null)));
            for (String url : List.of("http://example.org/a", "https://example.org/v", "blob:abc",
                    "data:video/mp4;base64,AA==", "movie.webm")) {
                assertTrue(provider.supportsSource(MediaSource.of(URI.create(url))));
            }
            assertFalse(provider.supportsSource(MediaSource.of(URI.create("file:/a"))));
            assertFalse(provider.supportsSource(MediaSource.of(URI.create("/a"), Map.of("X-Test", "a"))));
        }
        try (var player = MediaPlayer.create(config, new Host("wasm"), Runnable::run)) {
            player.open(file);
            assertEquals(MediaErrorCode.UNSUPPORTED_SOURCE, Objects.requireNonNull(player.error().get()).code());
        }
        assertEquals(NativeViewSlotKind.IFRAME, new NativeViewSlotConfig("Legacy", false).kind());
    }

    /// Recording video child for a virtual output surface.
    @NotNullByDefault
    static final class Slot implements NativeViewHostCapability, NativeViewHandle, WebVideoSlotCapability {
        /// Commands in submission order.
        final List<String> calls = new ArrayList<>();
        /// Active browser callback.
        @Nullable WebVideoEventListener events;
        /// Latest placement.
        @Nullable NativeViewPlacement placement;
        /// DOM host.
        @Override public NativeViewContainerKind containerKind() { return NativeViewContainerKind.WEB_DOM; }
        /// No OS handle.
        @Override public long parentNativeHandle() { return 0; }
        /// Records creation of a native video child.
        @Override public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
            assertEquals(NativeViewSlotKind.VIDEO, config.kind());
            return this;
        }
        /// Only video is available.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == WebVideoSlotCapability.class ? type.cast(this) : null;
        }
        /// Stable identity.
        @Override public long viewId() { return 1; }
        /// Records committed geometry.
        @Override public void updatePlacement(NativeViewPlacement value) { placement = value; }
        /// No keyboard focus.
        @Override public void requestFocus() {}
        /// No shortcuts.
        @Override public void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> value) {}
        /// Records URLs with their generation.
        @Override public void openURL(long gen, String url) { calls.add("open " + gen + " " + url); }
        /// Records a byte load.
        @Override public void openBytes(long gen, byte[] data, @Nullable String mimeType) { calls.add("bytes " + gen); }
        /// Records a local file load.
        @Override public void openFile(long gen, Path path, @Nullable String mimeType) { calls.add("file " + gen); }
        /// Records a playback request.
        @Override public void play() { calls.add("play"); }
        /// Records pause.
        @Override public void pause() { calls.add("pause"); }
        /// Records source retirement.
        @Override public void stop() { calls.add("stop"); }
        /// Records a seek.
        @Override public void seekToSeconds(double seconds) { calls.add("seek " + seconds); }
        /// Records gain.
        @Override public void setVolume(float value) { calls.add("volume " + value); }
        /// Records mute.
        @Override public void setMuted(boolean value) { calls.add("muted " + value); }
        /// Records speed.
        @Override public void setPlaybackRate(float value) { calls.add("rate " + value); }
        /// Records looping.
        @Override public void setLooping(boolean value) { calls.add("loop " + value); }
        /// Records CSS fit.
        @Override public void setObjectFit(String value) { calls.add("fit " + value); }
        /// Records track selection.
        @Override public void selectTrack(String kind, @Nullable String trackId) { calls.add(kind + " " + trackId); }
        /// Replaces the event target.
        @Override public void setEventListener(@Nullable WebVideoEventListener listener) { events = listener; }
        /// Requires disconnection before removal.
        @Override public void close() {
            assertNull(events);
            calls.add("close");
        }
    }

    /// Replays pre-mount requests, translates browser events and follows modal occlusion.
    @Test void playbackAndPlacement() {
        var slot = new Slot();
        try (var player = MediaPlayer.create(MediaPlayerConfig.DEFAULT, new Host("web"), Runnable::run);
             var host = new VirtualOutputHost(System::nanoTime, 2)) {
            player.open(MediaSource.of(URI.create("movie.mp4")));
            player.volume(0.6f);
            player.muted(true);
            player.playbackRate(1.5f);
            player.looping(true);
            player.seekTo(Duration.ofMillis(1500));
            player.selectTrack(MediaTrackKind.SUBTITLE, "en");
            player.play();
            var surface = host.createWindow(new WindowDescriptor("Video", new Size(320, 180), true, true));
            surface.setNativeViewHost(slot);
            try (var session = new WindowHostSession(host, surface, new UIRuntime(), (s, scene, damage) -> true,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var view = VideoWidget.of(player).fit(ImageFit.COVER);
                var root = StackWidget.create().children(view);
                session.mount(root);
                assertEquals(List.of("fit cover", "volume 0.6", "muted true", "rate 1.5", "loop true",
                        "open 1 movie.mp4", "seek 1.5", "SUBTITLE en", "play"), slot.calls);
                var placement = Objects.requireNonNull(slot.placement);
                assertTrue(placement.visible());
                assertFalse(placement.occludedByModal());
                assertEquals(new IntRect(0, 0, 640, 360), placement.physicalBounds());
                assertEquals(placement.physicalBounds(), placement.physicalClip());
                var listener = Objects.requireNonNull(slot.events);
                listener.onPrepared(1, 7.25, 320, 180, List.of(new WebVideoTrackInfo("en", "SUBTITLE", null, "en", true)));
                assertEquals(MediaState.READY, player.state().get());
                assertEquals(Duration.ofMillis(7250), player.duration().get());
                assertTrue(player.tracks().get().getFirst().selected());
                listener.onState(1, "PLAYING");
                listener.onPosition(1, 1.5);
                listener.onBuffered(1, 5);
                listener.onVideoSize(1, 640, 360);
                listener.onTracks(1, List.of());
                assertTrue(player.tracks().get().isEmpty());
                assertEquals(Duration.ofMillis(1500), player.position().get());
                assertEquals(Duration.ofSeconds(5), player.buffered().get());
                assertEquals(new Size(640, 360), player.videoSize().get());
                view.fit(ImageFit.FILL);
                assertEquals("fit fill", slot.calls.getLast());
                root.children(view, BoxWidget.create().size(320, 180).hitTestPolicy(HitTestPolicy.MODAL_BARRIER));
                session.commit();
                assertTrue(Objects.requireNonNull(slot.placement).occludedByModal());
                listener.onEnded(1);
                assertEquals(MediaState.ENDED, player.state().get());
                player.open(MediaSource.ofBytes(new byte[]{0}, null));
                listener.onError(1, "INTERNAL", "Stale");
                listener.onState(1, "PAUSED");
                listener.onPosition(1, 7);
                assertEquals(Duration.ZERO, player.position().get());
                assertEquals(MediaState.OPENING, player.state().get());
                listener.onError(2, "DECODE_FAILED", "Bad frame");
                assertEquals(MediaErrorCode.DECODE_FAILED, Objects.requireNonNull(player.error().get()).code());
                player.open(MediaSource.of(Path.of("next.mp4")));
                listener.onPrepared(3, 20, 320, 180, List.of());
                player.play();
                listener.onState(3, "PLAYING");
                assertEquals(MediaState.PLAYING, player.state().peek());
                session.mount(BoxWidget.create());
                assertEquals("close", slot.calls.getLast());
                assertEquals(MediaState.PAUSED, player.state().peek());
                assertEquals("stop", slot.calls.get(slot.calls.size() - 2));
                player.stop();
                slot.calls.clear();
                session.mount(VideoWidget.of(player));
                assertFalse(slot.calls.contains("file 3"));
                player.play();
                assertEquals(List.of("file 3", "play"), slot.calls.subList(slot.calls.size() - 2, slot.calls.size()));
                assertEquals(0, session.runtime().activeTickers());
            }
        }
    }
}
