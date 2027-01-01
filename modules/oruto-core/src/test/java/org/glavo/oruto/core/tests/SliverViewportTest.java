package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.scroll.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.glavo.oruto.core.input.PointerAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// Document geometry, keyed lifetimes and end-to-end input for composable viewports.
@NotNullByDefault
final class SliverViewportWidgetTest {
    /// Mounts a square viewport at animation time zero.
    private static UIRuntime mount(Widget root, boolean reduced) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(100, 100), 1, Color.WHITE);
        ui.mount(root, Environment.empty().with(Environment.REDUCED_MOTION, reduced));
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

    /// Dispatches one wheel sample without committing a second frame.
    private static void wheel(UIRuntime ui, float dx, float dy) {
        ui.inputDispatcher().dispatch(new PointerEvent(2, PointerKind.MOUSE, StylusTool.NONE,
                SCROLL, 50, 50, 0, dx, dy, false, 0, 0, 0, 1, ui.surfaceGeneration(), ui.commitVersion()));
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

    /// An extension that corrects the offset before publishing its final geometry.
    @NotNullByDefault
    private static final class CorrectingSection extends Sliver {
        /// Ordinary subtree whose layout cannot be repeated on correction.
        private final BoxWidget child = BoxWidget.create().height(20);
        /// Final measurements across commits.
        private int measurements;
        /// Pure geometry evaluations across commits.
        private int passes;

        /// Fixed header estimate.
        @Override protected double estimatedExtent() { return 20; }

        /// Reserves a single persistent slot.
        @Override protected int collectSlots(SliverHost host, SliverConstraints constraints,
                                             int budget, List<Widget> sink) {
            sink.add(child);
            return budget;
        }

        /// The child is always measured once per layout.
        @Override protected void measureRealized(LayoutContext cx, BoxConstraints cross, ScrollAxis axis) {
            measurements++;
            cx.layout(child, cross, false);
        }

        /// Requests travel to the third list row on the initial layout.
        @Override protected SliverGeometry computeGeometry(SliverConstraints constraints) {
            passes++;
            if (constraints.scrollOffset() == 0) return SliverGeometry.correction(60);
            assertEquals(SliverScrollDirection.REVERSE, constraints.scrollDirection());
            return super.computeGeometry(constraints);
        }

        /// Places the child using only the corrected origin.
        @Override protected void placeRealized(LayoutContext cx, SliverConstraints constraints, SliverGeometry geometry,
                                               double start, double origin, ScrollAxis axis) {
            cx.place(child, 0, (float) (start - origin));
        }
    }

    /// Corrected geometry can expose new rows without measuring a slot twice.
    @Test void geometryCorrection() {
        var section = new CorrectingSection();
        var list = rows(50, 20);
        var view = SliverViewportWidget.create().overscanExtent(0).slivers(section, list);
        try (var ui = mount(view, false)) {
            assertEquals(1, section.measurements);
            assertEquals(2, section.passes);
            assertEquals(60, view.scrollOffset());
            assertNull(list.realizedItem(6));
            settle(ui);
            assertEquals(2, section.measurements);
            assertEquals(80, bounds(ui, Objects.requireNonNull(list.realizedItem(6))).y());
            assertNull(list.realizedItem(1));
        }
    }

    /// Protocol values reject invalid window coordinates and nonfinite geometry.
    @Test void protocolValidation() {
        var window = new SliverConstraints(ScrollAxis.HORIZONTAL, 25, 60, 100, 70,
                -5, 80, -2, SliverScrollDirection.FORWARD);
        assertEquals(20, window.cacheStart());
        assertEquals(100, window.cacheEnd());
        assertThrows(IllegalArgumentException.class, () -> new SliverConstraints(ScrollAxis.VERTICAL,
                0, 60, 100, 100, 1, 50, 0, SliverScrollDirection.IDLE));
        assertThrows(IllegalArgumentException.class, () -> SliverGeometry.correction(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> SliverGeometry.of(10, -2, 2));
        assertThrows(IllegalArgumentException.class, () -> new SliverAnchor("a", 1, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> SliverViewportWidget.create().overscanExtent(-1));
        assertThrows(IllegalArgumentException.class, () -> SliverViewportWidget.create().maxRealizationsPerCommit(0));
    }

    /// The shared prefix sums retain fractional measurements across keyed edits.
    @Test void extentIndex() {
        var index = VariableExtentIndex.rebuild(keys(100_001), i -> i, 40, null);
        assertEquals(0, index.indexAt(-1));
        assertTrue(index.setMeasuredExtent(50_000, 10.25f));
        assertFalse(index.setMeasuredExtent(50_000, 10.25f));
        for (int i = 0; i <= index.size(); i++) {
            double top = 40d * i - (i > 50_000 ? 29.75 : 0);
            assertEquals(top, index.top(i));
            assertEquals(i, index.indexAt(top));
            if (i > 0) assertEquals(i - 1, index.indexAt(Math.nextDown(top)));
        }
        assertEquals(2_000_010.25, index.findSnapStop(2_000_000, 1, 0, 100, 3_000_000));
        assertEquals(2_000_000, index.findSnapStop(2_000_010.25, -1, 0, 100, 3_000_000));
        var next = VariableExtentIndex.rebuild(List.of(50_000, -1, 1), i -> i, 30, index);
        assertEquals(10.25, next.extentAt(0));
        assertEquals(30, next.extentAt(1));
        assertEquals(80.25, next.totalExtent());
        assertNull(next.indexOf(2));
        assertSame(VariableExtentIndex.EMPTY, VariableExtentIndex.rebuild(List.of(), i -> i, 20, next));
        assertThrows(IllegalArgumentException.class,
                () -> VariableExtentIndex.rebuild(List.of(1, 1), i -> i, 20, null));
    }

    /// The overscan window spans sections while boxes retain their original mounts.
    @Test void mixedSections() {
        var header = BoxWidget.create().height(30);
        var first = SliverList.of(Signal.of(keys(3)), i -> i,
                (value, index) -> BoxWidget.create().height(10 + value.peek() * 10), 20);
        var banner = BoxWidget.create().height(40);
        var second = rows(200, 20);
        var footer = BoxWidget.create().height(50);
        var view = SliverViewportWidget.create().overscanExtent(10).add(header).add(first).add(banner).add(second).add(footer);
        try (var ui = mount(view, false)) {
            settle(ui);
            var mount = header.mountId();
            assertEquals(4180, view.contentExtent());
            assertEquals(60, bounds(ui, Objects.requireNonNull(first.realizedItem(2))).y());
            assertEquals(90, bounds(ui, banner).y());
            assertNull(second.realizedItem(0));
            view.scrollTo(70);
            settle(ui);
            assertEquals(20, bounds(ui, banner).y());
            assertEquals(60, bounds(ui, Objects.requireNonNull(second.realizedItem(0))).y());
            assertNull(first.realizedItem(1));
            assertNotNull(first.realizedItem(2));
            assertNotNull(second.realizedItem(2));
            assertNull(second.realizedItem(3));
            assertEquals(7, view.children().size());
            view.scrollTo(3000);
            settle(ui);
            assertEquals(mount, header.mountId());
            assertTrue(view.children().size() <= 10);
            assertNull(first.realizedItem(2));
            header.height(45);
            view.scrollTo(0);
            settle(ui);
            assertEquals(mount, header.mountId());
            assertEquals(45, bounds(ui, header).height());
        }
    }

    /// The origin is subtracted before narrowing even near the end of a million-row feed.
    @Test void floatingOrigin() {
        var header = BoxWidget.create().height(80);
        var footer = BoxWidget.create().height(60);
        var list = rows(1_000_000, 40);
        var view = SliverViewportWidget.vertical().add(header).add(list).add(footer);
        try (var ui = mount(view, false)) {
            view.scrollTo(39_999_900.25);
            settle(ui);
            assertEquals(40_000_140, view.contentExtent());
            assertEquals(0.25, view.localScrollOffset());
            assertEquals(0.25, view.scrollTranslationY());
            assertEquals(-1_000_000, Objects.requireNonNull(header.layoutGeometry()).logicalBounds().y());
            assertEquals(19.75, bounds(ui, Objects.requireNonNull(list.realizedItem(999_996))).y());
            view.scrollTo(view.contentExtent());
            settle(ui);
            assertEquals(40, bounds(ui, footer).y());
            assertNotNull(list.realizedItem(999_999));
            assertTrue(view.children().size() < 16);
        }
    }

    /// A pre-mount seek survives banner measurement, preceding inserts and retained-row reindexing.
    @Test void crossSectionAnchor() {
        var source = Signal.of(keys(10));
        var first = SliverList.of(source, i -> i, (item, index) -> BoxWidget.create().height(20), 20);
        var banner = BoxWidget.create().height(60);
        var data = Signal.of(keys(100));
        var second = SliverList.of(data, i -> i, (item, index) -> BoxWidget.create().height(40), 40).key("feed");
        var view = SliverViewportWidget.create().slivers(first, Sliver.of(banner), second).scrollToKey("feed", 50, 12);
        try (var ui = mount(view, false)) {
            settle(ui);
            var row = Objects.requireNonNull(second.realizedItem(50));
            assertEquals(2272, view.scrollOffset());
            assertEquals(-12, bounds(ui, row).y());
            banner.height(180);
            settle(ui);
            assertEquals(2392, view.scrollOffset());
            assertEquals(-12, bounds(ui, row).y());
            source.set(IntStream.range(-20, 10).boxed().toList());
            data.set(IntStream.range(-2, 100).boxed().toList());
            settle(ui);
            assertEquals(2872, view.scrollOffset());
            assertEquals(new SliverAnchor("feed", 50, 12), view.anchor());
            assertSame(row, second.realizedItem(52));
            assertEquals(-12, bounds(ui, row).y());
            view.scrollToSection("feed");
            settle(ui);
            assertEquals(780, view.scrollOffset());
        }
    }

    /// Overestimated windows shrink after measurement and underestimated ones continue next frame.
    @Test void measurementCorrections() {
        var tall = SliverList.of(Signal.of(keys(3)), i -> i, (item, index) -> BoxWidget.create().height(90), 30).key("tall");
        var view = SliverViewportWidget.create().overscanExtent(0).add(tall);
        try (var ui = mount(view, false)) {
            settle(ui);
            assertEquals(270, view.contentExtent());
            assertEquals(2, view.children().size());
            view.scrollToKey("tall", 1, 15);
            settle(ui);
            assertEquals(new SliverAnchor("tall", 1, 15), view.anchor());
            assertEquals(-15, bounds(ui, Objects.requireNonNull(tall.realizedItem(1))).y());
        }
        var shortRows = SliverList.of(Signal.of(keys(20)), i -> i, (item, index) -> BoxWidget.create().height(10), 90);
        var other = SliverViewportWidget.create().overscanExtent(0).add(shortRows);
        try (var ui = mount(other, false)) {
            assertEquals(2, other.children().size());
            settle(ui);
            assertEquals(10, other.children().size());
            assertNotNull(shortRows.realizedItem(9));
        }
    }

    /// The new-row budget is shared across section boundaries and resets on the next commit.
    @Test void sharedBudget() {
        var builds = new AtomicInteger();
        var view = SliverViewportWidget.vertical().overscanExtent(0).maxRealizationsPerCommit(4);
        for (int count : new int[]{3, 20}) {
            view.add(SliverList.of(Signal.of(keys(count)), i -> i, (item, index) -> {
                builds.incrementAndGet();
                return BoxWidget.create().height(10);
            }, 10));
        }
        try (var ui = mount(view, false)) {
            assertEquals(4, builds.get());
            ui.commitFrame(1);
            assertEquals(8, builds.get());
            ui.commitFrame(2);
            assertEquals(10, builds.get());
            settle(ui);
            assertEquals(10, view.children().size());
        }
    }

    /// Replaced sections release their subscriptions and the new source follows tail gravity.
    @Test void replaceSections() {
        var before = Signal.of(keys(20));
        var after = Signal.of(keys(10));
        var old = SliverList.of(before, i -> i, (item, index) -> BoxWidget.create().height(20), 20);
        var next = SliverList.of(after, i -> i, (item, index) -> BoxWidget.create().height(20), 20);
        var view = SliverViewportWidget.create().anchorGravity(AnchorGravity.END).add(old);
        try (var ui = mount(view, false)) {
            assertEquals(300, view.scrollOffset());
            var child = Objects.requireNonNull(old.realizedItem(19));
            view.slivers(next);
            settle(ui);
            assertFalse(child.isMounted());
            assertTrue(old.extents().isEmpty());
            assertEquals(100, view.scrollOffset());
            before.set(keys(30));
            assertFalse(ui.hasPendingWork());
            after.set(keys(15));
            settle(ui);
            assertEquals(200, view.scrollOffset());
            view.scrollBy(-80);
            settle(ui);
            after.set(keys(20));
            settle(ui);
            assertEquals(120, view.scrollOffset());
            assertThrows(IllegalArgumentException.class, () -> view.add(next));
            assertThrows(IllegalStateException.class, () -> next.key("changed"));
            assertThrows(UnsupportedOperationException.class, () -> view.children(BoxWidget.create()));
            try (var other = mount(SliverViewportWidget.create().add(old), false)) {
                assertThrows(IllegalStateException.class, () -> view.add(old));
                assertFalse(other.hasPendingWork());
            }
        }
    }

    /// Nested wheel handling consumes exactly the remaining distance on each axis.
    @Test void nestedWheel() {
        var view = SliverViewportWidget.create().add(rows(10, 20)).scrollTo(95);
        var outer = ScrollViewWidget.of(ColumnWidget.create().children(BoxWidget.create().size(100, 100).child(view),
                BoxWidget.create().size(100, 200)));
        try (var ui = mount(outer, false)) {
            wheel(ui, 0, 30);
            assertEquals(100, view.scrollOffset());
            assertEquals(25, outer.scrollY());
        }
    }

    /// A drag cancels the row press and coasting realizes each new visible range in that frame.
    @Test void virtualCoast() {
        var clicks = new AtomicInteger();
        var button = Button.of("Row", clicks::incrementAndGet);
        var list = SliverList.of(Signal.of(IntStream.range(0, 30).boxed().toList()), i -> i,
                (item, index) -> index.peek() == 0 ? BoxWidget.create().size(100, 100).child(button)
                        : BoxWidget.create().size(100, 100), 100);
        var rows = SliverViewportWidget.vertical().add(list);
        try (var ui = mount(rows, false)) {
            touch(ui, DOWN, 50, 70, 1);
            touch(ui, UP, 50, 70, 5);
            assertEquals(1, clicks.get());
            touch(ui, DOWN, 50, 70, 10);
            assertNotEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
            touch(ui, MOVE, 50, 20, 30);
            assertEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
            assertEquals(50, rows.scrollOffset());
            touch(ui, UP, 50, 20, 35);
            assertEquals(1, clicks.get());
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(210_000_000);
            assertTrue(rows.scrollOffset() > 300 && rows.scrollOffset() < 606);
            assertNotNull(list.realizedItem((int) (rows.scrollOffset() / 100)));
            assertTrue(ui.lastCommitMetrics().layoutVisitedNodes() > 0);
            ui.commitFrame(650_000_000);
            assertEquals(50 + 2500 / 4.5, rows.scrollOffset(), 0.001);
            assertNotNull(list.realizedItem(6));
            assertEquals(0, ui.activeTickers());
            assertEquals(0, ui.pendingDirtyMask());
        }
    }

    /// Stretch is paint-only and reduced motion settles immediately.
    @Test void bounce() {
        for (boolean reduced : new boolean[]{false, true}) {
            var view = SliverViewportWidget.create().add(rows(40, 20)).physics(ScrollPhysics.bouncing());
            try (var ui = mount(view, reduced)) {
                touch(ui, DOWN, 50, 40, 1);
                touch(ui, MOVE, 50, 70, 21);
                assertTrue(view.overscroll() < 0);
                assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
                touch(ui, UP, 50, 70, 25);
                assertEquals(reduced ? 0 : 1, ui.activeTickers());
                if (!reduced) {
                    ui.commitFrame(100_000_000);
                    assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
                    ui.commitFrame(600_000_000);
                }
                assertEquals(0, view.overscroll());
                assertEquals(0, ui.activeTickers());
            }
        }
    }

    /// A horizontal document uses the same controller and globally aligned item stops.
    @Test void horizontalController() {
        var controller = new ScrollController(15);
        var list = rows(20, 40).snapAlign(ScrollSnapAlign.START);
        var view = SliverViewportWidget.horizontal().add(BoxWidget.create().width(30)).add(list).controller(controller);
        try (var ui = mount(view, false)) {
            settle(ui);
            assertEquals(830, view.contentExtent());
            assertNull(view.verticalScrollPosition());
            assertEquals(15, controller.offset());
            assertEquals(15, bounds(ui, Objects.requireNonNull(list.realizedItem(0))).x());
            controller.jumpTo(90.5);
            settle(ui);
            assertEquals(0.5, view.scrollTranslationX());
            assertEquals(0, view.scrollTranslationY());
            view.snapToNearest();
            // First tick anchors the animation clock lazily; subsequent tick completes snap.
            ui.commitFrame(0);
            ui.commitFrame(500_000_000);
            assertEquals(110, controller.offset());
            controller.animateTo(215, Duration.ofMillis(200));
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(500_000_000);
            ui.commitFrame(800_000_000);
            assertEquals(215, controller.offset());
            assertEquals(15, bounds(ui, Objects.requireNonNull(list.realizedItem(5))).x());
            assertEquals(0, ui.activeTickers());
        }
        assertFalse(controller.isAttached());
    }

    /// Thumb movement follows the finger and never starts a content fling.
    @Test void thumbCapture() {
        var view = SliverViewportWidget.vertical().add(rows(50, 20));
        try (var ui = mount(view, false)) {
            touch(ui, DOWN, 97, 10, 1);
            touch(ui, MOVE, 97, 46, 21);
            assertEquals(450, view.scrollOffset(), 0.01);
            touch(ui, UP, 97, 46, 25);
            assertEquals(0, ui.activeTickers());
        }
    }
}
