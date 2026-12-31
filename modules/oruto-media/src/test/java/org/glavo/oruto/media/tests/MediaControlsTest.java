package org.glavo.oruto.media.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.SyntheticMediaBackend;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Objects;

import static org.glavo.oruto.media.MediaControlsWidget.*;
import static org.junit.jupiter.api.Assertions.*;

/// Transport interactions use committed part geometry and a deterministic clock.
@NotNullByDefault
final class MediaControlsTest {
    /// Mounted toolbar and synthetic session.
    @NotNullByDefault
    private static final class Fixture implements AutoCloseable {
        /// Real dispatcher and layout.
        final HeadlessTestPlatform ui = HeadlessTestPlatform.create(new Size(560, 180), 1, Color.BLACK);
        /// Frame-capable provider.
        final SyntheticMediaBackend backend = SyntheticMediaBackend.builder().build();
        /// Synchronous session.
        final MediaPlayer player = MediaPlayer.create(MediaPlayerConfig.builder().explicitProvider(backend).build(),
                null, Runnable::run);
        /// Fullscreen invocation count.
        int calls;
        /// Target toolbar.
        final MediaControlsWidget controls = MediaControlsWidget.of(player).onFullscreenToggle(() -> calls++);

        /// Supplies a ten-second clip.
        Fixture() { player.open(MediaBackendSwitchingTest.CLIP); }

        /// Looks up actual viewport coordinates.
        Rect rect(PartId id) {
            return Objects.requireNonNull(Objects.requireNonNull(ui.runtime().lastHitTestSnapshot())
                    .entry(controls, id)).worldBounds();
        }

        /// Activates a command by hit testing.
        void click(PartId id) { ui.click(rect(id).centerX(), rect(id).centerY()); }

        /// Moves the same touch contact through the timeline.
        void sample(PointerAction action, float fraction) {
            var hits = Objects.requireNonNull(ui.runtime().lastHitTestSnapshot());
            var box = rect(SEEK_BAR);
            ui.runtime().inputDispatcher().dispatch(new PointerEvent(5, PointerKind.TOUCH, action,
                    box.x() + box.width() * fraction, box.centerY(), ui.nowNanos(), hits.surfaceGeneration(),
                    hits.commitVersion()));
            ui.commit();
        }

        /// Releases the mounted tree before the player.
        @Override public void close() { ui.close(); player.close(); }
    }

    /// All commands and sliders expose the same behavior to pointer and semantic clients.
    @Test void transport() {
        try (var f = new Fixture()) {
            f.ui.mount(f.controls);
            var p = f.player;
            assertEquals(SemanticRole.TOOLBAR, f.controls.semanticRole());
            assertNotNull(f.ui.findByRoleAndName(SemanticRole.BUTTON, "Play"));
            f.click(PLAY_PAUSE);
            assertEquals(MediaState.PLAYING, p.state().peek());
            assertEquals(0, f.ui.runtime().activeTickers());
            f.click(PLAY_PAUSE);
            f.click(STEP_FORWARD);
            assertTrue(p.position().peek().isPositive());
            f.click(STEP_BACK);
            assertEquals(Duration.ZERO, p.position().peek());
            f.click(MUTE);
            assertTrue(p.muted().peek());
            var r = f.rect(VOLUME_BAR);
            f.ui.drag(r.x() + 1, r.centerY(), r.centerX(), r.centerY(), 4, PointerKind.TOUCH);
            assertEquals(.5f, p.volume().peek(), .01f);
            assertFalse(p.muted().peek());
            f.click(RATE);
            assertEquals(1.25f, p.playbackRate().peek());
            f.click(FULLSCREEN);
            assertEquals(1, f.calls);
            f.sample(PointerAction.DOWN, .1f);
            f.sample(PointerAction.MOVE, .6f);
            assertTrue(f.controls.isScrubbing());
            assertEquals(6000, f.controls.displayedPosition().toMillis(), 1);
            assertEquals(Duration.ZERO, p.position().peek());
            var seek = f.controls.subParts().stream().filter(part -> part.id() == SEEK_BAR).findFirst().orElseThrow();
            assertEquals(SemanticRole.SLIDER, seek.role());
            assertEquals(0d, seek.valueMin());
            assertEquals(10d, seek.valueMax());
            assertEquals(6d, seek.valueNow(), .001);
            f.sample(PointerAction.UP, .5f);
            assertFalse(f.controls.isScrubbing());
            assertEquals(Duration.ofSeconds(5), p.position().peek());
            f.sample(PointerAction.DOWN, .2f);
            f.sample(PointerAction.CANCEL, .8f);
            assertFalse(f.controls.isScrubbing());
            assertEquals(Duration.ofSeconds(5), p.position().peek());
            assertEquals(0, f.ui.runtime().activeTickers());
        }
    }

