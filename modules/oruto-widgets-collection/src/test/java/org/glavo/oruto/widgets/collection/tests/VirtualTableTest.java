package org.glavo.oruto.widgets.collection.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.ScrollBarPolicy;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.ContextMenuWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.collection.*;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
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
        var table = new VirtualTableWidget<>(Signal.of(IntStream.range(0, 50_000).boxed().toList()), i -> i, columns);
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
    private static VirtualTableWidget<Score> table(Signal<List<Score>> source, Map<String, ReadableSignal<Score>> bindings) {
        var score = new TableColumn<Score>("score", "Score", 100, 70, 130, true,
                Comparator.comparingInt(Score::value), (item, index) -> {
                    bindings.put(item.peek().key(), item);
                    return TextWidget.bind(() -> Integer.toString(item.get().value())).fonts(TestFonts.chain());
                });
        return new VirtualTableWidget<>(source, Score::key, List.of(score));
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

    /// Removed rows stay selected until the frozen order is released.
    @Test void removedSelectionFollowsVisualOrder() {
        var source = Signal.of(data(10));
        var table = table(source, new HashMap<>());
        try (var host = platform()) {
            host.mount(table);
            table.selection().selectSingle("A");
            var lock = table.freezeVisualOrder();
            source.set(List.of(new Score("B", 20)));
            host.commit();
            assertTrue(table.selection().isSelected("A"));
            lock.close();
            host.commit();
            assertEquals(List.of("B"), table.visualKeys());
            assertTrue(table.selection().selectedKeys().peek().isEmpty());
            assertNull(table.selection().anchorKey());
            assertNull(table.selection().activeKey());
        }
    }

    /// A post-commit source replacement supersedes pending selection cleanup.
    @Test void restoredSelectionSurvivesTransientRemoval() {
        var source = Signal.of(data(10));
        var table = table(source, new HashMap<>());
        try (var host = platform()) {
            host.mount(table);
            table.selection().selectSingle("A");
            source.set(List.of());
            host.runtime().scheduleAfterCommit(() -> source.set(data(20)));
            host.commit();
            host.commit();
            assertTrue(table.selection().isSelected("A"));
            assertEquals("A", table.selection().activeKey());
        }
    }

    /// A contextual menu and an application transaction hold independent locks.
    @Test void contextLock() {
        var source = Signal.of(data(10));
        var table = table(source, new HashMap<>()).sortBy(new SortSpec("score", SortDirection.ASCENDING));
        var menu = new ContextMenuWidget(table, List.of(MenuItem.of("Review", () -> {})));
        try (var host = platform()) {
            host.mount(menu);
            var runtime = host.runtime();
            runtime.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                    PointerAction.DOWN, 50, 48, 1, 0, 0, false, 2, 2, 0,
                    0, runtime.surfaceGeneration(), runtime.commitVersion()));
            runtime.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                    PointerAction.UP, 50, 48, 1, 0, 0, false, 2, 0, 0,
                    1_000_000L, runtime.surfaceGeneration(), runtime.commitVersion()));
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
            assertNotEquals(0, rows.getFirst().flags() & org.glavo.oruto.core.semantics.SemanticFlag.SELECTED.mask());
            var rowWidget = table.children().getFirst();
            var box = rowWidget.children().getFirst().children().getFirst();
            assertNotEquals(Color.TRANSPARENT,
                    ((org.glavo.oruto.scene.SolidBrush) box.presented(org.glavo.oruto.core.style.StyleKey.BACKGROUND)).color());
            host.pressKey(PhysicalKey.DOWN, 0, null);
            assertTrue(table.selection().isSelected("B"));
            assertFalse(table.selection().isSelected("A"));
            assertEquals(Color.TRANSPARENT,
                    ((org.glavo.oruto.scene.SolidBrush) box.presented(org.glavo.oruto.core.style.StyleKey.BACKGROUND)).color());
            rows = host.findAll(n -> n.role() == SemanticRole.ROW);
            assertEquals(0, rows.getFirst().flags() & org.glavo.oruto.core.semantics.SemanticFlag.SELECTED.mask());
            assertNotEquals(0, rows.get(1).flags() & org.glavo.oruto.core.semantics.SemanticFlag.SELECTED.mask());
        }
    }

    /// Rich row snapshot for pinned columns, multi-sort, and inline editing tests.
    @NotNullByDefault
    private record Item(String id, String group, int score, String note) {}

    /// Sends a mouse pointer event with explicit timestamp and modifier mask.
    private static void pointer(HeadlessTestPlatform host, PointerAction action, float x, float y,
                                int modifiers, long timestampNanos) {
        var ui = host.runtime();
        int button = action == PointerAction.DOWN || action == PointerAction.UP ? 1 : 0;
        int buttons = action == PointerAction.DOWN || action == PointerAction.MOVE ? 1 : 0;
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, action,
                x, y, buttons, 0f, 0f, false, button, buttons, modifiers,
                timestampNanos, ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Clicks once at the given coordinates and timestamp.
    private static void click(HeadlessTestPlatform host, float x, float y, int modifiers, long timestampNanos) {
        pointer(host, PointerAction.DOWN, x, y, modifiers, timestampNanos);
        pointer(host, PointerAction.UP, x, y, modifiers, timestampNanos);
    }

    /// Finds the committed world bounds of the first header matching {@code title}.
    private static Rect headerBounds(HeadlessTestPlatform host, String title) {
        var node = Objects.requireNonNull(host.findByRoleAndName(SemanticRole.COLUMN_HEADER, title),
                "Missing header: " + title);
        return node.bounds();
    }

    /// Verifies left/right pinned columns stay anchored while center columns scroll and hit-test properly.
    @Test void pinnedColumnsStayAnchoredAndHitTest() {
        var rows = Signal.of(List.of(
                new Item("r1", "A", 10, "one"),
                new Item("r2", "B", 20, "two")));
        var columns = List.of(
                new TableColumn<Item>("id", "ID", 80, 50, 150, true,
                        Comparator.comparing(Item::id),
                        (item, idx) -> TextWidget.bind(() -> item.get().id()).fonts(TestFonts.chain()))
                        .withPin(ColumnPin.LEFT),
                new TableColumn<Item>("c1", "Col1", 120, 60, 200, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().group()).fonts(TestFonts.chain())),
                new TableColumn<Item>("c2", "Col2", 120, 60, 200, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().note()).fonts(TestFonts.chain())),
                new TableColumn<Item>("c3", "Col3", 120, 60, 200, true, null,
                        (item, idx) -> TextWidget.bind(() -> String.valueOf(item.get().score())).fonts(TestFonts.chain())),
                new TableColumn<Item>("status", "Status", 70, 50, 140, true,
                        Comparator.comparingInt(Item::score),
                        (item, idx) -> TextWidget.bind(() -> "OK").fonts(TestFonts.chain()))
                        .withPin(ColumnPin.RIGHT));
        var table = new VirtualTableWidget<>(rows, Item::id, columns);
        try (var host = HeadlessTestPlatform.create(new Size(300, 160), 1f, Color.WHITE)) {
            host.mount(table);
            assertEquals(0f, headerBounds(host, "ID").x(), 0.5f);
            assertEquals(230f, headerBounds(host, "Status").x(), 0.5f);

            table.scrollTo(150, 0);
            host.commit();
            assertEquals(0f, headerBounds(host, "ID").x(), 0.5f);
            assertEquals(230f, headerBounds(host, "Status").x(), 0.5f);

            click(host, 260, 15, 0, 10_000_000L);
            host.commit();
            assertEquals(new SortSpec("status", SortDirection.ASCENDING), table.sortSpec());

            table.pinColumn("c1", ColumnPin.LEFT);
            host.commit();
            assertEquals(ColumnPin.LEFT, table.columnPin("c1"));
            assertEquals(80f, headerBounds(host, "Col1").x(), 0.5f);
        }
    }

    /// Verifies column visibility, programmatic reorder, header drag-reorder, Escape cancel, and double-click auto-fit.
    @Test void visibilityReorderAutoFitAndEscapeCancel() {
        var rows = Signal.of(List.of(
                new Item("r1", "Alpha", 1, "Very wide sample content string"),
                new Item("r2", "Beta", 2, "Short")));
        var observedOrder = new AtomicReference<@Nullable List<String>>();
        var columns = List.of(
                new TableColumn<Item>("a", "A", 90, 60, 260, true,
                        Comparator.comparing(Item::id),
                        (item, idx) -> TextWidget.bind(() -> item.get().id()).fonts(TestFonts.chain())),
                new TableColumn<Item>("b", "B", 90, 60, 260, true,
                        Comparator.comparing(Item::group),
                        (item, idx) -> TextWidget.bind(() -> item.get().note()).fonts(TestFonts.chain())),
                new TableColumn<Item>("c", "C", 90, 60, 260, true,
                        Comparator.comparingInt(Item::score),
                        (item, idx) -> TextWidget.bind(() -> String.valueOf(item.get().score())).fonts(TestFonts.chain())));
        var table = new VirtualTableWidget<>(rows, Item::id, columns)
                .onColumnOrderChange(observedOrder::set);
        try (var host = HeadlessTestPlatform.create(new Size(360, 160), 1f, Color.WHITE)) {
            host.mount(table);

            table.setColumnVisible("c", false);
            host.commit();
            assertFalse(table.isColumnVisible("c"));
            assertEquals(Set.of("c"), table.hiddenColumns());
            table.setColumnVisible("c", true);
            host.commit();
            assertTrue(table.isColumnVisible("c"));

            table.reorderColumn("c", 0);
            host.commit();
            assertEquals(List.of("c", "a", "b"), table.columnOrder());
            assertEquals(List.of("c", "a", "b"), observedOrder.get());

            pointer(host, PointerAction.DOWN, 40, 15, 0, 10_000_000L);
            pointer(host, PointerAction.MOVE, 240, 15, 0, 20_000_000L);
            pointer(host, PointerAction.UP, 240, 15, 0, 30_000_000L);
            host.commit();
            assertEquals(List.of("a", "b", "c"), table.columnOrder());

            pointer(host, PointerAction.DOWN, 40, 15, 0, 100_000_000L);
            pointer(host, PointerAction.MOVE, 240, 15, 0, 110_000_000L);
            host.runtime().inputDispatcher().dispatch(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE, null, null, false, null, 0, 120_000_000L));
            pointer(host, PointerAction.UP, 240, 15, 0, 130_000_000L);
            host.commit();
            assertEquals(List.of("a", "b", "c"), table.columnOrder());

            float before = table.columnWidth("b");
            click(host, 178, 15, 0, 200_000_000L);
            click(host, 178, 15, 0, 320_000_000L);
            host.commit();
            float after = table.columnWidth("b");
            assertNotEquals(before, after);
            assertTrue(after >= 60f && after <= 260f);
        }
    }

    /// Verifies Shift+Click multi-column sorting and backwards compatibility of sortSpec/sortBy.
    @Test void multiColumnSortingAndTieBreaking() {
        var rows = Signal.of(List.of(
                new Item("1", "B", 20, ""),
                new Item("2", "A", 30, ""),
                new Item("3", "A", 10, ""),
                new Item("4", "B", 5, "")));
        var columns = List.of(
                new TableColumn<Item>("group", "Group", 100, 60, 180, true,
                        Comparator.comparing(Item::group),
                        (item, idx) -> TextWidget.bind(() -> item.get().group()).fonts(TestFonts.chain())),
                new TableColumn<Item>("score", "Score", 100, 60, 180, true,
                        Comparator.comparingInt(Item::score),
                        (item, idx) -> TextWidget.bind(() -> String.valueOf(item.get().score())).fonts(TestFonts.chain())));
        var table = new VirtualTableWidget<>(rows, Item::id, columns);
        try (var host = HeadlessTestPlatform.create(new Size(300, 200), 1f, Color.WHITE)) {
            host.mount(table);

            click(host, 40, 15, 0, 10_000_000L);
            host.commit();
            assertEquals(1, table.sortSpecs().size());
            assertEquals(new SortSpec("group", SortDirection.ASCENDING), table.sortSpec());

            click(host, 140, 15, KeyEvent.SHIFT, 200_000_000L);
            host.commit();
            assertEquals(2, table.sortSpecs().size());
            assertEquals(List.of("3", "2", "4", "1"), table.visualKeys());

            click(host, 140, 15, KeyEvent.SHIFT, 400_000_000L);
            host.commit();
            assertEquals(List.of("2", "3", "1", "4"), table.visualKeys());

            click(host, 140, 15, KeyEvent.SHIFT, 600_000_000L);
            host.commit();
            assertEquals(1, table.sortSpecs().size());

            table.sortBy(new SortSpec("score", SortDirection.DESCENDING));
            host.commit();
            assertEquals(List.of("2", "1", "3", "4"), table.visualKeys());
        }
    }

    /// Verifies inline editing with automatic OrderLock, Enter commit, Escape cancel, and Tab/Shift+Tab cycling.
    @Test void inlineEditingOrderLockCommitCancelAndTabNavigation() {
        var data = List.of(
                new Item("r1", "A", 10, "first"),
                new Item("r2", "B", 20, "second"));
        var rows = Signal.of(data);
        var committed = new HashMap<String, String>();
        var commits = new AtomicInteger();

        var editorCol = new TableColumn<Item>("note", "Note", 120, 80, 200, true,
                Comparator.comparing(Item::note),
                (item, idx) -> TextWidget.bind(() -> item.get().note()).fonts(TestFonts.chain()))
                .withEditor(ctx -> {
                    var draft = Signal.of(ctx.rowValue().note());
                    ctx.onCommit(() -> {
                        commits.incrementAndGet();
                        committed.put(ctx.rowKey().toString(), draft.peek());
                    });
                    return TextFieldWidget.controlled(draft, draft::set);
                });
        var idCol = new TableColumn<Item>("id", "ID", 80, 60, 140, true,
                Comparator.comparing(Item::id),
                (item, idx) -> TextWidget.bind(() -> item.get().id()).fonts(TestFonts.chain()));
        var groupCol = new TableColumn<Item>("group", "Group", 90, 60, 140, true, null,
                (item, idx) -> TextWidget.bind(() -> item.get().group()).fonts(TestFonts.chain()))
                .withEditor(ctx -> {
                    var draft = Signal.of(ctx.rowValue().group());
                    ctx.onCommit(() -> committed.put(ctx.rowKey() + ":g", draft.peek()));
                    return TextFieldWidget.controlled(draft, draft::set);
                });
        var table = new VirtualTableWidget<>(rows, Item::id, List.of(idCol, groupCol, editorCol))
                .sortBy(new SortSpec("note", SortDirection.ASCENDING));
        try (var host = HeadlessTestPlatform.create(new Size(360, 180), 1f, Color.WHITE)) {
            host.mount(table);

            click(host, 40, 48, 0, 10_000_000L);
            click(host, 40, 48, 0, 100_000_000L);
            host.commit();
            assertNull(table.editingCell());

            click(host, 220, 48, 0, 500_000_000L);
            click(host, 220, 48, 0, 600_000_000L);
            host.commit();
            assertEquals(new CellCoord("r1", "note"), table.editingCell());

            rows.set(List.of(new Item("r1", "A", 10, "zzz"), new Item("r2", "B", 20, "aaa")));
            host.commit();
            assertTrue(table.hasPendingReorder());
            assertEquals(List.of("r1", "r2"), table.visualKeys());

            host.pressKey(PhysicalKey.ESCAPE, 0, null);
            host.commit();
            assertNull(table.editingCell());
            assertEquals(0, commits.get());
            assertFalse(table.hasPendingReorder());
            assertEquals(List.of("r2", "r1"), table.visualKeys());

            table.selection().selectSingle("r1");
            host.pressKey(PhysicalKey.F2, 0, null);
            host.commit();
            assertEquals(new CellCoord("r1", "group"), table.editingCell());

            host.pressKey(PhysicalKey.TAB, 0, null);
            host.commit();
            assertEquals(new CellCoord("r1", "note"), table.editingCell());
            assertTrue(committed.containsKey("r1:g"));

            host.pressKey(PhysicalKey.TAB, KeyEvent.SHIFT, null);
            host.commit();
            assertEquals(new CellCoord("r1", "group"), table.editingCell());

            host.pressKey(PhysicalKey.ENTER, 0, null);
            host.commit();
            assertNull(table.editingCell());
        }
    }

    /// Scrolling an active inline editor out and back into view preserves it without reparenting errors,
    /// and releasing a double-click outside the table never deadlocks pending reorders.
    @Test void inlineEditingScrollOutBackAndDoubleClickReleaseOutside() {
        var data = new ArrayList<Item>();
        for (int i = 0; i < 30; i++) data.add(new Item("r" + i, "G" + i, i, "Note " + i));
        var rows = Signal.of(List.copyOf(data));
        var columns = List.of(
                new TableColumn<Item>("id", "ID", 100, 60, 160, true,
                        Comparator.comparingInt(Item::score),
                        (item, idx) -> TextWidget.bind(() -> item.get().id()).fonts(TestFonts.chain())),
                new TableColumn<Item>("note", "Note", 160, 80, 240, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().note()).fonts(TestFonts.chain()))
                        .withEditor(ctx -> TextFieldWidget.of(ctx.rowValue().note())));
        var table = new VirtualTableWidget<>(rows, Item::id, columns)
                .sortBy(new SortSpec("id", SortDirection.ASCENDING));
        try (var host = HeadlessTestPlatform.create(new Size(320, 160), 1f, Color.WHITE)) {
            host.mount(table);
            // The same screen coordinates on a recycled row must start a fresh sequence.
            table.scrollTo(0, 300);
            host.commit();
            click(host, 180, 48, 0, 1_000_000L);
            table.scrollTo(0, 0);
            host.commit();
            // Double-click cell ("r0", "note") with DOWN only on the second press (simulating release outside).
            click(host, 180, 48, 0, 10_000_000L);
            assertNull(table.editingCell());
            pointer(host, PointerAction.DOWN, 180, 48, 0, 100_000_000L);
            host.commit();
            assertEquals(new CellCoord("r0", "note"), table.editingCell());

            // Scroll the edited row out of view and back into view.
            table.scrollTo(0, 600);
            host.commit();
            table.scrollTo(0, 0);
            host.commit();
            assertEquals(new CellCoord("r0", "note"), table.editingCell());

            // Update sort keys while editing, then cancel edit; reorder must proceed (no stuck press lock).
            var reordered = new ArrayList<>(data);
            reordered.set(0, new Item("r0", "G0", 999, "Note 0"));
            rows.set(List.copyOf(reordered));
            host.commit();
            assertTrue(table.hasPendingReorder());
            table.cancelEdit();
            host.commit();
            assertFalse(table.hasPendingReorder());
            assertEquals("r1", table.visualKeys().getFirst());
        }
    }

    /// Verifies dual-axis interactive overlay scrollbars, paging, NEVER policy, and theme/unmount safety.
    @Test void dualAxisScrollBarsAndThemeUnmountSafety() {
        var data = new ArrayList<Item>();
        for (int i = 0; i < 40; i++) data.add(new Item("r" + i, "G" + i, i, "Note " + i));
        var rows = Signal.of(List.copyOf(data));
        var columns = List.of(
                new TableColumn<Item>("id", "ID", 140, 80, 220, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().id()).fonts(TestFonts.chain())),
                new TableColumn<Item>("group", "Group", 160, 80, 220, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().group()).fonts(TestFonts.chain())),
                new TableColumn<Item>("note", "Note", 180, 80, 260, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().note()).fonts(TestFonts.chain()))
                        .withEditor(ctx -> TextFieldWidget.of(ctx.rowValue().note())));

        for (Theme theme : new Theme[]{Themes.light(), Themes.dark(), Themes.highContrast()}) {
            var table = new VirtualTableWidget<>(rows, Item::id, columns);
            try (var host = HeadlessTestPlatform.create(new Size(300, 160), 1f, Color.WHITE)) {
                host.mount(new EnvironmentProvider(
                        Environment.empty().with(Theme.KEY, theme), table));

                click(host, 296, 130, 0, 10_000_000L);
                host.commit();
                assertTrue(table.scrollY() > 0d);

                table.selection().clear();
                click(host, 260, 156, 0, 200_000_000L);
                host.commit();
                assertTrue(table.scrollX() > 0d);
                assertTrue(table.selection().selectedKeys().peek().isEmpty());

                table.scrollBarPolicy(ScrollBarPolicy.NEVER);
                host.commit();
                assertNotNull(host.runtime().lastScene());

                table.startEditing("r0", "note");
                host.commit();
                assertNotNull(table.editingCell());
            }
        }
    }

    /// Disabling an enclosing ancestor prevents inline editing and keyboard/pointer interaction on VirtualTableWidget.
    @Test void ancestorDisabledBlocksEditing() {
        var rows = Signal.of(List.of(new Item("r0", "G0", 1, "Note")));
        var columns = List.of(
                new TableColumn<Item>("id", "ID", 120, 80, 200, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().id()).fonts(TestFonts.chain())),
                new TableColumn<Item>("note", "Note", 180, 80, 260, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().note()).fonts(TestFonts.chain()))
                        .withEditor(ctx -> TextFieldWidget.of(ctx.rowValue().note())));
        var table = new VirtualTableWidget<>(rows, Item::id, columns);
        var wrapper = org.glavo.oruto.core.widgets.BoxWidget.create().child(table);
        wrapper.disabled(true);
        try (var host = HeadlessTestPlatform.create(new Size(320, 160), 1f, Color.WHITE)) {
            host.mount(wrapper);
            assertFalse(table.startEditing("r0", "note"));
            assertNull(table.editingCell());
        }
    }
}
