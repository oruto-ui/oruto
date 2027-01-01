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
        var id = GameControllerDB.sdlGuid(3, 0x045e, 0x028e, 0x114);
        assertEquals("030000005e0400008e02000014010000", id);
        var builtins = GameControllerDB.withBuiltins();
        for (int[] pair : new int[][]{{0x045e,0x028e},{0x054c,0x0ce6},{0x057e,0x2009},{0x28de,0x1205}})
            assertNotNull(builtins.find(GameControllerDB.sdlGuid(3, pair[0], pair[1], 0), "Linux"));
        var db = builtins.load("# comment\n" + id + ",Default,a:b0,leftx:a0,lefty:a1~,rightx:-a1,lefttrigger:+a5,"
                + "dpup:h0.1,dpright:h0.2,dpdown:h0.4,dpleft:h0.8,ignored:b4,\n" + id + ",Local,platform:Windows,x:b2,");
        assertEquals("Local", db.find(id, "Windows").name());
        assertEquals("Default", db.find(id, "Mac OS X").name());
        var map = db.find(id, "Linux");
        assertEquals(new GameControllerDB.ButtonBinding(0), map.buttons().get(GamepadButton.SOUTH));
        assertEquals(new GameControllerDB.HatBinding(0, 8), map.buttons().get(GamepadButton.DPAD_LEFT));
        assertEquals(new GameControllerDB.AxisBinding(1, 0, true), map.axes().get(GamepadAxis.LEFT_Y));
        assertEquals(new GameControllerDB.AxisBinding(1, -1, false), map.axes().get(GamepadAxis.RIGHT_X));
        assertEquals(new GameControllerDB.AxisBinding(5, 1, false), map.axes().get(GamepadAxis.LEFT_TRIGGER));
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
        var db = GameControllerDB.withBuiltins();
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
        var id = GameControllerDB.sdlGuid(3, 1, 2, 3);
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

    /// Bluetooth bus-type fallback and custom copy-on-write mapping registration.
    @Test void bluetoothFallbackAndCustomRegistration() {
        var btRow = GameControllerDB.withBuiltins().findByIds(5, 0x054c, 0x0ce6, 0x100, "Linux");
        assertNotNull(btRow, "Bluetooth DualSense must fall back to USB mapping");
        int vid = 0x12ab;
        int pid = 0x34cd;
        String guid = GameControllerDB.sdlGuid(5, vid, pid, 0x0100);
        GameControllerDB.registerMapping(guid + ",Custom BT Pad,platform:Linux,a:b0,b:b1,leftx:a0,lefty:a1");
        var custom = GameControllerDB.withBuiltins().findByIds(5, vid, pid, 0x0100, "Linux");
        assertNotNull(custom);
        assertEquals("Custom BT Pad", custom.name());
    }

    /// Shared pure-Java Linux evdev gamepad mapper decodes buttons and axes.
    @Test void linuxEvdevMapper() {
        byte[] keyBits = new byte[96];
        byte[] absBits = new byte[8];
        keyBits[0x130 / 8] |= (byte) (1 << (0x130 % 8));
        keyBits[0x131 / 8] |= (byte) (1 << (0x131 % 8));
        absBits[0] |= 0x03; // ABS_X, ABS_Y
        var mapper = new LinuxEvdevGamepadMapper(3, 0, 0, 0, keyBits, absBits);
        mapper.key(0x130, true);
        mapper.absolute(1, 255, 0, 255);
        var pressed = new ArrayList<GamepadButton>();
        var axes = new ArrayList<GamepadAxis>();
        mapper.report(new ControllerTransitions(7L), 100L, new ControllerListener() {
            @Override public void onButtonChanged(long id, GamepadButton b, boolean p, long ts) {
                if (p) pressed.add(b);
            }
            @Override public void onAxisChanged(long id, GamepadAxis a, float v, long ts) {
                axes.add(a);
            }
        });
        assertEquals(List.of(GamepadButton.SOUTH), pressed);
        assertEquals(List.of(GamepadAxis.LEFT_Y), axes);
    }
}
