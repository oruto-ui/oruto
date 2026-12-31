package org.glavo.oruto.widgets.editor.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.undo.UndoGroup;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.UndoActions;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link TextInput} undo coalescing, password exclusion, and {@link UndoGroup#FOCUSED_STACK} switching.
@NotNullByDefault
final class TextUndoGroupIntegrationTest {
    /// Creates a headless host using Ctrl as primary modifier.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(320, 200), 1, Color.WHITE);
    }

    /// Typing coalesces consecutive chars in TextInput and password mode clears and suppresses undo history.
    @Test
    void textInputCoalescesTypingAndSkipsPasswordHistory() {
        var input = TextInput.of("").fonts(TestFonts.chain());
        try (var h = host()) {
            h.mount(input, Environment.empty().with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL));
            h.runtime().focusManager().requestFocus(new FocusTarget(input), false);
            h.commit();
            h.pressKey(PhysicalKey.A, 0, "a");
            h.pressKey(PhysicalKey.B, 0, "b");
            h.pressKey(PhysicalKey.C, 0, "c");
            assertEquals("abc", input.text());
            assertEquals(1, input.undoStack().count());
            assertSame(input.undoStack(), h.runtime().focusManager().focusedValuesSignal().peek().get(UndoGroup.FOCUSED_STACK));

            h.pressKey(PhysicalKey.Z, KeyEvent.CTRL, null);
            assertEquals("", input.text());
            assertTrue(input.undoStack().canRedo());

            h.pressKey(PhysicalKey.Z, KeyEvent.CTRL | KeyEvent.SHIFT, null);
            assertEquals("abc", input.text());

            h.pressKey(PhysicalKey.BACKSPACE, 0, null);
            h.pressKey(PhysicalKey.BACKSPACE, 0, null);
            assertEquals("a", input.text());
            h.pressKey(PhysicalKey.Z, KeyEvent.CTRL, null);
            assertEquals("abc", input.text());

            input.inputMode(IMEInputMode.PASSWORD);
            h.commit();
            assertEquals(0, input.undoStack().count());
            assertNull(h.runtime().focusManager().focusedValuesSignal().peek().get(UndoGroup.FOCUSED_STACK));
            h.pressKey(PhysicalKey.X, 0, "x");
            assertEquals(0, input.undoStack().count());
            assertFalse(input.undo());
        }
    }

    /// Switching focus between two TextEditors switches UndoGroup.FOCUSED_STACK and updates UndoActions.
    @Test
    void focusSwitchBetweenEditorsUpdatesUndoGroupAndActions() {
        var first = TextEditorWidget.of("one").fonts(TestFonts.chain());
        var second = TextEditorWidget.of("two").fonts(TestFonts.chain());
        var group = new UndoGroup();
        try (var scope = new EffectScope(); var h = host()) {
            h.mount(ColumnWidget.create().children(first, second),
                    Environment.empty().with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL));
            group.bindActiveStack(scope, h.runtime().focusManager().focusedValueSignal(UndoGroup.FOCUSED_STACK));
            var undoAction = UndoActions.undoAction(scope, group);
            var redoAction = UndoActions.redoAction(scope, group);

            h.runtime().focusManager().requestFocus(new FocusTarget(first), false);
            h.commit();
            assertSame(first.undoStack(), group.activeStackSignal().peek());
            assertFalse(undoAction.isEnabled());

            h.pressKey(PhysicalKey.A, 0, "!");
            h.commit();
            assertEquals("!one", first.document().snapshot().fullText());
            assertTrue(undoAction.isEnabled());
            assertEquals("Undo Typing", undoAction.label().peek());

            h.runtime().focusManager().requestFocus(new FocusTarget(second), false);
            h.commit();
            assertSame(second.undoStack(), group.activeStackSignal().peek());
            assertFalse(undoAction.isEnabled());
            assertEquals("Undo", undoAction.label().peek());

            h.runtime().focusManager().requestFocus(new FocusTarget(first), false);
            h.commit();
            assertTrue(undoAction.isEnabled());
            assertTrue(undoAction.trigger());
            assertEquals("one", first.document().snapshot().fullText());
            assertTrue(redoAction.isEnabled());
            assertTrue(redoAction.trigger());
            assertEquals("!one", first.document().snapshot().fullText());
        }
    }
}
