package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.KeepAliveController;
import org.glavo.oruto.core.widgets.Switch;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests bounded LRU caching, selective {@code cacheIf}, read-path safety, and {@link KeepAliveController} on {@link SwitchWidget} and {@link Switch}.
@NotNullByDefault
final class SwitchKeepAliveCacheTest {
    /// Records mount/dispose/unmount counts and the latest mount identity for one branch key.
    @NotNullByDefault
    private static final class BranchStats {
        final AtomicInteger mounts = new AtomicInteger();
        final AtomicInteger disposes = new AtomicInteger();
        final AtomicInteger unmounts = new AtomicInteger();
        final List<MountId> mountIds = new ArrayList<>();
        final AtomicReference<@Nullable ContainerWidget> latestWidget = new AtomicReference<>();
    }

    /// Creates a probe branch widget tracking lifecycle events and optionally holding an active ticker.
    private static ContainerWidget probeBranch(BranchStats stats, boolean withTicker) {
        return new ContainerWidget() {
            @Override
            protected void onMount() {
                stats.mounts.incrementAndGet();
                stats.mountIds.add(mountId());
                stats.latestWidget.set(this);
                mountScope().onDispose(stats.disposes::incrementAndGet);
                if (withTicker) {
                    runtime().addTicker(mountScope(), new FrameTicker() {
                        @Override public boolean isActive() { return true; }
                        @Override public void tick(long nowNanos) {}
                    });
                }
            }

            @Override
            protected void onUnmount() {
                stats.unmounts.incrementAndGet();
            }
        };
    }

    /// Returns or initializes lifecycle stats for {@code key}.
    private static BranchStats statsFor(Map<String, BranchStats> map, String key) {
        return map.computeIfAbsent(key, _ -> new BranchStats());
    }

    /// Verifies access-order LRU promotion, eldest-inactive eviction, and full disposal on {@code maxCached(2)}.
    @Test
    void lruEvictionAndAccessOrderPromotion() {
        var key = Signal.of("A");
        var controller = new KeepAliveController<String>();
        var stats = new HashMap<String, BranchStats>();
        var switcher = SwitchWidget.of(key, k -> probeBranch(statsFor(stats, k), true))
                .maxCached(2)
                .cacheController(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 160f), 1f, Color.WHITE);
            ui.mount(switcher);
            ui.commitFrame(1_000_000L);

            assertTrue(controller.isAttached());
            assertEquals(1, controller.cachedCount());
            assertEquals(List.of("A"), controller.cachedKeys());
            assertEquals(1, ui.activeTickers());
            MountId mountA = stats.get("A").mountIds.getFirst();

            key.set("B");
            ui.commitFrame(16_000_000L);
            assertEquals(2, controller.cachedCount());
            assertEquals(List.of("A", "B"), controller.cachedKeys());
            assertEquals(0, stats.get("A").unmounts.get());
            assertEquals(1, ui.activeTickers(), "Only active branch B ticker should run");
            MountId mountB = stats.get("B").mountIds.getFirst();

            // Revisit A to promote it to MRU tail without remounting.
            key.set("A");
            ui.commitFrame(32_000_000L);
            assertEquals(2, controller.cachedCount());
            assertEquals(List.of("B", "A"), controller.cachedKeys());
            assertEquals(1, stats.get("A").mounts.get());
            assertEquals(mountA, stats.get("A").mountIds.getLast());
            assertEquals(0, stats.get("B").unmounts.get());

            // Visiting C must evict B (eldest inactive) while retaining A.
            key.set("C");
            ui.commitFrame(48_000_000L);
            assertEquals(2, controller.cachedCount());
            assertEquals(List.of("A", "C"), controller.cachedKeys());
            assertEquals(1, stats.get("B").unmounts.get());
            assertEquals(1, stats.get("B").disposes.get());
            assertEquals(0, stats.get("A").unmounts.get());

