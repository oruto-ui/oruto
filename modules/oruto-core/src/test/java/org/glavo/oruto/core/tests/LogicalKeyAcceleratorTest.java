package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.LogicalKey;
import org.glavo.oruto.core.input.ModifierMatch;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 111A separation of physical scancodes, layout-dependent {@link LogicalKey},
/// Shift-dependent punctuation, AltGr protection, left/right modifiers, and non-Latin fallback.
@NotNullByDefault
final class LogicalKeyAcceleratorTest {
    @Test
    void azertyLogicalZOnPhysicalWMatchesPrimaryCharZ() {
        var event = new KeyEvent(
                KeyAction.DOWN,
                PhysicalKey.W,
                LogicalKey.of('z'),
                LogicalKey.of('Z'),
                false,
                null,
                KeyEvent.CTRL,
                1L
        );

        assertTrue(KeyboardAccelerator.primaryChar('z').matches(event, KeyEvent.CTRL));
        assertFalse(KeyboardAccelerator.primaryChar('w').matches(event, KeyEvent.CTRL));
        // Physical WASD binding still matches W.
        assertTrue(KeyboardAccelerator.primary(PhysicalKey.W).matches(event, KeyEvent.CTRL));
    }

    @Test
    void shiftDependentPlusMatchesUSAndGermanLayouts() {
        var zoomIn = KeyboardAccelerator.primaryChar('+').withShift(ModifierMatch.ANY);

        // US layout: Ctrl + Shift + '=' (base '=', shifted '+').
        var usEvent = new KeyEvent(
                KeyAction.DOWN, PhysicalKey.EQUAL, LogicalKey.of('='), LogicalKey.of('+'),
                false, null, KeyEvent.CTRL | KeyEvent.SHIFT, 1L);
        assertTrue(zoomIn.matches(usEvent, KeyEvent.CTRL));

        // German layout: Ctrl + '+' (unshifted base '+').
        var deEvent = new KeyEvent(
                KeyAction.DOWN, PhysicalKey.BRACKET_RIGHT, LogicalKey.of('+'), LogicalKey.of('*'),
                false, null, KeyEvent.CTRL, 2L);
        assertTrue(zoomIn.matches(deEvent, KeyEvent.CTRL));
    }

    @Test
    void altGraphTypingNeverTriggersCtrlAltShortcuts() {
        var altGrAt = new KeyEvent(
                KeyAction.DOWN, PhysicalKey.Q, LogicalKey.of('q'), LogicalKey.of('Q'),
                true, "@", KeyEvent.CTRL | KeyEvent.ALT, 1L);
        var ctrlAltQ = KeyboardAccelerator.of(PhysicalKey.Q, KeyEvent.CTRL | KeyEvent.ALT);
        assertFalse(ctrlAltQ.matches(altGrAt, KeyEvent.CTRL));
    }

    @Test
    void nonLatinLayoutFallsBackToPhysicalAsciiKey() {
        var cyrillicUndo = new KeyEvent(
                KeyAction.DOWN, PhysicalKey.Z, LogicalKey.of('я'), LogicalKey.of('Я'),
                false, null, KeyEvent.CTRL, 1L);
        assertTrue(KeyboardAccelerator.primaryChar('z').matches(cyrillicUndo, KeyEvent.CTRL));
        assertFalse(KeyboardAccelerator.primaryChar('x').matches(cyrillicUndo, KeyEvent.CTRL));
    }

    @Test
    void leftAndRightModifiersAndCharacterPatternsMatchPrecisely() {
        var leftShiftEvent = new KeyEvent(KeyAction.DOWN, PhysicalKey.SHIFT_LEFT, null, null, false, null, KeyEvent.SHIFT, 1L);
        var rightShiftEvent = new KeyEvent(KeyAction.DOWN, PhysicalKey.SHIFT_RIGHT, null, null, false, null, KeyEvent.SHIFT, 2L);

        assertTrue(KeyPattern.down(PhysicalKey.SHIFT_LEFT, ModifierSpec.ANY).matches(leftShiftEvent, KeyEvent.CTRL));
        assertFalse(KeyPattern.down(PhysicalKey.SHIFT_LEFT, ModifierSpec.ANY).matches(rightShiftEvent, KeyEvent.CTRL));

        var charPattern = KeyPattern.character('k', ModifierSpec.PRIMARY);
        var azertyK = new KeyEvent(KeyAction.DOWN, PhysicalKey.K, LogicalKey.of('k'), LogicalKey.of('K'),
                false, null, KeyEvent.CTRL, 3L);
        assertTrue(charPattern.matches(azertyK, KeyEvent.CTRL));
    }
}
