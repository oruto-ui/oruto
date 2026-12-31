package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.ModifierMatch;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 109C three-state {@link ModifierSpec} and {@link KeyboardAccelerator} matching.
@NotNullByDefault
final class ModifierMatchAcceleratorTest {
    @Test
    void modifierSpecMatchesDownUpAnyOnWindowsAndMacOS() {
        var spec = ModifierSpec.PRIMARY.withShift(ModifierMatch.ANY);

        assertTrue(spec.matches(KeyEvent.CTRL, KeyEvent.CTRL));
        assertTrue(spec.matches(KeyEvent.CTRL | KeyEvent.SHIFT, KeyEvent.CTRL));
        assertFalse(spec.matches(KeyEvent.CTRL | KeyEvent.ALT, KeyEvent.CTRL));
        assertFalse(spec.matches(KeyEvent.SHIFT, KeyEvent.CTRL));

        assertTrue(spec.matches(KeyEvent.META, KeyEvent.META));
        assertTrue(spec.matches(KeyEvent.META | KeyEvent.SHIFT, KeyEvent.META));
        assertFalse(spec.matches(KeyEvent.CTRL, KeyEvent.META));
    }

    @Test
    void acceleratorWithAnyShiftMatchesBothAndOmitsAnyInLabels() {
        var acc = KeyboardAccelerator.primary(PhysicalKey.PERIOD).withShift(ModifierMatch.ANY);

        assertTrue(acc.matches(new KeyEvent(KeyAction.DOWN, PhysicalKey.PERIOD, null, null, false, ".", KeyEvent.CTRL, 1L), KeyEvent.CTRL));
        assertTrue(acc.matches(new KeyEvent(KeyAction.DOWN, PhysicalKey.PERIOD, null, null, false, ">",
                KeyEvent.CTRL | KeyEvent.SHIFT, 2L), KeyEvent.CTRL));
        assertFalse(acc.matches(new KeyEvent(KeyAction.DOWN, PhysicalKey.PERIOD, null, null, false, ".",
                KeyEvent.CTRL | KeyEvent.ALT, 3L), KeyEvent.CTRL));

        assertEquals("Ctrl+.", acc.formatDisplay(KeyEvent.CTRL, false));
        assertEquals("⌘.", acc.formatDisplay(KeyEvent.META, true));
        assertEquals("Control+.", acc.formatA11y(KeyEvent.CTRL));
        assertEquals("Meta+.", acc.formatA11y(KeyEvent.META));
    }
}
