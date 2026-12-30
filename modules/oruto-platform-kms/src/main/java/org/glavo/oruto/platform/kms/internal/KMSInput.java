package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.spi.surface.*;
import java.io.IOException;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.kms.internal.KMSCall.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Path-based libinput adapter for Linux or FreeBSD evdev devices with Linux `inotify` hotplug.
@NotNullByDefault
public final class KMSInput implements AutoCloseable {
    /// Linux `inotify` event bits watched on `/dev/input`.
    public static final int IN_MOVED_FROM = 0x00000040;
    /// Linux `inotify` event bit for files moved into `/dev/input`.
    public static final int IN_MOVED_TO = 0x00000080;
    /// Linux `inotify` event bit for newly created device nodes.
    public static final int IN_CREATE = 0x00000100;
    /// Linux `inotify` event bit for removed device nodes.
    public static final int IN_DELETE = 0x00000200;
    /// Combined `inotify` mask for `/dev/input` hotplug notifications.
    public static final int IN_HOTPLUG_MASK = IN_CREATE | IN_DELETE | IN_MOVED_TO | IN_MOVED_FROM;
    /// Strict evdev node name matcher.
    private static final Pattern EVENT_NODE = Pattern.compile("^event[0-9]+$");

    /// Parsed `/dev/input` device arrival or removal notification.
    @NotNullByDefault
    public record HotplugEvent(String deviceName, boolean added) {}

    /// Owning arena for native device path strings and `inotify` read buffer.
    private final Arena arena;
    /// Restricted device opener.
    private final KMSSession session;
    /// Layout and modifier state.
    private final KMSKeyboard keyboard;
    /// Mouse and contact coordinates.
    private final KMSPointerState pointer;
    /// Physical to logical conversion.
    private final float scale;
    /// Physical display width.
    private final int width;
    /// Physical display height.
    private final int height;
    /// Rotated logical viewport width.
    private final float logicalWidth;
    /// Rotated logical viewport height.
    private final float logicalHeight;
    /// Active display rotation used to invert raw touch/pointer coordinates.
    private final SurfaceRotation rotation;
    /// Affine touch calibration applied before display rotation.
    private final KMSTouchCalibration calibration;
    /// Native input context or NULL when optional input is absent.
    private MemorySegment context = NULL;
    /// Attached evdev node names (`"eventN"`) mapped to `libinput_device*`.
    private final Map<String, MemorySegment> attachedDevices = new HashMap<>();
    /// Linux `inotify` descriptor watching `/dev/input`, or `-1` when unavailable.
    private int inotifyFd = -1;
    /// Optional sibling rotary/remote evdev reader sharing `/dev/input` hotplug notifications.
    private @Nullable KMSRotaryAndRemoteInput rotaryInput;
    /// Reusable buffer for draining `inotify_event` records.
    private final MemorySegment hotplugBuffer;

    /// Enumerates only evdev event nodes, requests access through the seat, and arms `inotify` on Linux.
    KMSInput(Arena arena, KMSSession session, KMSScanout scanout) {
        this.arena = arena;
        this.session = session;
        scale = scanout.display.selection.scale();
        width = scanout.width;
        height = scanout.height;
        rotation = scanout.display.rotation;
        calibration = KMSTouchCalibration.fromEnvironment();
        int renderedWidth = rotation.swapsAxes() ? height : width;
        int renderedHeight = rotation.swapsAxes() ? width : height;
        logicalWidth = renderedWidth / scale;
        logicalHeight = renderedHeight / scale;
        pointer = new KMSPointerState(logicalWidth, logicalHeight);
        keyboard = new KMSKeyboard(arena);
        hotplugBuffer = arena.allocate(4096);
        if (!Library.INPUT.available()) return;
        var callbacks = arena.allocate(ADDRESS, 2);
        callbacks.set(ADDRESS, 0, callback(arena, MethodHandles.lookup(), this, "openRestricted", OPEN));
        callbacks.set(ADDRESS, 8, callback(arena, MethodHandles.lookup(), this, "closeRestricted", CLOSE));
        context = libinput_path_create_context.pointer(callbacks, NULL);
        if (context.address() == 0) return;
        try (var paths = Files.newDirectoryStream(Path.of("/dev/input"), "event[0-9]*")) {
            for (var path : paths) {
                attachDevice(path.getFileName().toString());
            }
        } catch (IOException | DirectoryIteratorException ignored) {
            // A display-only console needs no input devices.
        }
        initHotplug();
    }

    /// Arms a nonblocking close-on-exec `inotify` watch on `/dev/input` when running on Linux.
    private void initHotplug() {
        if (KMSOperatingSystem.current() != KMSOperatingSystem.LINUX
                || !inotify_init1.bound() || !inotify_add_watch.bound()) {
            return;
        }
        int fd = inotify_init1.result(KMSOperatingSystem.LINUX.nonblock | KMSOperatingSystem.LINUX.cloexec);
        if (fd < 0) return;
        int wd = inotify_add_watch.result(fd, arena.allocateFrom("/dev/input"), IN_HOTPLUG_MASK);
        if (wd < 0) {
            KMSCall.close.result(fd);
            return;
        }
        inotifyFd = fd;
    }

