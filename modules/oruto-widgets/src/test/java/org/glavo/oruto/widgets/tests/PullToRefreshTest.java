package org.glavo.oruto.widgets.tests;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.PullToRefresh;
import org.glavo.oruto.widgets.PullToRefreshWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link PullToRefresh} and {@link PullToRefreshWidget} nested scroll accumulation,
/// unwind via {@code onPreScroll}, threshold firing, spring-back zero-idle-cost, and reduced motion.
@NotNullByDefault
final class PullToRefreshTest {
    /// Creates a themed environment with in-memory fonts.
    private static Environment env() {
        return Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Dispatches a pointer event against the current hit-test snapshot.
    private static void send(HeadlessTestPlatform h, PointerEvent event) {
        h.runtime().inputDispatcher().dispatch(event);
        h.commit();
    }

    /// Simulates a vertical pointer drag without releasing yet.
    private static long dragMove(HeadlessTestPlatform h, float x, float y0, float y1, int steps, long t0) {
        long t = t0;
        send(h, touch(h, PointerAction.DOWN, x, y0, 1f, 1, 1, t));
        for (int i = 1; i <= steps; i++) {
            float y = y0 + (y1 - y0) * (i / (float) steps);
            t += 16_000_000L;
            send(h, touch(h, PointerAction.MOVE, x, y, 1f, 0, 1, t));
        }
        return t;
    }

    /// Creates a canonical touch pointer sample bound to the current snapshot.
    private static PointerEvent touch(HeadlessTestPlatform h, PointerAction action, float x, float y, float pressure,
                                      int button, int buttons, long t) {
        var hits = h.runtime().lastHitTestSnapshot();
        long gen = hits == null ? 1L : hits.surfaceGeneration();
        long ver = hits == null ? 0L : hits.commitVersion();
        return new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, action,
                x, y, pressure, 0f, 0f, false, button, buttons, 0, t, gen, ver);
    }

    @Test
    void pullsUnwindsTriggersRefreshAndSettlesWithZeroTickers() {
        var refreshing = Signal.ofBoolean(false);
        var refreshes = new AtomicInteger();
        var listCtrl = new ScrollController();
        var root = (PullToRefreshWidget) PullToRefresh.of(
                refreshing,
                () -> {
                    refreshes.incrementAndGet();
                    refreshing.set(true);
                },
                ScrollView.vertical(listCtrl, Box.create().size(320, 1200)))
                .threshold(60f)
                .maxPull(140f)
                .materialize();

        try (var h = HeadlessTestPlatform.create(new Size(320, 400), 1f, Color.WHITE)) {
            h.mount(root, env());
            assertEquals(0f, root.pullDistance(), 0.01f);
            assertEquals(0, h.runtime().activeTickers());

            // Short pull below threshold springs back cleanly without firing onRefresh.
            long t = dragMove(h, 160f, 80f, 150f, 5, 0L);
            assertTrue(root.pullDistance() > 0f && root.pullDistance() < 60f);
            assertEquals(0.0, listCtrl.offset(), 0.01);
            send(h, touch(h, PointerAction.UP, 160f, 150f, 0f, 1, 0, t + 16_000_000L));
            h.advanceTime(Duration.ofMillis(800));
            assertEquals(0, refreshes.get());
            assertEquals(0f, root.pullDistance(), 0.5f);
            assertEquals(0, h.runtime().activeTickers());

            // Dragging down then dragging back up unwinds pull distance via onPreScroll before scrolling list.
            t = dragMove(h, 160f, 80f, 220f, 6, t + 50_000_000L);
            float peakPull = root.pullDistance();
            assertTrue(peakPull > 40f);
            t += 16_000_000L;
            send(h, touch(h, PointerAction.MOVE, 160f, 190f, 1f, 0, 1, t));
            assertTrue(root.pullDistance() < peakPull);
            assertEquals(0.0, listCtrl.offset(), 0.01);
            send(h, touch(h, PointerAction.UP, 160f, 190f, 0f, 1, 0, t + 16_000_000L));
            h.advanceTime(Duration.ofMillis(800));
            assertEquals(0f, root.pullDistance(), 0.5f);

            // Long pull past threshold triggers onRefresh once and holds indicator until refreshing turns false.
            t = dragMove(h, 160f, 40f, 240f, 8, t + 50_000_000L);
            assertTrue(root.pullDistance() >= 60f);
            send(h, touch(h, PointerAction.UP, 160f, 240f, 0f, 1, 0, t + 16_000_000L));
            assertEquals(1, refreshes.get());
            assertTrue(refreshing.peek());

            refreshing.set(false);
            h.advanceTime(Duration.ofMillis(800));
            assertEquals(0f, root.pullDistance(), 0.5f);
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    @Test
    void respectsDisabledAndReducedMotionModes() {
        var refreshing = Signal.ofBoolean(false);
        var refreshes = new AtomicInteger();
        var disabledRoot = PullToRefreshWidget.of(
                refreshing,
                refreshes::incrementAndGet,
                ScrollViewWidget.of(BoxWidget.create().size(320, 1200)))
                .enabled(false);

        try (var h = HeadlessTestPlatform.create(new Size(320, 400), 1f, Color.WHITE)) {
            h.mount(disabledRoot, env());
            long t = dragMove(h, 160f, 40f, 240f, 8, 0L);
            send(h, touch(h, PointerAction.UP, 160f, 240f, 0f, 1, 0, t + 16_000_000L));
            assertEquals(0f, disabledRoot.pullDistance(), 0.01f);
            assertEquals(0, refreshes.get());
            assertEquals(0, h.runtime().activeTickers());
        }

        var reducedRoot = PullToRefreshWidget.of(
                refreshing,
                () -> {
                    refreshes.incrementAndGet();
                    refreshing.set(true);
                },
                ScrollViewWidget.of(BoxWidget.create().size(320, 1200)))
                .threshold(50f);

        try (var h = HeadlessTestPlatform.create(new Size(320, 400), 1f, Color.WHITE)) {
            h.mount(reducedRoot, env().with(Environment.REDUCED_MOTION, true));
            long t = dragMove(h, 160f, 40f, 220f, 8, 0L);
            send(h, touch(h, PointerAction.UP, 160f, 220f, 0f, 1, 0, t + 16_000_000L));
            assertEquals(1, refreshes.get());
            assertEquals(0, h.runtime().activeTickers());
            refreshing.set(false);
            h.commit();
            assertEquals(0f, reducedRoot.pullDistance(), 0.01f);
            assertEquals(0, h.runtime().activeTickers());
        }
    }
}
