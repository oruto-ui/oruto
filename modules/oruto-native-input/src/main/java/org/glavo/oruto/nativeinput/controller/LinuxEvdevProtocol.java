package org.glavo.oruto.nativeinput.controller;

import org.glavo.oruto.spi.controller.*;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.*;

/// Linux evdev capability queries and native-order record decoding.
@NotNullByDefault
public final class LinuxEvdevProtocol {
    /// Event types for synchronization, keys, relative and absolute axes, and force feedback.
    public static final int EV_SYN = 0, EV_KEY = 1, EV_REL = 2, EV_ABS = 3, EV_FF = 21;
    /// End of a report and loss of synchronization.
    public static final int SYN_REPORT = 0, SYN_DROPPED = 3;
    /// Relative dial axis.
    public static final int REL_DIAL = 7;
    /// First joystick and gamepad buttons.
    public static final int BTN_TRIGGER = 0x120, BTN_SOUTH = 0x130;
    /// Identity and name requests.
    public static final long EVIOCGID = 0x80084502L, EVIOCGNAME_256 = 0x81004506L;
    /// Requests the current 768-bit key state.
    public static final long EVIOCGKEY_96 = 0x80604518L;
    /// Size of a 64-bit input_event.
    public static final int INPUT_EVENT_BYTES = 24;
    /// Size of input_absinfo, including fuzz, flat and resolution.
    public static final int INPUT_ABSINFO_BYTES = 24;

    /// Static codec only.
    private LinuxEvdevProtocol() {}

    /// Requests a capability bitmap of the given byte length.
    public static long eviocgbit(int type, int length) {
        return 0x80004520L | ((long) length << 16) | type;
    }

    /// Requests calibration and current value.
    public static long eviocgabs(int axis) {
        return 0x80184540L + axis;
    }

    /// Tests a capability bit, treating missing bits as clear.
    public static boolean testBit(MemorySegment bitmap, int bit) {
        return bit >= 0 && bit / 8 < bitmap.byteSize() && (bitmap.get(JAVA_BYTE, bit / 8) & 1 << (bit & 7)) != 0;
    }

    /// Filters unrelated devices using the event and key bitmaps.
    public static boolean isGamepadOrJoystick(MemorySegment events, MemorySegment keys) {
        return testBit(events, EV_KEY) && (testBit(keys, BTN_SOUTH) || testBit(keys, BTN_TRIGGER));
    }

    /// Unsigned hardware and firmware identifiers.
    @NotNullByDefault
    public record InputId(int busType, int vendor, int product, int version) {
        /// SDL hardware key.
        public String guid() { return GameControllerDB.sdlGuid(busType, vendor, product, version); }
    }

    /// Unsigned 16-bit field.
    private static int word(MemorySegment data, int offset) {
        return Short.toUnsignedInt(data.get(JAVA_SHORT_UNALIGNED, offset));
    }

    /// Reads the eight bytes of an input_id.
    public static InputId parseInputId(MemorySegment data) {
        return new InputId(word(data, 0), word(data, 2), word(data, 4), word(data, 6));
    }

    /// Event payload without the kernel wall clock.
    @NotNullByDefault
    public record InputEvent(int type, int code, int value) {}

    /// Returns the size of input_event for the selected ABI.
    public static int inputEventBytes(boolean sixtyFourBit) {
        return sixtyFourBit ? INPUT_EVENT_BYTES : 16;
    }

    /// Reads one input_event after its ABI-dependent timestamp.
    public static InputEvent parseInputEvent(MemorySegment data, boolean sixtyFourBit) {
        int offset = inputEventBytes(sixtyFourBit) - 8;
        return new InputEvent(word(data, offset), word(data, offset + 2), data.get(JAVA_INT_UNALIGNED, offset + 4));
    }

    /// Current position and calibration of an absolute axis.
    @NotNullByDefault
    public record AbsInfo(int value, int min, int max) {}

    /// Reads the first three fields of input_absinfo.
    public static AbsInfo parseAbsInfo(MemorySegment data) {
        return new AbsInfo(data.get(JAVA_INT_UNALIGNED, 0), data.get(JAVA_INT_UNALIGNED, 4),
                data.get(JAVA_INT_UNALIGNED, 8));
    }

    /// Normalizes signed or unsigned device ranges to `[-1, 1]`, or zero for an invalid range.
    public static float normalizeAbs(int value, int min, int max) {
        return max <= min ? 0 : (float) Math.clamp(2d * (value - (double) min) / (max - (double) min) - 1, -1, 1);
    }

    /// Converts two kernel hat axes to SDL compass bits.
    public static int hatMaskFromAxes(int x, int y) {
        return (y < 0 ? 1 : y > 0 ? 4 : 0) | (x > 0 ? 2 : x < 0 ? 8 : 0);
    }
}
