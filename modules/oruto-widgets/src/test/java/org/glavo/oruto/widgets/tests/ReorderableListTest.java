package org.glavo.oruto.widgets.tests;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.widgets.ReorderableListWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link ReorderableListWidget} drag reordering, Escape cancel, Alt+Arrow keyboard reorder,
/// custom semantic actions, and viewport-edge auto-scrolling with zero idle tickers.
@NotNullByDefault
final class ReorderableListTest {
    private static Environment env() {
        return DefaultWidgetSkins.apply(Theme.from(Environment.empty())).environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.REDUCED_MOTION, true);
    }

    private static KeyEvent keyDown(PhysicalKey key, int mods) {
        return new KeyEvent(KeyAction.DOWN, key, null, null, false, null, mods, 1L);
    }

    private static PointerEvent pointer(PointerAction action, float x, float y, int pointerId, long gen, long ver) {
        return new PointerEvent(pointerId, PointerKind.MOUSE, action, x, y, 1L, gen, ver);
    }

    @Test void dragReorderAndEscapeCancelBehaveDeterministically() {
        var items = Signal.<@org.jetbrains.annotations.Unmodifiable List<String>>of(List.of("A", "B", "C", "D"));
        var lastFrom = new AtomicInteger(-1);
        var lastTo = new AtomicInteger(-1);

        var list = ReorderableListWidget.of(items, k -> k,
                (label, scope) -> Box.of(Flex.inline(scope.dragHandle(), Text.of(label)).gap(8f))
                        .height(40f).width(240f),
                (from, to) -> {
                    lastFrom.set(from);
                    lastTo.set(to);
                    var next = new ArrayList<>(items.peek());
                    var moved = next.remove(from.intValue());
                    next.add(to, moved);
                    items.set(List.copyOf(next));
                });

        try (var h = HeadlessTestPlatform.create(new Size(300f, 240f), 1f, Color.WHITE)) {
            h.mount(FlexWidget.create(FlexDirection.COLUMN).children(list), env());
            h.commit();
            assertEquals(0, h.runtime().activeTickers());

            // Drag item 0 (center y=20) past item 2 (y=108).
            h.drag(12f, 20f, 12f, 118f, 6, PointerKind.MOUSE);
            h.commit();
            assertEquals(0, lastFrom.get());
            assertEquals(2, lastTo.get());
            assertEquals(List.of("B", "C", "A", "D"), items.peek());
            assertEquals(0, h.runtime().activeTickers());

            // Start drag on item 0 and press Escape mid-drag -> cancels without calling onReorder.
            lastFrom.set(-1);
            lastTo.set(-1);
            long gen = h.runtime().surfaceGeneration();
            long ver = h.runtime().lastHitTestSnapshot().commitVersion();
            h.runtime().inputDispatcher().dispatch(pointer(PointerAction.DOWN, 12f, 20f, 1, gen, ver));
            h.runtime().inputDispatcher().dispatch(pointer(PointerAction.MOVE, 12f, 120f, 1, gen, ver));
            assertTrue(list.isDragging());
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.ESCAPE, 0));
            h.runtime().inputDispatcher().dispatch(pointer(PointerAction.UP, 12f, 120f, 1, gen, ver));
            h.commit();
            assertFalse(list.isDragging());
            assertEquals(-1, lastFrom.get());
            assertEquals(-1, lastTo.get());
            assertEquals(List.of("B", "C", "A", "D"), items.peek());
        }
    }

    @Test void altArrowReorderPreservesFocusAndCustomSemanticActionsRespectBoundaries() {
        var items = Signal.<@org.jetbrains.annotations.Unmodifiable List<String>>of(List.of("First", "Second", "Third"));
        var movedTo = new AtomicReference<List<String>>(List.of());
        var list = ReorderableListWidget.of(items, k -> k,
                (label, scope) -> Box.of(Text.of(label)).height(40f).width(200f),
                (from, to) -> {
                    var next = new ArrayList<>(items.peek());
                    var moved = next.remove(from.intValue());
                    next.add(to, moved);
                    var snap = List.copyOf(next);
                    items.set(snap);
                    movedTo.set(snap);
                });

        try (var h = HeadlessTestPlatform.create(new Size(300f, 200f), 1f, Color.WHITE)) {
            h.mount(FlexWidget.create(FlexDirection.COLUMN).children(list), env());
            h.commit();

            var rows = h.findAll(n -> n.role() == SemanticRole.LIST_ITEM);
            assertEquals(3, rows.size());

            // Boundary validation: index 0 has Move down only; index 2 has Move up only.
            assertFalse(rows.get(0).customActions().stream().anyMatch(a -> a.id().equals(ReorderableListWidget.ACTION_MOVE_UP)));
            assertTrue(rows.get(0).customActions().stream().anyMatch(a -> a.id().equals(ReorderableListWidget.ACTION_MOVE_DOWN)));
            assertTrue(rows.get(2).customActions().stream().anyMatch(a -> a.id().equals(ReorderableListWidget.ACTION_MOVE_UP)));
            assertFalse(rows.get(2).customActions().stream().anyMatch(a -> a.id().equals(ReorderableListWidget.ACTION_MOVE_DOWN)));

            // Semantic custom action moves item 0 down to index 1.
            h.performCustomAction(rows.get(0), ReorderableListWidget.ACTION_MOVE_DOWN);
            h.commit();
            h.commit();
            assertEquals(List.of("Second", "First", "Third"), movedTo.get());

            // Focus row 1 ("First") and press Alt+Down -> moves to index 2 while preserving focus.
            var updatedRows = h.findAll(n -> n.role() == SemanticRole.LIST_ITEM);
            var firstRowWidget = list.children().get(1);
            h.runtime().focusManager().requestFocus(new FocusTarget(firstRowWidget), FocusOrigin.KEYBOARD);
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.DOWN, KeyEvent.ALT));
            h.commit();
            h.commit();
            assertEquals(List.of("Second", "Third", "First"), items.peek());
            assertNotNull(h.runtime().focusManager().currentFocus());
            assertSame(firstRowWidget, h.runtime().focusManager().currentFocus().widget());
            assertSame(firstRowWidget, list.children().get(2));
            assertEquals(3, updatedRows.size());
        }
    }

    @Test void edgeAutoScrollAdvancesScrollViewportAndStopsOnRelease() {
        var data = new ArrayList<String>();
        for (int i = 0; i < 20; i++) data.add("Row " + i);
        var items = Signal.<@org.jetbrains.annotations.Unmodifiable List<String>>of(List.copyOf(data));
        var controller = new ScrollController();
        var list = ReorderableListWidget.of(items, k -> k,
                (label, scope) -> Box.of(Flex.inline(scope.dragHandle(), Text.of(label)).gap(8f))
                        .height(40f).width(240f),
                (from, to) -> {});
        var scroll = ScrollViewWidget.of(list).verticalController(controller);

        try (var h = HeadlessTestPlatform.create(new Size(300f, 160f), 1f, Color.WHITE)) {
            h.mount(scroll, env());
            h.commit();
            assertEquals(0d, controller.offset(), 0.01d);

            long gen = h.runtime().surfaceGeneration();
            long ver = h.runtime().lastHitTestSnapshot().commitVersion();
            h.runtime().inputDispatcher().dispatch(pointer(PointerAction.DOWN, 12f, 20f, 1, gen, ver));
            h.runtime().inputDispatcher().dispatch(pointer(PointerAction.MOVE, 12f, 154f, 1, gen, ver));
            h.advanceTime(Duration.ofMillis(200));
            assertTrue(controller.offset() > 0d, "Dragging in bottom edge hot zone must scroll viewport");

            h.runtime().inputDispatcher().dispatch(pointer(PointerAction.UP, 12f, 154f, 1, gen, ver));
            h.commit();
            assertEquals(0, h.runtime().activeTickers(), "Auto-scroll ticker must stop immediately on release");
        }
    }
}
