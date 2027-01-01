package org.glavo.oruto.spi.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Hardware-independent mapping and timing contracts.
@NotNullByDefault
class ControllerSPITest {
    /// Diagonals use radial magnitude.
    @Test void filtering() {
        assertEquals(0f, RadialDeadzone.apply(.1f, .1f, .15f, .95f).x());
        assertTrue(RadialDeadzone.apply(.12f, .12f, .15f, .95f).x() > 0);
        assertEquals(1f, RadialDeadzone.apply(.95f, 0, .15f, .95f).x());
        assertEquals(0f, RadialDeadzone.applyTrigger(.03f, .05f));
        assertEquals(1f, RadialDeadzone.applyTrigger(2, .05f));
    }

    /// Exact deadlines and release hysteresis.
    @Test void repeat() {
        var r = new StickNavigationRepeater();
        var events = new ArrayList<String>();
        java.util.function.BiConsumer<UINavigationAction, Boolean> sink = (a, b) -> events.add(a.name() + b);
        r.update(.54f, 0, 0, sink);
        assertTrue(events.isEmpty());
        r.update(.56f, 0, 0, sink);
        r.update(.4f, 0, 349_999_999, sink);
        assertEquals(List.of("RIGHTfalse"), events);
        r.tick(350_000_000, sink);
        r.tick(439_999_999, sink);
        assertEquals(2, events.size());
        r.tick(440_000_000, sink);
        r.update(.34f, 0, 441_000_000, sink);
        r.tick(900_000_000, sink);
        assertEquals(List.of("RIGHTfalse", "RIGHTtrue", "RIGHTtrue"), events);
    }

    /// GamepadState snapshots, AUTO_BY_GLYPH resolution, tuning profile, and haptic cues.
    @Test void statePolicyAndProfile() {
        var s = GamepadState.neutral(42L, 10L)
                .withButton(GamepadButton.SOUTH, true, 11L)
                .withAxis(GamepadAxis.RIGHT_TRIGGER, 0.75f, 12L);
        assertTrue(s.isPressed(GamepadButton.SOUTH));
        assertFalse(s.isPressed(GamepadButton.EAST));
        assertEquals(0.75f, s.axis(GamepadAxis.RIGHT_TRIGGER));
        assertEquals(ConfirmButtonPolicy.EAST_CONFIRM,
                ConfirmButtonPolicy.AUTO_BY_GLYPH.resolve(ControllerGlyphStyle.NINTENDO));
        assertEquals(ConfirmButtonPolicy.SOUTH_CONFIRM,
                ConfirmButtonPolicy.AUTO_BY_GLYPH.resolve(ControllerGlyphStyle.XBOX));
        assertEquals(ConfirmButtonPolicy.SOUTH_CONFIRM,
                ConfirmButtonPolicy.AUTO_BY_GLYPH.resolve(ControllerGlyphStyle.PLAYSTATION));
        assertEquals(ConfirmButtonPolicy.SOUTH_CONFIRM,
                ConfirmButtonPolicy.AUTO_BY_GLYPH.resolve(ControllerGlyphStyle.STEAM_DECK));
        assertEquals(0.20f, ControllerInputProfile.DEFAULT.leftStickDeadzone());
        assertEquals(0.35f, ControllerInputProfile.DEFAULT.modalityWakeDeadzone());
        assertEquals(18, HapticCue.CONFIRM.durationMillis());
    }
}
