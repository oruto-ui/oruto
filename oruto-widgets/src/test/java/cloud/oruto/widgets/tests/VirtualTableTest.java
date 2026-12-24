package cloud.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.input.*;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.test.HeadlessTestPlatform;
import cloud.oruto.widgets.ContextMenu;
import cloud.oruto.widgets.MenuItem;
import cloud.oruto.widgets.collection.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies clipped windows, retained row identity and interaction ordering.
@NotNullByDefault
final class VirtualTableTest {
    /// Viewport covers four rows and three columns.
    private static HeadlessTestPlatform platform() {
        return HeadlessTestPlatform.create(new Size(300, 160), 1, Color.WHITE);
    }

    /// Cell with a subscription that must retire on either axis.
    @NotNullByDefault
    private static final class Probe extends Widget {
        /// Observable effect runs.
        private final AtomicInteger reads;
        /// External shared input.
        private final Signal<Integer> input;

        /// Retains the shared source only while mounted.
        Probe(AtomicInteger reads, Signal<Integer> input) {
            this.reads = reads;
            this.input = input;
        }

        /// One subscription per visible cell.
        @Override protected void onMount() {
            mountScope().effect(() -> {
                input.get();
                reads.incrementAndGet();
            });
        }
    }

    /// Six million logical cells produce only a viewport of subscriptions.
    @Test void boundedSlots() {
        var input = Signal.of(0);
        var reads = new AtomicInteger();
        var columns = IntStream.range(0, 120).mapToObj(i -> new TableColumn<Integer>("id" + i, "C" + i,
                100, 50, 140, true, null, (item, index) -> new Probe(reads, input))).toList();
        var table = new VirtualTable<>(Signal.of(IntStream.range(0, 50_000).boxed().toList()), i -> i, columns);
        try (var host = platform()) {
            host.mount(table);
            assertEquals(12, host.findAll(n -> n.role() == SemanticRole.CELL).size());
            var old = table.children().getFirst().mountGuard();
            table.scrollTo(6_012.25, 0);
            host.commit();
            assertTrue(old.isAlive());
            assertEquals(16, host.findAll(n -> n.role() == SemanticRole.CELL).size());
            table.scrollTo(9_035, 1_200_001.5);
            host.commit();
            assertFalse(old.isAlive());
            reads.set(0);
            input.set(1);
            host.commit();
            assertEquals(20, reads.get());
            assertEquals(4, host.findAll(n -> n.role() == SemanticRole.COLUMN_HEADER).size());
            assertEquals(5, host.findAll(n -> n.role() == SemanticRole.ROW).size());
        }
        reads.set(0);
        input.set(2);
        assertEquals(0, reads.get());
    }

    /// Sortable score row.
    @NotNullByDefault
    private record Score(String key, int value) {}

    /// The selected business key moves to the end after a price update.
    private static List<Score> data(int value) {
        return List.of(new Score("A", value), new Score("B", 20), new Score("C", 30));
    }

    /// Original application bindings retained across sorting.
    private static VirtualTable<Score> table(Signal<List<Score>> source, Map<String, ReadableSignal<Score>> bindings) {
        var score = new TableColumn<Score>("score", "Score", 100, 70, 130, true,
                Comparator.comparingInt(Score::value), (item, index) -> {
                    bindings.put(item.peek().key(), item);
                    return TextWidget.bind(() -> Integer.toString(item.get().value())).fonts(TestFonts.chain());
                });
        return new VirtualTable<>(source, Score::key, List.of(score));
    }

    /// Header commands and divider gestures never overlap.
    @Test void headers() {
        var table = table(Signal.of(data(10)), new HashMap<>());
        try (var host = platform()) {
            host.mount(table);
            host.click(50, 15);
            assertEquals(SortDirection.ASCENDING, table.sortSpec().direction());
            host.click(50, 15);
            assertEquals(List.of("C", "B", "A"), table.visualKeys());
            host.click(50, 15);
            assertEquals(SortDirection.NONE, table.sortSpec().direction());
            host.drag(98, 15, 190, 15, 3, PointerKind.MOUSE);
            assertEquals(130f, table.columnWidth("score"));
            host.drag(129, 15, 20, 15, 3, PointerKind.MOUSE);
            assertEquals(70f, table.columnWidth("score"));
            assertEquals(SortDirection.NONE, table.sortSpec().direction());
        }
    }

