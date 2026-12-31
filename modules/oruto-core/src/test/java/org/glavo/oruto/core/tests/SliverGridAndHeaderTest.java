package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.scroll.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.glavo.oruto.core.input.PointerAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// Grid virtualization, grouped header geometry and independent visual and document order.
@NotNullByDefault
final class SliverGridAndHeaderTest {
    /// Publishes the first layout without hiding any continuation.
    private static UIRuntime mount(Widget root, int width, int height) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(width, height), 1, Color.WHITE);
        ui.mount(root, Environment.empty().with(Environment.REDUCED_MOTION, true));
        ui.commitFrame(0);
        return ui;
    }

    /// Dispatches one contact and commits any resulting frame.
    private static void touch(UIRuntime ui, PointerAction action, float x, float y, long ms) {
        long time = ms * 1_000_000;
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.TOUCH, action, x, y, time,
                ui.surfaceGeneration(), ui.commitVersion()));
        ui.commitFrame(time);
    }

    /// Allows budget and measurement continuations to finish without polling at rest.
    private static void settle(UIRuntime ui) {
        for (int i = 0; i < 20 && ui.hasPendingWork(); i++) ui.commitFrame(ui.commitVersion() + 1);
        assertFalse(ui.hasPendingWork());
        assertEquals(0, ui.activeTickers());
    }

    /// Immutable document snapshot with unique integer keys.
    private static @Unmodifiable List<Integer> keys(int count) {
        return IntStream.range(0, count).boxed().toList();
    }

    /// Uniform section with square slots usable in either orientation.
    private static SliverList<Integer> rows(int count, float extent) {
        return SliverList.of(Signal.of(keys(count)), i -> i, (item, index) -> BoxWidget.create().size(extent, extent), extent);
    }

    /// Reads the final world position including scene translation.
    private static Rect bounds(UIRuntime ui, Widget widget) {
        var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
        return Objects.requireNonNull(frame.entry(widget, null)).worldBounds();
    }

    /// Commits a logical offset and any newly exposed slots.
    private static void seek(UIRuntime ui, SliverViewportWidget view, double offset) {
        view.scrollTo(offset);
        settle(ui);
    }

    /// Sends a complete tap at a single world coordinate.
    private static void tap(UIRuntime ui, float x, float y, long ms) {
        touch(ui, DOWN, x, y, ms);
        touch(ui, UP, x, y, ms + 1);
    }

    /// Simple fixed-track grid.
    private static SliverGrid<Integer> grid(int count, int columns, float extent) {
        return SliverGrid.count(Signal.of(keys(count)), i -> i, (item, index) -> BoxWidget.create(), columns, extent);
    }

    /// Exact pitches, gap boundaries, partial rows and directional edge stops.
    @Test void gridMath() {
        var grid = FixedGridLayout.fixedCellSize(30, 20, 5, 4, 0).resolve(100);
        assertEquals(3, grid.columns());
        assertEquals(2, FixedGridLayout.fixedCellSize(30, 20, 5, 4, 0).resolve(99).columns());
        assertEquals(35, grid.crossStride());
        assertEquals(24, grid.mainPitch());
        assertEquals(3, grid.rowCount(7));
        assertEquals(68, grid.totalMainExtent(7));
        assertEquals(0, grid.totalMainExtent(0));
        assertEquals(1, grid.firstRow(20));
        assertEquals(1, grid.endRow(24, 7));
        assertEquals(48, grid.mainOrigin(6));
        assertEquals(70, grid.crossOrigin(5));
        assertEquals(34, grid.findSnapStop(23, 0, 0, 50, 31, 10, 200));
        assertEquals(58, grid.findSnapStop(24, 1, 0, 50, 31, 10, 200));
        assertEquals(10, grid.findSnapStop(24, -1, 0, 50, 31, 10, 200));
        assertEquals(18, grid.findSnapStop(-10, 1, 1, 60, 31, 10, 200));
        assertEquals(178, grid.findSnapStop(190, -1, 0, 50, 31, 10, 200));
        var ratio = FixedGridLayout.fixedCountWithAspectRatio(2, 2, 0, 0);
        assertEquals(25, ratio.resolve(100).cellMainExtent());
        assertEquals(100, ratio.resolve(100, ScrollAxis.HORIZONTAL).cellMainExtent());
        assertThrows(IllegalArgumentException.class, () -> FixedGridLayout.fixedCount(0, 40, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> FixedGridLayout.maxCrossAxisExtent(0, 40, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> FixedGridLayout.fixedCellSize(10, 10, -1, 0, 1));
    }

    /// Cells inside a half-open cache window are realized in row-major order under a shared budget.
    @Test void spacedGrid() {
        var source = Signal.of(keys(10_000));
        var list = SliverGrid.of(source, i -> i, (item, index) -> BoxWidget.create(),
                FixedGridLayout.fixedCount(4, 30, 5, 4));
        var view = SliverViewportWidget.create().overscanExtent(0).maxRealizationsPerCommit(5).add(list);
        try (var ui = mount(view, 212, 100)) {
            assertEquals(5, view.children().size());
            settle(ui);
            assertEquals(12, view.children().size());
            assertEquals(87_495, view.contentExtent());
            assertEquals(new Rect(108, 35, 50, 30), bounds(ui, Objects.requireNonNull(list.realizedItem(6))));
            assertNull(list.realizedItem(12));
            seek(ui, view, 30);
            assertNull(list.realizedItem(3));
            assertEquals(12, view.children().size());
            var retained = Objects.requireNonNull(list.realizedItem(6));
            source.set(IntStream.range(-4, 10_000).boxed().toList());
            settle(ui);
            assertSame(retained, list.realizedItem(10));
            assertSame(retained, view.children().get(2));
            assertEquals(65, view.scrollOffset());
            assertEquals(5, bounds(ui, retained).y());
            seek(ui, view, 54_000);
            assertTrue(view.children().size() <= 16);
            assertFalse(retained.isMounted());
        }
    }

    /// Reflow captures a key in the old grid before computing the new column count.
    @Test void adaptiveColumns() {
        var list = SliverGrid.extent(Signal.of(keys(100)), i -> i, (item, index) -> BoxWidget.create(), 60, 30).key("grid");
        var view = SliverViewportWidget.create().add(list).overscanExtent(0).scrollToKey("grid", 24, 7);
        try (var ui = mount(view, 240, 90)) {
            assertEquals(4, list.columnCount());
            assertEquals(750, view.contentExtent());
            assertEquals(187, view.scrollOffset());
            var cell = Objects.requireNonNull(list.realizedItem(24));
            ui.configureViewport(new Size(170, 90), 1, Color.WHITE);
            settle(ui);
            assertEquals(3, list.columnCount());
            assertEquals(1020, view.contentExtent());
            assertEquals(247, view.scrollOffset());
            assertSame(cell, list.realizedItem(24));
            assertEquals(-7, bounds(ui, cell).y());
            assertEquals(new SliverAnchor("grid", 24, 7), view.anchor());
        }
    }

    /// A grid shares its parent document and absolute stop coordinates with ordinary sections.
    @Test void mixedDocument() {
        var grid = grid(400, 4, 40).key("photos").snapAlign(ScrollSnapAlign.START);
        var view = SliverViewportWidget.create().add(BoxWidget.create().height(30)).add(rows(4, 20))
                .add(BoxWidget.create().height(50)).add(grid).add(BoxWidget.create().height(20)).overscanExtent(0);
        try (var ui = mount(view, 200, 100)) {
            settle(ui);
            assertEquals(4180, view.contentExtent());
            assertNull(grid.realizedItem(0));
            seek(ui, view, 130);
            assertEquals(new Rect(150, 30, 50, 40), bounds(ui, Objects.requireNonNull(grid.realizedItem(3))));
            view.scrollToKey("photos", 21, 15);
            settle(ui);
            assertEquals(375, view.scrollOffset());
            view.snapToNearest();
            settle(ui);
            assertEquals(360, view.scrollOffset());
        }
    }

    /// Fractional viewport projection survives coordinates beyond exact float precision.
    @Test void millionCells() {
        var grid = grid(1_000_000, 2, 80);
        var view = SliverViewportWidget.vertical().add(grid).overscanExtent(0);
        try (var ui = mount(view, 160, 100)) {
            seek(ui, view, 39_999_870.25);
            assertEquals(40_000_000, view.contentExtent());
            assertEquals(0.25, view.localScrollOffset());
            assertEquals(new Rect(80, 49.75f, 80, 80), bounds(ui, Objects.requireNonNull(grid.realizedItem(999_999))));
            assertEquals(4, view.children().size());
        }
    }

    /// Horizontal grids use height for track sizing and width for row travel.
    @Test void horizontal() {
        var bar = BoxWidget.create();
        var grid = grid(20, 2, 50);
        var view = SliverViewportWidget.horizontal().add(SliverHeader.pinned(bar, 25)).add(grid).overscanExtent(0);
        try (var ui = mount(view, 140, 80)) {
            seek(ui, view, 60);
            assertEquals(525, view.contentExtent());
            assertEquals(new Rect(0, 0, 25, 80), bounds(ui, bar));
            assertEquals(new Rect(15, 40, 50, 40), bounds(ui, Objects.requireNonNull(grid.realizedItem(3))));
        }
    }

    /// Observes the overlap contract at collection and placement without adding any slots.
    @NotNullByDefault
    private static final class Probe extends Sliver {
        /// Predicted overlap used for measurement.
        private double estimated;
        /// Final overlap used for placement.
        private double actual;

        /// Leaves the document length unchanged.
        @Override protected double estimatedExtent() { return 0; }

        /// Records the prediction without spending any budget.
        @Override protected int collectSlots(SliverHost host, SliverConstraints constraints, int budget, List<Widget> sink) {
            estimated = constraints.overlap();
            return budget;
        }

        /// Owns no widgets.
        @Override protected void measureRealized(LayoutContext cx, BoxConstraints cross, ScrollAxis axis) {}

        /// Records the final paint overlap.
        @Override protected void placeRealized(LayoutContext cx, SliverConstraints constraints, SliverGeometry geometry,
                                               double start, double origin, ScrollAxis axis) {
            actual = constraints.overlap();
        }
    }

    /// Fixed headers remain elevated with no work scheduled at rest.
    @Test void fixedHeader() {
        var bar = BoxWidget.create();
        var header = SliverHeader.pinned(bar, 48);
        var probe = new Probe();
        var view = SliverViewportWidget.create().slivers(header, probe, rows(500, 20));
        try (var ui = mount(view, 200, 150)) {
            for (double offset : new double[]{0, 100, 500, 5000, 5000.25}) {
                seek(ui, view, offset);
                assertEquals(0, bounds(ui, bar).y());
                assertEquals(0, header.shrinkProgress());
                assertEquals(offset == 0 ? 0 : 48, probe.actual);
                assertEquals(probe.actual, probe.estimated);
                assertEquals(1, view.localPaintPriority(view.children().getFirst()));
                assertTrue(Objects.requireNonNull(ui.lastHitTestSnapshot()).overlays().isEmpty());
            }
        }
    }

    /// Collapse publishes only after final placement. Unpinned content scrolls away.
    @Test void collapsing() {
        var bar = BoxWidget.create();
        var header = SliverHeader.create().child(bar).minExtent(48).maxExtent(160);
        var progress = header.shrinkProgressSignal();
        var view = SliverViewportWidget.vertical().add(header).add(rows(100, 30));
        try (var ui = mount(view, 240, 200)) {
            for (int offset : new int[]{0, 50, 112, 300}) {
                seek(ui, view, offset);
                assertEquals(0, bounds(ui, bar).y());
                assertEquals(Math.max(48, 160 - offset), bounds(ui, bar).height());
                assertEquals(Math.min(1, offset / 112f), header.shrinkProgress(), 0.0001);
                assertEquals(header.shrinkProgress(), progress.peek());
            }
            header.pinned(false);
            settle(ui);
            assertFalse(view.hasLocalPaintPriority());
            assertTrue(bounds(ui, bar).y() <= -48);
            seek(ui, view, 130);
            assertEquals(-18, bounds(ui, bar).y());
        }
        assertThrows(IllegalArgumentException.class, () -> SliverHeader.create().maxExtent(20).minExtent(30));
        assertThrows(IllegalArgumentException.class, () -> SliverHeader.create().minExtent(20).maxExtent(10));
    }

    /// A preceding measured correction defers the second header size to another commit.
    @Test void correctedHeader() {
        var bar = BoxWidget.create();
        var header = SliverHeader.create().child(bar).minExtent(20).maxExtent(100);
        var view = SliverViewportWidget.create().add(BoxWidget.create().height(50)).add(header).add(rows(30, 30)).scrollTo(80);
        try (var ui = mount(view, 200, 120)) {
            assertEquals(20, bounds(ui, bar).height());
            settle(ui);
            assertEquals(70, bounds(ui, bar).height());
            assertEquals(30f / 80, header.shrinkProgress());
        }
    }

    /// A second collapsible header measures below the first pin line on the first pass.
    @Test void stackedCollapse() {
        var bar = BoxWidget.create();
        var second = SliverHeader.create().child(bar).minExtent(40).maxExtent(100);
        var view = SliverViewportWidget.create().slivers(SliverHeader.pinned(BoxWidget.create(), 48), second, rows(100, 30))
                .overscanExtent(0).scrollTo(35);
        try (var ui = mount(view, 200, 180)) {
            assertEquals(new Rect(0, 48, 200, 65), bounds(ui, bar));
            assertEquals(35f / 60, second.shrinkProgress());
            assertFalse(ui.hasPendingWork());
            seek(ui, view, 250);
            assertEquals(new Rect(0, 48, 200, 40), bounds(ui, bar));
        }
    }

    /// Predicted and final overlap include every pinned layer.
    @Test void stackedHeaders() {
        var first = BoxWidget.create();
        var second = BoxWidget.create();
        var probe = new Probe();
        var view = SliverViewportWidget.create().slivers(SliverHeader.pinned(first, 48),
                SliverHeader.pinned(second, 40), probe, rows(200, 20));
        try (var ui = mount(view, 180, 150)) {
            for (int offset : new int[]{25, 48, 200}) {
                seek(ui, view, offset);
                assertEquals(0, bounds(ui, first).y());
                assertEquals(48, bounds(ui, second).y());
                assertEquals(Math.min(88, offset), probe.actual);
                assertEquals(probe.actual, probe.estimated);
            }
        }
    }

    /// The last painted direct slot is also the first eligible hit target.
    private static long lastPainted(UIRuntime ui) {
        var root = Objects.requireNonNull(ui.lastScene()).root();
        var scroll = assertInstanceOf(ScrollNode.class, root);
        return assertInstanceOf(GroupNode.class, scroll.child()).children().getLast().nodeId();
    }

    /// A blank opaque header shields a real clickable row even without listeners.
    @Test void noClickThrough() {
        var clicks = new AtomicInteger();
        var hidden = Button.of("Hidden", clicks::incrementAndGet);
        var rows = SliverList.of(Signal.of(keys(20)), i -> i,
                (item, index) -> BoxWidget.create().height(60).child(index.peek() == 0 ? hidden : BoxWidget.create()), 60);
        var header = SliverHeader.pinned(BoxWidget.create(), 60);
        var view = SliverViewportWidget.vertical().slivers(header, rows).scrollBarPolicy(ScrollBarPolicy.NEVER);
        try (var ui = mount(view, 180, 140)) {
            seek(ui, view, 60);
            assertEquals(0, bounds(ui, hidden).y());
            var host = view.children().getFirst();
            assertEquals(host.nodeId(), lastPainted(ui));
            var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertSame(host, Objects.requireNonNull(hits.hitTest(50, 30, PointerKind.MOUSE)).widget());
            tap(ui, 50, 30, 10);
            assertEquals(0, clicks.get());
            header.pinned(false);
            settle(ui);
            tap(ui, 50, 30, 20);
            assertEquals(1, clicks.get());
        }
    }

    /// Tab and semantics retain header-first reading order even though the header paints last.
    @Test void documentOrder() {
        var clicks = new AtomicInteger();
        var header = Button.of("Header", clicks::incrementAndGet);
        var first = Button.of("First");
        var second = Button.of("Second");
        var list = SliverList.of(Signal.of(List.of(first, second)), button -> button,
                (item, index) -> BoxWidget.create().height(60).child(item.peek()), 60);
        var view = SliverViewportWidget.create().slivers(SliverHeader.pinned(header, 60), list);
        try (var ui = mount(view, 180, 140)) {
            var bus = ui.semanticsBus();
            bus.subscribe(patch -> {});
            settle(ui);
            var nodes = bus.nodes();
            assertTrue(nodes.indexOf(Objects.requireNonNull(bus.node(header, null)))
                    < nodes.indexOf(Objects.requireNonNull(bus.node(first, null))));
            assertEquals(view.children().stream().map(Widget::nodeId).toList(),
                    Objects.requireNonNull(bus.node(view, null)).childIds());
            var focus = ui.focusManager();
            for (var expected : List.of(header, first, second)) {
                assertTrue(focus.moveFocusNext());
                assertSame(expected, Objects.requireNonNull(focus.currentFocus()).widget());
            }
            seek(ui, view, 40);
            tap(ui, 50, 30, 10);
            assertEquals(1, clicks.get());
        }
    }

    /// A popup is globally ranked even when nested in a scrolling branch.
    @NotNullByDefault
    private static final class Popup extends ContainerWidget {
        /// Participates in outside-press routing.
        @Override public boolean isOverlay() { return true; }
    }

    /// Global overlays outrank local sticky content in both projections.
    @Test void overlayPrecedence() {
        var clicks = new AtomicInteger();
        var popup = new Popup().children(Button.of("Popup", clicks::incrementAndGet)).fixedSize(180, 60);
        var view = SliverViewportWidget.create().scrollBarPolicy(ScrollBarPolicy.NEVER)
                .add(SliverHeader.pinned(Button.of("Header", () -> fail("Unexpected header hit")), 60))
                .add(popup).add(rows(20, 30));
        try (var ui = mount(view, 180, 140)) {
            seek(ui, view, 60);
            assertEquals(popup.nodeId(), lastPainted(ui));
            assertEquals(List.of(popup), Objects.requireNonNull(ui.lastHitTestSnapshot()).overlays());
            tap(ui, 50, 30, 10);
            assertEquals(1, clicks.get());
        }
    }

    /// Scoped headers push off at their group's exact end, with or without a global bar.
    @Test void pushOff() {
        for (int global : new int[]{0, 48}) {
            var bar = BoxWidget.create();
            var a = BoxWidget.create();
            var b = BoxWidget.create();
            var sectionA = SliverSection.of("a", SliverHeader.pinned(a, 40), rows(10, 20));
            var sectionB = SliverSection.of("b", SliverHeader.pinned(b, 40), grid(40, 4, 40).key("photos"));
            var view = SliverViewportWidget.create();
            if (global > 0) view.add(SliverHeader.pinned(bar, global));
            view.add(sectionA).add(sectionB);
            try (var ui = mount(view, 200, 160)) {
                for (int offset : new int[]{0, 100, 220, 260}) {
                    seek(ui, view, offset);
                    assertEquals(global + Math.min(0, 200 - offset), bounds(ui, a).y());
                    assertEquals(global + Math.max(0, 240 - offset), bounds(ui, b).y());
                    if (global > 0) {
                        assertEquals(0, bounds(ui, bar).y());
                        var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
                        assertSame(bar.parent(), Objects.requireNonNull(hits.hitTest(50, 38, PointerKind.MOUSE)).widget());
                    }
                    if (offset == 260) assertEquals(0, view.localPaintPriority(Objects.requireNonNull(a.parent())));
                }
                view.scrollToSection("b");
                settle(ui);
                assertEquals(global + 240, view.scrollOffset());
                view.scrollToKey("b", 4, 3);
                settle(ui);
                assertEquals(global + 323, view.scrollOffset());
                view.scrollToKey("photos", 8, 0);
                settle(ui);
                assertEquals(global + 360, view.scrollOffset());
                assertEquals(new SliverAnchor("photos", 8, 0), view.anchor());
            }
        }
    }

    /// Descendant keys remain addressable across edits and regrouping without remounting cells.
    @Test void sectionLifetime() {
        var source = Signal.of(keys(100));
        var grid = SliverGrid.count(source, i -> i, (item, index) -> BoxWidget.create(), 2, 30)
                .key("cells").snapAlign(ScrollSnapAlign.START);
        var header = SliverHeader.pinned(BoxWidget.create(), 40);
        var view = SliverViewportWidget.create().add(SliverSection.of("first", header, rows(2, 20), grid))
                .scrollToKey("cells", 20, 4);
        try (var ui = mount(view, 160, 120)) {
            settle(ui);
            var cell = Objects.requireNonNull(grid.realizedItem(20));
            source.set(IntStream.range(-4, 100).boxed().toList());
            settle(ui);
            assertSame(cell, grid.realizedItem(24));
            assertEquals(444, view.scrollOffset());
            view.slivers(SliverSection.of("next", header, grid));
            settle(ui);
            assertSame(cell, grid.realizedItem(24));
            assertEquals(404, view.scrollOffset());
            view.snapToNearest();
            settle(ui);
            assertEquals(400, view.scrollOffset());
            assertThrows(IllegalArgumentException.class, () -> view.add(grid));
            assertThrows(IllegalArgumentException.class, () -> SliverSection.of("cells", header, grid));
        }
        assertEquals(0, grid.itemCount());
    }
}
