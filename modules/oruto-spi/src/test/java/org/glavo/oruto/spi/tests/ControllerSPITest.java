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

    /// Later platform-specific rows do not overwrite generic rows.
    @Test void mappings() {
        var id = GameControllerDb.sdlGuid(3, 0x045e, 0x028e, 0x114);
        assertEquals("030000005e0400008e02000014010000", id);
        var builtins = GameControllerDb.withBuiltins();
        for (int[] pair : new int[][]{{0x045e,0x028e},{0x054c,0x0ce6},{0x057e,0x2009},{0x28de,0x1205}})
            assertNotNull(builtins.find(GameControllerDb.sdlGuid(3, pair[0], pair[1], 0), "Linux"));
        var db = builtins.load("# comment\n" + id + ",Default,a:b0,leftx:a0,lefty:a1~,rightx:-a1,lefttrigger:+a5,"
                + "dpup:h0.1,dpright:h0.2,dpdown:h0.4,dpleft:h0.8,ignored:b4,\n" + id + ",Local,platform:Windows,x:b2,");
        assertEquals("Local", db.find(id, "Windows").name());
        assertEquals("Default", db.find(id, "Mac OS X").name());
        var map = db.find(id, "Linux");
        assertEquals(new GameControllerDb.ButtonBinding(0), map.buttons().get(GamepadButton.SOUTH));
        assertEquals(new GameControllerDb.HatBinding(0, 8), map.buttons().get(GamepadButton.DPAD_LEFT));
        assertEquals(new GameControllerDb.AxisBinding(1, 0, true), map.axes().get(GamepadAxis.LEFT_Y));
        assertEquals(new GameControllerDb.AxisBinding(1, -1, false), map.axes().get(GamepadAxis.RIGHT_X));
        assertEquals(new GameControllerDb.AxisBinding(5, 1, false), map.axes().get(GamepadAxis.LEFT_TRIGGER));
        assertEquals("Xbox 360", builtins.find(id, "Windows").name());
    }

    /// Device hints and invalid capacity.
    @Test void identity() {
        assertTrue(SteamVirtualGamepadDetector.isXInputDevicePath("HID#ig_00"));
        assertTrue(SteamVirtualGamepadDetector.isValveVirtualGamepad(0x28de, 0x11ff));
        assertTrue(SteamVirtualGamepadDetector.isSteamDeckEnvironment("1"));
        assertTrue(SteamVirtualGamepadDetector.isHiddenBySteamInput(0x54c, 0xce6, "bad;054c:0CE6,0"));
        assertEquals(ControllerGlyphStyle.STEAM_DECK, ControllerGlyphStyle.infer(0x28de, 0, "", false));
        assertEquals(ControllerGlyphStyle.XBOX, ControllerGlyphStyle.infer(0, 0, "XInput", false));
        assertEquals(ControllerGlyphStyle.NINTENDO, ControllerGlyphStyle.infer(0, 0, "Joy-Con", false));
        assertEquals(ControllerGlyphStyle.PLAYSTATION, ControllerGlyphStyle.infer(0, 0, "DualSense", false));
        assertThrows(IllegalArgumentException.class, () -> new ControllerInfo(1, "", 0, 0, "",
                ControllerKind.GAMEPAD, ControllerGlyphStyle.GENERIC, false, false, false, 101, false, ""));
    }

    /// Firmware fallback, half axes, hat diagonals and absent inputs.
    @Test void evaluate() {
        var db = GameControllerDb.withBuiltins();
        var pad = db.findByIds(3, 0x57e, 0x2009, 0x9999, "Linux");
        var keys = new boolean[8];
        keys[6] = true;
        float[] values = {-.5f, .75f, 0};
        int[] hats = {9};
        assertEquals(1f, pad.evaluateAxis(GamepadAxis.LEFT_TRIGGER, keys, values, hats));
        assertEquals(0f, pad.evaluateAxis(GamepadAxis.RIGHT_TRIGGER, keys, values, hats));
        assertTrue(pad.evaluateButton(GamepadButton.DPAD_UP, keys, values, hats));
        assertTrue(pad.evaluateButton(GamepadButton.DPAD_LEFT, keys, values, hats));
        assertFalse(pad.evaluateButton(GamepadButton.DPAD_RIGHT, keys, values, hats));
        var id = GameControllerDb.sdlGuid(3, 1, 2, 3);
        var custom = db.load(id + ",Custom,a:-a0,b:+a1~,x:a1,y:b6,lefttrigger:a0,righttrigger:-a1~,"
                + "leftx:a1~,lefty:h0.8,rightx:b6,righty:a9").findByIds(3, 1, 2, 3, "Windows");
        assertTrue(custom.evaluateButton(GamepadButton.SOUTH, keys, values, hats));
        assertFalse(custom.evaluateButton(GamepadButton.EAST, keys, values, hats));
        assertTrue(custom.evaluateButton(GamepadButton.WEST, keys, values, hats));
        assertTrue(custom.evaluateButton(GamepadButton.NORTH, keys, values, hats));
        assertEquals(.25f, custom.evaluateAxis(GamepadAxis.LEFT_TRIGGER, keys, values, hats));
        assertEquals(.75f, custom.evaluateAxis(GamepadAxis.RIGHT_TRIGGER, keys, values, hats));
        assertEquals(-.75f, custom.evaluateAxis(GamepadAxis.LEFT_X, keys, values, hats));
        assertEquals(1, custom.evaluateAxis(GamepadAxis.LEFT_Y, keys, values, hats));
        assertEquals(1, custom.evaluateAxis(GamepadAxis.RIGHT_X, keys, values, hats));
        assertEquals(0, custom.evaluateAxis(GamepadAxis.RIGHT_Y, keys, values, hats));
        assertEquals(0, custom.evaluateAxis(GamepadAxis.LEFT_TRIGGER, keys, new float[0], hats));
    }
}
