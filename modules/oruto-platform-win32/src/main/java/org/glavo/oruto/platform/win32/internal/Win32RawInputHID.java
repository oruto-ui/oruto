package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.nativeinput.controller.*;
import java.lang.foreign.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.win32.internal.Call.*;

/// Mailbox subscription for joystick and gamepad HID collections.
@NotNullByDefault
final class Win32RawInputHID {
    /// HID parser success status.
    private static final int OK = 0x110000;
    /// Entry size passed to RegisterRawInputDevices.
    private static final int DEVICE = (int) Win32ABI.CURRENT.rawDevice.byteSize();
    /// Entry size passed to GetRawInputDeviceList.
    private static final int ENTRY = (int) Win32ABI.CURRENT.rawList.byteSize();
    /// Prefix before RAWHID report dimensions.
    private static final int HEADER = (int) Win32ABI.CURRENT.rawHeader.byteSize();
    /// Device handle to retained descriptor.
    private final Map<Long, Pad> pads = new LinkedHashMap<>();
    /// Active subscription.
    private @Nullable ControllerListener listener;
    /// IDs above the XInput slot range.
    private long sequence = 100;

    /// True after both usage registrations succeed.
    boolean registered() { return listener != null; }

    /// Adds the active HID devices in connection order.
    void collect(List<ControllerInfo> result) {
        for (var pad : pads.values()) result.add(pad.info);
    }

    /// Installs or removes the process's two game controller usage registrations.
    private boolean register(MemorySegment target) {
        try (var arena = Arena.ofConfined()) {
            var entries = arena.allocate(Win32ABI.CURRENT.rawDevice, 2);
            for (int i = 0; i < 2; i++) {
                int p = i * DEVICE;
                entries.set(JAVA_SHORT, p, (short) 1);
                entries.set(JAVA_SHORT, p + 2, (short) (4 + i));
                entries.set(JAVA_INT, p + 4, target.address() == 0 ? 1 : 0x2100);
                entries.set(ADDRESS, p + 8, target);
            }
            if (RegisterRawInputDevices.number(entries, 2, DEVICE) != 0) return true;
            if (target.address() == 0) return false;
            // XP accepts INPUTSINK but predates DEVNOTIFY.
            entries.set(JAVA_INT, 4, 0x100);
            entries.set(JAVA_INT, DEVICE + 4, 0x100);
            return RegisterRawInputDevices.number(entries, 2, DEVICE) != 0;
        }
    }

    /// Enumerates existing pads after enabling device notifications.
    void start(MemorySegment mailbox, ControllerListener next) {
        if (listener != null) { listener = next; return; }
        if (!HidP_GetCaps.available() || !HidP_GetButtonCaps.available() || !HidP_GetValueCaps.available()
                || !HidP_GetUsages.available() || !HidP_GetUsageValue.available() || !register(mailbox)) return;
        listener = next;
        try (var a = Arena.ofConfined()) {
            var count = a.allocate(JAVA_INT);
            if (GetRawInputDeviceList.number(NULL, count, ENTRY) < 0 || count.get(JAVA_INT, 0) <= 0) return;
            var list = a.allocate(Win32ABI.CURRENT.rawList, count.get(JAVA_INT, 0));
            int size = GetRawInputDeviceList.number(list, count, ENTRY);
            for (int i = 0; i < size && listener == next; i++)
                if (list.get(JAVA_INT, i * (long) ENTRY + Win32ABI.CURRENT.ptrSize) == 2) attach(list.get(ADDRESS, i * (long) ENTRY));
        }
    }

    /// Releases registrations before retiring all retained descriptors.
    boolean stop() {
        if (listener == null) return true;
        listener = null;
        boolean removed = register(NULL);
        for (var pad : pads.values()) pad.arena.close();
        pads.clear();
        return removed;
    }

    /// Reads a bounded variable-size device property.
    private static MemorySegment property(Arena a, MemorySegment handle, int code, int unit) {
        var size = a.allocate(JAVA_INT);
        if (GetRawInputDeviceInfoW.number(handle, code, NULL, size) < 0) return NULL;
        int count = size.get(JAVA_INT, 0);
        if (count <= 0 || count > 1 << 20) return NULL;
        var data = a.allocate((count + 1L) * unit, 8);
        return GetRawInputDeviceInfoW.number(handle, code, data, size) < 0 ? NULL : data;
    }

    /// Ignores duplicates, unsupported collections and devices removed mid-query.
    private void attach(MemorySegment handle) {
        if (pads.containsKey(handle.address()) || listener == null) return;
        var arena = Arena.ofConfined();
        try {
            var info = arena.allocate(32, 4);
            info.set(JAVA_INT, 0, 32);
            if (GetRawInputDeviceInfoW.number(handle, 0x2000000b, info, arena.allocateFrom(JAVA_INT, 32)) < 0) return;
            var path = property(arena, handle, 0x20000007, 2);
            if (path.address() == 0) return;
            @Nullable var device = Win32HIDMapper.device(info, path.getString(0, StandardCharsets.UTF_16LE),
                    System.getenv("SteamVirtualGamepadInfo"));
            if (device == null) return;
            var data = property(arena, handle, 0x20000005, 1);
            var caps = arena.allocate(64, 4);
            if (data.address() == 0 || HidP_GetCaps.number(data, caps) != OK) return;
            var pad = new Pad(sequence++, arena, data, caps, device);
            pads.put(handle.address(), pad);
            listener.onConnected(pad.info);
        } finally {
            if (!pads.containsKey(handle.address()) && arena.scope().isAlive()) arena.close();
        }
    }

