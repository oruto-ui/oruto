package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.nativeinput.controller.*;
import java.lang.foreign.*;
import java.nio.file.*;
import java.util.*;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.xdg.internal.EvdevProtocol.*;
import static org.glavo.oruto.nativeinput.controller.LinuxEvdevProtocol.*;

/// Nonblocking evdev subscriptions and optional Linux hotplug.
@NotNullByDefault
public final class XDGControllers implements ControllerCapability, AutoCloseable {
    /// Device directory.
    private static final Path ROOT = Path.of("/dev/input");
    /// BSD reverses the ioctl read/write direction bits.
    private static final boolean BSD = XDGCall.bsd();
    /// Nonblocking and close-on-exec flags for Linux inotify_init1.
    private static final int FLAGS = BSD ? 0x100004 : 0x80800;
    /// Portable O_NONBLOCK flag; FD_CLOEXEC is applied via fcntl after open.
    private static final int OPEN_FLAGS = BSD ? 0x4 : 0x800;
    /// Platform writer.
    private final XDGEventLoop loop;
    /// Optional symbols are resolved only when used.
    private final XDGCall api = XDGCall.libc(Map.of("open", "ipi", "fcntl", "iiii", "ioctl", "iilp", "read", "lipl",
            "write", "lipl", "close", "ii", "inotify_init1", "ii", "inotify_add_watch", "iipi"));
    /// Open controllers.
    private final Map<Path, Pad> pads = new LinkedHashMap<>();
    /// Hotplug subscription.
    private int monitor = -1;
    /// Stable connection IDs.
    private long sequence;
    /// Subscriber or idle.
    private @Nullable ControllerListener listener;
    /// Host shutdown latch.
    private boolean closed;

    /// Defers opening devices until subscription.
    public XDGControllers(XDGEventLoop loop) { this.loop = loop; }

    /// Current connected controllers.
    @Override public @Unmodifiable List<ControllerInfo> connectedControllers() {
        return pads.values().stream().map(p -> p.info).toList();
    }

    /// Removes all descriptors and effects when the final listener leaves.
    @Override public void setListener(@Nullable ControllerListener next) {
        loop.check();
        if (closed && next != null) throw new IllegalStateException("Controller host closed");
        boolean start = listener == null;
        listener = next;
        if (next == null) {
            stopMonitor();
            for (var pad : pads.values()) pad.close();
            pads.clear();
        } else if (start) {
            try {
                startMonitor();
                scan();
            } catch (RuntimeException | Error failure) {
                setListener(null);
                throw failure;
            }
        }
    }

    /// Scans existing nodes, including those missed during queue overflow.
    private void scan() {
        try (var paths = Files.list(ROOT)) {
            var files = paths.filter(p -> p.getFileName().toString().matches("event[0-9]+")).sorted().toList();
            for (var old : List.copyOf(pads.keySet())) if (!files.contains(old)) remove(old);
            for (var path : files) attach(path);
        } catch (java.io.IOException | java.io.UncheckedIOException inaccessible) {
            // Display-only containers may have no input directory.
        }
    }

    /// Watches before scanning to avoid losing arrivals during enumeration.
    private void startMonitor() {
        if (BSD || api.find("inotify_init1") == null || api.find("inotify_add_watch") == null) return;
        try (var a = Arena.ofConfined()) {
            monitor = api.i("inotify_init1", FLAGS);
            if (monitor < 0) return;
            if (api.i("inotify_add_watch", monitor, a.allocateFrom(ROOT.toString()), 0x3c4) < 0) stopMonitor();
            else loop.watchFd(monitor, this::hotplug);
        }
    }

    /// Releases the directory watch.
    private void stopMonitor() {
        if (monitor < 0) return;
        loop.unwatchFd(monitor);
        api.i("close", monitor);
        monitor = -1;
    }

    /// Drains node creation, permission changes and removal.
    private void hotplug() {
        try (var a = Arena.ofConfined()) {
            var data = a.allocate(8192, 8);
            while (monitor >= 0) {
                long count = read(monitor, data);
                if (count < 0) return;
                if (count == 0) { stopMonitor(); return; }
                EvdevProtocol.inotify(data.asSlice(0, count), (name, mask) -> {
                    if (name.isEmpty()) scan();
                    else if ((mask & 0x240) != 0) remove(ROOT.resolve(name));
                    else attach(ROOT.resolve(name));
                });
            }
        }
    }

