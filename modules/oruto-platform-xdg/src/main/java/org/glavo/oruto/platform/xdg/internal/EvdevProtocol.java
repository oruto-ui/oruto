package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.nativeinput.controller.*;
import java.lang.foreign.MemorySegment;
import java.util.function.BiConsumer;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.nativeinput.controller.LinuxEvdevProtocol.*;

/// XDG force feedback, controller setup and hotplug records.
@NotNullByDefault
public final class EvdevProtocol {
    /// Force feedback upload and removal.
    public static final long EVIOCSFF = 0x40304580L, EVIOCRMFF = 0x40044581L;
    /// LP64 record sizes and dual-motor effect type.
    public static final int FF_EFFECT_BYTES = 48, FF_RUMBLE = 0x50;
    /// Static codec only.
    private EvdevProtocol() {}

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
