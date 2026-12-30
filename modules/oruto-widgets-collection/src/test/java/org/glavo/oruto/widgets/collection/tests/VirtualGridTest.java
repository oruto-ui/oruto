package org.glavo.oruto.widgets.collection.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.collection.*;
import org.glavo.oruto.theme.PlatformEtiquette;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Exercises grid slot lifetimes, key-based movement and offscreen selection.
@NotNullByDefault
final class VirtualGridTest {
    /// Headless six-column viewport.
    private static HeadlessTestPlatform platform() {
        return HeadlessTestPlatform.create(new Size(300, 150), 1, Color.WHITE);
    }

    /// Drags a versioned pointer with optional platform modifiers.
    private static void send(HeadlessTestPlatform host, PointerAction action, float x, float y, int mods) {
        var rt = host.runtime();
        assertTrue(rt.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                action, x, y, 1, 0, 0, false, 1, 1, mods, 0, rt.surfaceGeneration(), rt.commitVersion())));
        host.commit();
    }

    /// Realization never outruns its budget or leaks retired effects.
    @Test void largeGrid() {
        var model = new SelectionModel<Object>(SelectionMode.MULTIPLE);
        var reads = new AtomicInteger();
        var tick = Signal.ofInt(0);
        var data = Signal.of(IntStream.range(0, 100_000).boxed().toList());
        var grid = new VirtualGridWidget<>(data, i -> i, (item, index) -> {
            /// Counts live subscriptions on each source change.
            @NotNullByDefault
            class Cell extends ContainerWidget {
                /// Subscribes only for the slot lifetime.
                @Override protected void onMount() {
                    mountScope().effect(() -> {
                        tick.get();
                        reads.incrementAndGet();
                    });
                }
            }
            return new Cell();
        }, 50, 50, 0, 0, 0, 0, 6, model);
        try (var host = platform()) {
            host.mount(grid);
            assertEquals(6, grid.children().size());
            host.commit();
            host.commit();
            assertEquals(18, grid.children().size());
            var first = grid.realizedItem(0).mountGuard();
            grid.scrollTo(500_000);
            host.commit();
            assertFalse(first.isAlive());
            host.commit();
            host.commit();
            assertEquals(18, host.findAll(n -> n.role() == SemanticRole.GRID_CELL).size());
            reads.set(0);
            tick.inc();
            host.commit();
            assertEquals(18, reads.get());
            host.click(10, 10);
            host.pressKey(PhysicalKey.RIGHT, 0, null);
            host.pressKey(PhysicalKey.DOWN, 0, null);
            assertEquals(60_007, model.activeKey());
            host.pressKey(PhysicalKey.END, 0, null);
            assertEquals(99_999, model.activeKey());
            assertTrue(grid.scrollY() > 500_000);
        }
        reads.set(0);
        tick.inc();
        assertEquals(0, reads.get());
    }

    /// Intersections are evaluated in document coordinates independently of active mounts.
    @Test void marquee() {
        var model = new SelectionModel<Object>(SelectionMode.MULTIPLE);
        var grid = new VirtualGridWidget<>(Signal.of(IntStream.range(0, 1000).boxed().toList()),
                i -> i, (value, index) -> new ContainerWidget(), 50, 50, 0, 0, 6, 0, 32, model);
        try (var host = platform()) {
            host.mount(grid);
            send(host, PointerAction.DOWN, 10, 10, 0);
            send(host, PointerAction.MOVE, 125, 90, 0);
            grid.scrollBy(0, 600);
            host.commit();
            send(host, PointerAction.UP, 300, 150, 0);
            var expected = new HashSet<>(IntStream.range(0, 90).boxed().toList());
            assertEquals(expected, model.selectedKeys().peek());
            grid.scrollTo(1000);
            host.commit();
            int mods = PlatformEtiquette.current().primaryModifierMask();
            send(host, PointerAction.DOWN, 10, 10, mods);
            send(host, PointerAction.MOVE, 60, 30, mods);
            send(host, PointerAction.UP, 60, 30, mods);
            expected.addAll(List.of(120, 121));
            assertEquals(expected, model.selectedKeys().peek());
        }
    }

    /// Removing cells preserves surviving keys and drops invalid range endpoints.
    @Test void removedCellsPruneSelection() {
        var model = new SelectionModel<Object>(SelectionMode.MULTIPLE);
        var data = Signal.of(List.of(1, 2, 3));
        var grid = new VirtualGridWidget<>(data, i -> i, (value, index) -> new ContainerWidget(),
                50, 50, 0, 0, 6, 0, 32, model);
        try (var host = platform()) {
            host.mount(grid);
            model.selectAll(List.of(1, 2, 3));
            data.set(List.of(3, 2));
            host.commit();
            assertEquals(Set.of(2, 3), model.selectedKeys().peek());
            assertNull(model.anchorKey());
            assertEquals(3, model.activeKey());
            data.set(List.of());
            host.runtime().scheduleAfterCommit(() -> data.set(List.of(2, 3)));
            host.commit();
            host.commit();
            assertEquals(Set.of(2, 3), model.selectedKeys().peek());
        }
    }

    /// Ranges remain keyed when the visible ordering changes.
    @Test void keyedSelection() {
        var model = new SelectionModel<String>(SelectionMode.MULTIPLE);
        model.selectSingle("c");
        model.selectRange(List.of("b", "a", "c"), "b");
        assertEquals(Set.of("a", "b", "c"), model.selectedKeys().peek());
        model.retainExisting(Set.of("a", "b"));
        assertNull(model.anchorKey());
        assertEquals("b", model.activeKey());
        assertFalse(model.isSelected("c"));
    }

    /// A sub-threshold press without release does not block a subsequent marquee drag.
    @Test void subThresholdLeaveResetsPointer() {
        var model = new SelectionModel<Object>(SelectionMode.MULTIPLE);
        var grid = new VirtualGridWidget<>(Signal.of(IntStream.range(0, 24).boxed().toList()),
                i -> i, (value, index) -> new ContainerWidget(), 50, 50, 0, 0, 6, 0, 24, model);
        try (var host = platform()) {
            host.mount(grid);
            send(host, PointerAction.DOWN, 10, 10, 0);
            send(host, PointerAction.MOVE, 12, 11, 0);
            send(host, PointerAction.DOWN, 60, 10, 0);
            send(host, PointerAction.MOVE, 160, 60, 0);
            send(host, PointerAction.UP, 160, 60, 0);
            assertTrue(model.isSelected(1) && model.isSelected(2));
        }
    }

    /// Releasing outside a VirtualGrid must not leave ghost marquee selection active on hover.
    @Test void releaseOutsideNoGhostMarquee() {
        var items = Signal.of(IntStream.range(0, 12).boxed().toList());
        var selection = new SelectionModel<Object>(SelectionMode.MULTIPLE);
        var grid = new VirtualGridWidget<>(items, i -> i,
                (item, idx) -> org.glavo.oruto.core.widgets.BoxWidget.create().size(60, 30),
                60, 30, 4, 4, 3, 0, 32, selection);
        try (var host = platform()) {
            host.mount(org.glavo.oruto.core.widgets.ColumnWidget.create().children(grid.fixedSize(240, 160)));
            var ui = host.runtime();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.DOWN,
                    10, 10, 1, 0, 0, false, 1, 1, 0, appNow(host), ui.surfaceGeneration(), ui.commitVersion()));
            host.commit();
            // Simulate unpressed pointer move after an outside release.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.MOVE,
                    180, 100, 0, 0, 0, false, 0, 0, 0, appNow(host), ui.surfaceGeneration(), ui.commitVersion()));
            host.commit();
            assertEquals(1, selection.selectedKeys().peek().size());
        }
    }

    /// Current deterministic monotonic test timestamp.
    private static long appNow(HeadlessTestPlatform host) {
        return host.nowNanos();
    }
}