            // Revisiting B must remount with a fresh MountId and evict A.
            key.set("B");
            ui.commitFrame(64_000_000L);
            assertEquals(2, controller.cachedCount());
            assertEquals(List.of("C", "B"), controller.cachedKeys());
            assertEquals(2, stats.get("B").mounts.get());
            assertNotEquals(mountB, stats.get("B").mountIds.getLast());
            assertEquals(1, stats.get("A").unmounts.get());
            assertEquals(1, stats.get("A").disposes.get());
        }
        assertFalse(controller.isAttached());
    }

    /// Verifies maxCached(1) retains the active branch and disposes the previous one on every switch.
    @Test
    void maxCachedOneRetainsActiveBranchAndDisposesPrevious() {
        var key = Signal.of("A");
        var controller = new KeepAliveController<String>();
        var stats = new HashMap<String, BranchStats>();
        var switcher = SwitchWidget.of(key, k -> probeBranch(statsFor(stats, k), false))
                .maxCached(1)
                .cacheController(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(switcher);
            ui.commitFrame(1_000_000L);
            assertEquals(List.of("A"), controller.cachedKeys());
            assertEquals(1, controller.cachedCount());

            key.set("B");
            ui.commitFrame(16_000_000L);
            assertEquals(List.of("B"), controller.cachedKeys());
            assertEquals(1, stats.get("A").unmounts.get());
            assertEquals(0, stats.get("B").unmounts.get());

            key.set("A");
            ui.commitFrame(32_000_000L);
            assertEquals(List.of("A"), controller.cachedKeys());
            assertEquals(2, stats.get("A").mounts.get());
            assertEquals(1, stats.get("B").unmounts.get());
            assertEquals(1, controller.cachedCount());
        }
    }

    /// Verifies cacheIf excludes matching keys from LRU quota and unmounts them immediately on switch.
    @Test
    void selectiveCachingExcludesNonCacheableBranchesFromLruQuota() {
        var key = Signal.of("A");
        var controller = new KeepAliveController<String>();
        var stats = new HashMap<String, BranchStats>();
        var switcher = SwitchWidget.of(key, k -> probeBranch(statsFor(stats, k), false))
                .maxCached(2)
                .cacheIf(k -> !"heavy".equals(k))
                .cacheController(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 160f), 1f, Color.WHITE);
            ui.mount(switcher);
            ui.commitFrame(1_000_000L);
            MountId mountA = stats.get("A").mountIds.getFirst();

            key.set("B");
            ui.commitFrame(16_000_000L);
            assertEquals(2, controller.cachedCount());
            assertEquals(List.of("A", "B"), controller.cachedKeys());

            // Visiting heavy must not consume a cache slot or evict A.
            key.set("heavy");
            ui.commitFrame(32_000_000L);
            assertEquals(2, controller.cachedCount());
            assertEquals(List.of("A", "B"), controller.cachedKeys());
            assertEquals(1, stats.get("heavy").mounts.get());
            assertEquals(0, stats.get("heavy").unmounts.get());
            assertEquals(0, stats.get("A").unmounts.get());
            MountId heavyMount1 = stats.get("heavy").mountIds.getFirst();

            // Switching back to A unmounts heavy immediately and resumes A with its original MountId.
            key.set("A");
            ui.commitFrame(48_000_000L);
            assertEquals(1, stats.get("heavy").unmounts.get());
            assertEquals(1, stats.get("heavy").disposes.get());
            assertEquals(1, stats.get("A").mounts.get());
            assertEquals(mountA, stats.get("A").mountIds.getLast());
            assertEquals(List.of("B", "A"), controller.cachedKeys());

            // Revisiting heavy creates a fresh mount.
            key.set("heavy");
            ui.commitFrame(64_000_000L);
            assertEquals(2, stats.get("heavy").mounts.get());
            assertNotEquals(heavyMount1, stats.get("heavy").mountIds.getLast());
            assertEquals(2, controller.cachedCount());
            assertEquals(List.of("B", "A"), controller.cachedKeys());
        }
    }

    /// Verifies evict, evictInactive, evictAll, unknown keys, and detached no-op behavior on KeepAliveController.
    @Test
    void keepAliveControllerEvictionOperationsAndDetachedSafety() {
        var controller = new KeepAliveController<String>();
        assertFalse(controller.isAttached());
        assertFalse(controller.evict("A"));
        assertEquals(0, controller.evictInactive());
        assertEquals(0, controller.evictAll());
        assertEquals(0, controller.cachedCount());
        assertEquals(List.of(), controller.cachedKeys());

        var key = Signal.of("A");
        var stats = new HashMap<String, BranchStats>();
        var switcher = SwitchWidget.of(key, k -> probeBranch(statsFor(stats, k), false))
                .maxCached(4)
                .cacheController(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 160f), 1f, Color.WHITE);
            ui.mount(switcher);
            ui.commitFrame(1_000_000L);
            key.set("B");
            ui.commitFrame(16_000_000L);
            key.set("C");
            ui.commitFrame(32_000_000L);
            assertEquals(List.of("A", "B", "C"), controller.cachedKeys());
            MountId mountC = stats.get("C").mountIds.getFirst();

            // Evicting an unknown key is a no-op returning false.
            assertFalse(controller.evict("MISSING"));

            // Evicting inactive key A updates cache immediately and disposes A on commit.
            assertTrue(controller.evict("A"));
            assertEquals(2, controller.cachedCount());
            assertEquals(List.of("B", "C"), controller.cachedKeys());
            ui.commitFrame(48_000_000L);
            assertEquals(1, stats.get("A").unmounts.get());
            assertEquals(0, stats.get("C").unmounts.get());
            assertEquals(mountC, stats.get("C").mountIds.getLast());

            // Evicting active key C rebuilds C fresh on the next commit without going blank.
            assertTrue(controller.evict("C"));
            assertEquals(1, controller.cachedCount());
            assertEquals(List.of("B"), controller.cachedKeys());
            ui.commitFrame(64_000_000L);
            assertEquals(1, stats.get("C").unmounts.get());
            assertEquals(2, stats.get("C").mounts.get());
            assertNotEquals(mountC, stats.get("C").mountIds.getLast());
            assertEquals(List.of("B", "C"), controller.cachedKeys());
            assertEquals(1, switcher.activeChildren().size());

            // Visit D so cache holds [B, C, D] with D active, then evictInactive().
            key.set("D");
            ui.commitFrame(80_000_000L);
            MountId mountD = stats.get("D").mountIds.getFirst();
            assertEquals(2, controller.evictInactive());
            assertEquals(1, controller.cachedCount());
            assertEquals(List.of("D"), controller.cachedKeys());
            ui.commitFrame(96_000_000L);
            assertEquals(1, stats.get("B").unmounts.get());
            assertEquals(2, stats.get("C").unmounts.get());
            assertEquals(0, stats.get("D").unmounts.get());
            assertEquals(mountD, stats.get("D").mountIds.getLast());

            // Visit A then evictAll(): disposes A and remounts active D fresh.
            key.set("A");
            ui.commitFrame(112_000_000L);
            MountId mountA2 = stats.get("A").mountIds.getLast();
            assertEquals(2, controller.evictAll());
            assertEquals(0, controller.cachedCount());
            assertEquals(List.of(), controller.cachedKeys());
            ui.commitFrame(128_000_000L);
            assertEquals(1, controller.cachedCount());
            assertEquals(List.of("A"), controller.cachedKeys());
            assertNotEquals(mountA2, stats.get("A").mountIds.getLast());
            assertEquals(1, stats.get("D").unmounts.get());
            assertEquals(1, switcher.activeChildren().size());
        }

        assertFalse(controller.isAttached());
        assertEquals(0, controller.cachedCount());
        assertEquals(List.of(), controller.cachedKeys());
    }

    /// Verifies evictAll and evictInactive handle an active non-cacheable branch cleanly.
    @Test
    void evictOperationsHandleActiveUncachedBranch() {
        var key = Signal.of("A");
        var controller = new KeepAliveController<String>();
        var stats = new HashMap<String, BranchStats>();
        var switcher = SwitchWidget.of(key, k -> probeBranch(statsFor(stats, k), false))
                .maxCached(2)
                .cacheIf(k -> !"heavy".equals(k))
                .cacheController(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(switcher);
            ui.commitFrame(1_000_000L);
            key.set("heavy");
            ui.commitFrame(16_000_000L);
            assertEquals(List.of("A"), controller.cachedKeys());
            MountId heavy1 = stats.get("heavy").mountIds.getFirst();

            assertEquals(1, controller.evictInactive());
            ui.commitFrame(32_000_000L);
            assertEquals(1, stats.get("A").unmounts.get());
            assertEquals(0, stats.get("heavy").unmounts.get());

            assertTrue(controller.evict("heavy"));
            ui.commitFrame(48_000_000L);
            assertEquals(1, stats.get("heavy").unmounts.get());
            assertEquals(2, stats.get("heavy").mounts.get());
            assertNotEquals(heavy1, stats.get("heavy").mountIds.getLast());

            assertEquals(1, controller.evictAll());
            ui.commitFrame(64_000_000L);
            assertEquals(3, stats.get("heavy").mounts.get());
            assertEquals(0, controller.cachedCount());
        }
    }

    /// Verifies layout/measure/paint passes never mutate access-order LRU key ordering.
    @Test
    void readPathDoesNotMutateLruOrder() {
        var key = Signal.of("A");
        var controller = new KeepAliveController<String>();
        var switcher = SwitchWidget.of(key, _ -> BoxWidget.create().fixedSize(80f, 40f))
                .maxCached(2)
                .cacheController(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 160f), 1f, Color.WHITE);
            ui.mount(switcher);
            ui.commitFrame(1_000_000L);
            key.set("B");
            ui.commitFrame(16_000_000L);
            key.set("A");
            ui.commitFrame(32_000_000L);
            assertEquals(List.of("B", "A"), controller.cachedKeys());

            // Force repeated activeChildren/measure/paint passes.
            for (int i = 0; i < 4; i++) {
                ui.configureViewport(new Size(240f + i * 20f, 160f + i * 10f), 1f, Color.WHITE);
                assertEquals(1, switcher.activeChildren().size());
                ui.commitFrame(48_000_000L + i * 16_000_000L);
            }
            assertEquals(List.of("B", "A"), controller.cachedKeys());
        }
    }

    /// Verifies transactional replacement handoff succeeds while concurrent double attachment throws.
    @Test
    void controllerSupportsReplacementHandoffAndRejectsDoubleAttach() {
        var outer = Signal.of(1);
        var inner = Signal.of("A");
        var controller = new KeepAliveController<String>();
        var root = SwitchWidget.of(outer, _ -> SwitchWidget.of(inner, _ -> BoxWidget.create())
                .maxCached(2)
                .cacheController(controller));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);
            assertTrue(controller.isAttached());
            assertEquals(List.of("A"), controller.cachedKeys());

            // Replacing the outer branch hands off the controller cleanly.
            outer.set(2);
            ui.commitFrame(16_000_000L);
            assertTrue(controller.isAttached());
            assertEquals(List.of("A"), controller.cachedKeys());
        }

        var shared = new KeepAliveController<String>();
        var pair = new ContainerWidget().children(
                SwitchWidget.of(inner, _ -> BoxWidget.create()).maxCached(2).cacheController(shared),
                SwitchWidget.of(inner, _ -> BoxWidget.create()).maxCached(2).cacheController(shared));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(pair);
            assertThrows(IllegalStateException.class, () -> ui.commitFrame(1_000_000L));
        }
    }

    /// Verifies maxCached validation and explicit keepAlive(false) override on Switch spec and widget.
    @Test
    void validatesMaxCachedAndRespectsExplicitKeepAliveFalseOverride() {
        var key = Signal.of("A");
        assertThrows(IllegalArgumentException.class,
                () -> SwitchWidget.of(key, _ -> BoxWidget.create()).maxCached(0));
        assertThrows(IllegalArgumentException.class,
                () -> SwitchWidget.of(key, _ -> BoxWidget.create()).maxCached(-1));
        assertThrows(IllegalArgumentException.class,
                () -> Switch.of(key, _ -> Box.empty()).maxCached(0));
        assertThrows(IllegalArgumentException.class,
                () -> Switch.of(key, _ -> Box.empty()).maxCached(-2));

        var stats = new HashMap<String, BranchStats>();
        var controller = new KeepAliveController<String>();
        var spec = Switch.of(key, _ -> Box.empty().size(10f, 10f))
                .maxCached(2)
                .keepAlive(false)
                .cacheController(controller);
        // Verify Switch.maxCached(2).keepAlive(false) disables caching.
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 100f), 1f, Color.WHITE);
            ui.mount(spec);
            ui.commitFrame(1_000_000L);
            key.set("B");
            ui.commitFrame(16_000_000L);
            assertEquals(0, controller.cachedCount());
            assertEquals(List.of(), controller.cachedKeys());
        }

        // Verify SwitchWidget.of(...).maxCached(2).keepAlive(false) unmounts on switch.
        key.set("A");
        var widget = SwitchWidget.of(key, k -> probeBranch(statsFor(stats, k), false))
                .maxCached(2)
                .keepAlive(false);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 100f), 1f, Color.WHITE);
            ui.mount(widget);
            ui.commitFrame(1_000_000L);
            key.set("B");
            ui.commitFrame(16_000_000L);
            assertEquals(1, stats.get("A").unmounts.get());
        }
    }
}
