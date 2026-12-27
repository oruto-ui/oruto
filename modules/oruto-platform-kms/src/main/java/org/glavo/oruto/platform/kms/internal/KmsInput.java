package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.spi.surface.*;
import java.io.IOException;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.nio.file.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.kms.internal.KmsCall.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;

/// Path-based libinput adapter for Linux or FreeBSD evdev devices.
@NotNullByDefault
final class KmsInput implements AutoCloseable {
    /// Restricted device opener.
    private final KmsSession session;
    /// Layout and modifier state.
    private final KmsKeyboard keyboard;
    /// Mouse and contact coordinates.
    private final KmsPointerState pointer;
    /// Physical to logical conversion.
    private final float scale;
    /// Physical display width.
    private final int width;
    /// Physical display height.
    private final int height;
    /// Native input context or NULL when optional input is absent.
    private MemorySegment context = NULL;

    /// Enumerates only evdev event nodes and requests access through the seat.
    KmsInput(Arena arena, KmsSession session, KmsScanout scanout) {
        this.session = session;
        scale = scanout.display.selection.scale();
        width = scanout.width;
        height = scanout.height;
        pointer = new KmsPointerState(width / scale, height / scale);
        keyboard = new KmsKeyboard(arena);
        if (!Library.INPUT.available()) return;
        var callbacks = arena.allocate(ADDRESS, 2);
        callbacks.set(ADDRESS, 0, callback(arena, MethodHandles.lookup(), this, "openRestricted", OPEN));
        callbacks.set(ADDRESS, 8, callback(arena, MethodHandles.lookup(), this, "closeRestricted", CLOSE));
        context = libinput_path_create_context.pointer(callbacks, NULL);
        if (context.address() == 0) return;
        try (var paths = Files.newDirectoryStream(Path.of("/dev/input"), "event[0-9]*")) {
            for (var path : paths) libinput_path_add_device.pointer(context, arena.allocateFrom(path.toString()));
        } catch (IOException | DirectoryIteratorException ignored) {
            // A display-only console needs no input devices.
        }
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

    /// Drains one dispatch batch, including device notifications.
    void dispatch(KmsWindowSurface window) {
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
    private void key(KmsWindowSurface window, MemorySegment event) {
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
    private void mouse(KmsWindowSurface window, int type, MemorySegment e) {
        var sample = switch (type) {
            case 400 -> pointer.relative(libinput_event_pointer_get_dx.decimal(e) / scale,
                    libinput_event_pointer_get_dy.decimal(e) / scale, keyboard.mods);
            case 401 -> pointer.absolute(libinput_event_pointer_get_absolute_x_transformed.decimal(e, width) / scale,
                    libinput_event_pointer_get_absolute_y_transformed.decimal(e, height) / scale, keyboard.mods);
            case 402 -> pointer.button(libinput_event_pointer_get_button.result(e),
                    libinput_event_pointer_get_button_state.result(e) != 0, keyboard.mods);
            default -> pointer.scroll(axis(e, 1), axis(e, 0), keyboard.mods,
                    libinput_event_pointer_get_axis_source.bound() ? libinput_event_pointer_get_axis_source.result(e) : 0);
        };
        if (sample.action() == HostPointerAction.MOVE)
            window.scanout.move((int) (sample.logicalX() * scale), (int) (sample.logicalY() * scale));
        window.listener.onPointerEvent(sample);
    }

    /// Reads only reported axes.
    private static double axis(MemorySegment event, int axis) {
        return libinput_event_pointer_has_axis.result(event, axis) != 0
                ? libinput_event_pointer_get_axis_value.decimal(event, axis) : 0;
    }

    /// Uses seat-wide slots to distinguish contacts from multiple touchscreens.
    private void touch(KmsWindowSurface window, int type, MemorySegment e) {
        var action = switch (type) {
            case 500 -> HostPointerAction.DOWN;
            case 501 -> HostPointerAction.UP;
            case 502 -> HostPointerAction.MOVE;
            default -> HostPointerAction.CANCEL;
        };
        boolean position = type == 500 || type == 502;
        @Nullable var sample = pointer.touch(libinput_event_touch_get_seat_slot.result(e), action,
                position ? libinput_event_touch_get_x_transformed.decimal(e, width) / scale : 0,
                position ? libinput_event_touch_get_y_transformed.decimal(e, height) / scale : 0, keyboard.mods);
        if (sample != null) window.listener.onPointerEvent(sample);
    }

    /// Releases input devices before yielding the seat.
    void pause(KmsWindowSurface window) {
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
        if (context.address() != 0) context = libinput_unref.pointer(context);
        keyboard.close();
    }
}
