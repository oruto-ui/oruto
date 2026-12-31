package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.undo.UndoCommand;
import org.glavo.oruto.core.undo.UndoGroup;
import org.glavo.oruto.core.undo.UndoStack;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.UndoActions;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link UndoActions} live UIAction bindings with {@link UndoStack} and {@link UndoGroup}.
@NotNullByDefault
final class UndoActionsTest {
    /// Verifies dynamic Undo/Redo labels, enabled state, and Primary+Z / Primary+Shift+Z accelerators.
    @Test void undoAndRedoActionsSyncAndFireAccelerators() {
        var stack = new UndoStack();
        var group = new UndoGroup();
        group.setActiveStack(stack);
        var scope = new EffectScope();
        var undoAction = UndoActions.undoAction(scope, group);
        var redoAction = UndoActions.redoAction(scope, group);
        var undoBtn = ActionButtonWidget.of(undoAction);
        var redoBtn = ActionButtonWidget.of(redoAction);
        int[] value = {0};

        var env = Environment.empty().with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300, 120), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(env, ColumnWidget.create().children(undoBtn, redoBtn)));
            ui.commitFrame(0L);

            assertFalse(undoAction.isEnabled());
            assertFalse(redoAction.isEnabled());
            assertEquals("Undo", undoBtn.label());
            assertEquals("Redo", redoBtn.label());

            stack.push(UndoCommand.of("Resize", () -> value[0] = 42, () -> value[0] = 0));
            ui.commitFrame(16_000_000L);
            ui.commitFrame(17_000_000L); // drain post-commit disabled() update into HitTestSnapshot
            assertTrue(undoAction.isEnabled());
            assertEquals("Undo Resize", undoBtn.label());
            assertFalse(undoBtn.isDisabled());

            // Ctrl+Z triggers Undo.
            ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, PhysicalKey.Z, null, null, false, null, KeyEvent.CTRL, 0L));
            ui.commitFrame(32_000_000L);
            ui.commitFrame(33_000_000L);
            assertEquals(0, value[0]);
            assertFalse(undoAction.isEnabled());
            assertTrue(redoAction.isEnabled());
            assertEquals("Redo Resize", redoBtn.label());

            // Ctrl+Shift+Z triggers Redo.
            ui.inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.Z, null, null, false, null, KeyEvent.CTRL | KeyEvent.SHIFT, 0L));
            ui.commitFrame(48_000_000L);
            assertEquals(42, value[0]);
        } finally {
            scope.close();
        }
    }
}