    /// Returns -1 on EAGAIN and zero on EOF or permanent device loss.
    private long read(int fd, MemorySegment data) {
        while (true) {
            long result = api.l("read", fd, data, data.byteSize());
            if (result >= 0) return result;
            int error = XDGCall.errno();
            if (error != 4) return error == (BSD ? 35 : 11) ? -1 : 0;
        }
    }

    /// Issues a typed device request.
    private int ioctl(int fd, long request, MemorySegment arg) {
        return api.i("ioctl", fd, BSD ? request ^ 0xc0000000L : request, arg);
    }

    /// Queries one event capability bitmap.
    private MemorySegment bits(Arena a, int fd, int type, int length) {
        var data = a.allocate(length, 8);
        ioctl(fd, eviocgbit(type, length), data);
        return data;
    }

    /// Probes capabilities before registering a node for input.
    private void attach(Path path) {
        if (listener == null || pads.containsKey(path)) return;
        try (var a = Arena.ofConfined()) {
            var name = a.allocateFrom(path.toString());
            int fd = api.i("open", name, OPEN_FLAGS | 2);
            boolean writable = fd >= 0;
            if (!writable) fd = api.i("open", name, OPEN_FLAGS);
            if (fd < 0) return;
            api.i("fcntl", fd, 2, 1);
            try {
                var events = bits(a, fd, EV_SYN, 8);
                var keys = bits(a, fd, EV_KEY, 96);
                var abs = bits(a, fd, EV_ABS, 8);
                var idData = a.allocate(8, 2);
                if (!isGamepadOrJoystick(events, keys) || ioctl(fd, EVIOCGID, idData) < 0) return;
                var id = parseInputId(idData);
                if (SteamVirtualGamepadDetector.isHiddenBySteamInput(id.vendor(), id.product(),
                        System.getenv("SteamVirtualGamepadInfo"))) return;
                var text = a.allocate(257);
                ioctl(fd, EVIOCGNAME_256, text);
                var label = text.getString(0);
                boolean rumble = writable && testBit(events, EV_FF) && testBit(bits(a, fd, EV_FF, 16), FF_RUMBLE);
                var info = new ControllerInfo(++sequence, label, id.vendor(), id.product(), id.guid(),
                        ControllerKind.GAMEPAD,
                        ControllerGlyphStyle.infer(id.vendor(), id.product(), label,
                                SteamVirtualGamepadDetector.isSteamDeckEnvironment(System.getenv("SteamDeck"))),
                        rumble, false, false, -1, false, "evdev");
                var pad = new Pad(path, fd, info, EvdevProtocol.gamepadMapper(id, keys, abs));
                pad.sync(abs);
                loop.watchFd(fd, pad::drain);
                pads.put(path, pad);
                fd = -1;
                listener.onConnected(info);
                // A window may still be constructing its controller subscription.
                loop.post(() -> {
                    if (listener != null && pads.get(path) == pad) pad.publish();
                });
            } finally {
                if (fd >= 0) api.i("close", fd);
            }
        }
    }

    /// Retires state before announcing loss.
    private void remove(Path path) {
        @Nullable var pad = pads.remove(path);
        if (pad == null) return;
        pad.close();
        if (listener != null) listener.onDisconnected(pad.info.id());
    }

    /// Replaces one timed effect for a writable device.
    @Override public boolean setRumble(long id, float low, float high, int duration) {
        loop.check();
        low = ControllerCapability.strength(low, duration);
        high = ControllerCapability.strength(high, duration);
        for (var pad : pads.values())
            if (pad.info.id() == id && pad.info.hasRumble()) return pad.rumble(low, high, duration);
        return false;
    }

    /// Per-fd calibration and report state.
    @NotNullByDefault
    private final class Pad {
        /// Directory identity.
        final Path path;
        /// Live descriptor.
        final int fd;
        /// Hardware features.
        final ControllerInfo info;
        /// Buffered kernel controls.
        final LinuxEvdevGamepadMapper mapper;
        /// Published values.
        final ControllerTransitions transitions;
        /// Calibration limits.
        final int[] min = new int[64], max = new int[64];
        /// Resynchronization after kernel queue overflow.
        boolean dropped;
        /// Kernel effect identifier or unallocated.
        short effect = -1;
        /// Pending stop cancellation.
        @Nullable Runnable cancel;