    /// A horizontal touch scrub cannot promote ancestor scrolling.
    @Test void capture() {
        try (var f = new Fixture()) {
            var scroll = ScrollViewWidget.of(f.controls).fitWidth(false);
            f.ui.mount(scroll);
            f.sample(PointerAction.DOWN, .5f);
            f.sample(PointerAction.MOVE, .25f);
            f.sample(PointerAction.UP, .25f);
            assertEquals(0, scroll.scrollTranslationX());
            assertEquals(2500, f.player.position().peek().toMillis(), 1);
        }
    }

    /// Keyboard routing works with focus on an individual part.
    @Test void shortcuts() {
        try (var f = new Fixture()) {
            f.ui.mount(f.controls);
            f.click(PLAY_PAUSE);
            var p = f.player;
            f.ui.pressKey(PhysicalKey.K, 0, null);
            assertEquals(MediaState.PAUSED, p.state().peek());
            f.ui.pressKey(PhysicalKey.RIGHT, 0, null);
            assertEquals(5, p.position().peek().toSeconds());
            f.ui.pressKey(PhysicalKey.LEFT, 0, null);
            assertEquals(Duration.ZERO, p.position().peek());
            f.ui.pressKey(PhysicalKey.END, 0, null);
            assertEquals(p.duration().peek(), p.position().peek());
            f.ui.pressKey(PhysicalKey.HOME, 0, null);
            f.ui.pressKey(PhysicalKey.PERIOD, 0, null);
            assertTrue(p.position().peek().isPositive());
            f.ui.pressKey(PhysicalKey.COMMA, 0, null);
            assertEquals(Duration.ZERO, p.position().peek());
            f.ui.pressKey(PhysicalKey.DOWN, 0, null);
            assertEquals(.95f, p.volume().peek(), .001f);
            f.ui.pressKey(PhysicalKey.UP, 0, null);
            assertEquals(1f, p.volume().peek());
            f.ui.pressKey(PhysicalKey.M, 0, null);
            assertTrue(p.muted().peek());
            f.ui.pressKey(PhysicalKey.SPACE, 0, null);
            assertEquals(MediaState.PLAYING, p.state().peek());
        }
    }

    /// The toolbar consumes its own taps and only a viewport double tap invokes fullscreen.
    @Test void viewport() {
        try (var f = new Fixture()) {
            var view = MediaPlayerWidget.of(f.player).onFullscreenToggle(() -> f.calls++);
            f.ui.mount(view);
            f.ui.click(100, 45);
            f.ui.click(100, 45);
            assertEquals(1, f.calls);
            assertEquals(MediaState.READY, f.player.state().peek());
            var play = Objects.requireNonNull(Objects.requireNonNull(f.ui.runtime().lastHitTestSnapshot())
                    .entry(view.controls(), PLAY_PAUSE)).worldBounds();
            f.ui.click(play.centerX(), play.centerY());
            assertEquals(MediaState.PLAYING, f.player.state().peek());
            view.showControls(false);
            f.ui.commit();
            assertTrue(view.controls().subParts().isEmpty());
            assertNull(Objects.requireNonNull(f.ui.runtime().lastHitTestSnapshot()).entry(view.controls(), PLAY_PAUSE));
            f.backend.lastSession().simulateBuffering(true);
            f.ui.commit();
            assertEquals(0, f.ui.runtime().activeTickers());
            f.backend.lastSession().simulateError(new MediaError(MediaErrorCode.IO_ERROR, "Test", null));
            f.ui.commit();
            assertEquals(0, f.ui.runtime().activeTickers());
            assertNull(f.ui.runtime().lastFailure());
        }
    }

    /// Switching providers retires unsupported targets without remounting the player view.
    @Test void switching() {
        try (var f = new Fixture()) {
            var view = MediaPlayerWidget.of(f.player);
            f.ui.mount(view);
            f.ui.click(100, 40);
            assertEquals(MediaState.PLAYING, f.player.state().peek());
            assertEquals(0, f.ui.runtime().activeTickers());
            assertTrue(f.player.switchBackend(new MediaBackendSwitchingTest.Backend("basic",
                    SyntheticMediaBackend.builder().build())));
            f.ui.commit();
            for (var id : new PartId[]{STEP_BACK, STEP_FORWARD, RATE, FULLSCREEN}) {
                assertNull(Objects.requireNonNull(f.ui.runtime().lastHitTestSnapshot()).entry(view.controls(), id));
            }
            assertTrue(f.player.switchBackend(f.backend));
            f.ui.commit();
            assertNotNull(Objects.requireNonNull(f.ui.runtime().lastHitTestSnapshot()).entry(view.controls(), STEP_BACK));
            assertEquals(0, f.ui.runtime().activeTickers());
        }
    }
}
