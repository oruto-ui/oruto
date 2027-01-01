package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.saveable.SaveableStateHolder;
import org.glavo.oruto.core.saveable.SaveableStateRegistry;
import org.glavo.oruto.core.saveable.StateSaver;
import org.glavo.oruto.core.saveable.StateSavers;
import org.glavo.oruto.core.scroll.SliverAnchor;
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.KeepAliveController;
import org.glavo.oruto.core.widgets.ScrollAnchor;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.SliverBox;
import org.glavo.oruto.core.widgets.SliverViewportWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests zero-reflection {@link StateSaver}, {@link SaveableStateRegistry}, {@link SaveableStateHolder},
/// viewport {@code saveableKey}, {@link BranchRetentionPolicy}, and LRU eviction state restoration.
@NotNullByDefault
final class SaveableStateTest {
    /// Custom immutable record saved through {@link StateSavers#identity(Class)}.
    @NotNullByDefault
    private record DraftSnapshot(String text, int cursor) {}

    /// Verifies round-trips for built-in savers and safe fallback on mismatched snapshot types.
    @Test
    void stateSaversRoundTripAndRejectWrongTypes() {
        var idSaver = StateSavers.identity(DraftSnapshot.class);
        var draft = new DraftSnapshot("hello", 3);
        assertEquals(draft, idSaver.restore(idSaver.save(draft)));

        var intSig = Signal.ofInt(42);
        assertEquals(42, StateSavers.intSignal().restore(StateSavers.intSignal().save(intSig)).peek());

        var dblSig = Signal.ofDouble(3.5);
        assertEquals(3.5, StateSavers.doubleSignal().restore(StateSavers.doubleSignal().save(dblSig)).peek());

        var fltSig = Signal.ofFloat(2.25f);
        assertEquals(2.25f, StateSavers.floatSignal().restore(StateSavers.floatSignal().save(fltSig)).peek());

        var boolSig = Signal.ofBoolean(true);
        assertTrue(StateSavers.booleanSignal().restore(StateSavers.booleanSignal().save(boolSig)).peek());

        var strSig = Signal.of("draft");
        assertEquals("draft", StateSavers.stringSignal().restore(StateSavers.stringSignal().save(strSig)).peek());

        var wrapped = StateSavers.signal(idSaver);
        assertEquals(draft, wrapped.restore(wrapped.save(Signal.of(draft))).peek());

        var listSaver = StateSavers.list(StateSavers.identity(String.class));
        assertEquals(List.of("a", "b"), listSaver.restore(listSaver.save(List.of("a", "b"))));
        @SuppressWarnings("unchecked")
        List<String> mixedList = (List<String>) (List<?>) List.of("a", 123);
        assertNull(listSaver.restore(mixedList));

        var setSaver = StateSavers.set(StateSavers.identity(Integer.class));
        assertEquals(Set.of(1, 2, 3), setSaver.restore(setSaver.save(Set.of(1, 2, 3))));
        @SuppressWarnings("unchecked")
        Set<Integer> mixedSet = (Set<Integer>) (Set<?>) Set.of("bad");
        assertNull(setSaver.restore(mixedSet));

        var mapSaver = StateSavers.map(StateSavers.identity(Integer.class));
        assertEquals(Map.of("k", 7), mapSaver.restore(mapSaver.save(Map.of("k", 7))));
        @SuppressWarnings("unchecked")
        Map<String, Integer> mixedMap = (Map<String, Integer>) (Map<?, ?>) Map.of("k", "wrong");
        assertNull(mapSaver.restore(mixedMap));

        var anchor = new ScrollAnchor("item-9", 12.5, AnchorGravity.START);
        assertEquals(anchor, StateSavers.scrollAnchor().restore(StateSavers.scrollAnchor().save(anchor)));

        var sliver = new SliverAnchor("sec-1", "row-4", 6.0);
        assertEquals(sliver, StateSavers.sliverAnchor().restore(StateSavers.sliverAnchor().save(sliver)));

        var offset = new StateSavers.ScrollOffsetSnapshot(10.0, 250.0);
        assertEquals(offset, StateSavers.scrollOffset2D().restore(StateSavers.scrollOffset2D().save(offset)));
        assertThrows(IllegalArgumentException.class, () -> new StateSavers.ScrollOffsetSnapshot(Double.NaN, 0.0));
    }