        /// Takes ownership after registration.
        Pad(Path path, int fd, ControllerInfo info, LinuxEvdevGamepadMapper mapper) {
            this.path = path;
            this.fd = fd;
            this.info = info;
            this.mapper = mapper;
            transitions = new ControllerTransitions(info.id());
        }

        /// Restores absolute positions and button state at attachment or after SYN_DROPPED.
        void sync(MemorySegment abs) {
            try (var a = Arena.ofConfined()) {
                var data = a.allocate(96, 8);
                if (ioctl(fd, EVIOCGKEY_96, data) >= 0)
                    for (int i = 256; i < 768; i++) mapper.key(i, testBit(data, i));
                for (int i = 0; i < 64; i++) {
                    if (!testBit(abs, i) || ioctl(fd, eviocgabs(i), data) < 0) continue;
                    var axis = parseAbsInfo(data);
                    min[i] = axis.min();
                    max[i] = axis.max();
                    mapper.absolute(i, axis.value(), axis.min(), axis.max());
                }
            }
        }

        /// Dispatches a complete input report.
        void publish() {
            if (listener != null) mapper.report(transitions, System.nanoTime(), listener);
        }

        /// Drains all available reports, stopping on reentrant removal.
        void drain() {
            try (var a = Arena.ofConfined()) {
                var data = a.allocate(64 * INPUT_EVENT_BYTES, 8);
                while (pads.get(path) == this) {
                    long count = read(fd, data);
                    if (count < 0) return;
                    if (count == 0) { remove(path); return; }
                    for (long i = 0; i + INPUT_EVENT_BYTES <= count; i += INPUT_EVENT_BYTES) {
                        var e = parseInputEvent(data.asSlice(i, INPUT_EVENT_BYTES), true);
                        int code = e.code();
                        if (e.type() == EV_SYN && code == SYN_DROPPED) dropped = true;
                        if (e.type() == EV_SYN && code == SYN_REPORT) {
                            if (dropped) sync(bits(a, fd, EV_ABS, 8));
                            dropped = false;
                            publish();
                            if (pads.get(path) != this) return;
                        } else if (!dropped && e.type() == EV_KEY) mapper.key(code, e.value() != 0);
                        else if (!dropped && e.type() == EV_ABS && code < 64)
                            mapper.absolute(code, e.value(), min[code], max[code]);
                    }
                }
            }
        }

        /// Uploads and starts the effect, replacing the previous deadline.
        boolean rumble(float low, float high, int duration) {
            if (duration == 0 || low == 0 && high == 0) return stop();
            try (var a = Arena.ofConfined()) {
                var data = a.allocate(FF_EFFECT_BYTES, 8);
                encodeRumbleEffect(data, effect, low, high, duration);
                if (ioctl(fd, EVIOCSFF, data) < 0) return false;
                effect = data.get(JAVA_SHORT, 2);
                encodePlayEvent(data, effect, (int) ((duration + 32766L) / 32767));
                if (api.l("write", fd, data, INPUT_EVENT_BYTES) != INPUT_EVENT_BYTES) return false;
                if (cancel != null) cancel.run();
                cancel = loop.scheduleAt(System.nanoTime() + duration * 1_000_000L, this::stop);
                return true;
            }
        }

        /// Cancels outstanding playback.
        boolean stop() {
            if (cancel != null) cancel.run();
            cancel = null;
            if (effect < 0) return true;
            try (var a = Arena.ofConfined()) {
                var data = a.allocate(INPUT_EVENT_BYTES, 8);
                encodePlayEvent(data, effect, 0);
                return api.l("write", fd, data, INPUT_EVENT_BYTES) == INPUT_EVENT_BYTES;
            }
        }

        /// EVIOCRMFF takes the effect number directly in the variadic argument slot.
        void close() {
            loop.unwatchFd(fd);
            try {
                stop();
                if (effect >= 0) api.i("ioctl", fd, BSD ? 0x20004581L : EVIOCRMFF, MemorySegment.ofAddress(effect));
            } finally { api.i("close", fd); }
        }
    }

    /// Releases all subscriptions before the display loop closes.
    @Override public void close() { setListener(null); closed = true; }
}
