package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.CommitPhaseViolationException;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDelta;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollAnchor;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.ClipNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Black-box viewport realization, anchor and lifetime checks.
@NotNullByDefault
final class VirtualListTest {
    /// A stable identity and a replaceable logical height.
    @NotNullByDefault
    private record Item(int key, int height) {}

    /// Reads an item binding without reconstructing its parent component.
    @NotNullByDefault
    private static final class Cell extends Widget {
        /// Current row data.
        private final ReadableSignal<Item> item;

        /// Captures the binding for one business key.
        Cell(ReadableSignal<Item> item) {
            this.item = item;
        }

        /// Remeasures only when the row data changes.
        @Override
        protected void onMount() {
            watchLayout(item::get);
        }

        /// Uses the actual height, which can differ from the list estimate.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            return LayoutMetrics.of(constraints.maxWidth(), item.peek().height());
        }
    }

    /// Each mounted row owns one observer of an external counter.
    @NotNullByDefault
    private static final class Probe extends Component {
        /// Current row data.
        private final ReadableSignal<Item> item;
        /// Current document index.
        private final ReadableIntSignal index;
        /// External source shared by every row.
        private final IntSignal shared;
        /// Detects accidental remounts.
        private int builds;
        /// Detects stale observers.
        private int observations;
        /// Paired item and index history.
        private final List<String> changes = new ArrayList<>();

        /// Retains the caller's handles.
        Probe(ReadableSignal<Item> item, ReadableIntSignal index, IntSignal shared) {
            this.item = item;
            this.index = index;
            this.shared = shared;
        }

        /// Installs two independently tracked leaf effects.
        @Override
        protected Widget build(BuildContext cx) {
            builds++;
            cx.scope().effect(() -> {
                shared.get();
                observations++;
            });
            cx.scope().effect(() -> changes.add(item.get().height() + "@" + index.get()));
            return new Cell(item);
        }
    }

    /// A fixed 20 dp document with monotonically ordered keys.
    private static @Unmodifiable List<Item> rows(int count) {
        return IntStream.range(0, count).mapToObj(i -> new Item(i, 20)).toList();
    }

    /// Commits until the viewport has no outstanding measurements.
    private static void settle(UIRuntime runtime) {
        for (int i = 0; i < 10 && runtime.hasPendingWork(); i++) runtime.commitFrame(runtime.commitVersion() + 1);
        assertFalse(runtime.hasPendingWork());
    }

    /// Finds an active row by business identity.
    private static Probe row(VirtualListWidget<Item> list, int key) {
        return list.children().stream().map(Probe.class::cast)
                .filter(p -> p.item.peek().key() == key).findFirst().orElseThrow();
    }

    /// Measures a row's viewport-relative top including the subpixel scene translation.
    private static double top(VirtualListWidget<Item> list, Probe row) {
        return Objects.requireNonNull(row.layoutGeometry()).logicalBounds().y() - list.localScrollOffset();
    }

    /// Seeking across a large variable-height list retains only a window of live observers.
    @Test
    void largeDocumentLifetimes() {
        try (var ui = new UIRuntime()) {
            var source = Signal.of(IntStream.range(0, 100_000).mapToObj(i -> new Item(i, 18 + i % 5)).toList());
            var shared = Signal.ofInt(0);
            var created = new ArrayList<Probe>();
            var list = new VirtualListWidget<>(source, Item::key, (item, index) -> {
                var probe = new Probe(item, index, shared);
                created.add(probe);
                return probe;
            }, 20, 40, 32, AnchorGravity.START);
            ui.configureViewport(new Size(120, 160), 1, Color.WHITE);
            ui.mount(list);
            settle(ui);
            for (int key = 5000; key < 100_000; key += 5000) {
                var guards = list.children().stream().map(Widget::mountGuard).toList();
                var scopes = list.children().stream().map(Widget::mountScope).toList();
                list.scrollToKey(key, 0.5);
                settle(ui);
                assertEquals(new ScrollAnchor(key, 0.5, AnchorGravity.START), list.anchor());
                assertEquals(-0.5, top(list, row(list, key)));
                assertTrue(list.children().size() < 30);
                for (var guard : guards) assertFalse(guard.isAlive());
                for (var scope : scopes) assertTrue(scope.isDisposed());
            }
            int previous = created.stream().mapToInt(p -> p.observations).sum();
            shared.inc();
            settle(ui);
            assertEquals(previous + list.children().size(), created.stream().mapToInt(p -> p.observations).sum());
            ui.unmount();
            settle(ui);
            shared.inc();
            assertFalse(ui.hasPendingWork());
            assertTrue(list.children().isEmpty());
        }
    }

    /// Inserting earlier data and correcting a preceding measured height leave the anchor fixed.
    @Test
    void keyedUpdatesAndAnchorCompensation() {
        try (var ui = new UIRuntime(); var scope = new EffectScope()) {
            var source = Signal.of(rows(50));
            var shared = Signal.ofInt(0);
            var list = new VirtualListWidget<>(source, Item::key, (item, index) -> new Probe(item, index, shared),
                    20, 40, 16, AnchorGravity.START);
            ui.configureViewport(new Size(100, 80), 1, Color.BLACK);
            ui.mount(list.scrollToKey(20, 3.5));
            settle(ui);
            var position = list.verticalScrollPosition();
            var phases = new ArrayList<CommitPhase>();
            scope.effect(() -> {
                position.metricsSignal().get();
                phases.add(ui.currentPhase());
            });
            phases.clear();
            var retained = row(list, 20);
            var id = retained.mountId();
            var counter = retained.stateOwner().intState("counter", 9);
            counter.inc();
            var anchor = list.anchor();
            assertEquals(-3.5, top(list, retained));
            var changed = new ArrayList<>(source.peek());
            changed.set(19, new Item(19, 31));
            changed.set(20, new Item(20, 27));
            changed.addFirst(new Item(-1, 20));
            source.set(List.copyOf(changed));
            settle(ui);
            assertEquals(List.of(CommitPhase.POST_COMMIT_EFFECTS), phases);
            assertEquals(position.metrics(), position.metricsSignal().peek());
            assertSame(retained, row(list, 20));
            assertEquals(1, retained.builds);
            assertEquals(id, retained.mountId());
            assertEquals(10, row(list, 20).stateOwner().intState("counter", 0).peek());
            assertEquals(List.of("20@20", "27@21"), retained.changes);
            assertEquals(anchor, list.anchor());
            assertEquals(434.5, list.scrollOffset());
            assertEquals(-3.5, top(list, retained));
        }
    }

    /// Appended messages track the tail only while the reader is already there.
    @Test
    void endGravity() {
        try (var ui = new UIRuntime()) {
            var source = Signal.of(rows(8));
            var list = new VirtualListWidget<>(source, Item::key, (item, index) -> new Cell(item),
                    20, 40, 12, AnchorGravity.END);
            ui.configureViewport(new Size(100, 60), 1, Color.WHITE);
            ui.mount(list);
            settle(ui);
            assertEquals(100, list.scrollOffset());
            var snapshot = new ArrayList<>(source.peek());
            snapshot.add(new Item(8, 24));
            source.set(List.copyOf(snapshot));
            settle(ui);
            assertEquals(124, list.scrollOffset());
            list.scrollBy(-59);
            settle(ui);
            var anchor = new ScrollAnchor(3, 5, AnchorGravity.END);
            assertEquals(anchor, list.anchor());
            snapshot.set(2, new Item(2, 28));
            snapshot.addFirst(new Item(-1, 20));
            snapshot.addLast(new Item(9, 20));
            source.set(List.copyOf(snapshot));
            settle(ui);
            assertEquals(93, list.scrollOffset());
            assertEquals(anchor, list.anchor());
        }
    }

    /// A large absolute offset retains its fraction through local placement and scene translation.
    @Test
    void doublePrecision() {
        try (var ui = new UIRuntime()) {
            var source = Signal.of(IntStream.range(0, 100_000).boxed().toList());
            var list = new VirtualListWidget<>(source, i -> i, (item, index) -> BoxWidget.create().height(250),
                    250, 0, 4, AnchorGravity.START);
            ui.configureViewport(new Size(150, 100), 1, Color.BLACK);
            ui.mount(list.scrollTo(20_000_000.5));
            settle(ui);
            assertEquals(20_000_000.5, list.scrollOffset());
            assertEquals(new ScrollAnchor(80_000, 0.5, AnchorGravity.START), list.anchor());
            var first = list.children().getFirst();
            assertEquals(0, Objects.requireNonNull(first.layoutGeometry()).snappedLogicalBounds().y());
            assertEquals(0.5, list.localScrollOffset());
            list.scrollBy(0.125);
            settle(ui);
            assertSame(first, list.children().getFirst());
            assertEquals(0.625, list.localScrollOffset());
            var layers = assertInstanceOf(GroupNode.class, Objects.requireNonNull(ui.lastScene()).root());
            assertEquals(2, layers.children().size());
            assertInstanceOf(ClipNode.class, layers.children().getLast());
            var virtualNode = assertInstanceOf(ScrollNode.class, layers.children().getFirst());
            assertEquals(0.625, virtualNode.scrollY());
            assertThrows(IllegalArgumentException.class, () -> list.scrollTo(Double.NaN));
            var plain = ScrollViewWidget.of(BoxWidget.create().size(100, 100));
            ui.mount(plain.scrollTo(20_000_000.5, 20_000_000.25));
            settle(ui);
            assertEquals(20_000_000.5, plain.scrollX());
            assertEquals(20_000_000.25, plain.scrollY());
            var plainNode = assertInstanceOf(ScrollNode.class, Objects.requireNonNull(ui.lastScene()).root());
            assertEquals(plain.scrollX(), plainNode.scrollX());
            assertEquals(plain.scrollY(), plainNode.scrollY());
            assertThrows(IllegalArgumentException.class, () -> plain.scrollBy(0, Double.POSITIVE_INFINITY));
        }
    }

    /// Window continuation must not remeasure siblings or grant access to another viewport.
    @Test
    void budgetAndIsolation() {
        try (var ui = new UIRuntime()) {
            var parent = new ContainerWidget();
            var sibling = new ContainerWidget();
            var built = new ArrayList<Integer>();
            var list = new VirtualListWidget<>(Signal.of(rows(50)), Item::key, (item, index) -> {
                assertThrows(CommitPhaseViolationException.class, () -> parent.markDirty(DirtyDomain.LAYOUT));
                assertThrows(CommitPhaseViolationException.class, () -> sibling.markDirty(DirtyDomain.PAINT));
                assertThrows(CommitPhaseViolationException.class, () -> ui.withVirtualization(sibling, s -> s.slots()));
                built.add(index.peek());
                return new Cell(item);
            }, 20, 0, 2, AnchorGravity.START);
            ui.configureViewport(new Size(100, 120), 1, Color.BLACK);
            ui.mount(parent.children(sibling, list));
            for (int i = 1; i <= 3; i++) {
                assertTrue(ui.hasPendingWork());
                ui.commitFrame(i);
                assertEquals(2 * i, built.size());
                assertEquals(2 * i, list.children().size());
                if (i > 1) {
                    assertEquals(0, parent.measureCount());
                    assertEquals(0, sibling.measureCount());
                }
            }
            assertFalse(ui.hasPendingWork());
        }
    }

    /// Components realized during virtual layout may initialize and write fresh local signals.
    @Test
    void localSignalWriteDuringRealize() {
        try (var ui = new UIRuntime()) {
            var observed = new ArrayList<Integer>();
            var list = new VirtualListWidget<>(Signal.of(rows(3)), Item::key, (item, index) -> new Component() {
                @Override
                protected Widget build(BuildContext cx) {
                    var local = cx.intState("local", 0);
                    local.set(42);
                    observed.add(local.peek());
                    return new Cell(item);
                }
            }, 20, 0, 8, AnchorGravity.START);
            ui.configureViewport(new Size(100, 100), 1, Color.WHITE);
            ui.mount(list);
            settle(ui);
            assertEquals(List.of(42, 42, 42), observed);
        }
    }

    /// A tail-only delta containing a duplicate key must not partially mutate VirtualListWidget extents.
    @Test
    void tailOnlyDuplicateKeyDeltaFallsBackAtomically() {
        var initial = rows(3);
        var itemsSig = Signal.of(initial);
        var deltaSig = Signal.of(ListDelta.reset(0L, 1L, initial));
        var source = new ListDeltaSource<Item>() {
            @Override public ReadableSignal<ListDelta<Item>> deltaSignal() { return deltaSig; }
            @Override public ReadableSignal<@Unmodifiable List<Item>> itemsSignal() { return itemsSig; }
            @Override public long revision() { return deltaSig.peek().toRevision(); }
            @Override public @Unmodifiable List<Item> snapshot() { return deltaSig.peek().snapshot(); }
        };
        try (var ui = new UIRuntime()) {
            var list = VirtualListWidget.of(source, Item::key, (item, index) -> new Cell(item), 20f);
            ui.configureViewport(new Size(100, 100), 1, Color.WHITE);
            ui.mount(list);
            settle(ui);
            assertEquals(60.0, list.contentExtent(), 1e-4);

            // Emit a tail-only append with a valid new item (key 3) followed by a duplicate (key 0).
            var badSnap = List.of(new Item(0, 20), new Item(1, 20), new Item(2, 20),
                    new Item(3, 20), new Item(0, 20));
            deltaSig.set(new ListDelta<>(1L, 2L,
                    List.of(new ListChange.Inserted<>(3, List.of(new Item(3, 20), new Item(0, 20)))),
                    badSnap));
            assertThrows(IllegalArgumentException.class, () -> ui.commitFrame(ui.commitVersion() + 1));
            // Extents must NOT contain the partially appended key 3 (extent stays 60, not 80).
            assertEquals(60.0, list.contentExtent(), 1e-4);
        }
    }
}