    /// Verifies single-use restoration, duplicate key rejection, scope cleanup, unconsumed retention, and thread guard.
    @Test
    void registrySingleConsumptionDuplicateKeyAndUnconsumedPreservation() throws Exception {
        var registry = SaveableStateRegistry.create(Map.of(
                "nested", "kept",
                "count", 9,
                "wrong", "not-an-int"));

        assertTrue(registry.hasSavedState("nested"));
        assertEquals(9, registry.consumeRestored("count", Integer.class));
        assertNull(registry.consumeRestored("count", Integer.class), "Restored snapshot must be consumed once");
        assertNull(registry.consumeRestored("wrong", Integer.class), "Type mismatch must return null");

        var scope = new EffectScope();
        AtomicReference<@Nullable String> live = new AtomicReference<>("v1");
        registry.registerProvider(scope, "draft", live::get);
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerProvider("draft", () -> "dup"));

        var saved1 = registry.performSave();
        assertEquals("kept", saved1.get("nested"));
        assertEquals("v1", saved1.get("draft"));
        assertFalse(saved1.containsKey("count"));

        // Provider returning null removes that entry.
        live.set(null);
        assertFalse(registry.performSave().containsKey("draft"));

        // Disposing the scope unregisters the provider so the key may be registered again.
        scope.close();
        try (var _ = registry.registerProvider("draft", () -> "v2")) {
            assertEquals("v2", registry.performSave().get("draft"));
        }
        assertFalse(registry.performSave().containsKey("draft"));

