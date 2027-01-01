package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.lang.foreign.MemorySegment;
import java.util.function.BiConsumer;
import static java.lang.foreign.ValueLayout.*;

/// LP64 input_event, ioctl requests and force feedback records.
@NotNullByDefault
public final class EvdevProtocol {
    /// Event types.
    public static final int EV_SYN = 0, EV_KEY = 1, EV_ABS = 3, EV_FF = 21;
    /// Identity and name requests.
    public static final long EVIOCGID = 0x80084502L, EVIOCGNAME_256 = 0x81004506L;
    /// Force feedback upload and removal.
    public static final long EVIOCSFF = 0x40304580L, EVIOCRMFF = 0x40044581L;
    /// LP64 record sizes and dual-motor effect type.
    public static final int INPUT_EVENT_BYTES = 24, FF_EFFECT_BYTES = 48, FF_RUMBLE = 0x50;
    /// Static codec only.
    private EvdevProtocol() {}

    /// Requests a capability bitmap.
    public static long eviocgbit(int type, int length) { return 0x80004520L | ((long) length << 16) | type; }
    /// Requests calibration and current value.
    public static long eviocgabs(int axis) { return 0x80184540L + axis; }
    /// Treats missing bits as clear.
    public static boolean testBit(MemorySegment bitmap, int bit) {
        return bit >= 0 && bit / 8 < bitmap.byteSize() && (bitmap.get(JAVA_BYTE, bit / 8) & 1 << (bit & 7)) != 0;
    }

    /// Filters unrelated input devices before reading any events.
    public static boolean isGamepadOrJoystick(MemorySegment events, MemorySegment keys, MemorySegment abs) {
        return testBit(events, EV_KEY) && (testBit(keys, 0x130) || testBit(keys, 0x120));
    }

    /// Hardware and firmware identity.
    @NotNullByDefault public record InputId(int busType, int vendor, int product, int version) {
        /// SDL hardware key.
        public String guid() { return GameControllerDb.sdlGuid(busType, vendor, product, version); }
    }

    /// Unsigned 16-bit field.
    private static int word(MemorySegment s, int offset) {
        return Short.toUnsignedInt(s.get(JAVA_SHORT_UNALIGNED, offset));
    }
    /// Reads input_id.
    public static InputId parseInputId(MemorySegment s) {
        return new InputId(word(s, 0), word(s, 2), word(s, 4), word(s, 6));
    }
    /// Event payload without the kernel wall clock.
    @NotNullByDefault public record InputEvent(int type, int code, int value) {}
    /// Reads one input_event.
    public static InputEvent parseInputEvent(MemorySegment s) {
        return new InputEvent(word(s, 16), word(s, 18), s.get(JAVA_INT_UNALIGNED, 20));
    }
    /// Normalizes signed or unsigned device ranges.
    public static float normalizeAbs(int value, int min, int max) {
        return max <= min ? 0 : (float) Math.clamp(2d * (value - (double) min) / (max - (double) min) - 1, -1, 1);
    }
    /// Converts two kernel axes to SDL compass bits.
    public static int hatMaskFromAxes(int x, int y) {
        return (y < 0 ? 1 : y > 0 ? 4 : 0) | (x > 0 ? 2 : x < 0 ? 8 : 0);
    }
    /// Packs a dual-motor effect with a bounded replay length.
    public static void encodeRumbleEffect(MemorySegment dst, short id, float low, float high, int duration) {
        dst.asSlice(0, FF_EFFECT_BYTES).fill((byte) 0);
        dst.set(JAVA_SHORT_UNALIGNED, 0, (short) FF_RUMBLE);
        dst.set(JAVA_SHORT_UNALIGNED, 2, id);
        dst.set(JAVA_SHORT_UNALIGNED, 10, (short) Math.min(duration, 0x7fff));
        dst.set(JAVA_SHORT_UNALIGNED, 16, (short) Math.round(ControllerCapability.strength(low, duration) * 65535));
        dst.set(JAVA_SHORT_UNALIGNED, 18, (short) Math.round(ControllerCapability.strength(high, duration) * 65535));
    }
    /// Packs an EV_FF start or stop.
    public static void encodePlayEvent(MemorySegment dst, short id, int count) {
        dst.asSlice(0, INPUT_EVENT_BYTES).fill((byte) 0);
        dst.set(JAVA_SHORT_UNALIGNED, 16, (short) EV_FF);
        dst.set(JAVA_SHORT_UNALIGNED, 18, id);
        dst.set(JAVA_INT_UNALIGNED, 20, count);
    }

    /// Captures the advertised controls without retaining the native bitmaps.
    public static LinuxEvdevGamepadMapper gamepadMapper(InputId id, MemorySegment keyBits, MemorySegment absBits) {
        return new LinuxEvdevGamepadMapper(id.busType(), id.vendor(), id.product(), id.version(),
                keyBits.toArray(JAVA_BYTE), absBits.toArray(JAVA_BYTE));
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
