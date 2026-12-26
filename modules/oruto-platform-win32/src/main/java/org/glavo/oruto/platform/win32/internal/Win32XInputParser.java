package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteOrder;
import static java.lang.foreign.ValueLayout.*;

/// Platform-independent XInput packet decoder.
@NotNullByDefault
public final class Win32XInputParser {
    /// Masks in positional order through GUIDE (not exposed by XInput).
    private static final int @Unmodifiable [] MASK = {4096, 8192, 16384, 32768, 1, 2, 4, 8, 256, 512, 64, 128, 32, 16};
    /// Static decoder.
    private Win32XInputParser() {}
    /// Packet sequence, including wrapping.
    public static int packet(MemorySegment state) {
        return state.get(JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN), 0);
    }
    /// Positional button bit.
    public static boolean pressed(MemorySegment state, GamepadButton button) {
        int i = button.ordinal();
        return i < MASK.length && (state.get(JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN), 4) & MASK[i]) != 0;
    }
    /// Signed asymmetric stick ranges and unipolar triggers.
    public static float axis(MemorySegment state, GamepadAxis axis) {
        int i = axis.ordinal();
        if (i >= 4) return Byte.toUnsignedInt(state.get(JAVA_BYTE, i + 2)) / 255f;
        short raw = state.get(JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN), 8 + 2L * i);
        float value = raw / (raw < 0 ? 32768f : 32767f);
        return (i & 1) == 0 ? value : -value;
    }
    /// XInput reports only four coarse levels and no charging flag.
    @NotNullByDefault public record Battery(int batteryPercent, boolean charging) {}
    /// Disconnected, wired and unknown devices have no reported capacity.
    public static Battery battery(MemorySegment status) {
        int type = status.get(JAVA_BYTE, 0), level = status.get(JAVA_BYTE, 1);
        return new Battery((type == 2 || type == 3) && level >= 0 && level <= 3 ? Math.round(level * 100f / 3) : -1, false);
    }
}
