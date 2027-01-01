package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.undo.UndoGroup;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.CommandBarFlyoutWidget;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.CommandBarWidget;
import org.glavo.oruto.widgets.MenuBarMenu;
import org.glavo.oruto.widgets.MenuBarWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.UIAction;
import org.glavo.oruto.widgets.UndoActions;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Integration tests verifying non-focus-stealing toolbars, flyouts, menu bars, and {@link UndoGroup} continuity.
@NotNullByDefault
final class ToolbarFocusIntegrationTest {
    /// Clicks the center of an automation-tagged or located semantic node.
    private static void click(HeadlessTestPlatform host, float x, float y) {
        var ui = host.runtime();
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                x, y, 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
        host.commit();
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                x, y, 2_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
        host.commit();
    }

    /// CommandBarWidget with UndoActions preserves editor focus, FocusedValues, and supports Tab + Enter + Escape.
    @Test void commandBarUndoPreservesEditorFocusAndRestoresOnEscape() {
        var group = new UndoGroup();
        try (var scope = new EffectScope()) {
            var input = TextInput.create();
            var undoAction = UndoActions.undoAction(scope, group);
            var bar = new CommandBarWidget().primaryActions(List.of(
                    undoAction,
                    UIAction.of("edit.noop", "Format", () -> {})));
            var env = Environment.empty().with(Theme.KEY, Themes.light());

            try (var host = HeadlessTestPlatform.create(new Size(480, 200), 1, Color.WHITE)) {
                host.mount(ColumnWidget.create().gap(8).children(bar, input), env);
                var fm = host.runtime().focusManager();
                group.bindActiveStack(scope, fm.focusedValueSignal(UndoGroup.FOCUSED_STACK));
                assertTrue(fm.requestFocus(new FocusTarget(input), FocusOrigin.KEYBOARD));

                host.pressKey(PhysicalKey.A, 0, "a");
                host.commit();
                assertEquals("a", input.text());
                assertSame(input.undoStack(), fm.focusedValues().get(UndoGroup.FOCUSED_STACK));
                assertTrue(undoAction.enabled().peek());

                // Mouse click on CommandBar Undo executes undo without stealing focus or clearing FOCUSED_STACK.
                var undoNode = host.findByRoleAndName(SemanticRole.BUTTON, "Undo Typing");
                assertNotNull(undoNode);
                click(host, undoNode.bounds().centerX(), undoNode.bounds().centerY());
                assertEquals("", input.text());
                assertEquals(new FocusTarget(input), fm.currentFocus());
                assertSame(input.undoStack(), fm.focusedValues().get(UndoGroup.FOCUSED_STACK));

                // Type again, Tab into CommandBar (single stop), press Enter on Undo, then Escape back to editor.
                host.pressKey(PhysicalKey.B, 0, "b");
                host.commit();
                assertEquals("b", input.text());
                host.pressKey(PhysicalKey.TAB, 0, null);
                assertTrue(fm.isAncestorOrSelfFocused(bar));
                assertSame(input.undoStack(), fm.focusedValues().get(UndoGroup.FOCUSED_STACK));
                host.pressKey(PhysicalKey.ENTER, 0, null);
                host.commit();
                assertEquals("", input.text());
                host.pressKey(PhysicalKey.ESCAPE, 0, null);
                assertEquals(new FocusTarget(input), fm.currentFocus());
            }
        }
    }

    /// CommandBarFlyoutWidget clicks preserve editor focus, and Escape hides the flyout and restores focus.
    @Test void commandBarFlyoutPreservesFocusAndRestoresOnEscape() {
        var applied = new int[1];
        var input = TextInput.create();
        var flyout = new CommandBarFlyoutWidget()
                .primaryCommands(List.of(CommandBarItem.of("Bold", () -> applied[0]++)));
        var root = org.glavo.oruto.core.widgets.StackWidget.create().children(input, flyout);

        try (var host = HeadlessTestPlatform.create(new Size(480, 220), 1, Color.WHITE)) {
            host.mount(root, Environment.empty().with(Theme.KEY, Themes.light()));
            var fm = host.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(input), FocusOrigin.KEYBOARD));
            flyout.showAt(new Rect(20, 40, 120, 24));
            host.commit();

            var bold = host.findByRoleAndName(SemanticRole.BUTTON, "Bold");
            assertNotNull(bold);
            click(host, bold.bounds().centerX(), bold.bounds().centerY());
            assertEquals(1, applied[0]);
            assertEquals(new FocusTarget(input), fm.currentFocus());

            host.pressKey(PhysicalKey.TAB, 0, null);
            assertTrue(fm.isAncestorOrSelfFocused(flyout));
            host.pressKey(PhysicalKey.ESCAPE, 0, null);
            assertFalse(flyout.isOpen());
            assertEquals(new FocusTarget(input), fm.currentFocus());
        }
    }

    /// MenuBarWidget opens on pointer click despite KEYBOARD_ONLY, preserves FOCUSED_STACK, and restores focus.
    @Test void menuBarOpensOnClickPreservesUndoStackAndRestoresFocus() {
        var group = new UndoGroup();
        try (var scope = new EffectScope()) {
            var input = TextInput.create();
            var ran = new boolean[1];
            var menuBar = MenuBarWidget.of(List.of(
                    new MenuBarMenu("Edit", List.of(MenuItem.of("Undo", () -> {
                        ran[0] = true;
                        group.undo();
                    }))))).useNativeMenuBarWhenAvailable(false);
            var env = Environment.empty().with(Theme.KEY, Themes.light());

            try (var host = HeadlessTestPlatform.create(new Size(480, 240), 1, Color.WHITE)) {
                host.mount(ColumnWidget.create().gap(8).children(menuBar, input), env);
                var fm = host.runtime().focusManager();
                group.bindActiveStack(scope, fm.focusedValueSignal(UndoGroup.FOCUSED_STACK));
                assertTrue(fm.requestFocus(new FocusTarget(input), FocusOrigin.KEYBOARD));
                host.pressKey(PhysicalKey.X, 0, "x");
                host.commit();
                assertEquals("x", input.text());

                // Mouse click on "Edit" opens menu without dropping FOCUSED_STACK or lastPrimaryFocus.
                var edit = host.findByRoleAndName(SemanticRole.MENU, "Edit");
                assertNotNull(edit);
                click(host, edit.bounds().centerX(), edit.bounds().centerY());
                assertEquals(new FocusTarget(input), fm.lastPrimaryFocus());
                assertSame(input.undoStack(), fm.focusedValues().get(UndoGroup.FOCUSED_STACK));

                // Click "Undo" inside the open menu: executes on the editor's stack and restores focus.
                var undo = host.findByRoleAndName(SemanticRole.MENU_ITEM, "Undo");
                assertNotNull(undo);
                click(host, undo.bounds().centerX(), undo.bounds().centerY());
                assertTrue(ran[0]);
                assertEquals("", input.text());
                assertEquals(new FocusTarget(input), fm.currentFocus());

                // Keyboard navigation into MenuBar + Escape restores focus cleanly.
                host.pressKey(PhysicalKey.TAB, KeyEvent.SHIFT, null);
                assertTrue(fm.isAncestorOrSelfFocused(menuBar));
                host.pressKey(PhysicalKey.ESCAPE, 0, null);
                assertEquals(new FocusTarget(input), fm.currentFocus());
            }
        }
    }
}
