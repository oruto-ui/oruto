package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.RowWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Focus transitions and traversal across mounted and virtual scopes.
@NotNullByDefault
final class FocusArchitectureTest {
    /// A viewport large enough for several adjacent controls.
    private static UIRuntime window(Widget root) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(360, 180), 1.25f, Color.WHITE);
        ui.mount(root);
        ui.commitFrame(0);
        return ui;
    }

    /// Query the active target, failing if focus was lost.
    private static FocusTarget current(UIRuntime ui) {
        return Objects.requireNonNull(ui.focusManager().currentFocus());
    }

    /// Sends an unhandled physical navigation command.
    private static void key(UIRuntime ui, PhysicalKey key, int modifiers) {
        ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, key, null, null, false, null, modifiers, 0));
    }

    /// Reads the current hit bounds rather than guessing the control's position.
    private static void down(UIRuntime ui, Widget widget) {
        var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
        var box = Objects.requireNonNull(hits.entry(widget, null)).worldBounds();
        assertTrue(ui.inputDispatcher().dispatch(new PointerEvent(7, PointerKind.MOUSE,
                PointerAction.DOWN, box.centerX(), box.centerY(), 0, hits.surfaceGeneration(), hits.commitVersion())));
    }

    /// Targets change in canonical order and a commit-time blur can write reactive state.
    @Test void transitions() {
        var a = Button.of("a");
        var b = Button.of("b");
        var root = RowWidget.create().children(a, b);
        var log = new ArrayList<FocusEvent>();
        var handle = FocusHandle.create();
        var group = FocusHandle.create();
        a.focusHandle(handle).onBlur(log::add);
        b.onFocus(log::add);
        root.focusHandle(group).onFocusIn(log::add).onFocusOut(log::add);
        var validation = Signal.ofBoolean(false);
        b.onBlur(e -> validation.set(true));
        try (var ui = window(root)) {
            var manager = ui.focusManager();
            for (var cause : FocusOrigin.values()) {
                assertTrue(handle.focus(cause));
                assertEquals(cause.showsFocusRing(), handle.isFocusVisible().peek());
                assertEquals(cause, manager.currentFocusOrigin());
            }
            assertTrue(handle.isFocused().peek());
            assertTrue(group.isFocusWithin().peek());
            log.clear();
            manager.requestFocus(new FocusTarget(b), FocusOrigin.GAMEPAD);
            assertEquals(List.of(FocusEventKind.BLUR, FocusEventKind.FOCUS_OUT, FocusEventKind.FOCUS,
                    FocusEventKind.FOCUS_IN), log.stream().map(FocusEvent::kind).toList());
            assertSame(b, Objects.requireNonNull(log.getFirst().relatedTarget()).widget());
            assertEquals(FocusOrigin.GAMEPAD, log.getLast().origin());
            assertFalse(handle.isFocusWithin().peek());
            assertNotEquals(0, root.pseudoStateMask() & PseudoState.FOCUS_WITHIN.mask());
            b.disabled(true);
            ui.commitFrame(1);
            assertTrue(validation.peek());
            assertFalse(group.isFocusWithin().peek());
            assertEquals(0, root.pseudoStateMask() & PseudoState.FOCUS_WITHIN.mask());
        }
        assertFalse(handle.focus());
    }

    /// Neighbors override geometry and shortcuts resolve against the current pane.
    @Test void scopes() {
        var a = Button.of("a");
        var b = Button.of("b");
        var c = Button.of("c");
        var other = Button.of("d");
        var count = new AtomicInteger();
        var stroke = KeyboardAccelerator.of(PhysicalKey.F, KeyEvent.CTRL);
        var pane = FocusHandle.create().onShortcut(stroke, count::incrementAndGet);
        var last = FocusHandle.create();
        var scope = RowWidget.create().children(a, b, c).focusHandle(pane).focusScope(FocusScopeConfig.pane());
        other.focusHandle(FocusHandle.create().onShortcut(stroke, () -> count.addAndGet(10)));
        a.focusNeighbors(FocusNeighbors.empty().right(last));
        b.focusScope(FocusScopeConfig.autoFocusScope());
        c.focusHandle(last);
        try (var ui = window(RowWidget.create().children(scope, other))) {
            var manager = ui.focusManager();
            assertTrue(pane.focus());
            assertSame(b, current(ui).widget());
            key(ui, PhysicalKey.F, KeyEvent.CTRL);
            manager.requestFocus(new FocusTarget(other), true);
            key(ui, PhysicalKey.F, KeyEvent.CTRL);
            assertEquals(11, count.get());
            manager.requestFocus(new FocusTarget(a), true);
            manager.moveFocusDirection(FocusDirection.RIGHT);
            assertSame(c, current(ui).widget());
            manager.requestFocus(new FocusTarget(other), true);
            assertTrue(pane.focus());
            assertSame(c, current(ui).widget());
            scope.focusScope(FocusScopeConfig.DEFAULT.withBoundaryPolicy(FocusBoundaryPolicy.CLAMP));
            assertFalse(manager.moveFocusNext());
            scope.focusScope(FocusScopeConfig.DEFAULT.withBoundaryPolicy(FocusBoundaryPolicy.WRAP));
            manager.moveFocusNext();
            assertSame(a, current(ui).widget());
            scope.focusScope(FocusScopeConfig.inertScope());
            ui.commitFrame(1);
            assertFalse(last.focus());
            down(ui, a);
            assertNull(manager.currentFocus());
            assertFalse(a.isDisabled());
            manager.moveFocusNext();
            assertSame(other, current(ui).widget());
            assertFalse(manager.moveFocusDirection(FocusDirection.LEFT));
        }
    }

    /// An item can leave the realized range and recover under a new mount.
    @Test void recycled() {
        var data = Signal.of(java.util.stream.IntStream.range(0, 100).boxed().toList());
        var list = new VirtualListWidget<>(data, i -> i, (value, i) -> Button.of("Item").fixedSize(100, 40), 40);
        try (var ui = window(list)) {
            assertTrue(ui.focusManager().moveFocusNext());
            for (int i = 1; i <= 12; i++) {
                key(ui, PhysicalKey.DOWN, 0);
                ui.commitFrame(i);
                assertSame(list.realizedItem(i), current(ui).widget(), "row " + i);
            }
            double offset = list.scrollOffset();
            assertTrue(offset > 0);
            var attached = FocusHandle.create();
            current(ui).widget().focusHandle(attached);
            assertTrue(attached.isFocused().peek());
            list.scrollTo(3000);
            ui.commitFrame(13);
            assertSame(list, current(ui).widget());
            assertFalse(attached.isFocused().peek());
            assertNull(attached.owner());
            list.scrollTo(offset);
            ui.commitFrame(14);
            assertSame(list.realizedItem(12), current(ui).widget());
        }
    }

    /// Selection is opt-in, and a click during activation wins over suspended focus.
    @Test void activation() {
        var field = TextInput.of("sample").selectAllOnKeyboardFocus(true);
        var other = Button.of("Other");
        try (var ui = window(RowWidget.create().children(field, other))) {
            var manager = ui.focusManager();
            var target = new FocusTarget(field);
            assertTrue(manager.requestFocus(target, FocusOrigin.POINTER));
            assertEquals(6, field.selectionStartUTF16());
            manager.suspendWindowFocus();
            assertTrue(manager.restoreWindowFocus());
            assertFalse(manager.isFocusVisible());
            manager.clearFocus();
            assertTrue(manager.requestFocus(target, FocusOrigin.KEYBOARD));
            assertEquals(0, field.selectionStartUTF16());
            assertEquals(6, field.selectionEndUTF16());
            manager.suspendWindowFocus();
            assertTrue(manager.requestFocus(new FocusTarget(other), FocusOrigin.POINTER));
            assertFalse(manager.restoreWindowFocus());
            assertSame(other, current(ui).widget());
        }
    }

    /// Public focus and navigation-group mutation entry points must reject off-thread calls.
    @Test void mutatorsRejectOffThreadCalls() throws Exception {
        var button = Button.of("A");
        var group = NavigationGroupId.of("grp");
        try (var ui = window(RowWidget.create().children(button))) {
            var manager = ui.focusManager();
            var target = new FocusTarget(button);
            var snapshot = java.util.Objects.requireNonNull(ui.lastHitTestSnapshot());
            var failure = new java.util.concurrent.atomic.AtomicReference<@org.jetbrains.annotations.Nullable Throwable>();
            var worker = new Thread(() -> {
                try {
                    assertThrows(IllegalStateException.class, () -> manager.requestFocus(target, true));
                    assertThrows(IllegalStateException.class, () -> manager.requestFocus(target, FocusOrigin.KEYBOARD));
                    assertThrows(IllegalStateException.class, () -> manager.requestFocus(target, FocusOrigin.KEYBOARD, true));
                    assertThrows(IllegalStateException.class, manager::moveFocusNext);
                    assertThrows(IllegalStateException.class, manager::moveFocusPrevious);
                    assertThrows(IllegalStateException.class, () -> manager.moveFocusDirection(FocusDirection.RIGHT));
                    assertThrows(IllegalStateException.class, () -> manager.requestGroupFocus(group, target, FocusOrigin.KEYBOARD));
                    assertThrows(IllegalStateException.class, () -> manager.enterGroupEditMode(group));
                    assertThrows(IllegalStateException.class, () -> manager.exitGroupEditMode(group));
                    assertThrows(IllegalStateException.class, () -> manager.clearGroupCursor(group));
                    assertThrows(IllegalStateException.class, manager::validateGroupCursors);
                    assertThrows(IllegalStateException.class, () -> manager.validateGroupCursors(snapshot));
                    assertThrows(IllegalStateException.class, () -> manager.moveGroupFocusNext(group, FocusOrigin.KEYBOARD));
                    assertThrows(IllegalStateException.class, () -> manager.moveGroupFocusPrevious(group, FocusOrigin.KEYBOARD));
                    assertThrows(IllegalStateException.class, () -> manager.moveGroupFocusDirection(group, FocusDirection.DOWN, FocusOrigin.KEYBOARD));
                } catch (Throwable ex) {
                    failure.set(ex);
                }
            }, "focus-off-thread-check");
            worker.start();
            worker.join();
            assertNull(failure.get());
        }
    }
}
