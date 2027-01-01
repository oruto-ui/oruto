package org.glavo.oruto.widgets.collection.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.scroll.*;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.widgets.collection.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;

import static org.glavo.oruto.core.input.PointerAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// Gesture ownership and same-frame geometry across virtualized collection viewports.
@NotNullByDefault
final class VirtualCollectionScrollTest {
    /// Duration of controller-driven test motion.
    private static final Duration SEEK = Duration.ofMillis(200);

    /// Mounts a four-row table viewport on a deterministic frame clock.
    private static UIRuntime mount(Widget root, boolean reduced) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(300, 160), 1, Color.WHITE);
        ui.mount(root, Environment.empty().with(Environment.REDUCED_MOTION, reduced));
        ui.commitFrame(0);
        return ui;
    }

    /// Publishes a primary pointer sample and the resulting logical frame.
    private static void send(UIRuntime ui, PointerKind kind, PointerAction action, float x, float y, long ms) {
        long time = ms * 1_000_000;
        int buttons = action == UP || action == CANCEL ? 0 : 1;
        ui.inputDispatcher().dispatch(new PointerEvent(1, kind, StylusTool.NONE, action, x, y, 1,
                0, 0, false, 1, buttons, 0, time, ui.surfaceGeneration(), ui.commitVersion()));
        ui.commitFrame(time);
    }

    /// Sends one direct contact sample.
    private static void touch(UIRuntime ui, PointerAction action, float x, float y, long ms) {
        send(ui, PointerKind.TOUCH, action, x, y, ms);
    }

    /// Routes a single wheel event through the body and all enclosing viewports.
    private static void wheel(UIRuntime ui, float dx, float dy) {
        ui.inputDispatcher().dispatch(new PointerEvent(2, PointerKind.MOUSE, StylusTool.NONE, SCROLL,
                90, 80, 0, dx, dy, false, 0, 0, 0, 1, ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// A long, immutable document in source order.
    private static @Unmodifiable List<Integer> items() {
        return IntStream.range(0, 300).boxed().toList();
    }

    /// Six columns with a 40 dp pitch.
    private static VirtualGridWidget<Integer> grid() {
        return new VirtualGridWidget<>(Signal.of(items()), i -> i, (item, index) -> BoxWidget.create(),
                50, 40, 0, 0, 6, 0, 48, new SelectionModel<>(SelectionMode.MULTIPLE));
    }

    /// Expandable roots with one leaf each.
    @NotNullByDefault
    private static final class Branches implements TreeDataSource<Integer> {
        /// Source roots.
        @Override public @Unmodifiable List<Integer> roots() { return items(); }

        /// Both roots and leaves have distinct identities.
        @Override public Object keyOf(Integer item) { return item; }

        /// Negative keys identify leaves.
        @Override public boolean hasChildren(Integer item) { return item >= 0; }

        /// Each leaf has a stable negative key.
        @Override public @Unmodifiable List<Integer> childrenOf(Integer item) { return List.of(-item - 1); }
    }

    /// Pinned edges occupy 50 dp and each center column occupies 100 dp.
    private static TableColumn<Integer> column(String name, ColumnPin pin) {
        return new TableColumn<Integer>(name, name, pin == ColumnPin.NONE ? 100 : 50, 30, 200,
                true, Integer::compare, (item, index) -> BoxWidget.create()).withPin(pin);
    }

    /// The first scrollable column supplies an editor without its own pointer capture.
    private static VirtualTableWidget<Integer> table() {
        return new VirtualTableWidget<>(Signal.of(items()), i -> i, List.of(
                column("L", ColumnPin.LEFT), column("A", ColumnPin.NONE).withEditor(ctx ->
                        BoxWidget.create().size(90, 28).hitTestPolicy(HitTestPolicy.OPAQUE)),
                column("B", ColumnPin.NONE), column("C", ColumnPin.NONE), column("D", ColumnPin.NONE),
                column("E", ColumnPin.NONE), column("R", ColumnPin.RIGHT)));
    }

    /// Wraps a fixed inner viewport in a document that can consume both axes.
    private static ScrollViewWidget outer(Widget inner) {
        return ScrollViewWidget.of(ColumnWidget.create().children(BoxWidget.create().size(300, 160).child(inner),
                BoxWidget.create().size(600, 400)));
    }

    /// Reads the placement used by this frame's hit tests.
    private static Rect bounds(UIRuntime ui, Widget widget) {
        var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
        return Objects.requireNonNull(frame.entry(widget, null)).worldBounds();
    }

    /// Returns the first visible center header in paint order.
    private static Widget header(VirtualTableWidget<Integer> table) {
        return table.children().stream().filter(w -> w.semanticRole() == SemanticRole.COLUMN_HEADER)
                .findFirst().orElseThrow();
    }

    /// Checks retained center cells, header alignment and pinned edges against absolute offsets.
    private static void checkGeometry(UIRuntime ui, VirtualTableWidget<Integer> table) {
        var row = table.children().getFirst();
        var cells = row.children();
        var center = bounds(ui, cells.getFirst());
        var head = bounds(ui, header(table));
        double expectedX = 50 + 100 * Math.floor(table.scrollX() / 100) - table.scrollX() - table.overscrollX();
        double expectedY = 32 + 32 * Math.floor(table.scrollY() / 32) - table.scrollY() - table.overscrollY();
        assertEquals(expectedX, Objects.requireNonNull(cells.getFirst().layoutGeometry()).logicalBounds().x(), 0.001);
        assertEquals(expectedY, Objects.requireNonNull(row.layoutGeometry()).logicalBounds().y(), 0.001);
        assertEquals(expectedX, Objects.requireNonNull(header(table).layoutGeometry()).logicalBounds().x(), 0.001);
        // Hit testing uses pixel-snapped coordinates at unit scale.
        assertEquals(Math.round(expectedX), center.x());
        assertEquals(Math.round(expectedY), center.y());
        assertEquals(center.x(), head.x());
        assertEquals(0, head.y());
        assertEquals(0, bounds(ui, cells.get(cells.size() - 2)).x());
        assertEquals(250, bounds(ui, cells.getLast()).x());
        assertEquals(0, table.scrollTranslationX());
        assertEquals(0, table.scrollTranslationY());
    }

    /// A grid or tree consumes five units and optionally forwards the remaining twenty-five.
    @Test void nestedWheel() {
        for (boolean chain : new boolean[]{false, true}) {
            Widget @Unmodifiable [] roots = {grid().scrollChaining(chain), new VirtualTreeWidget<>(new Branches()).scrollChaining(chain)};
            for (var root : roots) {
                var outer = outer(root);
                try (var ui = mount(outer, false)) {
                    var axis = Objects.requireNonNull(((ScrollableViewport) root).verticalScrollPosition());
                    axis.jumpTo(axis.maxScrollExtent() - 5);
                    ui.commitFrame(1);
                    wheel(ui, 0, 30);
                    assertEquals(axis.maxScrollExtent(), axis.offset());
                    assertEquals(chain ? 25 : 0, outer.scrollY());
                }
            }
        }
    }

    /// Both wheel and touch pass the exact diagonal remainder to a two-axis ancestor.
    @Test void diagonalRemainders() {
        for (boolean drag : new boolean[]{false, true}) {
            var table = table().physics(ScrollPhysics.bouncing());
            var outer = outer(table);
            try (var ui = mount(outer, false)) {
                double maxX = table.horizontalScrollPosition().maxScrollExtent();
                double maxY = table.verticalScrollPosition().maxScrollExtent();
                table.scrollTo(maxX - 10, maxY - 5);
                ui.commitFrame(1);
                if (drag) {
                    touch(ui, DOWN, 120, 110, 1);
                    touch(ui, MOVE, 95, 80, 21);
                } else wheel(ui, 25, 30);
                assertEquals(maxX, table.scrollX());
                assertEquals(maxY, table.scrollY());
                assertEquals(0, table.overscrollX());
                assertEquals(0, table.overscrollY());
                assertEquals(15, outer.scrollX());
                assertEquals(25, outer.scrollY());
                if (drag) touch(ui, UP, 95, 80, 24);
            }
        }
    }

    /// A vertical-only grid forwards horizontal touch travel and the unused part of vertical travel.
    @Test void orthogonalRemainder() {
        var grid = grid();
        var outer = outer(grid);
        try (var ui = mount(outer, false)) {
            grid.scrollTo(grid.verticalScrollPosition().maxScrollExtent() - 5);
            ui.commitFrame(1);
            touch(ui, DOWN, 90, 100, 1);
            touch(ui, MOVE, 78, 70, 21);
            assertEquals(12, outer.scrollX());
            assertEquals(25, outer.scrollY());
            assertEquals(grid.verticalScrollPosition().maxScrollExtent(), grid.scrollY());
            touch(ui, UP, 78, 70, 25);
        }
    }

    /// The outer grid must not replace a nested table's capture during bubbling.
    @Test void tableInGrid() {
        var table = table();
        var grid = new VirtualGridWidget<>(Signal.of(items()), i -> i, (item, index) -> index.peek() == 0
                ? table : BoxWidget.create(), 300, 160, 0, 0, 1, 0, 8, new SelectionModel<>(SelectionMode.SINGLE));
        try (var ui = mount(grid, false)) {
            touch(ui, DOWN, 100, 100, 1);
            assertSame(table, Objects.requireNonNull(ui.inputDispatcher().capturedTarget(1)).widget());
            touch(ui, MOVE, 100, 70, 21);
            touch(ui, UP, 100, 70, 25);
            table.sortBy(new SortSpec("A", SortDirection.DESCENDING));
            ui.commitFrame(620_000_000);
            assertFalse(table.hasPendingReorder());
            assertEquals(299, table.visualKeys().getFirst());
            assertTrue(grid.selection().selectedKeys().peek().isEmpty());
        }
    }

    /// A list can receive the exact remainder from a realized grid without replacing its live row.
    @Test void gridInList() {
        var grid = grid();
        var list = VirtualListWidget.of(Signal.of(items()), i -> i, (item, index) -> index.peek() == 0
                ? BoxWidget.create().size(300, 160).child(grid) : BoxWidget.create().size(300, 160), 160);
        try (var ui = mount(list, false)) {
            grid.scrollTo(grid.verticalScrollPosition().maxScrollExtent() - 5);
            ui.commitFrame(1);
            touch(ui, DOWN, 80, 100, 1);
            touch(ui, MOVE, 80, 70, 21);
            assertEquals(25, list.scrollOffset());
            assertTrue(grid.selection().selectedKeys().peek().isEmpty());
            touch(ui, UP, 80, 70, 25);
        }
    }

    /// Slight jitter selects on release, whereas a scroll preserves the prior selection.
    @Test void gridTouch() {
        var grid = grid();
        try (var ui = mount(grid, false)) {
            touch(ui, DOWN, 75, 20, 1);
            assertTrue(grid.selection().selectedKeys().peek().isEmpty());
            touch(ui, MOVE, 75, 23, 5);
            touch(ui, UP, 75, 23, 10);
            assertEquals(Set.of(1), grid.selection().selectedKeys().peek());
            touch(ui, DOWN, 75, 100, 20);
            touch(ui, MOVE, 75, 60, 40);
            assertEquals(40, grid.scrollY());
            touch(ui, UP, 75, 60, 41);
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(180_000_000);
            assertTrue(grid.scrollY() > 40);
            ui.commitFrame(620_000_000);
            assertEquals(0, ui.activeTickers());
            assertEquals(Set.of(1), grid.selection().selectedKeys().peek());
        }
    }

    /// The first large desktop move belongs to marquee selection even with pointer scrolling enabled.
    @Test void gridMarquee() {
        var grid = grid().pointerDragEnabled(true);
        try (var ui = mount(grid, false)) {
            send(ui, PointerKind.MOUSE, DOWN, 10, 10, 1);
            send(ui, PointerKind.MOUSE, MOVE, 90, 70, 21);
            assertEquals(Set.of(0, 1, 6, 7), grid.selection().selectedKeys().peek());
            wheel(ui, 0, 40);
            assertEquals(40, grid.scrollY());
            assertEquals(Set.of(0, 1, 6, 7, 12, 13), grid.selection().selectedKeys().peek());
            send(ui, PointerKind.MOUSE, UP, 90, 70, 31);
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Snapped wheel motion keeps an active marquee in document coordinates across ticker frames.
    @Test void animatedMarquee() {
        var grid = grid().pointerDragEnabled(true);
        grid.snapPolicy(grid.rowSnapPolicy());
        try (var ui = mount(grid, false)) {
            send(ui, PointerKind.MOUSE, DOWN, 10, 10, 1);
            send(ui, PointerKind.MOUSE, MOVE, 90, 70, 21);
            wheel(ui, 0, 1);
            assertEquals(1, ui.activeTickers());
            // First tick anchors the animation clock lazily; subsequent ticks advance and settle.
            ui.commitFrame(21_000_000);
            ui.commitFrame(200_000_000);
            assertTrue(grid.selection().isSelected(13));
            ui.commitFrame(620_000_000);
            assertEquals(40, grid.scrollY());
            assertEquals(0, ui.activeTickers());
            ui.unmount();
            ui.commitFrame(640_000_000);
            assertNull(ui.inputDispatcher().capturedTarget(1));
        }
    }

    /// Grid stretch and return keep the logical window and avoid layout entirely.
    @Test void gridBounce() {
        var grid = grid().physics(ScrollPhysics.bouncing());
        try (var ui = mount(grid, false)) {
            touch(ui, DOWN, 40, 40, 1);
            touch(ui, MOVE, 40, 80, 21);
            assertTrue(grid.overscrollY() < 0 && grid.overscrollY() > -40);
            assertEquals(grid.overscrollY(), grid.scrollTranslationY());
            assertEquals(0, grid.scrollY());
            assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
            touch(ui, UP, 40, 80, 25);
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(110_000_000);
            assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
            ui.commitFrame(600_000_000);
            assertEquals(0, grid.overscrollY());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Row snapping, controller seeks and one-stop limits use the same pitch.
    @Test void gridStops() {
        for (boolean reduced : new boolean[]{false, true}) {
            var controller = new ScrollController();
            var grid = grid().controller(controller);
            grid.snapPolicy(grid.rowSnapPolicy()).scrollOne(true);
            try (var ui = mount(grid, reduced)) {
                controller.animateTo(102, SEEK);
                assertEquals(reduced ? 0 : 1, ui.activeTickers());
                if (!reduced) ui.commitFrame(0);
                ui.commitFrame(200_000_000);
                assertEquals(102, grid.scrollY());
                grid.snapToNearest();
                if (!reduced) ui.commitFrame(200_000_000);
                ui.commitFrame(800_000_000);
                assertEquals(120, grid.scrollY());
                wheel(ui, 0, 200);
                if (!reduced) ui.commitFrame(800_000_000);
                ui.commitFrame(1_400_000_000);
                assertEquals(160, grid.scrollY());
                assertEquals(0, ui.activeTickers());
            }
        }
    }

    /// Only a completed tap on a disclosure affordance toggles the tree.
    @Test void disclosure() {
        var tree = new VirtualTreeWidget<>(new Branches());
        try (var ui = mount(tree, false)) {
            touch(ui, DOWN, 10, 15, 1);
            assertTrue(tree.expandedKeys().peek().isEmpty());
            touch(ui, UP, 10, 15, 5);
            assertEquals(Set.of(0), tree.expandedKeys().peek());
            assertEquals(Set.of(0), tree.selection().selectedKeys().peek());
            touch(ui, DOWN, 10, 80, 10);
            touch(ui, MOVE, 10, 40, 30);
            assertEquals(40, tree.scrollY());
            touch(ui, UP, 10, 40, 32);
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(620_000_000);
            assertTrue(tree.scrollY() > 40);
            assertEquals(Set.of(0), tree.expandedKeys().peek());
            assertEquals(Set.of(0), tree.selection().selectedKeys().peek());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// A tree at its trailing boundary yields the full contact and velocity.
    @Test void treeHandoff() {
        var tree = new VirtualTreeWidget<>(new Branches()).scrollChaining(true);
        var outer = outer(tree);
        try (var ui = mount(outer, false)) {
            tree.scrollTo(tree.verticalScrollPosition().maxScrollExtent());
            ui.commitFrame(1);
            touch(ui, DOWN, 10, 110, 1);
            touch(ui, MOVE, 10, 70, 21);
            assertSame(outer, Objects.requireNonNull(ui.inputDispatcher().capturedTarget(1)).widget());
            assertEquals(40, outer.scrollY());
            touch(ui, UP, 10, 70, 23);
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(620_000_000);
            assertTrue(outer.scrollY() > 40);
            assertTrue(tree.expandedKeys().peek().isEmpty());
            assertTrue(tree.selection().selectedKeys().peek().isEmpty());
        }
    }

    /// A scroll cancels the deferred tap and immediately releases the frozen sort order.
    @Test void tableOrderLock() {
        var table = table();
        try (var ui = mount(table, false)) {
            touch(ui, DOWN, 100, 110, 1);
            table.sortBy(new SortSpec("A", SortDirection.DESCENDING));
            ui.commitFrame(2_000_000);
            assertTrue(table.hasPendingReorder());
            touch(ui, MOVE, 100, 70, 21);
            assertEquals(40, table.scrollY());
            assertFalse(table.hasPendingReorder());
            assertEquals(299, table.visualKeys().getFirst());
            touch(ui, UP, 100, 70, 25);
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(180_000_000);
            assertTrue(table.scrollY() > 40);
            checkGeometry(ui, table);
            ui.commitFrame(620_000_000);
            assertTrue(table.selection().selectedKeys().peek().isEmpty());
            assertNull(table.editingCell());
            assertEquals(0, ui.activeTickers());
            checkGeometry(ui, table);
        }
    }

    /// A horizontal fling repositions retained row slots on each sampled frame.
    @Test void horizontalCoast() {
        var table = table();
        try (var ui = mount(table, false)) {
            var row = table.children().getFirst();
            touch(ui, DOWN, 150, 90, 1);
            touch(ui, MOVE, 120, 90, 51);
            assertEquals(30, table.scrollX());
            touch(ui, UP, 120, 90, 53);
            assertEquals(1, ui.activeTickers());
            double previous = table.scrollX();
            for (int ms : new int[]{80, 110, 190, 270, 620}) {
                ui.commitFrame(ms * 1_000_000L);
                assertSame(row, table.children().getFirst());
                assertTrue(table.scrollX() > previous);
                previous = table.scrollX();
                checkGeometry(ui, table);
            }
            assertEquals(0, ui.activeTickers());
            assertEquals(0, ui.pendingDirtyMask());
        }
    }

    /// A double tap edits a cell. Gestures originating inside the editor stay there.
    @Test void tableEditing() {
        var table = table();
        try (var ui = mount(table, false)) {
            touch(ui, DOWN, 100, 48, 1);
            assertTrue(table.selection().selectedKeys().peek().isEmpty());
            touch(ui, UP, 100, 48, 21);
            assertEquals(Set.of(0), table.selection().selectedKeys().peek());
            assertNull(table.editingCell());
            touch(ui, DOWN, 100, 48, 70);
            assertNull(table.editingCell());
            touch(ui, UP, 100, 48, 85);
            assertEquals(new CellCoord(0, "A"), table.editingCell());
            touch(ui, DOWN, 100, 48, 90);
            touch(ui, MOVE, 60, 48, 110);
            touch(ui, UP, 60, 48, 115);
            assertEquals(new CellCoord(0, "A"), table.editingCell());
            assertEquals(0, table.scrollX());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Both thumbs drag in the track direction without producing ballistic travel.
    @Test void tableScrollbars() {
        for (boolean vertical : new boolean[]{false, true}) {
            var table = table();
            try (var ui = mount(table, false)) {
                float x = vertical ? 296 : 65;
                float y = vertical ? 42 : 156;
                touch(ui, DOWN, x, y, 1);
                touch(ui, MOVE, vertical ? x : x + 40, vertical ? y + 40 : y, 21);
                assertTrue(vertical ? table.scrollY() > 0 : table.scrollX() > 0);
                touch(ui, UP, vertical ? x : x + 40, vertical ? y + 40 : y, 30);
                assertEquals(0, ui.activeTickers());
                assertNull(ui.inputDispatcher().capturedTarget(1));
                assertTrue(table.selection().selectedKeys().peek().isEmpty());
            }
        }
    }

    /// Resizing, reordering and sorting headers take precedence over pointer scrolling.
    @Test void headerProtection() {
        for (var kind : List.of(PointerKind.TOUCH, PointerKind.MOUSE)) {
            var table = table().pointerDragEnabled(true);
            try (var ui = mount(table, false)) {
                send(ui, kind, DOWN, 148, 16, 1);
                send(ui, kind, MOVE, 168, 16, 21);
                send(ui, kind, UP, 168, 16, 31);
                assertEquals(120, table.columnWidth("A"));
                send(ui, kind, DOWN, 95, 16, 41);
                send(ui, kind, MOVE, 205, 16, 61);
                send(ui, kind, UP, 205, 16, 71);
                assertEquals(List.of("L", "B", "A", "C", "D", "E", "R"), table.columnOrder());
                send(ui, kind, DOWN, 95, 16, 81);
                send(ui, kind, UP, 95, 16, 91);
                assertEquals(new SortSpec("B", SortDirection.ASCENDING), table.sortSpec());
                assertEquals(0, table.scrollX());
                assertEquals(0, ui.activeTickers());
            }
        }
    }

    /// The fixed header and both pinned zones stay anchored throughout two-axis bounce.
    @Test void pinnedBounce() {
        for (boolean reduced : new boolean[]{false, true}) {
            var table = table().physics(ScrollPhysics.bouncing());
            try (var ui = mount(table, reduced)) {
                touch(ui, DOWN, 80, 60, 1);
                touch(ui, MOVE, 120, 100, 21);
                assertTrue(table.overscrollX() < 0 && table.overscrollY() < 0);
                checkGeometry(ui, table);
                touch(ui, UP, 120, 100, 22);
                assertEquals(reduced ? 0 : 1, ui.activeTickers());
                ui.commitFrame(120_000_000);
                checkGeometry(ui, table);
                ui.commitFrame(620_000_000);
                assertEquals(0, table.overscrollX());
                assertEquals(0, table.overscrollY());
                assertEquals(0, ui.activeTickers());
                checkGeometry(ui, table);
            }
        }
    }

    /// Retiring a table during direct manipulation clears capture without mutating a retired mount.
    @Test void unmountDuringPress() {
        for (int x : new int[]{100, 148, 296}) {
            var table = table();
            try (var ui = mount(table, false)) {
                touch(ui, DOWN, x, x == 148 ? 16 : 44, 1);
                assertSame(table, Objects.requireNonNull(ui.inputDispatcher().capturedTarget(1)).widget());
                ui.unmount();
                ui.commitFrame(2_000_000);
                assertNull(ui.inputDispatcher().capturedTarget(1));
                assertEquals(0, ui.activeTickers());
            }
        }
    }

    /// A disabled release must not strand a pending tap or keep the visual order frozen.
    @Test void disabledRelease() {
        var grid = grid();
        try (var ui = mount(grid, false)) {
            touch(ui, DOWN, 75, 20, 1);
            grid.disabled(true);
            touch(ui, UP, 75, 20, 5);
            assertTrue(grid.selection().selectedKeys().peek().isEmpty());
            grid.disabled(false);
            ui.commitFrame(6_000_000);
            touch(ui, DOWN, 125, 20, 10);
            touch(ui, UP, 125, 20, 20);
            assertEquals(Set.of(2), grid.selection().selectedKeys().peek());
        }
        var table = table();
        try (var ui = mount(table, false)) {
            send(ui, PointerKind.MOUSE, DOWN, 100, 110, 1);
            table.disabled(true);
            send(ui, PointerKind.MOUSE, UP, 100, 110, 5);
            table.disabled(false);
            table.sortBy(new SortSpec("A", SortDirection.DESCENDING));
            ui.commitFrame(6_000_000);
            assertFalse(table.hasPendingReorder());
            assertEquals(299, table.visualKeys().getFirst());
        }
    }

    /// Window shutdown can retire captured chrome during structural reconciliation.
    @Test void closeWhileCaptured() {
        for (int x : new int[]{148, 296}) {
            try (var ui = mount(table(), false)) {
                touch(ui, DOWN, x, x == 148 ? 16 : 44, 1);
            }
        }
        try (var ui = mount(grid(), false)) {
            send(ui, PointerKind.MOUSE, DOWN, 10, 10, 1);
            send(ui, PointerKind.MOUSE, MOVE, 90, 70, 21);
        }
    }

    /// Both controllers publish geometry in the current frame and respect interruptions.
    @Test void tableControllers() {
        var x = new ScrollController();
        var y = new ScrollController();
        var table = table().horizontalController(x).verticalController(y);
        try (var ui = mount(table, false)) {
            x.animateTo(80, SEEK);
            ui.commitFrame(0);
            ui.commitFrame(100_000_000);
            assertEquals(70, x.offset());
            checkGeometry(ui, table);
            ui.commitFrame(200_000_000);
            assertEquals(80, x.offset());
            y.animateTo(160, SEEK);
            ui.commitFrame(200_000_000);
            ui.commitFrame(300_000_000);
            assertEquals(140, y.offset());
            checkGeometry(ui, table);
            touch(ui, DOWN, 110, 60, 310);
            assertEquals(0, ui.activeTickers());
            touch(ui, CANCEL, 110, 60, 320);
            table.animateTo(200, 300, SEEK);
            ui.commitFrame(350_000_000);
            checkGeometry(ui, table);
            table.scrollTo(0, 0);
            assertEquals(0, ui.activeTickers());
            table.animateTo(200, 300, SEEK);
            ui.unmount();
            ui.commitFrame(420_000_000);
            assertEquals(0, ui.activeTickers());
            assertFalse(x.isAttached());
            assertFalse(y.isAttached());
        }
    }

    /// Mouse selection remains immediate even when pointer scrolling is explicitly enabled.
    @Test void mouseBodyPress() {
        var table = table().pointerDragEnabled(true);
        try (var ui = mount(table, false)) {
            send(ui, PointerKind.MOUSE, DOWN, 100, 110, 1);
            assertEquals(Set.of(2), table.selection().selectedKeys().peek());
            send(ui, PointerKind.MOUSE, MOVE, 100, 70, 21);
            assertEquals(40, table.scrollY());
            send(ui, PointerKind.MOUSE, UP, 100, 70, 25);
            table.sortBy(new SortSpec("A", SortDirection.DESCENDING));
            ui.commitFrame(620_000_000);
            assertFalse(table.hasPendingReorder());
            assertEquals(299, table.visualKeys().getFirst());
        }
    }
}
