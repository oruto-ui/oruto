package org.glavo.oruto.devtools.tests;

import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.test.HeadlessTestPlatform;
import java.time.Duration;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies physical damage accounting and that inspector frames cannot feed their own animation.
@NotNullByDefault
class DevToolsDirtyFlashAndIdleQuiescenceTest {
    /// Surface with a fractional logical grid.
    @NotNullByDefault
    private static final class Target implements Surface {
        /// Test identity.
        @Override public long surfaceId() { return 1; }
        /// Initial lifetime.
        @Override public long surfaceGeneration() { return 1; }
        /// Always available.
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        /// Two pixels per logical unit.
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(900, 500), new IntSize(1800, 1000), 2, Rect.EMPTY);
        }
        /// Driven by virtual time.
        @Override public void setFramePacing(FramePacingConfig config) {}
        /// No host loop.
        @Override public void requestWakeup() {}
        /// No external resources.
        @Override public void close() {}
    }

    /// Supplies independently measured work to distinguish counters from geometry estimates.
    @NotNullByDefault
    private static final class Measured implements SurfacePresenter {
        /// Legacy fallback must not be selected.
        @Override public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
            throw new AssertionError("Lost sparse damage");
        }
        /// Accepts two separate updates.
        @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion damage) {
            return damage != null && damage.size() == 2;
        }
        /// Includes tiles added by filter propagation and three-stage timings.
        @Override public PresentationMetrics lastPresentationMetrics() {
            return new PresentationMetrics(2, 7, 1800, 2048, 120_000L, 980_000L, 320_000L, 2);
        }
    }

    /// Two small edits must not flash or count their intervening gap.
    @Test void separateFlashesAndMeasuredWork() {
        try (var surface = new Target();
             var app = HeadlessTestPlatform.create(surface.metrics().logicalSize(), 2, Color.WHITE);
             var tools = DevToolsSession.attach(app.runtime(), new Measured(), new ContainerWidget())) {
            tools.setDirtyFlashEnabled(true);
            app.mount(tools.rootWidget());
            app.commit();
            var damage = DamageRegion.of(new Rect(-5, 0, 15, 10)).union(new Rect(890, 490, 10, 10));
            assertTrue(tools.presenter().present(surface, app.runtime().lastScene(), damage));
            var flashes = tools.telemetry().flashes();
            assertEquals(2, flashes.size());
            assertEquals(new Rect(0, 0, 10, 10), flashes.getLast().bounds());
            assertEquals(new Rect(890, 490, 10, 10), flashes.getFirst().bounds());
            var stats = tools.telemetry().frames().getFirst();
            assertEquals(200f / (900 * 500), stats.damageRatio(), 1e-8f);
            assertEquals(2, stats.damageRects());
            assertEquals(7, stats.tiles());
            assertEquals(2048, stats.syncedBytes());
            assertEquals("2.0 KiB", stats.syncLabel());
            assertEquals(120, stats.acquireWaitMicros());
            assertEquals(980, stats.rasterMicros());
            assertEquals(320, stats.submitMicros());
            assertEquals(2, stats.transferRegions());
            assertEquals("W 0.12 / R 0.98 / S 0.32 ms", stats.stageSummary());
        }
    }

    /// Without backend counters, shared physical tiles only count once.
    @Test void deduplicateEstimatedTiles() {
        try (var surface = new Target();
             var app = HeadlessTestPlatform.create(surface.metrics().logicalSize(), 2, Color.WHITE);
             var tools = DevToolsSession.attach(app.runtime(), (s, scene, damage) -> true, new ContainerWidget())) {
            tools.setDirtyFlashEnabled(true);
            app.mount(tools.rootWidget());
            app.commit();
            var damage = DamageRegion.of(new Rect(1, 1, 1, 1)).union(new Rect(12, 12, 1, 1));
            assertTrue(tools.presenter().present(surface, app.runtime().lastScene(), damage));
            var stats = tools.telemetry().frames().getFirst();
            assertEquals(2, stats.damageRects());
            assertEquals(1, stats.tiles());
            assertEquals(0, stats.syncedBytes());
            assertEquals("", stats.stageSummary());
            assertEquals(0, stats.transferRegions());
        }
    }

    /// A small rectangle straddles four physical tiles.
    @Test void flashesStop() {
        try (var surface = new Target();
             var app = HeadlessTestPlatform.create(surface.metrics().logicalSize(), 2, Color.WHITE);
             var tools = DevToolsSession.attach(app.runtime(), (s, scene, damage) -> true, new ContainerWidget())) {
            tools.setDirtyFlashEnabled(true);
            app.mount(tools.rootWidget());
            app.commit();
            var damage = new Rect(15, 15, 2, 2);
            tools.setSimulatedDelayMillis(10);
            assertTrue(tools.presenter().present(surface, app.runtime().lastScene(), damage));
            tools.setSimulatedDelayMillis(0);
            var stats = tools.telemetry();
            assertEquals(damage, stats.flashes().getFirst().bounds());
            assertEquals(4, stats.frames().getFirst().tiles());
            assertTrue(stats.frames().getFirst().presentMicros() >= 5000);
            assertTrue(app.runtime().activeTickers() > 0);
            for (int i = 0; i < 45; i++) {
                app.advanceTime(Duration.ofMillis(17));
                tools.presenter().present(surface, app.runtime().lastScene(), (Rect) null);
            }
            assertTrue(stats.flashes().isEmpty());
            assertEquals(0, app.runtime().activeTickers());
            assertFalse(app.runtime().hasPendingWork());
            for (int tab = 1; tab <= 3; tab++) {
                tools.setActiveTab(tab);
                app.commit();
                assertNull(app.runtime().lastFailure());
            }
        }
    }

    /// Ensures clock timestamps before the first tick use System.nanoTime() and slow-mo close detaches cleanly.
    @Test void clockPreTickAndSlowMoDetach() {
        var clock = new org.glavo.oruto.devtools.DevToolsClock();
        long before = System.nanoTime();
        long now = clock.nowNanos();
        long after = System.nanoTime();
        assertTrue(now >= before && now <= after, "Unticked DevToolsClock must return System.nanoTime() scale");

        try (var surface = new Target();
             var app = HeadlessTestPlatform.create(surface.metrics().logicalSize(), 1, Color.WHITE);
             var tools = DevToolsSession.attach(app.runtime(), (s, scene, damage) -> true, new ContainerWidget())) {
            tools.setOpen(true);
            tools.setTimeScale(0.25f);
            app.mount(tools.rootWidget());
            app.commit();
            app.advanceTime(Duration.ofMillis(20));
            tools.setOpen(false);
            long t1 = tools.nowNanos();
            assertTrue(t1 > 0L, "After closing slow-mo DevTools, clock must reset cleanly to host nanoTime scale");
        }
    }
}
