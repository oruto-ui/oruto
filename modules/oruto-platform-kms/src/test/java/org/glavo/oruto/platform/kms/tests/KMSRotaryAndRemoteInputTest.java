package org.glavo.oruto.platform.kms.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.Arena;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.platform.kms.internal.KMSRotaryAndRemoteInput;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 113A pure-Java Linux {@code evdev} rotary encoder and remote control decoding.
@NotNullByDefault
final class KMSRotaryAndRemoteInputTest {
    @Test
    void decodesInputEventsAndRoutesRotaryAndRemoteActions() {
        var connected = new ArrayList<ControllerInfo>();
        var disconnected = new ArrayList<Long>();
        var deltas = new ArrayList<Float>();
        var actions = new ArrayList<UINavigationAction>();

        try (var input = new KMSRotaryAndRemoteInput(); var arena = Arena.ofConfined()) {
            input.setListener(new ControllerListener() {
                @Override public void onConnected(ControllerInfo info) { connected.add(info); }
                @Override public void onDisconnected(long id) { disconnected.add(id); }
                @Override public void onRotaryDelta(long id, float delta, float velocity, long ts) { deltas.add(delta); }
                @Override public void onNavigationAction(long id, UINavigationAction action, boolean repeat, long ts) {
                    actions.add(action);
                }
            });

            assertEquals(ControllerKind.ROTARY, KMSRotaryAndRemoteInput.classifyDevice(true, false, false));
            assertEquals(ControllerKind.GAMEPAD, KMSRotaryAndRemoteInput.classifyDevice(false, true, false, false));
            assertEquals(ControllerKind.REMOTE, KMSRotaryAndRemoteInput.classifyDevice(false, true, false));
            assertNull(KMSRotaryAndRemoteInput.classifyDevice(false, true, true));

            var dial = input.registerDevice("event9", "Surface Dial", 0x045E, 0x091B, ControllerKind.ROTARY, -1);
            var remote = input.registerDevice("event10", "TV Remote", 0x1234, 0x5678, ControllerKind.REMOTE, -1);
            assertEquals(2, connected.size());

            // 64-bit struct input_event (24 bytes): EV_REL / REL_DIAL / -3.
            var ev = arena.allocate(24L, 8L);
            ev.set(ValueLayout.JAVA_LONG_UNALIGNED, 0L, 1L);
            ev.set(ValueLayout.JAVA_LONG_UNALIGNED, 8L, 500_000L);
            ev.set(ValueLayout.JAVA_SHORT_UNALIGNED, 16L, (short) KMSRotaryAndRemoteInput.EV_REL);
            ev.set(ValueLayout.JAVA_SHORT_UNALIGNED, 18L, (short) KMSRotaryAndRemoteInput.REL_DIAL);
            ev.set(ValueLayout.JAVA_INT_UNALIGNED, 20L, -3);
            var parsed = KMSRotaryAndRemoteInput.parseInputEvent(ev, true);
            assertNotNull(parsed);
            assertTrue(parsed.timestampNanos() > 10_000_000_000L,
                    "parseInputEvent must use monotonic System.nanoTime() rather than wall-clock seconds");
            input.dispatchEvent("event9", parsed);
            assertEquals(List.of(-3f), deltas);

            input.dispatchEvent("event9", new KMSRotaryAndRemoteInput.RawInputEvent(
                    KMSRotaryAndRemoteInput.EV_KEY, KMSRotaryAndRemoteInput.BTN_0, 1, 2_000_000_000L));
            input.dispatchEvent("event10", new KMSRotaryAndRemoteInput.RawInputEvent(
                    KMSRotaryAndRemoteInput.EV_KEY, KMSRotaryAndRemoteInput.KEY_BACK, 1, 2_100_000_000L));
            input.dispatchEvent("event10", new KMSRotaryAndRemoteInput.RawInputEvent(
                    KMSRotaryAndRemoteInput.EV_KEY, KMSRotaryAndRemoteInput.KEY_CHANNELUP, 1, 2_200_000_000L));
            input.dispatchEvent("event10", new KMSRotaryAndRemoteInput.RawInputEvent(
                    KMSRotaryAndRemoteInput.EV_KEY, KMSRotaryAndRemoteInput.KEY_CHANNELDOWN, 1, 2_300_000_000L));
            assertEquals(List.of(
                    UINavigationAction.CONFIRM,
                    UINavigationAction.CANCEL,
                    UINavigationAction.PAGE_NEXT,
                    UINavigationAction.PAGE_PREV
            ), actions);

            input.detachNode("event9");
            assertEquals(List.of(dial.id()), disconnected);
            assertEquals(List.of(remote.id()), input.connectedControllers().stream().map(ControllerInfo::id).toList());

            // Gamepad registration and SYN_REPORT dispatch via shared LinuxEvdevGamepadMapper.
            var buttons = new ArrayList<org.glavo.oruto.spi.controller.GamepadButton>();
            var axes = new ArrayList<org.glavo.oruto.spi.controller.GamepadAxis>();
            input.setListener(new ControllerListener() {
                @Override public void onButtonChanged(long id, org.glavo.oruto.spi.controller.GamepadButton b,
                                                      boolean p, long ts) {
                    if (p) buttons.add(b);
                }
                @Override public void onAxisChanged(long id, org.glavo.oruto.spi.controller.GamepadAxis a,
                                                    float v, long ts) {
                    axes.add(a);
                }
            });
            byte[] keyBits = new byte[96];
            byte[] absBits = new byte[8];
            keyBits[0x130 / 8] |= (byte) (1 << (0x130 % 8));
            absBits[0] |= 0x03;
            input.registerGamepadDevice("event11", "KMS Pad", 3, 0, 0, 0, keyBits, absBits, -1);
            input.calibrateAxis("event11", 1, 0, 255);
            input.dispatchEvent("event11", new KMSRotaryAndRemoteInput.RawInputEvent(
                    KMSRotaryAndRemoteInput.EV_KEY, 0x130, 1, 100L));
            input.dispatchEvent("event11", new KMSRotaryAndRemoteInput.RawInputEvent(
                    KMSRotaryAndRemoteInput.EV_ABS, 1, 255, 100L));
            input.dispatchEvent("event11", new KMSRotaryAndRemoteInput.RawInputEvent(
                    KMSRotaryAndRemoteInput.EV_SYN, KMSRotaryAndRemoteInput.SYN_REPORT, 0, 100L));
            assertEquals(List.of(org.glavo.oruto.spi.controller.GamepadButton.SOUTH), buttons);
            assertEquals(List.of(org.glavo.oruto.spi.controller.GamepadAxis.LEFT_Y), axes);
        }
    }
}
