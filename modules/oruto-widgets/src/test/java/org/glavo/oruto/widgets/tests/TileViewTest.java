package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.widgets.TileCoord;
import org.glavo.oruto.widgets.TileDirection;
import org.glavo.oruto.widgets.TileSpec;
import org.glavo.oruto.widgets.TileViewWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies 2D {@link TileViewWidget} topology navigation, disallowed/missing exit resistance,
/// axis-locked dragging, nested {@link ScrollView} boundary handoff, {@link ActivityMode#HIDDEN}
/// hibernation of off-screen tiles, keyboard/gamepad parity, and zero idle tickers.
@NotNullByDefault
final class TileViewTest {
    private static Environment animatedEnv() {
        return DefaultWidgetSkins.apply(Themes.light()).environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH);
    }

    private static Environment reducedEnv() {
        return DefaultWidgetSkins.apply(Themes.light()).environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.REDUCED_MOTION, true);
    }

    private static void send(HeadlessTestPlatform h, PointerEvent e) {
        h.runtime().inputDispatcher().dispatch(e);
        h.commit();
    }

    private static PointerEvent touch(HeadlessTestPlatform h, PointerAction action, float x, float y, long t) {
        var hits = h.runtime().lastHitTestSnapshot();
        long gen = hits == null ? 1L : hits.surfaceGeneration();
        long ver = hits == null ? 0L : hits.commitVersion();
        return new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, action,
                x, y, action == PointerAction.UP ? 0f : 1f, 0f, 0f, false,
                action == PointerAction.MOVE ? 0 : 1,
                action == PointerAction.UP ? 0 : 1,
                0, t, gen, ver);
    }

    private static void settle(HeadlessTestPlatform h) {
        var rt = h.runtime();
        for (int i = 0; i < 64; i++) {
            h.advanceTime(Duration.ofMillis(16));
            h.commit();
            if (rt.activeTickers() == 0 && !rt.hasPendingWork()) {
                return;
            }
        }
        assertEquals(0, rt.activeTickers(), "Expected TileView spring ticker to settle idle");
    }

    /// Creates a cross topology: `center (0,0)` with `up (0,-1)`, `down (0,1)`, `left (-1,0)`, `right (1,0)`.
    /// `down` disallows exiting `UP` (demonstrating gated one-way transitions).
    private static List<TileSpec<String>> crossTopology() {
        return List.of(
                TileSpec.of("center", new TileCoord(0, 0), () -> Box.of(Text.of("Center"))),
                TileSpec.of("left", new TileCoord(-1, 0), () -> Box.of(Text.of("Left"))),
                TileSpec.of("right", new TileCoord(1, 0), () -> Box.of(Text.of("Right"))),
                TileSpec.of("up", new TileCoord(0, -1), () -> Box.of(Text.of("Up"))),
                TileSpec.of("down", new TileCoord(0, 1), () -> Box.of(Text.of("Down")),
                        EnumSet.of(TileDirection.LEFT, TileDirection.RIGHT, TileDirection.DOWN)));
    }

    /// Verifies 2D transitions, keyboard/gamepad parity, and disallowed/missing exit rejection.
    @Test
    void topologyNavigationExitsKeyboardAndGamepad() {
        var tv = TileViewWidget.of(crossTopology(), "center").showEdgeIndicators(true);
        try (var h = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE)) {
            h.mount(tv, reducedEnv());
            h.commit();
            assertEquals("center", tv.activeKey());
            assertEquals(ActivityMode.VISIBLE, tv.tileActivityMode("center"));
            assertEquals(0, h.runtime().activeTickers());
            h.renderFrame();

            // Focus and navigate in all four cardinal directions via keyboard.
            h.runtime().focusManager().requestFocus(new FocusTarget(tv), true);
            h.pressKey(PhysicalKey.LEFT, 0, null);
            assertEquals("left", tv.activeKey());
            assertEquals(ActivityMode.HIDDEN, tv.tileActivityMode("center"));
            assertEquals(ActivityMode.VISIBLE, tv.tileActivityMode("left"));

            // No tile further left -> rejected.
            h.pressKey(PhysicalKey.LEFT, 0, null);
            assertEquals("left", tv.activeKey());

            h.pressKey(PhysicalKey.RIGHT, 0, null);
            assertEquals("center", tv.activeKey());

            // Gamepad navigation up and back down.
            h.runtime().inputDispatcher().dispatch(new UINavigationEvent(UINavigationAction.UP, false, 1L, 100L));
            assertEquals("up", tv.activeKey());
            h.runtime().inputDispatcher().dispatch(new UINavigationEvent(UINavigationAction.DOWN, false, 1L, 200L));
            assertEquals("center", tv.activeKey());

            // Move down into gated tile which forbids exiting UP.
            h.pressKey(PhysicalKey.DOWN, 0, null);
            assertEquals("down", tv.activeKey());
            assertNull(tv.neighbor("down", TileDirection.UP));
            assertFalse(tv.navigate(TileDirection.UP));
            assertEquals("down", tv.activeKey());
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    /// Verifies axis-locked dragging avoids diagonal drift and rubber-bands missing exits.
    @Test
    void axisLockedDragAndRubberBandResistance() {
        var tv = TileViewWidget.of(crossTopology(), "center").overscrollResistance(0.35f).snapThreshold(0.33f);
        try (var h = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE)) {
            h.mount(tv, animatedEnv());
            h.commit();

            // Diagonal gesture dominated by horizontal travel locks strictly to HORIZONTAL.
            long t = 1_000_000_000L;
            send(h, touch(h, PointerAction.DOWN, 160f, 120f, t));
            t += 16_000_000L;
            send(h, touch(h, PointerAction.MOVE, 120f, 102f, t));
            assertEquals(ScrollAxis.HORIZONTAL, tv.lockedAxis());
            assertEquals(-40f, tv.dragOffset(), 0.01f);
            assertEquals(ActivityMode.VISIBLE, tv.tileActivityMode("center"));
            assertEquals(ActivityMode.VISIBLE, tv.tileActivityMode("right"));

            // Continue past snap threshold and release -> commits right tile and settles idle.
            t += 16_000_000L;
            send(h, touch(h, PointerAction.MOVE, 30f, 90f, t));
            t += 16_000_000L;
            send(h, touch(h, PointerAction.UP, 30f, 90f, t));
            settle(h);
            assertEquals("right", tv.activeKey());
            assertEquals(ActivityMode.VISIBLE, tv.tileActivityMode("right"));
            assertEquals(ActivityMode.HIDDEN, tv.tileActivityMode("center"));
            assertEquals(0, h.runtime().activeTickers());

            // Dragging further RIGHT from "right" (missing exit) applies damped resistance and snaps back.
            t += 16_000_000L;
            send(h, touch(h, PointerAction.DOWN, 200f, 120f, t));
            t += 16_000_000L;
            send(h, touch(h, PointerAction.MOVE, 20f, 120f, t));
            assertTrue(tv.dragOffset() < 0f && Math.abs(tv.dragOffset()) < 180f,
                    "Expected damped rubber-band offset, got " + tv.dragOffset());
            t += 16_000_000L;
            send(h, touch(h, PointerAction.UP, 20f, 120f, t));
            settle(h);
            assertEquals("right", tv.activeKey());
            assertEquals(0f, tv.dragOffset(), 0.01f);
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    /// Verifies off-screen tile hibernation pauses frame tickers & reactive effects while preserving local state.
    @Test
    void hiddenTileHibernatesTickersAndEffectsWhilePreservingState() {
        var tickerRuns = new AtomicInteger();
        var effectRuns = new AtomicInteger();
        var counter = Signal.ofInt(0);

        Widget tickerTile = new Widget() {
            @Override
            protected void onMount() {
                super.onMount();
                whenActive(scope -> {
                    scope.effect(() -> {
                        counter.get();
                        effectRuns.incrementAndGet();
                    });
                    runtime().addTicker(scope, new FrameTicker() {
                        @Override public boolean isActive() { return true; }
                        @Override public void tick(long frameTimeNanos) { tickerRuns.incrementAndGet(); }
                    });
                });
            }
        };

        var tiles = List.of(
                TileSpec.of("home", new TileCoord(0, 0), () -> () -> tickerTile),
                TileSpec.of("other", new TileCoord(1, 0), () -> Box.of(Text.of("Other"))));
        var tv = TileViewWidget.of(tiles, "home");

        try (var h = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE)) {
            h.mount(tv, reducedEnv());
            h.commit();

            assertEquals(1, effectRuns.get());
            assertTrue(h.runtime().activeTickers() > 0, "Visible home tile ticker should be active");
            h.advanceTime(Duration.ofMillis(16));
            h.commit();
            assertTrue(tickerRuns.get() > 0);

            // Navigate away: home enters ActivityMode.HIDDEN so its ticker & effects pause immediately.
            tv.navigate(TileDirection.RIGHT);
            h.commit();
            assertEquals(ActivityMode.HIDDEN, tv.tileActivityMode("home"));
            assertEquals(ActivityMode.VISIBLE, tv.tileActivityMode("other"));
            assertEquals(0, h.runtime().activeTickers(), "Hidden tile ticker must pause when off-screen");

            int ticksBefore = tickerRuns.get();
            int effectsBefore = effectRuns.get();
            counter.set(42);
            h.advanceTime(Duration.ofMillis(32));
            h.commit();
            assertEquals(ticksBefore, tickerRuns.get(), "Hidden tile ticker must not tick");
            assertEquals(effectsBefore, effectRuns.get(), "Hidden tile effect must not rerun");

            // Return to home: same instance reactivates and observes latest signal value.
            tv.navigate(TileDirection.LEFT);
            h.commit();
            assertEquals(ActivityMode.VISIBLE, tv.tileActivityMode("home"));
            assertEquals(ActivityMode.HIDDEN, tv.tileActivityMode("other"));
            assertTrue(effectRuns.get() > effectsBefore, "Reactivated tile effect should observe updates");
            assertTrue(h.runtime().activeTickers() > 0, "Reactivated tile ticker should resume");
        }
    }

    /// Verifies nested {@link ScrollView} consumes vertical scroll first and hands off boundary overscroll to {@link TileViewWidget}.
    @Test
    void nestedScrollViewHandoffAtBoundary() {
        var sc = new ScrollController();
        var tiles = List.of(
                TileSpec.of("top", new TileCoord(0, 0), () -> ScrollView.vertical(sc, Box.create().size(320, 600))),
                TileSpec.of("bottom", new TileCoord(0, 1), () -> Box.of(Text.of("Bottom"))));
        var tv = TileViewWidget.of(tiles, "top").snapThreshold(0.30f);

        try (var h = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE)) {
            h.mount(tv, reducedEnv());
            h.commit();

            // Jump inner scroll to bottom boundary first (maxY = 600 - 240 = 360).
            sc.jumpTo(360d);
            h.commit();
            assertEquals(360d, sc.offset(), 0.5d);

            // Dragging upward at bottom boundary transfers residual delta to TileView -> DOWN neighbor.
            long t = 1_000_000_000L;
            send(h, touch(h, PointerAction.DOWN, 160f, 200f, t));
            t += 16_000_000L;
            send(h, touch(h, PointerAction.MOVE, 160f, 80f, t));
            assertTrue(tv.dragOffset() < 0f || "bottom".equals(tv.activeKey()),
                    "Expected overscroll handoff toward bottom tile, active=" + tv.activeKey()
                            + ", dragOffset=" + tv.dragOffset());
            t += 16_000_000L;
            send(h, touch(h, PointerAction.UP, 160f, 80f, t));
            assertEquals("bottom", tv.activeKey());
            assertEquals(ActivityMode.HIDDEN, tv.tileActivityMode("top"));
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    /// Verifies interrupting an animated transition with a tap immediately hibernates the outgoing tile.
    @Test
    void tapInterruptingAnimatedTransitionHibernatesOutgoingTile() {
        var tv = TileViewWidget.of(crossTopology(), "center");
        try (var h = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE)) {
            h.mount(tv, animatedEnv());
            h.commit();

            assertTrue(tv.navigate(TileDirection.RIGHT));
            h.advanceTime(Duration.ofMillis(16));
            h.commit();
            assertEquals("right", tv.activeKey());
            assertTrue(tv.isTransitioning(), "Expected transition spring to be active mid-flight");

            // Tap without exceeding touch slop interrupts the transition.
            send(h, touch(h, PointerAction.DOWN, 160f, 120f, 1_000_000_000L));
            send(h, touch(h, PointerAction.UP, 160f, 120f, 1_016_000_000L));
            h.commit();

            assertEquals("right", tv.activeKey());
            assertEquals(ActivityMode.VISIBLE, tv.tileActivityMode("right"));
            assertEquals(ActivityMode.HIDDEN, tv.tileActivityMode("center"));
            assertEquals(0f, tv.dragOffset(), 0.001f);
            assertEquals(0, h.runtime().activeTickers());
        }
    }
}
