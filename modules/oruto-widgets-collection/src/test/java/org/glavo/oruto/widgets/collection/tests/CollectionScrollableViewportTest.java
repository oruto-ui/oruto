package org.glavo.oruto.widgets.collection.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.dnd.DragStartRequest;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualControllerCapability;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollMetrics;
import org.glavo.oruto.core.semantics.ActionDispatchStatus;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.collection.ColumnPin;
import org.glavo.oruto.widgets.collection.SelectionMode;
import org.glavo.oruto.widgets.collection.SelectionModel;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.VirtualGridWidget;
import org.glavo.oruto.widgets.collection.VirtualTableWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Shared scroll routing for viewport-local placements.
@NotNullByDefault
final class CollectionScrollableViewportTest {
    /// Six columns with a deterministic row stride.
    private static VirtualGridWidget<Integer> grid(SelectionModel<Object> selection) {
        return new VirtualGridWidget<>(Signal.of(IntStream.range(0, 600).boxed().toList()), i -> i,
                (value, index) -> BoxWidget.create().testTag("item" + value.peek()), 50, 50, 0, 0, 6, 0, 100, selection);
    }

    /// A partially visible item can be clicked and revealed without a second translation.
    @Test void gridHitAndReveal() {
        var selection = new SelectionModel<Object>(SelectionMode.SINGLE);
        var controller = new ScrollController(510);
        var grid = grid(selection).controller(controller);
        try (var host = HeadlessTestPlatform.create(new Size(300, 150), 1, Color.WHITE)) {
            host.mount(grid);
            assertNull(grid.horizontalScrollPosition());
            assertEquals(0, grid.scrollTranslationY());
            assertEquals(new ScrollMetrics(510, 0, 4850, 150, 5000), controller.metrics());
            var node = host.requireByTestTag("item60");
            assertEquals(-10, node.bounds().y());
            assertEquals(ActionDispatchStatus.EXECUTED, host.performAction(node, SemanticAction.SCROLL_INTO_VIEW));
            assertEquals(500, grid.scrollY());
            host.click(75, 25);
            assertEquals(61, selection.activeKey());
        }
        assertFalse(controller.isAttached());
    }

    /// The header and pinned columns do not contribute to scrollable lengths.
    @Test void tableHitAndTravel() {
        var columns = IntStream.range(0, 10).mapToObj(i -> new TableColumn<Integer>("id" + i, "C" + i,
                100, 50, 140, true, null, (value, index) -> BoxWidget.create().size(80, 32).testTag(value.peek() + "/" + i))).toList();
        var hx = new ScrollController(200);
        var vy = new ScrollController(320);
        var table = new VirtualTableWidget<>(Signal.of(IntStream.range(0, 100).boxed().toList()), i -> i, columns)
                .horizontalController(hx).verticalController(vy);
        table.pinColumn("id0", ColumnPin.LEFT);
        try (var host = HeadlessTestPlatform.create(new Size(300, 160), 1, Color.WHITE)) {
            host.mount(table);
            assertEquals(new ScrollMetrics(200, 0, 700, 200, 900), hx.metrics());
            assertEquals(new ScrollMetrics(320, 0, 3072, 128, 3200), vy.metrics());
            assertEquals(0, table.scrollTranslationX());
            assertEquals(0, table.scrollTranslationY());
            var cell = host.requireByTestTag("10/3");
            assertTrue(cell.bounds().contains(150, 48));
            host.click(150, 48);
            assertEquals(10, table.selection().activeKey());
            assertTrue(table.scrollByClamped(800, 3000));
            host.commit();
            assertEquals(700, table.scrollX());
            assertEquals(3072, table.scrollY());
        }
        assertFalse(hx.isAttached());
        assertFalse(vy.isAttached());
    }

    /// A right stick scrolls a grid through the window controller router.
    @Test void gamepadTravel() {
        long[] time = {1};
        try (var host = new VirtualOutputHost(() -> time[0], 1)) {
            var pad = requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var surface = host.createWindow(new WindowDescriptor("Test", new Size(300, 150), false, false));
            try (var session = new WindowHostSession(host, surface, new UIRuntime(), new CPUSurfacePresenter()::present,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var grid = grid(new SelectionModel<>(SelectionMode.SINGLE));
                session.mount(grid);
                pad.connect(new ControllerInfo(1, "Pad", 0, 0, "", ControllerKind.GAMEPAD, ControllerGlyphStyle.PLAYSTATION,
                        true, false, false, -1, false, "test"));
                pad.setAxis(1, GamepadAxis.RIGHT_Y, 1);
                time[0] += 16_000_000;
                session.commit();
                host.drainPending();
                assertTrue(grid.scrollY() > 0);
                pad.setAxis(1, GamepadAxis.RIGHT_Y, 0);
            }
        }
    }

    /// Dragging to a grid edge starts bounded travel and releases its ticker.
    @Test void dragAtGridEdge() {
        try (var host = HeadlessTestPlatform.create(new Size(300, 200), 1, Color.WHITE)) {
            var ui = host.runtime();
            var source = BoxWidget.create().fixedSize(100, 50);
            var key = DragDataKey.<String>of("item");
            source.dragSource((s, e) -> DragStartRequest.move(DragPayload.of(key, "row"), null));
            var grid = grid(new SelectionModel<>(SelectionMode.SINGLE));
            grid.fixedSize(300, 150);
            host.mount(ColumnWidget.create().children(source, grid));
            for (var action : new PointerAction[]{PointerAction.DOWN, PointerAction.MOVE}) {
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, action, 40,
                        action == PointerAction.DOWN ? 25 : 196, 1, ui.surfaceGeneration(), ui.commitVersion()));
            }
            ui.commitFrame(100_000_000);
            ui.commitFrame(140_000_000);
            assertTrue(grid.scrollY() > 0);
            ui.dragManager().cancel();
            assertEquals(0, ui.activeTickers());
        }
    }
}