        // Off-thread access is rejected.
        var failure = new AtomicReference<@Nullable Throwable>();
        var thread = new Thread(() -> {
            try {
                registry.isEmpty();
            } catch (Throwable ex) {
                failure.set(ex);
            }
        });
        thread.start();
        thread.join();
        assertInstanceOf(IllegalStateException.class, failure.get());
    }

    /// Verifies holder isolation, save/close/abort semantics, pruning, and performSaveAll.
    @Test
    void holderMultiKeyIsolationRetainKeysAndSaveAll() throws Exception {
        var holder = SaveableStateHolder.<String>create();
        var regA = holder.openRegistry("a");
        var regB = holder.openRegistry("b");
        try (var _ = regA.registerProvider("text", () -> "alpha");
             var _ = regB.registerProvider("text", () -> "beta")) {
            holder.save("a");
            assertTrue(holder.hasSavedState("a"));
            assertFalse(holder.hasSavedState("b"));
            var all = holder.performSaveAll();
            assertEquals("alpha", all.get("a").get("text"));
            assertEquals("beta", all.get("b").get("text"));

            holder.saveAndClose("a");
            holder.saveAndClose("b");
        }
        assertEquals(2, holder.savedCount());

        // closeWithoutSave preserves previously stored snapshot.
        holder.openRegistry("a");
        holder.closeWithoutSave("a");
        assertTrue(holder.hasSavedState("a"));
        assertEquals("alpha", holder.openRegistry("a").consumeRestored("text", String.class));

        holder.retainKeys(Set.of("b"));
        assertFalse(holder.hasSavedState("a"));
        assertTrue(holder.hasSavedState("b"));
        assertEquals(1, holder.savedCount());

        holder.clear();
        assertEquals(0, holder.savedCount());
    }

    /// Reusable component capturing BuildContext saveable values, custom Widget.registerSaveable, and viewports.
    @NotNullByDefault
    private static final class BranchPage extends Component {
        final String id;
        final List<String> items;
        final AtomicInteger mounts = new AtomicInteger();
        final AtomicInteger unmounts = new AtomicInteger();
        final AtomicReference<@Nullable Signal<String>> draftRef;
        final AtomicReference<@Nullable IntSignal> countRef;
        final AtomicReference<@Nullable BooleanSignal> flagRef;
        final AtomicReference<@Nullable String> widgetTagRef;
        final AtomicReference<@Nullable ScrollViewWidget> scrollRef;
        final AtomicReference<@Nullable VirtualListWidget<String>> listRef;
        final AtomicReference<@Nullable SliverViewportWidget> sliverRef;
        final AtomicReference<@Nullable BranchPage> lastWidget;

        BranchPage(String id, List<String> items,
                   AtomicReference<@Nullable Signal<String>> draftRef,
                   AtomicReference<@Nullable IntSignal> countRef,
                   AtomicReference<@Nullable BooleanSignal> flagRef,
                   AtomicReference<@Nullable String> widgetTagRef,
                   AtomicReference<@Nullable ScrollViewWidget> scrollRef,
                   AtomicReference<@Nullable VirtualListWidget<String>> listRef,
                   AtomicReference<@Nullable SliverViewportWidget> sliverRef,
                   AtomicReference<@Nullable BranchPage> lastWidget) {
            this.id = id;
            this.items = items;
            this.draftRef = draftRef;
            this.countRef = countRef;
            this.flagRef = flagRef;
            this.widgetTagRef = widgetTagRef;
            this.scrollRef = scrollRef;
            this.listRef = listRef;
            this.sliverRef = sliverRef;
            this.lastWidget = lastWidget;
        }

        @Override
        protected WidgetSource build(BuildContext cx) {
            mounts.incrementAndGet();
            lastWidget.set(this);
            cx.scope().onDispose(unmounts::incrementAndGet);
            var draft = cx.saveableString("draft", "initial-" + id);
            var count = cx.saveableInt("count", 0);
            var flag = cx.saveableBoolean("flag", false);
            draftRef.set(draft);
            countRef.set(count);
            flagRef.set(flag);

            var scroll = ScrollViewWidget.of(BoxWidget.create().fixedSize(400f, 1200f))
                    .saveableKey("scroll");
            var list = new VirtualListWidget<>(
                    Signal.of(items),
                    k -> k,
                    (v, _) -> BoxWidget.create().fixedSize(200f, 40f),
                    40f, 40f, 32, AnchorGravity.START)
                    .saveableKey("list");
            var sliver = SliverViewportWidget.vertical()
                    .slivers(SliverBox.of("sec", BoxWidget.create().fixedSize(200f, 1000f)))
                    .saveableKey("sliver");
            scrollRef.set(scroll);
            listRef.set(list);
            sliverRef.set(sliver);

            var holder = new ContainerWidget().children(scroll, list, sliver);
            holder.registerSaveable("note", StateSavers.identity(String.class),
                    widgetTagRef::get, widgetTagRef::set);
            return holder;
        }
    }

    /// Generates numbered list keys.
    private static List<String> rows(int count) {
        var list = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) list.add("row-" + i);
        return List.copyOf(list);
    }

    /// SwitchWidget in SAVEABLE mode unmounts inactive branches yet restores drafts and all three viewports.
    @Test
    void switchSaveablePolicyUnmountsInactiveAndRestoresDraftAndScroll() {
        var selector = Signal.of("A");
        var draftA = new AtomicReference<@Nullable Signal<String>>();
        var countA = new AtomicReference<@Nullable IntSignal>();
        var flagA = new AtomicReference<@Nullable BooleanSignal>();
        var noteA = new AtomicReference<@Nullable String>("unset");
        var scrollA = new AtomicReference<@Nullable ScrollViewWidget>();
        var listA = new AtomicReference<@Nullable VirtualListWidget<String>>();
        var sliverA = new AtomicReference<@Nullable SliverViewportWidget>();
        var widgetA = new AtomicReference<@Nullable BranchPage>();
        var items = rows(40);

        var switcher = SwitchWidget.of(selector, k -> {
            if ("A".equals(k)) {
                return new BranchPage("A", items, draftA, countA, flagA, noteA, scrollA, listA, sliverA, widgetA);
            }
            return Box.empty().size(100f, 100f);
        }).retentionPolicy(BranchRetentionPolicy.SAVEABLE);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 200f), 1f, Color.WHITE);
            ui.mount(switcher);
            ui.commitFrame(1_000_000L);
            ui.commitFrame(2_000_000L);
            assertEquals(0, ui.activeTickers());

            var firstA = widgetA.get();
            assertNotNull(firstA);
            assertTrue(firstA.isMounted());
            draftA.get().set("edited A");
            countA.get().set(7);
            flagA.get().set(true);
            noteA.set("saved-note");
            scrollA.get().scrollTo(35.0, 220.0);
            listA.get().scrollToKey("row-12", 10.0);
            sliverA.get().scrollTo(180.0);
            ui.commitFrame(16_000_000L);

            // Switch to B: A unmounts completely.
            selector.set("B");
            ui.commitFrame(32_000_000L);
            assertFalse(firstA.isMounted(), "SAVEABLE branch must unmount when inactive");
            assertEquals(0, ui.activeTickers());

            // Clear local note reference to verify Widget.registerSaveable actually restores it.
            noteA.set("cleared-before-return");

            // Return to A: rebuilt fresh, all state restored seamlessly.
            selector.set("A");
            ui.commitFrame(48_000_000L);
            ui.commitFrame(49_000_000L);
            var secondA = widgetA.get();
            assertNotNull(secondA);
            assertNotSame(firstA, secondA);
            assertEquals("edited A", draftA.get().peek());
            assertEquals(7, countA.get().peek());
            assertTrue(flagA.get().peek());
            assertEquals("saved-note", noteA.get());
            assertEquals(35.0, scrollA.get().scrollX(), 0.5);
            assertEquals(220.0, scrollA.get().scrollY(), 0.5);
            assertNotNull(listA.get().anchor());
            assertEquals("row-12", listA.get().anchor().businessKey());
            assertEquals(10.0, listA.get().anchor().intraItemOffsetDp(), 0.5);
            assertNotNull(sliverA.get().anchor());
            assertEquals(180.0, sliverA.get().anchor().intraItemOffsetDp(), 0.5);
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Bounded LRU keep-alive saves evicted branches and restores draft and scroll anchor when revisited.
    @Test
    void switchMaxCachedTwoSavesAndRestoresEvictedBranch() {
        var selector = Signal.of("A");
        var controller = new KeepAliveController<String>();
        var items = rows(30);
        var drafts = new HashMap<String, AtomicReference<@Nullable Signal<String>>>();
        var lists = new HashMap<String, AtomicReference<@Nullable VirtualListWidget<String>>>();
        var widgets = new HashMap<String, AtomicReference<@Nullable BranchPage>>();

        var switcher = SwitchWidget.of(selector, k -> new BranchPage(
                k, items,
                drafts.computeIfAbsent(k, _ -> new AtomicReference<>()),
                new AtomicReference<>(), new AtomicReference<>(), new AtomicReference<>(),
                new AtomicReference<>(),
                lists.computeIfAbsent(k, _ -> new AtomicReference<>()),
                new AtomicReference<>(),
                widgets.computeIfAbsent(k, _ -> new AtomicReference<>())))
                .maxCached(2)
                .saveEvictedState(true)
                .cacheController(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 200f), 1f, Color.WHITE);
            ui.mount(switcher);
            ui.commitFrame(1_000_000L);
            ui.commitFrame(2_000_000L);
            var firstA = widgets.get("A").get();
            drafts.get("A").get().set("draft-A");
            lists.get("A").get().scrollToKey("row-10", 5.0);
            ui.commitFrame(10_000_000L);

            selector.set("B");
            ui.commitFrame(20_000_000L);
            assertEquals(2, controller.cachedCount());
            assertTrue(firstA.isMounted());

            // Visiting C evicts A (LRU), keeping only 2 live trees while saving A's snapshot.
            selector.set("C");
            ui.commitFrame(30_000_000L);
            assertEquals(2, controller.cachedCount());
            assertEquals(List.of("B", "C"), controller.cachedKeys());
            assertFalse(firstA.isMounted());
            assertEquals(1, controller.savedStateCount());

            // Returning to A rebuilds A and restores its draft and ScrollAnchor.
            selector.set("A");
            ui.commitFrame(40_000_000L);
            ui.commitFrame(41_000_000L);
            assertNotSame(firstA, widgets.get("A").get());
            assertEquals("draft-A", drafts.get("A").get().peek());
            assertNotNull(lists.get("A").get().anchor());
            assertEquals("row-10", lists.get("A").get().anchor().businessKey());
            assertEquals(5.0, lists.get("A").get().anchor().intraItemOffsetDp(), 0.5);
        }
    }

    /// KeepAliveController distinguishes saving eviction from destructive eviction and clearSavedState.
    @Test
    void keepAliveControllerEvictAndClearSavedState() {
        var selector = Signal.of("A");
        var controller = new KeepAliveController<String>();
        var draftA = new AtomicReference<@Nullable Signal<String>>();
        var switcher = SwitchWidget.of(selector, k -> new Component() {
            @Override
            protected WidgetSource build(BuildContext cx) {
                var d = cx.saveableString("d", "fresh-" + k);
                if ("A".equals(k)) draftA.set(d);
                return Box.empty();
            }
        }).retentionPolicy(BranchRetentionPolicy.SAVEABLE).cacheController(controller);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 100f), 1f, Color.WHITE);
            ui.mount(switcher);
            ui.commitFrame(1_000_000L);
            draftA.get().set("kept-A");

            // evict(A, false) saves snapshot before rebuilding A.
            assertTrue(controller.evict("A", false));
            ui.commitFrame(16_000_000L);
            assertEquals("kept-A", draftA.get().peek());

            // evict(A, true) discards snapshot so rebuilt A starts fresh.
            assertTrue(controller.evict("A", true));
            ui.commitFrame(32_000_000L);
            assertEquals("fresh-A", draftA.get().peek());

            // Save A by switching away, then clearSavedState(A) before returning.
            draftA.get().set("dormant-A");
            selector.set("B");
            ui.commitFrame(48_000_000L);
            assertEquals(1, controller.savedStateCount());
            assertTrue(controller.clearSavedState("A"));
            assertEquals(0, controller.savedStateCount());
            assertFalse(controller.clearSavedState("A"));

            selector.set("A");
            ui.commitFrame(64_000_000L);
            assertEquals("fresh-A", draftA.get().peek());
        }
    }

    /// External SaveableStateHolder persists branch drafts across remounts of SwitchWidget itself.
    @Test
    void externalSaveableStateHolderSurvivesSwitchRemount() {
        var holder = SaveableStateHolder.<String>create();
        var selector = Signal.of("A");
        var draftRef = new AtomicReference<@Nullable Signal<String>>();

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 100f), 1f, Color.WHITE);
            var first = SwitchWidget.of(selector, _ -> new Component() {
                @Override
                protected WidgetSource build(BuildContext cx) {
                    draftRef.set(cx.saveableString("draft", "init"));
                    return Box.empty();
                }
            }).retentionPolicy(BranchRetentionPolicy.SAVEABLE).saveableStateHolder(holder);
            ui.mount(first);
            ui.commitFrame(1_000_000L);
            draftRef.get().set("persisted");
        }
        assertTrue(holder.hasSavedState("A"));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 100f), 1f, Color.WHITE);
            var second = SwitchWidget.of(selector, _ -> new Component() {
                @Override
                protected WidgetSource build(BuildContext cx) {
                    draftRef.set(cx.saveableString("draft", "init"));
                    return Box.empty();
                }
            }).retentionPolicy(BranchRetentionPolicy.SAVEABLE).saveableStateHolder(holder);
            ui.mount(second);
            ui.commitFrame(1_000_000L);
            assertEquals("persisted", draftRef.get().peek());
        }
    }
}