    /// Adds an evdev node to `libinput`, ignoring duplicates and open failures cleanly.
    private void attachDevice(String nodeName) {
        if (context.address() == 0 || !EVENT_NODE.matcher(nodeName).matches() || attachedDevices.containsKey(nodeName)) {
            return;
        }
        try (var local = Arena.ofConfined()) {
            var device = libinput_path_add_device.pointer(context, local.allocateFrom("/dev/input/" + nodeName));
            if (device.address() != 0) {
                attachedDevices.put(nodeName, device);
            }
        }
    }

    /// Removes a previously attached evdev node from `libinput`.
    private void detachDevice(String nodeName) {
        @Nullable var device = attachedDevices.remove(nodeName);
        if (device != null && context.address() != 0 && libinput_path_remove_device.bound()) {
            libinput_path_remove_device.run(device);
        }
    }

    /// Parses Linux `inotify_event` records from `buffer[0..bytesRead)`, keeping only `event[0-9]+` nodes.
    public static @Unmodifiable List<HotplugEvent> parseInotifyEvents(MemorySegment buffer, int bytesRead) {
        if (bytesRead < 16 || bytesRead > buffer.byteSize()) {
            return List.of();
        }
        var events = new ArrayList<HotplugEvent>();
        int offset = 0;
        while (offset + 16 <= bytesRead) {
            int mask = buffer.get(JAVA_INT_UNALIGNED, offset + 4L);
            int nameLen = buffer.get(JAVA_INT_UNALIGNED, offset + 12L);
            if (nameLen < 0 || offset + 16L + nameLen > bytesRead) {
                break;
            }
            if (nameLen > 0) {
                int len = 0;
                while (len < nameLen && buffer.get(JAVA_BYTE, offset + 16L + len) != 0) {
                    len++;
                }
                String name = new String(buffer.asSlice(offset + 16L, len).toArray(JAVA_BYTE), StandardCharsets.UTF_8);
                if (EVENT_NODE.matcher(name).matches()) {
                    if ((mask & (IN_CREATE | IN_MOVED_TO)) != 0) {
                        events.add(new HotplugEvent(name, true));
                    } else if ((mask & (IN_DELETE | IN_MOVED_FROM)) != 0) {
                        events.add(new HotplugEvent(name, false));
                    }
                }
            }
            offset += 16 + nameLen;
        }
        return List.copyOf(events);
    }

    /// Applies affine calibration first and then the inverse display rotation to normalized coordinates.
    public static Point mapNormalizedInput(float normX, float normY, float logicalWidth, float logicalHeight,
                                           KMSTouchCalibration calibration, SurfaceRotation rotation) {
        var calibrated = calibration.apply(normX, normY);
        return rotation.mapNormalizedInputToLogical(calibrated.x(), calibrated.y(), logicalWidth, logicalHeight);
    }

    /// Converts failed opens to a negative errno as required by libinput.
    private int openRestricted(MemorySegment path, int flags, MemorySegment user) {
        try {
            int fd = session.openDevice(path, flags);
            return fd < 0 ? -13 : fd;
        } catch (Throwable ignored) { return -13; }
    }

    /// Closes both local and broker descriptors without unwinding through C.
    private void closeRestricted(int fd, MemorySegment user) {
        try { session.release(fd); } catch (Throwable ignored) { /* Upcall boundary. */ }
    }

    /// Descriptor for the platform poll set.
    int fd() { return context.address() == 0 ? -1 : libinput_get_fd.result(context); }

    /// Linux `inotify` descriptor for `/dev/input` hotplug, or `-1` when unavailable.
    int hotplugFd() { return context.address() == 0 ? -1 : inotifyFd; }

    /// Attaches the sibling rotary/remote reader so `/dev/input` hotplug fans out cleanly.
    void setRotaryAndRemoteInput(@Nullable KMSRotaryAndRemoteInput rotaryInput) {
        this.rotaryInput = rotaryInput;
    }

    /// Reads pending `inotify` notifications and dynamically attaches or detaches evdev devices.
    void dispatchHotplug() {
        if (inotifyFd < 0 || context.address() == 0) return;
        while (true) {
            long n = read.length(inotifyFd, hotplugBuffer, hotplugBuffer.byteSize());
            if (n <= 0) return;
            for (var event : parseInotifyEvents(hotplugBuffer, (int) n)) {
                if (event.added()) {
                    attachDevice(event.deviceName());
                    if (rotaryInput != null) rotaryInput.onNodeAdded(event.deviceName());
                } else {
                    detachDevice(event.deviceName());
                    if (rotaryInput != null) rotaryInput.detachNode(event.deviceName());
                }
            }
        }
    }

    /// Drains one dispatch batch, including device notifications.
    void dispatch(KMSWindowSurface window) {
        if (context.address() == 0) return;
        if (libinput_dispatch.result(context) < 0) throw new IllegalStateException("libinput dispatch failed");
        while (true) {
            var event = libinput_get_event.pointer(context);
            if (event.address() == 0) return;
            try {
                int type = libinput_event_get_type.result(event);
                if (type == 300) key(window, libinput_event_get_keyboard_event.pointer(event));
                else if (type >= 400 && type <= 403) mouse(window, type, libinput_event_get_pointer_event.pointer(event));
                else if (type >= 500 && type <= 503) touch(window, type, libinput_event_get_touch_event.pointer(event));
            } finally {
                libinput_event_destroy.run(event);
            }
        }
    }

