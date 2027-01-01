package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhaseViolationException;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.dnd.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.scroll.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.glavo.oruto.core.input.PointerAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// End-to-end scroll arbitration, travel accounting and frame publication.
@NotNullByDefault
final class ScrollDriverTest {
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

    /// Sends a precision sample including zero-distance phase transitions.
    private static void pad(UIRuntime ui, ScrollPhase phase, float dy, boolean momentum) {
        ui.inputDispatcher().dispatch(new PointerEvent(2, PointerKind.MOUSE, StylusTool.NONE,
                SCROLL, 50, 50, 0, 0, dy, false, 0, 0, 0, 1, ui.surfaceGeneration(), ui.commitVersion())
                .withScrollMetadata(ScrollSource.TRACKPAD, phase, true, momentum));
    }

    /// Continuous gestures settle once, using the initial stop for single-step snapping.
    @Test void trackpadSnap() {
        for (boolean one : new boolean[]{false, true}) {
            var viewport = inner().snapPolicyY(ScrollSnapPolicy.interval(20)).scrollOne(one);
            try (var ui = mount(viewport, false)) {
                pad(ui, ScrollPhase.BEGAN, 6, false);
                pad(ui, ScrollPhase.CHANGED, 15, false);
                pad(ui, ScrollPhase.CHANGED, 14, false);
                assertEquals(35, viewport.scrollY());
                assertEquals(0, ui.activeTickers());
                pad(ui, ScrollPhase.ENDED, 0, false);
                assertEquals(1, ui.activeTickers());
                // First tick anchors the animation clock lazily; subsequent tick advances past completion.
                ui.commitFrame(0);
                ui.commitFrame(600_000_000);
                assertEquals(one ? 20 : 40, viewport.scrollY());
                assertEquals(0, ui.activeTickers());
            }
        }
    }

    /// A lift or cancellation with no travel still returns stretch to zero.
    @Test void trackpadBounce() {
        for (var phase : java.util.List.of(ScrollPhase.ENDED, ScrollPhase.CANCELLED)) {
            var viewport = inner().physics(ScrollPhysics.bouncing());
            try (var ui = mount(viewport, false)) {
                pad(ui, ScrollPhase.BEGAN, 0, false);
                pad(ui, ScrollPhase.CHANGED, -40, false);
                double stretch = viewport.overscrollY();
                assertTrue(stretch < -2 && stretch > -40);
                pad(ui, ScrollPhase.CHANGED, 2, false);
                assertEquals(stretch + 2, viewport.overscrollY(), 1e-6);
                assertEquals(0, ui.activeTickers());
                pad(ui, phase, 0, false);
                assertEquals(1, ui.activeTickers());
                // First tick anchors the animation clock lazily; subsequent tick advances past completion.
                ui.commitFrame(0);
                ui.commitFrame(600_000_000);
                assertEquals(0, viewport.overscrollY());
                assertEquals(0, ui.activeTickers());
            }
        }
    }

