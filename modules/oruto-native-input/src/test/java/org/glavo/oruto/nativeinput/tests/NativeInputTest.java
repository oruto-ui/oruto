package org.glavo.oruto.nativeinput.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.nativeinput.controller.ControllerTransitions;
import org.glavo.oruto.nativeinput.controller.GameControllerDB;
import org.glavo.oruto.nativeinput.controller.LinuxEvdevGamepadMapper;
import org.glavo.oruto.nativeinput.controller.SteamVirtualGamepadDetector;
import org.glavo.oruto.nativeinput.input.LinuxEvdevKeymap;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for shared OS input mapping, GameControllerDB, Steam Deck detection, and evdev keymaps.
@NotNullByDefault
final class NativeInputTest {
    /// Later platform-specific rows do not overwrite generic rows.
    @Test void mappings() {
        var id = GameControllerDB.sdlGuid(3, 0x045e, 0x028e, 0x114);
        assertEquals("030000005e0400008e02000014010000", id);
        var builtins = GameControllerDB.withBuiltins();
        for (int[] pair : new int[][]{{0x045e, 0x028e}, {0x054c, 0x0ce6}, {0x057e, 0x2009}, {0x28de, 0x1205}}) {
            assertNotNull(builtins.find(GameControllerDB.sdlGuid(3, pair[0], pair[1], 0), "Linux"));
        }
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
        absBits[0] |= 0x03;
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

    /// Shared Linux evdev keymap covers comma/period, F13-F24, and distinct L/R HID modifiers.
    @Test void linuxEvdevKeymapMappings() {
        assertEquals(188, LinuxEvdevKeymap.virtualKey(51));
        assertEquals(190, LinuxEvdevKeymap.virtualKey(52));
        assertEquals(0x36, LinuxEvdevKeymap.hidUsage(51));
        assertEquals(0x37, LinuxEvdevKeymap.hidUsage(52));
        assertEquals(0xE0, LinuxEvdevKeymap.hidUsage(29));
        assertEquals(0xE4, LinuxEvdevKeymap.hidUsage(97));
        assertEquals(0xE1, LinuxEvdevKeymap.hidUsage(42));
        assertEquals(0xE5, LinuxEvdevKeymap.hidUsage(54));
        assertEquals(0xE2, LinuxEvdevKeymap.hidUsage(56));
        assertEquals(0xE6, LinuxEvdevKeymap.hidUsage(100));
        assertEquals(0xE3, LinuxEvdevKeymap.hidUsage(125));
        assertEquals(0xE7, LinuxEvdevKeymap.hidUsage(126));
        for (int i = 0; i < 12; i++) {
            assertEquals(124 + i, LinuxEvdevKeymap.virtualKey(183 + i));
            assertEquals(0x68 + i, LinuxEvdevKeymap.hidUsage(183 + i));
        }
    }

    /// Non-finite axis transitions deduplicate repeated NaN values.
    @Test void controllerTransitionsDeduplicatesNaN() {
        var transitions = new ControllerTransitions(1L);
        var axisEvents = new AtomicInteger();
        var listener = new ControllerListener() {
            @Override public void onAxisChanged(long id, GamepadAxis axis, float value, long time) {
                axisEvents.incrementAndGet();
            }
        };
        transitions.axis(GamepadAxis.LEFT_X, Float.NaN, 1L, listener);
        transitions.axis(GamepadAxis.LEFT_X, Float.NaN, 2L, listener);
        assertEquals(1, axisEvents.get());
    }
}
