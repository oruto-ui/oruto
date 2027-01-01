package org.glavo.oruto.platform.xdg.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.nativeinput.controller.*;
import org.glavo.oruto.platform.xdg.internal.*;
import java.util.*;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.xdg.internal.EvdevProtocol.*;
import static org.glavo.oruto.nativeinput.controller.LinuxEvdevProtocol.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Binary fixtures for input devices without Linux or hardware.
@NotNullByDefault
final class EvdevProtocolTest {
    /// Builds a kernel capability set.
    private static MemorySegment bits(int... codes) {
        var data = MemorySegment.ofArray(new byte[96]);
        for (int code : codes) data.set(JAVA_BYTE, code / 8, (byte) (data.get(JAVA_BYTE, code / 8) | (1 << (code & 7))));
        return data;
    }

    /// Identity and filtering.
    @Test void probe() {
        var id = parseInputId(MemorySegment.ofArray(new short[]{3, 0x54c, 0xce6, 0x100}));
        assertEquals("030000004c050000e60c000000010000", id.guid());
        assertTrue(SteamVirtualGamepadDetector.isHiddenBySteamInput(id.vendor(), id.product(), "054c:0ce6"));
        var events = bits(1, 3);
        for (int code : new int[]{0x120, 0x130}) assertTrue(isGamepadOrJoystick(events, bits(code)));
        for (int code : new int[]{30, 0x110}) assertFalse(isGamepadOrJoystick(events, bits(code)));
        assertEquals(0x80604521L, eviocgbit(1, 96));
        assertEquals(0x80184542L, eviocgabs(2));
        assertEquals(3, hatMaskFromAxes(1, -1));
        assertEquals(12, hatMaskFromAxes(-1, 1));
        assertEquals(0, normalizeAbs(7, 7, 7));
        assertEquals(1, normalizeAbs(65535, 0, 65535));
    }

    /// Effect union, replay, play and directory records.
    @Test void records() {
        try (var a = Arena.ofConfined()) {
            var data = a.allocate(48, 8);
            encodeRumbleEffect(data, (short) -1, 1, .5f, 200);
            assertEquals(80, data.get(JAVA_SHORT, 0));
            assertEquals(-1, data.get(JAVA_SHORT, 2));
            assertEquals(200, data.get(JAVA_SHORT, 10));
            assertEquals(65535, Short.toUnsignedInt(data.get(JAVA_SHORT, 16)));
            assertEquals(32768, Short.toUnsignedInt(data.get(JAVA_SHORT, 18)));
            encodePlayEvent(data.asSlice(0, 24), (short) 3, 1);
            assertEquals(new InputEvent(21, 3, 1), parseInputEvent(data, true));
            data.fill((byte) 0);
            for (int i : new int[]{0, 24}) {
                data.set(JAVA_INT, i + 4, i == 0 ? 256 : 512);
                data.set(JAVA_INT, i + 12, 8);
                data.setString(i + 16, "event12");
            }
            var events = new ArrayList<String>();
            EvdevProtocol.inotify(data, (name, mask) -> events.add(name + mask));
            assertEquals(List.of("event12256", "event12512"), events);
            EvdevProtocol.inotify(data.asSlice(0, 22), (name, mask) -> fail());
        }
    }

    /// SDL rows and the kernel fallback both suppress unchanged reports.
    @Test void mapping() {
        for (var id : List.of(new InputId(3, 0x54c, 0xce6, 42), new InputId(3, 0x57e, 0x2009, 42),
                new InputId(3, 0, 0, 0))) {
            var map = EvdevProtocol.gamepadMapper(id, bits(0x130,0x131,0x133,0x134,0x136,0x137,0x138,0x139),
                    bits(0,1,2,3,4,5,16,17));
            var state = new ControllerTransitions(1);
            var keys = new ArrayList<GamepadButton>();
            var axes = new ArrayList<GamepadAxis>();
            var sink = new ControllerListener() {
                /// Records key changes.
                @Override public void onButtonChanged(long device, GamepadButton key, boolean pressed, long time) {
                    keys.add(key);
                }
                /// Records analog changes.
                @Override public void onAxisChanged(long device, GamepadAxis axis, float value, long time) {
                    axes.add(axis);
                }
            };
            map.key(id.vendor() == 0x57e ? 0x131 : 0x130, true);
            map.absolute(17, -1, -1, 1);
            map.absolute(1, 255, 0, 255);
            map.report(state, 1, sink);
            map.report(state, 2, sink);
            assertEquals(List.of(GamepadButton.SOUTH, GamepadButton.DPAD_UP), keys);
            assertEquals(List.of(GamepadAxis.LEFT_Y), axes);
        }
    }
}
