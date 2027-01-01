package org.glavo.oruto.nativeinput.controller;

import org.glavo.oruto.spi.controller.*;

import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java Linux {@code evdev} gamepad/joystick state mapper shared by XDG and KMS backends.
///
/// Maps advertised {@code EV_KEY} and {@code EV_ABS} capability bitfields to SDL positional indices
/// using {@link GameControllerDB#withBuiltins()} with a Linux kernel gamepad convention fallback.
@NotNullByDefault
public final class LinuxEvdevGamepadMapper {
    /// Linux {@code EV_KEY}.
    public static final int EV_KEY = LinuxEvdevProtocol.EV_KEY;
    /// Linux {@code BTN_TRIGGER} (joystick fallback start).
    public static final int BTN_TRIGGER = LinuxEvdevProtocol.BTN_TRIGGER;
    /// Linux {@code BTN_SOUTH} (gamepad face button start).
    public static final int BTN_SOUTH = LinuxEvdevProtocol.BTN_SOUTH;

    /// Sparse kernel key and axis codes mapped to compact SDL-order indices.
    private final int[] keys = new int[768];
    /// Sparse kernel {@code EV_ABS} codes mapped to compact SDL-order indices.
    private final int[] abs = new int[64];
    /// Compact digital button state.
    private final boolean[] buttons;
    /// Compact normalized analog axis state.
    private final float[] axes;
    /// Up to four directional hats encoded as SDL compass masks.
    private final int[] hats = new int[4];
    /// Raw X/Y components for each directional hat.
    private final int[] components = new int[8];
    /// Hardware-specific or kernel-fallback mapping.
    private final GameControllerDB.Mapping mapping;

    /// Builds a mapper from advertised {@code EV_KEY} and {@code EV_ABS} capability bitfields.
    public LinuxEvdevGamepadMapper(int busType, int vendorId, int productId, int version,
                                   byte[] keyBits, byte[] absBits) {
        var keyBitmap = MemorySegment.ofArray(keyBits);
        var absBitmap = MemorySegment.ofArray(absBits);
        Arrays.fill(keys, -1);
        Arrays.fill(abs, -1);
        int n = 0;
        for (int i = 0x100; i < keys.length; i++) {
            if (LinuxEvdevProtocol.testBit(keyBitmap, i)) keys[i] = n++;
        }
        buttons = new boolean[n];
        n = 0;
        for (int i = 0; i < abs.length; i++) {
            if ((i < 16 || i >= 24) && LinuxEvdevProtocol.testBit(absBitmap, i)) abs[i] = n++;
        }
        axes = new float[n];
        String guid = GameControllerDB.sdlGuid(busType, vendorId, productId, version);
        @Nullable var row = GameControllerDB.withBuiltins().findByIds(busType, vendorId, productId, version, "Linux");
        mapping = row != null ? row : fallback(guid);
        for (var axis : List.of(GamepadAxis.LEFT_TRIGGER, GamepadAxis.RIGHT_TRIGGER)) {
            if (mapping.axes().get(axis) instanceof GameControllerDB.AxisBinding b && b.index() < n) {
                axes[b.index()] = -1f;
            }
        }
    }

    /// Tests a single bit in a little-endian kernel capability bitmap.
    public static boolean testBit(byte[] bitmap, int bit) {
        return LinuxEvdevProtocol.testBit(MemorySegment.ofArray(bitmap), bit);
    }

    /// Reports whether advertised capability bitmaps identify a gamepad or joystick.
    public static boolean isGamepadOrJoystick(byte[] eventBits, byte[] keyBits) {
        return LinuxEvdevProtocol.isGamepadOrJoystick(MemorySegment.ofArray(eventBits), MemorySegment.ofArray(keyBits));
    }

    /// Normalizes a signed or unsigned kernel {@code EV_ABS} value into {@code [-1, 1]}.
    public static float normalizeAbs(int value, int min, int max) {
        return LinuxEvdevProtocol.normalizeAbs(value, min, max);
    }

    /// Converts two kernel hat axes into an SDL compass mask.
    public static int hatMaskFromAxes(int x, int y) {
        return LinuxEvdevProtocol.hatMaskFromAxes(x, y);
    }

    /// Builds a fallback mapping following the standard Linux gamepad event convention.
    private GameControllerDB.Mapping fallback(String guid) {
        var digital = new EnumMap<GamepadButton, GameControllerDB.Binding>(GamepadButton.class);
        int[] codes = {0x130, 0x131, 0x134, 0x133, 0x220, 0x221, 0x222, 0x223,
                0x136, 0x137, 0x13d, 0x13e, 0x13a, 0x13b, 0x13c};
        int[] masks = {1, 4, 8, 2};
        for (int i = 0; i < codes.length; i++) {
            int key = keys[codes[i]];
            if (key < 0 && i < 4) key = keys[BTN_TRIGGER + i];
            if (key >= 0) {
                digital.put(GamepadButton.values()[i], new GameControllerDB.ButtonBinding(key));
            } else if (i >= 4 && i < 8) {
                digital.put(GamepadButton.values()[i], new GameControllerDB.HatBinding(0, masks[i - 4]));
            }
        }
        var analog = new EnumMap<GamepadAxis, GameControllerDB.Binding>(GamepadAxis.class);
        int[] order = {0, 1, 3, 4, 2, 5};
        for (var axis : GamepadAxis.values()) {
            int i = axis.ordinal();
            int index = abs[order[i]];
            if (index >= 0) {
                analog.put(axis, new GameControllerDB.AxisBinding(index, 0, false));
            } else if (i >= 4 && keys[0x138 + i - 4] >= 0) {
                analog.put(axis, new GameControllerDB.ButtonBinding(keys[0x138 + i - 4]));
            }
        }
        return new GameControllerDB.Mapping(guid, "Gamepad", "Linux", digital, analog);
    }

    /// Buffers a key transition until the next {@code SYN_REPORT}.
    public void key(int code, boolean down) {
        if (code >= 0 && code < keys.length && keys[code] >= 0) {
            buttons[keys[code]] = down;
        }
    }

    /// Buffers a calibrated {@code EV_ABS} sample or directional hat axis component.
    public void absolute(int code, int value, int min, int max) {
        if (code >= 16 && code < 24) {
            components[code - 16] = value;
            int i = (code - 16) / 2;
            hats[i] = hatMaskFromAxes(components[2 * i], components[2 * i + 1]);
        } else if (code >= 0 && code < abs.length && abs[code] >= 0) {
            axes[abs[code]] = normalizeAbs(value, min, max);
        }
    }

    /// Publishes changed logical button and axis transitions at a report boundary.
    public void report(ControllerTransitions transitions, long timestampNanos, ControllerListener listener) {
        transitions.report(mapping, buttons, axes, hats, timestampNanos, listener);
    }

    /// Returns the resolved mapping metadata.
    public GameControllerDB.Mapping mapping() {
        return mapping;
    }
}