    /// Routes system chords before delivering ordinary keys.
    private void key(KMSWindowSurface window, MemorySegment event) {
        int scan = libinput_event_keyboard_get_key.result(event);
        boolean down = libinput_event_keyboard_get_key_state.result(event) != 0;
        var key = keyboard.key(scan, down);
        if (down && (keyboard.mods & 6) == 6) {
            if (scan == 14) {
                window.listener.onCloseRequested();
                return;
            }
            if (key.virtualKeyCode() >= 112 && key.virtualKeyCode() <= 123 && session.fd() >= 0) {
                session.switchTo(key.virtualKeyCode() - 111);
                return;
            }
        }
        window.listener.onKeyEvent(key);
    }

    /// Uses the legacy axis event once, ignoring duplicate high-resolution scroll reports.
    private void mouse(KMSWindowSurface window, int type, MemorySegment e) {
        var sample = switch (type) {
            case 400 -> {
                var delta = rotation.rotateRelativeDelta(
                        (float) (libinput_event_pointer_get_dx.decimal(e) / scale),
                        (float) (libinput_event_pointer_get_dy.decimal(e) / scale));
                yield pointer.relative(delta.x(), delta.y(), keyboard.mods);
            }
            case 401 -> {
                float nx = (float) (libinput_event_pointer_get_absolute_x_transformed.decimal(e, width) / width);
                float ny = (float) (libinput_event_pointer_get_absolute_y_transformed.decimal(e, height) / height);
                var logical = mapNormalizedInput(nx, ny, logicalWidth, logicalHeight, calibration, rotation);
                yield pointer.absolute(logical.x(), logical.y(), keyboard.mods);
            }
            case 402 -> pointer.button(libinput_event_pointer_get_button.result(e),
                    libinput_event_pointer_get_button_state.result(e) != 0, keyboard.mods);
            default -> pointer.scroll(axis(e, 1), axis(e, 0), keyboard.mods,
                    libinput_event_pointer_get_axis_source.bound() ? libinput_event_pointer_get_axis_source.result(e) : 0);
        };
        if (sample.action() == HostPointerAction.MOVE) {
            int rx = (int) (sample.logicalX() * scale);
            int ry = (int) (sample.logicalY() * scale);
            int px = switch (rotation) {
                case DEGREES_0 -> rx;
                case DEGREES_90 -> width - 1 - ry;
                case DEGREES_180 -> width - 1 - rx;
                case DEGREES_270 -> ry;
            };
            int py = switch (rotation) {
                case DEGREES_0 -> ry;
                case DEGREES_90 -> rx;
                case DEGREES_180 -> height - 1 - ry;
                case DEGREES_270 -> height - 1 - rx;
            };
            window.scanout.move(px, py);
        }
        window.listener.onPointerEvent(sample);
    }

    /// Reads only reported axes.
    private static double axis(MemorySegment event, int axis) {
        return libinput_event_pointer_has_axis.result(event, axis) != 0
                ? libinput_event_pointer_get_axis_value.decimal(event, axis) : 0;
    }

    /// Uses seat-wide slots to distinguish contacts from multiple touchscreens.
    private void touch(KMSWindowSurface window, int type, MemorySegment e) {
        var action = switch (type) {
            case 500 -> HostPointerAction.DOWN;
            case 501 -> HostPointerAction.UP;
            case 502 -> HostPointerAction.MOVE;
            default -> HostPointerAction.CANCEL;
        };
        boolean position = type == 500 || type == 502;
        float lx = 0;
        float ly = 0;
        if (position) {
            float nx = (float) (libinput_event_touch_get_x_transformed.decimal(e, width) / width);
            float ny = (float) (libinput_event_touch_get_y_transformed.decimal(e, height) / height);
            var logical = mapNormalizedInput(nx, ny, logicalWidth, logicalHeight, calibration, rotation);
            lx = logical.x();
            ly = logical.y();
        }
        @Nullable var sample = pointer.touch(libinput_event_touch_get_seat_slot.result(e), action, lx, ly, keyboard.mods);
        if (sample != null) window.listener.onPointerEvent(sample);
    }

    /// Releases input devices before yielding the seat.
    void pause(KMSWindowSurface window) {
        if (context.address() != 0) libinput_suspend.run(context);
        keyboard.reset();
        pointer.cancel(window.listener);
    }

    /// Reopens devices through the reactivated broker.
    void resume() {
        if (context.address() != 0) libinput_resume.result(context);
    }

    /// Releases devices before the seat and upcall arena close.
    @Override public void close() {
        if (inotifyFd >= 0) {
            KMSCall.close.result(inotifyFd);
            inotifyFd = -1;
        }
        attachedDevices.clear();
        if (context.address() != 0) context = libinput_unref.pointer(context);
        keyboard.close();
    }
}