    /// Handles arrival, removal and multi-report WM_INPUT packets.
    void dispatch(int message, long action, long value) {
        if (listener == null) return;
        if (message == 0xfe) {
            if (action == 1) attach(MemorySegment.ofAddress(value));
            if (action == 2) {
                @Nullable var pad = pads.remove(value);
                if (pad != null) {
                    pad.arena.close();
                    listener.onDisconnected(pad.info.id());
                }
            }
            return;
        }
        try (var a = Arena.ofConfined()) {
            var size = a.allocate(JAVA_INT);
            var input = MemorySegment.ofAddress(value);
            if (GetRawInputData.number(input, 0x10000003, NULL, size, HEADER) < 0) return;
            int bytes = size.get(JAVA_INT, 0);
            if (bytes < HEADER + 8 || bytes > 1 << 24) return;
            var raw = a.allocate(bytes, 8);
            if (GetRawInputData.number(input, 0x10000003, raw, size, HEADER) != bytes || raw.get(JAVA_INT, 0) != 2) return;
            @Nullable var pad = pads.get(raw.get(ADDRESS, 8).address());
            int stride = raw.get(JAVA_INT, HEADER), count = raw.get(JAVA_INT, HEADER + 4);
            if (pad == null || stride <= 0 || count <= 0 || count > (bytes - HEADER - 8) / stride) return;
            for (int i = 0; i < count && listener != null && pad.arena.scope().isAlive(); i++)
                pad.read(raw.asSlice(HEADER + 8L + i * stride, stride), stride, listener);
        }
    }

    /// Per-collection descriptor and reusable input buffers.
    @NotNullByDefault
    private static final class Pad {
        /// Descriptor lifetime.
        final Arena arena;
        /// Public device metadata.
        final ControllerInfo info;
        /// HID preparsed data.
        final MemorySegment data;
        /// Usage array and result scratch.
        final MemorySegment usages, result;
        /// Digital report support.
        final boolean hasButtons;
        /// Generic Desktop fields.
        final @Unmodifiable List<Win32HIDMapper.Value> fields;
        /// SDL bindings.
        final GameControllerDB.Mapping mapping;
        /// Last published values.
        final ControllerTransitions transitions;
        /// One-based HID usages converted to zero-based indices.
        final boolean[] buttons = new boolean[256];
        /// Generic desktop axes, with triggers at rest.
        final float[] axes = new float[8];
        /// Primary directional hat.
        final int[] hats = new int[1];

        /// Queries available input reports once.
        Pad(long id, Arena arena, MemorySegment data, MemorySegment caps, Win32HIDMapper.Device device) {
            this.arena = arena;
            this.data = data;
            mapping = device.mapping();
            transitions = new ControllerTransitions(id);
            info = new ControllerInfo(id, mapping.name(), device.vendor(), device.product(),
                    GameControllerDB.sdlGuid(3, device.vendor(), device.product(), device.version()),
                    ControllerKind.GAMEPAD,
                    ControllerGlyphStyle.infer(device.vendor(), device.product(), mapping.name(), false),
                    false, false, false, -1, false, "rawinput-hid");
            usages = arena.allocate(512, 2);
            result = arena.allocate(JAVA_INT);
            hasButtons = caps(caps, 46, HidP_GetButtonCaps).byteSize() != 0;
            fields = Win32HIDMapper.values(caps(caps, 48, HidP_GetValueCaps));
            for (var axis : List.of(GamepadAxis.LEFT_TRIGGER, GamepadAxis.RIGHT_TRIGGER))
                if (mapping.axes().get(axis) instanceof GameControllerDB.AxisBinding b) axes[b.index()] = -1;
        }

        /// Each capability occupies 72 bytes on both ABIs.
        MemorySegment caps(MemorySegment caps, int offset, Call call) {
            int n = Short.toUnsignedInt(caps.get(JAVA_SHORT, offset));
            if (n == 0) return NULL;
            var entries = arena.allocate(n * 72L, 4);
            var length = arena.allocateFrom(JAVA_SHORT, (short) n);
            if (call.number(0, entries, length, data) != OK) return NULL;
            return entries.asSlice(0, 72L * Short.toUnsignedInt(length.get(JAVA_SHORT, 0)));
        }

        /// Preserves fields belonging to other report IDs.
        void read(MemorySegment report, int bytes, ControllerListener listener) {
            result.set(JAVA_INT, 0, buttons.length);
            if (hasButtons && HidP_GetUsages.number(0, (short) 9, (short) 0, usages, result, data, report, bytes) == OK) {
                Arrays.fill(buttons, false);
                for (int i = 0; i < result.get(JAVA_INT, 0); i++) {
                    int usage = usages.getAtIndex(JAVA_SHORT, i);
                    if (usage > 0 && usage <= buttons.length) buttons[usage - 1] = true;
                }
            }
            for (var field : fields) {
                if (HidP_GetUsageValue.number(0, (short) 1, field.link(), field.usage(), result, data, report, bytes) != OK)
                    continue;
                int value = result.get(JAVA_INT, 0);
                if (field.usage() == 57) hats[0] = Win32HIDMapper.hat(value, field.min(), field.max());
                else axes[field.usage() - 48] = field.normalize(value);
            }
            transitions.report(mapping, buttons, axes, hats, System.nanoTime(), listener);
        }
    }
}