    /// A pressed row stays stationary but consumes new values immediately.
    @Test void pressAndRelease() {
        var source = Signal.of(data(10));
        var bindings = new HashMap<String, ReadableSignal<Score>>();
        var table = table(source, bindings).sortBy(new SortSpec("score", SortDirection.ASCENDING));
        try (var host = platform()) {
            host.mount(table);
            var runtime = host.runtime();
            var value = bindings.get("A");
            var row = table.children().getFirst();
            runtime.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    50, 48, 0, runtime.surfaceGeneration(), runtime.commitVersion()));
            source.set(data(50));
            host.commit();
            assertSame(row, table.children().getFirst());
            assertEquals(50, value.peek().value());
            assertNotNull(host.findByRoleAndName(SemanticRole.TEXT, "50"));
            assertNull(host.findByRoleAndName(SemanticRole.TEXT, "10"));
            assertEquals(List.of("A", "B", "C"), table.visualKeys());
            assertTrue(table.hasPendingReorder());
            runtime.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    50, 48, 1, runtime.surfaceGeneration(), runtime.commitVersion()));
            host.commit();
            assertEquals(List.of("B", "C", "A"), table.visualKeys());
            assertSame(row, table.children().get(2));
            assertFalse(table.hasPendingReorder());
            host.pressKey(PhysicalKey.UP, 0, null);
            assertTrue(table.selection().isSelected("C"));
        }
    }

    /// A contextual menu and an application transaction hold independent locks.
    @Test void contextLock() {
        var source = Signal.of(data(10));
        var table = table(source, new HashMap<>()).sortBy(new SortSpec("score", SortDirection.ASCENDING));
        var menu = new ContextMenu(table, List.of(MenuItem.of("Review", () -> {})));
        try (var host = platform()) {
            host.mount(menu);
            var runtime = host.runtime();
            runtime.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                    PointerAction.DOWN, 50, 48, 1, 0, 0, false, 2, 2, 0,
                    0, runtime.surfaceGeneration(), runtime.commitVersion()));
            assertTrue(menu.menu().isExpanded());
            source.set(data(50));
            host.commit();
            assertTrue(table.hasPendingReorder());
            var lock = table.freezeVisualOrder();
            menu.menu().close();
            host.commit();
            assertEquals("A", table.visualKeys().getFirst());
            lock.close();
            host.commit();
            assertEquals("B", table.visualKeys().getFirst());
        }
    }

    /// Clicking or navigating rows updates both painted cell background and SemanticFlag.SELECTED live.
    @Test void selectionUpdatesBackgroundAndSemanticFlagLive() {
        var table = table(Signal.of(data(10)), new HashMap<>());
        try (var host = platform()) {
            host.mount(table);
            host.click(50, 48);
            assertTrue(table.selection().isSelected("A"));
            var rows = host.findAll(n -> n.role() == SemanticRole.ROW);
            assertNotEquals(0, rows.getFirst().flags() & cloud.oruto.core.semantics.SemanticFlag.SELECTED.mask());
            var rowWidget = table.children().getFirst();
            var box = rowWidget.children().getFirst().children().getFirst();
            assertNotEquals(Color.TRANSPARENT,
                    ((cloud.oruto.scene.SolidBrush) box.presented(cloud.oruto.core.style.StyleKey.BACKGROUND)).color());
            host.pressKey(PhysicalKey.DOWN, 0, null);
            assertTrue(table.selection().isSelected("B"));
            assertFalse(table.selection().isSelected("A"));
            assertEquals(Color.TRANSPARENT,
                    ((cloud.oruto.scene.SolidBrush) box.presented(cloud.oruto.core.style.StyleKey.BACKGROUND)).color());
            rows = host.findAll(n -> n.role() == SemanticRole.ROW);
            assertEquals(0, rows.getFirst().flags() & cloud.oruto.core.semantics.SemanticFlag.SELECTED.mask());
            assertNotEquals(0, rows.get(1).flags() & cloud.oruto.core.semantics.SemanticFlag.SELECTED.mask());
        }
    }
}