    /// Bounded travel takes precedence over stretch, including a final combined axis frame.
    @Test void trackpadChaining() {
        var inner = inner().scrollTo(0, 95).physics(ScrollPhysics.bouncing());
        var outer = outer(inner);
        try (var ui = mount(outer, false)) {
            pad(ui, ScrollPhase.CHANGED, 30, false);
            assertEquals(100, inner.scrollY());
            assertEquals(0, inner.overscrollY());
            assertEquals(25, outer.scrollY());
            pad(ui, ScrollPhase.ENDED, 5, false);
            assertEquals(30, outer.scrollY());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// System inertia never races a local snap, fling or bounce.
    @Test void systemMomentum() {
        var inner = inner().scrollTo(0, 95).physics(ScrollPhysics.bouncing()).snapPolicyY(ScrollSnapPolicy.page());
        var outer = outer(inner);
        try (var ui = mount(outer, false)) {
            inner.animateTo(0, 0, Duration.ofSeconds(1));
            assertEquals(1, ui.activeTickers());
            pad(ui, ScrollPhase.MAY_BEGIN, 0, false);
            assertEquals(0, ui.activeTickers());
            assertEquals(95, inner.scrollY());
            inner.animateTo(0, 0, Duration.ofSeconds(1));
            pad(ui, ScrollPhase.CHANGED, 30, true);
            assertEquals(100, inner.scrollY());
            assertEquals(25, outer.scrollY());
            assertEquals(0, inner.overscrollY());
            assertEquals(0, ui.activeTickers());
            pad(ui, ScrollPhase.CHANGED, -12, true);
            pad(ui, ScrollPhase.ENDED, 0, true);
            assertEquals(88, inner.scrollY());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// A vertical child consumes only its axis while system momentum continues horizontally.
    @Test void diagonalMomentum() {
        var rows = list(20).snapPolicy(ScrollSnapPolicy.interval(20));
        var horizontal = ScrollViewWidget.of(BoxWidget.create().size(300, 100).child(rows)).fitHeight(true);
        try (var ui = mount(horizontal, false)) {
            ui.inputDispatcher().dispatch(new PointerEvent(2, PointerKind.MOUSE, StylusTool.NONE, SCROLL,
                    50, 50, 0, 12.5f, 17.25f, true, 0, 0, 0, 1, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(17.25, rows.scrollOffset());
            assertEquals(12.5, horizontal.scrollX());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Hosts an inner square viewport above another 200 dp of travel.
    private static ScrollViewWidget outer(Widget inner) {
        return ScrollViewWidget.of(ColumnWidget.create().children(BoxWidget.create().size(100, 100).child(inner),
                BoxWidget.create().size(100, 200)));
    }

    /// A vertical viewport with exactly 100 dp of travel.
    private static ScrollViewWidget inner() {
        return ScrollViewWidget.of(BoxWidget.create().size(100, 200));
    }

    /// Fixed-height rows with enough precision to expose float truncation.
    private static VirtualListWidget<Integer> list(int count) {
        return VirtualListWidget.of(Signal.of(IntStream.range(0, count).boxed().toList()), i -> i,
                (item, index) -> BoxWidget.create().size(100, 20), 20);
    }

    /// Signed consumption saturates independently and is unavailable on non-wheel routes.
    @Test void cursor() {
        var box = BoxWidget.create();
        box.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() != SCROLL) {
                assertFalse(cx.hasRemainingScroll());
                assertEquals(0, cx.remainingScrollX());
                assertThrows(IllegalStateException.class, () -> cx.consumeScrollDelta(0, 0));
                return;
            }
            assertThrows(IllegalArgumentException.class, () -> cx.consumeScrollDelta(Double.NaN, 0));
            cx.consumeScrollDelta(7, -4);
            assertEquals(-10, cx.remainingScrollX());
            assertEquals(20, cx.remainingScrollY());
            cx.consumeScrollDelta(-3, 40);
            assertEquals(-7, cx.remainingScrollX());
            assertEquals(0, cx.remainingScrollY());
            cx.consumeScrollDelta(-6.9999999, 0);
            assertFalse(cx.hasRemainingScroll());
        });
        try (var ui = mount(box, false)) {
            wheel(ui, -10, 20);
            touch(ui, DOWN, 50, 50, 1);
        }
    }

    /// Only the unused part of one wheel axis escapes the inner viewport.
    @Test void partialWheel() {
        for (boolean chain : new boolean[]{true, false}) {
            var inner = inner().scrollTo(0, 95).scrollChaining(chain);
            var outer = outer(inner);
            try (var ui = mount(outer, false)) {
                wheel(ui, 0, 30);
                assertEquals(100, inner.scrollY());
                assertEquals(chain ? 25 : 0, outer.scrollY());
                ui.commitFrame(1);
                assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
            }
        }
    }

    /// Both directions of nesting preserve the exact remainder.
    @Test void mixedWheel() {
        var list = list(10).scrollTo(95);
        var outer = outer(list);
        try (var ui = mount(outer, false)) {
            wheel(ui, 0, 30);
            assertEquals(100, list.scrollOffset());
            assertEquals(25, outer.scrollY());
        }
        var inner = inner().scrollTo(0, 95);
        var rows = VirtualListWidget.of(Signal.of(java.util.List.of(0, 1, 2)), i -> i,
                (item, index) -> index.peek() == 0 ? BoxWidget.create().size(100, 100).child(inner)
                        : BoxWidget.create().size(100, 100), 100);
        try (var ui = mount(rows, false)) {
            wheel(ui, 0, 30);
            assertEquals(100, inner.scrollY());
            assertEquals(25, rows.scrollOffset());
        }
    }

    /// Orthogonal wheel travel and vertical-to-horizontal remapping keep the original input units.
    @Test void diagonalAndRemappedWheel() {
        var list = list(20);
        var horizontal = ScrollViewWidget.of(BoxWidget.create().size(300, 100).child(list)).fitHeight(true);
        try (var ui = mount(horizontal, false)) {
            wheel(ui, 12, 20);
            assertEquals(20, list.scrollOffset());
            assertEquals(12, horizontal.scrollX());
        }
        var columns = ScrollViewWidget.of(BoxWidget.create().size(200, 100)).fitHeight(true).scrollTo(95, 0);
        var outer = outer(columns);
        try (var ui = mount(outer, false)) {
            wheel(ui, 0, 30);
            assertEquals(100, columns.scrollX());
            assertEquals(25, outer.scrollY());
        }
    }

    /// A snapped wheel notch is indivisible even when the stop is closer than the delta.
    @Test void discreteWheel() {
        var inner = inner().snapPolicyY(ScrollSnapPolicy.page()).scrollTo(0, 95);
        var outer = outer(inner);
        try (var ui = mount(outer, true)) {
            wheel(ui, 0, 30);
            assertEquals(100, inner.scrollY());
            assertEquals(0, outer.scrollY());
            wheel(ui, 0, 30);
            assertEquals(30, outer.scrollY());
        }
    }

    /// Partial travel reaches ancestors before stretching. A non-chaining viewport absorbs the rest.
    @Test void nestedDrag() {
        for (boolean chain : new boolean[]{true, false}) {
            var inner = inner().scrollTo(0, 95).physics(ScrollPhysics.bouncing()).scrollChaining(chain);
            var outer = outer(inner);
            try (var ui = mount(outer, false)) {
                touch(ui, DOWN, 50, 70, 1);
                touch(ui, MOVE, 50, 40, 21);
                assertEquals(100, inner.scrollY());
                assertEquals(chain ? 25 : 0, outer.scrollY());
                if (chain) assertEquals(0, inner.overscrollY());
                else assertTrue(inner.overscrollY() > 0 && inner.overscrollY() < 25);
                assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
                touch(ui, CANCEL, 50, 40, 22);
                ui.commitFrame(600_000_000);
                assertEquals(0, inner.overscrollY());
                assertEquals(0, ui.activeTickers());
            }
        }
    }

    /// An already exhausted viewport yields the entire gesture, including momentum.
    @Test void boundaryHandoff() {
        var inner = inner().physics(ScrollPhysics.bouncing()).scrollTo(0, 100);
        var outer = outer(inner);
        try (var ui = mount(outer, false)) {
            touch(ui, DOWN, 50, 70, 1);
            touch(ui, MOVE, 50, 40, 21);
            assertSame(outer, Objects.requireNonNull(ui.inputDispatcher().capturedTarget(1)).widget());
            assertEquals(30, outer.scrollY());
            touch(ui, UP, 50, 40, 23);
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(180_000_000);
            assertTrue(outer.scrollY() > 30);
            assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
            ui.commitFrame(600_000_000);
            assertEquals(200, outer.scrollY());
            assertEquals(0, ui.activeTickers());
            assertEquals(0, ui.pendingDirtyMask());
        }
    }

    /// Both hosts paint pure stretch without realizing rows or changing logical metrics.
    @Test void stretchAndUnwind() {
        for (boolean virtual : new boolean[]{false, true}) {
            Widget root = virtual ? list(30).physics(ScrollPhysics.bouncing()) : inner().physics(ScrollPhysics.bouncing());
            var viewport = (ScrollableViewport) root;
            var axis = Objects.requireNonNull(viewport.verticalScrollPosition());
            try (var ui = mount(root, false)) {
                touch(ui, DOWN, 50, 40, 1);
                touch(ui, MOVE, 50, 70, 21);
                double stretch = axis.overscroll();
                assertTrue(stretch < 0 && stretch > -30);
                assertEquals(0, axis.offset());
                assertEquals(stretch, axis.visualOffset());
                assertEquals(stretch, viewport.scrollTranslationY());
                assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
                touch(ui, MOVE, 50, 65, 30);
                assertEquals(stretch + 5, axis.overscroll(), 1e-6);
                assertEquals(0, axis.offset());
                touch(ui, MOVE, 50, 45, 40);
                assertEquals(0, axis.overscroll());
                assertEquals(25 + stretch, axis.offset(), 1e-6);
                touch(ui, MOVE, 50, 85, 50);
                touch(ui, UP, 50, 85, 60);
                assertEquals(1, ui.activeTickers());
                ui.commitFrame(150_000_000);
                assertTrue(axis.overscroll() < 0);
                assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
                ui.commitFrame(600_000_000);
                assertEquals(0, axis.overscroll());
                assertEquals(0, ui.activeTickers());
                assertEquals(0, ui.pendingDirtyMask());
            }
        }
    }

    /// Reduced motion resolves bounce-back, coast and seeks synchronously.
    @Test void reducedMotion() {
        var scroll = inner().physics(ScrollPhysics.bouncing());
        try (var ui = mount(scroll, true)) {
            touch(ui, DOWN, 50, 40, 1);
            touch(ui, MOVE, 50, 70, 21);
            assertTrue(scroll.overscrollY() < 0);
            touch(ui, UP, 50, 70, 22);
            assertEquals(0, scroll.overscrollY());
            assertEquals(0, ui.activeTickers());
            touch(ui, DOWN, 50, 70, 30);
            touch(ui, MOVE, 50, 40, 50);
            touch(ui, UP, 50, 40, 51);
            assertEquals(100, scroll.scrollY());
            scroll.animateTo(0, 60, Duration.ofMillis(200));
            assertEquals(60, scroll.scrollY());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// A drag cancels the row press and coasting realizes each new visible range in that frame.
    @Test void virtualCoast() {
        var clicks = new AtomicInteger();
        var button = Button.of("Row", clicks::incrementAndGet);
        var rows = VirtualListWidget.of(Signal.of(IntStream.range(0, 30).boxed().toList()), i -> i,
                (item, index) -> index.peek() == 0 ? BoxWidget.create().size(100, 100).child(button)
                        : BoxWidget.create().size(100, 100), 100);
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
            assertNotNull(rows.realizedItem((int) (rows.scrollOffset() / 100)));
            assertTrue(ui.lastCommitMetrics().layoutVisitedNodes() > 0);
            ui.commitFrame(650_000_000);
            assertEquals(50 + 2500 / 4.5, rows.scrollOffset(), 0.001);
            assertNotNull(rows.realizedItem(6));
            assertEquals(0, ui.activeTickers());
            assertEquals(0, ui.pendingDirtyMask());
        }
    }

    /// Absolute row stops retain subpixel precision beyond the exact integer range of float.
    @Test void millionRowStops() {
        var rows = list(1_000_000).snapAlign(ScrollSnapAlign.START).scrollOne(true);
        try (var ui = mount(rows, true)) {
            rows.scrollTo(18_000_010.25);
            ui.commitFrame(1);
            assertEquals(0.25, rows.localScrollOffset());
            rows.snapToNearest();
            assertEquals(18_000_020, rows.scrollOffset());
            wheel(ui, 0, 2000);
            assertEquals(18_000_040, rows.scrollOffset());
            wheel(ui, 0, -1);
            assertEquals(18_000_020, rows.scrollOffset());
            ui.commitFrame(2);
            assertNotNull(rows.realizedItem(900_001));
            assertTrue(rows.children().size() < 12);
        }
    }

    /// Nonuniform rows align their start, center and end against the viewport.
    @Test void itemAlignment() {
        var rows = VirtualListWidget.of(Signal.of(java.util.List.of(150, 140, 200)), i -> i,
                (item, index) -> BoxWidget.create().size(100, item.peek()), 150);
        try (var ui = mount(rows, true)) {
            rows.scrollTo(165);
            ui.commitFrame(1);
            rows.snapAlign(ScrollSnapAlign.START).scrollTo(165).snapToNearest();
            assertEquals(150, rows.scrollOffset());
            rows.snapAlign(ScrollSnapAlign.CENTER).scrollTo(165).snapToNearest();
            assertEquals(170, rows.scrollOffset());
            rows.snapAlign(ScrollSnapAlign.END).scrollTo(165).snapToNearest();
            assertEquals(190, rows.scrollOffset());
            rows.snapPolicy(ScrollSnapPolicy.interval(50)).scrollTo(165).snapToNearest();
            assertEquals(150, rows.scrollOffset());
        }
    }

    /// Controller seeks update geometry immediately and stop on presses or jumps.
    @Test void controller() {
        for (boolean virtual : new boolean[]{false, true}) {
            var controller = new ScrollController();
            var child = BoxWidget.create().size(100, 500);
            child.onPointer(EventPhase.AT_TARGET, cx -> {});
            Widget root = virtual ? list(30).controller(controller)
                    : ScrollViewWidget.of(child).verticalController(controller);
            try (var ui = mount(root, false)) {
                var duration = Duration.ofMillis(200);
                controller.animateTo(200, duration);
                // First tick anchors start lazily after any idle gap.
                ui.commitFrame(0);
                ui.commitFrame(100_000_000);
                assertEquals(175, controller.offset());
                if (virtual) assertNotNull(((VirtualListWidget<?>) root).realizedItem(9));
                else {
                    var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
                    assertEquals(-175, Objects.requireNonNull(frame.entry(child, null)).worldBounds().y());
                    assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
                }
                ui.commitFrame(200_000_000);
                assertEquals(200, controller.offset());
                assertEquals(0, ui.activeTickers());
                assertEquals(0, ui.pendingDirtyMask());
                controller.animateTo(0, duration);
                touch(ui, DOWN, 50, 50, 220);
                assertEquals(0, ui.activeTickers());
                touch(ui, UP, 50, 50, 221);
                controller.animateTo(0, duration);
                controller.jumpTo(30);
                assertEquals(30, controller.offset());
                assertEquals(0, ui.activeTickers());
            }
        }
    }

    /// Input policy does not restrict programmatic motion.
    @Test void disabledInput() {
        var controller = new ScrollController();
        controller.animateTo(10, Duration.ofSeconds(1));
        assertThrows(IllegalArgumentException.class, () -> controller.animateTo(5, Duration.ofMillis(-1)));
        assertThrows(IllegalArgumentException.class, () -> controller.animateTo(Double.NaN, Duration.ZERO));
        var scroll = inner().verticalController(controller).behavior(ScrollBehavior.DEFAULT.withUserScrollEnabled(false));
        try (var ui = mount(scroll, false)) {
            wheel(ui, 0, 30);
            touch(ui, DOWN, 50, 70, 1);
            touch(ui, MOVE, 50, 40, 21);
            touch(ui, UP, 50, 40, 25);
            assertEquals(10, scroll.scrollY());
            controller.jumpTo(25);
            assertEquals(25, scroll.scrollY());
            controller.animateTo(60, Duration.ofMillis(200));
            ui.commitFrame(0);
            ui.commitFrame(300_000_000);
            assertEquals(60, scroll.scrollY());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Extra samples below the shared threshold cannot change the winning recognizer.
    @Test void samplingRate() {
        for (var activation : DragActivation.values()) {
            for (boolean intermediate : new boolean[]{false, true}) {
                var button = Button.of("Drag", () -> fail("Unexpected tap"));
                var key = DragDataKey.<String>of("item");
                button.dragSource((w, e) -> DragStartRequest.move(DragPayload.of(key, "item"), null), activation);
                var scroll = ScrollViewWidget.of(BoxWidget.create().size(100, 500).child(button));
                try (var ui = mount(scroll, false)) {
                    touch(ui, DOWN, 50, 70, 1);
                    if (intermediate) touch(ui, MOVE, 50, 63, 8);
                    touch(ui, MOVE, 50, 61, 10);
                    boolean drag = activation == DragActivation.DRAG;
                    assertEquals(drag, ui.dragManager().isDraggingPointer(1));
                    assertEquals(drag ? 0 : 9, scroll.scrollY());
                    touch(ui, UP, 50, 61, 120);
                    assertFalse(ui.dragManager().isDragging().peek());
                    assertEquals(drag ? 0 : 9, scroll.scrollY());
                    assertEquals(0, ui.activeTickers());
                }
            }
        }
    }

    /// Thumb travel follows the track even for touch contacts over scrollable content.
    @Test void protectedThumb() {
        for (boolean virtual : new boolean[]{false, true}) {
            Widget root = virtual ? list(25) : ScrollViewWidget.of(BoxWidget.create().size(100, 500));
            var axis = Objects.requireNonNull(((ScrollableViewport) root).verticalScrollPosition());
            try (var ui = mount(root, false)) {
                touch(ui, DOWN, 97, 10, 1);
                touch(ui, MOVE, 97, 46, 21);
                assertEquals(200, axis.offset(), 0.01);
                touch(ui, UP, 97, 46, 25);
                assertNull(ui.inputDispatcher().capturedTarget(1));
                assertEquals(0, ui.activeTickers());
            }
        }
    }

    /// Horizontal child swipes and vertical viewport drags coexist.
    @Test void orthogonal() {
        var child = BoxWidget.create().size(100, 500);
        var swipes = new AtomicInteger();
        child.addGestureRecognizer(DirectionalDragGestureRecognizer.horizontal()
                .onStart(e -> swipes.incrementAndGet()).build());
        var scroll = ScrollViewWidget.of(child).fitWidth(true);
        try (var ui = mount(scroll, false)) {
            touch(ui, DOWN, 50, 70, 1);
            touch(ui, MOVE, 20, 68, 21);
            touch(ui, UP, 20, 68, 25);
            assertEquals(1, swipes.get());
            assertEquals(0, scroll.scrollY());
            touch(ui, DOWN, 50, 70, 31);
            touch(ui, MOVE, 48, 40, 51);
            assertEquals(1, swipes.get());
            assertEquals(30, scroll.scrollY());
        }
    }

    /// Ticker permissions stop at the subtree boundary and exclude other domains and ordinary writes.
    @Test void guard() {
        var child = BoxWidget.create().size(100, 500);
        var scroll = ScrollViewWidget.of(child);
        var parent = BoxWidget.create().size(100, 100).child(scroll);
        try (var ui = mount(parent, false)) {
            assertThrows(CommitPhaseViolationException.class, () -> ui.invalidateTickerOwner(scroll, DirtyDomain.PAINT));
            var calls = new AtomicInteger();
            ui.addTicker(scroll.mountScope(), new FrameTicker() {
                /// Runs only once.
                @Override public boolean isActive() { return calls.get() == 0; }

                /// Only the narrow owner-specific invalidation is legal.
                @Override public void tick(long now) {
                    calls.incrementAndGet();
                    ui.invalidateTickerOwner(child, DirtyDomain.PAINT);
                    ui.invalidateTickerOwner(child, DirtyDomain.LAYOUT);
                    assertThrows(CommitPhaseViolationException.class, () -> ui.invalidateTickerOwner(parent, DirtyDomain.PAINT));
                    assertThrows(CommitPhaseViolationException.class, () -> ui.invalidateTickerOwner(scroll, DirtyDomain.STYLE));
                    assertThrows(CommitPhaseViolationException.class, () -> scroll.markDirty(DirtyDomain.PAINT));
                    assertThrows(CommitPhaseViolationException.class, () -> scroll.animateTo(0, 10, Duration.ZERO));
                    ui.invalidateTickerOwner(scroll, DirtyDomain.PAINT);
                }
            });
            ui.commitFrame(1);
            assertEquals(1, calls.get());
            assertEquals(0, ui.pendingDirtyMask());
        }
    }
}
