package org.glavo.oruto.widgets.tests;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.KeepAliveController;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests bounded LRU caching, selective {@code cacheIf}, read-path safety, and {@link KeepAliveController} on {@link Tabs}.
@NotNullByDefault
final class TabsKeepAliveCacheTest {
    /// Returns a light-theme test environment with test fonts installed.
    private static Environment testEnv() {
        return Themes.light().environment()
                .with(Environment.ANIMATIONS_ENABLED, true)
                .with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Records mount/unmount counts and mount identities for one tab panel.
    @NotNullByDefault
    private static final class PanelStats {
        final AtomicInteger mounts = new AtomicInteger();
        final AtomicInteger unmounts = new AtomicInteger();
        final List<MountId> mountIds = new ArrayList<>();
    }

    /// Creates a panel probe widget tracking lifecycle events.
    private static ContainerWidget panelProbe(PanelStats stats, Widget... children) {
        return new ContainerWidget() {
            {
                if (children.length > 0) children(children);
            }

            @Override
            protected void onMount() {
                stats.mounts.incrementAndGet();
                stats.mountIds.add(mountId());
            }

            @Override
            protected void onUnmount() {
                stats.unmounts.incrementAndGet();
            }
        };
    }

    /// Returns or initializes stats for {@code key}.
    private static PanelStats statsFor(Map<String, PanelStats> map, String key) {
        return map.computeIfAbsent(key, _ -> new PanelStats());
    }

    /// Verifies maxCached(2) evicts LRU inactive tab panels while preserving MRU text drafts and MountId.
    @Test
    void tabsMaxCachedEvictsLruAndPreservesMruDraft() {
        var selected = Signal.of("a");
        var controller = new KeepAliveController<String>();
        var stats = new HashMap<String, PanelStats>();
        var draftA = (TextFieldWidget) TextField.of("initial").materialize();

        @SuppressWarnings("unchecked")
        var tabs = (TabsWidget<String>) Tabs.controlled(
                List.of(
                        TabItem.of("a", "A", () -> panelProbe(statsFor(stats, "a"), draftA)),
                        TabItem.of("b", "B", () -> panelProbe(statsFor(stats, "b"))),
                        TabItem.of("c", "C", () -> panelProbe(statsFor(stats, "c")))),
                selected, selected::set)
                .maxCached(2)
                .cacheController(controller)
                .materialize();
        tabs.bar().animationsEnabled(false);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(420f, 240f), 1f, Color.WHITE);
            ui.mount(tabs, testEnv());
            ui.commitFrame(1_000_000L);
            ui.commitFrame(2_000_000L);

            assertTrue(controller.isAttached());
            assertEquals(List.of("a"), controller.cachedKeys());
            MountId mountA = stats.get("a").mountIds.getFirst();
            draftA.input().requestText("kept draft");

            selected.set("b");
            ui.commitFrame(16_000_000L);
            ui.commitFrame(17_000_000L);
            assertEquals(List.of("a", "b"), controller.cachedKeys());
            assertEquals(0, stats.get("a").unmounts.get());

            // Return to A so A becomes MRU and B becomes eldest.
            selected.set("a");
            ui.commitFrame(32_000_000L);
            ui.commitFrame(33_000_000L);
            assertEquals(List.of("b", "a"), controller.cachedKeys());
            assertEquals(mountA, stats.get("a").mountIds.getLast());
            assertEquals("kept draft", draftA.text());

            // Layout/viewport changes must not mutate access-order LRU key order.
            ui.configureViewport(new Size(460f, 260f), 1f, Color.WHITE);
            ui.commitFrame(40_000_000L);
            assertEquals(List.of("b", "a"), controller.cachedKeys());

            // Visit C: B must be evicted while A stays mounted with its draft intact.
            selected.set("c");
            ui.commitFrame(48_000_000L);
            ui.commitFrame(49_000_000L);
            assertEquals(List.of("a", "c"), controller.cachedKeys());
            assertEquals(1, stats.get("b").unmounts.get());
            assertEquals(0, stats.get("a").unmounts.get());

            selected.set("a");
            ui.commitFrame(64_000_000L);
            ui.commitFrame(65_000_000L);
            assertEquals(1, stats.get("a").mounts.get());
            assertEquals(mountA, stats.get("a").mountIds.getLast());
            assertEquals("kept draft", draftA.text());
            assertEquals(List.of("c", "a"), controller.cachedKeys());
        }
        assertFalse(controller.isAttached());
    }

    /// Verifies cacheIf excludes a heavy tab from caching and unmounts it immediately on switch without evicting others.
    @Test
    void tabsCacheIfUnmountsHeavyTabImmediatelyWithoutEvictingOthers() {
        var selected = Signal.of("a");
        var controller = new KeepAliveController<String>();
        var stats = new HashMap<String, PanelStats>();

        @SuppressWarnings("unchecked")
        var tabs = (TabsWidget<String>) Tabs.controlled(
                List.of(
                        TabItem.of("a", "A", () -> panelProbe(statsFor(stats, "a"))),
                        TabItem.of("b", "B", () -> panelProbe(statsFor(stats, "b"))),
                        TabItem.of("heavy", "Heavy", () -> panelProbe(statsFor(stats, "heavy")))),
                selected, selected::set)
                .maxCached(2)
                .cacheIf(k -> !"heavy".equals(k))
                .cacheController(controller)
                .materialize();
        tabs.bar().animationsEnabled(false);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(420f, 240f), 1f, Color.WHITE);
            ui.mount(tabs, testEnv());
            ui.commitFrame(1_000_000L);
            ui.commitFrame(2_000_000L);
            MountId mountA = stats.get("a").mountIds.getFirst();

            selected.set("b");
            ui.commitFrame(16_000_000L);
            ui.commitFrame(17_000_000L);
            assertEquals(List.of("a", "b"), controller.cachedKeys());

            selected.set("heavy");
            ui.commitFrame(32_000_000L);
            ui.commitFrame(33_000_000L);
            assertEquals(2, controller.cachedCount());
            assertEquals(List.of("a", "b"), controller.cachedKeys());
            assertEquals(1, stats.get("heavy").mounts.get());
            assertEquals(0, stats.get("heavy").unmounts.get());
            MountId heavy1 = stats.get("heavy").mountIds.getFirst();

            selected.set("a");
            ui.commitFrame(48_000_000L);
            ui.commitFrame(49_000_000L);
            assertEquals(1, stats.get("heavy").unmounts.get());
            assertEquals(1, stats.get("a").mounts.get());
            assertEquals(mountA, stats.get("a").mountIds.getLast());
            assertEquals(List.of("b", "a"), controller.cachedKeys());

            selected.set("heavy");
            ui.commitFrame(64_000_000L);
            ui.commitFrame(65_000_000L);
            assertEquals(2, stats.get("heavy").mounts.get());
            assertNotEquals(heavy1, stats.get("heavy").mountIds.getLast());
        }
    }

    /// Disabled tabs can resume their retained panel, but removed keys must release it.
    @Test
    void temporarilyDisabledTabHibernatesUntilRemoval() {
        var stats = new PanelStats();
        var panel = panelProbe(stats);
        var item = TabItem.of("a", "A", () -> panel);
        var items = Signal.of(List.of(item));
        var selected = Signal.of("a");
        var controller = new KeepAliveController<String>();
        var tabs = TabsWidget.dynamic(items, selected, selected::set).keepAlive(true).cacheController(controller);
        tabs.bar().animationsEnabled(false);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(420, 240), 1f, Color.WHITE);
            ui.mount(tabs, testEnv());
            ui.commitFrame(0);
            var mount = panel.mountId();

            items.set(List.of(item.withDisabled(true)));
            ui.commitFrame(1);
            assertEquals(List.of("a"), controller.cachedKeys());
            assertFalse(panel.isSubtreeActive());

            items.set(List.of(item));
            ui.commitFrame(2);
            assertTrue(panel.isSubtreeActive());
            assertEquals(mount, panel.mountId());

            items.set(List.of());
            ui.commitFrame(3);
            assertTrue(controller.cachedKeys().isEmpty());
            assertEquals(1, stats.unmounts.get());
        }
    }

    /// Verifies KeepAliveController works alongside dynamic tab removal and rejects invalid maxCached values.
    @Test
    void tabsKeepAliveControllerWorksWithDynamicTabs() {
        var stats = new HashMap<String, PanelStats>();
        var tabA = TabItem.of("a", "A", () -> panelProbe(statsFor(stats, "a")));
        var tabB = TabItem.of("b", "B", () -> panelProbe(statsFor(stats, "b")));
        var tabC = TabItem.of("c", "C", () -> panelProbe(statsFor(stats, "c")));
        var items = Signal.of(List.of(tabA, tabB, tabC));
        var selected = Signal.of("a");
        var controller = new KeepAliveController<String>();

        assertThrows(IllegalArgumentException.class,
                () -> Tabs.dynamic(items, selected, selected::set).maxCached(0));
        assertThrows(IllegalArgumentException.class,
                () -> TabsWidget.dynamic(items, selected, selected::set).maxCached(-1));

        @SuppressWarnings("unchecked")
        var tabs = (TabsWidget<String>) Tabs.dynamic(items, selected, selected::set)
                .maxCached(4)
                .cacheController(controller)
                .materialize();
        tabs.bar().animationsEnabled(false);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(420f, 240f), 1f, Color.WHITE);
            ui.mount(tabs, testEnv());
            ui.commitFrame(1_000_000L);
            ui.commitFrame(2_000_000L);

            selected.set("b");
            ui.commitFrame(16_000_000L);
            ui.commitFrame(17_000_000L);
            selected.set("c");
            ui.commitFrame(32_000_000L);
            ui.commitFrame(33_000_000L);
            assertEquals(List.of("a", "b", "c"), controller.cachedKeys());

            // Dynamically remove tab B; it must prune cleanly from cache.
            items.set(List.of(tabA, tabC));
            ui.commitFrame(48_000_000L);
            ui.commitFrame(49_000_000L);
            assertEquals(List.of("a", "c"), controller.cachedKeys());
            assertEquals(1, stats.get("b").unmounts.get());

            // Evict inactive tab A.
            assertTrue(controller.evict("a"));
            assertEquals(List.of("c"), controller.cachedKeys());
            ui.commitFrame(64_000_000L);
            assertEquals(1, stats.get("a").unmounts.get());

            // Evict active tab C; it must rebuild cleanly with a fresh MountId.
            MountId mountC1 = stats.get("c").mountIds.getFirst();
            assertTrue(controller.evict("c"));
            ui.commitFrame(80_000_000L);
            assertEquals(1, stats.get("c").unmounts.get());
            assertEquals(2, stats.get("c").mounts.get());
            assertNotEquals(mountC1, stats.get("c").mountIds.getLast());

            // Re-add B, visit it, and verify evictInactive clears C while keeping B.
            items.set(List.of(tabA, tabB, tabC));
            selected.set("b");
            ui.commitFrame(96_000_000L);
            ui.commitFrame(97_000_000L);
            assertEquals(List.of("c", "b"), controller.cachedKeys());
            assertEquals(1, controller.evictInactive());
            assertEquals(List.of("b"), controller.cachedKeys());
            ui.commitFrame(112_000_000L);
            assertEquals(2, stats.get("c").unmounts.get());

            // evictAll clears and rebuilds active tab B.
            MountId mountB2 = stats.get("b").mountIds.getLast();
            assertEquals(1, controller.evictAll());
            ui.commitFrame(128_000_000L);
            assertEquals(2, stats.get("b").unmounts.get());
            assertNotEquals(mountB2, stats.get("b").mountIds.getLast());
            assertEquals(List.of("b"), controller.cachedKeys());
        }
    }

    /// Verifies static Tabs.of(...).maxCached(2) compiles and mounts cleanly without keep-alive conflicts.
    @Test
    void staticTabsMaxCachedMountsCleanly() {
        var tabs = Tabs.of(
                List.of(
                        TabItem.of("one", "One", () -> Text.of("One").materialize()),
                        TabItem.of("two", "Two", () -> Text.of("Two").materialize())),
                "one").maxCached(2);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 160f), 1f, Color.WHITE);
            ui.mount(tabs, testEnv());
            ui.commitFrame(1_000_000L);
            assertEquals(1, ui.root().children().size());
        }
    }

    /// Ten dynamic tabs with maxCached(2) restore evicted drafts and scroll offsets, and drop state on close.
    @Test
    void tabsTenTabsMaxCachedTwoRestoresEvictedAndDropsClosedTabState() {
        var drafts = new HashMap<String, AtomicReference<@Nullable Signal<String>>>();
        var scrolls = new HashMap<String, AtomicReference<@Nullable ScrollViewWidget>>();
        var stats = new HashMap<String, PanelStats>();
        var list = new ArrayList<TabItem<String>>();
        for (int i = 0; i < 10; i++) {
            String id = "t" + i;
            var dRef = drafts.computeIfAbsent(id, _ -> new AtomicReference<>());
            var sRef = scrolls.computeIfAbsent(id, _ -> new AtomicReference<>());
            var pStats = statsFor(stats, id);
            list.add(TabItem.of(id, "Tab " + i, () -> new Component() {
                @Override protected WidgetSource build(BuildContext cx) {
                    pStats.mounts.incrementAndGet();
                    cx.scope().onDispose(pStats.unmounts::incrementAndGet);
                    dRef.set(cx.saveableString("draft", "init-" + id));
                    var sv = ScrollViewWidget.of(BoxWidget.create().fixedSize(320f, 1000f)).saveableKey("scroll");
                    sRef.set(sv);
                    return sv;
                }
            }));
        }
        var items = Signal.of(List.copyOf(list));
        var selected = Signal.of("t0");
        var controller = new KeepAliveController<String>();
        @SuppressWarnings("unchecked")
        var tabs = (TabsWidget<String>) Tabs.dynamic(items, selected, selected::set)
                .maxCached(2)
                .cacheController(controller)
                .materialize();
        tabs.bar().animationsEnabled(false);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(420f, 240f), 1f, Color.WHITE);
            ui.mount(tabs, testEnv());
            long t = 1_000_000L;
            ui.commitFrame(t++);
            ui.commitFrame(t++);

            drafts.get("t0").get().set("draft-t0");
            scrolls.get("t0").get().scrollTo(0.0, 240.0);
            drafts.get("t0").get();
            ui.commitFrame(t++);

            for (int i = 1; i < 10; i++) {
                selected.set("t" + i);
                ui.commitFrame(t += 16_000_000L);
                ui.commitFrame(t + 1_000_000L);
                if (i == 1) {
                    drafts.get("t1").get().set("draft-t1");
                    scrolls.get("t1").get().scrollTo(0.0, 120.0);
                }
                assertTrue(controller.cachedCount() <= 2);
            }
            assertEquals(1, stats.get("t0").unmounts.get());
            assertEquals(1, stats.get("t1").unmounts.get());
            assertEquals(List.of("t8", "t9"), controller.cachedKeys());

            // Revisiting evicted t0 restores its draft and scroll offset.
            selected.set("t0");
            ui.commitFrame(t += 16_000_000L);
            ui.commitFrame(t + 1_000_000L);
            assertEquals(2, stats.get("t0").mounts.get());
            assertEquals("draft-t0", drafts.get("t0").get().peek());
            assertEquals(240.0, scrolls.get("t0").get().scrollY(), 0.5);

            // Closing t1 drops its saved snapshot so reopening t1 starts fresh.
            var withoutT1 = list.stream().filter(it -> !"t1".equals(it.key())).toList();
            items.set(withoutT1);
            ui.commitFrame(t += 16_000_000L);
            items.set(List.copyOf(list));
            selected.set("t1");
            ui.commitFrame(t += 16_000_000L);
            ui.commitFrame(t + 1_000_000L);
            assertEquals("init-t1", drafts.get("t1").get().peek());
            assertEquals(0.0, scrolls.get("t1").get().scrollY(), 0.5);
        }
    }

    /// Tabs with SAVEABLE policy unmount inactive panels while restoring their drafts.
    @Test
    void tabsSaveablePolicyKeepsOnlyActivePanelMounted() {
        var drafts = new HashMap<String, AtomicReference<@Nullable Signal<String>>>();
        var stats = new HashMap<String, PanelStats>();
        var items = List.of(
                TabItem.of("a", "A", () -> {
                    var ref = drafts.computeIfAbsent("a", _ -> new AtomicReference<>());
                    var p = statsFor(stats, "a");
                    return new Component() {
                        @Override protected WidgetSource build(BuildContext cx) {
                            p.mounts.incrementAndGet();
                            cx.scope().onDispose(p.unmounts::incrementAndGet);
                            ref.set(cx.saveableString("d", "init-a"));
                            return BoxWidget.create().fixedSize(100f, 50f);
                        }
                    };
                }),
                TabItem.of("b", "B", () -> {
                    var p = statsFor(stats, "b");
                    return panelProbe(p);
                }));
        var selected = Signal.of("a");
        var controller = new KeepAliveController<String>();
        @SuppressWarnings("unchecked")
        var tabs = (TabsWidget<String>) Tabs.controlled(items, selected, selected::set)
                .retentionPolicy(BranchRetentionPolicy.SAVEABLE)
                .cacheController(controller)
                .materialize();
        tabs.bar().animationsEnabled(false);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 180f), 1f, Color.WHITE);
            ui.mount(tabs, testEnv());
            ui.commitFrame(1_000_000L);
            ui.commitFrame(2_000_000L);
            assertEquals(0, controller.cachedCount());
            drafts.get("a").get().set("saved-a");

            selected.set("b");
            ui.commitFrame(16_000_000L);
            ui.commitFrame(17_000_000L);
            assertEquals(1, stats.get("a").unmounts.get());
            assertEquals(0, controller.cachedCount());

            selected.set("a");
            ui.commitFrame(32_000_000L);
            ui.commitFrame(33_000_000L);
            assertEquals(2, stats.get("a").mounts.get());
            assertEquals("saved-a", drafts.get("a").get().peek());
        }
    }
}
