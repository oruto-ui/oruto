package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.scroll.VirtualPrefetchController;
import org.glavo.oruto.core.scroll.VirtualPrefetchPolicy;
import org.glavo.oruto.core.scroll.VirtualPrefetchStats;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.SliverList;
import org.glavo.oruto.core.widgets.SliverViewportWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link VirtualPrefetchPolicy}, {@link VirtualPrefetchController}, directional idle pacing,
/// prefetch hit telemetry, hibernation cancellation, and Zero Idle Cost on virtual viewports.
@NotNullByDefault
final class VirtualPrefetchTest {
    /// Generates numbered row keys.
    private static List<String> rows(int count) {
        var result = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) result.add("row-" + i);
        return List.copyOf(result);
    }

    /// Validates presets and parameter guards.
    @Test
    void policyValidationAndPresets() {
        assertFalse(VirtualPrefetchPolicy.DISABLED.enabled());
        assertTrue(VirtualPrefetchPolicy.DEFAULT.enabled());
        assertTrue(VirtualPrefetchPolicy.COMPACT.enabled());
        assertEquals(VirtualPrefetchStats.ZERO, new VirtualPrefetchController().stats());

        assertThrows(IllegalArgumentException.class,
                () -> new VirtualPrefetchPolicy(true, -1f, 0f, 0f, 10f, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new VirtualPrefetchPolicy(true, 100f, -1f, 0f, 200f, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new VirtualPrefetchPolicy(true, 200f, 40f, 0f, 100f, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new VirtualPrefetchPolicy(true, 100f, 40f, 0f, 200f, 0));
    }

    /// Verifies velocity clamping, decay after idle gap, and reversal deadzone.
    @Test
    void controllerVelocityLookaheadAndReversalDeadzone() {
        var controller = new VirtualPrefetchController();
        var policy = new VirtualPrefetchPolicy(true, 200f, 40f, 0.2f, 500f, 2);
        controller.policy(policy);

        controller.observeScroll(0.0, 0L);
        controller.observeScroll(100.0, 50_000_000L); // 2000 dp/s downward -> +400 boost, capped at 500
        var fast = controller.computeWindow(100.0, 200f, 0f, 2000.0);
        assertEquals(1, fast.direction());
        assertEquals(60.0, fast.leadingKeepStart(), 0.5);
        assertEquals(800.0, fast.trailingKeepEnd(), 0.5); // 100 + 200 + 500

        // Sub-2dp upward jitter must not flip direction or count as a reversal.
        controller.observeScroll(99.0, 66_000_000L);
        assertEquals(1, controller.direction());
        assertEquals(0L, controller.stats().directionReversals());

        // Real upward scroll flips direction and biases forward prefetch above the viewport.
        controller.observeScroll(80.0, 82_000_000L);
        assertEquals(-1, controller.direction());
        assertEquals(1L, controller.stats().directionReversals());
        var reversed = controller.computeWindow(80.0, 200f, 0f, 2000.0);
        assertEquals(0.0, reversed.leadingKeepStart(), 0.5);
        assertTrue(reversed.trailingKeepEnd() <= 320.5);

        // Idle gap decays smoothed velocity cleanly to zero.
        controller.observeScroll(80.0, 300_000_000L);
        assertEquals(0.0, controller.smoothedVelocityDpPerSec(), 1e-6);
    }

    /// VirtualList realizes visible rows urgently, paces deferred prefetch within idleBudgetPerFrame,
    /// tracks hits and reversals, and stops completely at rest.
    @Test
    void virtualListDirectionBiasIdleBudgetAndZeroIdleCost() {
        var builds = new AtomicInteger();
        var policy = new VirtualPrefetchPolicy(true, 200f, 40f, 0.1f, 360f, 2);
        var list = new VirtualListWidget<>(
                Signal.of(rows(60)),
                k -> k,
                (_, _) -> {
                    builds.incrementAndGet();
                    return BoxWidget.create().fixedSize(200f, 40f);
                },
                40f, 0f, 32, AnchorGravity.START)
                .prefetchPolicy(policy);

        try (var h = HeadlessTestPlatform.create(new Size(200f, 160f), 1f, Color.WHITE)) {
            h.mount(list);
            // Urgent mount commit realizes strictly the 4 visible rows [0..4).
            assertEquals(4, builds.get());
            assertEquals(0L, list.prefetchStats().deferredPasses());

            // Deferred pass 1 realizes 2 forward rows [4, 5].
            h.advanceTime(Duration.ofMillis(16));
            assertEquals(6, builds.get());
            assertEquals(1L, list.prefetchStats().deferredPasses());
            assertEquals(2L, list.prefetchStats().prefetchedSlots());

            // Finish remaining forward prefetch [6, 7, 8] (total forward 200dp = 5 rows).
            h.advanceTime(Duration.ofMillis(64));
            assertEquals(9, builds.get());
            assertFalse(h.runtime().hasPendingWork());
            long versionAtRest = h.runtime().commitVersion();
            long passesAtRest = list.prefetchStats().deferredPasses();

            // Strict Zero Idle Cost over 5 virtual seconds.
            h.advanceTime(Duration.ofSeconds(5));
            assertEquals(versionAtRest, h.runtime().commitVersion());
            assertEquals(passesAtRest, list.prefetchStats().deferredPasses());

            // Scrolling into prefetched rows [4..8) hits cache with zero new builder calls.
            int buildsBeforeScroll = builds.get();
            h.runtime().runEventBatch(() -> list.scrollTo(160.0));
            h.commit();
            assertEquals(buildsBeforeScroll, builds.get(), "Scrolling into prefetched rows must not build");
            assertTrue(list.prefetchStats().prefetchHits() >= 4L);

            // Let new forward window saturate, then scroll upward to trigger a reversal.
            h.advanceTime(Duration.ofMillis(160));
            assertFalse(h.runtime().hasPendingWork());
            h.runtime().runEventBatch(() -> list.scrollTo(100.0));
            h.commit();
            assertTrue(list.prefetchStats().directionReversals() >= 1L);
            h.advanceTime(Duration.ofMillis(200));
            assertFalse(h.runtime().hasPendingWork());
        }
    }

    /// Hibernating a prefetching VirtualList cancels pending deferred work until reactivation.
    @Test
    void virtualListHibernationCancelsPendingPrefetch() {
        var builds = new AtomicInteger();
        var list = new VirtualListWidget<>(
                Signal.of(rows(50)),
                k -> k,
                (_, _) -> {
                    builds.incrementAndGet();
                    return BoxWidget.create().fixedSize(200f, 40f);
                },
                40f, 0f, 32, AnchorGravity.START)
                .prefetchPolicy(new VirtualPrefetchPolicy(true, 240f, 40f, 0f, 240f, 2));
        var activity = ActivityWidget.of(ActivityMode.VISIBLE, list);

        try (var h = HeadlessTestPlatform.create(new Size(200f, 160f), 1f, Color.WHITE)) {
            h.mount(activity);
            assertEquals(4, builds.get());

            // Hibernate immediately before deferred prefetch executes.
            h.runtime().runEventBatch(() -> activity.mode(ActivityMode.HIDDEN));
            h.commit();
            int buildsHidden = builds.get();
            long passesHidden = list.prefetchStats().deferredPasses();
            long versionHidden = h.runtime().commitVersion();

            h.advanceTime(Duration.ofSeconds(2));
            assertEquals(buildsHidden, builds.get());
            assertEquals(passesHidden, list.prefetchStats().deferredPasses());
            assertEquals(versionHidden, h.runtime().commitVersion());

            // Reactivate: deferred prefetch resumes and finishes cleanly.
            h.runtime().runEventBatch(() -> activity.mode(ActivityMode.VISIBLE));
            h.commit();
            h.advanceTime(Duration.ofMillis(160));
            assertTrue(builds.get() > buildsHidden);
            assertFalse(h.runtime().hasPendingWork());
        }
    }

    /// SliverViewportWidget exhibits identical urgent-visible / deferred-idle pacing and zero idle cost.
    @Test
    void sliverViewportPrefetchParityAndZeroIdleCost() {
        var builds = new AtomicInteger();
        var sliver = SliverList.of(
                Signal.of(rows(50)),
                k -> k,
                (_, _) -> {
                    builds.incrementAndGet();
                    return BoxWidget.create().fixedSize(200f, 40f);
                },
                40f).key("items");
        var viewport = SliverViewportWidget.vertical()
                .overscanExtent(0f)
                .slivers(sliver)
                .prefetchPolicy(new VirtualPrefetchPolicy(true, 200f, 40f, 0f, 200f, 2));

        try (var h = HeadlessTestPlatform.create(new Size(200f, 160f), 1f, Color.WHITE)) {
            h.mount(viewport);
            assertEquals(4, builds.get());
            assertEquals(0L, viewport.prefetchStats().deferredPasses());

            h.advanceTime(Duration.ofMillis(16));
            assertEquals(6, builds.get());
            assertEquals(1L, viewport.prefetchStats().deferredPasses());

            h.advanceTime(Duration.ofMillis(100));
            assertEquals(9, builds.get());
            assertFalse(h.runtime().hasPendingWork());
            long versionAtRest = h.runtime().commitVersion();

            h.advanceTime(Duration.ofSeconds(3));
            assertEquals(versionAtRest, h.runtime().commitVersion());

            int beforeScroll = builds.get();
            h.runtime().runEventBatch(() -> viewport.scrollTo(160.0));
            h.commit();
            assertEquals(beforeScroll, builds.get());
            assertTrue(viewport.prefetchStats().prefetchHits() >= 4L);
        }
    }
}
