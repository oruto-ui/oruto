package org.glavo.oruto.platform.kms.internal;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.kms.internal.KMSCall.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Owns seat authorization, DRM master and restricted input file descriptors.
@NotNullByDefault
final class KMSSession implements AutoCloseable {
    /// Descriptor flags for the running kernel.
    final KMSOperatingSystem os = Objects.requireNonNull(KMSOperatingSystem.current());
    /// Broker device IDs by local descriptor.
    private final Map<Integer, Integer> devices = new HashMap<>();
    /// Broker connection, or null pointer for direct mode.
    private MemorySegment seat = NULL;
    /// Device access granted by the broker.
    private boolean enabled;
    /// Pending seat deactivation.
    private boolean disabling;
    /// DRM file retained until all framebuffers have been retired.
    private int card = -1;

    /// Attempts a managed seat before falling back to direct device access.
    KMSSession(Arena arena) {
        if (Library.SEAT.available()) {
            var callbacks = arena.allocate(ADDRESS, 2);
            callbacks.set(ADDRESS, 0, callback(arena, MethodHandles.lookup(), this, "enable", SEAT_EVENT));
            callbacks.set(ADDRESS, 8, callback(arena, MethodHandles.lookup(), this, "disable", SEAT_EVENT));
            seat = libseat_open_seat.pointer(callbacks, NULL);
            if (seat.address() != 0) {
                while (!enabled) {
                    if (libseat_dispatch.result(seat, -1) < 0) {
                        libseat_close_seat.result(seat);
                        seat = NULL;
                        break;
                    }
                    if (disabling) acknowledge();
                }
            }
        }
        enabled = true;
    }

    /// Broker callback. All native work stays outside the upcall.
    private void enable(MemorySegment source, MemorySegment data) {
        try { enabled = true; } catch (Throwable ignored) { /* Never unwind through C. */ }
    }

    /// Defers acknowledgment until scanout and input are suspended.
    private void disable(MemorySegment source, MemorySegment data) {
        try {
            enabled = false;
            disabling = true;
        } catch (Throwable ignored) { /* Never unwind through C. */ }
    }

    /// Acknowledges release of the terminal.
    private void acknowledge() {
        disabling = false;
        if (libseat_disable_seat.result(seat) < 0) throw new IllegalStateException("Cannot suspend seat");
    }

    /// Pollable session descriptor.
    int fd() { return seat.address() == 0 ? -1 : libseat_get_fd.result(seat); }

    /// Suspends devices before yielding access and reactivates them after reacquisition.
    void dispatch(Runnable pause, Runnable resume) {
        boolean wasEnabled = enabled;
        if (libseat_dispatch.result(seat, 0) < 0) throw new IllegalStateException("Lost seat connection");
        if (disabling) {
            try { pause.run(); } finally { acknowledge(); }
        } else if (enabled && !wasEnabled) resume.run();
    }

    /// Requests a VT change when the seat supports it.
    void switchTo(int vt) {
        if (seat.address() != 0 && enabled) libseat_switch_session.result(seat, vt);
    }

    /// Opens a device through the active broker or directly on a standalone console.
    int openDevice(MemorySegment path, int flags) {
        if (!enabled) return -1;
        if (seat.address() == 0) return open.result(path, flags | os.cloexec, 0);
        try (var local = Arena.ofConfined()) {
            var out = local.allocate(JAVA_INT);
            int id = libseat_open_device.result(seat, path, out);
            if (id < 0) return -1;
            int fd = out.get(JAVA_INT, 0);
            devices.put(fd, id);
            if (fcntl.result(fd, 2, 1) < 0 || fcntl.result(fd, 4, flags & os.nonblock) < 0) {
                release(fd);
                return -1;
            }
            return fd;
        }
    }

    /// Closes the local descriptor and its separate seat authorization.
    void release(int fd) {
        @Nullable var id = devices.remove(fd);
        if (id != null) libseat_close_device.result(seat, id);
        KMSCall.close.result(fd);
    }

    /// Finds the first accessible card that can drive the requested output.
    KMSDisplay connect(Arena arena, @Nullable String connector) {
        for (String path : cards()) {
            int fd = openDevice(arena.allocateFrom(path), 2);
            if (fd < 0) continue;
            try {
                @Nullable var display = KMSDisplay.find(arena, fd, connector);
                if (display == null || seat.address() == 0 && drmSetMaster.result(fd) != 0) continue;
                card = fd;
                return display;
            } finally {
                if (card != fd) release(fd);
            }
        }
        throw new IllegalStateException("No accessible DRM controller for " + (connector == null ? "any output" : connector));
    }

    /// Honors an explicit node without silently switching to another card.
    static @Unmodifiable List<String> cards() {
        @Nullable String device = System.getenv("ORUTO_KMS_DEVICE");
        if (device != null && !device.isBlank()) return List.of(device);
        return java.util.stream.IntStream.range(0, 8).mapToObj(i -> "/dev/dri/card" + i).toList();
    }

    /// Relinquishes DRM master before closing the broker connection.
    @Override public void close() {
        if (card >= 0) {
            if (seat.address() == 0) drmDropMaster.result(card);
            release(card);
            card = -1;
        }
        if (seat.address() != 0) {
            for (int fd : List.copyOf(devices.keySet())) release(fd);
            libseat_close_seat.result(seat);
            seat = NULL;
        }
    }
}
