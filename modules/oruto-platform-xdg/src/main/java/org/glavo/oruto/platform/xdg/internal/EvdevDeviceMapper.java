package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.lang.foreign.MemorySegment;
import java.util.*;
import java.util.function.BiConsumer;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.xdg.internal.EvdevProtocol.*;

/// SDL index order and kernel-code fallback for one evdev device.
@NotNullByDefault
public final class EvdevDeviceMapper {
    /// Firmware-aware SDL mappings.
    private static final GameControllerDb DB = GameControllerDb.withBuiltins();
    /// Sparse kernel key and axis codes to compact indices.
    private final int[] keys = new int[768], abs = new int[64];
    /// Digital state.
    private final boolean[] buttons;
    /// Calibrated analog state.
    private final float[] axes;
    /// Four directional hats.
    private final int[] hats = new int[4], components = new int[8];
    /// Hardware-specific or kernel fallback bindings.
    private final GameControllerDb.Mapping mapping;

    /// Captures advertised controls without retaining the source segments.
    public EvdevDeviceMapper(InputId id, MemorySegment keyBits, MemorySegment absBits) {
        Arrays.fill(keys, -1);
        Arrays.fill(abs, -1);
        int n = 0;
        for (int i = 0x100; i < keys.length; i++) if (testBit(keyBits, i)) keys[i] = n++;
        buttons = new boolean[n];
        n = 0;
        for (int i = 0; i < abs.length; i++) if ((i < 16 || i >= 24) && testBit(absBits, i)) abs[i] = n++;
        axes = new float[n];
        @Nullable var row = DB.findByIds(id.busType(), id.vendor(), id.product(), id.version(), "Linux");
        mapping = row != null ? row : fallback(id);
        for (var axis : List.of(GamepadAxis.LEFT_TRIGGER, GamepadAxis.RIGHT_TRIGGER))
            if (mapping.axes().get(axis) instanceof GameControllerDb.AxisBinding b && b.index() < n)
                axes[b.index()] = -1;
    }

    /// Maps unmapped devices by the kernel gamepad convention.
    private GameControllerDb.Mapping fallback(InputId id) {
        var digital = new EnumMap<GamepadButton, GameControllerDb.Binding>(GamepadButton.class);
        int[] codes = {0x130, 0x131, 0x134, 0x133, 0x220, 0x221, 0x222, 0x223,
                0x136, 0x137, 0x13d, 0x13e, 0x13a, 0x13b, 0x13c};
        int[] masks = {1, 4, 8, 2};
        for (int i = 0; i < codes.length; i++) {
            int key = keys[codes[i]];
            if (key < 0 && i < 4) key = keys[0x120 + i];
            if (key >= 0) digital.put(GamepadButton.values()[i], new GameControllerDb.ButtonBinding(key));
            else if (i >= 4 && i < 8) digital.put(GamepadButton.values()[i], new GameControllerDb.HatBinding(0, masks[i-4]));
        }
        var analog = new EnumMap<GamepadAxis, GameControllerDb.Binding>(GamepadAxis.class);
        int[] order = {0, 1, 3, 4, 2, 5};
        for (var axis : GamepadAxis.values()) {
            int i = axis.ordinal(), index = abs[order[i]];
            if (index >= 0) analog.put(axis, new GameControllerDb.AxisBinding(index, 0, false));
            else if (i >= 4 && keys[0x138 + i - 4] >= 0)
                analog.put(axis, new GameControllerDb.ButtonBinding(keys[0x138 + i - 4]));
        }
        return new GameControllerDb.Mapping(id.guid(), "Gamepad", "Linux", digital, analog);
    }

    /// Buffers a key transition until SYN_REPORT.
    public void key(int code, boolean down) {
        if (code >= 0 && code < keys.length && keys[code] >= 0) buttons[keys[code]] = down;
    }

    /// Buffers a calibrated sample or one directional component.
    public void absolute(int code, int value, int min, int max) {
        if (code >= 16 && code < 24) {
            components[code - 16] = value;
            int i = (code - 16) / 2;
            hats[i] = hatMaskFromAxes(components[2*i], components[2*i+1]);
        } else if (code >= 0 && code < abs.length && abs[code] >= 0)
            axes[abs[code]] = normalizeAbs(value, min, max);
    }

    /// Publishes changed controls at the report boundary.
    public void report(ControllerTransitions transitions, long now, ControllerListener listener) {
        transitions.report(mapping, buttons, axes, hats, now, listener);
    }

    /// Visits complete event-node notifications. An empty name denotes queue overflow.
    public static void inotify(MemorySegment data, BiConsumer<String, Integer> sink) {
        for (long pos = 0; pos + 16 <= data.byteSize();) {
            int length = data.get(JAVA_INT_UNALIGNED, pos + 12);
            int mask = data.get(JAVA_INT_UNALIGNED, pos + 4);
            pos += 16;
            if (length < 0 || length > data.byteSize() - pos) return;
            if ((mask & 0x4000) != 0) sink.accept("", mask);
            if (length > 0 && data.get(JAVA_BYTE, pos + length - 1) == 0) {
                var name = data.asSlice(pos, length).getString(0);
                if (name.matches("event[0-9]+")) sink.accept(name, mask);
            }
            pos += length;
        }
    }
}
