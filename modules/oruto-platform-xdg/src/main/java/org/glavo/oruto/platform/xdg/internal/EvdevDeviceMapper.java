package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.lang.foreign.MemorySegment;
import java.util.function.BiConsumer;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.xdg.internal.EvdevProtocol.InputId;

/// SDL index order and kernel-code fallback for one evdev device, delegating to {@link LinuxEvdevGamepadMapper}.
@NotNullByDefault
public final class EvdevDeviceMapper {
    /// Shared pure-Java Linux evdev state mapper.
    private final LinuxEvdevGamepadMapper delegate;

    /// Captures advertised controls without retaining the source segments.
    public EvdevDeviceMapper(InputId id, MemorySegment keyBits, MemorySegment absBits) {
        this.delegate = new LinuxEvdevGamepadMapper(
                id.busType(), id.vendor(), id.product(), id.version(),
                keyBits.toArray(JAVA_BYTE), absBits.toArray(JAVA_BYTE));
    }

    /// Buffers a key transition until SYN_REPORT.
    public void key(int code, boolean down) {
        delegate.key(code, down);
    }

    /// Buffers a calibrated sample or one directional component.
    public void absolute(int code, int value, int min, int max) {
        delegate.absolute(code, value, min, max);
    }

    /// Publishes changed controls at the report boundary.
    public void report(ControllerTransitions transitions, long now, ControllerListener listener) {
        delegate.report(transitions, now, listener);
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
